package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class DailyWorkStats(
    @DocumentId val id: String = "",
    val userId: String = "",
    val dateKey: String = "",
    val workSeconds: Long = 0L,
    val totalDistanceKm: Double = 0.0,
    val completedCount: Long = 0L,
    val shiftActive: Boolean = false,
    val shiftStartedEpochMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun currentElapsedSeconds(nowEpochMs: Long = System.currentTimeMillis()): Long {
        if (!shiftActive || shiftStartedEpochMs <= 0L) return workSeconds
        val delta = ((nowEpochMs - shiftStartedEpochMs).coerceAtLeast(0L)) / 1000L
        return (workSeconds + delta).coerceAtMost(86400L)
    }
}
