package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.DeliveryStatus
import com.example.data.model.DeliveryStop
import com.example.service.MapsNavigationHelper
import com.example.ui.DeliveryViewModel
import com.example.ui.UiState
import com.example.ui.theme.JetBrainsMono
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun HistoryScreen(
    viewModel: DeliveryViewModel,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val deliveriesState by viewModel.deliveriesState.collectAsStateWithLifecycle()

    var searchQuery by remember { mutableStateOf("") }
    var onlyToday by remember { mutableStateOf(false) }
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
                onShowMessage("File KML salvato correttamente per Google Earth.")
            } catch (e: Exception) {
                onShowMessage("Errore salvataggio KML: ${e.localizedMessage}")
            }
        }
    }

    val allDeliveries = (deliveriesState as? UiState.Success)?.data ?: emptyList()
    val completedList = remember(allDeliveries, searchQuery, onlyToday, todayKey) {
        allDeliveries
            .filter { it.parsedStatus == DeliveryStatus.COMPLETED }
            .filter { stop ->
                if (!onlyToday) true
                else (stop.completedDateKey ?: stop.dateKey) == todayKey
            }
            .filter { stop ->
                if (searchQuery.isBlank()) true
                else {
                    val q = searchQuery.trim().lowercase()
                    stop.address.lowercase().contains(q) ||
                        stop.recipientName.lowercase().contains(q) ||
                        stop.notes.lowercase().contains(q)
                }
            }
            .sortedByDescending { it.completedAt ?: it.updatedAt ?: Timestamp(0, 0) }
    }

    val totalKmHistory = completedList.sumOf { it.distanceFromPrevKm }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Export KML & History Summary Card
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
                                text = "Consegne completate",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = "${completedList.size} consegne • ${String.format(Locale.ITALY, "%.1f", totalKmHistory)} km registrati",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                saveKmlLauncher.launch("giro_consegne_$todayKey.kml")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("save_kml_history_button")
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Salva .KML")
                        }

                        Button(
                            onClick = {
                                val kml = viewModel.buildKmlExportContent()
                                val shared = MapsNavigationHelper.shareKmlFile(
                                    context = context,
                                    kmlContent = kml,
                                    fileName = "giro_consegne_$todayKey.kml"
                                )
                                if (!shared) {
                                    onShowMessage("Impossibile avviare la condivisione KML.")
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("share_kml_history_button")
                        ) {
                            Icon(Icons.Filled.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Google Earth")
                        }
                    }
                }
            }
        }

        // 2. Search & Date Filter
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Cerca indirizzo o destinatario...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("history_search_field")
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !onlyToday,
                        onClick = { onlyToday = false },
                        label = { Text("Tutte") }
                    )
                    FilterChip(
                        selected = onlyToday,
                        onClick = { onlyToday = true },
                        label = { Text("Solo oggi") }
                    )
                }
            }
        }

        // 3. List States
        when (val state = deliveriesState) {
            is UiState.Loading -> {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }

            is UiState.Error -> {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Text(
                            text = state.message,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }

            is UiState.Success -> {
                if (completedList.isEmpty()) {
                    item {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = "Nessuna consegna completata",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Quando completi le tappe del percorso, appariranno qui con orario e chilometri.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    items(completedList, key = { it.id }) { stop ->
                        CompletedDeliveryCard(
                            stop = stop,
                            onDelete = { viewModel.deleteStop(stop) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompletedDeliveryCard(
    stop: DeliveryStop,
    onDelete: () -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ITALY) }
    val ts = stop.completedAt ?: stop.updatedAt ?: stop.createdAt
    val timeLabel = ts?.toDate()?.let { dateFormat.format(it) } ?: (stop.completedDateKey ?: stop.dateKey)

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
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = "Completata",
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(28.dp)
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stop.address,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (stop.recipientName.isNotBlank()) {
                    Text(
                        text = stop.recipientName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = timeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${String.format(Locale.ITALY, "%.2f", stop.distanceFromPrevKm)} km",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (stop.notes.isNotBlank()) {
                    Text(
                        text = stop.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = "Rimuovi dalla cronologia",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
