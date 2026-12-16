package com.kaykyferro.lanpartyaudio.party

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Host LAN inicial. Cada receptor recebe um decoder independente nesta versão
 * de protótipo. O controle de transporte remoto não é exposto aos clientes.
 */
class PartyHost(private val context: Context, private val source: Uri) : AutoCloseable {
    companion object { const val PORT = 39741 }

    private val running = AtomicBoolean(false)
    private val clients = CopyOnWriteArrayList<Socket>()
    private var server: ServerSocket? = null
    private var advertiser: PartyAdvertiser? = null

    fun start() {
        check(running.compareAndSet(false, true)) { "Party já iniciada" }
        val listener = ServerSocket(PORT)
        server = listener
        advertiser = PartyAdvertiser(context, "LanParty", PORT).also { it.start() }
        Thread({
            while (running.get()) {
                try {
                    val socket = listener.accept()
                    socket.tcpNoDelay = true
                    socket.keepAlive = true
                    clients.add(socket)
                    Thread({ streamTo(socket) }, "LPA-receiver").start()
                } catch (e: Exception) {
                    if (running.get()) close()
                }
            }
        }, "LPA-listener").start()
    }

    private fun streamTo(socket: Socket) {
        try {
            val out = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), 64 * 1024))
            PartyProtocol.writeHeader(out)
            streamPcm(out, socket)
        } catch (_: Exception) {
            // A perda de um receptor não derruba a Party nem os demais.
        } finally {
            clients.remove(socket)
            try { socket.close() } catch (_: Exception) {}
        }
    }

    private fun streamPcm(out: DataOutputStream, socket: Socket) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, source, null)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("Arquivo sem faixa de áudio")
            extractor.selectTrack(trackIndex)
            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: error("Codec desconhecido")
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            val chunk = ByteArray(PartyProtocol.MAX_CHUNK)
            var inputDone = false
            while (running.get() && !socket.isClosed) {
                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val input = codec.getInputBuffer(inputIndex) ?: error("Buffer de entrada indisponível")
                        input.clear()
                        val size = extractor.readSampleData(input, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                when (val outputIndex = codec.dequeueOutputBuffer(info, 10_000)) {
                    MediaCodec.INFO_TRY_AGAIN_LATER, MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                    else -> if (outputIndex >= 0) {
                        val output = codec.getOutputBuffer(outputIndex)
                        if (output != null && info.size > 0) {
                            output.position(info.offset)
                            output.limit(info.offset + info.size)
                            while (output.hasRemaining() && running.get() && !socket.isClosed) {
                                val count = minOf(output.remaining(), chunk.size)
                                output.get(chunk, 0, count)
                                PartyProtocol.writeChunk(out, chunk, count)
                            }
                        }
                        val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        codec.releaseOutputBuffer(outputIndex, false)
                        if (eos) break
                    }
                }
            }
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            extractor.release()
        }
    }

    override fun close() {
        if (!running.getAndSet(false)) return
        try { advertiser?.close() } catch (_: Exception) {}
        advertiser = null
        try { server?.close() } catch (_: Exception) {}
        clients.forEach { try { it.close() } catch (_: Exception) {} }
        clients.clear()
    }
}
