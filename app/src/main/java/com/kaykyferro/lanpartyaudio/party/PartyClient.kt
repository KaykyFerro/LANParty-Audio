package com.kaykyferro.lanpartyaudio.party

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

class PartyClient(
    private val context: Context,
    private val host: String,
    private val port: Int
) : AutoCloseable {
    private val running = AtomicBoolean(false)
    private var socket: Socket? = null
    private var track: AudioTrack? = null

    fun connectAndPlay() {
        check(running.compareAndSet(false, true)) { "Já conectado" }
        val s = Socket()
        socket = s
        s.tcpNoDelay = true
        s.keepAlive = true
        s.connect(InetSocketAddress(host, port), 8_000)

        val input = DataInputStream(BufferedInputStream(s.getInputStream(), 64 * 1024))
        PartyProtocol.readHeader(input)

        val minBuffer = AudioTrack.getMinBufferSize(
            PartyProtocol.SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        require(minBuffer > 0) { "Formato de áudio não suportado" }
        val audioTrack = AudioTrack.Builder()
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
            .setBufferSizeInBytes(minBuffer * 4)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = audioTrack
        audioTrack.play()

        while (running.get()) {
            val count = try { input.readInt() } catch (_: Exception) { break }
            if (count !in 1..PartyProtocol.MAX_CHUNK) error("Pacote de áudio inválido")
            val bytes = ByteArray(count)
            input.readFully(bytes)
            audioTrack.write(bytes, 0, bytes.size, AudioTrack.WRITE_BLOCKING)
        }
        close()
    }

    override fun close() {
        if (!running.getAndSet(false)) return
        try { socket?.close() } catch (_: Exception) {}
        try { track?.pause(); track?.flush(); track?.release() } catch (_: Exception) {}
    }
}
