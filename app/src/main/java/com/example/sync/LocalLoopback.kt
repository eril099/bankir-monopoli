package com.example.sync

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow

/** Endpoint "HP bankir sebagai pemain" di sisi host. */
const val LOCAL_BANKER_ENDPOINT = "local-banker"

/** Endpoint host di sisi klien lokal bankir. */
const val LOCAL_HOST_ENDPOINT = "local-host"

/** deviceId tetap untuk klien lokal bankir; host memakainya untuk mengenali bankir. */
const val BANKER_DEVICE_ID = "banker-local-device"

/**
 * Saluran di dalam satu HP antara meja (host) dan pemain-bankir (klien). Bankir memakai jalur
 * pesan yang SAMA dengan pemain lain — protokol, aturan izin, dan tampilan — hanya tanpa radio.
 */
class LocalLoopback {
    internal val toHost = Channel<TransportEvent>(Channel.UNLIMITED)
    internal val toClient = Channel<TransportEvent>(Channel.UNLIMITED)

    internal fun drainToClient() {
        while (toClient.tryReceive().isSuccess) continue
    }
}

/** Transport host gabungan: HP pemain lewat [remote] (Nearby) + pemain-bankir lewat [loopback]. */
class CompositeHostTransport(
    private val remote: HostTransport,
    private val loopback: LocalLoopback
) : HostTransport {

    override val events: Flow<TransportEvent> = merge(remote.events, loopback.toHost.receiveAsFlow())

    override suspend fun startAdvertising(name: String) = remote.startAdvertising(name)

    override fun send(endpointId: String, bytes: ByteArray) {
        if (endpointId == LOCAL_BANKER_ENDPOINT) {
            loopback.toClient.trySend(TransportEvent.Received(LOCAL_HOST_ENDPOINT, bytes))
        } else {
            remote.send(endpointId, bytes)
        }
    }

    override fun stop() = remote.stop()
}

/** Transport klien untuk pemain-bankir: langsung tersambung ke meja di HP yang sama. */
class LocalClientTransport(
    private val loopback: LocalLoopback,
    private val tableName: () -> String?
) : ClientTransport {

    override val events: Flow<TransportEvent> = loopback.toClient.receiveAsFlow()

    private val _discovered = MutableStateFlow<List<DiscoveredEndpoint>>(emptyList())
    override val discovered: StateFlow<List<DiscoveredEndpoint>> = _discovered

    override suspend fun startDiscovery() {
        _discovered.value = tableName()?.let { listOf(DiscoveredEndpoint(LOCAL_HOST_ENDPOINT, it)) }.orEmpty()
    }

    override fun stopDiscovery() = Unit

    override suspend fun connect(endpointId: String, localName: String) {
        loopback.drainToClient() // buang sisa pesan dari meja sebelumnya
        loopback.toHost.trySend(TransportEvent.Connected(LOCAL_BANKER_ENDPOINT, localName, ""))
        loopback.toClient.trySend(TransportEvent.Connected(LOCAL_HOST_ENDPOINT, tableName() ?: "Meja", ""))
    }

    override fun send(endpointId: String, bytes: ByteArray) {
        loopback.toHost.trySend(TransportEvent.Received(LOCAL_BANKER_ENDPOINT, bytes))
    }

    override fun stop() {
        loopback.toHost.trySend(TransportEvent.Disconnected(LOCAL_BANKER_ENDPOINT))
        _discovered.value = emptyList()
    }
}
