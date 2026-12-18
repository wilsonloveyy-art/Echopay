package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [PaymentAlert::class], version = 1, exportSchema = false)
abstract class EchoPayDatabase : RoomDatabase() {
    abstract fun paymentAlertDao(): PaymentAlertDao

    companion object {
        @Volatile
        private var instance: EchoPayDatabase? = null

        fun getInstance(context: Context): EchoPayDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    EchoPayDatabase::class.java,
                    "echopay.db"
                ).build().also { instance = it }
            }
    }
}
