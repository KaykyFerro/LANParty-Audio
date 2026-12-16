package com.kaykyferro.lanpartyaudio.party

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.os.Build
import android.os.SystemClock
import android.util.Log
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
import kotlin.math.sqrt

/**
 * Captura o playback interno permitido pelo Android usando AudioPlaybackCapture.
 * RECORD_AUDIO é uma permissão exigida pelo Android para acessar esta API de
 * reprodução. O fluxo não seleciona uma entrada de microfone.
 */
@RequiresApi(Build.VERSION_CODES.Q)
class LivePartyHost(
    private val context: Context,
    private val projection: MediaProjection
) : AutoCloseable {
    companion object {
        const val PORT = 39741
        private const val SIGNAL_RMS_THRESHOLD = 0.0015
        private const val SIGNAL_HOLD_MS = 2_500L
        private const val CAPTURE_CHUNK_MILLIS = 10
        private const val BYTES_PER_PCM_FRAME = 4 // PCM16 estéreo
        private const val CAPTURE_CHUNK_BYTES =
            PartyProtocol.SAMPLE_RATE / 1_000 * CAPTURE_CHUNK_MILLIS * BYTES_PER_PCM_FRAME
        private const val MAX_QUEUED_AUDIO_FRAMES = 8
        private const val STATUS_INTERVAL_MS = 1_500L
        private const val TAG = "LanPartyPlayback"
    }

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
                .setBufferSizeInBytes(maxOf(minBuffer * 2, CAPTURE_CHUNK_BYTES * 3))
                .setAudioPlaybackCaptureConfig(captureConfig)
                .build()

            check(audioRecord.state == AudioRecord.STATE_INITIALIZED) {
                "O Android não conseguiu inicializar a captura de reprodução."
            }
            recorder = audioRecord
            audioRecord.startRecording()
            check(audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                "O Android não iniciou a captura do áudio reproduzido."
            }

            PartySession.attachHostControls(
                setVolume = { id, volume -> peers.firstOrNull { it.id == id }?.setVolume(volume) },
                disconnect = { id -> peers.firstOrNull { it.id == id }?.close() }
            )
            advertiser = PartyAdvertiser(context, "LanParty", PORT).also { it.start() }
            PartySession.publishHostingStatus(
                true,
                "Party ativa. Reproduza áudio no aparelho anfitrião. Microfone não é usado."
            )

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
        // Cada leitura representa aproximadamente 10 ms de áudio a 48 kHz estéreo.
        // Pacotes curtos reduzem a latência de ponta a ponta sem criar milhares de writes/s.
        val buffer = ByteArray(CAPTURE_CHUNK_BYTES)
        var lastSignalAt = 0L
        var lastStatusAt = 0L
        var lastStatus: String? = null

        try {
            while (running.get()) {
                val count = audioRecord.read(
                    buffer,
                    0,
                    buffer.size,
                    AudioRecord.READ_BLOCKING
                )

                if (count > 0) {
                    val now = SystemClock.elapsedRealtime()
                    val rms = calculateRms(buffer, count)

                    if (rms >= SIGNAL_RMS_THRESHOLD) lastSignalAt = now

                    if (now - lastStatusAt >= STATUS_INTERVAL_MS) {
                        val signalDetected = lastSignalAt > 0L && now - lastSignalAt <= SIGNAL_HOLD_MS
                        val message = if (signalDetected) {
                            val receiverCount = peers.size
                            if (receiverCount == 0) {
                                "Áudio do aparelho detectado. Aguardando receptores entrarem..."
                            } else {
                                "Áudio do aparelho detectado. Transmitindo para $receiverCount aparelho(s)."
                            }
                        } else {
                            "Aguardando áudio reproduzido no aparelho anfitrião. Microfone não é usado. Alguns apps bloqueiam captura."
                        }

                        if (message != lastStatus) {
                            PartySession.publishHostingStatus(true, message)
                            lastStatus = message
                        }
                        lastStatusAt = now
                    }

                    // Mantém o mesmo fluxo PCM para cada receptor conectado.
                    val packet = buffer.copyOf(count)
                    peers.forEach { peer ->
                        if (!peer.enqueue(packet)) {
                            Log.w(TAG, "Removendo receptor congestionado: ${peer.id}")
                            peer.close()
                        }
                    }
                } else if (count < 0 && running.get()) {
                    val reason = when (count) {
                        AudioRecord.ERROR_DEAD_OBJECT -> "A sessão de captura foi encerrada pelo Android."
                        AudioRecord.ERROR_INVALID_OPERATION -> "O Android rejeitou a leitura do áudio reproduzido."
                        AudioRecord.ERROR_BAD_VALUE -> "O formato de captura não é válido neste aparelho."
                        else -> "Falha ao ler o áudio reproduzido (código $count)."
                    }
                    Log.e(TAG, reason)
                    close()
                    PartySession.publishHostingStatus(false, reason)
                    return
                }
            }
        } catch (e: Exception) {
            if (running.get()) {
                Log.e(TAG, "Erro no loop de captura de playback", e)
                val message = "A captura do áudio do aparelho falhou: ${e.message ?: "erro desconhecido"}"
                close()
                PartySession.publishHostingStatus(false, message)
            }
        }
    }

    /**
     * Calcula RMS de PCM 16-bit little-endian para detectar sinal de playback.
     * Isso não abre nem consulta o microfone.
     */
    private fun calculateRms(data: ByteArray, length: Int): Double {
        var sumSquares = 0.0
        var samples = 0
        var offset = 0

        while (offset + 1 < length) {
            val raw = (data[offset + 1].toInt() shl 8) or (data[offset].toInt() and 0xFF)
            val sample = raw.toShort().toInt()
            val normalized = sample / 32768.0
            sumSquares += normalized * normalized
            samples++
            offset += 2
        }

        return if (samples == 0) 0.0 else sqrt(sumSquares / samples)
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
        // Limita o atraso acumulado. Em congestionamento, áudio velho é descartado
        // para manter o receptor próximo do tempo real em vez de tocar vários segundos atrasado.
        private val queue = LinkedBlockingDeque<OutboundFrame>(MAX_QUEUED_AUDIO_FRAMES + 4)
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

        fun enqueue(packet: ByteArray): Boolean {
            if (!active.get()) return false
            val frame = OutboundFrame(audio = packet)
            if (queue.offerLast(frame)) return true

            // O pacote já é uma cópia imutável criada pelo loop de captura.
            // Remove o áudio mais antigo pendente e mantém os dados mais recentes.
            val oldestAudio = queue.firstOrNull { it.audio != null }
            if (oldestAudio != null) queue.removeFirstOccurrence(oldestAudio)
            return queue.offerLast(frame)
        }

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
