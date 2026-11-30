package com.example.data.repository

import com.example.data.local.MonopolyDao
import com.example.data.local.PlayerDraft
import com.example.data.local.TransactionOutcome
import com.example.data.model.CommandResult
import com.example.data.model.GameCommand
import com.example.data.model.GameSnapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

/** [GameRepository] lokal berbasis Room: sumber kebenaran di HP ini. */
class MonopolyRepository(private val dao: MonopolyDao) : GameRepository {

    @OptIn(ExperimentalCoroutinesApi::class)
    override val snapshot: Flow<GameSnapshot?> = dao.observeLatestSession().flatMapLatest { session ->
        if (session == null) {
            flowOf(null)
        } else {
            combine(
                dao.observePlayers(session.id),
                dao.observeTransactions(session.id)
            ) { players, transactions -> GameSnapshot(session, players, transactions) }
        }
    }

    override suspend fun startNewGame(
        players: List<PlayerDraft>,
        startingBalance: Int,
        passGoBonus: Int,
        jailFineAmount: Int,
        jailFineToFreeParking: Boolean
    ): Result<Long> = runCatching {
        require(players.size in 2..6) { "Jumlah pemain harus antara 2 sampai 6 orang" }
        require(players.all { it.name.isNotBlank() }) { "Semua nama pemain harus diisi" }
        dao.createNewGame(
            players = players.map { it.copy(name = it.name.trim()) },
            startingBalance = startingBalance,
            passGoBonus = passGoBonus,
            jailFineAmount = jailFineAmount,
            jailFineToFreeParking = jailFineToFreeParking
        )
    }

    override suspend fun execute(command: GameCommand): Result<CommandResult> = runCatching {
        val sessionId = dao.getLatestSessionOnce()?.id
            ?: throw IllegalStateException("Belum ada permainan yang berjalan")
        when (command) {
            is GameCommand.Transfer -> {
                require(command.fromPlayerId != command.toPlayerId) { "Pengirim dan penerima harus berbeda" }
                requirePositive(command.amount)
                dao.executePlayerTransfer(
                    sessionId, command.fromPlayerId, command.toPlayerId, command.amount, command.note.trim()
                ).toResult()
            }
            is GameCommand.BankTransaction -> {
                requirePositive(command.amount)
                dao.executeBankTransaction(
                    sessionId, command.playerId, command.isPayingBank, command.amount, command.note.trim()
                ).toResult()
            }
            is GameCommand.PassGo -> dao.executePassGo(sessionId, command.playerId).toResult()
            is GameCommand.PayTax -> {
                require(command.amount > 0) { "Nominal pajak harus lebih dari $0" }
                dao.executeTaxToFreeParking(sessionId, command.playerId, command.amount, command.note.trim())
                    .toResult()
            }
            is GameCommand.PayJailFine ->
                dao.executeJailFine(sessionId, command.playerId, command.note.trim()).toResult()
            is GameCommand.ClaimFreeParking ->
                dao.executeClaimFreeParking(sessionId, command.playerId).toResult()
            is GameCommand.DeclareBankrupt ->
                dao.executeDeclareBankrupt(sessionId, command.playerId).toResult()
            is GameCommand.UndoLast ->
                CommandResult(dao.undoLastTransaction(sessionId, command.expectedTransactionId))
            GameCommand.FinishGame -> {
                dao.updateSessionFinished(sessionId, true)
                CommandResult("Permainan diakhiri")
            }
            GameCommand.ReopenGame -> {
                dao.updateSessionFinished(sessionId, false)
                CommandResult("Permainan dibuka kembali")
            }
        }
    }

    private fun requirePositive(amount: Int) {
        require(amount > 0) { "Nominal transaksi harus lebih dari $0" }
    }

    private fun TransactionOutcome.toResult() = CommandResult(message, transactionId)
}
