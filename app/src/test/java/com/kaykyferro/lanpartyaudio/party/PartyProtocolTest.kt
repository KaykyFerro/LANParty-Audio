package com.kaykyferro.lanpartyaudio.party

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class PartyProtocolTest {
    @Test
    fun headerCanBeWrittenAndReadBack() {
        val bytes = ByteArrayOutputStream()
        PartyProtocol.writeHeader(DataOutputStream(bytes))

        val input = DataInputStream(ByteArrayInputStream(bytes.toByteArray()))
        PartyProtocol.readHeader(input)

        assertEquals("Header deve consumir exatamente 16 bytes", 0, input.available())
    }

    @Test
    fun chunkFramePreservesLengthAndPayload() {
        val payload = byteArrayOf(0, 1, -1, 42, 85, -86)
        val bytes = ByteArrayOutputStream()

        PartyProtocol.writeChunk(DataOutputStream(bytes), payload, payload.size)

        val input = DataInputStream(ByteArrayInputStream(bytes.toByteArray()))
        val length = input.readInt()
        val received = ByteArray(length)
        input.readFully(received)

        assertEquals(payload.size, length)
        assertArrayEquals(payload, received)
        assertEquals(0, input.available())
    }

    @Test
    fun clientHelloIdentifiesTheConnectedDevice() {
        val bytes = ByteArrayOutputStream()
        PartyProtocol.writeClientHello(DataOutputStream(bytes), "Samsung Galaxy")

        val input = DataInputStream(ByteArrayInputStream(bytes.toByteArray()))
        assertEquals(PartyProtocol.CONTROL_MARKER, input.readInt())
        assertEquals(PartyProtocol.CLIENT_HELLO, input.readUnsignedByte())
        assertEquals("Samsung Galaxy", input.readUTF())
        assertEquals(0, input.available())
    }

    @Test
    fun hostVolumeCommandIsClampedToValidRange() {
        val bytes = ByteArrayOutputStream()
        PartyProtocol.writeVolume(DataOutputStream(bytes), 140)

        val input = DataInputStream(ByteArrayInputStream(bytes.toByteArray()))
        assertEquals(PartyProtocol.CONTROL_MARKER, input.readInt())
        assertEquals(PartyProtocol.HOST_SET_VOLUME, input.readUnsignedByte())
        assertEquals(100, input.readUnsignedByte())
        assertEquals(0, input.available())
    }

    @Test
    fun invalidEmptyChunkIsRejected() {
        val bytes = ByteArrayOutputStream()
        try {
            PartyProtocol.writeChunk(DataOutputStream(bytes), byteArrayOf(1), 0)
            fail("Um bloco vazio não deveria ser aceito.")
        } catch (_: IllegalArgumentException) {
            // Comportamento esperado: um bloco precisa ter ao menos um byte.
        }
    }

    @Test
    fun invalidProtocolMagicIsRejected() {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            writeInt(0x12345678)
            writeInt(PartyProtocol.SAMPLE_RATE)
            writeInt(PartyProtocol.CHANNELS)
            writeInt(PartyProtocol.BITS)
        }

        try {
            PartyProtocol.readHeader(DataInputStream(ByteArrayInputStream(bytes.toByteArray())))
            fail("Um magic incompatível não deveria ser aceito.")
        } catch (_: IllegalArgumentException) {
            // Comportamento esperado.
        }
    }
}
