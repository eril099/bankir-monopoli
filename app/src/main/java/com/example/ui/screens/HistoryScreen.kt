package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.ReportOff
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.PlayerEntity
import com.example.data.local.TransactionEntity
import com.example.data.model.TransactionType
import com.example.ui.components.PlayerColorPalette
import com.example.ui.components.formatDollar
import com.example.ui.components.formatTimeShort
import com.example.ui.state.HistoryFilter
import com.example.ui.theme.BankBlue
import com.example.ui.theme.BankBlueBg
import com.example.ui.theme.InflowGreen
import com.example.ui.theme.InflowGreenBg
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.OutflowRed
import com.example.ui.theme.OutflowRedBg
import com.example.ui.theme.PotAmber
import com.example.ui.theme.PotAmberBg

@Composable
fun HistoryScreen(
    transactions: List<TransactionEntity>,
    players: List<PlayerEntity>,
    selectedFilter: HistoryFilter,
    selectedPlayerId: Long?,
    canUndoLast: Boolean,
    onFilterSelected: (HistoryFilter) -> Unit,
    onPlayerFilterSelected: (Long?) -> Unit,
    onUndoLast: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        // Header + Undo bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "Histori Transaksi",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = "${transactions.size} catatan ditampilkan",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            FilledTonalButton(
                onClick = onUndoLast,
                enabled = canUndoLast,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("history_undo_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Undo,
                    contentDescription = "Batalkan transaksi terakhir",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Undo")
            }
        }

        // Category filter chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HistoryFilter.entries.forEach { filter ->
                FilterChip(
                    selected = selectedFilter == filter,
                    onClick = { onFilterSelected(filter) },
                    label = { Text(filter.label) },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("history_filter_${filter.name.lowercase()}")
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Player filter chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedPlayerId == null,
                onClick = { onPlayerFilterSelected(null) },
                label = { Text("Semua Pemain") },
                modifier = Modifier.height(48.dp)
            )
            players.forEach { player ->
                val color = PlayerColorPalette.byIndex(player.colorIndex)
                FilterChip(
                    selected = selectedPlayerId == player.id,
                    onClick = { onPlayerFilterSelected(player.id) },
                    leadingIcon = {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(color.primary)
                        )
                    },
                    label = { Text(player.name) },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("history_player_filter_${player.id}")
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (transactions.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ReceiptLong,
                        contentDescription = "Tidak ada histori",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(56.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Belum ada transaksi untuk filter ini",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Catat transfer, lewat Start, pajak, atau biaya penjara dari Dasbor.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 4.dp,
                    bottom = 96.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(
                    items = transactions,
                    key = { it.id }
                ) { tx ->
                    TransactionHistoryCard(transaction = tx)
                }
            }
        }
    }
}

private data class TxVisualStyle(
    val icon: ImageVector,
    val iconTint: Color,
    val iconBg: Color,
    val amountColor: Color
)

@Composable
private fun TransactionHistoryCard(transaction: TransactionEntity) {
    val visual = when (transaction.type) {
        TransactionType.GAME_START -> TxVisualStyle(
            icon = Icons.Rounded.PlayCircle,
            iconTint = InflowGreen,
            iconBg = InflowGreenBg,
            amountColor = InflowGreen
        )
        TransactionType.PLAYER_TRANSFER -> TxVisualStyle(
            icon = Icons.Rounded.SwapHoriz,
            iconTint = BankBlue,
            iconBg = BankBlueBg,
            amountColor = BankBlue
        )
        TransactionType.PAY_BANK -> TxVisualStyle(
            icon = Icons.Rounded.AccountBalance,
            iconTint = OutflowRed,
            iconBg = OutflowRedBg,
            amountColor = OutflowRed
        )
        TransactionType.RECEIVE_BANK -> TxVisualStyle(
            icon = Icons.Rounded.AccountBalance,
            iconTint = InflowGreen,
            iconBg = InflowGreenBg,
            amountColor = InflowGreen
        )
        TransactionType.PASS_GO -> TxVisualStyle(
            icon = Icons.Rounded.Flag,
            iconTint = InflowGreen,
            iconBg = InflowGreenBg,
            amountColor = InflowGreen
        )
        TransactionType.TAX_TO_POT -> TxVisualStyle(
            icon = Icons.Rounded.Savings,
            iconTint = PotAmber,
            iconBg = PotAmberBg,
            amountColor = OutflowRed
        )
        TransactionType.JAIL_FINE -> TxVisualStyle(
            icon = Icons.Rounded.Gavel,
            iconTint = OutflowRed,
            iconBg = OutflowRedBg,
            amountColor = OutflowRed
        )
        TransactionType.CLAIM_FREE_PARKING -> TxVisualStyle(
            icon = Icons.Rounded.LocalParking,
            iconTint = PotAmber,
            iconBg = PotAmberBg,
            amountColor = InflowGreen
        )
        TransactionType.BANKRUPT -> TxVisualStyle(
            icon = Icons.Rounded.ReportOff,
            iconTint = OutflowRed,
            iconBg = OutflowRedBg,
            amountColor = OutflowRed
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tx_card_${transaction.id}"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = visual.iconBg
            ) {
                Icon(
                    imageVector = visual.icon,
                    contentDescription = transaction.type.label,
                    tint = visual.iconTint,
                    modifier = Modifier
                        .padding(10.dp)
                        .size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = transaction.type.label,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "• ${formatTimeShort(transaction.timestamp)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Text(
                    text = "${transaction.fromLabel} → ${transaction.toLabel}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (transaction.note.isNotBlank()) {
                    Text(
                        text = transaction.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Text(
                text = formatDollar(transaction.amount),
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium,
                color = visual.amountColor
            )
        }
    }
}
