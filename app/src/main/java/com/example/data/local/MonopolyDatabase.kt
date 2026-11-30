package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        GameSessionEntity::class,
        PlayerEntity::class,
        TransactionEntity::class
    ],
    // Saat menaikkan version: tambahkan Migration lewat addMigrations(...) agar data permainan
    // pengguna lama tidak hilang / aplikasi tidak crash. Skema tiap versi diekspor ke app/schemas.
    version = 1,
    exportSchema = true
)
@TypeConverters(MonopolyConverters::class)
abstract class MonopolyDatabase : RoomDatabase() {
    abstract fun monopolyDao(): MonopolyDao

    companion object {
        @Volatile
        private var INSTANCE: MonopolyDatabase? = null

        fun getInstance(context: Context): MonopolyDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MonopolyDatabase::class.java,
                    "bankir_monopoli.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
