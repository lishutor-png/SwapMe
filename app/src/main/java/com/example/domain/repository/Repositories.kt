package com.example.domain.repository

import android.net.Uri
import com.example.common.AppResult
import com.example.domain.model.FaceDetectionResult
import com.example.domain.model.InferenceSettings
import com.example.domain.model.LastResultItem
import com.example.domain.model.ModelSuiteStatus
import com.example.domain.model.ModelValidationResult
import com.example.domain.model.OutputFormat
import com.example.domain.model.SwapProgress
import com.example.domain.model.SwapRequest
import com.example.domain.model.SwapResult
import kotlinx.coroutines.flow.Flow

interface ModelRepository {
    val modelSuiteStatus: Flow<ModelSuiteStatus>
    suspend fun refreshStatus(): ModelSuiteStatus
    suspend fun importModelFromUri(modelId: String, uri: Uri): AppResult<ModelValidationResult>
    suspend fun removeModel(modelId: String): AppResult<ModelSuiteStatus>
    fun getInstalledModelPath(modelId: String): String?
}

interface LastResultRepository {
    fun observeLastResult(): Flow<LastResultItem?>
    suspend fun saveLastResult(item: LastResultItem): AppResult<Unit>
    suspend fun deleteLastResult(): AppResult<Unit>
}

interface SettingsRepository {
    val settings: Flow<InferenceSettings>
    suspend fun updateSettings(transform: (InferenceSettings) -> InferenceSettings)
    suspend fun resetConsent()
}

interface SwapRepository {
    suspend fun detectFacesInImage(
        imageUriString: String,
        roleLabel: String,
        settings: InferenceSettings,
    ): AppResult<FaceDetectionResult>

    fun executeFaceSwap(request: SwapRequest): Flow<SwapPipelineEvent>

    suspend fun saveResultToGallery(
        localImagePath: String,
        format: OutputFormat,
        jpegQuality: Int,
    ): AppResult<Uri>

    suspend fun cleanupTemporaryFiles(): Long
}

sealed interface SwapPipelineEvent {
    data class Progress(val progress: SwapProgress) : SwapPipelineEvent
    data class Completed(val result: SwapResult) : SwapPipelineEvent
    data class Failed(val error: com.example.common.SwapMeError) : SwapPipelineEvent
}
