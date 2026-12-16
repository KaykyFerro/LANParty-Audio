package com.kaykyferro.lanpartyaudio.party

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

class PartyClient(
    private val host: String,
    private val port: Int
) : AutoCloseable {
    private val running = AtomicBoolean(false)
    private var socket: Socket? = null
    private var track: AudioTrack? = null

    fun connectAndPlay() {
        check(running.compareAndSet(false, true)) { "Cliente já está ativo" }
        try {
            val connection = Socket()
            socket = connection
            connection.tcpNoDelay = true
            connection.keepAlive = true
            connection.connect(InetSocketAddress(host, port), 8_000)

            val input = DataInputStream(BufferedInputStream(connection.getInputStream(), 64 * 1024))
            PartyProtocol.readHeader(input)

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
                .setBufferSizeInBytes(minimum * 4)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track = player
            player.play()

            while (running.get()) {
                val length = input.readInt()
                require(length in 1..PartyProtocol.MAX_CHUNK) { "Pacote PCM inválido" }
                val bytes = ByteArray(length)
                input.readFully(bytes)
                var offset = 0
                while (offset < bytes.size && running.get()) {
                    val written = player.write(bytes, offset, bytes.size - offset, AudioTrack.WRITE_BLOCKING)
                    if (written < 0) error("Falha de áudio: $written")
                    offset += written
                }
            }
        } finally {
            close()
        }
    }

    override fun close() {
        if (!running.getAndSet(false)) return
        try { socket?.close() } catch (_: Exception) {}
        try { track?.pause(); track?.flush(); track?.release() } catch (_: Exception) {}
        track = null
        socket = null
    }
}
