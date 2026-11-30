package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable
import com.example.data.model.TransactionType

@Serializable
@Entity(tableName = "transactions")
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val sessionId: Long,
    val type: TransactionType,
    val fromLabel: String,
    val fromPlayerId: Long? = null,
    val toLabel: String,
    val toPlayerId: Long? = null,
    val amount: Int,
    val potDelta: Int = 0,
    val note: String = "",
    val timestamp: Long = System.currentTimeMillis()
)
