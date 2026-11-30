package com.example.service

import com.example.data.local.GameSessionEntity
import com.example.data.local.PlayerEntity
import com.example.data.model.GameCommand
import com.example.data.model.GameSnapshot
import com.example.sync.ApprovalRequest
import com.example.sync.Bill
import com.example.sync.ClientPhase
import com.example.sync.ClientState
import com.example.sync.ConnectedDevice
import com.example.sync.HostState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TableNotificationTextTest {

    private val snapshot = GameSnapshot(
        session = GameSessionEntity(id = 1, createdAt = 1L),
        players = listOf(
            PlayerEntity(id = 11, sessionId = 1, name = "Andi", colorIndex = 0, balance = 1800, sortOrder = 0),
            PlayerEntity(id = 12, sessionId = 1, name = "Budi", colorIndex = 1, balance = 0, isBankrupt = true, sortOrder = 1)
        ),
        transactions = emptyList()
    )

    @Test
    fun `service runs only while the table is in use`() {
        val idle = ClientState()
        assertFalse(isTableInUse(HostState(), idle))
        assertTrue(isTableInUse(HostState(isOpening = true), idle))
        assertTrue(isTableInUse(HostState(isOpen = true), idle))
        listOf(ClientPhase.CONNECTING, ClientPhase.CHOOSING_PLAYER, ClientPhase.PLAYING, ClientPhase.RECONNECTING)
            .forEach { assertTrue(it.name, isTableInUse(HostState(), ClientState(phase = it))) }
        listOf(ClientPhase.IDLE, ClientPhase.DISCOVERING, ClientPhase.DISCONNECTED)
            .forEach { assertFalse(it.name, isTableInUse(HostState(), ClientState(phase = it))) }
    }

    @Test
    fun `banker notification shows phones, requests and bills`() {
        val host = HostState(
            isOpen = true,
            tableName = "Meja Bankir 4821",
            devices = listOf(ConnectedDevice("e1", "HP", "1234"), ConnectedDevice("e2", "HP", "5678")),
            pendingApprovals = listOf(ApprovalRequest("r1", 11, GameCommand.PassGo(11))),
            openBills = listOf(Bill("b1", 11, 12, 200))
        )
        assertEquals(
            OngoingText("Meja Bankir 4821 terbuka", "2 HP pemain lain tersambung · 1 permintaan menunggu · 1 tagihan terbuka"),
            ongoingNotificationText(host, ClientState())
        )
        assertEquals(
            OngoingText("Meja Bankir 4821 terbuka", "0 HP pemain lain tersambung"),
            ongoingNotificationText(HostState(isOpen = true, tableName = "Meja Bankir 4821"), ClientState())
        )
    }

    @Test
    fun `player notification shows balance or connection state`() {
        val playing = ClientState(
            phase = ClientPhase.PLAYING, tableName = "Meja Bankir 4821", snapshot = snapshot, myPlayerId = 11
        )
        assertEquals(
            OngoingText("Tersambung ke Meja Bankir 4821", "Sebagai Andi · Saldo $1.800"),
            ongoingNotificationText(HostState(), playing)
        )
        assertEquals(
            "Sebagai Budi · Bangkrut",
            ongoingNotificationText(HostState(), playing.copy(myPlayerId = 12)).body
        )
        assertEquals(
            "Menyambung ulang ke Meja Bankir 4821…",
            ongoingNotificationText(HostState(), playing.copy(phase = ClientPhase.RECONNECTING)).title
        )
        assertEquals(
            "Pilih pemain Anda",
            ongoingNotificationText(HostState(), playing.copy(phase = ClientPhase.CHOOSING_PLAYER, myPlayerId = null)).body
        )
    }
}
