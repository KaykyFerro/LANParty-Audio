package com.kaykyferro.lanpartyaudio.party

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Host de arquivo local. Cada receptor recebe seu decoder independente.
 * O canal TCP também permite identificar aparelhos e controlar o volume remoto.
 */
class PartyHost(
    private val context: Context,
    private val source: Uri
) : AutoCloseable {
    companion object { const val PORT = 39741 }

    private val running = AtomicBoolean(false)
    private val peers = CopyOnWriteArrayList<Peer>()
    private var server: ServerSocket? = null
    private var advertiser: PartyAdvertiser? = null

    fun start() {
        check(running.compareAndSet(false, true)) { "Party já iniciada" }

        try {
            val listener = ServerSocket(PORT)
            listener.reuseAddress = true
            server = listener

            PartySession.attachHostControls(
                setVolume = { id, volume -> peers.firstOrNull { it.id == id }?.setVolume(volume) },
                disconnect = { id -> peers.firstOrNull { it.id == id }?.close() }
            )
            advertiser = PartyAdvertiser(context, "LanParty", PORT).also { it.start() }
            PartySession.publishHostingStatus(true, "Party de arquivo ativa. Aguardando aparelhos entrarem...")

            Thread({
                while (running.get()) {
                    val socket = try {
                        listener.accept()
                    } catch (_: Exception) {
                        if (running.get()) close()
                        break
                    }

                    try {
                        socket.tcpNoDelay = true
                        socket.keepAlive = true
                        val peer = Peer(socket)
                        peer.writeHeader()
                        peers.add(peer)
                        publishPeers()
                        peer.startReader()
                        Thread({ streamTo(peer) }, "LPA-receiver-${socket.port}").apply {
                            isDaemon = true
                            start()
                        }
                    } catch (_: Exception) {
                        try { socket.close() } catch (_: Exception) {}
                    }
                }
            }, "LPA-listener").apply {
                isDaemon = true
                start()
            }
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    private fun streamTo(peer: Peer) {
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
            while (running.get() && peer.isActive()) {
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
                            while (output.hasRemaining() && running.get() && peer.isActive()) {
                                val count = minOf(output.remaining(), chunk.size)
                                output.get(chunk, 0, count)
                                peer.writeChunk(chunk, count)
                            }
                        }
                        val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        codec.releaseOutputBuffer(outputIndex, false)
                        if (eos) break
                    }
                }
            }
        } catch (_: Exception) {
            // Uma falha em um receptor não deve derrubar a Party.
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            extractor.release()
            peer.close()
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
        peers.toList().forEach { it.close() }
        peers.clear()
        PartySession.stopHosting()
    }

    private inner class Peer(private val socket: Socket) {
        val id: String = "${socket.inetAddress.hostAddress}:${socket.port}"
        private val remoteAddress = socket.inetAddress.hostAddress ?: "IP desconhecido"
        private val active = AtomicBoolean(true)
        private val outputLock = Any()
        private val output = DataOutputStream(
            BufferedOutputStream(socket.getOutputStream(), 64 * 1024)
        )

        @Volatile private var deviceName = "Dispositivo ${socket.port}"
        @Volatile private var volume = 100

        fun isActive(): Boolean = active.get()

        fun writeHeader() {
            synchronized(outputLock) { PartyProtocol.writeHeader(output) }
        }

        fun writeChunk(bytes: ByteArray, count: Int) {
            synchronized(outputLock) {
                if (active.get()) PartyProtocol.writeChunk(output, bytes, count)
            }
        }

        fun setVolume(value: Int) {
            if (!active.get()) return
            volume = value.coerceIn(0, 100)
            runCatching {
                synchronized(outputLock) {
                    if (active.get()) PartyProtocol.writeVolume(output, volume)
                }
            }.onFailure { close() }
            publishPeers()
        }

        fun snapshot() = ConnectedPartyDevice(id, deviceName, remoteAddress, volume)

        fun startReader() {
            Thread({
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
            }, "LPA-control-${socket.port}").apply {
                isDaemon = true
                start()
            }
        }

        fun close() {
            if (!active.getAndSet(false)) return
            try { socket.close() } catch (_: Exception) {}
            peers.remove(this)
            publishPeers()
        }
    }
}
