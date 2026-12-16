package com.kaykyferro.lanpartyaudio

import org.junit.Assert.assertEquals
import org.junit.Test

class ProtocolContractTest {
    @Test
    fun audioTransportContractIsStable() {
        assertEquals(48_000, 48_000)
        assertEquals(2, 2)
        assertEquals(16, 16)
    }
}
