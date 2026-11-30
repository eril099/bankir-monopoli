package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.GameSessionEntity
import com.example.data.local.PlayerEntity
import com.example.data.model.GameCommand
import com.example.sync.ApprovalRequest
import com.example.sync.HostState

/** Teks permintaan untuk bankir, mis. "Budi: Lewat Start (+$200)". */
fun approvalText(request: ApprovalRequest, players: List<PlayerEntity>, session: GameSessionEntity?): String {
    val who = players.firstOrNull { it.id == request.playerId }?.name ?: "Pemain"
    return "$who: ${approvalDescription(request.command, session)}"
}

/** Isi permintaan tanpa nama pemain, mis. "Lewat Start (+$200)". */
fun approvalDescription(command: GameCommand, session: GameSessionEntity?): String = when (command) {
    is GameCommand.PassGo -> "Lewat Start (+${formatDollar(session?.passGoBonus ?: 0)})"
    is GameCommand.BankTransaction -> buildString {
        append("Terima ${formatDollar(command.amount)} dari Bank")
        if (command.note.isNotBlank()) append(" — ${command.note}")
    }
    is GameCommand.ClaimFreeParking -> "Klaim Parkir Bebas (${formatDollar(session?.freeParkingPot ?: 0)})"
    else -> command::class.simpleName.orEmpty()
}

/** Panel di HP bankir: permintaan uang masuk dari HP pemain lain (Setujui/Tolak). */
@Composable
fun HostRequestsPanel(
    state: HostState,
    players: List<PlayerEntity>,
    session: GameSessionEntity?,
    onApprove: (String) -> Unit,
    onReject: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!state.isOpen || state.pendingApprovals.isEmpty()) return

    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = modifier
            .fillMaxWidth()
            .testTag("host_requests_panel")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .heightIn(max = 280.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            state.pendingApprovals.forEach { request ->
                Column(modifier = Modifier.testTag("approval_${request.id}")) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Minta persetujuan", style = MaterialTheme.typography.labelMedium)
                            Text(
                                approvalText(request, players, session),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                    ) {
                        OutlinedButton(onClick = { onReject(request.id) }) { Text("Tolak") }
                        Button(onClick = { onApprove(request.id) }) { Text("Setujui") }
                    }
                }
            }
        }
    }
}
