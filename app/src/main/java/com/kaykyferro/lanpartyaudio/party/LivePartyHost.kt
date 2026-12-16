package com.kaykyferro.lanpartyaudio.party

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Captura apenas áudio de reprodução que o Android permite capturar e distribui
 * um único fluxo PCM para todos os receptores da Party pela LAN.
 */
@RequiresApi(Build.VERSION_CODES.Q)
class LivePartyHost(private val context: Context, private val projection: MediaProjection) : AutoCloseable {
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
            advertiser = PartyAdvertiser(context, "LanParty", PORT).also { it.start() }

            Thread({
                while (running.get()) {
                    try {
                        val socket = listener.accept()
                        socket.tcpNoDelay = true
                        socket.keepAlive = true
                        val peer = Peer(socket)
                        peer.writeHeader()
                        peers.add(peer)
                        peer.start()
                    } catch (_: Exception) {
                        if (running.get()) close()
                    }
                }
            }, "LanParty-accept").start()

            Thread({ captureLoop(audioRecord) }, "LanParty-capture").start()
        } catch (e: Exception) {
            close()
            throw e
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
                        peers.remove(peer)
                        peer.close()
                    }
                }
            } else if (count < 0 && running.get()) {
                close()
                return
            }
        }
    }

    override fun close() {
        if (!running.getAndSet(false)) return
        try { advertiser?.close() } catch (_: Exception) {}
        advertiser = null
        try { server?.close() } catch (_: Exception) {}
        try { recorder?.stop() } catch (_: Exception) {}
        try { recorder?.release() } catch (_: Exception) {}
        recorder = null
        peers.forEach { it.close() }
        peers.clear()
        try { projection.stop() } catch (_: Exception) {}
    }

    private inner class Peer(private val socket: Socket) {
        private val active = AtomicBoolean(true)
        private val queue = ArrayBlockingQueue<ByteArray>(256)
        private lateinit var output: DataOutputStream

        fun writeHeader() {
            output = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), 64 * 1024))
            PartyProtocol.writeHeader(output)
        }

        fun start() {
            Thread({
                try {
                    while (active.get()) {
                        val packet = queue.take()
                        PartyProtocol.writeChunk(output, packet, packet.size)
                    }
                } catch (_: Exception) {
                    // Desconexão isolada deste participante.
                } finally {
                    active.set(false)
                    peers.remove(this)
                    try { socket.close() } catch (_: Exception) {}
                }
            }, "LanParty-peer").start()
        }

        fun enqueue(packet: ByteArray): Boolean =
            active.get() && queue.offer(packet.copyOf())

        fun close() {
            if (!active.getAndSet(false)) return
            queue.clear()
            try { socket.close() } catch (_: Exception) {}
        }
    }
}
