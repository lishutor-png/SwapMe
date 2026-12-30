package com.example.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.OutputFormat
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onExecutionProviderChange: (ExecutionProvider) -> Unit,
    onPreserveResolutionChange: (Boolean) -> Unit,
    onEnableRestorationChange: (Boolean) -> Unit,
    onColorHarmonizationChange: (Boolean) -> Unit,
    onBlendFeatherChange: (Float) -> Unit,
    onOutputFormatChange: (OutputFormat) -> Unit,
    onJpegQualityChange: (Int) -> Unit,
    onDetectionConfidenceChange: (Float) -> Unit = {},
    onDetectionNmsChange: (Float) -> Unit = {},
    onShowDebugLandmarksChange: (Boolean) -> Unit = {},
    onCleanupTemp: () -> Unit,
    onResetConsent: () -> Unit,
    onOpenModels: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val settings = uiState.settings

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
                .testTag("settings_screen_list"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }

            if (uiState.feedbackMessage != null) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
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
                SettingsSectionCard(
                    title = stringResource(R.string.settings_section_acceleration),
                    icon = Icons.Outlined.Speed,
                ) {
                    AccelerationOptionRow(
                        title = stringResource(R.string.settings_ep_cpu),
                        subtitle = stringResource(R.string.settings_ep_cpu_desc),
                        selected = settings.executionProvider == ExecutionProvider.CPU_XNNPACK,
                        onClick = { onExecutionProviderChange(ExecutionProvider.CPU_XNNPACK) },
                        testTag = "ep_cpu_option",
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    AccelerationOptionRow(
                        title = stringResource(R.string.settings_ep_nnapi),
                        subtitle = stringResource(R.string.settings_ep_nnapi_desc),
                        selected = settings.executionProvider == ExecutionProvider.NNAPI_WITH_CPU_FALLBACK,
                        onClick = { onExecutionProviderChange(ExecutionProvider.NNAPI_WITH_CPU_FALLBACK) },
                        testTag = "ep_nnapi_option",
                    )
                }
            }

            item {
                SettingsSectionCard(
                    title = stringResource(R.string.settings_section_detection),
                    icon = Icons.Outlined.Tune,
                ) {
                    Text(
                        text = "${stringResource(R.string.settings_detection_confidence)}: ${(settings.detectionConfidenceThreshold * 100).roundToInt()}%",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Slider(
                        value = settings.detectionConfidenceThreshold,
                        onValueChange = onDetectionConfidenceChange,
                        valueRange = 0.25f..0.95f,
                        modifier = Modifier.testTag("detection_confidence_slider"),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${stringResource(R.string.settings_detection_nms)}: ${(settings.detectionNmsThreshold * 100).roundToInt()}%",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Slider(
                        value = settings.detectionNmsThreshold,
                        onValueChange = onDetectionNmsChange,
                        valueRange = 0.10f..0.70f,
                        modifier = Modifier.testTag("detection_nms_slider"),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SwitchSettingRow(
                        title = stringResource(R.string.settings_show_debug_landmarks),
                        subtitle = stringResource(R.string.settings_show_debug_landmarks_desc),
                        checked = settings.showDebugLandmarks,
                        onCheckedChange = onShowDebugLandmarksChange,
                        testTag = "debug_landmarks_switch",
                    )
                }
            }

            item {
                SettingsSectionCard(
                    title = stringResource(R.string.settings_section_quality),
                    icon = Icons.Outlined.Tune,
                ) {
                    SwitchSettingRow(
                        title = stringResource(R.string.settings_preserve_resolution),
                        subtitle = stringResource(R.string.settings_preserve_resolution_desc),
                        checked = settings.preserveOriginalResolution,
                        onCheckedChange = onPreserveResolutionChange,
                        testTag = "preserve_resolution_switch",
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    SwitchSettingRow(
                        title = stringResource(R.string.settings_enable_restoration),
                        subtitle = stringResource(R.string.settings_enable_restoration_desc),
                        checked = settings.enableFaceRestoration,
                        onCheckedChange = onEnableRestorationChange,
                        testTag = "restoration_switch",
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    SwitchSettingRow(
                        title = stringResource(R.string.settings_color_harmonization),
                        subtitle = stringResource(R.string.settings_color_harmonization_desc),
                        checked = settings.enableColorHarmonization,
                        onCheckedChange = onColorHarmonizationChange,
                        testTag = "harmonization_switch",
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "${stringResource(R.string.settings_blend_strength)}: ${(settings.blendFeatherStrength * 100).roundToInt()}%",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Slider(
                        value = settings.blendFeatherStrength,
                        onValueChange = onBlendFeatherChange,
                        valueRange = 0.1f..0.95f,
                        modifier = Modifier.testTag("blend_strength_slider"),
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.settings_default_format),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutputFormat.entries.forEach { format ->
                            FilterChip(
                                selected = settings.defaultOutputFormat == format,
                                onClick = { onOutputFormatChange(format) },
                                label = { Text(format.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.primary,
                                ),
                                modifier = Modifier.testTag("format_chip_${format.name}"),
                            )
                        }
                    }

                    if (settings.defaultOutputFormat == OutputFormat.JPEG) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "${stringResource(R.string.settings_jpeg_quality)}: ${settings.jpegQuality}%",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Slider(
                            value = settings.jpegQuality.toFloat(),
                            onValueChange = { onJpegQualityChange(it.roundToInt()) },
                            valueRange = 60f..100f,
                            modifier = Modifier.testTag("jpeg_quality_slider"),
                        )
                    }
                }
            }

            item {
                SettingsSectionCard(
                    title = stringResource(R.string.settings_section_privacy),
                    icon = Icons.Outlined.PrivacyTip,
                ) {
                    Text(
                        text = stringResource(R.string.settings_privacy_summary),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.secondary,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.settings_privacy_detail),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    RuntimeStatusRow(
                        label = stringResource(R.string.settings_ort_status),
                        value = if (uiState.ortStatus.ortAvailable) {
                            "Aktif (${uiState.ortStatus.ortVersion})"
                        } else {
                            "Siap (Native belum dimuat)"
                        },
                        ok = uiState.ortStatus.ortAvailable,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    RuntimeStatusRow(
                        label = stringResource(R.string.settings_opencv_status),
                        value = if (uiState.openCvStatus.initialized) {
                            "Aktif (Native)"
                        } else {
                            "Fallback Bitmap"
                        },
                        ok = uiState.openCvStatus.initialized,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onOpenModels,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_open_models_button"),
                    ) {
                        Text(stringResource(R.string.settings_manage_models))
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onCleanupTemp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("clean_temp_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CleaningServices,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.settings_clean_temp))
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onResetConsent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("reset_consent_button"),
                    ) {
                        Text(stringResource(R.string.settings_reset_consent))
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_section_about),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = stringResource(R.string.settings_about_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    icon: ImageVector,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun AccelerationOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
private fun RuntimeStatusRow(
    label: String,
    value: String,
    ok: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            color = if (ok) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(50),
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall,
                color = if (ok) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}
