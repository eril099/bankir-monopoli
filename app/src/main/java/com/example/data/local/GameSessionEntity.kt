package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "game_sessions")
data class GameSessionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val freeParkingPot: Int = 0,
    val startingBalance: Int = 1500,
    val passGoBonus: Int = 200,
    val jailFineAmount: Int = 50,
    val jailFineToFreeParking: Boolean = false,
    val isFinished: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)
