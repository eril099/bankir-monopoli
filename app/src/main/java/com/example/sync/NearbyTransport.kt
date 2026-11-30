package com.example.sync

import android.content.Context
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import com.google.android.gms.tasks.Task
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/** Satu bintang: HP bankir di tengah, HP pemain di sekelilingnya. */
private val STRATEGY = Strategy.P2P_STAR

/** Harus sama di host & klien; versi protokol dicek terpisah lewat Hello/Welcome. */
private const val SERVICE_ID = "com.example.bankirmonopoli.table"

private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
}

/**
 * Bagian bersama host & klien: terima/tolak koneksi, kirim & terima payload.
 * Payload dikompres GZIP; yang tetap lebih besar dari batas BYTES dikirim sebagai STREAM.
 */
private class NearbyLink(context: Context) {
    val client: ConnectionsClient = Nearby.getConnectionsClient(context.applicationContext)
    private val channel = Channel<TransportEvent>(Channel.UNLIMITED)
    val events: Flow<TransportEvent> = channel.receiveAsFlow()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** endpointId -> (nama, kode verifikasi) selama koneksi belum final. */
    private val pending = ConcurrentHashMap<String, Pair<String, String>>()

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            when (payload.type) {
                Payload.Type.BYTES -> payload.asBytes()?.let { deliver(endpointId, it) }
                Payload.Type.STREAM -> {
                    val stream = payload.asStream()?.asInputStream() ?: return
                    // Membaca stream bersifat blocking: lakukan di thread IO.
                    ioScope.launch {
                        runCatching { stream.use { it.readBytes() } }.onSuccess { deliver(endpointId, it) }
                    }
                }
                else -> Unit
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) = Unit
    }

    val lifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            pending[endpointId] = info.endpointName to info.authenticationDigits
            client.acceptConnection(endpointId, payloadCallback)
        }

        override fun onConnectionResult(endpointId: String, resolution: ConnectionResolution) {
            val (name, digits) = pending.remove(endpointId) ?: ("" to "")
            if (resolution.status.statusCode == ConnectionsStatusCodes.STATUS_OK) {
                channel.trySend(TransportEvent.Connected(endpointId, name, digits))
            } else {
                channel.trySend(
                    TransportEvent.ConnectionFailed(
                        endpointId,
                        resolution.status.statusMessage ?: "Koneksi ditolak atau gagal"
                    )
                )
            }
        }

        override fun onDisconnected(endpointId: String) {
            channel.trySend(TransportEvent.Disconnected(endpointId))
        }
    }

    private fun deliver(endpointId: String, compressed: ByteArray) {
        runCatching { PayloadCompression.decompress(compressed) }
            .onSuccess { channel.trySend(TransportEvent.Received(endpointId, it)) }
    }

    fun send(endpointId: String, bytes: ByteArray) {
        val compressed = PayloadCompression.compress(bytes)
        val payload = if (compressed.size <= ConnectionsClient.MAX_BYTES_DATA_SIZE) {
            Payload.fromBytes(compressed)
        } else {
            Payload.fromStream(ByteArrayInputStream(compressed))
        }
        client.sendPayload(endpointId, payload)
    }

    fun notifyFailed(endpointId: String, reason: String) {
        channel.trySend(TransportEvent.ConnectionFailed(endpointId, reason))
    }
}

class NearbyHostTransport(context: Context) : HostTransport {
    private val link = NearbyLink(context)
    override val events: Flow<TransportEvent> = link.events

    override suspend fun startAdvertising(name: String) {
        link.client.startAdvertising(
            name,
            SERVICE_ID,
            link.lifecycleCallback,
            AdvertisingOptions.Builder().setStrategy(STRATEGY).build()
        ).awaitTask()
    }

    override fun send(endpointId: String, bytes: ByteArray) = link.send(endpointId, bytes)

    override fun stop() {
        link.client.stopAdvertising()
        link.client.stopAllEndpoints()
    }
}

class NearbyClientTransport(context: Context) : ClientTransport {
    private val link = NearbyLink(context)
    override val events: Flow<TransportEvent> = link.events

    private val _discovered = MutableStateFlow<List<DiscoveredEndpoint>>(emptyList())
    override val discovered: StateFlow<List<DiscoveredEndpoint>> = _discovered.asStateFlow()

    private val discoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            if (info.serviceId != SERVICE_ID) return
            _discovered.update { list ->
                list.filterNot { it.endpointId == endpointId } + DiscoveredEndpoint(endpointId, info.endpointName)
            }
        }

        override fun onEndpointLost(endpointId: String) {
            _discovered.update { list -> list.filterNot { it.endpointId == endpointId } }
        }
    }

    override suspend fun startDiscovery() {
        _discovered.value = emptyList()
        link.client.startDiscovery(
            SERVICE_ID,
            discoveryCallback,
            DiscoveryOptions.Builder().setStrategy(STRATEGY).build()
        ).awaitTask()
    }

    override fun stopDiscovery() {
        link.client.stopDiscovery()
    }

    override suspend fun connect(endpointId: String, localName: String) {
        try {
            link.client.requestConnection(localName, endpointId, link.lifecycleCallback).awaitTask()
        } catch (e: Exception) {
            link.notifyFailed(endpointId, e.message ?: "Gagal meminta koneksi")
        }
    }

    override fun send(endpointId: String, bytes: ByteArray) = link.send(endpointId, bytes)

    override fun stop() {
        link.client.stopDiscovery()
        link.client.stopAllEndpoints()
        _discovered.value = emptyList()
    }
}
