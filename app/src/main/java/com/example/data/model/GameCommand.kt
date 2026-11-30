package com.example.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Semua aksi yang mengubah state permainan.
 *
 * Model yang sama dipakai untuk aksi lokal (HP bankir) dan untuk permintaan yang dikirim HP pemain
 * lewat jaringan, sehingga validasi & eksekusinya hanya ada di satu tempat (host).
 */
@Serializable
sealed interface GameCommand {

    @Serializable
    @SerialName("transfer")
    data class Transfer(
        val fromPlayerId: Long,
        val toPlayerId: Long,
        val amount: Int,
        val note: String = ""
    ) : GameCommand

    @Serializable
    @SerialName("bank")
    data class BankTransaction(
        val playerId: Long,
        val isPayingBank: Boolean,
        val amount: Int,
        val note: String = ""
    ) : GameCommand

    @Serializable
    @SerialName("pass_go")
    data class PassGo(val playerId: Long) : GameCommand

    @Serializable
    @SerialName("tax")
    data class PayTax(
        val playerId: Long,
        val amount: Int,
        val note: String = ""
    ) : GameCommand

    @Serializable
    @SerialName("jail_fine")
    data class PayJailFine(
        val playerId: Long,
        val note: String = ""
    ) : GameCommand

    @Serializable
    @SerialName("claim_free_parking")
    data class ClaimFreeParking(val playerId: Long) : GameCommand

    @Serializable
    @SerialName("bankrupt")
    data class DeclareBankrupt(val playerId: Long) : GameCommand

    /** @param expectedTransactionId bila diisi, hanya batalkan transaksi ini jika masih yang terakhir. */
    @Serializable
    @SerialName("undo")
    data class UndoLast(val expectedTransactionId: Long? = null) : GameCommand

    @Serializable
    @SerialName("finish")
    data object FinishGame : GameCommand

    @Serializable
    @SerialName("reopen")
    data object ReopenGame : GameCommand
}

/**
 * Hasil eksekusi [GameCommand].
 *
 * @param undoableTransactionId id transaksi yang baru tercatat (untuk tombol "Batalkan");
 * null untuk perintah yang tidak mencatat transaksi baru (undo, akhiri, buka kembali).
 */
@Serializable
data class CommandResult(
    val message: String,
    val undoableTransactionId: Long? = null
)
