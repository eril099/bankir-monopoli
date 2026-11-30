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

/** Aksi dari HP pemain yang melibatkan pihak lain: uang masuk (persetujuan bankir) atau tagihan. */
enum class ClientRequestAction(val title: String) {
    PASS_GO("Lewat Start"),
    RECEIVE_BANK("Terima dari Bank"),
    CLAIM_PARKING("Klaim Parkir Bebas"),
    BILL("Tagih Pemain")
}

private const val MAX_AMOUNT_DIGITS = 7

/**
 * Dialog permintaan dari HP pemain.
 * - Uang masuk → [onRequest] dengan [GameCommand]; dijalankan setelah bankir menyetujui.
 * - Tagihan → [onBill]; pemain yang ditagih membayar/menolak dari HP-nya.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClientRequestDialog(
    action: ClientRequestAction,
    me: PlayerEntity,
    players: List<PlayerEntity>,
    session: GameSessionEntity,
    onRequest: (GameCommand) -> Unit,
    onBill: (toPlayerId: Long, amount: Int, note: String) -> Unit,
    onDismiss: () -> Unit,
    /** false untuk bankir: uang masuknya langsung jalan. */
    needsApproval: Boolean = true
) {
    val approvalNote = if (needsApproval) " Bankir perlu menyetujui." else ""
    val debtors = players.filter { it.id != me.id && !it.isBankrupt }
    var debtorId by rememberSaveable { mutableStateOf(debtors.singleOrNull()?.id) }
    var amountText by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val needsAmount = action == ClientRequestAction.RECEIVE_BANK || action == ClientRequestAction.BILL

    fun submit() {
        val amount = amountText.toIntOrNull() ?: 0
        error = when {
            action == ClientRequestAction.BILL && debtorId == null -> "Pilih pemain yang ditagih"
            needsAmount && amount <= 0 -> "Isi nominal lebih dari $0"
            action == ClientRequestAction.CLAIM_PARKING && session.freeParkingPot <= 0 -> "Pot Parkir Bebas masih kosong"
            else -> null
        }
        if (error != null) return
        when (action) {
            ClientRequestAction.PASS_GO -> onRequest(GameCommand.PassGo(me.id))
            ClientRequestAction.RECEIVE_BANK ->
                onRequest(GameCommand.BankTransaction(me.id, isPayingBank = false, amount = amount, note = note))
            ClientRequestAction.CLAIM_PARKING -> onRequest(GameCommand.ClaimFreeParking(me.id))
            ClientRequestAction.BILL -> onBill(debtorId!!, amount, note)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(action.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (action) {
                    ClientRequestAction.PASS_GO -> Text(
                        "Terima bonus Lewat Start ${formatDollar(session.passGoBonus)}?$approvalNote",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    ClientRequestAction.CLAIM_PARKING -> Text(
                        "Klaim Pot Parkir Bebas ${formatDollar(session.freeParkingPot)}?$approvalNote",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    ClientRequestAction.RECEIVE_BANK -> Text(
                        "Isi alasannya di catatan, mis. \"Kartu Dana Umum\".$approvalNote",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    ClientRequestAction.BILL -> {
                        Text("Tagih ke", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            debtors.forEach { player ->
                                FilterChip(
                                    selected = debtorId == player.id,
                                    onClick = { debtorId = player.id; error = null },
                                    label = { Text(player.name) },
                                    modifier = Modifier.testTag("bill_debtor_${player.id}")
                                )
                            }
                        }
                    }
                }
                if (needsAmount) {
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
                            .testTag("client_request_amount")
                    )
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it.take(80) },
                        label = {
                            Text(if (action == ClientRequestAction.BILL) "Untuk apa? (mis. Sewa Jl. Merdeka)" else "Catatan")
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(onClick = ::submit, modifier = Modifier.testTag("client_request_confirm")) {
                Text(
                    when {
                        action == ClientRequestAction.BILL -> "Kirim Tagihan"
                        needsApproval -> "Minta"
                        else -> "Terima"
                    }
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } }
    )
}
