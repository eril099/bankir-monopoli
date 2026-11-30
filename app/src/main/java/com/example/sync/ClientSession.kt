package com.example.sync

import com.example.data.local.TransactionEntity
import com.example.data.model.GameCommand
import com.example.data.model.GameSnapshot
import com.example.data.model.TransactionType
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class ClientPhase {
    IDLE,

    /** Mencari meja bankir di sekitar. */
    DISCOVERING,

    /** Menyambung ke meja yang dipilih. */
    CONNECTING,

    /** Tersambung; menunggu snapshot / bankir memulai permainan / memilih pemain. */
    CHOOSING_PLAYER,

    /** Sudah memilih pemain; menampilkan rekening & tombol aksi. */
    PLAYING,

    /** Koneksi putus; mencoba tersambung ulang otomatis ke meja yang sama. */
    RECONNECTING,

    /** Koneksi terputus atau ditolak; lihat [ClientState.message]. */
    DISCONNECTED
}

data class ClientState(
    val phase: ClientPhase = ClientPhase.IDLE,
    val tableName: String? = null,
    val authDigits: String? = null,
    val snapshot: GameSnapshot? = null,
    val claimedPlayerIds: List<Long> = emptyList(),
    val myPlayerId: Long? = null,
    /** Permintaan transaksi yang sedang menunggu jawaban HP bankir (satu per satu). */
    val pendingRequestId: String? = null,
    /** Antrean persetujuan bankir (semua pemain) dari snapshot terakhir. */
    val pendingApprovals: List<ApprovalRequest> = emptyList(),
    /** Tagihan terbuka (semua pemain) dari snapshot terakhir. */
    val openBills: List<Bill> = emptyList(),
    /** Pesan untuk pengguna (penolakan klaim, koneksi putus, dsb.). */
    val message: String? = null
) {
    val canSendCommands: Boolean
        get() = phase == ClientPhase.PLAYING && pendingRequestId == null

    /** Permintaan saya yang sedang menunggu persetujuan bankir (maksimal satu). */
    val myPendingApproval: ApprovalRequest?
        get() = pendingApprovals.firstOrNull { it.playerId == myPlayerId }

    /** Tagihan yang harus saya bayar. */
    val incomingBills: List<Bill>
        get() = openBills.filter { it.toPlayerId == myPlayerId }

    /** Tagihan yang saya kirim dan belum dibayar. */
    val outgoingBills: List<Bill>
        get() = openBills.filter { it.fromPlayerId == myPlayerId }
}

/** Hasil satu permintaan transaksi dari HP ini. */
data class CommandFeedback(val message: String, val success: Boolean)

/**
 * Pemberitahuan untuk semua HP pemain tentang kejadian penting milik siapa pun (termasuk bankir):
 * pembayaran ke Bank/pajak/penjara, uang masuk (Lewat Start, terima dari Bank, Parkir Bebas), dan
 * bangkrut.
 *
 * @param isMine true bila kejadian ini milik pemain di HP ini.
 */
data class PaymentAnnouncement(val transaction: TransactionEntity, val isMine: Boolean)

/** Pembayaran: diumumkan ke semua HP, termasuk pembayarnya ("Anda membayar …"). */
val ANNOUNCED_PAYMENT_TYPES = setOf(
    TransactionType.PAY_BANK,
    TransactionType.TAX_TO_POT,
    TransactionType.JAIL_FINE
)

/**
 * Uang masuk & bangkrut: diumumkan ke semua HP KECUALI milik pemain itu sendiri, karena ia sudah
 * mendapat pesan hasilnya langsung (mis. "Disetujui bankir…").
 */
val ANNOUNCED_TO_OTHERS_TYPES = setOf(
    TransactionType.PASS_GO,
    TransactionType.RECEIVE_BANK,
    TransactionType.CLAIM_FREE_PARKING,
    TransactionType.BANKRUPT
)

/** Pemain yang "memiliki" transaksi ini (pembayar untuk uang keluar, penerima untuk uang masuk). */
private fun TransactionEntity.ownerPlayerId(): Long? =
    if (type in ANNOUNCED_TO_OTHERS_TYPES && type != TransactionType.BANKRUPT) toPlayerId else fromPlayerId

/**
 * Sisi HP pemain: mencari meja, menyambung, memilih pemain, menerima snapshot dari bankir, dan
 * mengirim permintaan transaksi. Bila koneksi putus, otomatis mencari & menyambung ulang ke meja
 * yang sama selama [reconnectTimeoutMs].
 */
class ClientSession(
    private val transport: ClientTransport,
    private val deviceId: String,
    private val deviceName: String,
    private val scope: CoroutineScope,
    private val reconnectTimeoutMs: Long = 60_000,
    private val reconnectRetryDelayMs: Long = 2_000,
    private val requestTimeoutMs: Long = 15_000,
    private val newRequestId: () -> String = { UUID.randomUUID().toString() }
) {
    private val _state = MutableStateFlow(ClientState())
    val state: StateFlow<ClientState> = _state.asStateFlow()
    val discovered = transport.discovered

    private val _feedback = MutableSharedFlow<CommandFeedback>(extraBufferCapacity = 8)
    val feedback: SharedFlow<CommandFeedback> = _feedback.asSharedFlow()

    private val _announcements = MutableSharedFlow<PaymentAnnouncement>(extraBufferCapacity = 16)
    val announcements: SharedFlow<PaymentAnnouncement> = _announcements.asSharedFlow()

    /** Perintah yang sedang menunggu jawaban (untuk tahu jenisnya saat jawaban tiba). */
    private var pendingCommand: GameCommand? = null

    /** requestId yang sedang menunggu persetujuan bankir; jawaban akhirnya bisa datang kapan saja. */
    private val awaitingApproval = mutableSetOf<String>()

    private var hostEndpointId: String? = null
    private var lastRevision = -1L
    private var eventsJob: Job? = null
    private var reconnectJob: Job? = null
    private var requestTimeoutJob: Job? = null

    /** true = tersambung & diterima host, false = gagal; dipakai loop sambung ulang. */
    private val connectionOutcome = Channel<Boolean>(Channel.CONFLATED)

    private fun ensureListening() {
        if (eventsJob?.isActive == true) return
        eventsJob = scope.launch { transport.events.collect(::handle) }
    }

    fun startDiscovery() {
        ensureListening()
        awaitingApproval.clear()
        reconnectJob?.cancel()
        transport.stop()
        hostEndpointId = null
        lastRevision = -1L
        _state.value = ClientState(phase = ClientPhase.DISCOVERING)
        scope.launch {
            try {
                transport.startDiscovery()
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        phase = ClientPhase.DISCONNECTED,
                        message = "Gagal mencari meja: ${e.message ?: "pastikan Bluetooth & Wi-Fi menyala"}"
                    )
                }
            }
        }
    }

    fun connect(endpoint: DiscoveredEndpoint) {
        ensureListening()
        transport.stopDiscovery()
        hostEndpointId = endpoint.endpointId
        _state.update { it.copy(phase = ClientPhase.CONNECTING, tableName = endpoint.name, message = null) }
        scope.launch { transport.connect(endpoint.endpointId, deviceName) }
    }

    fun claimPlayer(playerId: Long) {
        val host = hostEndpointId ?: return
        _state.update { it.copy(message = null) }
        send(host, ClientMessage.ClaimPlayer(playerId))
    }

    /** Kembali ke daftar pemain (mis. salah pilih). Klaim lama baru dilepas saat memilih pemain lain. */
    fun choosePlayerAgain() {
        _state.update { it.copy(phase = ClientPhase.CHOOSING_PLAYER, myPlayerId = null) }
    }

    /** Kirim permintaan transaksi ke HP bankir. Hanya satu permintaan berjalan dalam satu waktu. */
    fun sendCommand(command: GameCommand) {
        val host = hostEndpointId
        if (host == null || !_state.value.canSendCommands) return
        val requestId = newRequestId()
        pendingCommand = command
        _state.update { it.copy(pendingRequestId = requestId) }
        send(host, ClientMessage.SendCommand(requestId, command))
        requestTimeoutJob?.cancel()
        requestTimeoutJob = scope.launch {
            delay(requestTimeoutMs)
            failPendingRequest("Tidak ada jawaban dari HP bankir. Cek Histori sebelum mengulang transaksi.")
        }
    }

    /** Batalkan permintaan yang masih menunggu persetujuan bankir. */
    fun cancelApproval(requestId: String) {
        val host = hostEndpointId ?: return
        send(host, ClientMessage.CancelRequest(requestId))
    }

    /** Tagih [toPlayerId] sebesar [amount]; yang ditagih bisa membayar atau menolak dari HP-nya. */
    fun sendBill(toPlayerId: Long, amount: Int, note: String) {
        val host = hostEndpointId ?: return
        if (_state.value.phase != ClientPhase.PLAYING) return
        send(host, ClientMessage.SendBill(newRequestId(), toPlayerId, amount, note))
    }

    fun respondBill(billId: String, pay: Boolean) {
        val host = hostEndpointId ?: return
        if (_state.value.phase != ClientPhase.PLAYING) return
        send(host, ClientMessage.RespondBill(billId, pay))
    }

    fun cancelBill(billId: String) {
        val host = hostEndpointId ?: return
        send(host, ClientMessage.CancelBill(billId))
    }

    fun leave() {
        awaitingApproval.clear()
        reconnectJob?.cancel()
        requestTimeoutJob?.cancel()
        transport.stop()
        eventsJob?.cancel()
        eventsJob = null
        hostEndpointId = null
        lastRevision = -1L
        _state.value = ClientState()
    }

    private fun failPendingRequest(message: String) {
        if (_state.value.pendingRequestId == null) return
        requestTimeoutJob?.cancel()
        pendingCommand = null
        _state.update { it.copy(pendingRequestId = null) }
        _feedback.tryEmit(CommandFeedback(message, success = false))
    }

    private fun handle(event: TransportEvent) {
        when (event) {
            is TransportEvent.Connected -> {
                if (event.endpointId != hostEndpointId) return
                _state.update { it.copy(authDigits = event.authDigits) }
                send(event.endpointId, ClientMessage.Hello(PROTOCOL_VERSION, deviceId, deviceName))
            }
            is TransportEvent.ConnectionFailed -> {
                if (event.endpointId != hostEndpointId) return
                if (_state.value.phase == ClientPhase.RECONNECTING) {
                    connectionOutcome.trySend(false)
                    return
                }
                hostEndpointId = null
                _state.update {
                    it.copy(phase = ClientPhase.DISCONNECTED, message = "Gagal tersambung: ${event.reason}")
                }
            }
            is TransportEvent.Disconnected -> {
                if (event.endpointId != hostEndpointId) return
                failPendingRequest("Koneksi terputus. Cek Histori sebelum mengulang transaksi.")
                val wasJoined = _state.value.phase in setOf(ClientPhase.CHOOSING_PLAYER, ClientPhase.PLAYING)
                if (wasJoined) {
                    startReconnect()
                } else if (_state.value.phase == ClientPhase.RECONNECTING) {
                    connectionOutcome.trySend(false)
                } else {
                    hostEndpointId = null
                    _state.update {
                        it.copy(phase = ClientPhase.DISCONNECTED, message = "Koneksi ke HP bankir terputus")
                    }
                }
            }
            is TransportEvent.Received -> {
                if (event.endpointId != hostEndpointId) return
                val message = runCatching { ProtocolCodec.decodeHostMessage(event.bytes) }.getOrNull() ?: return
                handleMessage(message)
            }
        }
    }

    /**
     * Cari meja dengan nama yang sama lalu sambung lagi; ulangi sampai berhasil atau waktu habis.
     * Snapshot terakhir tetap ditampilkan selama proses ini.
     */
    private fun startReconnect() {
        val tableName = _state.value.tableName
        if (tableName == null) {
            hostEndpointId = null
            _state.update { it.copy(phase = ClientPhase.DISCONNECTED, message = "Koneksi ke HP bankir terputus") }
            return
        }
        _state.update { it.copy(phase = ClientPhase.RECONNECTING, message = "Menyambung ulang ke $tableName…") }
        reconnectJob?.cancel()
        // Buang hasil koneksi lama yang mungkin masih tersisa.
        while (connectionOutcome.tryReceive().isSuccess) continue
        reconnectJob = scope.launch {
            val reconnected = withTimeoutOrNull(reconnectTimeoutMs) {
                var connected = false
                while (!connected) {
                    runCatching { transport.startDiscovery() }
                    val endpoint = transport.discovered
                        .first { list -> list.any { it.name == tableName } }
                        .first { it.name == tableName }
                    transport.stopDiscovery()
                    hostEndpointId = endpoint.endpointId
                    transport.connect(endpoint.endpointId, deviceName)
                    connected = connectionOutcome.receive()
                    if (!connected) delay(reconnectRetryDelayMs)
                }
                true
            }
            if (reconnected != true) {
                transport.stop()
                hostEndpointId = null
                _state.update {
                    it.copy(
                        phase = ClientPhase.DISCONNECTED,
                        message = "Tidak dapat tersambung ulang ke HP bankir"
                    )
                }
            }
        }
    }

    private fun handleMessage(message: HostMessage) {
        when (message) {
            is HostMessage.Welcome -> {
                if (!message.accepted) {
                    reconnectJob?.cancel()
                    transport.stop()
                    hostEndpointId = null
                    _state.update {
                        it.copy(phase = ClientPhase.DISCONNECTED, message = message.reason ?: "Ditolak oleh HP bankir")
                    }
                    return
                }
                // Host bisa saja baru dijalankan ulang (revisi mulai dari awal lagi).
                lastRevision = -1L
                _state.update {
                    when (it.phase) {
                        ClientPhase.CONNECTING -> it.copy(phase = ClientPhase.CHOOSING_PLAYER)
                        ClientPhase.RECONNECTING -> it.copy(
                            phase = if (it.myPlayerId != null) ClientPhase.PLAYING else ClientPhase.CHOOSING_PLAYER,
                            message = null
                        )
                        // Pesan bisa tiba tidak berurutan: jangan timpa fase bila snapshot/klaim sudah masuk.
                        else -> it
                    }
                }
                connectionOutcome.trySend(true)
            }
            is HostMessage.SnapshotUpdate -> {
                if (message.revision <= lastRevision) return
                lastRevision = message.revision
                announceNewPayments(_state.value, message.snapshot)
                _state.update { current ->
                    val stillExists = message.snapshot?.players?.any { it.id == current.myPlayerId } == true
                    val myPlayerId = current.myPlayerId.takeIf { stillExists }
                    current.copy(
                        snapshot = message.snapshot,
                        claimedPlayerIds = message.claimedPlayerIds,
                        pendingApprovals = message.pendingApprovals,
                        openBills = message.openBills,
                        myPlayerId = myPlayerId,
                        phase = if (myPlayerId != null) ClientPhase.PLAYING else ClientPhase.CHOOSING_PLAYER
                    )
                }
            }
            is HostMessage.ClaimResult -> _state.update {
                if (message.accepted) {
                    it.copy(myPlayerId = message.playerId, phase = ClientPhase.PLAYING, message = null)
                } else {
                    it.copy(message = message.reason ?: "Pemain tidak dapat dipilih")
                }
            }
            is HostMessage.ClaimRevoked -> _state.update {
                it.copy(myPlayerId = null, phase = ClientPhase.CHOOSING_PLAYER, message = message.reason)
            }
            is HostMessage.Notice -> _feedback.tryEmit(CommandFeedback(message.message, message.success))
            is HostMessage.CommandResponse -> {
                // Jawaban akhir untuk permintaan yang tadi menunggu persetujuan bankir.
                if (awaitingApproval.remove(message.requestId)) {
                    _feedback.tryEmit(CommandFeedback(message.message, message.status == CommandStatus.EXECUTED))
                    return
                }
                if (message.requestId != _state.value.pendingRequestId) return
                requestTimeoutJob?.cancel()
                val command = pendingCommand
                pendingCommand = null
                _state.update { it.copy(pendingRequestId = null) }
                if (message.status == CommandStatus.PENDING_APPROVAL) {
                    awaitingApproval += message.requestId
                    _feedback.tryEmit(CommandFeedback(message.message, success = true))
                    return
                }
                val success = message.status == CommandStatus.EXECUTED
                // Pembayaran ke Bank/pajak/penjara yang berhasil sudah diumumkan lewat [announcements]
                // (ke semua HP, termasuk HP ini), jadi tidak perlu pesan kedua.
                if (success && command != null && command.isAnnouncedPayment()) return
                _feedback.tryEmit(CommandFeedback(message.message, success = success))
            }
        }
    }

    /**
     * Umumkan transaksi penting yang belum ada di snapshot sebelumnya. Snapshot pertama dan permainan
     * baru tidak diumumkan (itu riwayat lama, bukan kejadian baru).
     */
    private fun announceNewPayments(current: ClientState, next: GameSnapshot?) {
        val previous = current.snapshot ?: return
        if (next == null || next.session.id != previous.session.id) return
        val lastSeenId = previous.transactions.maxOfOrNull { it.id } ?: 0L
        next.transactions
            .filter { it.id > lastSeenId && (it.type in ANNOUNCED_PAYMENT_TYPES || it.type in ANNOUNCED_TO_OTHERS_TYPES) }
            .sortedBy { it.id }
            .forEach { tx ->
                val isMine = current.myPlayerId != null && tx.ownerPlayerId() == current.myPlayerId
                if (isMine && tx.type in ANNOUNCED_TO_OTHERS_TYPES) return@forEach
                _announcements.tryEmit(PaymentAnnouncement(tx, isMine))
            }
    }

    private fun GameCommand.isAnnouncedPayment() = when (this) {
        is GameCommand.BankTransaction -> isPayingBank
        is GameCommand.PayTax, is GameCommand.PayJailFine -> true
        else -> false
    }

    private fun send(endpointId: String, message: ClientMessage) {
        transport.send(endpointId, ProtocolCodec.encode(message))
    }
}
