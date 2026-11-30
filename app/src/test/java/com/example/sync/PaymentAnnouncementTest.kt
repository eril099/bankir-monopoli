package com.example.sync

import com.example.data.local.GameSessionEntity
import com.example.data.local.PlayerEntity
import com.example.data.local.TransactionEntity
import com.example.data.model.GameCommand
import com.example.data.model.GameSnapshot
import com.example.data.model.TransactionType
import com.example.ui.screens.paymentAnnouncementText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pembayaran ke Bank / pajak / penjara diumumkan ke semua HP pemain. */
@OptIn(ExperimentalCoroutinesApi::class)
class PaymentAnnouncementTest {

    private val andi = 11L
    private val budi = 12L

    private fun tx(id: Long, type: TransactionType, from: Long, fromName: String, to: String, amount: Int) =
        TransactionEntity(
            id = id, sessionId = 1, type = type, fromLabel = fromName, fromPlayerId = from,
            toLabel = to, amount = amount, timestamp = id
        )

    private fun game(sessionId: Long = 1, transactions: List<TransactionEntity> = emptyList()) = GameSnapshot(
        session = GameSessionEntity(id = sessionId, createdAt = 1L),
        players = listOf(
            PlayerEntity(id = andi, sessionId = sessionId, name = "Andi", colorIndex = 0, balance = 1500, sortOrder = 0),
            PlayerEntity(id = budi, sessionId = sessionId, name = "Budi", colorIndex = 1, balance = 1500, sortOrder = 1)
        ),
        // terbaru lebih dulu, seperti dari database
        transactions = transactions.sortedByDescending { it.id }
    )

    private class Phone(val session: ClientSession) {
        val announcements = mutableListOf<PaymentAnnouncement>()
        val feedback = mutableListOf<CommandFeedback>()
    }

    private inner class Table(val test: TestScope, initial: GameSnapshot) {
        val network = FakeNetwork()
        val repository = FakeGameRepository(initial)
        val scope = CoroutineScope(StandardTestDispatcher(test.testScheduler))
        val host = HostSession(repository, network.host, scope)

        init {
            host.open("Meja")
            test.advanceUntilIdle()
        }

        fun phone(playerId: Long): Phone {
            val endpoint = "c$playerId"
            val session = ClientSession(network.newClient(endpoint), "$endpoint-device", "HP $endpoint", scope)
            val phone = Phone(session)
            scope.launch { session.announcements.collect { phone.announcements += it } }
            scope.launch { session.feedback.collect { phone.feedback += it } }
            session.startDiscovery()
            test.advanceUntilIdle()
            session.connect(session.discovered.value.single())
            test.advanceUntilIdle()
            session.claimPlayer(playerId)
            test.advanceUntilIdle()
            return phone
        }
    }

    @Test
    fun `every phone is told about bank, tax and jail payments`() = runTest {
        val history = listOf(tx(1, TransactionType.GAME_START, 0, "Bank", "2 Pemain", 1500))
        val table = Table(this, game(transactions = history))
        val andiPhone = table.phone(andi)
        val budiPhone = table.phone(budi)

        table.repository.state.value = game(
            transactions = history + listOf(
                tx(2, TransactionType.PAY_BANK, budi, "Budi", "Bank", 150),
                tx(3, TransactionType.TAX_TO_POT, budi, "Budi", "Parkir Bebas", 200),
                tx(4, TransactionType.JAIL_FINE, andi, "Andi", "Bank", 50),
                tx(5, TransactionType.PLAYER_TRANSFER, andi, "Andi", "Budi", 300),
                TransactionEntity(
                id = 6, sessionId = 1, type = TransactionType.PASS_GO, fromLabel = "Bank",
                toLabel = "Andi", toPlayerId = andi, amount = 200, timestamp = 6
            )
            )
        )
        advanceUntilIdle()

        // Pembayaran diumumkan ke semua HP; uang masuk (Lewat Start Andi, id 6) ke semua KECUALI Andi.
        // Transfer antar pemain tidak diumumkan. Urut dari yang terlama.
        assertEquals(listOf(2L, 3L, 4L), andiPhone.announcements.map { it.transaction.id })
        assertEquals(listOf(2L, 3L, 4L, 6L), budiPhone.announcements.map { it.transaction.id })
        // Penanda "milik saya" sesuai HP
        assertEquals(listOf(false, false, true), andiPhone.announcements.map { it.isMine })
        assertEquals(listOf(true, true, false, false), budiPhone.announcements.map { it.isMine })
    }

    @Test
    fun `existing history is not announced when a phone joins`() = runTest {
        val table = Table(
            this,
            game(transactions = listOf(tx(7, TransactionType.PAY_BANK, budi, "Budi", "Bank", 150)))
        )
        val phone = table.phone(andi)
        assertTrue(phone.announcements.isEmpty())
    }

    @Test
    fun `a new game is not announced`() = runTest {
        val table = Table(this, game())
        val phone = table.phone(andi)
        table.repository.state.value = game(
            sessionId = 2,
            transactions = listOf(tx(9, TransactionType.PAY_BANK, 21, "Andi", "Bank", 10))
        )
        advanceUntilIdle()
        assertTrue(phone.announcements.isEmpty())
    }

    @Test
    fun `payer phone gets no duplicate message for announced payments, but still for transfers`() = runTest {
        val table = Table(this, game())
        val phone = table.phone(budi)

        phone.session.sendCommand(GameCommand.PayTax(budi, 200))
        advanceUntilIdle()
        assertTrue("sukses pajak cukup diumumkan", phone.feedback.isEmpty())

        phone.session.sendCommand(GameCommand.Transfer(budi, andi, 100))
        advanceUntilIdle()
        assertEquals(1, phone.feedback.size)
        assertTrue(phone.feedback.single().success)
    }

    @Test
    fun `failed payments are still reported to the payer`() = runTest {
        val table = Table(this, game())
        val phone = table.phone(budi)
        table.repository.nextFailure = "Saldo Budi tidak mencukupi"

        phone.session.sendCommand(GameCommand.BankTransaction(budi, isPayingBank = true, amount = 9_999))
        advanceUntilIdle()
        assertFalse(phone.feedback.single().success)
    }

    @Test
    fun `income and bankruptcy of anyone are announced to the other phones`() = runTest {
        val table = Table(this, game())
        val andiPhone = table.phone(andi)
        val budiPhone = table.phone(budi)
        table.repository.state.value = game(
            transactions = listOf(
                TransactionEntity(id = 2, sessionId = 1, type = TransactionType.RECEIVE_BANK, fromLabel = "Bank",
                    toLabel = "Andi", toPlayerId = andi, amount = 100, timestamp = 2),
                TransactionEntity(id = 3, sessionId = 1, type = TransactionType.CLAIM_FREE_PARKING,
                    fromLabel = "Parkir Bebas", toLabel = "Andi", toPlayerId = andi, amount = 300, timestamp = 3),
                tx(4, TransactionType.BANKRUPT, budi, "Budi", "Bank", 0)
            )
        )
        advanceUntilIdle()
        assertEquals(listOf(4L), andiPhone.announcements.map { it.transaction.id })
        assertEquals(listOf(2L, 3L), budiPhone.announcements.map { it.transaction.id })
    }

    @Test
    fun `announcement text reads naturally`() {
        val payBank = tx(1, TransactionType.PAY_BANK, budi, "Budi", "Bank", 1500)
        assertEquals("Budi membayar $1.500 ke Bank", paymentAnnouncementText(PaymentAnnouncement(payBank, false)))
        assertEquals("Anda membayar $1.500 ke Bank", paymentAnnouncementText(PaymentAnnouncement(payBank, true)))
        assertEquals(
            "Andi membayar pajak $200 ke Pot Parkir Bebas",
            paymentAnnouncementText(
                PaymentAnnouncement(tx(2, TransactionType.TAX_TO_POT, andi, "Andi", "Parkir Bebas", 200), false)
            )
        )
        assertEquals(
            "Andi membayar biaya penjara $50 ke Parkir Bebas",
            paymentAnnouncementText(
                PaymentAnnouncement(tx(3, TransactionType.JAIL_FINE, andi, "Andi", "Parkir Bebas", 50), false)
            )
        )
        val passGo = TransactionEntity(id = 4, sessionId = 1, type = TransactionType.PASS_GO, fromLabel = "Bank",
            toLabel = "Andi", toPlayerId = andi, amount = 200, timestamp = 4)
        assertEquals("Andi lewat Start (+$200)", paymentAnnouncementText(PaymentAnnouncement(passGo, false)))
        assertEquals(
            "Andi menerima $100 dari Bank",
            paymentAnnouncementText(PaymentAnnouncement(passGo.copy(type = TransactionType.RECEIVE_BANK, amount = 100), false))
        )
        assertEquals(
            "Budi dinyatakan bangkrut",
            paymentAnnouncementText(PaymentAnnouncement(tx(5, TransactionType.BANKRUPT, budi, "Budi", "Bank", 0), false))
        )
    }
}
