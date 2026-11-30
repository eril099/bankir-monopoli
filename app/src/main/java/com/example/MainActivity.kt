package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiTetheringOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.local.MonopolyDatabase
import com.example.data.model.GameCommand
import com.example.data.repository.MonopolyRepository
import com.example.service.ACTIVE_CLIENT_PHASES
import com.example.sync.AppVisibility
import com.example.sync.ClientPhase
import com.example.sync.CommandFeedback
import com.example.sync.MultiDeviceRuntime
import com.example.ui.components.FinishGameConfirmDialog
import com.example.ui.components.HostRequestsPanel
import com.example.ui.components.HostTableBanner
import com.example.ui.components.rememberNearbyPermissionGate
import com.example.ui.screens.ClientScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.SetupScreen
import com.example.ui.state.BankerViewModel
import com.example.ui.state.ClientViewModel
import com.example.ui.state.MonopolyViewModel
import com.example.ui.theme.BankirMonopoliTheme
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        MultiDeviceRuntime.init(applicationContext)

        val repository = MonopolyRepository(MonopolyDatabase.getInstance(applicationContext).monopolyDao())

        setContent {
            BankirMonopoliTheme {
                val setupViewModel: MonopolyViewModel = viewModel(factory = MonopolyViewModel.Factory(repository))
                BankirMonopoliApp(setupViewModel)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        AppVisibility.set(true)
    }

    override fun onStop() {
        AppVisibility.set(false)
        super.onStop()
    }
}

private enum class AppScreen { HOME, BANKER_SETUP, PLAYER }

/**
 * Alur aplikasi (semua pemain memakai HP sendiri):
 * - Beranda → "Jadi Bankir": setup permainan → meja terbuka → bankir bermain dengan tampilan pemain.
 * - Beranda → "Gabung sebagai Pemain": cari meja → pilih pemain → bermain.
 */
@Composable
fun BankirMonopoliApp(setupViewModel: MonopolyViewModel) {
    val context = LocalContext.current
    val bankerViewModel: BankerViewModel = viewModel(factory = BankerViewModel.Factory(context))
    val hostState by bankerViewModel.hostState.collectAsStateWithLifecycle()
    val setupState by setupViewModel.uiState.collectAsStateWithLifecycle()
    val withNearbyPermissions = rememberNearbyPermissionGate()

    // Sesi hidup di MultiDeviceRuntime; layar dipulihkan dari keadaannya (mis. dibuka lagi dari notifikasi).
    var screen by rememberSaveable {
        mutableStateOf(
            if (MultiDeviceRuntime.client.state.value.phase in ACTIVE_CLIENT_PHASES) AppScreen.PLAYER else AppScreen.HOME
        )
    }
    val tableOpen = hostState.isOpen || hostState.isOpening

    // Gagal membuka meja: tampilkan alasannya sekali.
    var dismissedError by remember { mutableStateOf<String?>(null) }
    val openError = hostState.error?.takeIf { !tableOpen && it != dismissedError }
    if (openError != null) {
        AlertDialog(
            onDismissRequest = { dismissedError = openError },
            title = { Text("Meja tidak dapat dibuka") },
            text = { Text("$openError\n\nPastikan Bluetooth & Wi-Fi menyala, lalu coba lagi.") },
            confirmButton = { Button(onClick = { dismissedError = openError }) { Text("OK") } }
        )
    }

    when {
        screen == AppScreen.BANKER_SETUP -> SetupScreen(
            playerCount = setupState.playerCount,
            drafts = setupState.drafts,
            jailFineToFreeParking = setupState.jailFineToFreeParking,
            bankerSeat = setupState.bankerSeat,
            isStarting = setupState.isStarting,
            errorMessage = setupState.error,
            canCancel = true,
            onPlayerCountChange = setupViewModel::setPlayerCount,
            onPlayerNameChange = setupViewModel::updatePlayerName,
            onPlayerColorChange = setupViewModel::updatePlayerColor,
            onJailRuleChange = setupViewModel::setJailFineToFreeParking,
            onBankerSeatChange = setupViewModel::setBankerSeat,
            onStartGame = {
                withNearbyPermissions {
                    setupViewModel.startNewGame { sessionId, seat ->
                        bankerViewModel.openTable(sessionId, seat)
                        screen = AppScreen.HOME // meja terbuka → layar bankir tampil otomatis
                    }
                }
            },
            onCancel = { screen = AppScreen.HOME }
        )
        tableOpen -> BankerScreen(
            viewModel = bankerViewModel,
            onNewGame = { screen = AppScreen.BANKER_SETUP },
            onTableClosed = { screen = AppScreen.HOME }
        )
        screen == AppScreen.PLAYER -> PlayerScreen(onExit = { screen = AppScreen.HOME })
        else -> {
            val latest = setupState.latestSession
            val resumeSeat = latest?.takeIf { !it.isFinished }?.let { MultiDeviceRuntime.savedBankerSeat(it.id) }
            HomeScreen(
                canResume = resumeSeat != null,
                onBecomeBanker = { screen = AppScreen.BANKER_SETUP },
                onResumeAsBanker = {
                    if (latest != null && resumeSeat != null) {
                        withNearbyPermissions { bankerViewModel.openTable(latest.id, resumeSeat) }
                    }
                },
                onJoinAsPlayer = { withNearbyPermissions { screen = AppScreen.PLAYER } }
            )
        }
    }
}

/** HP bankir: tampilan pemain + status meja, antrean persetujuan, dan menu bankir. */
@Composable
private fun BankerScreen(
    viewModel: BankerViewModel,
    onNewGame: () -> Unit,
    onTableClosed: () -> Unit
) {
    val hostState by viewModel.hostState.collectAsStateWithLifecycle()
    val state by viewModel.playerState.collectAsStateWithLifecycle()
    var confirmClose by rememberSaveable { mutableStateOf(false) }
    var confirmFinish by rememberSaveable { mutableStateOf(false) }
    // Permintaan persetujuan baru juga muncul sebagai snackbar di layar bankir.
    val messages = remember(viewModel) {
        merge(viewModel.feedback, viewModel.approvalRequests.map { CommandFeedback(it, success = true) })
    }
    val session = state.snapshot?.session

    if (confirmClose) {
        AlertDialog(
            onDismissRequest = { confirmClose = false },
            title = { Text("Tutup meja?") },
            text = { Text("Semua HP pemain akan terputus. Data permainan tetap tersimpan dan bisa dilanjutkan.") },
            confirmButton = {
                Button(onClick = {
                    confirmClose = false
                    viewModel.closeTable()
                    onTableClosed()
                }) { Text("Tutup meja") }
            },
            dismissButton = { TextButton(onClick = { confirmClose = false }) { Text("Batal") } }
        )
    }
    if (confirmFinish) {
        FinishGameConfirmDialog(
            onConfirm = {
                confirmFinish = false
                viewModel.sendCommand(GameCommand.FinishGame)
            },
            onDismiss = { confirmFinish = false }
        )
    }

    if (state.phase != ClientPhase.PLAYING && state.phase != ClientPhase.RECONNECTING) {
        // Sesaat setelah meja dibuka: pemain-bankir sedang tersambung ke meja di HP ini.
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                modifier = Modifier.padding(32.dp)
            ) {
                CircularProgressIndicator()
                Text("Membuka meja…", textAlign = TextAlign.Center)
                TextButton(onClick = { confirmClose = true }) { Text("Batal") }
            }
        }
        return
    }

    ClientScreen(
        state = state,
        discovered = emptyList(),
        onSearchAgain = {},
        onConnect = {},
        onClaimPlayer = {},
        onChoosePlayerAgain = {},
        onSendCommand = viewModel::sendCommand,
        onCancelApproval = viewModel::cancelApproval,
        onSendBill = viewModel::sendBill,
        onRespondBill = viewModel::respondBill,
        onCancelBill = viewModel::cancelBill,
        feedback = messages,
        announcements = viewModel.announcements,
        onExit = { confirmClose = true },
        subtitlePrefix = "Bankir",
        showBackButton = false,
        isBanker = true,
        topExtras = {
            HostTableBanner(
                state = hostState,
                players = state.snapshot?.players.orEmpty(),
                onReleaseClaim = viewModel::releaseClaim
            )
            HostRequestsPanel(
                state = hostState,
                players = state.snapshot?.players.orEmpty(),
                session = session,
                onApprove = viewModel::approve,
                onReject = viewModel::reject
            )
        },
        menuItems = { closeMenu ->
            DropdownMenuItem(
                text = { Text("Batalkan transaksi terakhir") },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = null) },
                onClick = {
                    closeMenu()
                    viewModel.sendCommand(GameCommand.UndoLast())
                }
            )
            if (session?.isFinished == true) {
                DropdownMenuItem(
                    text = { Text("Lanjutkan permainan") },
                    leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                    onClick = {
                        closeMenu()
                        viewModel.sendCommand(GameCommand.ReopenGame)
                    }
                )
            } else {
                DropdownMenuItem(
                    text = { Text("Akhiri & lihat peringkat") },
                    leadingIcon = { Icon(Icons.Rounded.EmojiEvents, contentDescription = null) },
                    onClick = {
                        closeMenu()
                        confirmFinish = true
                    }
                )
            }
            DropdownMenuItem(
                text = { Text("Permainan baru") },
                leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                onClick = {
                    closeMenu()
                    onNewGame()
                }
            )
            DropdownMenuItem(
                text = { Text("Tutup meja") },
                leadingIcon = { Icon(Icons.Rounded.WifiTetheringOff, contentDescription = null) },
                onClick = {
                    closeMenu()
                    confirmClose = true
                }
            )
        }
    )
}

/** HP pemain: cari meja, pilih pemain, bermain. */
@Composable
private fun PlayerScreen(onExit: () -> Unit) {
    val context = LocalContext.current
    val viewModel: ClientViewModel = viewModel(factory = ClientViewModel.Factory(context))
    val state by viewModel.playerState.collectAsStateWithLifecycle()
    val discovered by viewModel.discovered.collectAsStateWithLifecycle()
    val withNearbyPermissions = rememberNearbyPermissionGate()
    androidx.compose.runtime.LaunchedEffect(Unit) {
        // Jangan mulai pencarian ulang bila masih tersambung (mis. layar dibuka lagi dari notifikasi).
        if (state.phase !in ACTIVE_CLIENT_PHASES) viewModel.startDiscovery()
    }
    ClientScreen(
        state = state,
        discovered = discovered,
        onSearchAgain = { withNearbyPermissions { viewModel.startDiscovery() } },
        onConnect = viewModel::connect,
        onClaimPlayer = viewModel::claimPlayer,
        onChoosePlayerAgain = viewModel::choosePlayerAgain,
        onSendCommand = viewModel::sendCommand,
        onCancelApproval = viewModel::cancelApproval,
        onSendBill = viewModel::sendBill,
        onRespondBill = viewModel::respondBill,
        onCancelBill = viewModel::cancelBill,
        feedback = viewModel.feedback,
        announcements = viewModel.announcements,
        onExit = {
            viewModel.leave()
            onExit()
        }
    )
}
