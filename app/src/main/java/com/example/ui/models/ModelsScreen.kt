package com.example.ui.models

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.ModelStatus
import com.example.domain.model.ModelValidationResult

@Composable
fun ModelsScreen(
    uiState: ModelsUiState,
    onRefresh: () -> Unit,
    onImportModel: (modelId: String, uri: Uri) -> Unit,
    onRemoveModel: (modelId: String) -> Unit,
    modifier: Modifier = Modifier,
    onRunRealValidation: (() -> Unit)? = null,
) {
    var pendingImportModelId by remember { mutableStateOf<String?>(null) }
    var pendingRemoveModelId by remember { mutableStateOf<String?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        val targetId = pendingImportModelId
        if (uri != null && targetId != null) {
            onImportModel(targetId, uri)
        }
        pendingImportModelId = null
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("models_screen_list"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.models_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = stringResource(R.string.models_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(
                        onClick = onRefresh,
                        enabled = !uiState.isBusy,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("refresh_models_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.models_refresh))
                    }
                }
            }

            if (uiState.feedbackMessage != null) {
                item {
                    Surface(
                        color = if (uiState.isErrorFeedback) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = uiState.feedbackMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shape = MaterialTheme.shapes.large,
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = stringResource(R.string.models_guide_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                        }
                        Text(
                            text = stringResource(R.string.models_no_auto_download),
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = stringResource(R.string.models_guide_step_1),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = stringResource(R.string.models_guide_step_2),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = stringResource(R.string.models_guide_step_3),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        if (onRunRealValidation != null) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Button(
                                onClick = onRunRealValidation,
                                enabled = !uiState.isBusy,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("run_real_validation_button"),
                            ) {
                                Text(
                                    if (uiState.isValidatingReal) {
                                        "Memvalidasi ONNX Runtime…"
                                    } else {
                                        "Validasi Model Asli (ONNX Runtime)"
                                    },
                                )
                            }
                        }
                    }
                }
            }

            if (uiState.realValidationReport.isNotEmpty()) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("real_validation_report_card"),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Laporan Validasi ONNX Asli (Stage 2B.4)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            uiState.realValidationReport.forEach { entry ->
                                val ok = entry.stage == com.example.ai.RealModelValidationStage.REAL_INFERENCE_SUCCESS
                                val unpinned = entry.hashStatus == "UNPINNED"
                                Surface(
                                    color = when {
                                        !ok -> MaterialTheme.colorScheme.errorContainer
                                        unpinned -> MaterialTheme.colorScheme.tertiaryContainer
                                        else -> MaterialTheme.colorScheme.secondaryContainer
                                    },
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = "${entry.fileName} — ${entry.stage.label}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = when {
                                                !ok -> MaterialTheme.colorScheme.error
                                                unpinned -> MaterialTheme.colorScheme.tertiary
                                                else -> MaterialTheme.colorScheme.secondary
                                            },
                                        )
                                        Text(
                                            text = "File: ${if (entry.fileFound) "Ditemukan" else "Tidak ditemukan"} · Ukuran: ${entry.fileSizeBytes?.let { String.format(java.util.Locale.US, "%d B (%.2f MB)", it, it / (1024.0 * 1024.0)) } ?: "-"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onBackground,
                                        )
                                        Text(
                                            text = "SHA-256 aktual: ${entry.computedSha256 ?: "-"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onBackground,
                                        )
                                        Text(
                                            text = "SHA-256 manifest: ${entry.expectedSha256 ?: "UNPINNED (null)"} · Status hash: ${entry.hashStatus}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (unpinned) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onBackground,
                                        )
                                        Text(
                                            text = "Tensor IN aktual: ${entry.actualInputsSummary}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = "Tensor OUT aktual: ${entry.actualOutputsSummary}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = "Session ONNX: ${if (entry.sessionCreated) "Dibuat" else "Gagal/Belum"} · Opset: ${entry.detectedOpset ?: "-"} · Provider: ${entry.providerUsed?.name ?: "-"} (fallback=${entry.usedCpuFallback})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onBackground,
                                        )
                                        Text(
                                            text = String.format(
                                                java.util.Locale.US,
                                                "Load: %d ms · Infer: %d ms · RAM: %.1f→%.1f MB · Session ditutup: %s",
                                                entry.loadTimeMs,
                                                entry.inferenceTimeMs,
                                                entry.ramBeforeMb,
                                                entry.ramPeakMb,
                                                if (entry.sessionClosedCleanly) "Ya" else "Tidak",
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = entry.detail,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onBackground,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            items(uiState.suiteStatus.items, key = { it.spec.id }) { item ->
                ModelSlotCard(
                    validation = item,
                    onImportClick = {
                        pendingImportModelId = item.spec.id
                        filePicker.launch(arrayOf("*/*"))
                    },
                    onRemoveClick = {
                        pendingRemoveModelId = item.spec.id
                    },
                )
            }
        }
    }

    pendingRemoveModelId?.let { id ->
        AlertDialog(
            onDismissRequest = { pendingRemoveModelId = null },
            title = { Text(stringResource(R.string.models_remove_confirm_title)) },
            text = { Text(stringResource(R.string.models_remove_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRemoveModel(id)
                        pendingRemoveModelId = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(R.string.models_remove))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoveModelId = null }) {
                    Text(stringResource(R.string.dialog_cancel))
                }
            },
        )
    }
}

@Composable
private fun ModelSlotCard(
    validation: ModelValidationResult,
    onImportClick: () -> Unit,
    onRemoveClick: () -> Unit,
) {
    val isReady = validation.status == ModelStatus.MODEL_READY || validation.status == ModelStatus.ENGINE_READY
    val isInvalid = validation.status == ModelStatus.MODEL_INVALID
    val isIncompatible = validation.status == ModelStatus.MODEL_INCOMPATIBLE
    val isDependencyMissing = validation.status == ModelStatus.MODEL_DEPENDENCY_MISSING
    val statusColor = when {
        isReady -> MaterialTheme.colorScheme.secondary
        isInvalid || isIncompatible -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.tertiary
    }
    val statusBg = when {
        isReady -> MaterialTheme.colorScheme.secondaryContainer
        isInvalid || isIncompatible -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.tertiaryContainer
    }
    val statusLabel = when (validation.status) {
        ModelStatus.ENGINE_READY -> stringResource(R.string.models_status_engine_ready)
        ModelStatus.MODEL_READY -> stringResource(R.string.models_status_ready)
        ModelStatus.MODEL_INVALID -> stringResource(R.string.models_status_invalid)
        ModelStatus.MODEL_INCOMPATIBLE -> stringResource(R.string.models_status_incompatible)
        ModelStatus.MODEL_DEPENDENCY_MISSING -> stringResource(R.string.models_status_dependency_missing)
        ModelStatus.MODEL_NOT_INSTALLED -> stringResource(R.string.models_status_missing)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("model_slot_${validation.spec.id}"),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = validation.spec.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "${validation.spec.fileName} · v${validation.spec.version} · Input ${validation.spec.inputWidth}×${validation.spec.inputHeight}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    color = statusBg,
                    shape = RoundedCornerShape(50),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = when {
                                isReady -> Icons.Rounded.CheckCircle
                                isInvalid || isIncompatible -> Icons.Rounded.ErrorOutline
                                else -> Icons.Rounded.WarningAmber
                            },
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                        )
                    }
                }
            }

            Text(
                text = validation.spec.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (validation.compatibilityNote.isNotBlank()) {
                Text(
                    text = "Kompatibilitas: ${validation.compatibilityNote}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (validation.isCompatible) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                )
            }
            Text(
                text = "Lisensi: ${validation.spec.licenseRequirement}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            if (validation.spec.sourceUrl.isNotBlank()) {
                Text(
                    text = "Sumber resmi: ${validation.spec.sourceUrl}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val expectedInShape = validation.spec.inputShape.ifEmpty {
                listOf(1L, 3L, validation.spec.inputHeight.toLong(), validation.spec.inputWidth.toLong())
            }
            Text(
                text = "Input: ${validation.spec.inputTensorName} $expectedInShape" +
                    if (validation.spec.additionalInputs.isNotEmpty()) {
                        " + ${validation.spec.additionalInputs.joinToString { "${it.name} ${it.shape}" }}"
                    } else {
                        ""
                    } +
                    " · Opset ≥${validation.spec.minOpsetVersion}" +
                    if (validation.spec.expectedOutputs.isNotEmpty()) {
                        " · Output: ${validation.spec.expectedOutputs.size} tensor"
                    } else {
                        ""
                    },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (validation.spec.dependencies.isNotEmpty()) {
                Text(
                    text = "Dependency: ${validation.spec.dependencies.joinToString()}" +
                        if (validation.missingDependencies.isNotEmpty()) {
                            " (kurang: ${validation.missingDependencies.joinToString()})"
                        } else {
                            ""
                        },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (validation.missingDependencies.isEmpty()) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.tertiary
                    },
                )
            }
            if (validation.detectedOpset != null) {
                Text(
                    text = "Opset terdeteksi: ${validation.detectedOpset}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (validation.isCompatible) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                )
            }
            if (!validation.spec.expectedSha256.isNullOrBlank()) {
                Text(
                    text = "SHA-256 resmi: ${validation.spec.expectedSha256.take(24)}…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = "SHA-256 manifest: UNPINNED (integritas belum terverifikasi)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            if (validation.computedSha256 != null) {
                Text(
                    text = "SHA-256 terpasang: ${validation.computedSha256.take(24)}…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
            if (validation.actualInputSummary != null || validation.actualOutputSummary != null) {
                Text(
                    text = "Tensor aktual — In: ${validation.actualInputSummary ?: "-"} | Out: ${validation.actualOutputSummary ?: "-"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (validation.tensorValidationPassed == true) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                )
            }
            if (validation.installedSizeBytes != null) {
                val mb = validation.installedSizeBytes / (1024.0 * 1024.0)
                Text(
                    text = String.format(java.util.Locale.US, "Ukuran terpasang: %.2f MB", mb),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onImportClick,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("import_model_${validation.spec.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FileOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.models_import))
                }
                if (isReady || isInvalid || isIncompatible || isDependencyMissing) {
                    OutlinedButton(
                        onClick = onRemoveClick,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("remove_model_${validation.spec.id}"),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = stringResource(R.string.models_remove),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
