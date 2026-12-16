package com.kaykyferro.lanpartyaudio.party

import java.util.concurrent.CopyOnWriteArraySet

data class ConnectedPartyDevice(
    val id: String,
    val name: String,
    val address: String,
    val volume: Int = 100
)

data class PartySessionSnapshot(
    val isHosting: Boolean = false,
    val status: String? = null,
    val devices: List<ConnectedPartyDevice> = emptyList()
)

/**
 * Small in-process state bridge between the foreground Activity and the host service.
 * The Activity observes participant changes; commands are routed to the active host.
 */
object PartySession {
    private val observers = CopyOnWriteArraySet<(PartySessionSnapshot) -> Unit>()

    @Volatile
    private var snapshot = PartySessionSnapshot()

    @Volatile
    private var volumeHandler: ((String, Int) -> Unit)? = null

    @Volatile
    private var disconnectHandler: ((String) -> Unit)? = null

    fun observe(observer: (PartySessionSnapshot) -> Unit): () -> Unit {
        observers.add(observer)
        runCatching { observer(snapshot) }
        return { observers.remove(observer) }
    }

    fun publishHostingStatus(isHosting: Boolean, message: String) {
        update { it.copy(isHosting = isHosting, status = message) }
    }

    fun publishDevices(devices: List<ConnectedPartyDevice>) {
        update { it.copy(devices = devices.toList()) }
    }

    fun attachHostControls(
        setVolume: (String, Int) -> Unit,
        disconnect: (String) -> Unit
    ) {
        volumeHandler = setVolume
        disconnectHandler = disconnect
    }

    fun detachHostControls() {
        volumeHandler = null
        disconnectHandler = null
    }

    fun setDeviceVolume(id: String, volume: Int) {
        volumeHandler?.invoke(id, volume.coerceIn(0, 100))
    }

    fun disconnectDevice(id: String) {
        disconnectHandler?.invoke(id)
    }

    fun stopHosting(message: String = "Transmissão encerrada.") {
        detachHostControls()
        update {
            it.copy(
                isHosting = false,
                status = message,
                devices = emptyList()
            )
        }
    }

    private fun update(transform: (PartySessionSnapshot) -> PartySessionSnapshot) {
        val next = synchronized(this) {
            transform(snapshot).also { snapshot = it }
        }
        observers.forEach { observer ->
            runCatching { observer(next) }
        }
    }
}
