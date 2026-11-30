package com.example.data.model

import com.example.data.local.GameSessionEntity
import com.example.data.local.PlayerEntity
import com.example.data.local.TransactionEntity
import kotlinx.serialization.Serializable

/**
 * Seluruh state satu permainan pada satu waktu. Ukurannya kecil (≤ 6 pemain + riwayat), jadi host
 * cukup mengirim snapshot penuh ke semua HP pemain setiap ada perubahan.
 *
 * @param players urut sesuai urutan duduk (sortOrder)
 * @param transactions terbaru lebih dulu
 */
@Serializable
data class GameSnapshot(
    val session: GameSessionEntity,
    val players: List<PlayerEntity>,
    val transactions: List<TransactionEntity>
)
