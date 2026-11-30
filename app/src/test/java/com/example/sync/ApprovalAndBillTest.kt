package com.example.sync

import com.example.data.local.GameSessionEntity
import com.example.data.local.PlayerEntity
import com.example.data.model.GameCommand
import com.example.data.model.GameSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tahap 4: antrean persetujuan bankir & tagihan antar pemain. */
@OptIn(ExperimentalCoroutinesApi::class)
class ApprovalAndBillTest {

    private val andi = 11L
    private val budi = 12L
    private val citra = 13L

    private fun game(sessionId: Long = 1, bankrupt: Set<Long> = emptySet(), finished: Boolean = false) = GameSnapshot(
        session = GameSessionEntity(id = sessionId, createdAt = 1L, isFinished = finished, freeParkingPot = 300),
        players = listOf(andi to "Andi", budi to "Budi", citra to "Citra").mapIndexed { i, (id, name) ->
            PlayerEntity(
                id = id, sessionId = sessionId, name = name, colorIndex = i, balance = 1500,
                isBankrupt = id in bankrupt, sortOrder = i
            )
        },
        transactions = emptyList()
    )

    private class Phone(val session: ClientSession, val endpoint: String) {
        val feedback = mutableListOf<CommandFeedback>()
        val state get() = session.state.value
    }

    private inner class Table(val test: TestScope) {
        val network = FakeNetwork()
        val repository = FakeGameRepository(game())
        val scope = CoroutineScope(StandardTestDispatcher(test.testScheduler))
        val host = HostSession(repository, network.host, scope)
        private var nextId = 0

        init {
            host.open("Meja")
            test.advanceUntilIdle()
        }

        val hostState get() = host.state.value

        fun phone(playerId: Long): Phone {
            val endpoint = "c$playerId"
            val session = ClientSession(
                network.newClient(endpoint), "$endpoint-device", "HP $endpoint", scope,
                newRequestId = { "id-${nextId++}" }
            )
            val phone = Phone(session, endpoint)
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

    // ---------- Persetujuan bankir ----------

    @Test
    fun `pass go waits in the banker queue and runs when approved`() = runTest {
        val table = Table(this)
        val budiPhone = table.phone(budi)

        budiPhone.session.sendCommand(GameCommand.PassGo(budi))
        advanceUntilIdle()
        assertTrue(table.repository.executed.isEmpty())
        val request = table.hostState.pendingApprovals.single()
        assertEquals(budi, request.playerId)
        // HP pemain ikut melihat permintaannya sedang menunggu, dan tetap bisa membayar hal lain
        assertNotNull(budiPhone.state.myPendingApproval)
        assertTrue(budiPhone.state.canSendCommands)
        assertEquals("Menunggu persetujuan bankir", budiPhone.feedback.last().message)

        table.host.approve(request.id)
        advanceUntilIdle()
        assertEquals(listOf(GameCommand.PassGo(budi)), table.repository.executed)
        assertTrue(table.hostState.pendingApprovals.isEmpty())
        assertNull(budiPhone.state.myPendingApproval)
        assertTrue(budiPhone.feedback.last().success)
        assertTrue(budiPhone.feedback.last().message.startsWith("Disetujui bankir"))
    }

    @Test
    fun `rejected request is not executed and the player is told`() = runTest {
        val table = Table(this)
        val phone = table.phone(budi)
        phone.session.sendCommand(GameCommand.BankTransaction(budi, isPayingBank = false, amount = 100, note = "Dana Umum"))
        advanceUntilIdle()

        table.host.reject(table.hostState.pendingApprovals.single().id)
        advanceUntilIdle()
        assertTrue(table.repository.executed.isEmpty())
        assertFalse(phone.feedback.last().success)
        assertEquals("Permintaan ditolak oleh bankir", phone.feedback.last().message)
    }

    @Test
    fun `player can cancel a waiting request`() = runTest {
        val table = Table(this)
        val phone = table.phone(budi)
        phone.session.sendCommand(GameCommand.ClaimFreeParking(budi))
        advanceUntilIdle()

        phone.session.cancelApproval(phone.state.myPendingApproval!!.id)
        advanceUntilIdle()
        assertTrue(table.hostState.pendingApprovals.isEmpty())
        assertNull(phone.state.myPendingApproval)
        assertEquals("Permintaan dibatalkan", phone.feedback.last().message)
    }

    @Test
    fun `another phone cannot cancel someone else's request`() = runTest {
        val table = Table(this)
        val budiPhone = table.phone(budi)
        val andiPhone = table.phone(andi)
        budiPhone.session.sendCommand(GameCommand.PassGo(budi))
        advanceUntilIdle()

        andiPhone.session.cancelApproval(table.hostState.pendingApprovals.single().id)
        advanceUntilIdle()
        assertEquals(1, table.hostState.pendingApprovals.size)
    }

    @Test
    fun `waiting request survives a reconnect and the answer still arrives`() = runTest {
        val table = Table(this)
        val phone = table.phone(budi)
        phone.session.sendCommand(GameCommand.PassGo(budi))
        advanceUntilIdle()

        table.network.disconnect(phone.endpoint)
        advanceUntilIdle() // sambung ulang otomatis
        assertEquals(ClientPhase.PLAYING, phone.state.phase)
        assertNotNull(phone.state.myPendingApproval)

        table.host.approve(table.hostState.pendingApprovals.single().id)
        advanceUntilIdle()
        assertEquals(1, table.repository.executed.size)
        assertTrue(phone.feedback.last().success)
    }

    @Test
    fun `approving while the phone is away still updates its state after reconnect`() = runTest {
        val table = Table(this)
        val phone = table.phone(budi)
        phone.session.sendCommand(GameCommand.PassGo(budi))
        advanceUntilIdle()
        val requestId = table.hostState.pendingApprovals.single().id

        table.network.host.stop() // meja tak terlihat sementara
        table.network.disconnect(phone.endpoint)
        table.host.approve(requestId)
        table.network.host.startAdvertising("Meja")
        advanceUntilIdle()

        assertEquals(1, table.repository.executed.size)
        assertEquals(ClientPhase.PLAYING, phone.state.phase)
        assertNull(phone.state.myPendingApproval)
    }

    @Test
    fun `new game and bankruptcy clear waiting requests`() = runTest {
        val table = Table(this)
        val phone = table.phone(budi)
        phone.session.sendCommand(GameCommand.PassGo(budi))
        advanceUntilIdle()

        table.repository.state.value = game(bankrupt = setOf(budi))
        advanceUntilIdle()
        assertTrue(table.hostState.pendingApprovals.isEmpty())
        assertEquals("Permintaan tidak berlaku lagi", phone.feedback.last().message)
    }

    // ---------- Tagihan ----------

    @Test
    fun `bill is sent, paid by the debtor and settled as a transfer`() = runTest {
        val table = Table(this)
        val andiPhone = table.phone(andi)
        val budiPhone = table.phone(budi)

        andiPhone.session.sendBill(budi, 200, "Sewa Jl. Merdeka")
        advanceUntilIdle()
        assertEquals("Tagihan $200 dikirim ke Budi", andiPhone.feedback.last().message)
        assertEquals("Andi menagih $200 (Sewa Jl. Merdeka)", budiPhone.feedback.last().message)
        val bill = budiPhone.state.incomingBills.single()
        assertEquals(bill, andiPhone.state.outgoingBills.single())
        assertTrue(table.repository.executed.isEmpty())

        budiPhone.session.respondBill(bill.id, pay = true)
        advanceUntilIdle()
        assertEquals(listOf(GameCommand.Transfer(budi, andi, 200, "Sewa Jl. Merdeka")), table.repository.executed)
        assertTrue(table.hostState.openBills.isEmpty())
        assertTrue(budiPhone.state.incomingBills.isEmpty())
        assertEquals("Budi membayar tagihan $200", andiPhone.feedback.last().message)
        assertEquals("Tagihan $200 dari Andi lunas", budiPhone.feedback.last().message)
    }

    @Test
    fun `declined bill is not paid and the creditor is told`() = runTest {
        val table = Table(this)
        val andiPhone = table.phone(andi)
        val budiPhone = table.phone(budi)
        andiPhone.session.sendBill(budi, 200, "")
        advanceUntilIdle()

        budiPhone.session.respondBill(budiPhone.state.incomingBills.single().id, pay = false)
        advanceUntilIdle()
        assertTrue(table.repository.executed.isEmpty())
        assertTrue(table.hostState.openBills.isEmpty())
        assertEquals(CommandFeedback("Budi menolak tagihan $200", success = false), andiPhone.feedback.last())
    }

    @Test
    fun `failed payment keeps the bill open`() = runTest {
        val table = Table(this)
        val andiPhone = table.phone(andi)
        val budiPhone = table.phone(budi)
        andiPhone.session.sendBill(budi, 5000, "Hotel")
        advanceUntilIdle()
        table.repository.nextFailure = "Saldo Budi tidak mencukupi"

        budiPhone.session.respondBill(budiPhone.state.incomingBills.single().id, pay = true)
        advanceUntilIdle()
        assertEquals(1, table.hostState.openBills.size)
        assertEquals(CommandFeedback("Saldo Budi tidak mencukupi", success = false), budiPhone.feedback.last())
    }

    @Test
    fun `only the debtor can pay a bill`() = runTest {
        val table = Table(this)
        val andiPhone = table.phone(andi)
        table.phone(budi)
        val citraPhone = table.phone(citra)
        andiPhone.session.sendBill(budi, 200, "")
        advanceUntilIdle()
        val billId = table.hostState.openBills.single().id

        citraPhone.session.respondBill(billId, pay = true)
        andiPhone.session.respondBill(billId, pay = true)
        advanceUntilIdle()
        assertTrue(table.repository.executed.isEmpty())
        assertEquals(1, table.hostState.openBills.size)
    }

    @Test
    fun `creditor can cancel a bill`() = runTest {
        val table = Table(this)
        val andiPhone = table.phone(andi)
        val budiPhone = table.phone(budi)
        andiPhone.session.sendBill(budi, 200, "")
        advanceUntilIdle()

        andiPhone.session.cancelBill(andiPhone.state.outgoingBills.single().id)
        advanceUntilIdle()
        assertTrue(table.hostState.openBills.isEmpty())
        assertEquals("Andi membatalkan tagihannya", budiPhone.feedback.last().message)
    }

    @Test
    fun `invalid bills are refused`() = runTest {
        val table = Table(this)
        table.repository.state.value = game(bankrupt = setOf(citra))
        val andiPhone = table.phone(andi)

        andiPhone.session.sendBill(andi, 100, "")
        advanceUntilIdle()
        andiPhone.session.sendBill(citra, 100, "")
        advanceUntilIdle()
        andiPhone.session.sendBill(budi, 0, "")
        advanceUntilIdle()
        assertTrue(table.hostState.openBills.isEmpty())
        assertEquals(3, andiPhone.feedback.size)
        assertTrue(andiPhone.feedback.none { it.success })
    }

    @Test
    fun `finished game clears open bills`() = runTest {
        val table = Table(this)
        val andiPhone = table.phone(andi)
        andiPhone.session.sendBill(budi, 150, "")
        advanceUntilIdle()

        table.repository.state.value = game(finished = true)
        advanceUntilIdle()
        assertTrue(table.hostState.openBills.isEmpty())
        assertTrue(andiPhone.state.outgoingBills.isEmpty())
    }

    @Test
    fun `stage 4 messages survive encode and decode`() {
        val messages: List<ClientMessage> = listOf(
            ClientMessage.CancelRequest("r1"),
            ClientMessage.SendBill("b1", 12, 200, "Sewa"),
            ClientMessage.RespondBill("b1", pay = true),
            ClientMessage.CancelBill("b1")
        )
        messages.forEach { assertEquals(it, ProtocolCodec.decodeClientMessage(ProtocolCodec.encode(it))) }
        val update = HostMessage.SnapshotUpdate(
            revision = 1,
            snapshot = null,
            pendingApprovals = listOf(ApprovalRequest("r1", 12, GameCommand.PassGo(12))),
            openBills = listOf(Bill("b1", 11, 12, 200, "Sewa"))
        )
        assertEquals(update, ProtocolCodec.decodeHostMessage(ProtocolCodec.encode(update)))
        val notice = HostMessage.Notice("Halo", success = false)
        assertEquals(notice, ProtocolCodec.decodeHostMessage(ProtocolCodec.encode(notice)))
    }
}
