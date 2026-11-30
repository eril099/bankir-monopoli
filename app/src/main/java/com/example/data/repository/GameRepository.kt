package com.example.data.repository

import com.example.data.local.PlayerDraft
import com.example.data.model.CommandResult
import com.example.data.model.GameCommand
import com.example.data.model.GameSnapshot
import kotlinx.coroutines.flow.Flow

/**
 * Sumber state permainan untuk UI.
 *
 * Implementasi:
 * - [MonopolyRepository]: lokal, Room di HP ini (mode satu perangkat & HP bankir/host).
 * - (tahap berikutnya) klien jaringan: state datang dari HP bankir, perintah dikirim ke sana.
 */
interface GameRepository {

    /** Permainan yang sedang aktif; null bila belum ada permainan. */
    val snapshot: Flow<GameSnapshot?>

    suspend fun startNewGame(
        players: List<PlayerDraft>,
        startingBalance: Int = 1500,
        passGoBonus: Int = 200,
        jailFineAmount: Int = 50,
        jailFineToFreeParking: Boolean = false
    ): Result<Long>

    /** Jalankan [command] pada permainan aktif. */
    suspend fun execute(command: GameCommand): Result<CommandResult>
}
