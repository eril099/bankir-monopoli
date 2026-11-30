package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.PlayerEntity
import com.example.ui.theme.GoldContainer
import com.example.ui.theme.GoldOnContainer
import com.example.ui.theme.GoldSecondary
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun GameFinishedBanner(
    players: List<PlayerEntity>,
    onStartNewGame: () -> Unit,
    onContinuePlaying: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ranked = players.sortedWith(
        compareBy<PlayerEntity> { it.isBankrupt }.thenByDescending { it.balance }
    )
    val winner = ranked.firstOrNull()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("game_finished_banner"),
        shape = MaterialTheme.shapes.large,
        color = GoldContainer
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(GoldSecondary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.EmojiEvents,
                        contentDescription = "Pemenang",
                        tint = GoldOnContainer
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Permainan Selesai!",
                        style = MaterialTheme.typography.titleLarge,
                        color = GoldOnContainer
                    )
                    if (winner != null) {
                        Text(
                            text = "Pemenang: ${winner.name} (${formatDollar(winner.balance)})",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = GoldOnContainer
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            ranked.forEachIndexed { idx, player ->
                val color = PlayerColorPalette.byIndex(player.colorIndex)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "#${idx + 1}",
                            style = MaterialTheme.typography.labelLarge,
                            color = GoldOnContainer,
                            modifier = Modifier.width(28.dp)
                        )
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(color.primary)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (player.isBankrupt) "${player.name} (Bangkrut)" else player.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = GoldOnContainer
                        )
                    }
                    Text(
                        text = formatDollar(player.balance),
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        color = GoldOnContainer
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TextButton(
                    onClick = onContinuePlaying,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Lanjut Main", color = GoldOnContainer)
                }
                Button(
                    onClick = onStartNewGame,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Main Lagi")
                }
            }
        }
    }
}

@Composable
fun BankruptConfirmDialog(
    player: PlayerEntity,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nyatakan Bangkrut?") },
        text = {
            Text(
                "${player.name} memiliki saldo ${formatDollar(player.balance)}. Jika dinyatakan bangkrut, sisa saldo menjadi $0 dan pemain tidak bisa bertransaksi lagi (bisa di-Undo jika keliru)."
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.testTag("confirm_bankrupt_button")
            ) {
                Text("Ya, Bangkrut", color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}

@Composable
fun FinishGameConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Akhiri Permainan?") },
        text = {
            Text("Peringkat pemenang akan dihitung berdasarkan saldo tertinggi saat ini. Anda tetap bisa melihat seluruh histori transaksi.")
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.testTag("confirm_finish_game_button")
            ) {
                Text("Akhiri Permainan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}
