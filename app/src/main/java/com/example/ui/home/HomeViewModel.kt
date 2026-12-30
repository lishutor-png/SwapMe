package com.example.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.common.AppResult
import com.example.common.SwapMeError
import com.example.domain.model.FaceBox
import com.example.domain.model.InferenceSettings
import com.example.domain.model.LastResultItem
import com.example.domain.model.ModelStatus
import com.example.domain.model.ModelSuiteStatus
import com.example.domain.repository.SettingsRepository
import com.example.domain.usecase.CheckModelsUseCase
import com.example.domain.usecase.DetectFacesUseCase
import com.example.domain.usecase.ManageLastResultUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val sourceUri: String? = null,
    val targetUri: String? = null,
    val sourceFaces: List<FaceBox> = emptyList(),
    val targetFaces: List<FaceBox> = emptyList(),
    val selectedTargetFaceId: Int? = null,
    val isDetectingFaces: Boolean = false,
    val detectionMessage: String? = null,
    val detectionError: SwapMeError? = null,
    val modelSuiteStatus: ModelSuiteStatus = ModelSuiteStatus(0, "", emptyList()),
    val settings: InferenceSettings = InferenceSettings(),
    val lastResult: LastResultItem? = null,
) {
    val hasBothPhotos: Boolean get() = sourceUri != null && targetUri != null
    val needsFaceSelection: Boolean get() = targetFaces.size > 1 && selectedTargetFaceId == null
    val modelsReady: Boolean get() = modelSuiteStatus.requiredModelsReady
    val canStartSwap: Boolean
        get() = hasBothPhotos && modelsReady && settings.consentAcknowledged && !needsFaceSelection
    val modelOverallStatus: ModelStatus get() = modelSuiteStatus.overallStatus
}

class HomeViewModel(
    private val checkModelsUseCase: CheckModelsUseCase,
    private val detectFacesUseCase: DetectFacesUseCase,
    private val settingsRepository: SettingsRepository,
    private val manageLastResultUseCase: ManageLastResultUseCase? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            checkModelsUseCase.status.collect { suite ->
                _uiState.update { it.copy(modelSuiteStatus = suite) }
            }
        }
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }
        manageLastResultUseCase?.let { useCase ->
            viewModelScope.launch {
                useCase.observe().collect { item ->
                    _uiState.update { it.copy(lastResult = item) }
                }
            }
        }
    }

    fun refreshModels() {
        viewModelScope.launch {
            checkModelsUseCase.refresh()
        }
    }

    fun onSourcePhotoSelected(uriString: String?) {
        _uiState.update {
            it.copy(
                sourceUri = uriString,
                sourceFaces = emptyList(),
                detectionError = null,
                detectionMessage = null,
            )
        }
    }

    fun onTargetPhotoSelected(uriString: String?) {
        _uiState.update {
            it.copy(
                targetUri = uriString,
                targetFaces = emptyList(),
                selectedTargetFaceId = null,
                detectionError = null,
                detectionMessage = null,
            )
        }
    }

    fun onTargetFaceSelected(faceId: Int) {
        _uiState.update {
            it.copy(
                selectedTargetFaceId = faceId,
                detectionMessage = "Wajah target #${faceId + 1} dipilih.",
            )
        }
    }

    fun onConsentChanged(acknowledged: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(consentAcknowledged = acknowledged) }
        }
    }

    fun deleteLastResult() {
        val useCase = manageLastResultUseCase ?: return
        viewModelScope.launch {
            useCase.delete()
        }
    }

    fun resetPhotos() {
        _uiState.update {
            it.copy(
                sourceUri = null,
                targetUri = null,
                sourceFaces = emptyList(),
                targetFaces = emptyList(),
                selectedTargetFaceId = null,
                detectionError = null,
                detectionMessage = null,
            )
        }
    }

    private var detectionJob: kotlinx.coroutines.Job? = null

    fun runAutoFaceDetection() {
        val state = _uiState.value
        val target = state.targetUri
        if (state.sourceUri == null && target == null) {
            _uiState.update {
                it.copy(detectionError = SwapMeError.MissingInput())
            }
            return
        }

        detectionJob?.cancel()
        detectionJob = viewModelScope.launch {
            _uiState.update {
                it.copy(isDetectingFaces = true, detectionError = null, detectionMessage = null)
            }

            if (state.sourceUri != null) {
                when (val res = detectFacesUseCase(state.sourceUri, "Source Face", state.settings)) {
                    is AppResult.Failure -> {
                        _uiState.update {
                            it.copy(isDetectingFaces = false, detectionError = res.error)
                        }
                        return@launch
                    }
                    is AppResult.Success -> {
                        _uiState.update { it.copy(sourceFaces = res.data.faces) }
                    }
                }
            }

            if (target != null) {
                when (val res = detectFacesUseCase(target, "Target Photo", state.settings)) {
                    is AppResult.Failure -> {
                        _uiState.update {
                            it.copy(isDetectingFaces = false, detectionError = res.error)
                        }
                        return@launch
                    }
                    is AppResult.Success -> {
                        val faces = res.data.faces
                        val lmNote = when {
                            faces.any { it.landmarks68 != null } -> " (68 landmark)"
                            faces.any { it.landmarks != null } -> " (5 landmark)"
                            else -> ""
                        }
                        _uiState.update {
                            it.copy(
                                isDetectingFaces = false,
                                targetFaces = faces,
                                selectedTargetFaceId = if (faces.size == 1) faces.first().id else null,
                                detectionMessage = when (faces.size) {
                                    0 -> "Tidak ada wajah terdeteksi pada ambang ${(state.settings.detectionConfidenceThreshold * 100).toInt()}%."
                                    1 -> "1 wajah ditemukan dan dipilih$lmNote."
                                    else -> "Ditemukan ${faces.size} wajah$lmNote. Ketuk wajah target."
                                },
                            )
                        }
                        return@launch
                    }
                }
            }

            _uiState.update { it.copy(isDetectingFaces = false) }
        }
    }

    fun cancelFaceDetection() {
        detectionJob?.cancel()
        detectionJob = null
        _uiState.update {
            it.copy(
                isDetectingFaces = false,
                detectionMessage = "Deteksi wajah dibatalkan.",
                detectionError = null,
            )
        }
    }

    fun dismissDetectionMessage() {
        _uiState.update { it.copy(detectionError = null, detectionMessage = null) }
    }
}
