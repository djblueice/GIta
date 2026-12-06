package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.AddressParser
import com.example.ui.DeliveryViewModel
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executors

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScannerScreen(
    viewModel: DeliveryViewModel,
    onStopAddedNavigateToRoute: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    var addressText by remember { mutableStateOf("") }
    var recipientText by remember { mutableStateOf("") }
    var notesText by remember { mutableStateOf("") }
    var detectedLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var isScanningPaused by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var lastAnalyzedMs by remember { mutableLongStateOf(0L) }

    val textRecognizer = remember {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose {
            textRecognizer.close()
            analysisExecutor.shutdown()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Live Camera OCR Preview Card
        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            if (hasCameraPermission) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(250.dp)
                        .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            val previewView = PreviewView(ctx)
                            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                            cameraProviderFuture.addListener({
                                try {
                                    val cameraProvider = cameraProviderFuture.get()
                                    val preview = Preview.Builder().build().also {
                                        it.setSurfaceProvider(previewView.surfaceProvider)
                                    }
                                    val analysis = ImageAnalysis.Builder()
                                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                        .build()
                                    analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                        processOcrFrame(
                                            imageProxy = imageProxy,
                                            isPaused = isScanningPaused,
                                            lastAnalyzedMs = lastAnalyzedMs,
                                            onTimestampUpdate = { lastAnalyzedMs = it },
                                            textRecognizer = textRecognizer,
                                            onParsed = { rawText ->
                                                val parsed = AddressParser.parse(rawText)
                                                if (parsed.candidateLines.isNotEmpty()) {
                                                    detectedLines = parsed.candidateLines
                                                }
                                                if (parsed.address.isNotBlank() && addressText.isBlank()) {
                                                    addressText = parsed.address
                                                }
                                                if (parsed.recipientName.isNotBlank() && recipientText.isBlank()) {
                                                    recipientText = parsed.recipientName
                                                }
                                            }
                                        )
                                    }
                                    cameraProvider.unbindAll()
                                    boundCamera = cameraProvider.bindToLifecycle(
                                        lifecycleOwner,
                                        CameraSelector.DEFAULT_BACK_CAMERA,
                                        preview,
                                        analysis
                                    )
                                } catch (e: Exception) {
                                    Log.e("ScannerScreen", "CameraX bind failed", e)
                                }
                            }, ContextCompat.getMainExecutor(ctx))
                            previewView
                        }
                    )

                    // Targeting reticle overlay
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth(0.84f)
                            .height(120.dp)
                            .border(
                                width = 2.dp,
                                color = if (isScanningPaused) MaterialTheme.colorScheme.secondary
                                else MaterialTheme.colorScheme.tertiary,
                                shape = RoundedCornerShape(14.dp)
                            )
                    )

                    // Top controls: Torch + Pause/Resume OCR
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalIconButton(
                            onClick = {
                                torchEnabled = !torchEnabled
                                boundCamera?.cameraControl?.enableTorch(torchEnabled)
                            }
                        ) {
                            Icon(
                                imageVector = if (torchEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                                contentDescription = "Torcia"
                            )
                        }
                        FilledTonalIconButton(
                            onClick = { isScanningPaused = !isScanningPaused },
                            modifier = Modifier.testTag("toggle_ocr_pause_button")
                        ) {
                            Icon(
                                imageVector = if (isScanningPaused) Icons.Filled.PlayCircle else Icons.Filled.PauseCircle,
                                contentDescription = if (isScanningPaused) "Riprendi scansione" else "Blocca scansione"
                            )
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(10.dp)
                    ) {
                        Text(
                            text = if (isScanningPaused) "Scansione in pausa — verifica o modifica"
                            else "Inquadra l'etichetta di spedizione per l'OCR automatico",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.CameraAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = "Consenti la fotocamera per scansionare gli indirizzi con OCR",
                        style = MaterialTheme.typography.titleSmall
                    )
                    OutlinedButton(
                        onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                        modifier = Modifier.testTag("request_camera_button")
                    ) {
                        Text("Attiva fotocamera OCR")
                    }
                }
            }
        }

        // 2. Detected OCR Line Chips
        if (detectedLines.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Righe rilevate (tocca per inserire nell'indirizzo):",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    detectedLines.forEach { line ->
                        AssistChip(
                            onClick = {
                                addressText = if (addressText.isBlank()) line
                                else "$addressText, $line"
                            },
                            label = { Text(line, maxLines = 1) }
                        )
                    }
                }
            }
        }

        // 3. Editable Address Confirmation Form
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Conferma o inserisci destinazione",
                    style = MaterialTheme.typography.titleMedium
                )

                OutlinedTextField(
                    value = addressText,
                    onValueChange = { addressText = it },
                    label = { Text("Indirizzo completo (Via, Civico, CAP, Città)") },
                    trailingIcon = {
                        if (addressText.isNotEmpty()) {
                            IconButton(onClick = { addressText = "" }) {
                                Icon(Icons.Filled.Clear, contentDescription = "Pulisci indirizzo")
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("address_input_field")
                )

                OutlinedTextField(
                    value = recipientText,
                    onValueChange = { recipientText = it },
                    label = { Text("Destinatario (opzionale)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("recipient_input_field")
                )

                OutlinedTextField(
                    value = notesText,
                    onValueChange = { notesText = it },
                    label = { Text("Note consegna (citofono, piano, contrassegno)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("notes_input_field")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            addressText = ""
                            recipientText = ""
                            notesText = ""
                            detectedLines = emptyList()
                            isScanningPaused = false
                        },
                        modifier = Modifier.weight(0.4f)
                    ) {
                        Text("Nuova")
                    }

                    Button(
                        onClick = {
                            viewModel.addStopWithGeocoding(
                                context = context,
                                rawAddress = addressText,
                                recipientName = recipientText,
                                notes = notesText,
                                onAdded = {
                                    addressText = ""
                                    recipientText = ""
                                    notesText = ""
                                    detectedLines = emptyList()
                                    isScanningPaused = false
                                    onStopAddedNavigateToRoute()
                                }
                            )
                        },
                        enabled = !isBusy && addressText.trim().length >= 3,
                        modifier = Modifier
                            .weight(0.6f)
                            .height(48.dp)
                            .testTag("add_stop_button")
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Ricerca...")
                        } else {
                            Icon(Icons.Filled.AddLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Aggiungi al giro")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalGetImage::class)
private fun processOcrFrame(
    imageProxy: androidx.camera.core.ImageProxy,
    isPaused: Boolean,
    lastAnalyzedMs: Long,
    onTimestampUpdate: (Long) -> Unit,
    textRecognizer: com.google.mlkit.vision.text.TextRecognizer,
    onParsed: (String) -> Unit
) {
    val now = System.currentTimeMillis()
    if (isPaused || now - lastAnalyzedMs < 550L) {
        imageProxy.close()
        return
    }
    val mediaImage = imageProxy.image
    if (mediaImage == null) {
        imageProxy.close()
        return
    }

    onTimestampUpdate(now)
    val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
    textRecognizer.process(image)
        .addOnSuccessListener { visionText ->
            if (visionText.text.isNotBlank()) {
                onParsed(visionText.text)
            }
        }
        .addOnFailureListener { e ->
            Log.w("ScannerOCR", "OCR recognition failed: ${e.message}")
        }
        .addOnCompleteListener {
            imageProxy.close()
        }
}
