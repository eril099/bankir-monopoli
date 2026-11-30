package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "players")
data class PlayerEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val sessionId: Long,
    val name: String,
    val colorIndex: Int,
    val balance: Int,
    val isBankrupt: Boolean = false,
    val sortOrder: Int
)
