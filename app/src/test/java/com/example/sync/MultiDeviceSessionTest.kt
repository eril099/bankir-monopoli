package com.example.sync

import com.example.data.local.GameSessionEntity
import com.example.data.local.PlayerEntity
import com.example.data.model.GameCommand
import com.example.data.model.GameSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

@OptIn(ExperimentalCoroutinesApi::class)
class MultiDeviceSessionTest {

    private fun game(sessionId: Long = 1, andiBalance: Int = 1500) = GameSnapshot(
        session = GameSessionEntity(id = sessionId, createdAt = 1L),
        players = listOf(
            PlayerEntity(id = sessionId * 10 + 1, sessionId = sessionId, name = "Andi", colorIndex = 0, balance = andiBalance, sortOrder = 0),
            PlayerEntity(id = sessionId * 10 + 2, sessionId = sessionId, name = "Budi", colorIndex = 1, balance = 1500, sortOrder = 1)
        ),
        transactions = emptyList()
    )

    private class Table(scope: TestScope, initial: GameSnapshot?) {
        val network = FakeNetwork()
        val repository = FakeGameRepository(initial)

        // advanceUntilIdle() tidak menunggu backgroundScope, jadi sesi memakai scope sendiri pada
        // scheduler test yang sama (bukan anak runTest, sehingga kolektor tanpa akhir tidak menggantung).
        val sessionScope = CoroutineScope(StandardTestDispatcher(scope.testScheduler))
        val host = HostSession(repository, network.host, sessionScope)

        fun client(endpointId: String, deviceId: String = "$endpointId-device") =
            ClientSession(network.newClient(endpointId), deviceId, "HP $endpointId", sessionScope)
    }

    /** Buka meja, sambungkan klien, tunggu sampai semua pesan terproses. */
    private fun TestScope.joinedClient(table: Table, endpointId: String, deviceId: String = "$endpointId-device"): ClientSession {
        val client = table.client(endpointId, deviceId)
        client.startDiscovery()
        advanceUntilIdle()
        client.connect(client.discovered.value.single())
        advanceUntilIdle()
        return client
    }

    @Test
    fun `player phone finds table, joins, claims a player and sees live balances`() = runTest {
        val table = Table(this, game())
        table.host.open("Meja Bankir 4821")
        advanceUntilIdle()
        assertTrue(table.host.state.value.isOpen)

        val client = joinedClient(table, "c1")
        assertEquals(ClientPhase.CHOOSING_PLAYER, client.state.value.phase)
        assertEquals("Meja Bankir 4821", client.state.value.tableName)
        assertEquals(FakeNetwork.AUTH_DIGITS, client.state.value.authDigits)
        assertEquals(2, client.state.value.snapshot?.players?.size)

        client.claimPlayer(12)
        advanceUntilIdle()
        assertEquals(ClientPhase.PLAYING, client.state.value.phase)
        assertEquals(12L, client.state.value.myPlayerId)
        assertEquals(12L, table.host.state.value.devices.single().playerId)

        // Bankir mencatat transaksi -> HP pemain langsung melihat saldo baru
        table.repository.state.value = game(andiBalance = 1700)
        advanceUntilIdle()
        assertEquals(1700, client.state.value.snapshot?.players?.first()?.balance)
    }

    @Test
    fun `a player already claimed by another phone cannot be taken`() = runTest {
        val table = Table(this, game())
        table.host.open("Meja")
        advanceUntilIdle()
        val first = joinedClient(table, "c1")
        val second = joinedClient(table, "c2")

        first.claimPlayer(11)
        advanceUntilIdle()
        assertEquals(listOf(11L), second.state.value.claimedPlayerIds)

        second.claimPlayer(11)
        advanceUntilIdle()
        assertNull(second.state.value.myPlayerId)
        assertEquals("Pemain ini sudah dipilih HP lain", second.state.value.message)
        assertEquals(11L, first.state.value.myPlayerId)
    }

    @Test
    fun `rejoining manually after giving up restores the same player`() = runTest {
        val table = Table(this, game())
        table.host.open("Meja")
        advanceUntilIdle()
        val client = joinedClient(table, "c1", deviceId = "budi-phone")
        client.claimPlayer(12)
        advanceUntilIdle()

        // Meja hilang dari jangkauan cukup lama -> sambung ulang otomatis menyerah
        table.network.host.stop()
        table.network.disconnect("c1")
        advanceUntilIdle()
        assertEquals(ClientPhase.DISCONNECTED, client.state.value.phase)
        // Snapshot terakhir tetap ada untuk ditampilkan
        assertNotNull(client.state.value.snapshot)
        assertTrue(table.host.state.value.devices.isEmpty())

        // Meja muncul lagi dengan nama sama; pemain mencari & bergabung manual
        table.network.host.startAdvertising("Meja")
        client.startDiscovery()
        advanceUntilIdle()
        client.connect(client.discovered.value.single())
        advanceUntilIdle()
        assertEquals(ClientPhase.PLAYING, client.state.value.phase)
        assertEquals(12L, client.state.value.myPlayerId)
    }

    @Test
    fun `new game on banker phone makes every phone choose again`() = runTest {
        val table = Table(this, game(sessionId = 1))
        table.host.open("Meja")
        advanceUntilIdle()
        val client = joinedClient(table, "c1")
        client.claimPlayer(11)
        advanceUntilIdle()

        table.repository.state.value = game(sessionId = 2)
        advanceUntilIdle()
        assertEquals(ClientPhase.CHOOSING_PLAYER, client.state.value.phase)
        assertNull(client.state.value.myPlayerId)
        assertTrue(client.state.value.claimedPlayerIds.isEmpty())
        assertEquals(21L, client.state.value.snapshot?.players?.first()?.id)
    }

    @Test
    fun `banker can release a claim`() = runTest {
        val table = Table(this, game())
        table.host.open("Meja")
        advanceUntilIdle()
        val client = joinedClient(table, "c1")
        client.claimPlayer(11)
        advanceUntilIdle()

        table.host.releaseClaim(11)
        advanceUntilIdle()
        assertEquals(ClientPhase.CHOOSING_PLAYER, client.state.value.phase)
        assertNull(client.state.value.myPlayerId)
        assertNull(table.host.state.value.devices.single().playerId)
    }

    @Test
    fun `incompatible app version is rejected`() = runTest {
        val table = Table(this, game())
        table.host.open("Meja")
        advanceUntilIdle()
        val raw = table.network.newClient("old")
        raw.startDiscovery()
        raw.connect(FakeNetwork.HOST_ENDPOINT, "HP lama")
        raw.send(FakeNetwork.HOST_ENDPOINT, ProtocolCodec.encode(ClientMessage.Hello(PROTOCOL_VERSION + 1, "x", "HP lama")))
        advanceUntilIdle()

        val welcome = table.network.host.sentTo("old").single() as HostMessage.Welcome
        assertFalse(welcome.accepted)
    }

    @Test
    fun `commands from a phone without a chosen player are rejected`() = runTest {
        val table = Table(this, game())
        table.host.open("Meja")
        advanceUntilIdle()
        joinedClient(table, "c1")
        val raw = table.network.newClient("c9")
        raw.connect(FakeNetwork.HOST_ENDPOINT, "HP")
        raw.send(FakeNetwork.HOST_ENDPOINT, ProtocolCodec.encode(ClientMessage.Hello(PROTOCOL_VERSION, "d9", "HP")))
        raw.send(FakeNetwork.HOST_ENDPOINT, ProtocolCodec.encode(ClientMessage.SendCommand("r1", GameCommand.PassGo(11))))
        advanceUntilIdle()

        val response = table.network.host.sentTo("c9").filterIsInstance<HostMessage.CommandResponse>().single()
        assertEquals(CommandStatus.REJECTED, response.status)
        assertTrue(table.repository.executed.isEmpty())
    }

    @Test
    fun `stale snapshot revisions are ignored by the player phone`() = runTest {
        val table = Table(this, game())
        table.host.open("Meja")
        advanceUntilIdle()
        val client = joinedClient(table, "c1")
        val latest = (table.network.host.sentTo("c1").last { it is HostMessage.SnapshotUpdate } as HostMessage.SnapshotUpdate)

        // Pesan lama tiba terlambat
        table.network.client("c1").emit(
            TransportEvent.Received(
                FakeNetwork.HOST_ENDPOINT,
                ProtocolCodec.encode(HostMessage.SnapshotUpdate(latest.revision - 1, game(andiBalance = 1)))
            )
        )
        advanceUntilIdle()
        assertEquals(1500, client.state.value.snapshot?.players?.first()?.balance)
    }

    @Test
    fun `failing to open the table reports an error`() = runTest {
        val table = Table(this, game())
        table.network.host.failAdvertising = IllegalStateException("Bluetooth mati")
        table.host.open("Meja")
        advanceUntilIdle()
        assertFalse(table.host.state.value.isOpen)
        assertEquals("Bluetooth mati", table.host.state.value.error)
    }

    @Test
    fun `closing the table disconnects player phones`() = runTest {
        val table = Table(this, game())
        table.host.open("Meja")
        advanceUntilIdle()
        val client = joinedClient(table, "c1")
        table.host.close()
        table.network.disconnect("c1")
        advanceUntilIdle()
        assertFalse(table.host.state.value.isOpen)
        assertEquals(ClientPhase.DISCONNECTED, client.state.value.phase)
    }
}
