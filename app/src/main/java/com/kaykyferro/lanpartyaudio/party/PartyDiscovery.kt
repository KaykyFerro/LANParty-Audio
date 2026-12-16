package com.kaykyferro.lanpartyaudio.party

import android.content.Context
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean

data class DiscoveredParty(
    val name: String,
    val address: String,
    val port: Int
)

/**
 * LAN discovery via periodic UDP broadcast. No internet or central server required.
 * Discovery works on the same broadcast domain; guest Wi-Fi/client isolation may block it.
 */
class PartyAdvertiser(
    context: Context,
    partyName: String = "LanParty",
    private val audioPort: Int
) : AutoCloseable {
    private val appContext = context.applicationContext
    private val name = partyName.replace("|", " ").take(48)
    private val running = AtomicBoolean(false)
    private var worker: Thread? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        acquireMulticastLock()
        worker = Thread({
            try {
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    val payload = "LANPARTY|1|$name|$audioPort".toByteArray(Charsets.UTF_8)
                    while (running.get()) {
                        val targets = broadcastTargets()
                        targets.forEach { target ->
                            try {
                                socket.send(DatagramPacket(payload, payload.size, target, DISCOVERY_PORT))
                            } catch (_: Exception) {
                                // Uma interface pode não aceitar broadcast; tenta as outras.
                            }
                        }
                        try { Thread.sleep(BEACON_INTERVAL_MS) } catch (_: InterruptedException) { break }
                    }
                }
            } catch (_: Exception) {
                // A transmissão de áudio continua mesmo quando a rede bloqueia descoberta.
            }
        }, "LanParty-discovery-advertiser").apply {
            isDaemon = true
            start()
        }
    }

    private fun broadcastTargets(): Set<InetAddress> {
        val targets = linkedSetOf<InetAddress>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val networkInterface = interfaces.nextElement()
                if (!networkInterface.isUp || networkInterface.isLoopback) continue
                networkInterface.interfaceAddresses.forEach { address ->
                    address.broadcast?.let { targets.add(it) }
                }
            }
        } catch (_: Exception) { }
        try { targets.add(InetAddress.getByName("255.255.255.255")) } catch (_: Exception) { }
        return targets
    }

    private fun acquireMulticastLock() {
        try {
            val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            multicastLock = wifi.createMulticastLock("LanParty-discovery-host").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
            multicastLock = null
        }
    }

    override fun close() {
        running.set(false)
        worker?.interrupt()
        worker = null
        try {
            multicastLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) { }
        multicastLock = null
    }

    companion object {
        const val DISCOVERY_PORT = 39742
        private const val BEACON_INTERVAL_MS = 1_200L
    }
}

object PartyBrowser {
    /**
     * Listen for the host's periodic announcements and return one entry per IP.
     * Call from a worker thread, never from the Android UI thread.
     */
    fun find(context: Context, scanDurationMs: Long = 5_000L): List<DiscoveredParty> {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        var lock: WifiManager.MulticastLock? = null
        try {
            lock = wifi.createMulticastLock("LanParty-discovery-browser").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) { }

        val found = linkedMapOf<String, DiscoveredParty>()
        try {
            DatagramSocket(null).use { socket ->
                socket.reuseAddress = true
                socket.broadcast = true
                socket.soTimeout = 350
                socket.bind(InetSocketAddress(PartyAdvertiser.DISCOVERY_PORT))
                val deadline = System.nanoTime() + scanDurationMs * 1_000_000L

                while (System.nanoTime() < deadline) {
                    val buffer = ByteArray(512)
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                        val message = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                        val fields = message.split("|")
                        if (fields.size != 4 || fields[0] != "LANPARTY" || fields[1] != "1") continue
                        val port = fields[3].toIntOrNull() ?: continue
                        if (port !in 1..65535) continue
                        val address = packet.address.hostAddress ?: continue
                        if (address == "127.0.0.1") continue
                        found[address] = DiscoveredParty(fields[2], address, port)
                    } catch (_: SocketTimeoutException) {
                        // Continua ouvindo até o fim da janela de descoberta.
                    } catch (_: SocketException) {
                        break
                    }
                }
            }
        } finally {
            try { lock?.let { if (it.isHeld) it.release() } } catch (_: Exception) { }
        }
        return found.values.sortedWith(compareBy({ it.name.lowercase() }, { it.address }))
    }
}
