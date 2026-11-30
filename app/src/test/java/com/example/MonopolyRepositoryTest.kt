package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.MonopolyDatabase
import com.example.data.local.PlayerDraft
import com.example.data.model.GameCommand
import com.example.data.model.GameSnapshot
import com.example.data.model.TransactionType
import com.example.data.repository.MonopolyRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MonopolyRepositoryTest {

    private lateinit var database: MonopolyDatabase
    private lateinit var repository: MonopolyRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, MonopolyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = MonopolyRepository(database.monopolyDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun snapshot(): GameSnapshot = repository.snapshot.first()!!

    private suspend fun run(command: GameCommand) = repository.execute(command)

    private suspend fun startTwoPlayerGame(jailFineToFreeParking: Boolean = false) {
        repository.startNewGame(
            players = listOf(PlayerDraft("Andi", 0), PlayerDraft("Budi", 1)),
            jailFineToFreeParking = jailFineToFreeParking
        ).getOrThrow()
    }

    @Test
    fun `snapshot is null before any game starts`() = runTest {
        assertNull(repository.snapshot.first())
        assertTrue(run(GameCommand.PassGo(1)).isFailure)
    }

    @Test
    fun `full monopoly transaction cycle calculates balances, free parking pot, and undo accurately`() = runTest {
        startTwoPlayerGame(jailFineToFreeParking = true)
        val (andi, budi) = snapshot().players
        assertEquals(1500, andi.balance)
        assertEquals(1500, budi.balance)

        // Andi bayar pajak $200 ke Pot Parkir Bebas
        assertTrue(run(GameCommand.PayTax(andi.id, 200, "Pajak Pendapatan")).isSuccess)
        // Budi bayar biaya penjara $50 (masuk Pot Parkir Bebas karena jailFineToFreeParking = true)
        assertTrue(run(GameCommand.PayJailFine(budi.id, "Denda Penjara")).isSuccess)
        assertEquals(250, snapshot().session.freeParkingPot)

        // Andi lewat Start (+$200) -> 1500 - 200 + 200 = 1500
        assertTrue(run(GameCommand.PassGo(andi.id)).isSuccess)
        // Budi transfer $300 ke Andi -> Budi: 1450 - 300 = 1150, Andi: 1500 + 300 = 1800
        assertTrue(run(GameCommand.Transfer(budi.id, andi.id, 300, "Sewa Hotel")).isSuccess)
        // Budi klaim Pot Parkir Bebas ($250) -> Budi: 1150 + 250 = 1400, Pot: 0
        assertTrue(run(GameCommand.ClaimFreeParking(budi.id)).isSuccess)

        var state = snapshot()
        assertEquals(1800, state.players[0].balance)
        assertEquals(1400, state.players[1].balance)
        assertEquals(0, state.session.freeParkingPot)

        // Undo klaim Parkir Bebas -> Budi kembali ke 1150, Pot kembali ke 250
        assertTrue(run(GameCommand.UndoLast()).isSuccess)
        state = snapshot()
        assertEquals(1150, state.players[1].balance)
        assertEquals(250, state.session.freeParkingPot)
        assertEquals(TransactionType.PLAYER_TRANSFER, state.transactions.first().type)
        assertEquals(5, state.transactions.size)
    }

    @Test
    fun `undo with expected id only cancels that transaction while it is still the latest`() = runTest {
        startTwoPlayerGame()
        val (andi, budi) = snapshot().players

        val first = run(GameCommand.PassGo(andi.id)).getOrThrow()
        run(GameCommand.PassGo(budi.id)).getOrThrow()

        // Transaksi pertama sudah bukan yang terakhir -> ditolak, saldo tidak berubah
        assertTrue(run(GameCommand.UndoLast(first.undoableTransactionId)).isFailure)
        val players = snapshot().players
        assertEquals(1700, players[0].balance)
        assertEquals(1700, players[1].balance)
    }

    @Test
    fun `finished game blocks transactions and undo except bankruptcy undo`() = runTest {
        startTwoPlayerGame()
        val (andi, budi) = snapshot().players

        run(GameCommand.PassGo(andi.id)).getOrThrow()
        run(GameCommand.DeclareBankrupt(budi.id)).getOrThrow()
        // Tinggal satu pemain aktif -> permainan otomatis selesai
        assertTrue(snapshot().session.isFinished)

        // Transaksi baru ditolak saat permainan selesai
        assertTrue(run(GameCommand.PassGo(andi.id)).isFailure)
        assertEquals(1700, snapshot().players[0].balance)

        // Undo bangkrut diizinkan dan membuka kembali permainan
        assertTrue(run(GameCommand.UndoLast()).isSuccess)
        var state = snapshot()
        assertFalse(state.session.isFinished)
        assertEquals(1500, state.players[1].balance)
        assertFalse(state.players[1].isBankrupt)

        // Diakhiri manual -> undo Lewat Start ditolak, lalu dibuka kembali -> boleh
        run(GameCommand.FinishGame).getOrThrow()
        assertTrue(run(GameCommand.UndoLast()).isFailure)
        assertEquals(1700, snapshot().players[0].balance)
        run(GameCommand.ReopenGame).getOrThrow()
        assertTrue(run(GameCommand.UndoLast()).isSuccess)
        state = snapshot()
        assertEquals(1500, state.players[0].balance)
    }

    @Test
    fun `transactions return undoable id but undo finish and reopen do not`() = runTest {
        startTwoPlayerGame()
        val (andi, budi) = snapshot().players

        val transfer = run(GameCommand.Transfer(andi.id, budi.id, 100)).getOrThrow()
        assertEquals(snapshot().transactions.first().id, transfer.undoableTransactionId)
        assertNull(run(GameCommand.UndoLast()).getOrThrow().undoableTransactionId)
        assertNull(run(GameCommand.FinishGame).getOrThrow().undoableTransactionId)
    }
}
