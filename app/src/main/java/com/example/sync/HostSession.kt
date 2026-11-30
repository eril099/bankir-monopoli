package com.example.sync

import com.example.data.model.GameCommand
import com.example.data.model.GameSnapshot
import com.example.data.repository.GameRepository
import com.example.ui.components.formatDollar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** HP pemain yang tersambung ke meja. */
data class ConnectedDevice(
    val endpointId: String,
    val deviceName: String,
    val authDigits: String,
    /** null sampai HP mengirim Hello. */
    val deviceId: String? = null,
    /** Pemain yang diklaim HP ini, null bila belum memilih. */
    val playerId: Long? = null
)

data class HostState(
    val isOpen: Boolean = false,
    val isOpening: Boolean = false,
    val tableName: String? = null,
    val devices: List<ConnectedDevice> = emptyList(),
    /** Permintaan uang masuk dari HP pemain yang menunggu keputusan bankir (terlama dulu). */
    val pendingApprovals: List<ApprovalRequest> = emptyList(),
    /** Tagihan antar pemain yang belum dibayar/ditolak (terlama dulu). */
    val openBills: List<Bill> = emptyList(),
    val error: String? = null
) {
    /** Pemain yang sedang tersambung lewat HP-nya sendiri (termasuk bankir). */
    val playersWithPhone: Set<Long> get() = devices.mapNotNull { it.playerId }.toSet()

    /** HP pemain lain (tanpa HP bankir sendiri). */
    val remoteDevices: List<ConnectedDevice> get() = devices.filter { it.deviceId != BANKER_DEVICE_ID }
}

/**
 * Meja di HP bankir: mengiklankan meja, menerima HP pemain, mengurus klaim pemain, menjalankan perintah,
 * mengelola antrean persetujuan & tagihan, dan menyiarkan snapshot ke semua HP.
 *
 * Bankir sendiri bermain sebagai pemain biasa lewat [LocalLoopback] (deviceId [bankerDeviceId]) dan
 * otomatis memegang pemain di kursi [bankerSeat]. Semua perintah — termasuk dari bankir — diperiksa
 * dengan [CommandPolicy]:
 * - Allowed → langsung dijalankan lewat [GameRepository] (validasi saldo dsb. tetap di DAO).
 * - NeedsBankerApproval → masuk antrean; dijalankan saat bankir menekan Setujui ([approve]).
 * - Forbidden → ditolak.
 */
class HostSession(
    private val repository: GameRepository,
    private val transport: HostTransport,
    private val scope: CoroutineScope,
    private val bankerDeviceId: String = BANKER_DEVICE_ID
) {
    private val _state = MutableStateFlow(HostState())
    val state: StateFlow<HostState> = _state.asStateFlow()

    private val mutex = Mutex()
    private var jobs: List<Job> = emptyList()

    /** playerId -> deviceId. Bertahan saat HP putus-sambung, dikosongkan saat permainan baru. */
    private val claims = mutableMapOf<Long, String>()
    private var latestSnapshot: GameSnapshot? = null
    private var revision = 0L

    /** Kursi (sortOrder) pemain yang dimainkan bankir; null = bankir belum memilih. */
    private var bankerSeat: Int? = null

    /** requestId -> (permintaan, deviceId pengirim). Urutan masuk dipertahankan. */
    private val approvals = LinkedHashMap<String, Pair<ApprovalRequest, String>>()
    private val bills = LinkedHashMap<String, Bill>()

    /**
     * Jawaban terakhir per HP, per requestId. Bila HP mengirim ulang permintaan yang sama (mis. setelah
     * sinyal putus-sambung), jawaban lama dikirim lagi tanpa menjalankan transaksi dua kali.
     */
    private val recentResponses = mutableMapOf<String, LinkedHashMap<String, HostMessage.CommandResponse>>()

    private val _playerActivity = MutableSharedFlow<String>(extraBufferCapacity = 16)

    /** Permintaan persetujuan baru dari HP pemain, untuk ditampilkan/diberitahukan di HP bankir. */
    val playerActivity: SharedFlow<String> = _playerActivity.asSharedFlow()

    /**
     * Buka meja. [bankerSeat] = urutan (sortOrder) pemain yang dimainkan bankir di permainan ini.
     */
    fun open(tableName: String, bankerSeat: Int? = null) {
        if (_state.value.isOpen || _state.value.isOpening) return
        this.bankerSeat = bankerSeat
        _state.update { it.copy(isOpening = true, error = null) }
        scope.launch {
            try {
                transport.startAdvertising(tableName)
            } catch (e: Exception) {
                _state.update {
                    it.copy(isOpening = false, error = e.message ?: "Gagal membuka meja")
                }
                return@launch
            }
            _state.update { HostState(isOpen = true, tableName = tableName) }
            jobs = listOf(
                scope.launch { transport.events.collect { event -> mutex.withLock { handle(event) } } },
                scope.launch { repository.snapshot.collect { snap -> mutex.withLock { onSnapshot(snap) } } }
            )
        }
    }

    fun close() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        transport.stop()
        claims.clear()
        approvals.clear()
        bills.clear()
        recentResponses.clear()
        latestSnapshot = null
        bankerSeat = null
        _state.value = HostState()
    }

    /** Ganti kursi bankir (mis. setelah bankir memulai permainan baru). */
    fun setBankerSeat(seat: Int) = locked {
        bankerSeat = seat
        ensureBankerClaim()
        broadcastSnapshot()
    }

    /** Bankir melepas klaim pemain (mis. HP salah pilih pemain). Kursi bankir sendiri tidak bisa dilepas. */
    fun releaseClaim(playerId: Long) = locked {
        if (claims[playerId] == bankerDeviceId) return@locked
        val deviceId = claims.remove(playerId) ?: return@locked
        endpointOf(deviceId)?.let { send(it, HostMessage.ClaimRevoked("Bankir melepas pilihan pemain Anda")) }
        syncDeviceClaims()
        broadcastSnapshot()
    }

    /** Bankir menyetujui permintaan uang masuk dari HP pemain. */
    fun approve(requestId: String) = locked {
        val (request, deviceId) = approvals.remove(requestId) ?: return@locked
        val response = repository.execute(request.command).fold(
            onSuccess = { result ->
                HostMessage.CommandResponse(requestId, CommandStatus.EXECUTED, "Disetujui bankir: ${result.message}")
            },
            onFailure = { err ->
                HostMessage.CommandResponse(requestId, CommandStatus.REJECTED, err.message ?: "Transaksi gagal diproses")
            }
        )
        deliverFinalResponse(deviceId, response)
        broadcastSnapshot()
    }

    /** Bankir menolak permintaan uang masuk. */
    fun reject(requestId: String) = locked {
        val (_, deviceId) = approvals.remove(requestId) ?: return@locked
        deliverFinalResponse(
            deviceId,
            HostMessage.CommandResponse(requestId, CommandStatus.REJECTED, "Permintaan ditolak oleh bankir")
        )
        broadcastSnapshot()
    }

    private fun locked(block: suspend () -> Unit) {
        scope.launch { mutex.withLock { block() } }
    }

    private fun devices() = _state.value.devices

    private fun playerOf(deviceId: String): Long? = claims.entries.firstOrNull { it.value == deviceId }?.key

    private fun endpointOf(deviceId: String): String? =
        devices().firstOrNull { it.deviceId == deviceId }?.endpointId

    private fun endpointOfPlayer(playerId: Long): String? = claims[playerId]?.let(::endpointOf)

    private fun name(playerId: Long): String =
        latestSnapshot?.players?.firstOrNull { it.id == playerId }?.name ?: "Pemain"

    private fun updateDevice(endpointId: String, transform: (ConnectedDevice) -> ConnectedDevice) {
        _state.update { s ->
            s.copy(devices = s.devices.map { if (it.endpointId == endpointId) transform(it) else it })
        }
    }

    /** Sinkronkan kolom playerId tiap perangkat dengan [claims]. */
    private fun syncDeviceClaims() {
        val byDevice = claims.entries.associate { (playerId, deviceId) -> deviceId to playerId }
        _state.update { s ->
            s.copy(devices = s.devices.map { it.copy(playerId = it.deviceId?.let(byDevice::get)) })
        }
    }

    private suspend fun handle(event: TransportEvent) {
        when (event) {
            is TransportEvent.Connected -> _state.update { s ->
                s.copy(
                    devices = s.devices.filterNot { it.endpointId == event.endpointId } +
                        ConnectedDevice(event.endpointId, event.endpointName, event.authDigits)
                )
            }
            // Klaim tetap disimpan agar HP yang sama bisa tersambung ulang sebagai pemain yang sama.
            is TransportEvent.Disconnected -> removeDevice(event.endpointId)
            is TransportEvent.ConnectionFailed -> removeDevice(event.endpointId)
            is TransportEvent.Received -> {
                val message = runCatching { ProtocolCodec.decodeClientMessage(event.bytes) }.getOrNull() ?: return
                handleMessage(event.endpointId, message)
            }
        }
    }

    private fun removeDevice(endpointId: String) {
        _state.update { s -> s.copy(devices = s.devices.filterNot { it.endpointId == endpointId }) }
    }

    private suspend fun handleMessage(endpointId: String, message: ClientMessage) {
        val device = devices().firstOrNull { it.endpointId == endpointId } ?: return
        if (message !is ClientMessage.Hello && device.deviceId == null) return
        val deviceId = device.deviceId
        when (message) {
            is ClientMessage.Hello -> onHello(endpointId, message)
            is ClientMessage.ClaimPlayer -> {
                val reply = claim(deviceId!!, message.playerId)
                send(endpointId, reply)
                if (reply.accepted) broadcastSnapshot()
            }
            is ClientMessage.SendCommand -> {
                val cache = recentResponses.getOrPut(deviceId!!) { LinkedHashMap() }
                val response = cache[message.requestId] ?: runPlayerCommand(deviceId, message).also {
                    remember(deviceId, it)
                }
                send(endpointId, response)
                if (response.status == CommandStatus.PENDING_APPROVAL) broadcastSnapshot()
            }
            is ClientMessage.CancelRequest -> {
                val entry = approvals[message.requestId]
                if (entry == null || entry.second != deviceId) return
                approvals.remove(message.requestId)
                deliverFinalResponse(
                    deviceId,
                    HostMessage.CommandResponse(message.requestId, CommandStatus.REJECTED, "Permintaan dibatalkan")
                )
                broadcastSnapshot()
            }
            is ClientMessage.SendBill -> {
                onSendBill(endpointId, deviceId!!, message)
                broadcastSnapshot()
            }
            is ClientMessage.RespondBill -> {
                val bill = bills[message.billId] ?: run {
                    send(endpointId, HostMessage.Notice("Tagihan sudah tidak berlaku", success = false))
                    return
                }
                if (playerOf(deviceId!!) != bill.toPlayerId) {
                    send(endpointId, HostMessage.Notice("Tagihan ini bukan untuk Anda", success = false))
                    return
                }
                if (message.pay) {
                    settleBill(bill)
                } else {
                    bills.remove(bill.id)
                    noticeTo(bill.fromPlayerId, "${name(bill.toPlayerId)} menolak tagihan ${formatDollar(bill.amount)}", false)
                    send(endpointId, HostMessage.Notice("Tagihan dari ${name(bill.fromPlayerId)} ditolak"))
                }
                broadcastSnapshot()
            }
            is ClientMessage.CancelBill -> {
                val bill = bills[message.billId] ?: return
                if (playerOf(deviceId!!) != bill.fromPlayerId) return
                bills.remove(bill.id)
                send(endpointId, HostMessage.Notice("Tagihan ke ${name(bill.toPlayerId)} dibatalkan"))
                noticeTo(bill.toPlayerId, "${name(bill.fromPlayerId)} membatalkan tagihannya")
                broadcastSnapshot()
            }
        }
    }

    private fun onHello(endpointId: String, message: ClientMessage.Hello) {
        if (message.protocolVersion != PROTOCOL_VERSION) {
            send(
                endpointId,
                HostMessage.Welcome(
                    PROTOCOL_VERSION,
                    accepted = false,
                    reason = "Versi aplikasi berbeda dengan HP bankir. Perbarui aplikasi di kedua HP."
                )
            )
            return
        }
        updateDevice(endpointId) {
            it.copy(deviceId = message.deviceId, deviceName = message.deviceName.ifBlank { it.deviceName })
        }
        syncDeviceClaims()
        send(endpointId, HostMessage.Welcome(PROTOCOL_VERSION, accepted = true))
        sendSnapshot(endpointId)
        if (message.deviceId == bankerDeviceId) ensureBankerClaim()
        claims.entries.firstOrNull { it.value == message.deviceId }?.let { (playerId, _) ->
            send(endpointId, HostMessage.ClaimResult(playerId, accepted = true))
        }
        broadcastSnapshot()
    }

    private suspend fun runPlayerCommand(
        deviceId: String,
        message: ClientMessage.SendCommand
    ): HostMessage.CommandResponse {
        fun reply(status: CommandStatus, text: String) =
            HostMessage.CommandResponse(message.requestId, status, text)

        val playerId = playerOf(deviceId)
            ?: return reply(CommandStatus.REJECTED, "Pilih pemain Anda terlebih dahulu")

        val actor = Actor(playerId, isBanker = deviceId == bankerDeviceId)
        return when (val decision = CommandPolicy.evaluate(actor, message.command)) {
            is PolicyDecision.Forbidden -> reply(CommandStatus.REJECTED, decision.reason)
            PolicyDecision.NeedsBankerApproval -> {
                if (approvals.values.any { it.second == deviceId }) {
                    return reply(CommandStatus.REJECTED, "Masih ada permintaan yang menunggu persetujuan bankir")
                }
                if (latestSnapshot?.session?.isFinished == true) {
                    return reply(CommandStatus.REJECTED, "Permainan sudah selesai")
                }
                approvals[message.requestId] = ApprovalRequest(message.requestId, playerId, message.command) to deviceId
                _playerActivity.tryEmit("${name(playerId)} meminta persetujuan: ${describe(message.command)}")
                reply(CommandStatus.PENDING_APPROVAL, "Menunggu persetujuan bankir")
            }
            PolicyDecision.Allowed -> repository.execute(message.command).fold(
                onSuccess = { result ->
                    // Undo dilakukan lewat menu bankir, jadi id transaksi tidak diteruskan ke HP.
                    reply(CommandStatus.EXECUTED, result.message)
                },
                onFailure = { err ->
                    reply(CommandStatus.REJECTED, err.message ?: "Transaksi gagal diproses")
                }
            )
        }
    }

    private fun describe(command: GameCommand): String = when (command) {
        is GameCommand.PassGo -> "Lewat Start (+${formatDollar(latestSnapshot?.session?.passGoBonus ?: 0)})"
        is GameCommand.BankTransaction -> "Terima ${formatDollar(command.amount)} dari Bank"
        is GameCommand.ClaimFreeParking ->
            "Klaim Parkir Bebas (${formatDollar(latestSnapshot?.session?.freeParkingPot ?: 0)})"
        else -> command::class.simpleName.orEmpty()
    }

    private fun onSendBill(endpointId: String, deviceId: String, message: ClientMessage.SendBill) {
        if (bills.containsKey(message.billId)) return // kiriman ulang
        val creditor = playerOf(deviceId) ?: run {
            send(endpointId, HostMessage.Notice("Pilih pemain Anda terlebih dahulu", success = false))
            return
        }
        val snapshot = latestSnapshot
        val debtor = snapshot?.players?.firstOrNull { it.id == message.toPlayerId }
        val error = when {
            snapshot == null -> "Bankir belum memulai permainan"
            snapshot.session.isFinished -> "Permainan sudah selesai"
            debtor == null -> "Pemain tidak ditemukan"
            debtor.id == creditor -> "Tidak bisa menagih diri sendiri"
            debtor.isBankrupt -> "${debtor.name} sudah bangkrut"
            message.amount <= 0 -> "Nominal tagihan harus lebih dari $0"
            else -> null
        }
        if (error != null) {
            send(endpointId, HostMessage.Notice(error, success = false))
            return
        }
        val bill = Bill(message.billId, creditor, message.toPlayerId, message.amount, message.note.trim())
        bills[bill.id] = bill
        val amount = formatDollar(bill.amount)
        val reason = bill.note.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        send(endpointId, HostMessage.Notice("Tagihan $amount dikirim ke ${name(bill.toPlayerId)}"))
        noticeTo(bill.toPlayerId, "${name(creditor)} menagih $amount$reason")
    }

    /** Bayar tagihan lewat transfer dari yang ditagih ke penagih. Gagal (mis. saldo kurang) → tetap terbuka. */
    private suspend fun settleBill(bill: Bill) {
        val note = bill.note.ifBlank { "Pembayaran tagihan" }
        val amount = formatDollar(bill.amount)
        repository.execute(GameCommand.Transfer(bill.toPlayerId, bill.fromPlayerId, bill.amount, note)).fold(
            onSuccess = {
                bills.remove(bill.id)
                noticeTo(bill.fromPlayerId, "${name(bill.toPlayerId)} membayar tagihan $amount")
                noticeTo(bill.toPlayerId, "Tagihan $amount dari ${name(bill.fromPlayerId)} lunas")
            },
            onFailure = { err ->
                noticeTo(bill.toPlayerId, err.message ?: "Pembayaran tagihan gagal", success = false)
            }
        )
    }

    /** Kirim jawaban akhir permintaan ke HP pengirim (bila tersambung) dan simpan untuk kiriman ulang. */
    private fun deliverFinalResponse(deviceId: String, response: HostMessage.CommandResponse) {
        remember(deviceId, response)
        endpointOf(deviceId)?.let { send(it, response) }
    }

    private fun remember(deviceId: String, response: HostMessage.CommandResponse) {
        val cache = recentResponses.getOrPut(deviceId) { LinkedHashMap() }
        cache.remove(response.requestId)
        cache[response.requestId] = response
        while (cache.size > MAX_REMEMBERED_RESPONSES) cache.remove(cache.keys.first())
    }

    private fun noticeTo(playerId: Long, message: String, success: Boolean = true) {
        endpointOfPlayer(playerId)?.let { send(it, HostMessage.Notice(message, success)) }
    }

    /** Pastikan bankir memegang pemain di kursinya pada permainan yang sedang berjalan. */
    private fun ensureBankerClaim() {
        val seat = bankerSeat ?: return
        val playerId = latestSnapshot?.players?.firstOrNull { it.sortOrder == seat }?.id ?: return
        if (claims[playerId] == bankerDeviceId) return
        // HP lain yang terlanjur memilih pemain ini harus memilih ulang.
        claims[playerId]?.let { other ->
            endpointOf(other)?.let { send(it, HostMessage.ClaimRevoked("Pemain ini dimainkan oleh bankir. Pilih pemain lain.")) }
        }
        claims.entries.removeAll { it.value == bankerDeviceId }
        claims[playerId] = bankerDeviceId
        syncDeviceClaims()
        endpointOf(bankerDeviceId)?.let { send(it, HostMessage.ClaimResult(playerId, accepted = true)) }
    }

    private fun claim(deviceId: String, playerId: Long): HostMessage.ClaimResult {
        val players = latestSnapshot?.players
            ?: return HostMessage.ClaimResult(playerId, false, "Bankir belum memulai permainan")
        if (players.none { it.id == playerId }) {
            return HostMessage.ClaimResult(playerId, false, "Pemain tidak ditemukan")
        }
        val owner = claims[playerId]
        if (owner != null && owner != deviceId) {
            return HostMessage.ClaimResult(playerId, false, "Pemain ini sudah dipilih HP lain")
        }
        // Bankir selalu memegang kursinya sendiri.
        if (deviceId == bankerDeviceId) return HostMessage.ClaimResult(playerId, false, "Bankir memakai pemain di kursinya")
        // Satu HP hanya untuk satu pemain: lepas pilihan sebelumnya.
        claims.entries.removeAll { it.value == deviceId }
        claims[playerId] = deviceId
        syncDeviceClaims()
        return HostMessage.ClaimResult(playerId, true)
    }

    private fun onSnapshot(snapshot: GameSnapshot?) {
        val previousSessionId = latestSnapshot?.session?.id
        latestSnapshot = snapshot
        if (snapshot?.session?.id != previousSessionId && previousSessionId != null) {
            // Permainan baru: id pemain berbeda, semua HP harus memilih ulang.
            val claimedDevices = claims.values.toSet()
            claims.clear()
            approvals.clear()
            bills.clear()
            syncDeviceClaims()
            devices().filter { it.deviceId in claimedDevices }.forEach {
                send(it.endpointId, HostMessage.ClaimRevoked("Bankir memulai permainan baru. Pilih pemain lagi."))
            }
        } else if (snapshot != null) {
            // Bangkrut / permainan selesai: permintaan & tagihan yang melibatkan pemain itu tidak berlaku.
            val inactive = snapshot.players.filter { it.isBankrupt }.map { it.id }.toSet()
            val finished = snapshot.session.isFinished
            approvals.values.filter { (request, _) -> finished || request.playerId in inactive }
                .forEach { (request, deviceId) ->
                    approvals.remove(request.id)
                    deliverFinalResponse(
                        deviceId,
                        HostMessage.CommandResponse(request.id, CommandStatus.REJECTED, "Permintaan tidak berlaku lagi")
                    )
                }
            bills.values.filter { finished || it.fromPlayerId in inactive || it.toPlayerId in inactive }
                .forEach { bills.remove(it.id) }
        }
        ensureBankerClaim()
        broadcastSnapshot()
    }

    private fun snapshotMessage(): HostMessage.SnapshotUpdate {
        val pending = approvals.values.map { it.first }
        val open = bills.values.toList()
        _state.update { it.copy(pendingApprovals = pending, openBills = open) }
        return HostMessage.SnapshotUpdate(++revision, latestSnapshot, claims.keys.sorted(), pending, open)
    }

    private fun sendSnapshot(endpointId: String) = send(endpointId, snapshotMessage())

    private fun broadcastSnapshot() {
        val message = snapshotMessage()
        devices().filter { it.deviceId != null }.forEach { send(it.endpointId, message) }
    }

    private fun send(endpointId: String, message: HostMessage) {
        transport.send(endpointId, ProtocolCodec.encode(message))
    }

    private companion object {
        const val MAX_REMEMBERED_RESPONSES = 20
    }
}
