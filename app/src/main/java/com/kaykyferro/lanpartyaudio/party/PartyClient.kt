package com.kaykyferro.lanpartyaudio.party

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean

class PartyClient(
    private val host: String,
    private val port: Int
) : AutoCloseable {
    private val running = AtomicBoolean(false)

    @Volatile private var socket: Socket? = null
    @Volatile private var track: AudioTrack? = null

    fun connectAndPlay(
        deviceName: String,
        onConnected: () -> Unit,
        onDisconnected: (String) -> Unit
    ) {
        check(running.compareAndSet(false, true)) { "Cliente já está ativo" }

        var connected = false
        var disconnectReason = "Conexão encerrada pelo anfitrião."

        try {
            val connection = Socket()
            socket = connection
            connection.tcpNoDelay = true
            connection.keepAlive = true
            connection.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            // A conexão TCP pode abrir mesmo que exista um serviço errado na porta.
            // O timeout do cabeçalho impede a tela de ficar eternamente em "conectando".
            connection.soTimeout = HANDSHAKE_TIMEOUT_MS

            val input = DataInputStream(
                BufferedInputStream(connection.getInputStream(), 64 * 1024)
            )
            PartyProtocol.readHeader(input)

            val output = DataOutputStream(
                BufferedOutputStream(connection.getOutputStream(), 1024)
            )
            PartyProtocol.writeClientHello(output, deviceName)
            connection.soTimeout = 0

            val minimum = AudioTrack.getMinBufferSize(
                PartyProtocol.SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            require(minimum > 0) { "Formato PCM não suportado pelo aparelho" }

            val player = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(PartyProtocol.SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build()
                )
                // Pedimos a rota de baixa latência. O Android pode ignorar o pedido
                // se o hardware/rota atual não oferecer suporte.
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .setBufferSizeInBytes(maxOf(minimum * 2, PCM_CHUNK_BYTES * 3))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            if (!running.get()) {
                player.release()
                return
            }
            check(player.state == AudioTrack.STATE_INITIALIZED) {
                "O Android não conseguiu inicializar a saída de áudio."
            }

            // Mantém o buffer efetivo próximo do mínimo seguro, em vez de
            // deixar o buffer de capacidade inteiro acumular áudio.
            val minimumFrames = minimum / BYTES_PER_PCM_FRAME
            player.setBufferSizeInFrames(maxOf(minimumFrames, FRAMES_PER_CHUNK * 3))

            track = player
            player.play()
            connected = true
            onConnected()

            while (running.get()) {
                val frameLength = input.readInt()

                if (frameLength == PartyProtocol.CONTROL_MARKER) {
                    when (input.readUnsignedByte()) {
                        PartyProtocol.HOST_SET_VOLUME -> {
                            val volume = input.readUnsignedByte()
                            player.setVolume(volume / 100f)
                        }
                        else -> error("Comando recebido do anfitrião é inválido.")
                    }
                    continue
                }

                require(frameLength in 1..PartyProtocol.MAX_CHUNK) {
                    "Pacote PCM inválido: $frameLength"
                }

                val bytes = ByteArray(frameLength)
                input.readFully(bytes)

                var offset = 0
                while (offset < bytes.size && running.get()) {
                    val written = player.write(
                        bytes,
                        offset,
                        bytes.size - offset,
                        AudioTrack.WRITE_BLOCKING
                    )
                    if (written < 0) error("Falha de áudio: $written")
                    if (written > 0) offset += written
                    else Thread.yield()
                }
            }
        } catch (e: SocketTimeoutException) {
            disconnectReason = "O anfitrião não respondeu ao protocolo em até 8 segundos."
            if (!connected) throw SocketTimeoutException(disconnectReason)
        } catch (e: Exception) {
            disconnectReason = e.message ?: "A conexão foi interrompida."
            if (!connected) throw e
        } finally {
            close()
            if (connected) onDisconnected(disconnectReason)
        }
    }

    override fun close() {
        running.set(false)
        try { socket?.close() } catch (_: Exception) {}
        socket = null

        val player = track
        track = null
        try {
            player?.pause()
            player?.flush()
            player?.release()
        } catch (_: Exception) {}
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 6_000
        private const val HANDSHAKE_TIMEOUT_MS = 8_000
        private const val BYTES_PER_PCM_FRAME = 4 // PCM16 estéreo
        private const val FRAMES_PER_CHUNK = PartyProtocol.SAMPLE_RATE / 100 // 10 ms
        private const val PCM_CHUNK_BYTES = FRAMES_PER_CHUNK * BYTES_PER_PCM_FRAME
    }
}
