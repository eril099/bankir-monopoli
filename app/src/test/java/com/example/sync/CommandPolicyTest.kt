package com.example.sync

import com.example.data.model.GameCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandPolicyTest {

    private val me = Actor(playerId = 1)
    private val banker = Actor(playerId = 1, isBanker = true)
    private val other = 2L

    private fun decide(command: GameCommand, actor: Actor = me) = CommandPolicy.evaluate(actor, command)

    @Test
    fun `paying from own account is allowed immediately for everyone`() {
        listOf(me, banker).forEach { actor ->
            assertEquals(PolicyDecision.Allowed, decide(GameCommand.Transfer(1, other, 200), actor))
            assertEquals(PolicyDecision.Allowed, decide(GameCommand.BankTransaction(1, isPayingBank = true, amount = 150), actor))
            assertEquals(PolicyDecision.Allowed, decide(GameCommand.PayTax(1, 100), actor))
            assertEquals(PolicyDecision.Allowed, decide(GameCommand.PayJailFine(1), actor))
        }
    }

    @Test
    fun `money coming in needs banker approval for players`() {
        assertEquals(PolicyDecision.NeedsBankerApproval, decide(GameCommand.PassGo(1)))
        assertEquals(
            PolicyDecision.NeedsBankerApproval,
            decide(GameCommand.BankTransaction(1, isPayingBank = false, amount = 100))
        )
        assertEquals(PolicyDecision.NeedsBankerApproval, decide(GameCommand.ClaimFreeParking(1)))
    }

    @Test
    fun `banker's own money coming in runs immediately`() {
        assertEquals(PolicyDecision.Allowed, decide(GameCommand.PassGo(1), banker))
        assertEquals(PolicyDecision.Allowed, decide(GameCommand.BankTransaction(1, isPayingBank = false, amount = 100), banker))
        assertEquals(PolicyDecision.Allowed, decide(GameCommand.ClaimFreeParking(1), banker))
    }

    @Test
    fun `nobody may act on another player's account, not even the banker`() {
        listOf(me, banker).forEach { actor ->
            listOf(
                GameCommand.Transfer(other, 1, 500),
                GameCommand.BankTransaction(other, isPayingBank = true, amount = 100),
                GameCommand.BankTransaction(other, isPayingBank = false, amount = 100),
                GameCommand.PayTax(other, 100),
                GameCommand.PayJailFine(other),
                GameCommand.PassGo(other),
                GameCommand.ClaimFreeParking(other),
                GameCommand.DeclareBankrupt(other)
            ).forEach { assertTrue("$actor $it", decide(it, actor) is PolicyDecision.Forbidden) }
        }
    }

    @Test
    fun `players declare their own bankruptcy`() {
        assertEquals(PolicyDecision.Allowed, decide(GameCommand.DeclareBankrupt(1)))
        assertEquals(PolicyDecision.Allowed, decide(GameCommand.DeclareBankrupt(1), banker))
    }

    @Test
    fun `undo and finishing the game are banker only`() {
        listOf(GameCommand.UndoLast(), GameCommand.FinishGame, GameCommand.ReopenGame).forEach {
            assertTrue(it.toString(), decide(it) is PolicyDecision.Forbidden)
            assertEquals(it.toString(), PolicyDecision.Allowed, decide(it, banker))
        }
    }
}
