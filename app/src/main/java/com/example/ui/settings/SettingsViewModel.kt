package com.example.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.OrtSessionFactory
import com.example.ai.RuntimeCapabilityStatus
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.InferenceSettings
import com.example.domain.model.OutputFormat
import com.example.domain.repository.SettingsRepository
import com.example.domain.repository.SwapRepository
import com.example.imageprocessing.OpenCvStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: InferenceSettings = InferenceSettings(),
    val openCvStatus: OpenCvStatus = OpenCvStatus(false, "Memeriksa…"),
    val ortStatus: RuntimeCapabilityStatus = RuntimeCapabilityStatus(false, "-", "Memeriksa…"),
    val feedbackMessage: String? = null,
)

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val swapRepository: SwapRepository,
    private val openCvStatus: OpenCvStatus,
    private val ortSessionFactory: OrtSessionFactory,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SettingsUiState(
            openCvStatus = openCvStatus,
            ortStatus = ortSessionFactory.checkRuntimeAvailability(),
        ),
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }
    }

    fun setExecutionProvider(provider: ExecutionProvider) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(executionProvider = provider) }
        }
    }

    fun setPreserveResolution(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(preserveOriginalResolution = enabled) }
        }
    }

    fun setEnableRestoration(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(enableFaceRestoration = enabled) }
        }
    }

    fun setColorHarmonization(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(enableColorHarmonization = enabled) }
        }
    }

    fun setBlendFeatherStrength(strength: Float) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(blendFeatherStrength = strength.coerceIn(0.1f, 0.95f)) }
        }
    }

    fun setOutputFormat(format: OutputFormat) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(defaultOutputFormat = format) }
        }
    }

    fun setJpegQuality(quality: Int) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(jpegQuality = quality.coerceIn(60, 100)) }
        }
    }

    fun setDetectionConfidenceThreshold(threshold: Float) {
        viewModelScope.launch {
            settingsRepository.updateSettings {
                it.copy(detectionConfidenceThreshold = threshold.coerceIn(0.25f, 0.95f))
            }
        }
    }

    fun setDetectionNmsThreshold(threshold: Float) {
        viewModelScope.launch {
            settingsRepository.updateSettings {
                it.copy(detectionNmsThreshold = threshold.coerceIn(0.10f, 0.70f))
            }
        }
    }

    fun setShowDebugLandmarks(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(showDebugLandmarks = enabled) }
        }
    }

    fun cleanupTempFiles() {
        viewModelScope.launch {
            val freed = swapRepository.cleanupTemporaryFiles()
            val kb = freed / 1024
            _uiState.update {
                it.copy(feedbackMessage = "File sementara dibersihkan ($kb KB dibebaskan).")
            }
        }
    }

    fun resetConsentReminder() {
        viewModelScope.launch {
            settingsRepository.resetConsent()
            _uiState.update {
                it.copy(feedbackMessage = "Pengingat izin foto akan ditampilkan ulang di Beranda.")
            }
        }
    }

    fun dismissFeedback() {
        _uiState.update { it.copy(feedbackMessage = null) }
    }
}
