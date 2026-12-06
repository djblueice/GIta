package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class DeliveryStatus {
    PENDING,
    COMPLETED;

    companion object {
        fun fromRaw(raw: String?): DeliveryStatus =
            entries.firstOrNull { it.name == raw } ?: PENDING
    }
}

@Keep
@IgnoreExtraProperties
data class DeliveryStop(
    @DocumentId val id: String = "",
    val userId: String = "",
    val address: String = "",
    val recipientName: String = "",
    val notes: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val status: String = DeliveryStatus.PENDING.name,
    val routeOrder: Long = 0L,
    val distanceFromPrevKm: Double = 0.0,
    val dateKey: String = "",
    val completedDateKey: String? = null,
    @ServerTimestamp val completedAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedStatus: DeliveryStatus
        get() = DeliveryStatus.fromRaw(status)

    val hasValidCoordinates: Boolean
        get() = latitude != 0.0 || longitude != 0.0
}
