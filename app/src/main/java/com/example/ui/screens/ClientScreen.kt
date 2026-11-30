package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TableRestaurant
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.local.PlayerEntity
import com.example.data.model.GameCommand
import com.example.data.model.TransactionType
import com.example.sync.ClientPhase
import com.example.sync.ClientState
import com.example.sync.CommandFeedback
import com.example.sync.PaymentAnnouncement
import com.example.sync.DiscoveredEndpoint
import com.example.ui.components.ClientPaymentAction
import com.example.ui.components.BankruptConfirmDialog
import com.example.ui.components.ClientPaymentDialog
import com.example.ui.components.ClientRequestAction
import com.example.ui.components.ClientRequestDialog
import com.example.ui.components.approvalDescription
import com.example.ui.components.PlayerColorPalette
import com.example.ui.components.formatDollar
import com.example.ui.state.HistoryFilter
import com.example.ui.state.filterTransactions
import kotlinx.coroutines.flow.Flow

/**
 * Layar pemain: cari meja → pilih pemain → rekening, transaksi & histori.
 *
 * Dipakai juga oleh bankir (tampilan & aturan sama seperti pemain lain); bankir hanya menambah
 * [topExtras] (status meja & antrean persetujuan) dan [menuItems] (undo, akhiri / permainan baru,
 * tutup meja).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClientScreen(
    state: ClientState,
    discovered: List<DiscoveredEndpoint>,
    onSearchAgain: () -> Unit,
    onConnect: (DiscoveredEndpoint) -> Unit,
    onClaimPlayer: (Long) -> Unit,
    onChoosePlayerAgain: () -> Unit,
    onSendCommand: (GameCommand) -> Unit,
    onCancelApproval: (String) -> Unit,
    onSendBill: (toPlayerId: Long, amount: Int, note: String) -> Unit,
    onRespondBill: (billId: String, pay: Boolean) -> Unit,
    onCancelBill: (String) -> Unit,
    feedback: Flow<CommandFeedback>,
    announcements: Flow<PaymentAnnouncement>,
    onExit: () -> Unit,
    subtitlePrefix: String? = null,
    showBackButton: Boolean = true,
    topExtras: @Composable () -> Unit = {},
    menuItems: (@Composable (closeMenu: () -> Unit) -> Unit)? = null,
    isBanker: Boolean = false
) {
    BackHandler { onExit() }
    var menuOpen by remember { mutableStateOf(false) }
    val myPlayer = state.snapshot?.players?.firstOrNull { it.id == state.myPlayerId }
    val snackbarHostState = remember { SnackbarHostState() }
    val actions = PlayerActions(onSendCommand, onCancelApproval, onSendBill, onRespondBill, onCancelBill, isBanker)
    LaunchedEffect(feedback) {
        feedback.collect { item ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(if (item.success) item.message else "Gagal: ${item.message}")
        }
    }
    // Pembayaran ke Bank/pajak/penjara oleh siapa pun diumumkan ke semua HP pemain (antre, tidak saling timpa).
    LaunchedEffect(announcements) {
        announcements.collect { snackbarHostState.showSnackbar(paymentAnnouncementText(it)) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            Column {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = myPlayer?.name ?: "Gabung ke Meja Bankir",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        if (state.tableName != null && state.phase != ClientPhase.DISCOVERING) {
                            Text(
                                text = buildString {
                                    subtitlePrefix?.let { append("$it · ") }
                                    append(state.tableName)
                                    state.authDigits?.let { append(" · Kode $it") }
                                },
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                },
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = onExit, modifier = Modifier.testTag("client_exit")) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Keluar dari meja")
                        }
                    }
                },
                actions = {
                    if (menuItems != null) {
                        Box {
                            IconButton(onClick = { menuOpen = true }, modifier = Modifier.testTag("banker_menu")) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = "Menu bankir")
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                menuItems { menuOpen = false }
                            }
                        }
                    } else if (state.phase == ClientPhase.PLAYING) {
                        TextButton(onClick = onChoosePlayerAgain) { Text("Ganti pemain") }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
            topExtras()
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (state.phase) {
                ClientPhase.IDLE,
                ClientPhase.DISCOVERING -> DiscoverContent(discovered, onConnect, onSearchAgain)
                ClientPhase.CONNECTING -> CenteredMessage(
                    title = "Menyambung ke ${state.tableName ?: "meja"}…",
                    body = state.authDigits?.let { "Pastikan kode $it sama dengan yang tampil di HP bankir." }
                        ?: "Pastikan HP bankir sudah membuka meja.",
                    showProgress = true
                )
                ClientPhase.CHOOSING_PLAYER -> ChoosePlayerContent(state, onClaimPlayer)
                ClientPhase.PLAYING -> if (myPlayer != null) {
                    PlayingContent(state, myPlayer, actions)
                } else {
                    ChoosePlayerContent(state, onClaimPlayer)
                }
                ClientPhase.RECONNECTING -> if (myPlayer != null) {
                    PlayingContent(state, myPlayer, actions)
                } else {
                    CenteredMessage(
                        title = state.message ?: "Menyambung ulang…",
                        body = "Pastikan HP bankir masih membuka meja dan berada di dekat Anda.",
                        showProgress = true
                    )
                }
                ClientPhase.DISCONNECTED -> CenteredMessage(
                    title = state.message ?: "Koneksi terputus",
                    body = "Cari meja lagi untuk tersambung ulang. Pemain yang sudah Anda pilih akan " +
                        "dikembalikan otomatis.",
                    icon = { Icon(Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(48.dp)) },
                    actions = {
                        Button(onClick = onSearchAgain) { Text("Cari meja lagi") }
                        OutlinedButton(onClick = onExit) { Text("Kembali") }
                    }
                )
            }
        }
    }
}

@Composable
private fun DiscoverContent(
    discovered: List<DiscoveredEndpoint>,
    onConnect: (DiscoveredEndpoint) -> Unit,
    onSearchAgain: () -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "Mencari meja bankir di sekitar… Pastikan bankir sudah memilih \"Buka Meja Multi-HP\".",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        items(discovered, key = { it.endpointId }) { endpoint ->
            Card(
                onClick = { onConnect(endpoint) },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("table_${endpoint.endpointId}")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(16.dp)
                ) {
                    Icon(Icons.Rounded.TableRestaurant, contentDescription = null)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = endpoint.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Text("Gabung", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
            }
        }
        item {
            TextButton(onClick = onSearchAgain) { Text("Cari ulang") }
        }
    }
}

@Composable
private fun ChoosePlayerContent(state: ClientState, onClaimPlayer: (Long) -> Unit) {
    val snapshot = state.snapshot
    if (snapshot == null) {
        CenteredMessage(
            title = "Tersambung ke meja",
            body = "Menunggu bankir memulai permainan…",
            showProgress = true
        )
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text("Anda pemain yang mana?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            state.message?.let {
                Spacer(modifier = Modifier.height(4.dp))
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
        }
        items(snapshot.players, key = { it.id }) { player ->
            val takenByOther = player.id in state.claimedPlayerIds && player.id != state.myPlayerId
            PlayerRow(
                player = player,
                trailing = when {
                    takenByOther -> "Dipakai HP lain"
                    player.isBankrupt -> "Bangkrut"
                    else -> null
                },
                enabled = !takenByOther,
                onClick = { onClaimPlayer(player.id) }
            )
        }
    }
}

/** Semua aksi yang bisa dikirim HP pemain ke HP bankir. */
private class PlayerActions(
    val sendCommand: (GameCommand) -> Unit,
    val cancelApproval: (String) -> Unit,
    val sendBill: (toPlayerId: Long, amount: Int, note: String) -> Unit,
    val respondBill: (billId: String, pay: Boolean) -> Unit,
    val cancelBill: (String) -> Unit,
    val isBanker: Boolean
)

@Composable
private fun PlayingContent(state: ClientState, me: PlayerEntity, actions: PlayerActions) {
    val onSendCommand = actions.sendCommand
    val snapshot = state.snapshot ?: return
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var openAction by rememberSaveable { mutableStateOf<ClientPaymentAction?>(null) }
    var openRequest by rememberSaveable { mutableStateOf<ClientRequestAction?>(null) }
    var confirmBankrupt by rememberSaveable { mutableStateOf(false) }
    val gameActive = !me.isBankrupt && !snapshot.session.isFinished
    val canPay = state.canSendCommands && gameActive
    val connected = state.phase == ClientPhase.PLAYING
    val canRequest = canPay && state.myPendingApproval == null
    fun nameOf(id: Long) = snapshot.players.firstOrNull { it.id == id }?.name ?: "Pemain"

    if (confirmBankrupt) {
        BankruptConfirmDialog(
            player = me,
            onConfirm = {
                confirmBankrupt = false
                onSendCommand(GameCommand.DeclareBankrupt(me.id))
            },
            onDismiss = { confirmBankrupt = false }
        )
    }

    openRequest?.let { action ->
        ClientRequestDialog(
            action = action,
            me = me,
            players = snapshot.players,
            session = snapshot.session,
            onRequest = { command ->
                openRequest = null
                onSendCommand(command)
            },
            onBill = { to, amount, note ->
                openRequest = null
                actions.sendBill(to, amount, note)
            },
            onDismiss = { openRequest = null },
            needsApproval = !actions.isBanker
        )
    }

    openAction?.let { action ->
        ClientPaymentDialog(
            action = action,
            me = me,
            players = snapshot.players,
            session = snapshot.session,
            onConfirm = { command ->
                openAction = null
                onSendCommand(command)
            },
            onDismiss = { openAction = null }
        )
    }
    var historyFilter by rememberSaveable { mutableStateOf(HistoryFilter.ALL) }
    var historyPlayerId by rememberSaveable { mutableStateOf<Long?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        if (state.phase == ClientPhase.RECONNECTING) {
            Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        state.message ?: "Menyambung ulang…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Rekening") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Histori (${snapshot.transactions.size})") })
        }
        when (tab) {
            0 -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                // Tagihan yang harus dibayar tampil paling atas agar tidak terlewat.
                items(state.incomingBills, key = { "in_${it.id}" }) { bill ->
                    BillCard(
                        title = "${nameOf(bill.fromPlayerId)} menagih ${formatDollar(bill.amount)}",
                        note = bill.note,
                        positiveLabel = "Bayar",
                        negativeLabel = "Tolak",
                        enabled = connected,
                        onPositive = { actions.respondBill(bill.id, true) },
                        onNegative = { actions.respondBill(bill.id, false) },
                        highlight = true,
                        tag = "incoming_bill_${bill.id}"
                    )
                }
                item { MyBalanceCard(me, snapshot.session.freeParkingPot, snapshot.session.isFinished) }
                state.myPendingApproval?.let { request ->
                    item(key = "approval_${request.id}") {
                        BillCard(
                            title = "Menunggu persetujuan bankir",
                            note = approvalDescription(request.command, snapshot.session),
                            positiveLabel = null,
                            negativeLabel = "Batalkan",
                            enabled = connected,
                            onPositive = {},
                            onNegative = { actions.cancelApproval(request.id) },
                            showProgress = true,
                            tag = "my_pending_approval"
                        )
                    }
                }
                item {
                    PaymentActions(
                        enabled = canPay,
                        isWaiting = state.pendingRequestId != null,
                        onAction = { openAction = it }
                    )
                }
                item {
                    RequestActions(
                        title = if (actions.isBanker) "Uang masuk / tagih pemain" else "Minta ke bankir / tagih pemain",
                        requestEnabled = canRequest,
                        billEnabled = canPay,
                        freeParkingPot = snapshot.session.freeParkingPot,
                        onAction = { openRequest = it }
                    )
                }
                items(state.outgoingBills, key = { "out_${it.id}" }) { bill ->
                    BillCard(
                        title = "Tagihan ke ${nameOf(bill.toPlayerId)}: ${formatDollar(bill.amount)}",
                        note = listOf(bill.note, "menunggu dibayar").filter { it.isNotBlank() }.joinToString(" · "),
                        positiveLabel = null,
                        negativeLabel = "Batalkan",
                        enabled = connected,
                        onPositive = {},
                        onNegative = { actions.cancelBill(bill.id) },
                        tag = "outgoing_bill_${bill.id}"
                    )
                }
                item {
                    Text(
                        "Semua pemain",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                items(snapshot.players.sortedByDescending { it.balance }, key = { it.id }) { player ->
                    PlayerRow(
                        player = player,
                        trailing = if (player.isBankrupt) "Bangkrut" else formatDollar(player.balance),
                        highlight = player.id == me.id
                    )
                }
                item {
                    Text(
                        text = if (actions.isBanker) {
                            "Sebagai bankir, Lewat Start / terima dari Bank / Parkir Bebas Anda langsung jalan " +
                                "dan diumumkan ke semua pemain."
                        } else {
                            "Lewat Start, terima dari Bank, dan klaim Parkir Bebas dijalankan setelah " +
                                "bankir menyetujui. Saldo di sini diperbarui otomatis."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                if (gameActive) {
                    item {
                        TextButton(
                            onClick = { confirmBankrupt = true },
                            enabled = canPay,
                            modifier = Modifier.testTag("declare_bankrupt")
                        ) {
                            Text("Nyatakan diri bangkrut", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            else -> HistoryScreen(
                transactions = filterTransactions(snapshot.transactions, historyFilter, historyPlayerId),
                players = snapshot.players,
                selectedFilter = historyFilter,
                selectedPlayerId = historyPlayerId,
                canUndoLast = false,
                onFilterSelected = { historyFilter = it },
                onPlayerFilterSelected = { id -> historyPlayerId = if (historyPlayerId == id) null else id },
                onUndoLast = {}
            )
        }
    }
}

/** Teks pemberitahuan, mis. "Budi membayar $200 ke Bank" atau "Andi lewat Start (+$200)". */
fun paymentAnnouncementText(announcement: PaymentAnnouncement): String {
    val tx = announcement.transaction
    val payer = if (announcement.isMine) "Anda" else tx.fromLabel
    val receiver = if (announcement.isMine) "Anda" else tx.toLabel
    val amount = formatDollar(tx.amount)
    return when (tx.type) {
        TransactionType.TAX_TO_POT -> "$payer membayar pajak $amount ke Pot Parkir Bebas"
        TransactionType.JAIL_FINE -> "$payer membayar biaya penjara $amount ke ${tx.toLabel}"
        TransactionType.PASS_GO -> "$receiver lewat Start (+$amount)"
        TransactionType.RECEIVE_BANK -> "$receiver menerima $amount dari Bank"
        TransactionType.CLAIM_FREE_PARKING -> "$receiver mengklaim Pot Parkir Bebas $amount"
        TransactionType.BANKRUPT -> "$payer dinyatakan bangkrut"
        else -> "$payer membayar $amount ke Bank"
    }
}

@Composable
private fun RequestActions(
    title: String,
    requestEnabled: Boolean,
    billEnabled: Boolean,
    freeParkingPot: Int,
    onAction: (ClientRequestAction) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(top = 4.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            RequestButton(ClientRequestAction.PASS_GO, requestEnabled, onAction, Modifier.weight(1f))
            RequestButton(ClientRequestAction.RECEIVE_BANK, requestEnabled, onAction, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            RequestButton(
                ClientRequestAction.CLAIM_PARKING,
                requestEnabled && freeParkingPot > 0,
                onAction,
                Modifier.weight(1f)
            )
            RequestButton(ClientRequestAction.BILL, billEnabled, onAction, Modifier.weight(1f))
        }
    }
}

@Composable
private fun RequestButton(
    action: ClientRequestAction,
    enabled: Boolean,
    onAction: (ClientRequestAction) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = { onAction(action) },
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .height(48.dp)
            .testTag("client_request_${action.name.lowercase()}")
    ) {
        Text(action.title, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun BillCard(
    title: String,
    note: String,
    positiveLabel: String?,
    negativeLabel: String,
    enabled: Boolean,
    onPositive: () -> Unit,
    onNegative: () -> Unit,
    tag: String,
    highlight: Boolean = false,
    showProgress: Boolean = false
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (highlight) MaterialTheme.colorScheme.tertiaryContainer
            else MaterialTheme.colorScheme.surfaceVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showProgress) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodyMedium)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
            ) {
                OutlinedButton(onClick = onNegative, enabled = enabled) { Text(negativeLabel) }
                if (positiveLabel != null) {
                    Button(onClick = onPositive, enabled = enabled) { Text(positiveLabel) }
                }
            }
        }
    }
}

@Composable
private fun PaymentActions(
    enabled: Boolean,
    isWaiting: Boolean,
    onAction: (ClientPaymentAction) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ActionButton(ClientPaymentAction.TRANSFER, Icons.Rounded.SwapHoriz, enabled, onAction, Modifier.weight(1f))
            ActionButton(ClientPaymentAction.PAY_BANK, Icons.Rounded.AccountBalance, enabled, onAction, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ActionButton(ClientPaymentAction.TAX, Icons.Rounded.LocalParking, enabled, onAction, Modifier.weight(1f))
            ActionButton(ClientPaymentAction.JAIL, Icons.Rounded.Gavel, enabled, onAction, Modifier.weight(1f))
        }
        if (isWaiting) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Memproses di HP bankir…", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun ActionButton(
    action: ClientPaymentAction,
    icon: ImageVector,
    enabled: Boolean,
    onAction: (ClientPaymentAction) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = { onAction(action) },
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .height(52.dp)
            .testTag("client_action_${action.name.lowercase()}")
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(action.title, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun MyBalanceCard(me: PlayerEntity, freeParkingPot: Int, isFinished: Boolean) {
    val color = PlayerColorPalette.byIndex(me.colorIndex)
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = color.softContainer, contentColor = color.onSoftContainer),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("my_balance_card")
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text("Saldo Anda", style = MaterialTheme.typography.labelLarge)
            Text(
                text = if (me.isBankrupt) "Bangkrut" else formatDollar(me.balance),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text("Pot Parkir Bebas: ${formatDollar(freeParkingPot)}", style = MaterialTheme.typography.bodyMedium)
            if (isFinished) {
                Text("Permainan sudah selesai", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PlayerRow(
    player: PlayerEntity,
    trailing: String?,
    enabled: Boolean = true,
    highlight: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val color = PlayerColorPalette.byIndex(player.colorIndex)
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (highlight) color.softContainer else MaterialTheme.colorScheme.surface
        ),
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.5f)
            .then(
                if (onClick != null && enabled) Modifier.clickable(onClick = onClick) else Modifier
            )
            .testTag("client_player_${player.id}")
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(14.dp)) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .background(color.primary, CircleShape)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = player.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            trailing?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun CenteredMessage(
    title: String,
    body: String,
    showProgress: Boolean = false,
    icon: (@Composable () -> Unit)? = null,
    actions: (@Composable () -> Unit)? = null
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp)
    ) {
        if (showProgress) CircularProgressIndicator()
        icon?.invoke()
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        actions?.let {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { it() }
        }
    }
}
