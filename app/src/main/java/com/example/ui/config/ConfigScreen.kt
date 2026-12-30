package com.example.ui.config

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.InferenceSettings
import com.example.domain.model.ModelStatus
import com.example.domain.model.OutputFormat
import com.example.ui.components.ModelStatusBanner
import kotlin.math.roundToInt

data class ConfigScreenState(
    val sourceUri: String?,
    val targetUri: String?,
    val selectedTargetFaceId: Int?,
    val modelStatus: ModelStatus,
    val missingRequiredModels: Int,
    val settings: InferenceSettings,
) {
    val canProceed: Boolean get() = sourceUri != null && targetUri != null && settings.consentAcknowledged
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfigScreen(
    state: ConfigScreenState,
    onBack: () -> Unit,
    onExecutionProviderChange: (ExecutionProvider) -> Unit,
    onPreserveResolutionChange: (Boolean) -> Unit,
    onEnableRestorationChange: (Boolean) -> Unit,
    onColorHarmonizationChange: (Boolean) -> Unit,
    onBlendFeatherChange: (Float) -> Unit,
    onOutputFormatChange: (OutputFormat) -> Unit,
    onJpegQualityChange: (Int) -> Unit,
    onOpenModels: () -> Unit,
    onStartProcess: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.config_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = stringResource(R.string.config_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("config_back_button"),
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
                    .testTag("config_screen_list"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    ModelStatusBanner(
                        status = state.modelStatus,
                        missingCount = state.missingRequiredModels,
                        onOpenModels = onOpenModels,
                    )
                }

                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.config_selected_photos),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            if (state.sourceUri == null || state.targetUri == null) {
                                Text(
                                    text = stringResource(R.string.config_no_photos),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    AsyncImage(
                                        model = state.sourceUri,
                                        contentDescription = stringResource(R.string.cd_source_preview),
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(1f)
                                            .clip(MaterialTheme.shapes.medium)
                                            .background(MaterialTheme.colorScheme.background),
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.SwapHoriz,
                                        contentDescription = stringResource(R.string.cd_swap_icon),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(28.dp),
                                    )
                                    AsyncImage(
                                        model = state.targetUri,
                                        contentDescription = stringResource(R.string.cd_target_preview),
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(1f)
                                            .clip(MaterialTheme.shapes.medium)
                                            .background(MaterialTheme.colorScheme.background),
                                    )
                                }
                                if (state.selectedTargetFaceId != null) {
                                    Text(
                                        text = "Wajah target terpilih: #${state.selectedTargetFaceId + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary,
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Speed,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = stringResource(R.string.settings_section_acceleration),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            }
                            ConfigRadioRow(
                                title = stringResource(R.string.settings_ep_cpu),
                                selected = state.settings.executionProvider == ExecutionProvider.CPU_XNNPACK,
                                onClick = { onExecutionProviderChange(ExecutionProvider.CPU_XNNPACK) },
                                testTag = "config_ep_cpu",
                            )
                            ConfigRadioRow(
                                title = stringResource(R.string.settings_ep_nnapi),
                                selected = state.settings.executionProvider == ExecutionProvider.NNAPI_WITH_CPU_FALLBACK,
                                onClick = { onExecutionProviderChange(ExecutionProvider.NNAPI_WITH_CPU_FALLBACK) },
                                testTag = "config_ep_nnapi",
                            )
                        }
                    }
                }

                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Tune,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = stringResource(R.string.settings_section_quality),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            }
                            ConfigSwitchRow(
                                label = stringResource(R.string.settings_preserve_resolution),
                                checked = state.settings.preserveOriginalResolution,
                                onCheckedChange = onPreserveResolutionChange,
                                testTag = "config_preserve_resolution",
                            )
                            ConfigSwitchRow(
                                label = stringResource(R.string.settings_enable_restoration),
                                checked = state.settings.enableFaceRestoration,
                                onCheckedChange = onEnableRestorationChange,
                                testTag = "config_restoration",
                            )
                            ConfigSwitchRow(
                                label = stringResource(R.string.settings_color_harmonization),
                                checked = state.settings.enableColorHarmonization,
                                onCheckedChange = onColorHarmonizationChange,
                                testTag = "config_harmonization",
                            )
                            Text(
                                text = "${stringResource(R.string.settings_blend_strength)}: ${(state.settings.blendFeatherStrength * 100).roundToInt()}%",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Slider(
                                value = state.settings.blendFeatherStrength,
                                onValueChange = onBlendFeatherChange,
                                valueRange = 0.1f..0.95f,
                            )
                            Text(
                                text = stringResource(R.string.settings_default_format),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutputFormat.entries.forEach { format ->
                                    FilterChip(
                                        selected = state.settings.defaultOutputFormat == format,
                                        onClick = { onOutputFormatChange(format) },
                                        label = { Text(format.label) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.primary,
                                        ),
                                        modifier = Modifier.testTag("config_format_${format.name}"),
                                    )
                                }
                            }
                            if (state.settings.defaultOutputFormat == OutputFormat.JPEG) {
                                Text(
                                    text = "${stringResource(R.string.settings_jpeg_quality)}: ${state.settings.jpegQuality}%",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Slider(
                                    value = state.settings.jpegQuality.toFloat(),
                                    onValueChange = { onJpegQualityChange(it.roundToInt()) },
                                    valueRange = 60f..100f,
                                )
                            }
                        }
                    }
                }

                item {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.config_privacy_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                        }
                    }
                }

                item {
                    Button(
                        onClick = onStartProcess,
                        enabled = state.canProceed,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("config_start_process_button"),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoFixHigh,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.config_start_process),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun ConfigRadioRow(
    title: String,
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
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
    }
}

@Composable
private fun ConfigSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}
