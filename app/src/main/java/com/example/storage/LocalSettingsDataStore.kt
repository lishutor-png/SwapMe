package com.example.storage

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.InferenceSettings
import com.example.domain.model.OutputFormat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.swapMeDataStore by preferencesDataStore(name = "swapme_settings")

class LocalSettingsDataStore(
    private val context: Context,
) {
    private object Keys {
        val executionProvider = stringPreferencesKey("execution_provider")
        val preserveOriginalResolution = booleanPreferencesKey("preserve_original_resolution")
        val enableFaceRestoration = booleanPreferencesKey("enable_face_restoration")
        val enableColorHarmonization = booleanPreferencesKey("enable_color_harmonization")
        val blendFeatherStrength = floatPreferencesKey("blend_feather_strength")
        val defaultOutputFormat = stringPreferencesKey("default_output_format")
        val jpegQuality = intPreferencesKey("jpeg_quality")
        val consentAcknowledged = booleanPreferencesKey("consent_acknowledged")
        val detectionConfidenceThreshold = floatPreferencesKey("detection_confidence_threshold")
        val detectionNmsThreshold = floatPreferencesKey("detection_nms_threshold")
        val showDebugLandmarks = booleanPreferencesKey("show_debug_landmarks")
    }

    val settingsFlow: Flow<InferenceSettings> = context.swapMeDataStore.data.map { prefs ->
        InferenceSettings(
            executionProvider = prefs[Keys.executionProvider]
                ?.let { runCatching { ExecutionProvider.valueOf(it) }.getOrNull() }
                ?: ExecutionProvider.CPU_XNNPACK,
            preserveOriginalResolution = prefs[Keys.preserveOriginalResolution] ?: true,
            enableFaceRestoration = prefs[Keys.enableFaceRestoration] ?: true,
            enableColorHarmonization = prefs[Keys.enableColorHarmonization] ?: true,
            blendFeatherStrength = (prefs[Keys.blendFeatherStrength] ?: 0.65f).coerceIn(0.1f, 0.95f),
            defaultOutputFormat = prefs[Keys.defaultOutputFormat]
                ?.let { runCatching { OutputFormat.valueOf(it) }.getOrNull() }
                ?: OutputFormat.JPEG,
            jpegQuality = (prefs[Keys.jpegQuality] ?: 95).coerceIn(60, 100),
            consentAcknowledged = prefs[Keys.consentAcknowledged] ?: false,
            detectionConfidenceThreshold = (prefs[Keys.detectionConfidenceThreshold] ?: 0.60f).coerceIn(0.25f, 0.95f),
            detectionNmsThreshold = (prefs[Keys.detectionNmsThreshold] ?: 0.30f).coerceIn(0.10f, 0.70f),
            showDebugLandmarks = prefs[Keys.showDebugLandmarks] ?: true,
        )
    }

    suspend fun save(settings: InferenceSettings) {
        context.swapMeDataStore.edit { prefs ->
            prefs[Keys.executionProvider] = settings.executionProvider.name
            prefs[Keys.preserveOriginalResolution] = settings.preserveOriginalResolution
            prefs[Keys.enableFaceRestoration] = settings.enableFaceRestoration
            prefs[Keys.enableColorHarmonization] = settings.enableColorHarmonization
            prefs[Keys.blendFeatherStrength] = settings.blendFeatherStrength
            prefs[Keys.defaultOutputFormat] = settings.defaultOutputFormat.name
            prefs[Keys.jpegQuality] = settings.jpegQuality
            prefs[Keys.consentAcknowledged] = settings.consentAcknowledged
            prefs[Keys.detectionConfidenceThreshold] = settings.detectionConfidenceThreshold.coerceIn(0.25f, 0.95f)
            prefs[Keys.detectionNmsThreshold] = settings.detectionNmsThreshold.coerceIn(0.10f, 0.70f)
            prefs[Keys.showDebugLandmarks] = settings.showDebugLandmarks
        }
    }

    suspend fun resetConsent() {
        context.swapMeDataStore.edit { prefs ->
            prefs[Keys.consentAcknowledged] = false
        }
    }
}
