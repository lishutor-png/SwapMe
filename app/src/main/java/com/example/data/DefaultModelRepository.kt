package com.example.data

import android.content.ContentResolver
import android.net.Uri
import com.example.ai.ModelManager
import com.example.common.AppResult
import com.example.common.DispatcherProvider
import com.example.common.SwapMeError
import com.example.domain.model.ModelSuiteStatus
import com.example.domain.model.ModelValidationResult
import com.example.domain.repository.ModelRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

class DefaultModelRepository(
    private val modelManager: ModelManager,
    private val contentResolver: ContentResolver,
    private val dispatchers: DispatcherProvider,
) : ModelRepository {

    private val statusFlow = MutableStateFlow(modelManager.inspectAllModels())
    override val modelSuiteStatus: Flow<ModelSuiteStatus> = statusFlow.asStateFlow()

    override suspend fun refreshStatus(): ModelSuiteStatus = withContext(dispatchers.io) {
        modelManager.inspectAllModels().also { statusFlow.value = it }
    }

    override suspend fun importModelFromUri(
        modelId: String,
        uri: Uri,
    ): AppResult<ModelValidationResult> = withContext(dispatchers.io) {
        try {
            val stream = contentResolver.openInputStream(uri)
                ?: return@withContext AppResult.Failure(
                    SwapMeError.StorageFailed("Tidak dapat membuka file model yang dipilih."),
                )
            val result = modelManager.installModelStream(modelId, stream)
            statusFlow.value = modelManager.inspectAllModels()
            result
        } catch (t: Throwable) {
            AppResult.Failure(
                SwapMeError.StorageFailed(t.message ?: "Gagal membaca file model lokal.", cause = t),
            )
        }
    }

    override suspend fun removeModel(modelId: String): AppResult<ModelSuiteStatus> =
        withContext(dispatchers.io) {
            val result = modelManager.removeModel(modelId)
            if (result is AppResult.Success) {
                statusFlow.value = result.data
            }
            result
        }

    override fun getInstalledModelPath(modelId: String): String? =
        modelManager.getInstalledModelPath(modelId)
}
