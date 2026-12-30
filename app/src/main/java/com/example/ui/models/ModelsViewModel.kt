package com.example.ui.models

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.RealModelValidationEntry
import com.example.ai.RealModelValidationStage
import com.example.ai.RealModelValidator
import com.example.common.AppResult
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.ModelSuiteStatus
import com.example.domain.repository.ModelRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ModelsUiState(
    val suiteStatus: ModelSuiteStatus = ModelSuiteStatus(0, "", emptyList()),
    val isBusy: Boolean = false,
    val isValidatingReal: Boolean = false,
    val realValidationReport: List<RealModelValidationEntry> = emptyList(),
    val feedbackMessage: String? = null,
    val isErrorFeedback: Boolean = false,
)

class ModelsViewModel(
    private val modelRepository: ModelRepository,
    private val realModelValidator: RealModelValidator? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ModelsUiState())
    val uiState: StateFlow<ModelsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            modelRepository.modelSuiteStatus.collect { suite ->
                _uiState.update { it.copy(suiteStatus = suite) }
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, feedbackMessage = null) }
            modelRepository.refreshStatus()
            _uiState.update {
                it.copy(isBusy = false, feedbackMessage = "Status manifest model diperbarui.", isErrorFeedback = false)
            }
        }
    }

    fun runRealValidation(preferredProvider: ExecutionProvider = ExecutionProvider.CPU_XNNPACK) {
        val validator = realModelValidator ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBusy = true,
                    isValidatingReal = true,
                    feedbackMessage = "Menjalankan validasi ONNX Runtime asli secara sekuensial…",
                    isErrorFeedback = false,
                )
            }
            val entries = withContext(Dispatchers.Default) {
                validator.validateAllRequiredModels(preferredProvider)
            }
            val passedCount = entries.count { it.stage == RealModelValidationStage.REAL_INFERENCE_SUCCESS }
            _uiState.update {
                it.copy(
                    isBusy = false,
                    isValidatingReal = false,
                    realValidationReport = entries,
                    feedbackMessage = "Validasi ONNX selesai: $passedCount/${entries.size} model lulus inferensi asli.",
                    isErrorFeedback = passedCount < entries.size,
                )
            }
        }
    }

    fun importModel(modelId: String, uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, feedbackMessage = null) }
            when (val res = modelRepository.importModelFromUri(modelId, uri)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            feedbackMessage = "Model ${res.data.spec.displayName} terpasang & lolos validasi lokal.",
                            isErrorFeedback = false,
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            feedbackMessage = res.error.userMessage,
                            isErrorFeedback = true,
                        )
                    }
                }
            }
        }
    }

    fun removeModel(modelId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, feedbackMessage = null) }
            when (val res = modelRepository.removeModel(modelId)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            realValidationReport = emptyList(),
                            feedbackMessage = "File model lokal dihapus dari penyimpanan internal.",
                            isErrorFeedback = false,
                        )
                    }
                }
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            feedbackMessage = res.error.userMessage,
                            isErrorFeedback = true,
                        )
                    }
                }
            }
        }
    }

    fun dismissFeedback() {
        _uiState.update { it.copy(feedbackMessage = null) }
    }
}
