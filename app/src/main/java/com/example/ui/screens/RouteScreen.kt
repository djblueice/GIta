package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.EditLocationAlt
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.DeliveryStatus
import com.example.data.model.DeliveryStop
import com.example.service.MapsNavigationHelper
import com.example.ui.DeliveryViewModel
import com.example.ui.UiState
import com.example.ui.components.CircularRouteMapCanvas
import com.example.ui.theme.JetBrainsMono
import java.util.Locale

@Composable
fun RouteScreen(
    viewModel: DeliveryViewModel,
    onOpenScanner: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val deliveriesState by viewModel.deliveriesState.collectAsStateWithLifecycle()
    val statsState by viewModel.dailyStatsState.collectAsStateWithLifecycle()
    val origin by viewModel.origin.collectAsStateWithLifecycle()
    val metrics by viewModel.routeMetrics.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val nowMs by viewModel.tickerEpochMs.collectAsStateWithLifecycle()

    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        hasLocationPermission = granted
        if (granted) {
            viewModel.refreshDriverLocation(context, true)
        } else {
            onShowMessage("Permesso posizione negato: puoi impostare manualmente l'indirizzo di partenza.")
        }
    }

    LaunchedEffect(hasLocationPermission) {
        if (hasLocationPermission && !origin.isLiveGps) {
            viewModel.refreshDriverLocation(context, true)
        }
    }

    var showManualOriginDialog by remember { mutableStateOf(false) }
    var manualOriginInput by remember { mutableStateOf("") }

    val allDeliveries = (deliveriesState as? UiState.Success)?.data ?: emptyList()
    val pendingStops = remember(allDeliveries) {
        allDeliveries
            .filter { it.parsedStatus == DeliveryStatus.PENDING }
            .sortedBy { it.routeOrder }
    }

    LaunchedEffect(pendingStops.size, origin.latitude, origin.longitude) {
        if (pendingStops.isNotEmpty()) {
            viewModel.recomputeMetricsFromCurrentState()
        }
    }

    val todayKey = viewModel.todayDateKey()
    val todayStats = (statsState as? UiState.Success)?.data?.firstOrNull { it.dateKey == todayKey }
    val shiftActive = todayStats?.shiftActive == true
    val elapsedSeconds = todayStats?.currentElapsedSeconds(nowMs) ?: 0L
    val todayKm = todayStats?.totalDistanceKm ?: 0.0

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Live Shift & Position Header Card
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = if (shiftActive) "Turno attivo oggi" else "Turno in pausa",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (shiftActive) MaterialTheme.colorScheme.secondary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = formatDuration(elapsedSeconds),
                                style = MaterialTheme.typography.headlineMedium.copy(fontFamily = JetBrainsMono),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = "${String.format(Locale.ITALY, "%.1f", todayKm)} km",
                                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMono),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }

                            FilledTonalButton(
                                onClick = {
                                    viewModel.toggleWorkShift(todayStats, hasLocationPermission)
                                },
                                modifier = Modifier.testTag("toggle_shift_button")
                            ) {
                                Icon(
                                    imageVector = if (shiftActive) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (shiftActive) "Pausa turno" else "Avvia turno",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (shiftActive) "Pausa" else "Avvia")
                            }
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MyLocation,
                                contentDescription = "Posizione partenza",
                                tint = if (origin.isLiveGps) MaterialTheme.colorScheme.secondary
                                else MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (origin.isLiveGps) "Partenza GPS attuale" else "Partenza impostata",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = origin.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (hasLocationPermission) {
                                        viewModel.refreshDriverLocation(context, true)
                                    } else {
                                        locationLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION
                                            )
                                        )
                                    }
                                },
                                modifier = Modifier.testTag("refresh_gps_button")
                            ) {
                                if (origin.isLocating) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Filled.MyLocation, contentDescription = "Aggiorna GPS")
                                }
                            }
                            IconButton(
                                onClick = {
                                    manualOriginInput = ""
                                    showManualOriginDialog = true
                                },
                                modifier = Modifier.testTag("edit_origin_button")
                            ) {
                                Icon(Icons.Filled.EditLocationAlt, contentDescription = "Imposta partenza manuale")
                            }
                        }
                    }
                }
            }
        }

        // Loading / Error States
        when (val state = deliveriesState) {
            is UiState.Loading -> {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }

            is UiState.Error -> {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                    ) {
                        Text(
                            text = state.message,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }

            is UiState.Success -> {
                if (pendingStops.isEmpty()) {
                    item {
                        EmptyRouteCard(onOpenScanner = onOpenScanner)
                    }
                } else {
                    // 2. Circular Route Preview & Optimization Bar
                    item {
                        CircularRouteMapCanvas(
                            originLat = origin.latitude,
                            originLng = origin.longitude,
                            orderedStops = pendingStops
                        )
                    }

                    item {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    MetricBlock("Tappe", "${pendingStops.size}")
                                    MetricBlock(
                                        "Percorso",
                                        "${String.format(Locale.ITALY, "%.1f", metrics.deliveryPathKm)} km"
                                    )
                                    MetricBlock(
                                        "Giro completo",
                                        "${String.format(Locale.ITALY, "%.1f", metrics.totalCircularLoopKm)} km"
                                    )
                                    MetricBlock("Stima", "${metrics.estimatedMinutes} min")
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { viewModel.optimizeCurrentPendingRoute() },
                                        enabled = !isBusy,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("optimize_route_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Loop,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Ottimizza")
                                    }

                                    Button(
                                        onClick = {
                                            val launched = MapsNavigationHelper.openFullCircularRoute(
                                                context = context,
                                                originLat = origin.latitude,
                                                originLng = origin.longitude,
                                                stops = pendingStops
                                            )
                                            if (!launched) {
                                                onShowMessage("Impossibile aprire Google Maps su questo dispositivo.")
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("open_full_maps_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Map,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Apri in Maps")
                                    }
                                }
                            }
                        }
                    }

                    // 3. Highlighted Next Stop Card
                    val nextStop = pendingStops.first()
                    item {
                        NextStopHeroCard(
                            stop = nextStop,
                            isBusy = isBusy,
                            onNavigate = {
                                val ok = MapsNavigationHelper.navigateToStop(context, nextStop)
                                if (!ok) onShowMessage("Google Maps non disponibile.")
                            },
                            onComplete = { viewModel.markStopCompleted(nextStop) }
                        )
                    }

                    // 4. All Remaining Stops in Circular Order
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Sequenza Giro Circolare",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            TextButton(onClick = onOpenScanner) {
                                Icon(Icons.Filled.AddLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Aggiungi")
                            }
                        }
                    }

                    itemsIndexed(pendingStops, key = { _, stop -> stop.id }) { index, stop ->
                        PendingStopRow(
                            orderNumber = index + 1,
                            stop = stop,
                            isBusy = isBusy,
                            onNavigate = {
                                val ok = MapsNavigationHelper.navigateToStop(context, stop)
                                if (!ok) onShowMessage("Google Maps non disponibile.")
                            },
                            onComplete = { viewModel.markStopCompleted(stop) },
                            onDelete = { viewModel.deleteStop(stop) }
                        )
                    }
                }
            }
        }
    }

    if (showManualOriginDialog) {
        AlertDialog(
            onDismissRequest = { showManualOriginDialog = false },
            title = { Text("Punto di partenza") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Inserisci il tuo deposito o indirizzo iniziale per calcolare la consegna più vicina.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = manualOriginInput,
                        onValueChange = { manualOriginInput = it },
                        label = { Text("Es. Via Milano 10, Monza") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (manualOriginInput.isNotBlank()) {
                            viewModel.setManualOriginAddress(context, manualOriginInput)
                            showManualOriginDialog = false
                        }
                    }
                ) {
                    Text("Conferma")
                }
            },
            dismissButton = {
                TextButton(onClick = { showManualOriginDialog = false }) {
                    Text("Annulla")
                }
            }
        )
    }
}

@Composable
private fun EmptyRouteCard(onOpenScanner: () -> Unit) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_route_empty_1796588230279),
                contentDescription = "Nessuna consegna pianificata",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp)
                    .clip(RoundedCornerShape(16.dp)),
                contentScale = ContentScale.Crop
            )
            Text(
                text = "Nessuna consegna in coda",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "Scansiona con la fotocamera le etichette di spedizione dei pacchi: l'app calcolerà il giro circolare più efficiente dalla consegna più vicina.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = onOpenScanner,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("empty_scan_button")
            ) {
                Icon(Icons.Filled.QrCodeScanner, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Scansiona indirizzo OCR")
            }
        }
    }
}

@Composable
private fun NextStopHeroCard(
    stop: DeliveryStop,
    isBusy: Boolean,
    onNavigate: () -> Unit,
    onComplete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiary,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "PROSSIMA TAPPA #1",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Text(
                    text = "${String.format(Locale.ITALY, "%.2f", stop.distanceFromPrevKm)} km",
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Text(
                text = stop.address,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (stop.recipientName.isNotBlank() || stop.notes.isNotBlank()) {
                Text(
                    text = listOfNotNull(
                        stop.recipientName.takeIf { it.isNotBlank() },
                        stop.notes.takeIf { it.isNotBlank() }
                    ).joinToString(" • "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onNavigate,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("navigate_next_stop_button")
                ) {
                    Icon(Icons.Filled.Navigation, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Naviga")
                }

                Button(
                    onClick = onComplete,
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("complete_next_stop_button")
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Consegnata")
                }
            }
        }
    }
}

@Composable
private fun PendingStopRow(
    orderNumber: Int,
    stop: DeliveryStop,
    isBusy: Boolean,
    onNavigate: () -> Unit,
    onComplete: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .background(
                        if (orderNumber == 1) MaterialTheme.colorScheme.tertiary
                        else MaterialTheme.colorScheme.primary,
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "$orderNumber",
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stop.address,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "+${String.format(Locale.ITALY, "%.2f", stop.distanceFromPrevKm)} km",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (stop.recipientName.isNotBlank()) {
                        Text(
                            text = stop.recipientName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            IconButton(onClick = onNavigate) {
                Icon(
                    Icons.Filled.Navigation,
                    contentDescription = "Naviga verso ${stop.address}",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(onClick = onComplete, enabled = !isBusy) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = "Segna completata",
                    tint = MaterialTheme.colorScheme.secondary
                )
            }
            IconButton(onClick = onDelete, enabled = !isBusy) {
                Icon(
                    Icons.Filled.DeleteOutline,
                    contentDescription = "Elimina tappa",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun MetricBlock(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMono),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

fun formatDuration(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val h = safe / 3600
    val m = (safe % 3600) / 60
    val s = safe % 60
    return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
}
