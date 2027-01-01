package com.example.ai

import ai.onnxruntime.OnnxTensor
import android.graphics.Bitmap
import com.example.common.AppConstants
import com.example.common.AppResult
import com.example.common.SwapMeError
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.ModelStatus
import java.nio.FloatBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

data class EmbeddingExtractionResult(
    val embedding: FloatArray,
    val executionProviderUsed: ExecutionProvider,
    val usedCpuFallback: Boolean,
    val diagnostics: com.example.domain.model.VectorDiagnosticStats? = null,
) {
    /** Menghapus vektor embedding dari RAM segera setelah selesai digunakan (privasi). */
    fun wipe() {
        embedding.fill(0f)
    }
}

/**
 * Kontrak engine ekstraksi embedding identitas wajah ArcFace (sementara di RAM, tanpa penyimpanan permanen).
 */
interface ArcFaceEmbeddingEngine {
    suspend fun extractEmbedding(
        sourceAligned112: Bitmap,
        preferredProvider: ExecutionProvider,
    ): AppResult<EmbeddingExtractionResult>
}

/**
 * Implementasi lokal ArcFace `arcface_w600k_r50.onnx` (Non-Commercial / Research Only).
 * Memvalidasi dependency, integritas file, dan shape tensor `[1,3,112,112] -> [1,512]`.
 */
class OnnxArcFaceEmbeddingEngine(
    private val modelManager: ModelManager,
    private val sessionFactory: OrtSessionFactory,
) : ArcFaceEmbeddingEngine {

    override suspend fun extractEmbedding(
        sourceAligned112: Bitmap,
        preferredProvider: ExecutionProvider,
    ): AppResult<EmbeddingExtractionResult> {
        coroutineContext.ensureActive()

        val status = modelManager.getModelStatus(AppConstants.MODEL_ID_RECOGNIZER)
        if (status == null || (status.status != ModelStatus.MODEL_READY && status.status != ModelStatus.ENGINE_READY && status.status != ModelStatus.MODEL_DEPENDENCY_MISSING)) {
            return when (status?.status) {
                ModelStatus.MODEL_INVALID -> AppResult.Failure(
                    SwapMeError.ModelInvalid(AppConstants.MODEL_ID_RECOGNIZER, status.message),
                )
                ModelStatus.MODEL_INCOMPATIBLE -> AppResult.Failure(
                    SwapMeError.ModelIncompatible(AppConstants.MODEL_ID_RECOGNIZER, status.message),
                )
                else -> AppResult.Failure(
                    SwapMeError.ModelNotInstalled(
                        missingModelIds = listOf(AppConstants.MODEL_ID_RECOGNIZER),
                        userMessage = "MODEL_NOT_INSTALLED: Pasang arcface_w600k_r50.onnx untuk ekstraksi embedding identitas sumber.",
                    ),
                )
            }
        }
        val modelPath = status.installedPath
            ?: return AppResult.Failure(SwapMeError.ModelNotInstalled(listOf(AppConstants.MODEL_ID_RECOGNIZER)))

        return try {
            val selection = sessionFactory.createSession(modelPath, preferredProvider)
            selection.session.use { session ->
                coroutineContext.ensureActive()

                val actualInputs = OrtTensorInspector.extractShapes(session.inputInfo)
                val actualOutputs = OrtTensorInspector.extractShapes(session.outputInfo)
                val inputEntry = actualInputs.entries.firstOrNull {
                    it.value.size == 4 &&
                        it.value[1] == 3L &&
                        it.value[2] == GhostModelAdapter.ARCFACE_INPUT_SIZE.toLong() &&
                        it.value[3] == GhostModelAdapter.ARCFACE_INPUT_SIZE.toLong()
                } ?: return AppResult.Failure(
                    SwapMeError.ModelIncompatible(
                        modelId = AppConstants.MODEL_ID_RECOGNIZER,
                        reason = "Shape input ArcFace tidak sesuai. Diharapkan [1, 3, 112, 112], ditemukan $actualInputs.",
                    ),
                )

                val outputEntry = actualOutputs.entries.firstOrNull {
                    it.value.size == 2 && it.value[1] == GhostModelAdapter.EMBEDDING_DIM.toLong()
                } ?: return AppResult.Failure(
                    SwapMeError.ModelIncompatible(
                        modelId = AppConstants.MODEL_ID_RECOGNIZER,
                        reason = "Shape output ArcFace tidak sesuai. Diharapkan [1, 512], ditemukan $actualOutputs.",
                    ),
                )

                val inputData = GhostModelAdapter.prepareArcFaceInput(sourceAligned112)
                coroutineContext.ensureActive()
                val env = sessionFactory.getOrCreateEnvironment()
                val shape = longArrayOf(
                    1L,
                    3L,
                    GhostModelAdapter.ARCFACE_INPUT_SIZE.toLong(),
                    GhostModelAdapter.ARCFACE_INPUT_SIZE.toLong(),
                )
                OnnxTensor.createTensor(env, FloatBuffer.wrap(inputData), shape).use { inputTensor ->
                    session.run(mapOf(inputEntry.key to inputTensor)).use { outputs ->
                        coroutineContext.ensureActive()
                        val outVal = outputs.get(outputEntry.key)
                        if (!outVal.isPresent) {
                            return AppResult.Failure(
                                SwapMeError.ModelIncompatible(
                                    modelId = AppConstants.MODEL_ID_RECOGNIZER,
                                    reason = "Output tensor ArcFace '${outputEntry.key}' tidak ditemukan.",
                                ),
                            )
                        }
                        val raw = OrtTensorInspector.readFloatTensorFlat(outVal.get())
                            ?: return AppResult.Failure(
                                SwapMeError.ModelIncompatible(
                                    modelId = AppConstants.MODEL_ID_RECOGNIZER,
                                    reason = "Output tensor ArcFace bukan float32.",
                                ),
                            )
                        val normalized = GhostModelAdapter.validateAndNormalizeEmbedding(
                            raw = raw,
                            modelId = AppConstants.MODEL_ID_RECOGNIZER,
                        )
                        if (normalized is AppResult.Failure) return normalized
                        val normData = (normalized as AppResult.Success).data
                        val stats = PipelineDiagnosticsHelper.computeVectorStats(
                            status = "OK",
                            raw = raw,
                            output = normData,
                            provider = selection.providerUsed,
                        )
                        raw.fill(0f)
                        AppResult.Success(
                            EmbeddingExtractionResult(
                                embedding = normData,
                                executionProviderUsed = selection.providerUsed,
                                usedCpuFallback = selection.usedCpuFallback,
                                diagnostics = stats,
                            ),
                        )
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            AppResult.Failure(SwapMeError.OutOfMemory(cause = oom))
        } catch (t: Throwable) {
            AppResult.Failure(
                SwapMeError.InferenceFailed(
                    stage = "ArcFace Embedding",
                    detail = t.message ?: t::class.java.simpleName,
                    cause = t,
                ),
            )
        }
    }
}
