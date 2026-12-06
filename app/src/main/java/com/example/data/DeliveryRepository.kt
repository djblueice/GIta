package com.example.data

import com.example.data.model.DailyWorkStats
import com.example.data.model.DeliveryStatus
import com.example.data.model.DeliveryStop
import com.example.domain.OptimizedStop
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DeliveryRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {

    private fun requireUserId(expectedUserId: String? = null): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("È necessario accedere con Google prima di utilizzare il database.")
        if (expectedUserId != null) {
            check(uid == expectedUserId) { "Utente modificato; operazione annullata." }
        }
        return uid
    }

    fun todayDateKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun observeDeliveries(userId: String): Flow<List<DeliveryStop>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/deliveries"
        emitAll(
            db.collection("users").document(uid).collection("deliveries")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        DeliveryStop::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeDailyStats(userId: String): Flow<List<DailyWorkStats>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/daily_stats"
        emitAll(
            db.collection("users").document(uid).collection("daily_stats")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        DailyWorkStats::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun addDeliveryStop(
        userId: String,
        address: String,
        recipientName: String,
        notes: String,
        latitude: Double,
        longitude: Double,
        routeOrder: Int,
        distanceFromPrevKm: Double
    ): Result<String> {
        var docPath = "users/$userId/deliveries"
        return try {
            val uid = requireUserId(userId)
            val cleanAddress = address.trim().take(300)
            require(cleanAddress.length >= 2) { "Inserisci un indirizzo valido (almeno 2 caratteri)." }
            require(latitude in -90.0..90.0 && longitude in -180.0..180.0) {
                "Coordinate geografiche non valide."
            }
            val cleanRecipient = recipientName.trim().take(120)
            val cleanNotes = notes.trim().take(300)
            val dateKey = todayDateKey()

            val docRef = db.collection("users").document(uid).collection("deliveries").document()
            docPath = docRef.path

            val payload = mapOf(
                "userId" to uid,
                "address" to cleanAddress,
                "recipientName" to cleanRecipient,
                "notes" to cleanNotes,
                "latitude" to latitude,
                "longitude" to longitude,
                "status" to DeliveryStatus.PENDING.name,
                "routeOrder" to routeOrder.coerceIn(0, 1000).toLong(),
                "distanceFromPrevKm" to distanceFromPrevKm.coerceIn(0.0, 5000.0),
                "dateKey" to dateKey,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun applyOptimizedOrder(
        userId: String,
        orderedStops: List<OptimizedStop>
    ): Result<Unit> {
        if (orderedStops.isEmpty()) return Result.success(Unit)
        val basePath = "users/$userId/deliveries"
        return try {
            val uid = requireUserId(userId)
            val batch = db.batch()
            orderedStops.forEach { optimized ->
                val stop = optimized.stop
                if (stop.id.isNotBlank() && stop.parsedStatus == DeliveryStatus.PENDING) {
                    val ref = db.collection("users").document(uid)
                        .collection("deliveries").document(stop.id)
                    batch.update(
                        ref,
                        mapOf(
                            "routeOrder" to optimized.orderIndex.coerceIn(0, 1000).toLong(),
                            "distanceFromPrevKm" to optimized.distanceFromPrevKm.coerceIn(0.0, 5000.0),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, basePath)
            Result.failure(e)
        }
    }

    suspend fun updateStopDetails(
        userId: String,
        stopId: String,
        address: String,
        recipientName: String,
        notes: String,
        latitude: Double,
        longitude: Double
    ): Result<Unit> {
        var docPath = "users/$userId/deliveries/$stopId"
        return try {
            val uid = requireUserId(userId)
            require(stopId.isNotBlank()) { "ID consegna non valido." }
            val cleanAddress = address.trim().take(300)
            require(cleanAddress.length >= 2) { "Indirizzo troppo breve." }
            require(latitude in -90.0..90.0 && longitude in -180.0..180.0) {
                "Coordinate non valide."
            }
            val ref = db.collection("users").document(uid).collection("deliveries").document(stopId)
            docPath = ref.path
            ref.update(
                mapOf(
                    "address" to cleanAddress,
                    "recipientName" to recipientName.trim().take(120),
                    "notes" to notes.trim().take(300),
                    "latitude" to latitude,
                    "longitude" to longitude,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun completeDeliveryAndRecordStats(
        userId: String,
        stop: DeliveryStop,
        legDistanceKm: Double
    ): Result<Unit> {
        val dateKey = todayDateKey()
        var docPath = "users/$userId/deliveries/${stop.id}"
        return try {
            val uid = requireUserId(userId)
            require(stop.id.isNotBlank()) { "ID consegna mancante." }
            val deliveryRef = db.collection("users").document(uid)
                .collection("deliveries").document(stop.id)
            docPath = deliveryRef.path

            val safeLegKm = legDistanceKm.coerceIn(0.0, 5000.0)
            deliveryRef.update(
                mapOf(
                    "status" to DeliveryStatus.COMPLETED.name,
                    "distanceFromPrevKm" to safeLegKm,
                    "completedDateKey" to dateKey,
                    "completedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            // Record distance & delivery count in today's daily_stats
            val statsRef = db.collection("users").document(uid)
                .collection("daily_stats").document(dateKey)
            docPath = statsRef.path
            val existingSnap = statsRef.get().await()
            if (!existingSnap.exists()) {
                statsRef.set(
                    mapOf(
                        "userId" to uid,
                        "dateKey" to dateKey,
                        "workSeconds" to 0L,
                        "totalDistanceKm" to safeLegKm.coerceIn(0.0, 10000.0),
                        "completedCount" to 1L,
                        "shiftActive" to false,
                        "shiftStartedEpochMs" to 0L,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                val prevKm = (existingSnap.get("totalDistanceKm") as? Number)?.toDouble() ?: 0.0
                val prevCount = (existingSnap.get("completedCount") as? Number)?.toLong() ?: 0L
                statsRef.update(
                    mapOf(
                        "totalDistanceKm" to (prevKm + safeLegKm).coerceIn(0.0, 10000.0),
                        "completedCount" to (prevCount + 1L).coerceIn(0L, 5000L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteDeliveryStop(userId: String, stopId: String): Result<Unit> {
        var docPath = "users/$userId/deliveries/$stopId"
        return try {
            val uid = requireUserId(userId)
            require(stopId.isNotBlank()) { "ID consegna mancante." }
            val ref = db.collection("users").document(uid).collection("deliveries").document(stopId)
            docPath = ref.path
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun upsertShiftState(
        userId: String,
        dateKey: String,
        workSeconds: Long,
        shiftActive: Boolean,
        shiftStartedEpochMs: Long
    ): Result<Unit> {
        var docPath = "users/$userId/daily_stats/$dateKey"
        return try {
            val uid = requireUserId(userId)
            val statsRef = db.collection("users").document(uid)
                .collection("daily_stats").document(dateKey)
            docPath = statsRef.path
            val safeSeconds = workSeconds.coerceIn(0L, 86400L)
            val safeEpoch = shiftStartedEpochMs.coerceAtLeast(0L)

            val snap = statsRef.get().await()
            if (!snap.exists()) {
                statsRef.set(
                    mapOf(
                        "userId" to uid,
                        "dateKey" to dateKey,
                        "workSeconds" to safeSeconds,
                        "totalDistanceKm" to 0.0,
                        "completedCount" to 0L,
                        "shiftActive" to shiftActive,
                        "shiftStartedEpochMs" to safeEpoch,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                statsRef.update(
                    mapOf(
                        "workSeconds" to safeSeconds,
                        "shiftActive" to shiftActive,
                        "shiftStartedEpochMs" to safeEpoch,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addGpsDistanceKm(
        userId: String,
        dateKey: String,
        deltaKm: Double
    ): Result<Unit> {
        if (deltaKm <= 0.0) return Result.success(Unit)
        var docPath = "users/$userId/daily_stats/$dateKey"
        return try {
            val uid = requireUserId(userId)
            val statsRef = db.collection("users").document(uid)
                .collection("daily_stats").document(dateKey)
            docPath = statsRef.path
            val snap = statsRef.get().await()
            if (!snap.exists()) {
                statsRef.set(
                    mapOf(
                        "userId" to uid,
                        "dateKey" to dateKey,
                        "workSeconds" to 0L,
                        "totalDistanceKm" to deltaKm.coerceIn(0.0, 10000.0),
                        "completedCount" to 0L,
                        "shiftActive" to false,
                        "shiftStartedEpochMs" to 0L,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                val prevKm = (snap.get("totalDistanceKm") as? Number)?.toDouble() ?: 0.0
                statsRef.update(
                    mapOf(
                        "totalDistanceKm" to (prevKm + deltaKm).coerceIn(0.0, 10000.0),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }
}
