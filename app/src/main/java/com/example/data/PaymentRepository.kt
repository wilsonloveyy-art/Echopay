package com.example.data

import kotlinx.coroutines.flow.Flow

class PaymentRepository(private val dao: PaymentAlertDao) {
    val allAlerts: Flow<List<PaymentAlert>> = dao.observeAll()

    suspend fun insert(alert: PaymentAlert): Long = dao.insert(alert)

    suspend fun updateAnnouncement(id: Long, script: String, announced: Boolean) =
        dao.updateAnnouncement(id, script, announced)

    suspend fun deleteById(id: Long) = dao.deleteById(id)

    suspend fun clearAll() = dao.clearAll()

    suspend fun getRecentSince(since: Long): List<PaymentAlert> = dao.getRecentSince(since)
}
