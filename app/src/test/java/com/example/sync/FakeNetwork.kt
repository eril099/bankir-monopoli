package com.example.sync

import com.example.data.local.PlayerDraft
import com.example.data.model.CommandResult
import com.example.data.model.GameCommand
import com.example.data.model.GameSnapshot
import com.example.data.repository.GameRepository
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow

/** Jaringan palsu di memori: satu host, banyak klien. Pengganti Nearby untuk unit test. */
class FakeNetwork {
    val host = FakeHostTransport(this)
    private val clients = mutableMapOf<String, FakeClientTransport>()

    fun newClient(endpointId: String): FakeClientTransport =
        FakeClientTransport(endpointId, this).also { clients[endpointId] = it }

    internal fun client(endpointId: String) = clients.getValue(endpointId)
    internal fun allClients() = clients.values

    /** Putuskan koneksi [clientEndpointId] dari kedua sisi (mis. HP keluar jangkauan). */
    fun disconnect(clientEndpointId: String) {
        host.emit(TransportEvent.Disconnected(clientEndpointId))
        client(clientEndpointId).emit(TransportEvent.Disconnected(HOST_ENDPOINT))
        client(clientEndpointId).connected = false
    }

    companion object {
        const val HOST_ENDPOINT = "host"
        const val AUTH_DIGITS = "1234"
    }
}

class FakeHostTransport(private val network: FakeNetwork) : HostTransport {
    private val channel = Channel<TransportEvent>(Channel.UNLIMITED)
    override val events: Flow<TransportEvent> = channel.receiveAsFlow()
    var advertisedName: String? = null
        private set
    var failAdvertising: Exception? = null

    /** Semua pesan yang dikirim host, per endpoint klien. */
    val sent = mutableMapOf<String, MutableList<HostMessage>>()

    fun sentTo(endpointId: String): List<HostMessage> = sent[endpointId].orEmpty()

    internal fun emit(event: TransportEvent) {
        channel.trySend(event)
    }

    override suspend fun startAdvertising(name: String) {
        failAdvertising?.let { throw it }
        advertisedName = name
        network.allClients().forEach { it.refreshDiscovered() }
    }

    override fun send(endpointId: String, bytes: ByteArray) {
        sent.getOrPut(endpointId) { mutableListOf() } += ProtocolCodec.decodeHostMessage(bytes)
        val client = network.client(endpointId)
        if (client.connected) client.emit(TransportEvent.Received(FakeNetwork.HOST_ENDPOINT, bytes))
    }

    override fun stop() {
        advertisedName = null
        network.allClients().forEach { it.refreshDiscovered() }
    }
}

class FakeClientTransport(
    private val endpointId: String,
    private val network: FakeNetwork
) : ClientTransport {
    private val channel = Channel<TransportEvent>(Channel.UNLIMITED)
    override val events: Flow<TransportEvent> = channel.receiveAsFlow()
    private val _discovered = MutableStateFlow<List<DiscoveredEndpoint>>(emptyList())
    override val discovered: StateFlow<List<DiscoveredEndpoint>> = _discovered
    private var discovering = false
    var connected = false

    /** Semua pesan yang dikirim klien ini. */
    val sent = mutableListOf<ClientMessage>()

    internal fun emit(event: TransportEvent) {
        channel.trySend(event)
    }

    internal fun refreshDiscovered() {
        val name = network.host.advertisedName
        _discovered.value = if (discovering && name != null) {
            listOf(DiscoveredEndpoint(FakeNetwork.HOST_ENDPOINT, name))
        } else {
            emptyList()
        }
    }

    override suspend fun startDiscovery() {
        discovering = true
        refreshDiscovered()
    }

    override fun stopDiscovery() {
        discovering = false
    }

    override suspend fun connect(endpointId: String, localName: String) {
        if (network.host.advertisedName == null) {
            emit(TransportEvent.ConnectionFailed(endpointId, "Meja tidak ditemukan"))
            return
        }
        connected = true
        network.host.emit(TransportEvent.Connected(this.endpointId, localName, FakeNetwork.AUTH_DIGITS))
        emit(TransportEvent.Connected(endpointId, network.host.advertisedName!!, FakeNetwork.AUTH_DIGITS))
    }

    override fun send(endpointId: String, bytes: ByteArray) {
        sent += ProtocolCodec.decodeClientMessage(bytes)
        if (connected) network.host.emit(TransportEvent.Received(this.endpointId, bytes))
    }

    override fun stop() {
        discovering = false
        if (connected) {
            connected = false
            network.host.emit(TransportEvent.Disconnected(endpointId))
        }
        _discovered.value = emptyList()
    }
}

/** Repository palsu: snapshot bisa diubah langsung dari test. */
class FakeGameRepository(initial: GameSnapshot?) : GameRepository {
    val state = MutableStateFlow(initial)
    override val snapshot: Flow<GameSnapshot?> = state
    val executed = mutableListOf<GameCommand>()

    override suspend fun startNewGame(
        players: List<PlayerDraft>,
        startingBalance: Int,
        passGoBonus: Int,
        jailFineAmount: Int,
        jailFineToFreeParking: Boolean
    ): Result<Long> = Result.failure(UnsupportedOperationException())

    /** Bila diisi, dipakai sebagai hasil execute berikutnya (mis. untuk mensimulasikan saldo kurang). */
    var nextFailure: String? = null

    override suspend fun execute(command: GameCommand): Result<CommandResult> {
        nextFailure?.let {
            nextFailure = null
            return Result.failure(IllegalStateException(it))
        }
        executed += command
        return Result.success(CommandResult("Dijalankan: ${command::class.simpleName}", undoableTransactionId = 99))
    }
}
