package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Route
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.auth.signOut
import com.example.data.model.DailyWorkStats
import com.example.service.MapsNavigationHelper
import com.example.ui.DeliveryViewModel
import com.example.ui.UiState
import com.example.ui.theme.JetBrainsMono
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import java.util.Locale

@Composable
fun StatsScreen(
    viewModel: DeliveryViewModel,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val statsState by viewModel.dailyStatsState.collectAsStateWithLifecycle()
    val nowMs by viewModel.tickerEpochMs.collectAsStateWithLifecycle()

    val hasLocationPermission = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    val todayKey = viewModel.todayDateKey()

    val saveKmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.google-earth.kml+xml")
    ) { uri ->
        if (uri != null) {
            try {
                val kml = viewModel.buildKmlExportContent()
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(kml.toByteArray(Charsets.UTF_8))
                }
                onShowMessage("Dati esportati in KML.")
            } catch (e: Exception) {
                onShowMessage("Errore esportazione: ${e.localizedMessage}")
            }
        }
    }

    val allStats = (statsState as? UiState.Success)?.data ?: emptyList()
    val todayStats = allStats.firstOrNull { it.dateKey == todayKey }
    val shiftActive = todayStats?.shiftActive == true
    val todayElapsedSeconds = todayStats?.currentElapsedSeconds(nowMs) ?: 0L
    val todayKm = todayStats?.totalDistanceKm ?: 0.0
    val todayCompleted = todayStats?.completedCount ?: 0L

    val totalKmAll = allStats.sumOf { it.totalDistanceKm }
    val totalHoursAll = allStats.sumOf { it.currentElapsedSeconds(nowMs) } / 3600.0
    val totalDeliveriesAll = allStats.sumOf { it.completedCount }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Today's Shift & KPI Hero Card
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Riepilogo di oggi ($todayKey)",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (shiftActive) "Turno in corso" else "Turno in pausa",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (shiftActive) MaterialTheme.colorScheme.secondary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Button(
                            onClick = { viewModel.toggleWorkShift(todayStats, hasLocationPermission) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (shiftActive) MaterialTheme.colorScheme.tertiary
                                else MaterialTheme.colorScheme.secondary
                            ),
                            modifier = Modifier.testTag("stats_shift_button")
                        ) {
                            Icon(
                                imageVector = if (shiftActive) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (shiftActive) "Pausa" else "Avvia turno")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        KpiTile(
                            icon = Icons.Filled.AccessTime,
                            label = "Ore lavoro",
                            value = formatDuration(todayElapsedSeconds),
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f)
                        )
                        KpiTile(
                            icon = Icons.Filled.Route,
                            label = "Km oggi",
                            value = "${String.format(Locale.ITALY, "%.1f", todayKm)} km",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        KpiTile(
                            icon = Icons.Filled.LocalShipping,
                            label = "Consegne",
                            value = "$todayCompleted",
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // 2. Totals & Chart
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Andamento ultimi giorni",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Totale storico: ${String.format(Locale.ITALY, "%.1f", totalKmAll)} km • ${
                            String.format(Locale.ITALY, "%.1f", totalHoursAll)
                        } h • $totalDeliveriesAll consegne",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val chartItems = allStats.take(7).reversed()
                    if (chartItems.isNotEmpty()) {
                        WeeklyStatsBarChart(
                            days = chartItems,
                            nowMs = nowMs
                        )
                    } else {
                        Text(
                            text = "Inizia un turno o completa una consegna per visualizzare il grafico giornaliero.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 3. Export KML Card
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Esportazione Google Earth (.KML)",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Esporta percorso circolare, cronologia delle consegne completate, chilometri e ore lavorate in formato KML.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { saveKmlLauncher.launch("giro_consegne_$todayKey.kml") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("stats_save_kml_button")
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Salva .KML")
                        }
                        Button(
                            onClick = {
                                val kml = viewModel.buildKmlExportContent()
                                val ok = MapsNavigationHelper.shareKmlFile(
                                    context,
                                    kml,
                                    "giro_consegne_$todayKey.kml"
                                )
                                if (!ok) onShowMessage("Impossibile condividere il file KML.")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("stats_share_kml_button")
                        ) {
                            Icon(Icons.Filled.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Google Earth")
                        }
                    }
                }
            }
        }

        // 4. Daily Breakdown List
        when (statsState) {
            is UiState.Loading -> {
                item {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }

            is UiState.Error -> {
                item {
                    Text(
                        text = (statsState as UiState.Error).message,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            is UiState.Success -> {
                if (allStats.isNotEmpty()) {
                    item {
                        Text(
                            text = "Dettaglio giornaliero",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    items(allStats, key = { it.dateKey }) { day ->
                        DailyStatsRow(day = day, nowMs = nowMs)
                    }
                }
            }
        }

        // 5. Account / Sign Out Card
        item {
            val email = Firebase.auth.currentUser?.email ?: "Account Google"
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Profilo autista",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = email,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            viewModel.stopGpsShiftTracking()
                            signOut(credentialManager, scope)
                        },
                        modifier = Modifier.testTag("sign_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = "Esci",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Esci")
                    }
                }
            }
        }
    }
}

@Composable
private fun KpiTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMono),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun WeeklyStatsBarChart(
    days: List<DailyWorkStats>,
    nowMs: Long
) {
    val kmColor = MaterialTheme.colorScheme.primary
    val hoursColor = MaterialTheme.colorScheme.secondary
    val maxKm = (days.maxOfOrNull { it.totalDistanceKm } ?: 1.0).coerceAtLeast(1.0)
    val maxHours = (days.maxOfOrNull { it.currentElapsedSeconds(nowMs) / 3600.0 } ?: 1.0).coerceAtLeast(1.0)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(130.dp)
        ) {
            val count = days.size.coerceAtLeast(1)
            val groupWidth = size.width / count
            val barWidth = (groupWidth * 0.28f).coerceAtMost(24.dp.toPx())
            val gap = 4.dp.toPx()

            days.forEachIndexed { idx, day ->
                val centerX = groupWidth * idx + groupWidth / 2f
                val kmRatio = (day.totalDistanceKm / maxKm).toFloat().coerceIn(0.05f, 1f)
                val hoursRatio = ((day.currentElapsedSeconds(nowMs) / 3600.0) / maxHours).toFloat().coerceIn(0.05f, 1f)

                val kmH = size.height * kmRatio
                val hrsH = size.height * hoursRatio

                drawRoundRect(
                    color = kmColor,
                    topLeft = Offset(centerX - barWidth - gap / 2f, size.height - kmH),
                    size = Size(barWidth, kmH),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                )
                drawRoundRect(
                    color = hoursColor,
                    topLeft = Offset(centerX + gap / 2f, size.height - hrsH),
                    size = Size(barWidth, hrsH),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            days.forEach { day ->
                Text(
                    text = day.dateKey.takeLast(5),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally)
        ) {
            ChartLegend(kmColor, "Km percorsi")
            ChartLegend(hoursColor, "Ore lavorate")
        }
    }
}

@Composable
private fun ChartLegend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(modifier = Modifier.size(10.dp).background(color, CircleShape))
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DailyStatsRow(day: DailyWorkStats, nowMs: Long) {
    val secs = day.currentElapsedSeconds(nowMs)
    val hrs = secs / 3600
    val mins = (secs % 3600) / 60
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = day.dateKey,
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMono)
                )
                Text(
                    text = "${day.completedCount} consegne completate",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${hrs}h ${String.format(Locale.US, "%02d", mins)}m",
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                    color = MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = "${String.format(Locale.ITALY, "%.1f", day.totalDistanceKm)} km",
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
