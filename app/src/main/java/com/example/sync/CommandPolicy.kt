package com.example.sync

import com.example.data.model.GameCommand

/**
 * Siapa yang mengirim perintah: selalu seorang pemain lewat HP-nya sendiri.
 *
 * @param isBanker true untuk pemain yang menjadi bankir (HP yang membuka meja).
 */
data class Actor(val playerId: Long, val isBanker: Boolean = false)

sealed interface PolicyDecision {
    data object Allowed : PolicyDecision
    data object NeedsBankerApproval : PolicyDecision
    data class Forbidden(val reason: String) : PolicyDecision
}

/**
 * Aturan izin. Tidak ada yang boleh bertransaksi atas rekening pemain lain — termasuk bankir.
 *
 * | Aksi (atas rekening sendiri)                          | Pemain biasa          | Bankir   |
 * |-------------------------------------------------------|-----------------------|----------|
 * | Bayar: transfer, Bank, pajak, penjara                 | langsung              | langsung |
 * | Uang masuk: Lewat Start, terima Bank, Parkir Bebas    | persetujuan bankir    | langsung |
 * | Nyatakan diri bangkrut                                | langsung              | langsung |
 * | Undo, akhiri / buka kembali permainan                 | ditolak               | langsung |
 */
object CommandPolicy {

    private const val NOT_YOUR_ACCOUNT = "Anda hanya dapat bertransaksi dari rekening sendiri"
    private const val BANKER_ONLY = "Hanya bankir yang dapat melakukan aksi ini"

    fun evaluate(actor: Actor, command: GameCommand): PolicyDecision {
        fun own(playerId: Long, decision: PolicyDecision) =
            if (playerId == actor.playerId) decision else PolicyDecision.Forbidden(NOT_YOUR_ACCOUNT)

        val income = if (actor.isBanker) PolicyDecision.Allowed else PolicyDecision.NeedsBankerApproval
        val bankerOnly = if (actor.isBanker) PolicyDecision.Allowed else PolicyDecision.Forbidden(BANKER_ONLY)

        return when (command) {
            is GameCommand.Transfer -> own(command.fromPlayerId, PolicyDecision.Allowed)
            is GameCommand.BankTransaction ->
                own(command.playerId, if (command.isPayingBank) PolicyDecision.Allowed else income)
            is GameCommand.PayTax -> own(command.playerId, PolicyDecision.Allowed)
            is GameCommand.PayJailFine -> own(command.playerId, PolicyDecision.Allowed)
            is GameCommand.PassGo -> own(command.playerId, income)
            is GameCommand.ClaimFreeParking -> own(command.playerId, income)
            is GameCommand.DeclareBankrupt -> own(command.playerId, PolicyDecision.Allowed)
            is GameCommand.UndoLast,
            GameCommand.FinishGame,
            GameCommand.ReopenGame -> bankerOnly
        }
    }
}
