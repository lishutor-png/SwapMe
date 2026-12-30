package com.example.ui.process

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.common.AppResult
import com.example.common.SwapMeError
import com.example.domain.model.InferenceSettings
import com.example.domain.model.LastResultItem
import com.example.domain.model.OutputFormat
import com.example.domain.model.SwapProgress
import com.example.domain.model.SwapRequest
import com.example.domain.model.SwapResult
import com.example.domain.model.SwapStage
import com.example.domain.repository.SettingsRepository
import com.example.domain.repository.SwapPipelineEvent
import com.example.domain.repository.SwapRepository
import com.example.domain.usecase.ExecuteFaceSwapUseCase
import com.example.domain.usecase.SaveResultToGalleryUseCase
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ResultUiState(
    val isProcessing: Boolean = false,
    val progress: SwapProgress = SwapProgress(SwapStage.IDLE),
    val result: SwapResult? = null,
    val error: SwapMeError? = null,
    val isSavingGallery: Boolean = false,
    val galleryMessage: String? = null,
    val lastRequest: SwapRequest? = null,
    val settings: InferenceSettings = InferenceSettings(),
)

class ResultViewModel(
    private val executeFaceSwapUseCase: ExecuteFaceSwapUseCase,
    private val saveResultToGalleryUseCase: SaveResultToGalleryUseCase,
    private val swapRepository: SwapRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ResultUiState())
    val uiState: StateFlow<ResultUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }
    }

    fun loadLastResult(item: LastResultItem) {
        activeJob?.cancel()
        activeJob = null
        _uiState.update {
            it.copy(
                isProcessing = false,
                progress = SwapProgress(SwapStage.COMPLETED),
                error = null,
                galleryMessage = null,
                result = SwapResult(
                    id = item.id,
                    beforePath = item.beforeImagePath,
                    afterPath = item.afterImagePath,
                    outputWidth = item.outputWidth,
                    outputHeight = item.outputHeight,
                    executionProviderUsed = item.executionProvider,
                    usedCpuFallback = item.usedCpuFallback,
                    restorationApplied = false,
                    durationMs = 0L,
                    createdAtEpochMs = item.createdAtEpochMs,
                    rawSwapPath = item.rawSwapPath,
                    telemetry = null,
                ),
            )
        }
    }

    fun startSwap(
        sourceUri: String,
        targetUri: String,
        selectedTargetFaceId: Int?,
    ) {
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            val currentSettings = settingsRepository.settings.first()
            val request = SwapRequest(
                sourceUriString = sourceUri,
                targetUriString = targetUri,
                selectedTargetFaceId = selectedTargetFaceId,
                settings = currentSettings,
            )
            _uiState.update {
                it.copy(
                    isProcessing = true,
                    progress = SwapProgress(SwapStage.VALIDATING_MODELS),
                    result = null,
                    error = null,
                    galleryMessage = null,
                    lastRequest = request,
                )
            }

            executeFaceSwapUseCase(request).collect { event ->
                when (event) {
                    is SwapPipelineEvent.Progress -> {
                        _uiState.update { it.copy(progress = event.progress) }
                    }
                    is SwapPipelineEvent.Completed -> {
                        _uiState.update {
                            it.copy(isProcessing = false, result = event.result, error = null)
                        }
                    }
                    is SwapPipelineEvent.Failed -> {
                        _uiState.update {
                            it.copy(isProcessing = false, error = event.error)
                        }
                    }
                }
            }
        }
    }

    fun retryLast() {
        val req = _uiState.value.lastRequest ?: return
        startSwap(req.sourceUriString, req.targetUriString, req.selectedTargetFaceId)
    }

    fun cancelProcessing() {
        activeJob?.cancel()
        activeJob = null
        viewModelScope.launch {
            swapRepository.cleanupTemporaryFiles()
            _uiState.update {
                it.copy(
                    isProcessing = false,
                    progress = SwapProgress(SwapStage.IDLE),
                    error = SwapMeError.Cancelled(),
                )
            }
        }
    }

    fun saveToGallery(format: OutputFormat) {
        val result = _uiState.value.result ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingGallery = true, galleryMessage = null) }
            val quality = _uiState.value.settings.jpegQuality
            when (val res = saveResultToGalleryUseCase(result.afterPath, format, quality)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isSavingGallery = false,
                            galleryMessage = "Berhasil disimpan (${format.label}) ke Pictures/SwapMe.",
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isSavingGallery = false,
                            galleryMessage = res.error.userMessage,
                        )
                    }
                }
            }
        }
    }

    fun clearGalleryMessage() {
        _uiState.update { it.copy(galleryMessage = null) }
    }
}
