package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.TypeConverter
import com.example.data.model.TransactionType
import kotlinx.coroutines.flow.Flow

class MonopolyConverters {
    @TypeConverter
    fun fromTransactionType(type: TransactionType): String = type.name

    @TypeConverter
    fun toTransactionType(value: String): TransactionType =
        TransactionType.entries.find { it.name == value } ?: TransactionType.PAY_BANK
}

data class PlayerDraft(
    val name: String,
    val colorIndex: Int
)

/** Hasil transaksi: pesan untuk pengguna + id transaksi yang tercatat (untuk undo terarah). */
data class TransactionOutcome(
    val message: String,
    val transactionId: Long
)

@Dao
interface MonopolyDao {

    @Query("SELECT * FROM game_sessions ORDER BY id DESC LIMIT 1")
    fun observeLatestSession(): Flow<GameSessionEntity?>

    @Query("SELECT * FROM players WHERE sessionId = :sessionId ORDER BY sortOrder ASC, id ASC")
    fun observePlayers(sessionId: Long): Flow<List<PlayerEntity>>

    @Query("SELECT * FROM transactions WHERE sessionId = :sessionId ORDER BY timestamp DESC, id DESC")
    fun observeTransactions(sessionId: Long): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM game_sessions ORDER BY id DESC LIMIT 1")
    suspend fun getLatestSessionOnce(): GameSessionEntity?

    @Query("SELECT * FROM game_sessions WHERE id = :sessionId")
    suspend fun getSessionById(sessionId: Long): GameSessionEntity?

    @Query("SELECT * FROM players WHERE id = :playerId")
    suspend fun getPlayerById(playerId: Long): PlayerEntity?

    @Query("SELECT * FROM players WHERE sessionId = :sessionId")
    suspend fun getPlayersOnce(sessionId: Long): List<PlayerEntity>

    @Query("SELECT * FROM transactions WHERE sessionId = :sessionId ORDER BY id DESC LIMIT 1")
    suspend fun getLatestTransaction(sessionId: Long): TransactionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: GameSessionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlayer(player: PlayerEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransaction(transaction: TransactionEntity): Long

    @Query("UPDATE players SET balance = balance + :delta WHERE id = :playerId")
    suspend fun adjustPlayerBalance(playerId: Long, delta: Int)

    @Query("UPDATE players SET balance = :balance, isBankrupt = :isBankrupt WHERE id = :playerId")
    suspend fun updatePlayerBankruptState(playerId: Long, balance: Int, isBankrupt: Boolean)

    @Query("UPDATE game_sessions SET freeParkingPot = freeParkingPot + :delta WHERE id = :sessionId")
    suspend fun adjustFreeParkingPot(sessionId: Long, delta: Int)

    @Query("UPDATE game_sessions SET isFinished = :isFinished WHERE id = :sessionId")
    suspend fun updateSessionFinished(sessionId: Long, isFinished: Boolean)

    @Query("DELETE FROM transactions WHERE id = :transactionId")
    suspend fun deleteTransactionById(transactionId: Long)

    /** Ambil sesi dan pastikan permainan belum diakhiri. */
    suspend fun requireActiveSession(sessionId: Long): GameSessionEntity {
        val session = getSessionById(sessionId)
            ?: throw IllegalStateException("Sesi permainan tidak ditemukan")
        if (session.isFinished) {
            throw IllegalStateException("Permainan sudah selesai. Buka kembali permainan untuk mencatat transaksi.")
        }
        return session
    }

    @Transaction
    suspend fun createNewGame(
        players: List<PlayerDraft>,
        startingBalance: Int,
        passGoBonus: Int,
        jailFineAmount: Int,
        jailFineToFreeParking: Boolean
    ): Long {
        val now = System.currentTimeMillis()
        val sessionId = insertSession(
            GameSessionEntity(
                freeParkingPot = 0,
                startingBalance = startingBalance,
                passGoBonus = passGoBonus,
                jailFineAmount = jailFineAmount,
                jailFineToFreeParking = jailFineToFreeParking,
                isFinished = false,
                createdAt = now
            )
        )
        players.forEachIndexed { index, draft ->
            insertPlayer(
                PlayerEntity(
                    sessionId = sessionId,
                    name = draft.name,
                    colorIndex = draft.colorIndex,
                    balance = startingBalance,
                    isBankrupt = false,
                    sortOrder = index
                )
            )
        }
        insertTransaction(
            TransactionEntity(
                sessionId = sessionId,
                type = TransactionType.GAME_START,
                fromLabel = "Bank",
                toLabel = "${players.size} Pemain",
                amount = startingBalance,
                potDelta = 0,
                note = "Modal awal masing-masing $$startingBalance",
                timestamp = now
            )
        )
        return sessionId
    }

    @Transaction
    suspend fun executePlayerTransfer(
        sessionId: Long,
        fromPlayerId: Long,
        toPlayerId: Long,
        amount: Int,
        note: String
    ): TransactionOutcome {
        requireActiveSession(sessionId)
        val fromPlayer = getPlayerById(fromPlayerId)
            ?: throw IllegalStateException("Pemain pengirim tidak ditemukan")
        val toPlayer = getPlayerById(toPlayerId)
            ?: throw IllegalStateException("Pemain penerima tidak ditemukan")
        if (fromPlayer.isBankrupt || toPlayer.isBankrupt) {
            throw IllegalStateException("Pemain yang sudah bangkrut tidak dapat bertransaksi")
        }
        if (fromPlayer.balance < amount) {
            throw IllegalStateException("Saldo ${fromPlayer.name} tidak mencukupi")
        }

        adjustPlayerBalance(fromPlayerId, -amount)
        adjustPlayerBalance(toPlayerId, amount)
        val txId = insertTransaction(
            TransactionEntity(
                sessionId = sessionId,
                type = TransactionType.PLAYER_TRANSFER,
                fromLabel = fromPlayer.name,
                fromPlayerId = fromPlayerId,
                toLabel = toPlayer.name,
                toPlayerId = toPlayerId,
                amount = amount,
                potDelta = 0,
                note = note.ifBlank { "Transfer antar pemain" }
            )
        )
        return TransactionOutcome("${fromPlayer.name} mentransfer $$amount ke ${toPlayer.name}", txId)
    }

    @Transaction
    suspend fun executeBankTransaction(
        sessionId: Long,
        playerId: Long,
        isPayingBank: Boolean,
        amount: Int,
        note: String
    ): TransactionOutcome {
        requireActiveSession(sessionId)
        val player = getPlayerById(playerId)
            ?: throw IllegalStateException("Pemain tidak ditemukan")
        if (player.isBankrupt) {
            throw IllegalStateException("Pemain yang sudah bangkrut tidak dapat bertransaksi")
        }

        if (isPayingBank) {
            if (player.balance < amount) {
                throw IllegalStateException("Saldo ${player.name} tidak mencukupi")
            }
            adjustPlayerBalance(playerId, -amount)
            val txId = insertTransaction(
                TransactionEntity(
                    sessionId = sessionId,
                    type = TransactionType.PAY_BANK,
                    fromLabel = player.name,
                    fromPlayerId = playerId,
                    toLabel = "Bank",
                    toPlayerId = null,
                    amount = amount,
                    potDelta = 0,
                    note = note.ifBlank { "Pembayaran ke Bank" }
                )
            )
            return TransactionOutcome("${player.name} membayar $$amount ke Bank", txId)
        } else {
            adjustPlayerBalance(playerId, amount)
            val txId = insertTransaction(
                TransactionEntity(
                    sessionId = sessionId,
                    type = TransactionType.RECEIVE_BANK,
                    fromLabel = "Bank",
                    fromPlayerId = null,
                    toLabel = player.name,
                    toPlayerId = playerId,
                    amount = amount,
                    potDelta = 0,
                    note = note.ifBlank { "Penerimaan dari Bank" }
                )
            )
            return TransactionOutcome("${player.name} menerima $$amount dari Bank", txId)
        }
    }

    @Transaction
    suspend fun executePassGo(
        sessionId: Long,
        playerId: Long
    ): TransactionOutcome {
        val session = requireActiveSession(sessionId)
        val player = getPlayerById(playerId)
            ?: throw IllegalStateException("Pemain tidak ditemukan")
        if (player.isBankrupt) {
            throw IllegalStateException("${player.name} sudah dinyatakan bangkrut")
        }

        val bonus = session.passGoBonus
        adjustPlayerBalance(playerId, bonus)
        val txId = insertTransaction(
            TransactionEntity(
                sessionId = sessionId,
                type = TransactionType.PASS_GO,
                fromLabel = "Bank",
                fromPlayerId = null,
                toLabel = player.name,
                toPlayerId = playerId,
                amount = bonus,
                potDelta = 0,
                note = "Bonus Lewat Start"
            )
        )
        return TransactionOutcome("${player.name} lewat Start (+$$bonus)", txId)
    }

    @Transaction
    suspend fun executeTaxToFreeParking(
        sessionId: Long,
        playerId: Long,
        amount: Int,
        note: String
    ): TransactionOutcome {
        requireActiveSession(sessionId)
        val player = getPlayerById(playerId)
            ?: throw IllegalStateException("Pemain tidak ditemukan")
        if (player.isBankrupt) {
            throw IllegalStateException("Pemain yang sudah bangkrut tidak dapat membayar pajak")
        }
        if (player.balance < amount) {
            throw IllegalStateException("Saldo ${player.name} tidak mencukupi untuk bayar pajak")
        }

        adjustPlayerBalance(playerId, -amount)
        adjustFreeParkingPot(sessionId, amount)
        val txId = insertTransaction(
            TransactionEntity(
                sessionId = sessionId,
                type = TransactionType.TAX_TO_POT,
                fromLabel = player.name,
                fromPlayerId = playerId,
                toLabel = "Parkir Bebas",
                toPlayerId = null,
                amount = amount,
                potDelta = amount,
                note = note.ifBlank { "Pajak masuk ke Pot Parkir Bebas" }
            )
        )
        return TransactionOutcome("${player.name} bayar pajak $$amount ke Pot Parkir Bebas", txId)
    }

    @Transaction
    suspend fun executeJailFine(
        sessionId: Long,
        playerId: Long,
        note: String
    ): TransactionOutcome {
        val session = requireActiveSession(sessionId)
        val player = getPlayerById(playerId)
            ?: throw IllegalStateException("Pemain tidak ditemukan")
        if (player.isBankrupt) {
            throw IllegalStateException("Pemain yang sudah bangkrut tidak dapat bertransaksi")
        }

        val fine = session.jailFineAmount
        if (player.balance < fine) {
            throw IllegalStateException("Saldo ${player.name} tidak mencukupi untuk biaya penjara")
        }

        adjustPlayerBalance(playerId, -fine)
        val toFreeParking = session.jailFineToFreeParking
        val potDelta = if (toFreeParking) fine else 0
        if (toFreeParking) {
            adjustFreeParkingPot(sessionId, fine)
        }

        val destination = if (toFreeParking) "Parkir Bebas" else "Bank"
        val txId = insertTransaction(
            TransactionEntity(
                sessionId = sessionId,
                type = TransactionType.JAIL_FINE,
                fromLabel = player.name,
                fromPlayerId = playerId,
                toLabel = destination,
                toPlayerId = null,
                amount = fine,
                potDelta = potDelta,
                note = note.ifBlank { "Biaya keluar penjara ($destination)" }
            )
        )
        return TransactionOutcome("${player.name} bayar biaya penjara $$fine ke $destination", txId)
    }

    @Transaction
    suspend fun executeClaimFreeParking(
        sessionId: Long,
        playerId: Long
    ): TransactionOutcome {
        val session = requireActiveSession(sessionId)
        val player = getPlayerById(playerId)
            ?: throw IllegalStateException("Pemain tidak ditemukan")
        if (player.isBankrupt) {
            throw IllegalStateException("Pemain yang sudah bangkrut tidak dapat mengklaim pot")
        }

        val potAmount = session.freeParkingPot
        if (potAmount <= 0) {
            throw IllegalStateException("Pot Parkir Bebas masih kosong ($0)")
        }

        adjustPlayerBalance(playerId, potAmount)
        adjustFreeParkingPot(sessionId, -potAmount)
        val txId = insertTransaction(
            TransactionEntity(
                sessionId = sessionId,
                type = TransactionType.CLAIM_FREE_PARKING,
                fromLabel = "Parkir Bebas",
                fromPlayerId = null,
                toLabel = player.name,
                toPlayerId = playerId,
                amount = potAmount,
                potDelta = -potAmount,
                note = "Hadiah uang pajak terkumpul di Parkir Bebas"
            )
        )
        return TransactionOutcome("${player.name} mengklaim Pot Parkir Bebas sebesar $$potAmount!", txId)
    }

    @Transaction
    suspend fun executeDeclareBankrupt(
        sessionId: Long,
        playerId: Long
    ): TransactionOutcome {
        requireActiveSession(sessionId)
        val player = getPlayerById(playerId)
            ?: throw IllegalStateException("Pemain tidak ditemukan")
        if (player.isBankrupt) {
            throw IllegalStateException("${player.name} sudah bangkrut")
        }

        val previousBalance = player.balance
        updatePlayerBankruptState(playerId = playerId, balance = 0, isBankrupt = true)
        val txId = insertTransaction(
            TransactionEntity(
                sessionId = sessionId,
                type = TransactionType.BANKRUPT,
                fromLabel = player.name,
                fromPlayerId = playerId,
                toLabel = "Bank",
                toPlayerId = null,
                amount = previousBalance,
                potDelta = 0,
                note = "Dinyatakan bangkrut (sisa kas $$previousBalance diserahkan)"
            )
        )

        val remainingActive = getPlayersOnce(sessionId).count { !it.isBankrupt }
        if (remainingActive <= 1) {
            updateSessionFinished(sessionId, true)
        }
        return TransactionOutcome("${player.name} dinyatakan bangkrut", txId)
    }

    /**
     * Batalkan transaksi terakhir.
     *
     * @param expectedTransactionId bila diisi (mis. dari tombol "Batalkan" di snackbar), undo hanya
     * dijalankan jika transaksi tersebut masih yang terakhir — mencegah transaksi lain yang lebih
     * baru ikut terhapus.
     */
    @Transaction
    suspend fun undoLastTransaction(
        sessionId: Long,
        expectedTransactionId: Long?
    ): String {
        val session = getSessionById(sessionId)
            ?: throw IllegalStateException("Sesi permainan tidak ditemukan")
        val latest = getLatestTransaction(sessionId)
            ?: throw IllegalStateException("Belum ada transaksi untuk dibatalkan")
        if (expectedTransactionId != null && latest.id != expectedTransactionId) {
            throw IllegalStateException("Transaksi itu sudah bukan yang terakhir, tidak dapat dibatalkan dari sini")
        }
        if (latest.type == TransactionType.GAME_START) {
            throw IllegalStateException("Catatan awal permainan tidak dapat dibatalkan")
        }
        // Pada permainan yang sudah selesai, hanya pembatalan bangkrut yang diizinkan
        // (karena itulah yang membuka kembali permainan).
        if (session.isFinished && latest.type != TransactionType.BANKRUPT) {
            throw IllegalStateException("Permainan sudah selesai. Buka kembali permainan untuk membatalkan transaksi.")
        }

        when (latest.type) {
            TransactionType.PLAYER_TRANSFER -> {
                latest.fromPlayerId?.let { adjustPlayerBalance(it, latest.amount) }
                latest.toPlayerId?.let { adjustPlayerBalance(it, -latest.amount) }
            }
            TransactionType.PAY_BANK -> {
                latest.fromPlayerId?.let { adjustPlayerBalance(it, latest.amount) }
            }
            TransactionType.RECEIVE_BANK,
            TransactionType.PASS_GO -> {
                latest.toPlayerId?.let { adjustPlayerBalance(it, -latest.amount) }
            }
            TransactionType.TAX_TO_POT,
            TransactionType.JAIL_FINE -> {
                latest.fromPlayerId?.let { adjustPlayerBalance(it, latest.amount) }
                if (latest.potDelta != 0) {
                    adjustFreeParkingPot(sessionId, -latest.potDelta)
                }
            }
            TransactionType.CLAIM_FREE_PARKING -> {
                latest.toPlayerId?.let { adjustPlayerBalance(it, -latest.amount) }
                if (latest.potDelta != 0) {
                    adjustFreeParkingPot(sessionId, -latest.potDelta)
                }
            }
            TransactionType.BANKRUPT -> {
                latest.fromPlayerId?.let {
                    updatePlayerBankruptState(
                        playerId = it,
                        balance = latest.amount,
                        isBankrupt = false
                    )
                }
                updateSessionFinished(sessionId, false)
            }
            TransactionType.GAME_START -> Unit
        }

        deleteTransactionById(latest.id)
        return "Transaksi \"${latest.type.label}\" dibatalkan"
    }
}
