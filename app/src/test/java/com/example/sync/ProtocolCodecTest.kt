package com.example.sync

import com.example.data.local.GameSessionEntity
import com.example.data.local.PlayerEntity
import com.example.data.local.TransactionEntity
import com.example.data.model.GameCommand
import com.example.data.model.GameSnapshot
import com.example.data.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolCodecTest {

    private fun roundTrip(message: ClientMessage) =
        assertEquals(message, ProtocolCodec.decodeClientMessage(ProtocolCodec.encode(message)))

    private fun roundTrip(message: HostMessage) =
        assertEquals(message, ProtocolCodec.decodeHostMessage(ProtocolCodec.encode(message)))

    @Test
    fun `client messages survive encode and decode`() {
        roundTrip(ClientMessage.Hello(PROTOCOL_VERSION, "device-1", "HP Budi"))
        roundTrip(ClientMessage.ClaimPlayer(3))
        listOf(
            GameCommand.Transfer(1, 2, 300, "Sewa"),
            GameCommand.BankTransaction(1, isPayingBank = false, amount = 100),
            GameCommand.PassGo(1),
            GameCommand.PayTax(1, 200),
            GameCommand.PayJailFine(1),
            GameCommand.ClaimFreeParking(1),
            GameCommand.DeclareBankrupt(1),
            GameCommand.UndoLast(42),
            GameCommand.FinishGame,
            GameCommand.ReopenGame
        ).forEachIndexed { i, command -> roundTrip(ClientMessage.SendCommand("req-$i", command)) }
    }

    @Test
    fun `host messages including full snapshot survive encode and decode`() {
        val snapshot = GameSnapshot(
            session = GameSessionEntity(id = 7, freeParkingPot = 250, createdAt = 1_000L),
            players = listOf(
                PlayerEntity(id = 1, sessionId = 7, name = "Andi", colorIndex = 0, balance = 1800, sortOrder = 0),
                PlayerEntity(
                    id = 2, sessionId = 7, name = "Budi", colorIndex = 1, balance = 0,
                    isBankrupt = true, sortOrder = 1
                )
            ),
            transactions = listOf(
                TransactionEntity(
                    id = 9, sessionId = 7, type = TransactionType.PLAYER_TRANSFER,
                    fromLabel = "Budi", fromPlayerId = 2, toLabel = "Andi", toPlayerId = 1,
                    amount = 300, note = "Sewa Hotel", timestamp = 123_456L
                )
            )
        )
        roundTrip(HostMessage.Welcome(PROTOCOL_VERSION, accepted = true))
        roundTrip(HostMessage.ClaimResult(2, accepted = false, reason = "Sudah dipakai HP lain"))
        roundTrip(HostMessage.SnapshotUpdate(3, snapshot, claimedPlayerIds = listOf(1)))
        roundTrip(HostMessage.SnapshotUpdate(4, null))
        roundTrip(HostMessage.ClaimRevoked("Dilepas bankir"))
        roundTrip(HostMessage.CommandResponse("req-1", CommandStatus.PENDING_APPROVAL, "Menunggu bankir"))
    }

    @Test
    fun `default valued fields like timestamp are transmitted, not regenerated`() {
        val tx = TransactionEntity(
            sessionId = 1, type = TransactionType.PASS_GO, fromLabel = "Bank", toLabel = "Andi",
            amount = 200, timestamp = 5L
        )
        val message = HostMessage.SnapshotUpdate(1, GameSnapshot(GameSessionEntity(createdAt = 5L), emptyList(), listOf(tx)))
        val json = ProtocolCodec.encode(message).decodeToString()
        assertTrue(json, json.contains("\"timestamp\":5"))
        assertTrue(json, json.contains("\"createdAt\":5"))
    }

    @Test
    fun `unknown fields from a newer app version are ignored`() {
        val json = """{"type":"claim_player","playerId":4,"futureField":"x"}"""
        assertEquals(ClientMessage.ClaimPlayer(4), ProtocolCodec.decodeClientMessage(json.encodeToByteArray()))
    }
}
