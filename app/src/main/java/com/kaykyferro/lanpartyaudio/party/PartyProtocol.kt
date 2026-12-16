package com.kaykyferro.lanpartyaudio.party

import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * Framing simples: magic, sample rate, channels, PCM bit depth.
 * O fluxo é PCM signed 16-bit little-endian em blocos prefixados por tamanho.
 */
internal object PartyProtocol {
    const val MAGIC = 0x4C504131 // LPA1
    const val SAMPLE_RATE = 48_000
    const val CHANNELS = 2
    const val BITS = 16
    const val MAX_CHUNK = 64 * 1024

    fun writeHeader(out: DataOutputStream) {
        out.writeInt(MAGIC)
        out.writeInt(SAMPLE_RATE)
        out.writeInt(CHANNELS)
        out.writeInt(BITS)
        out.flush()
    }

    fun readHeader(input: DataInputStream) {
        require(input.readInt() == MAGIC) { "Protocolo incompatível" }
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
}
