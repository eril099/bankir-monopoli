package com.example.sync

import com.example.data.local.GameSessionEntity
import com.example.data.local.PlayerEntity
import com.example.data.local.TransactionEntity
import com.example.data.model.GameCommand
import com.example.data.model.GameSnapshot
import com.example.data.model.TransactionType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bankir bermain sebagai pemain biasa di HP yang membuka meja (lewat [LocalLoopback]):
 * tampilan & aturan sama, hanya uang masuknya langsung jalan dan ia bisa undo / mengakhiri permainan.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BankerAsPlayerTest {

    private val andi = 11L // bankir (kursi 0)
    private val budi = 12L
    private val citra = 13L

    private fun game(sessionId: Long = 1, idOffset: Long = 0, transactions: List<TransactionEntity> = emptyList()) =
        GameSnapshot(
            session = GameSessionEntity(id = sessionId, createdAt = 1L, freeParkingPot = 300),
            players = listOf("Andi", "Budi", "Citra").mapIndexed { i, name ->
                PlayerEntity(
                    id = 11 + i + idOffset, sessionId = sessionId, name = name, colorIndex = i,
                    balance = 1500, sortOrder = i
                )
            },
            transactions = transactions
        )

    private inner class Table(val test: TestScope, bankerSeat: Int = 0) {
        val network = FakeNetwork()
        val loopback = LocalLoopback()
        val repository = FakeGameRepository(game())
        val scope = CoroutineScope(StandardTestDispatcher(test.testScheduler))
        val host = HostSession(repository, CompositeHostTransport(network.host, loopback), scope)
        val banker = ClientSession(LocalClientTransport(loopback) { host.state.value.tableName }, BANKER_DEVICE_ID, "HP Bankir", scope)
        val bankerFeedback = mutableListOf<CommandFeedback>()
        val bankerAnnouncements = mutableListOf<PaymentAnnouncement>()

        init {
            scope.launch { banker.feedback.collect { bankerFeedback += it } }
            scope.launch { banker.announcements.collect { bankerAnnouncements += it } }
            host.open("Meja Bankir 1234", bankerSeat)
            test.advanceUntilIdle()
            banker.connect(DiscoveredEndpoint(LOCAL_HOST_ENDPOINT, "Meja Bankir 1234"))
            test.advanceUntilIdle()
        }

        fun player(playerId: Long): ClientSession {
            val endpoint = "c$playerId"
            val session = ClientSession(network.newClient(endpoint), "$endpoint-device", "HP $endpoint", scope)
            session.startDiscovery()
            test.advanceUntilIdle()
            session.connect(session.discovered.value.single())
            test.advanceUntilIdle()
            session.claimPlayer(playerId)
            test.advanceUntilIdle()
            return session
        }
    }

    @Test
    fun `banker plays the chosen seat with the normal player view`() = runTest {
        val table = Table(this, bankerSeat = 0)
        assertEquals(ClientPhase.PLAYING, table.banker.state.value.phase)
        assertEquals(andi, table.banker.state.value.myPlayerId)
        assertEquals(3, table.banker.state.value.snapshot?.players?.size)
        // HP bankir sendiri tidak dihitung sebagai HP pemain lain
        assertTrue(table.host.state.value.remoteDevices.isEmpty())
        assertTrue(andi in table.host.state.value.playersWithPhone)
    }

    @Test
    fun `other phones cannot take the banker's player`() = runTest {
        val table = Table(this)
        val budiPhone = table.player(budi)
        budiPhone.claimPlayer(andi)
        advanceUntilIdle()
        assertEquals(budi, budiPhone.state.value.myPlayerId)
        assertEquals(andi, table.banker.state.value.myPlayerId)
        assertTrue(andi in budiPhone.state.value.claimedPlayerIds)
    }

    @Test
    fun `banker's own income runs immediately while players need approval`() = runTest {
        val table = Table(this)
        val budiPhone = table.player(budi)

        table.banker.sendCommand(GameCommand.PassGo(andi))
        advanceUntilIdle()
        assertEquals(listOf(GameCommand.PassGo(andi)), table.repository.executed)
        assertTrue(table.host.state.value.pendingApprovals.isEmpty())
        assertTrue(table.bankerFeedback.last().success)

        budiPhone.sendCommand(GameCommand.PassGo(budi))
        advanceUntilIdle()
        assertEquals(1, table.repository.executed.size)
        assertEquals(budi, table.host.state.value.pendingApprovals.single().playerId)
    }

    @Test
    fun `banker cannot act on another player's account`() = runTest {
        val table = Table(this)
        table.player(budi)
        listOf(
            GameCommand.Transfer(budi, andi, 500),
            GameCommand.BankTransaction(budi, isPayingBank = true, amount = 100),
            GameCommand.PassGo(budi),
            GameCommand.DeclareBankrupt(budi)
        ).forEach {
            table.banker.sendCommand(it)
            advanceUntilIdle()
        }
        assertTrue(table.repository.executed.isEmpty())
        assertTrue(table.bankerFeedback.none { it.success })
    }

    @Test
    fun `banker pays like everyone else`() = runTest {
        val table = Table(this)
        table.player(budi)
        table.banker.sendCommand(GameCommand.Transfer(andi, budi, 200, "Sewa"))
        advanceUntilIdle()
        assertEquals(listOf(GameCommand.Transfer(andi, budi, 200, "Sewa")), table.repository.executed)
    }

    @Test
    fun `undo and finishing the game are allowed for the banker only`() = runTest {
        val table = Table(this)
        val budiPhone = table.player(budi)
        budiPhone.sendCommand(GameCommand.UndoLast())
        advanceUntilIdle()
        assertTrue(table.repository.executed.isEmpty())

        table.banker.sendCommand(GameCommand.UndoLast())
        advanceUntilIdle()
        table.banker.sendCommand(GameCommand.FinishGame)
        advanceUntilIdle()
        assertEquals(listOf(GameCommand.UndoLast(), GameCommand.FinishGame), table.repository.executed)
    }

    @Test
    fun `banker approves player requests from the queue`() = runTest {
        val table = Table(this)
        val citraPhone = table.player(citra)
        citraPhone.sendCommand(GameCommand.ClaimFreeParking(citra))
        advanceUntilIdle()

        table.host.approve(table.host.state.value.pendingApprovals.single().id)
        advanceUntilIdle()
        assertEquals(listOf(GameCommand.ClaimFreeParking(citra)), table.repository.executed)
    }

    @Test
    fun `players are told about the banker's income and the banker about theirs`() = runTest {
        val table = Table(this)
        val budiPhone = table.player(budi)
        val budiAnnouncements = mutableListOf<PaymentAnnouncement>()
        table.scope.launch { budiPhone.announcements.collect { budiAnnouncements += it } }
        advanceUntilIdle()

        table.repository.state.value = game(
            transactions = listOf(
                TransactionEntity(id = 2, sessionId = 1, type = TransactionType.PASS_GO, fromLabel = "Bank",
                    toLabel = "Andi", toPlayerId = andi, amount = 200, timestamp = 2),
                TransactionEntity(id = 3, sessionId = 1, type = TransactionType.RECEIVE_BANK, fromLabel = "Bank",
                    toLabel = "Budi", toPlayerId = budi, amount = 100, timestamp = 3)
            )
        )
        advanceUntilIdle()
        assertEquals(listOf(2L), budiAnnouncements.map { it.transaction.id })
        assertEquals(listOf(3L), table.bankerAnnouncements.map { it.transaction.id })
    }

    @Test
    fun `new game keeps the banker at the chosen seat`() = runTest {
        val table = Table(this, bankerSeat = 0)
        val budiPhone = table.player(budi)

        // Permainan baru: id pemain berubah, bankir pindah ke kursi 2 (Citra)
        table.repository.state.value = game(sessionId = 2, idOffset = 10)
        table.host.setBankerSeat(2)
        advanceUntilIdle()
        assertEquals(23L, table.banker.state.value.myPlayerId)
        assertEquals(ClientPhase.PLAYING, table.banker.state.value.phase)
        // Pemain lain harus memilih ulang
        assertNull(budiPhone.state.value.myPlayerId)
        assertEquals(ClientPhase.CHOOSING_PLAYER, budiPhone.state.value.phase)
    }

    @Test
    fun `banker's seat cannot be released`() = runTest {
        val table = Table(this)
        table.host.releaseClaim(andi)
        advanceUntilIdle()
        assertEquals(andi, table.banker.state.value.myPlayerId)
        assertFalse(table.host.state.value.devices.none { it.playerId == andi })
    }
}
