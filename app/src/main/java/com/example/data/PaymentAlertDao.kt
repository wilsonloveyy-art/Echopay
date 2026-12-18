package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PaymentAlertDao {
    @Query("SELECT * FROM payment_alerts ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<PaymentAlert>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(alert: PaymentAlert): Long

    @Query("UPDATE payment_alerts SET announcementText = :script, announced = :announced WHERE id = :id")
    suspend fun updateAnnouncement(id: Long, script: String, announced: Boolean)

    @Query("DELETE FROM payment_alerts WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM payment_alerts")
    suspend fun clearAll()

    @Query("SELECT * FROM payment_alerts WHERE timestamp >= :since ORDER BY timestamp DESC")
    suspend fun getRecentSince(since: Long): List<PaymentAlert>
}
