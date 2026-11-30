package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.GameSessionEntity
import com.example.data.local.PlayerEntity
import com.example.data.model.GameCommand

/** Aksi yang boleh dilakukan langsung dari HP pemain (uang keluar dari saldo sendiri). */
enum class ClientPaymentAction(val title: String) {
    TRANSFER("Bayar ke Pemain"),
    PAY_BANK("Bayar ke Bank"),
    TAX("Bayar Pajak"),
    JAIL("Bayar Penjara")
}

private const val MAX_AMOUNT_DIGITS = 7

/**
 * Dialog pembayaran di HP pemain. Hasilnya berupa [GameCommand] yang dikirim ke HP bankir;
 * validasi akhir (saldo, status permainan) tetap dilakukan bankir.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClientPaymentDialog(
    action: ClientPaymentAction,
    me: PlayerEntity,
    players: List<PlayerEntity>,
    session: GameSessionEntity,
    onConfirm: (GameCommand) -> Unit,
    onDismiss: () -> Unit
) {
    val recipients = players.filter { it.id != me.id && !it.isBankrupt }
    var recipientId by rememberSaveable { mutableStateOf(recipients.singleOrNull()?.id) }
    var amountText by rememberSaveable {
        mutableStateOf(if (action == ClientPaymentAction.TAX) "200" else "")
    }
    var note by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    val jailDestination = if (session.jailFineToFreeParking) "Pot Parkir Bebas" else "Bank"

    fun submit() {
        if (action == ClientPaymentAction.JAIL) {
            onConfirm(GameCommand.PayJailFine(me.id))
            return
        }
        val amount = amountText.toIntOrNull() ?: 0
        error = when {
            action == ClientPaymentAction.TRANSFER && recipientId == null -> "Pilih penerima"
            amount <= 0 -> "Isi nominal lebih dari $0"
            amount > me.balance -> "Saldo Anda tidak mencukupi (${formatDollar(me.balance)})"
            else -> null
        }
        if (error != null) return
        onConfirm(
            when (action) {
                ClientPaymentAction.TRANSFER -> GameCommand.Transfer(me.id, recipientId!!, amount, note)
                ClientPaymentAction.PAY_BANK -> GameCommand.BankTransaction(me.id, isPayingBank = true, amount = amount, note = note)
                ClientPaymentAction.TAX -> GameCommand.PayTax(me.id, amount, note)
                ClientPaymentAction.JAIL -> GameCommand.PayJailFine(me.id)
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(action.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Saldo Anda: ${formatDollar(me.balance)}",
                    style = MaterialTheme.typography.bodyMedium
                )
                when (action) {
                    ClientPaymentAction.JAIL -> Text(
                        "Bayar ${formatDollar(session.jailFineAmount)} untuk keluar penjara ke $jailDestination?",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    else -> {
                        if (action == ClientPaymentAction.TRANSFER) {
                            Text("Penerima", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                recipients.forEach { player ->
                                    FilterChip(
                                        selected = recipientId == player.id,
                                        onClick = { recipientId = player.id; error = null },
                                        label = { Text(player.name) },
                                        modifier = Modifier.testTag("client_recipient_${player.id}")
                                    )
                                }
                            }
                        }
                        if (action == ClientPaymentAction.TAX) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(200, 100).forEach { preset ->
                                    FilterChip(
                                        selected = amountText == preset.toString(),
                                        onClick = { amountText = preset.toString(); error = null },
                                        label = { Text(formatDollar(preset)) }
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = amountText,
                            onValueChange = { value ->
                                amountText = value.filter(Char::isDigit).take(MAX_AMOUNT_DIGITS)
                                error = null
                            },
                            label = { Text("Nominal ($)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("client_amount_input")
                        )
                        OutlinedTextField(
                            value = note,
                            onValueChange = { note = it.take(80) },
                            label = { Text("Catatan (opsional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(onClick = ::submit, modifier = Modifier.testTag("client_payment_confirm")) { Text("Bayar") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        }
    )
}
