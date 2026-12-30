package com.example.ui.home

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.FaceRetouchingNatural
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.R
import com.example.domain.model.FaceBox
import com.example.domain.model.LastResultItem
import com.example.ui.components.ConsentReminderCard
import com.example.ui.components.FaceBoxOverlay
import com.example.ui.components.ModelStatusBanner
import com.example.ui.components.SwapMeLogo
import java.io.File

@Composable
fun HomeScreen(
    uiState: HomeUiState,
    onSourcePhotoSelected: (String?) -> Unit,
    onTargetPhotoSelected: (String?) -> Unit,
    onTargetFaceSelected: (Int) -> Unit,
    onConsentChanged: (Boolean) -> Unit,
    onDetectFaces: () -> Unit,
    onCancelDetectFaces: () -> Unit = {},
    onResetPhotos: () -> Unit,
    onDismissDetectionMessage: () -> Unit,
    onOpenConfig: () -> Unit = {},
    onStartSwap: (sourceUri: String, targetUri: String, selectedFaceId: Int?) -> Unit,
    onOpenModels: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onViewLastResult: (LastResultItem) -> Unit = {},
    onDeleteLastResult: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var previewDialogData by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showDeleteLastResultDialog by remember { mutableStateOf(false) }

    val sourcePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) onSourcePhotoSelected(uri.toString())
    }

    val targetPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) onTargetPhotoSelected(uri.toString())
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
                .testTag("home_screen_list"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                SwapMeHeader(onOpenSettings = onOpenSettings)
            }

            item {
                ModelStatusBanner(
                    status = uiState.modelOverallStatus,
                    missingCount = uiState.modelSuiteStatus.missingRequiredIds.size,
                    onOpenModels = onOpenModels,
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.home_section_create),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    if (uiState.sourceUri != null || uiState.targetUri != null) {
                        TextButton(
                            onClick = onResetPhotos,
                            modifier = Modifier.testTag("reset_photos_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(text = stringResource(R.string.home_clear_selection))
                        }
                    }
                }
            }

            item {
                PhotoSlotCard(
                    title = stringResource(R.string.home_source_face_title),
                    subtitle = stringResource(R.string.home_source_face_hint),
                    imageUri = uiState.sourceUri,
                    placeholderIcon = Icons.Outlined.Face,
                    detectedFaceCount = uiState.sourceFaces.size,
                    imageContentDescription = stringResource(R.string.cd_source_preview),
                    facesOverlay = uiState.sourceFaces,
                    selectedFaceId = uiState.sourceFaces.firstOrNull()?.id,
                    interactiveOverlay = false,
                    showDebugLandmarks = uiState.settings.showDebugLandmarks,
                    onFaceSelected = {},
                    onPreviewClick = {
                        uiState.sourceUri?.let { previewDialogData = "Source Face" to it }
                    },
                    onPickClick = {
                        sourcePicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    onRemoveClick = { onSourcePhotoSelected(null) },
                    cardTestTag = "source_face_card",
                    pickButtonTestTag = "pick_source_face_button",
                    removeButtonTestTag = "remove_source_face_button",
                    zoomButtonTestTag = "zoom_source_face_button",
                )
            }

            item {
                PhotoSlotCard(
                    title = stringResource(R.string.home_target_photo_title),
                    subtitle = stringResource(R.string.home_target_photo_hint),
                    imageUri = uiState.targetUri,
                    placeholderIcon = Icons.Outlined.PhotoLibrary,
                    detectedFaceCount = uiState.targetFaces.size,
                    imageContentDescription = stringResource(R.string.cd_target_preview),
                    facesOverlay = uiState.targetFaces,
                    selectedFaceId = uiState.selectedTargetFaceId,
                    interactiveOverlay = true,
                    showDebugLandmarks = uiState.settings.showDebugLandmarks,
                    onFaceSelected = onTargetFaceSelected,
                    onPreviewClick = {
                        uiState.targetUri?.let { previewDialogData = "Target Photo" to it }
                    },
                    onPickClick = {
                        targetPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    onRemoveClick = { onTargetPhotoSelected(null) },
                    cardTestTag = "target_photo_card",
                    pickButtonTestTag = "pick_target_photo_button",
                    removeButtonTestTag = "remove_target_photo_button",
                    zoomButtonTestTag = "zoom_target_photo_button",
                )
            }

            item {
                AnimatedVisibility(visible = uiState.targetFaces.size > 1) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = stringResource(R.string.home_multi_face_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = stringResource(R.string.home_multi_face_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                        }
                    }
                }
            }

            item {
                AnimatedVisibility(visible = uiState.detectionError != null || uiState.detectionMessage != null) {
                    val isError = uiState.detectionError != null
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("detection_feedback_card"),
                        color = if (isError) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = uiState.detectionError?.userMessage ?: uiState.detectionMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = onDismissDetectionMessage,
                                modifier = Modifier.testTag("dismiss_detection_feedback"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Tutup pesan",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (uiState.sourceUri != null || uiState.targetUri != null) {
                item {
                    if (uiState.isDetectingFaces) {
                        OutlinedButton(
                            onClick = onCancelDetectFaces,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("cancel_detect_faces_button"),
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.home_cancel_detect_cta))
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = onDetectFaces,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("detect_faces_button"),
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.FaceRetouchingNatural,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.home_detect_faces_cta))
                            }
                            if (uiState.hasBothPhotos) {
                                OutlinedButton(
                                    onClick = onOpenConfig,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("open_config_button"),
                                    shape = MaterialTheme.shapes.medium,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Tune,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.home_configure_cta))
                                }
                            }
                        }
                    }
                }
            }

            item {
                ConsentReminderCard(
                    acknowledged = uiState.settings.consentAcknowledged,
                    onAcknowledgedChange = onConsentChanged,
                )
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val src = uiState.sourceUri ?: return@Button
                            val tgt = uiState.targetUri ?: return@Button
                            onStartSwap(src, tgt, uiState.selectedTargetFaceId)
                        },
                        enabled = uiState.canStartSwap,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("start_swap_button"),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoFixHigh,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.home_swap_cta),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }

                    val disabledReason = when {
                        !uiState.hasBothPhotos -> stringResource(R.string.home_swap_readiness_need_photos)
                        !uiState.modelsReady -> stringResource(R.string.home_swap_readiness_need_models)
                        uiState.needsFaceSelection -> stringResource(R.string.home_swap_readiness_need_face)
                        !uiState.settings.consentAcknowledged -> stringResource(R.string.home_swap_readiness_need_consent)
                        else -> null
                    }
                    if (disabledReason != null) {
                        Text(
                            text = disabledReason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("swap_disabled_reason"),
                        )
                    }
                }
            }

            item {
                LastResultSection(
                    lastResult = uiState.lastResult,
                    onViewResult = onViewLastResult,
                    onDeleteClick = { showDeleteLastResultDialog = true },
                )
            }

            item {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    if (showDeleteLastResultDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteLastResultDialog = false },
            title = { Text(stringResource(R.string.home_last_result_delete_title)) },
            text = { Text(stringResource(R.string.home_last_result_delete_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteLastResult()
                        showDeleteLastResultDialog = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_delete_last_result_button"),
                ) {
                    Text(stringResource(R.string.dialog_confirm_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteLastResultDialog = false }) {
                    Text(stringResource(R.string.dialog_cancel))
                }
            },
        )
    }

    previewDialogData?.let { (label, uri) ->
        Dialog(
            onDismissRequest = { previewDialogData = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xE6263746))
                    .padding(20.dp)
                    .testTag("fullscreen_preview_dialog"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                    )
                    IconButton(
                        onClick = { previewDialogData = null },
                        modifier = Modifier.testTag("close_preview_dialog_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Tutup pratinjau",
                            tint = Color.White,
                        )
                    }
                }
                AsyncImage(
                    model = uri,
                    contentDescription = label,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.Center)
                        .clip(MaterialTheme.shapes.medium),
                )
            }
        }
    }
}

@Composable
private fun SwapMeHeader(
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f),
        ) {
            SwapMeLogo(size = 44.dp)
            Column {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = stringResource(R.string.app_tagline),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(
            onClick = onOpenSettings,
            modifier = Modifier.testTag("home_settings_button"),
        ) {
            Icon(
                imageVector = Icons.Outlined.Settings,
                contentDescription = stringResource(R.string.cd_open_settings),
                tint = MaterialTheme.colorScheme.onBackground,
            )
        }
    }
}

@Composable
private fun LastResultSection(
    lastResult: LastResultItem?,
    onViewResult: (LastResultItem) -> Unit,
    onDeleteClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .testTag("last_result_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.home_last_result_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        if (lastResult == null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("last_result_empty_state"),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(
                    text = stringResource(R.string.home_last_result_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        } else {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("last_result_card"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = MaterialTheme.shapes.medium,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AsyncImage(
                        model = File(lastResult.afterImagePath),
                        contentDescription = stringResource(R.string.cd_last_result_thumbnail),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp)),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "${lastResult.outputWidth} × ${lastResult.outputHeight} px · ${lastResult.outputFormat.label}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                onClick = { onViewResult(lastResult) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("view_last_result_button"),
                            ) {
                                Text(stringResource(R.string.home_last_result_view))
                            }
                            TextButton(
                                onClick = onDeleteClick,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error,
                                ),
                                modifier = Modifier.testTag("delete_last_result_button"),
                            ) {
                                Text(stringResource(R.string.home_last_result_delete))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoSlotCard(
    title: String,
    subtitle: String,
    imageUri: String?,
    placeholderIcon: ImageVector,
    detectedFaceCount: Int,
    imageContentDescription: String,
    facesOverlay: List<FaceBox>,
    selectedFaceId: Int?,
    interactiveOverlay: Boolean = true,
    showDebugLandmarks: Boolean = true,
    onFaceSelected: (Int) -> Unit,
    onPreviewClick: () -> Unit,
    onPickClick: () -> Unit,
    onRemoveClick: () -> Unit,
    cardTestTag: String,
    pickButtonTestTag: String,
    removeButtonTestTag: String,
    zoomButtonTestTag: String,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(cardTestTag),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(
            width = 1.dp,
            color = if (imageUri != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        ),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(
                            imageVector = placeholderIcon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(8.dp)
                                .size(18.dp),
                        )
                    }
                    Column {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        if (detectedFaceCount > 0) {
                            Text(
                                text = "$detectedFaceCount wajah terdeteksi",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    }
                }
                if (imageUri != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onPreviewClick,
                            modifier = Modifier.testTag(zoomButtonTestTag),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ZoomIn,
                                contentDescription = stringResource(R.string.home_preview_zoom),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        IconButton(
                            onClick = onRemoveClick,
                            modifier = Modifier.testTag(removeButtonTestTag),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = stringResource(R.string.home_remove_photo),
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (imageUri == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(132.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
                        .clickable(onClick = onPickClick)
                        .testTag(pickButtonTestTag),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(16.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AddPhotoAlternate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp),
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.home_pick_photo),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    var imageAspectRatio by remember(imageUri) { mutableStateOf(4f / 3f) }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(imageAspectRatio.coerceIn(0.65f, 2.2f))
                            .clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .clickable(onClick = onPreviewClick),
                    ) {
                        AsyncImage(
                            model = imageUri,
                            contentDescription = imageContentDescription,
                            contentScale = ContentScale.Fit,
                            onSuccess = { success ->
                                val size = success.painter.intrinsicSize
                                if (size.width > 0f && size.height > 0f) {
                                    imageAspectRatio = size.width / size.height
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (facesOverlay.isNotEmpty() && showDebugLandmarks) {
                            FaceBoxOverlay(
                                faces = facesOverlay,
                                selectedFaceId = selectedFaceId,
                                onFaceSelected = onFaceSelected,
                                showLandmarks = true,
                                interactive = interactiveOverlay,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else if (facesOverlay.isNotEmpty() && interactiveOverlay) {
                            FaceBoxOverlay(
                                faces = facesOverlay,
                                selectedFaceId = selectedFaceId,
                                onFaceSelected = onFaceSelected,
                                showLandmarks = false,
                                interactive = true,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onPickClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag(pickButtonTestTag),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    ) {
                        Text(
                            text = stringResource(R.string.home_change_photo),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}
