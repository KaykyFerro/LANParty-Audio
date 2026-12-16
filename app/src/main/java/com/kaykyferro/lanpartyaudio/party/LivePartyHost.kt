package com.kaykyferro.lanpartyaudio.party

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Captura áudio permitido pelo Android e distribui um fluxo PCM para todos os
 * receptores. Cada socket também recebe comandos de volume vindos do anfitrião.
 */
@RequiresApi(Build.VERSION_CODES.Q)
class LivePartyHost(
    private val context: Context,
    private val projection: MediaProjection
) : AutoCloseable {
    companion object { const val PORT = 39741 }

    private val running = AtomicBoolean(false)
    private val peers = CopyOnWriteArrayList<Peer>()
    private var server: ServerSocket? = null
    private var recorder: AudioRecord? = null
    private var advertiser: PartyAdvertiser? = null

    fun start() {
        check(running.compareAndSet(false, true)) { "Party já está ativa" }

        try {
            val listener = ServerSocket(PORT)
            listener.reuseAddress = true
            server = listener

            val captureConfig = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()

            val minBuffer = AudioRecord.getMinBufferSize(
                PartyProtocol.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            require(minBuffer > 0) { "Formato de captura de áudio não suportado." }

            val audioRecord = AudioRecord.Builder()
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(PartyProtocol.SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(minBuffer * 2, 48_000))
                .setAudioPlaybackCaptureConfig(captureConfig)
                .build()

            check(audioRecord.state == AudioRecord.STATE_INITIALIZED) {
                "Não foi possível inicializar a captura de áudio."
            }
            recorder = audioRecord
            audioRecord.startRecording()

            PartySession.attachHostControls(
                setVolume = { id, volume -> peers.firstOrNull { it.id == id }?.setVolume(volume) },
                disconnect = { id -> peers.firstOrNull { it.id == id }?.close() }
            )
            advertiser = PartyAdvertiser(context, "LanParty", PORT).also { it.start() }
            PartySession.publishHostingStatus(true, "Party ativa. Aguardando aparelhos entrarem...")

            Thread({ acceptLoop(listener) }, "LanParty-accept").apply {
                isDaemon = true
                start()
            }
            Thread({ captureLoop(audioRecord) }, "LanParty-capture").apply {
                isDaemon = true
                start()
            }
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    private fun acceptLoop(listener: ServerSocket) {
        while (running.get()) {
            val socket = try {
                listener.accept()
            } catch (e: Exception) {
                if (running.get()) close()
                return
            }

            try {
                socket.tcpNoDelay = true
                socket.keepAlive = true
                socket.soTimeout = 0
                val peer = Peer(socket)
                peer.writeHeader()
                peers.add(peer)
                publishPeers()
                peer.start()
            } catch (_: Exception) {
                try { socket.close() } catch (_: Exception) {}
            }
        }
    }

    private fun captureLoop(audioRecord: AudioRecord) {
        val buffer = ByteArray(16 * 1024)
        while (running.get()) {
            val count = audioRecord.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
            if (count > 0) {
                val packet = buffer.copyOf(count)
                peers.forEach { peer ->
                    if (!peer.enqueue(packet)) {
                        // Um receptor congestionado não deve travar os outros participantes.
                        peer.close()
                    }
                }
            } else if (count < 0 && running.get()) {
                close()
                return
            }
        }
    }

    private fun publishPeers() {
        PartySession.publishDevices(peers.map { it.snapshot() })
    }

    override fun close() {
        if (!running.getAndSet(false)) return
        try { advertiser?.close() } catch (_: Exception) {}
        advertiser = null
        try { server?.close() } catch (_: Exception) {}
        server = null
        try { recorder?.stop() } catch (_: Exception) {}
        try { recorder?.release() } catch (_: Exception) {}
        recorder = null
        peers.toList().forEach { it.close() }
        peers.clear()
        try { projection.stop() } catch (_: Exception) {}
        PartySession.stopHosting()
    }

    private data class OutboundFrame(
        val audio: ByteArray? = null,
        val volume: Int? = null
    )

    private inner class Peer(private val socket: Socket) {
        val id: String = "${socket.inetAddress.hostAddress}:${socket.port}"
        private val remoteAddress = socket.inetAddress.hostAddress ?: "IP desconhecido"
        private val active = AtomicBoolean(true)
        private val queue = LinkedBlockingDeque<OutboundFrame>(256)
        private val output = DataOutputStream(
            BufferedOutputStream(socket.getOutputStream(), 64 * 1024)
        )

        @Volatile private var deviceName = "Dispositivo ${socket.port}"
        @Volatile private var volume = 100

        fun writeHeader() = PartyProtocol.writeHeader(output)

        fun start() {
            Thread({ writeLoop() }, "LanParty-send-${socket.port}").apply {
                isDaemon = true
                start()
            }
            Thread({ readControlLoop() }, "LanParty-control-${socket.port}").apply {
                isDaemon = true
                start()
            }
        }

        fun snapshot() = ConnectedPartyDevice(
            id = id,
            name = deviceName,
            address = remoteAddress,
            volume = volume
        )

        fun enqueue(packet: ByteArray): Boolean =
            active.get() && queue.offerLast(OutboundFrame(audio = packet.copyOf()))

        fun setVolume(value: Int) {
            if (!active.get()) return
            volume = value.coerceIn(0, 100)
            if (!queue.offerFirst(OutboundFrame(volume = volume))) {
                queue.pollLast()
                queue.offerFirst(OutboundFrame(volume = volume))
            }
            publishPeers()
        }

        private fun writeLoop() {
            try {
                while (active.get()) {
                    val frame = queue.takeFirst()
                    if (frame.volume != null) {
                        PartyProtocol.writeVolume(output, frame.volume)
                    } else {
                        val packet = frame.audio ?: continue
                        PartyProtocol.writeChunk(output, packet, packet.size)
                    }
                }
            } catch (_: Exception) {
                // A perda de um participante não derruba a transmissão para os demais.
            } finally {
                close()
            }
        }

        private fun readControlLoop() {
            try {
                val input = DataInputStream(
                    BufferedInputStream(socket.getInputStream(), 1024)
                )
                while (active.get()) {
                    val marker = input.readInt()
                    require(marker == PartyProtocol.CONTROL_MARKER) {
                        "Comando de participante inválido"
                    }
                    when (input.readUnsignedByte()) {
                        PartyProtocol.CLIENT_HELLO -> {
                            val receivedName = input.readUTF().trim().take(64)
                            if (receivedName.isNotBlank()) {
                                deviceName = receivedName
                                publishPeers()
                            }
                        }
                        else -> error("Comando de participante desconhecido")
                    }
                }
            } catch (_: Exception) {
                // EOF é tratado como desconexão normal.
            } finally {
                close()
            }
        }

        fun close() {
            if (!active.getAndSet(false)) return
            queue.clear()
            try { socket.close() } catch (_: Exception) {}
            peers.remove(this)
            publishPeers()
        }
    }
}
