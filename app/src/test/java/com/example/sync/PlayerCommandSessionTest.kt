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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tahap 3: HP pemain mengirim transaksi & tersambung ulang otomatis. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayerCommandSessionTest {

    private val andi = 11L
    private val budi = 12L

    private fun game() = GameSnapshot(
        session = GameSessionEntity(id = 1, createdAt = 1L),
        players = listOf(
            PlayerEntity(id = andi, sessionId = 1, name = "Andi", colorIndex = 0, balance = 1500, sortOrder = 0),
            PlayerEntity(id = budi, sessionId = 1, name = "Budi", colorIndex = 1, balance = 1500, sortOrder = 1)
        ),
        transactions = emptyList()
    )

    private inner class Table(val test: TestScope) {
        val network = FakeNetwork()
        val repository = FakeGameRepository(game())
        val sessionScope = CoroutineScope(StandardTestDispatcher(test.testScheduler))
        val host = HostSession(repository, network.host, sessionScope)
        private var nextId = 0

        /** Klien yang sudah bergabung & memilih [playerId]. */
        fun joinedAs(playerId: Long, endpointId: String = "c$playerId"): ClientSession {
            val client = ClientSession(
                transport = network.newClient(endpointId),
                deviceId = "$endpointId-device",
                deviceName = "HP $endpointId",
                scope = sessionScope,
                newRequestId = { "req-${nextId++}" }
            )
            client.startDiscovery()
            test.advanceUntilIdle()
            client.connect(client.discovered.value.single())
            test.advanceUntilIdle()
            client.claimPlayer(playerId)
            test.advanceUntilIdle()
            return client
        }

        fun collectFeedback(client: ClientSession): List<CommandFeedback> {
            val items = mutableListOf<CommandFeedback>()
            sessionScope.launch { client.feedback.collect { items += it } }
            test.advanceUntilIdle()
            return items
        }
    }

    private fun TestScope.openTable(): Table = Table(this).also {
        it.host.open("Meja Bankir 1234")
        advanceUntilIdle()
    }

    @Test
    fun `paying from own account is executed by the banker phone`() = runTest {
        val table = openTable()
        val client = table.joinedAs(budi)
        val feedback = table.collectFeedback(client)
        val activity = mutableListOf<String>()
        table.sessionScope.launch { table.host.playerActivity.collect { activity += it } }

        client.sendCommand(GameCommand.Transfer(budi, andi, 200, "Sewa"))
        assertEquals("req-0", client.state.value.pendingRequestId)
        assertFalse(client.state.value.canSendCommands)
        advanceUntilIdle()

        assertEquals(listOf(GameCommand.Transfer(budi, andi, 200, "Sewa")), table.repository.executed)
        assertEquals(1, feedback.size)
        assertTrue(feedback.single().success)
        assertNull(client.state.value.pendingRequestId)
        assertTrue(client.state.value.canSendCommands)
        // Transaksi yang langsung jalan tidak lagi dilaporkan khusus ke bankir (cukup lewat pengumuman)
        assertTrue(activity.isEmpty())
        // Undo hanya untuk bankir: id transaksi tidak diteruskan ke HP pemain
        val response = table.network.host.sentTo("c$budi").filterIsInstance<HostMessage.CommandResponse>().single()
        assertNull(response.undoableTransactionId)
    }

    @Test
    fun `all own-account payments are allowed`() = runTest {
        val table = openTable()
        val client = table.joinedAs(budi)
        listOf(
            GameCommand.BankTransaction(budi, isPayingBank = true, amount = 100),
            GameCommand.PayTax(budi, 200),
            GameCommand.PayJailFine(budi)
        ).forEach {
            client.sendCommand(it)
            advanceUntilIdle()
        }
        assertEquals(3, table.repository.executed.size)
    }

    @Test
    fun `paying from someone else's account is rejected`() = runTest {
        val table = openTable()
        val client = table.joinedAs(budi)
        val feedback = table.collectFeedback(client)

        client.sendCommand(GameCommand.Transfer(andi, budi, 500))
        advanceUntilIdle()
        assertTrue(table.repository.executed.isEmpty())
        assertFalse(feedback.single().success)
    }

    @Test
    fun `money coming in is not executed without the banker`() = runTest {
        val table = openTable()
        val client = table.joinedAs(budi)
        val feedback = table.collectFeedback(client)

        client.sendCommand(GameCommand.PassGo(budi))
        advanceUntilIdle()
        client.sendCommand(GameCommand.BankTransaction(budi, isPayingBank = false, amount = 1000))
        advanceUntilIdle()
        client.sendCommand(GameCommand.ClaimFreeParking(budi))
        advanceUntilIdle()
        // Tidak ada yang dijalankan sebelum bankir menyetujui; hanya satu permintaan boleh mengantre
        assertTrue(table.repository.executed.isEmpty())
        assertEquals(1, table.host.state.value.pendingApprovals.size)
        assertEquals(GameCommand.PassGo(budi), table.host.state.value.pendingApprovals.single().command)
        assertEquals(3, feedback.size)
        assertEquals(listOf(true, false, false), feedback.map { it.success })
    }

    @Test
    fun `banker only commands are rejected from player phones`() = runTest {
        val table = openTable()
        val client = table.joinedAs(budi)
        listOf(GameCommand.UndoLast(), GameCommand.FinishGame, GameCommand.ReopenGame, GameCommand.DeclareBankrupt(andi)).forEach {
            client.sendCommand(it)
            advanceUntilIdle()
        }
        assertTrue(table.repository.executed.isEmpty())
    }

    @Test
    fun `players declare their own bankruptcy`() = runTest {
        val table = openTable()
        val client = table.joinedAs(budi)
        client.sendCommand(GameCommand.DeclareBankrupt(budi))
        advanceUntilIdle()
        assertEquals(listOf(GameCommand.DeclareBankrupt(budi)), table.repository.executed)
    }

    @Test
    fun `validation errors from the banker phone reach the player`() = runTest {
        val table = openTable()
        val client = table.joinedAs(budi)
        val feedback = table.collectFeedback(client)
        table.repository.nextFailure = "Saldo Budi tidak mencukupi"

        client.sendCommand(GameCommand.BankTransaction(budi, isPayingBank = true, amount = 99_999))
        advanceUntilIdle()
        assertEquals(CommandFeedback("Saldo Budi tidak mencukupi", success = false), feedback.single())
    }

    @Test
    fun `a repeated request id is executed only once`() = runTest {
        val table = openTable()
        table.joinedAs(budi)
        val raw = table.network.client("c$budi")
        val message = ProtocolCodec.encode(ClientMessage.SendCommand("same-id", GameCommand.PayTax(budi, 100)))

        raw.send(FakeNetwork.HOST_ENDPOINT, message)
        raw.send(FakeNetwork.HOST_ENDPOINT, message)
        advanceUntilIdle()
        assertEquals(1, table.repository.executed.size)
        val responses = table.network.host.sentTo("c$budi").filterIsInstance<HostMessage.CommandResponse>()
        assertEquals(2, responses.size)
        assertEquals(responses[0], responses[1])
    }

    @Test
    fun `only one request at a time`() = runTest {
        val table = openTable()
        val client = table.joinedAs(budi)
        client.sendCommand(GameCommand.PayTax(budi, 100))
        client.sendCommand(GameCommand.PayTax(budi, 200)) // diabaikan, masih menunggu
        advanceUntilIdle()
        assertEquals(listOf(GameCommand.PayTax(budi, 100)), table.repository.executed)
    }

    @Test
    fun `phone reconnects automatically and keeps its player`() = runTest {
        val table = openTable()
        val client = table.joinedAs(budi)

        table.network.disconnect("c$budi")
        advanceUntilIdle()
        assertEquals(ClientPhase.PLAYING, client.state.value.phase)
        assertEquals(budi, client.state.value.myPlayerId)
        assertEquals(budi, table.host.state.value.devices.single().playerId)

        // Setelah tersambung lagi, transaksi bisa dikirim
        client.sendCommand(GameCommand.PayTax(budi, 100))
        advanceUntilIdle()
        assertEquals(1, table.repository.executed.size)
    }

    @Test
    fun `reconnect gives up when the table stays away`() = runTest {
        val table = openTable()
        val client = table.joinedAs(budi)
        table.network.host.stop()
        table.network.disconnect("c$budi")
        table.test.testScheduler.runCurrent()
        // Selama menyambung ulang: saldo terakhir tetap ada, tapi transaksi dinonaktifkan
        assertEquals(ClientPhase.RECONNECTING, client.state.value.phase)
        assertFalse(client.state.value.canSendCommands)
        assertEquals(budi, client.state.value.myPlayerId)

        advanceUntilIdle()
        assertEquals(ClientPhase.DISCONNECTED, client.state.value.phase)
        assertEquals("Tidak dapat tersambung ulang ke HP bankir", client.state.value.message)
    }

    @Test
    fun `pending request fails when the connection drops`() = runTest {
        val table = openTable()
        val client = table.joinedAs(budi)
        val feedback = table.collectFeedback(client)

        // Putus sebelum host sempat memproses permintaan
        client.sendCommand(GameCommand.PayTax(budi, 100))
        table.network.disconnect("c$budi")
        table.test.testScheduler.runCurrent()
        assertNull(client.state.value.pendingRequestId)
        assertFalse(feedback.first().success)
    }

    @Test
    fun `request without an answer times out`() = runTest {
        val table = openTable()
        val client = table.joinedAs(budi)
        val feedback = table.collectFeedback(client)
        // Host berhenti memproses pesan (mis. aplikasi bankir macet)
        table.host.close()

        client.sendCommand(GameCommand.PayTax(budi, 100))
        advanceUntilIdle()
        assertNull(client.state.value.pendingRequestId)
        assertTrue(feedback.single().message.startsWith("Tidak ada jawaban"))
    }
}
