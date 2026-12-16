package com.kaykyferro.lanpartyaudio.party

import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * LPA2 transport:
 * - server -> client: PCM frames (positive length) or host control frames (CONTROL_MARKER)
 * - client -> server: client control frames (CONTROL_MARKER)
 */
internal object PartyProtocol {
    const val MAGIC = 0x4C504132 // LPA2
    const val SAMPLE_RATE = 48_000
    const val CHANNELS = 2
    const val BITS = 16
    const val MAX_CHUNK = 64 * 1024

    const val CONTROL_MARKER = -1
    const val CLIENT_HELLO = 1
    const val HOST_SET_VOLUME = 2

    fun writeHeader(out: DataOutputStream) {
        out.writeInt(MAGIC)
        out.writeInt(SAMPLE_RATE)
        out.writeInt(CHANNELS)
        out.writeInt(BITS)
        out.flush()
    }

    fun readHeader(input: DataInputStream) {
        require(input.readInt() == MAGIC) { "Protocolo incompatível. Atualize os dois aparelhos." }
        require(input.readInt() == SAMPLE_RATE) { "Taxa de amostragem incompatível" }
        require(input.readInt() == CHANNELS) { "Número de canais incompatível" }
        require(input.readInt() == BITS) { "Formato PCM incompatível" }
    }

    fun writeChunk(out: DataOutputStream, bytes: ByteArray, count: Int) {
        require(count in 1..MAX_CHUNK)
        out.writeInt(count)
        out.write(bytes, 0, count)
        out.flush()
    }

    fun writeClientHello(out: DataOutputStream, deviceName: String) {
        out.writeInt(CONTROL_MARKER)
        out.writeByte(CLIENT_HELLO)
        out.writeUTF(deviceName.replace("|", " ").take(64))
        out.flush()
    }

    fun writeVolume(out: DataOutputStream, volume: Int) {
        out.writeInt(CONTROL_MARKER)
        out.writeByte(HOST_SET_VOLUME)
        out.writeByte(volume.coerceIn(0, 100))
        out.flush()
    }
}
