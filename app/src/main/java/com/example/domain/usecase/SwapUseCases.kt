package com.example.domain.usecase

import android.net.Uri
import com.example.common.AppResult
import com.example.domain.model.FaceDetectionResult
import com.example.domain.model.InferenceSettings
import com.example.domain.model.LastResultItem
import com.example.domain.model.ModelSuiteStatus
import com.example.domain.model.OutputFormat
import com.example.domain.model.SwapRequest
import com.example.domain.repository.LastResultRepository
import com.example.domain.repository.ModelRepository
import com.example.domain.repository.SwapPipelineEvent
import com.example.domain.repository.SwapRepository
import kotlinx.coroutines.flow.Flow

class CheckModelsUseCase(
    private val modelRepository: ModelRepository,
) {
    val status: Flow<ModelSuiteStatus> = modelRepository.modelSuiteStatus
    suspend fun refresh(): ModelSuiteStatus = modelRepository.refreshStatus()
}

class DetectFacesUseCase(
    private val swapRepository: SwapRepository,
) {
    suspend operator fun invoke(
        imageUriString: String,
        roleLabel: String,
        settings: InferenceSettings,
    ): AppResult<FaceDetectionResult> =
        swapRepository.detectFacesInImage(imageUriString, roleLabel, settings)
}

class ExecuteFaceSwapUseCase(
    private val swapRepository: SwapRepository,
) {
    operator fun invoke(request: SwapRequest): Flow<SwapPipelineEvent> =
        swapRepository.executeFaceSwap(request)
}

class SaveResultToGalleryUseCase(
    private val swapRepository: SwapRepository,
) {
    suspend operator fun invoke(
        localImagePath: String,
        format: OutputFormat,
        jpegQuality: Int,
    ): AppResult<Uri> = swapRepository.saveResultToGallery(localImagePath, format, jpegQuality)
}

class ManageLastResultUseCase(
    private val lastResultRepository: LastResultRepository,
) {
    fun observe(): Flow<LastResultItem?> = lastResultRepository.observeLastResult()
    suspend fun save(item: LastResultItem): AppResult<Unit> = lastResultRepository.saveLastResult(item)
    suspend fun delete(): AppResult<Unit> = lastResultRepository.deleteLastResult()
}
