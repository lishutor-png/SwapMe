package com.example.ui.process

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.R
import com.example.common.SwapMeError
import com.example.domain.model.OutputFormat
import com.example.ui.components.BeforeAfterSlider
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultScreen(
    uiState: ResultUiState,
    onBack: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onSaveGallery: (OutputFormat) -> Unit,
    onOpenModels: () -> Unit,
    onNewSwap: () -> Unit = onBack,
    diagnosticPreviewsProvider: () -> com.example.ai.InMemoryDiagnosticPreviews? = { null },
    onClearDiagnostics: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.result_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("result_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_navigate_back),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp)
                    .testTag("result_screen_list"),
                contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when {
                    uiState.isProcessing -> {
                        item {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("processing_progress_card"),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                shape = MaterialTheme.shapes.large,
                            ) {
                                Column(
                                    modifier = Modifier.padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    CircularProgressIndicator(
                                        color = MaterialTheme.colorScheme.primary,
                                        strokeWidth = 3.5.dp,
                                        modifier = Modifier.size(44.dp),
                                    )
                                    Spacer(modifier = Modifier.height(16.dp))
                                    Text(
                                        text = stringResource(R.string.result_processing_local),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onBackground,
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = uiState.progress.message,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                    Spacer(modifier = Modifier.height(16.dp))
                                    LinearProgressIndicator(
                                        progress = { uiState.progress.fraction },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.outline,
                                    )
                                    Spacer(modifier = Modifier.height(20.dp))
                                    OutlinedButton(
                                        onClick = onCancel,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("cancel_processing_button"),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = MaterialTheme.colorScheme.error,
                                        ),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Cancel,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.result_cancel))
                                    }
                                }
                            }
                        }
                    }

                    uiState.error != null -> {
                        item {
                            val err = uiState.error
                            val isModelMissing = err is SwapMeError.ModelNotInstalled ||
                                err is SwapMeError.ModelDependencyMissing ||
                                err is SwapMeError.ModelInvalid ||
                                err is SwapMeError.ModelIncompatible
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("result_error_card"),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isModelMissing) {
                                        MaterialTheme.colorScheme.surfaceContainerLow
                                    } else {
                                        MaterialTheme.colorScheme.errorContainer
                                    },
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                shape = MaterialTheme.shapes.large,
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (isModelMissing) {
                                                Icons.Outlined.Memory
                                            } else {
                                                Icons.Rounded.ErrorOutline
                                            },
                                            contentDescription = null,
                                            tint = if (isModelMissing) {
                                                MaterialTheme.colorScheme.tertiary
                                            } else {
                                                MaterialTheme.colorScheme.error
                                            },
                                            modifier = Modifier.size(24.dp),
                                        )
                                        Column {
                                            Text(
                                                text = err.code,
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                color = if (isModelMissing) {
                                                    MaterialTheme.colorScheme.tertiary
                                                } else {
                                                    MaterialTheme.colorScheme.error
                                                },
                                            )
                                            Text(
                                                text = stringResource(R.string.result_error_title),
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onBackground,
                                            )
                                        }
                                    }
                                    Text(
                                        text = err.userMessage,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onBackground,
                                    )
                                    if (isModelMissing) {
                                        Button(
                                            onClick = onOpenModels,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("error_open_models_button"),
                                        ) {
                                            Text(stringResource(R.string.result_model_missing_action))
                                        }
                                    }
                                    if (uiState.lastRequest != null) {
                                        OutlinedButton(
                                            onClick = onRetry,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("retry_swap_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Refresh,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(stringResource(R.string.result_retry))
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = onBack,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp),
                                    ) {
                                        Text(stringResource(R.string.result_back_home))
                                    }
                                }
                            }
                        }
                    }

                    uiState.result != null -> {
                        val result = uiState.result
                        item {
                            var showBeforeAfter by remember { mutableStateOf(false) }
                            var showZoomInspector by remember { mutableStateOf(false) }
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = !showBeforeAfter,
                                        onClick = { showBeforeAfter = false },
                                        label = { Text(stringResource(R.string.result_view_final)) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.primary,
                                        ),
                                        modifier = Modifier.testTag("toggle_final_blend_chip"),
                                    )
                                    FilterChip(
                                        selected = showBeforeAfter,
                                        onClick = { showBeforeAfter = true },
                                        label = { Text(stringResource(R.string.result_view_compare)) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.primary,
                                        ),
                                        modifier = Modifier.testTag("toggle_before_after_chip"),
                                    )
                                }

                                if (showBeforeAfter) {
                                    BeforeAfterSlider(
                                        beforeModel = File(result.beforePath),
                                        afterModel = File(result.afterPath),
                                        modifier = Modifier.aspectRatio(4f / 3f),
                                    )
                                    Text(
                                        text = stringResource(R.string.result_slider_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(4f / 3f)
                                            .clip(MaterialTheme.shapes.large)
                                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
                                            .clickable { showZoomInspector = true }
                                            .testTag("final_blend_preview"),
                                    ) {
                                        AsyncImage(
                                            model = File(result.afterPath),
                                            contentDescription = stringResource(R.string.cd_result_preview),
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }

                                OutlinedButton(
                                    onClick = { showZoomInspector = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("inspect_zoom_button"),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ZoomIn,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.result_inspect))
                                }

                                if (showZoomInspector) {
                                    ZoomInspectionDialog(
                                        beforePath = result.beforePath,
                                        afterPath = result.afterPath,
                                        rawGhostPath = result.rawSwapPath,
                                        onDismiss = { showZoomInspector = false },
                                    )
                                }
                            }
                        }

                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = stringResource(R.string.result_save_gallery),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onBackground,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Button(
                                        onClick = { onSaveGallery(OutputFormat.JPEG) },
                                        enabled = !uiState.isSavingGallery,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("save_jpeg_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.SaveAlt,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.result_save_jpeg))
                                    }
                                    OutlinedButton(
                                        onClick = { onSaveGallery(OutputFormat.PNG) },
                                        enabled = !uiState.isSavingGallery,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("save_png_button"),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                                    ) {
                                        Text(stringResource(R.string.result_save_png))
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = { shareResultImage(context, result.afterPath) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("share_result_button"),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Share,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.result_share))
                                    }
                                    OutlinedButton(
                                        onClick = onNewSwap,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("new_swap_button"),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    ) {
                                        Text(stringResource(R.string.result_new_swap))
                                    }
                                }
                            }
                        }

                        if (uiState.galleryMessage != null) {
                            item {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = uiState.galleryMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        modifier = Modifier.padding(12.dp),
                                    )
                                }
                            }
                        }

                        item {
                            var showTechnicalDetails by remember { mutableStateOf(false) }
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("technical_details_card"),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                shape = MaterialTheme.shapes.medium,
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { showTechnicalDetails = !showTechnicalDetails }
                                            .padding(horizontal = 14.dp, vertical = 12.dp)
                                            .testTag("technical_details_toggle"),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Text(
                                                text = stringResource(R.string.result_technical_details),
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onBackground,
                                            )
                                        }
                                        Icon(
                                            imageVector = if (showTechnicalDetails) {
                                                Icons.Rounded.ExpandLess
                                            } else {
                                                Icons.Rounded.ExpandMore
                                            },
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    AnimatedVisibility(visible = showTechnicalDetails) {
                                        Column(
                                            modifier = Modifier.padding(
                                                start = 14.dp,
                                                end = 14.dp,
                                                bottom = 14.dp,
                                            ),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(
                                                text = "Resolusi asli: ${result.outputWidth} × ${result.outputHeight} px",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onBackground,
                                            )
                                            if (result.durationMs > 0L) {
                                                Text(
                                                    text = "Durasi proses: ${result.durationMs} ms",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            Text(
                                                text = "Akselerasi: ${result.executionProviderUsed.label}" +
                                                    if (result.usedCpuFallback) " (CPU fallback)" else "",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            result.telemetry?.let { tel ->
                                                Text(
                                                    text = String.format(
                                                        Locale.US,
                                                        "RAM: %.1f → %.1f MB (puncak) · Session ditutup: %s",
                                                        tel.ramBeforeMb,
                                                        tel.ramPeakMb,
                                                        if (tel.sessionsClosedCleanly) "Ya" else "Tidak",
                                                    ),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                Text(
                                                    text = "Tahap — Deteksi: ${tel.detectionMs}ms · Align: ${tel.alignmentMs}ms · ArcFace: ${tel.arcFaceMs}ms · CrossFace: ${tel.crossFaceMs}ms · GHOST: ${tel.ghostSwapMs}ms · Blend: ${tel.blendingMs}ms",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                Text(
                                                    text = "Provider — ArcFace: ${tel.arcFaceProvider?.name ?: "-"} · CrossFace: ${tel.crossFaceProvider?.name ?: "-"} · GHOST: ${tel.ghostProvider?.name ?: "-"}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            result.diagnostics?.let { diag ->
                                                var showDiagnosticPreviews by remember { mutableStateOf(false) }
                                                Spacer(modifier = Modifier.height(6.dp))
                                                Text(
                                                    text = "Diagnostik Akurasi Identitas (RAM, tanpa simpan embedding)",
                                                    style = MaterialTheme.typography.labelMedium.copy(
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                    color = MaterialTheme.colorScheme.onBackground,
                                                )
                                                diag.sourceAlignment?.let { s ->
                                                    Text(
                                                        text = String.format(
                                                            Locale.US,
                                                            "Source Align: %s · %s (%dpx) · rot=%.1f° · scale=%.2f · eyeL<R=%s · mouthL<R=%s%s",
                                                            s.landmarkSource,
                                                            s.templateName,
                                                            s.outputSize,
                                                            s.rotationDegrees,
                                                            s.scale,
                                                            s.eyeOrderImageLeftToRight,
                                                            s.mouthOrderImageLeftToRight,
                                                            if (s.fallbackTriggered) " [FALLBACK]" else "",
                                                        ),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (!s.eyeOrderImageLeftToRight || kotlin.math.abs(s.rotationDegrees) > 90f) {
                                                            MaterialTheme.colorScheme.error
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        },
                                                    )
                                                }
                                                diag.targetAlignment?.let { t ->
                                                    Text(
                                                        text = String.format(
                                                            Locale.US,
                                                            "Target Align: %s · %s (%dpx) · rot=%.1f° · scale=%.2f · eyeL<R=%s · mouthL<R=%s%s",
                                                            t.landmarkSource,
                                                            t.templateName,
                                                            t.outputSize,
                                                            t.rotationDegrees,
                                                            t.scale,
                                                            t.eyeOrderImageLeftToRight,
                                                            t.mouthOrderImageLeftToRight,
                                                            if (t.fallbackTriggered) " [FALLBACK]" else "",
                                                        ),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (!t.eyeOrderImageLeftToRight || kotlin.math.abs(t.rotationDegrees) > 90f) {
                                                            MaterialTheme.colorScheme.error
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        },
                                                    )
                                                }
                                                diag.arcFaceStats?.let { a ->
                                                    Text(
                                                        text = String.format(
                                                            Locale.US,
                                                            "ArcFace: %s · dim=%d · finite=%s · zero=%s · rawNorm=%s · outNorm=%.3f",
                                                            a.status,
                                                            a.dimension,
                                                            a.allFinite,
                                                            a.allZero,
                                                            a.rawL2Norm?.let { String.format(Locale.US, "%.3f", it) } ?: "-",
                                                            a.outputL2Norm,
                                                        ),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                                diag.crossFaceStats?.let { c ->
                                                    val cosStr = diag.arcFaceToCrossFaceCosine?.let {
                                                        String.format(Locale.US, "%.3f", it)
                                                    } ?: "-"
                                                    Text(
                                                        text = String.format(
                                                            Locale.US,
                                                            "CrossFace: %s · dim=%d · finite=%s · zero=%s · rawNorm=%s · outNorm=%.3f · cos(A,C)=%s (ruang berbeda)",
                                                            c.status,
                                                            c.dimension,
                                                            c.allFinite,
                                                            c.allZero,
                                                            c.rawL2Norm?.let { String.format(Locale.US, "%.3f", it) } ?: "-",
                                                            c.outputL2Norm,
                                                            cosStr,
                                                        ),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                    Text(
                                                        text = String.format(
                                                            Locale.US,
                                                            "GHOST Input Emb (CrossFace out): range=[%.4f, %.4f] · mean|v|=%.4f · L2=%.3f",
                                                            c.minVal,
                                                            c.maxVal,
                                                            c.meanAbsVal,
                                                            c.outputL2Norm,
                                                        ),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                                diag.ghostRawStats?.let { g ->
                                                    Text(
                                                        text = String.format(
                                                            Locale.US,
                                                            "GHOST Raw: n=%d · finite=%s · range=[%.2f, %.2f] · mean=%.2f · nonZero=%.1f%%",
                                                            g.elementCount,
                                                            g.allFinite,
                                                            g.minVal,
                                                            g.maxVal,
                                                            g.meanVal,
                                                            g.nonZeroRatio * 100f,
                                                        ),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                                Text(
                                                    text = "Compositing: ${diag.targetResolution} → ${diag.outputResolution} · colorHarm=${diag.colorHarmonizationEnabled} · feather=${String.format(Locale.US, "%.2f", diag.featherStrength)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                if (uiState.diagnosticPreviewsAvailable) {
                                                    Spacer(modifier = Modifier.height(6.dp))
                                                    OutlinedButton(
                                                        onClick = { showDiagnosticPreviews = true },
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(48.dp)
                                                            .testTag("open_diagnostic_previews_button"),
                                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                                    ) {
                                                        Text("Lihat Preview Diagnostik (RAM)")
                                                    }
                                                }
                                                if (showDiagnosticPreviews) {
                                                    DiagnosticPreviewDialog(
                                                        previews = diagnosticPreviewsProvider(),
                                                        onClear = {
                                                            onClearDiagnostics()
                                                            showDiagnosticPreviews = false
                                                        },
                                                        onDismiss = { showDiagnosticPreviews = false },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        item {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                shape = MaterialTheme.shapes.large,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.result_no_result_yet),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                    Button(
                                        onClick = onBack,
                                        modifier = Modifier.height(48.dp),
                                    ) {
                                        Text(stringResource(R.string.result_back_home))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun shareResultImage(context: Context, imagePath: String) {
    val file = File(imagePath)
    if (!file.exists()) return
    val uri = runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull() ?: return
    val mimeType = if (file.extension.equals("png", ignoreCase = true)) "image/png" else "image/jpeg"
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, context.getString(R.string.result_share)))
}

@Composable
private fun ZoomInspectionDialog(
    beforePath: String,
    afterPath: String,
    rawGhostPath: String?,
    onDismiss: () -> Unit,
) {
    val tabs = buildList {
        add("Target" to beforePath)
        if (!rawGhostPath.isNullOrBlank()) {
            add("GHOST 256" to rawGhostPath)
        }
        add("Final Blend" to afterPath)
    }
    var selectedTab by remember { mutableIntStateOf(tabs.lastIndex) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Inspeksi Visual (${String.format(Locale.US, "%.1f", scale)}×)",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
                        Text("Tutup")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    tabs.forEachIndexed { idx, (label, _) ->
                        FilterChip(
                            selected = selectedTab == idx,
                            onClick = {
                                selectedTab = idx
                                scale = 1f
                                offsetX = 0f
                                offsetY = 0f
                            },
                            label = { Text(label) },
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .pointerInput(selectedTab) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 6f)
                                scale = nextScale
                                if (nextScale == 1f) {
                                    offsetX = 0f
                                    offsetY = 0f
                                } else {
                                    offsetX += pan.x
                                    offsetY += pan.y
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = File(tabs[selectedTab].second),
                        contentDescription = tabs[selectedTab].first,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offsetX,
                                translationY = offsetY,
                            ),
                    )
                }
                Text(
                    text = "Cubit dua jari untuk memperbesar hingga 6× dan geser untuk memeriksa tepi mask, warna kulit, serta detail wajah.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun DiagnosticPreviewDialog(
    previews: com.example.ai.InMemoryDiagnosticPreviews?,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    val entries = remember(previews) {
        buildList {
            previews?.sourceCrop112?.takeIf { !it.isRecycled }?.let { add("Source Crop 112" to it) }
            previews?.targetCrop256?.takeIf { !it.isRecycled }?.let { add("Target Crop 256" to it) }
            previews?.sourceAlignmentOverlay?.takeIf { !it.isRecycled }?.let { add("Align Source" to it) }
            previews?.targetAlignmentOverlay?.takeIf { !it.isRecycled }?.let { add("Align Target" to it) }
            previews?.rawGhost256?.takeIf { !it.isRecycled }?.let { add("GHOST 256 Raw" to it) }
            previews?.finalBlendPreview?.takeIf { !it.isRecycled }?.let { add("Final Blend" to it) }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Preview Diagnostik (RAM)",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("close_diagnostic_dialog_button"),
                    ) {
                        Text("Tutup")
                    }
                }
                Text(
                    text = "Hanya disimpan sementara di RAM. Tidak ada vektor embedding yang disimpan ke file/database.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (entries.isEmpty()) {
                        item {
                            Text(
                                text = "Preview diagnostik tidak tersedia atau sudah dibersihkan dari RAM.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        items(entries.size) { idx ->
                            val (label, bitmap) = entries[idx]
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "$label (${bitmap.width}×${bitmap.height})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onBackground,
                                )
                                Image(
                                    bitmap = bitmap.asImageBitmap(),
                                    contentDescription = label,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(1f)
                                        .clip(MaterialTheme.shapes.medium)
                                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                        .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium),
                                )
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = onClear,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("clear_diagnostic_ram_button"),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text("Bersihkan dari RAM")
                }
            }
        }
    }
}
