package com.example.ui

import android.content.Context
import android.location.Location
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.DeliveryRepository
import com.example.data.model.DailyWorkStats
import com.example.data.model.DeliveryStatus
import com.example.data.model.DeliveryStop
import com.example.domain.KmlExporter
import com.example.domain.OptimizedRouteResult
import com.example.domain.RouteOptimizer
import com.example.service.GeocodingService
import com.example.service.LocationService
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class DriverOriginState(
    val latitude: Double = 45.4642, // Default fallback (Milano Centro) until GPS or manual origin is resolved
    val longitude: Double = 9.1900,
    val label: String = "Posizione stimata (attiva GPS per precisione)",
    val isLiveGps: Boolean = false,
    val isLocating: Boolean = false
)

data class RouteMetricsSummary(
    val deliveryPathKm: Double = 0.0,
    val returnToOriginKm: Double = 0.0,
    val totalCircularLoopKm: Double = 0.0,
    val estimatedMinutes: Int = 0
)

class DeliveryViewModel(
    private val repository: DeliveryRepository,
    private val locationService: LocationService,
    private val currentUserId: String
) : ViewModel() {

    val deliveriesState: StateFlow<UiState<List<DeliveryStop>>> =
        repository.observeDeliveries(currentUserId)
            .map<List<DeliveryStop>, UiState<List<DeliveryStop>>> { list ->
                UiState.Success(list)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing deliveries", rootError)
                emit(UiState.Error(rootError.message ?: "Errore nel caricamento consegne"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val dailyStatsState: StateFlow<UiState<List<DailyWorkStats>>> =
        repository.observeDailyStats(currentUserId)
            .map<List<DailyWorkStats>, UiState<List<DailyWorkStats>>> { list ->
                UiState.Success(list.sortedByDescending { it.dateKey })
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing daily stats", rootError)
                emit(UiState.Error(rootError.message ?: "Errore nel caricamento statistiche"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    private val _origin = MutableStateFlow(DriverOriginState())
    val origin: StateFlow<DriverOriginState> = _origin.asStateFlow()

    private val _routeMetrics = MutableStateFlow(RouteMetricsSummary())
    val routeMetrics: StateFlow<RouteMetricsSummary> = _routeMetrics.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _feedbackMessage = MutableStateFlow<String?>(null)
    val feedbackMessage: StateFlow<String?> = _feedbackMessage.asStateFlow()

    private val _tickerEpochMs = MutableStateFlow(System.currentTimeMillis())
    val tickerEpochMs: StateFlow<Long> = _tickerEpochMs.asStateFlow()

    private var gpsTrackingJob: Job? = null
    private var lastGpsLocation: Location? = null
    private var accumulatedBufferKm: Double = 0.0

    init {
        viewModelScope.launch {
            while (true) {
                delay(1000L)
                _tickerEpochMs.value = System.currentTimeMillis()
            }
        }
    }

    fun clearFeedback() {
        _feedbackMessage.value = null
    }

    fun todayDateKey(): String = repository.todayDateKey()

    fun refreshDriverLocation(context: Context, hasLocationPermission: Boolean) {
        if (!hasLocationPermission) return
        viewModelScope.launch {
            _origin.update { it.copy(isLocating = true) }
            val loc = locationService.getCurrentPosition()
            if (loc != null) {
                val resolvedAddress = GeocodingService.reverseGeocode(
                    context,
                    loc.latitude,
                    loc.longitude
                ) ?: "${String.format("%.4f", loc.latitude)}, ${String.format("%.4f", loc.longitude)}"
                _origin.value = DriverOriginState(
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    label = resolvedAddress,
                    isLiveGps = true,
                    isLocating = false
                )
                recomputeMetricsFromCurrentState()
            } else {
                _origin.update { it.copy(isLocating = false) }
            }
        }
    }

    fun setManualOriginAddress(context: Context, addressQuery: String) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = GeocodingService.geocodeAddress(context, addressQuery)
            result.onSuccess { geo ->
                _origin.value = DriverOriginState(
                    latitude = geo.latitude,
                    longitude = geo.longitude,
                    label = geo.formattedAddress,
                    isLiveGps = false,
                    isLocating = false
                )
                optimizeCurrentPendingRoute()
                _feedbackMessage.value = "Punto di partenza aggiornato e percorso ricalcolato."
            }.onFailure { err ->
                _feedbackMessage.value = err.message ?: "Impossibile geocodificare il punto di partenza."
            }
            _isBusy.value = false
        }
    }

    fun startGpsShiftTracking(hasLocationPermission: Boolean) {
        if (!hasLocationPermission || gpsTrackingJob != null) return
        gpsTrackingJob = viewModelScope.launch {
            locationService.observeLocationUpdates()
                .catch { e ->
                    if (e is CancellationException) throw e
                    Log.w(TAG, "GPS update stream stopped: ${e.message}")
                }
                .collect { loc ->
                    _origin.update {
                        it.copy(
                            latitude = loc.latitude,
                            longitude = loc.longitude,
                            isLiveGps = true
                        )
                    }
                    val prev = lastGpsLocation
                    if (prev != null) {
                        val deltaMeters = prev.distanceTo(loc)
                        // Ignore GPS jitter < 15m or unrealistic jumps > 2000m per 10s
                        if (deltaMeters in 15f..2000f) {
                            accumulatedBufferKm += deltaMeters / 1000.0
                            if (accumulatedBufferKm >= 0.1) {
                                val toPersist = accumulatedBufferKm
                                accumulatedBufferKm = 0.0
                                repository.addGpsDistanceKm(
                                    currentUserId,
                                    todayDateKey(),
                                    toPersist
                                )
                            }
                        }
                    }
                    lastGpsLocation = loc
                }
        }
    }

    fun stopGpsShiftTracking() {
        gpsTrackingJob?.cancel()
        gpsTrackingJob = null
        lastGpsLocation = null
        if (accumulatedBufferKm > 0.01) {
            val remaining = accumulatedBufferKm
            accumulatedBufferKm = 0.0
            viewModelScope.launch {
                repository.addGpsDistanceKm(currentUserId, todayDateKey(), remaining)
            }
        }
    }

    fun toggleWorkShift(todayStats: DailyWorkStats?, hasLocationPermission: Boolean) {
        viewModelScope.launch {
            val dateKey = todayDateKey()
            val nowMs = System.currentTimeMillis()
            val currentlyActive = todayStats?.shiftActive == true
            val accumulatedSeconds = todayStats?.currentElapsedSeconds(nowMs) ?: 0L

            val result = if (currentlyActive) {
                stopGpsShiftTracking()
                repository.upsertShiftState(
                    userId = currentUserId,
                    dateKey = dateKey,
                    workSeconds = accumulatedSeconds,
                    shiftActive = false,
                    shiftStartedEpochMs = 0L
                )
            } else {
                startGpsShiftTracking(hasLocationPermission)
                repository.upsertShiftState(
                    userId = currentUserId,
                    dateKey = dateKey,
                    workSeconds = todayStats?.workSeconds ?: 0L,
                    shiftActive = true,
                    shiftStartedEpochMs = nowMs
                )
            }

            result.onFailure {
                _feedbackMessage.value = "Errore salvataggio turno: ${it.localizedMessage}"
            }
        }
    }

    fun addStopWithGeocoding(
        context: Context,
        rawAddress: String,
        recipientName: String,
        notes: String,
        onAdded: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val geoResult = GeocodingService.geocodeAddress(context, rawAddress)
            geoResult.onSuccess { geo ->
                val currentPending = currentPendingStops()
                val prevLat = currentPending.lastOrNull()?.latitude ?: _origin.value.latitude
                val prevLng = currentPending.lastOrNull()?.longitude ?: _origin.value.longitude
                val approxDist = RouteOptimizer.haversineKm(
                    prevLat,
                    prevLng,
                    geo.latitude,
                    geo.longitude
                )

                val addRes = repository.addDeliveryStop(
                    userId = currentUserId,
                    address = geo.formattedAddress,
                    recipientName = recipientName,
                    notes = notes,
                    latitude = geo.latitude,
                    longitude = geo.longitude,
                    routeOrder = currentPending.size,
                    distanceFromPrevKm = approxDist
                )
                addRes.onSuccess {
                    // Re-optimize circular route automatically including the newly added stop
                    val updatedList = currentPending + DeliveryStop(
                        id = it,
                        userId = currentUserId,
                        address = geo.formattedAddress,
                        recipientName = recipientName,
                        notes = notes,
                        latitude = geo.latitude,
                        longitude = geo.longitude,
                        status = DeliveryStatus.PENDING.name
                    )
                    val optimized = RouteOptimizer.optimizeCircularRoute(
                        _origin.value.latitude,
                        _origin.value.longitude,
                        updatedList
                    )
                    updateMetrics(optimized)
                    repository.applyOptimizedOrder(currentUserId, optimized.orderedStops)
                    _feedbackMessage.value = "Destinazione aggiunta e inserita nel giro circolare."
                    onAdded()
                }.onFailure { err ->
                    _feedbackMessage.value = err.localizedMessage ?: "Errore salvataggio consegna."
                }
            }.onFailure { err ->
                _feedbackMessage.value = err.message ?: "Indirizzo non trovato."
            }
            _isBusy.value = false
        }
    }

    fun optimizeCurrentPendingRoute() {
        viewModelScope.launch {
            val pending = currentPendingStops()
            if (pending.isEmpty()) {
                _routeMetrics.value = RouteMetricsSummary()
                _feedbackMessage.value = "Nessuna consegna in sospeso da ottimizzare."
                return@launch
            }
            _isBusy.value = true
            val orig = _origin.value
            val optimized = RouteOptimizer.optimizeCircularRoute(
                orig.latitude,
                orig.longitude,
                pending
            )
            updateMetrics(optimized)
            repository.applyOptimizedOrder(currentUserId, optimized.orderedStops)
                .onSuccess {
                    _feedbackMessage.value =
                        "Giro circolare ottimizzato: ${pending.size} tappe (${String.format("%.1f", optimized.deliveryPathKm)} km)."
                }
                .onFailure { err ->
                    _feedbackMessage.value = err.localizedMessage ?: "Errore salvataggio percorso."
                }
            _isBusy.value = false
        }
    }

    fun markStopCompleted(stop: DeliveryStop) {
        viewModelScope.launch {
            _isBusy.value = true
            val orig = _origin.value
            val legKm = if (stop.distanceFromPrevKm > 0.0) {
                stop.distanceFromPrevKm
            } else {
                RouteOptimizer.haversineKm(orig.latitude, orig.longitude, stop.latitude, stop.longitude)
            }
            repository.completeDeliveryAndRecordStats(currentUserId, stop, legKm)
                .onSuccess {
                    // Advance driver origin to completed stop location if no live GPS
                    if (!orig.isLiveGps && stop.hasValidCoordinates) {
                        _origin.update {
                            it.copy(
                                latitude = stop.latitude,
                                longitude = stop.longitude,
                                label = "Ultima consegna: ${stop.address}"
                            )
                        }
                    }
                    // Re-optimize remaining pending stops from current position
                    val remaining = currentPendingStops().filter { it.id != stop.id }
                    if (remaining.isNotEmpty()) {
                        val updatedOrigin = _origin.value
                        val optimized = RouteOptimizer.optimizeCircularRoute(
                            updatedOrigin.latitude,
                            updatedOrigin.longitude,
                            remaining
                        )
                        updateMetrics(optimized)
                        repository.applyOptimizedOrder(currentUserId, optimized.orderedStops)
                    } else {
                        _routeMetrics.value = RouteMetricsSummary()
                    }
                    _feedbackMessage.value = "Consegna completata e registrata nelle statistiche!"
                }
                .onFailure { err ->
                    _feedbackMessage.value = err.localizedMessage ?: "Errore completamento consegna."
                }
            _isBusy.value = false
        }
    }

    fun deleteStop(stop: DeliveryStop) {
        viewModelScope.launch {
            repository.deleteDeliveryStop(currentUserId, stop.id)
                .onSuccess {
                    _feedbackMessage.value = "Voce rimossa."
                }
                .onFailure { err ->
                    _feedbackMessage.value = err.localizedMessage ?: "Errore eliminazione."
                }
        }
    }

    fun buildKmlExportContent(): String {
        val allDeliveries = (deliveriesState.value as? UiState.Success)?.data ?: emptyList()
        val pending = allDeliveries
            .filter { it.parsedStatus == DeliveryStatus.PENDING }
            .sortedBy { it.routeOrder }
        val completed = allDeliveries
            .filter { it.parsedStatus == DeliveryStatus.COMPLETED }
            .sortedByDescending { it.completedAt ?: it.updatedAt ?: Timestamp(0, 0) }
        val stats = (dailyStatsState.value as? UiState.Success)?.data ?: emptyList()
        val orig = _origin.value

        return KmlExporter.generateKml(
            originLat = orig.latitude,
            originLng = orig.longitude,
            pendingRoute = pending,
            completedDeliveries = completed,
            dailyStats = stats
        )
    }

    fun recomputeMetricsFromCurrentState() {
        val pending = currentPendingStops()
        if (pending.isEmpty()) {
            _routeMetrics.value = RouteMetricsSummary()
            return
        }
        val orig = _origin.value
        val optimized = RouteOptimizer.optimizeCircularRoute(orig.latitude, orig.longitude, pending)
        updateMetrics(optimized)
    }

    private fun currentPendingStops(): List<DeliveryStop> {
        val all = (deliveriesState.value as? UiState.Success)?.data ?: emptyList()
        return all.filter { it.parsedStatus == DeliveryStatus.PENDING }
            .sortedBy { it.routeOrder }
    }

    private fun updateMetrics(optimized: OptimizedRouteResult) {
        _routeMetrics.value = RouteMetricsSummary(
            deliveryPathKm = optimized.deliveryPathKm,
            returnToOriginKm = optimized.returnToOriginKm,
            totalCircularLoopKm = optimized.totalCircularLoopKm,
            estimatedMinutes = optimized.estimatedMinutes
        )
    }

    override fun onCleared() {
        super.onCleared()
        gpsTrackingJob?.cancel()
    }

    private companion object {
        const val TAG = "DeliveryVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
