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
 * Servidor de áudio inicial. O anfitrião mantém o controle de transporte.
 * Cada receptor recebe um fluxo independente; a LAN local evita serviços externos.
 */
class PartyHost(
    private val context: Context,
    private val source: Uri
) : AutoCloseable {
    companion object { const val PORT = 39741 }

    private val running = AtomicBoolean(false)
    private val clients = CopyOnWriteArrayList<Socket>()
    private var server: ServerSocket? = null

    fun start() {
        check(running.compareAndSet(false, true)) { "Party já iniciada" }
        val socketServer = ServerSocket(PORT)
        server = socketServer
        Thread({
            while (running.get()) {
                try {
                    val socket = socketServer.accept()
                    socket.tcpNoDelay = true
                    clients += socket
                    Thread({ streamTo(socket) }, "LPA-client").start()
                } catch (_: Exception) {
                    if (running.get()) close()
                }
            }
        }, "LPA-server").start()
    }

    private fun streamTo(socket: Socket) {
        try {
            val out = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), 64 * 1024))
            PartyProtocol.writeHeader(out)
            streamPcm(out)
        } catch (_: Exception) {
            // Cliente desconectou; remove sem derrubar os demais.
        } finally {
            clients.remove(socket)
            try { socket.close() } catch (_: Exception) {}
        }
    }

    /**
     * Decode via MediaExtractor/MediaCodec para PCM. O loop é executado por cliente
     * nesta base simples; uma versão otimizada usará um decoder compartilhado.
     */
    private fun streamPcm(out: DataOutputStream) {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, source, null)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: error("Arquivo sem faixa de áudio")
        extractor.selectTrack(track)
        val inputFormat = extractor.getTrackFormat(track)
        val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: error("Codec desconhecido")
        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(inputFormat, null, null, 0)
        codec.start()

        val info = MediaCodec.BufferInfo()
        val chunk = ByteArray(PartyProtocol.MAX_CHUNK)
        var inputDone = false
        try {
            while (running.get() && !socketClosed(out)) {
                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val input = codec.getInputBuffer(inputIndex)!!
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

                val outputIndex = codec.dequeueOutputBuffer(info, 10_000)
                if (outputIndex >= 0) {
                    val output = codec.getOutputBuffer(outputIndex)
                    if (output != null && info.size > 0) {
                        output.position(info.offset)
                        output.limit(info.offset + info.size)
                        while (output.hasRemaining()) {
                            val count = minOf(output.remaining(), chunk.size)
                            output.get(chunk, 0, count)
                            PartyProtocol.writeChunk(out, chunk, count)
                        }
                    }
                    codec.releaseOutputBuffer(outputIndex, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        } finally {
            codec.stop()
            codec.release()
            extractor.release()
        }
    }

    private fun socketClosed(out: DataOutputStream): Boolean = false

    override fun close() {
        if (!running.getAndSet(false)) return
        try { server?.close() } catch (_: Exception) {}
        clients.forEach { try { it.close() } catch (_: Exception) {} }
        clients.clear()
    }
}
