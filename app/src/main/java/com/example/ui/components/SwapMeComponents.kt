package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.domain.model.FaceBox
import com.example.domain.model.ModelStatus
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import kotlin.math.roundToInt

/**
 * Komponen logo utama SwapMe terpusat.
 * Untuk mengganti logo aplikasi di seluruh layar, cukup ganti `res/drawable/swapme_logo.png`.
 */
@Composable
fun SwapMeLogo(
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Image(
        painter = painterResource(id = R.drawable.swapme_logo),
        contentDescription = stringResource(R.string.cd_swapme_logo),
        contentScale = ContentScale.Fit,
        modifier = modifier
            .size(size)
            .testTag("swapme_logo"),
    )
}

@Composable
fun OfflineStatusBadge(
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.testTag("offline_status_badge"),
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.OfflinePin,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = stringResource(R.string.home_offline_badge),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
    }
}

@Composable
fun ModelStatusBanner(
    status: ModelStatus,
    missingCount: Int,
    onOpenModels: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isReady = status == ModelStatus.MODEL_READY || status == ModelStatus.ENGINE_READY
    val isInvalid = status == ModelStatus.MODEL_INVALID || status == ModelStatus.MODEL_INCOMPATIBLE
    val containerColor = when {
        isReady -> MaterialTheme.colorScheme.secondaryContainer
        isInvalid -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val accentColor = when {
        isReady -> MaterialTheme.colorScheme.secondary
        isInvalid -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.tertiary
    }
    val icon = when {
        isReady -> Icons.Rounded.CheckCircle
        isInvalid -> Icons.Rounded.ErrorOutline
        else -> Icons.Rounded.WarningAmber
    }
    val title = when (status) {
        ModelStatus.ENGINE_READY -> stringResource(R.string.models_status_engine_ready)
        ModelStatus.MODEL_READY -> stringResource(R.string.models_status_ready)
        ModelStatus.MODEL_INVALID -> stringResource(R.string.models_status_invalid)
        ModelStatus.MODEL_INCOMPATIBLE -> stringResource(R.string.models_status_incompatible)
        ModelStatus.MODEL_DEPENDENCY_MISSING -> stringResource(R.string.models_status_dependency_missing)
        ModelStatus.MODEL_NOT_INSTALLED -> stringResource(R.string.home_model_not_installed_title)
    }
    val description = when (status) {
        ModelStatus.ENGINE_READY -> "Semua model wajib siap digunakan secara lokal."
        ModelStatus.MODEL_READY -> stringResource(R.string.home_swap_readiness_ready)
        ModelStatus.MODEL_INVALID -> "Sebagian file model gagal verifikasi. Periksa kembali di menu Model AI."
        ModelStatus.MODEL_INCOMPATIBLE -> "Versi atau struktur tensor model tidak kompatibel."
        ModelStatus.MODEL_DEPENDENCY_MISSING -> "Dependency model wajib belum lengkap ($missingCount belum siap)."
        ModelStatus.MODEL_NOT_INSTALLED -> stringResource(R.string.home_model_not_installed_desc) +
            if (missingCount > 0) " ($missingCount model wajib belum dipasang.)" else ""
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag(if (isReady) "model_ready_banner" else "model_not_installed_banner"),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = accentColor,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (!isReady) {
                Spacer(modifier = Modifier.height(4.dp))
                TextButton(
                    onClick = onOpenModels,
                    modifier = Modifier.testTag("open_model_guide_button"),
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.primary,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.home_open_model_guide),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
fun ConsentReminderCard(
    acknowledged: Boolean,
    onAcknowledgedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("consent_reminder_card"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (acknowledged) Icons.Outlined.VerifiedUser else Icons.Outlined.PrivacyTip,
                    contentDescription = null,
                    tint = if (acknowledged) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.size(19.dp),
                )
                Text(
                    text = stringResource(R.string.home_consent_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.home_consent_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable { onAcknowledgedChange(!acknowledged) }
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = acknowledged,
                    onCheckedChange = onAcknowledgedChange,
                    modifier = Modifier.testTag("consent_checkbox"),
                    colors = CheckboxDefaults.colors(
                        checkedColor = MaterialTheme.colorScheme.secondary,
                        uncheckedColor = MaterialTheme.colorScheme.primary,
                    ),
                )
                Text(
                    text = stringResource(R.string.home_consent_ack),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
        }
    }
}

@Composable
fun BeforeAfterSlider(
    beforeModel: Any,
    afterModel: Any,
    modifier: Modifier = Modifier,
) {
    var splitFraction by remember { mutableFloatStateOf(0.5f) }
    val density = LocalDensity.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    splitFraction = (change.position.x / size.width.toFloat()).coerceIn(0.05f, 0.95f)
                }
            }
            .testTag("before_after_slider"),
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val handleX = (widthPx * splitFraction).roundToInt()

        // After image full layer
        AsyncImage(
            model = afterModel,
            contentDescription = stringResource(R.string.result_after),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )

        // Before image clipped to left side of slider
        AsyncImage(
            model = beforeModel,
            contentDescription = stringResource(R.string.result_before),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .drawWithContent {
                    clipRect(right = size.width * splitFraction) {
                        this@drawWithContent.drawContent()
                    }
                },
        )

        // Divider line
        Box(
            modifier = Modifier
                .offset { IntOffset(handleX - 1, 0) }
                .width(2.5.dp)
                .fillMaxHeight()
                .background(Color.White),
        )

        // Draggable handle pill
        Surface(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset { IntOffset(handleX - with(density) { 22.dp.roundToPx() }, 0) }
                .size(44.dp)
                .semantics { contentDescription = "Pegangan geser sebelum sesudah" },
            shape = CircleShape,
            color = primaryColor,
            shadowElevation = 4.dp,
            border = BorderStroke(2.dp, Color.White),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChevronLeft,
                    contentDescription = null,
                    tint = onPrimaryColor,
                    modifier = Modifier.size(18.dp),
                )
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = onPrimaryColor,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        // Before / After corner labels
        Surface(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp),
            color = Color(0xB3263746),
            shape = RoundedCornerShape(50),
        ) {
            Text(
                text = stringResource(R.string.result_before),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        Surface(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
            shape = RoundedCornerShape(50),
        ) {
            Text(
                text = stringResource(R.string.result_after),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
fun FaceBoxOverlay(
    faces: List<FaceBox>,
    selectedFaceId: Int?,
    onFaceSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    showLandmarks: Boolean = true,
    interactive: Boolean = true,
) {
    val selectedColor = MaterialTheme.colorScheme.secondary
    val normalColor = MaterialTheme.colorScheme.primary
    val keypoint5Color = Color(0xFF00E5FF)
    val keypoint68Color = Color(0xFF21A67A)

    BoxWithConstraints(modifier = modifier) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }

        Canvas(modifier = Modifier.fillMaxSize()) {
            faces.forEach { box ->
                val isSelected = box.id == selectedFaceId
                val color = if (isSelected) selectedColor else normalColor
                drawRoundRect(
                    color = color,
                    topLeft = Offset(box.left * size.width, box.top * size.height),
                    size = Size(box.width * size.width, box.height * size.height),
                    cornerRadius = CornerRadius(12f, 12f),
                    style = Stroke(width = if (isSelected) 6f else 4f),
                )

                if (showLandmarks) {
                    box.landmarks68?.forEach { pt ->
                        drawCircle(
                            color = keypoint68Color.copy(alpha = 0.85f),
                            radius = 3.2f,
                            center = Offset(pt.x * size.width, pt.y * size.height),
                        )
                    }
                    box.landmarks?.asList()?.forEach { pt ->
                        val center = Offset(pt.x * size.width, pt.y * size.height)
                        drawCircle(
                            color = Color.White,
                            radius = 6.5f,
                            center = center,
                        )
                        drawCircle(
                            color = if (isSelected) keypoint68Color else keypoint5Color,
                            radius = 4.5f,
                            center = center,
                        )
                    }
                }
            }
        }

        // Accessible labels & clickable hit targets for every detected face box
        faces.forEach { box ->
            val leftDp = with(density) { (box.left * widthPx).toDp() }
            val topDp = with(density) { (box.top * heightPx).toDp() }
            val wDp = with(density) { (box.width * widthPx).toDp() }.coerceAtLeast(48.dp)
            val hDp = with(density) { (box.height * heightPx).toDp() }.coerceAtLeast(48.dp)
            val confPct = (box.confidence * 100f).roundToInt()
            val labelText = "#${box.id + 1} · $confPct%"

            val boxModifier = Modifier
                .offset(x = leftDp, y = topDp)
                .size(width = wDp, height = hDp)
                .clip(RoundedCornerShape(8.dp))
                .let { base ->
                    if (interactive) base.clickable { onFaceSelected(box.id) } else base
                }
                .testTag(if (interactive) "target_face_box_${box.id}" else "source_face_box_${box.id}")

            Box(modifier = boxModifier) {
                Surface(
                    color = if (box.id == selectedFaceId) selectedColor else normalColor,
                    shape = RoundedCornerShape(bottomEnd = 8.dp),
                ) {
                    Text(
                        text = labelText,
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}
