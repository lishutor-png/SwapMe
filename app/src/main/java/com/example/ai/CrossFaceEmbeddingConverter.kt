package com.example.ai

import ai.onnxruntime.OnnxTensor
import com.example.common.AppConstants
import com.example.common.AppResult
import com.example.common.SwapMeError
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.ModelStatus
import java.nio.FloatBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/**
 * Kontrak konverter embedding lintas-model CrossFace GHOST (`crossface_ghost.onnx`).
 * Penting: model ini BUKAN face swapper mandiri, melainkan penerjemah vektor 512-dim ArcFace
 * menuju ruang laten yang kompatibel dengan GHOST 3 256.
 */
interface CrossFaceEmbeddingConverter {
    suspend fun convertEmbedding(
        arcFaceEmbedding: FloatArray,
        preferredProvider: ExecutionProvider,
    ): AppResult<EmbeddingExtractionResult>
}

/**
 * Implementasi ONNX Runtime lokal untuk `crossface_ghost.onnx` (OpenRAIL-M).
 */
class OnnxCrossFaceEmbeddingConverter(
    private val modelManager: ModelManager,
    private val sessionFactory: OrtSessionFactory,
) : CrossFaceEmbeddingConverter {

    override suspend fun convertEmbedding(
        arcFaceEmbedding: FloatArray,
        preferredProvider: ExecutionProvider,
    ): AppResult<EmbeddingExtractionResult> {
        coroutineContext.ensureActive()

        if (arcFaceEmbedding.size != GhostModelAdapter.EMBEDDING_DIM) {
            return AppResult.Failure(
                SwapMeError.ModelIncompatible(
                    modelId = AppConstants.MODEL_ID_EMBEDDING_CONVERTER,
                    reason = "Embedding sumber harus 512-dim, diterima ${arcFaceEmbedding.size}.",
                ),
            )
        }

        val status = modelManager.getModelStatus(AppConstants.MODEL_ID_EMBEDDING_CONVERTER)
        if (status == null || (status.status != ModelStatus.MODEL_READY && status.status != ModelStatus.ENGINE_READY && status.status != ModelStatus.MODEL_DEPENDENCY_MISSING)) {
            return when (status?.status) {
                ModelStatus.MODEL_INVALID -> AppResult.Failure(
                    SwapMeError.ModelInvalid(AppConstants.MODEL_ID_EMBEDDING_CONVERTER, status.message),
                )
                ModelStatus.MODEL_INCOMPATIBLE -> AppResult.Failure(
                    SwapMeError.ModelIncompatible(AppConstants.MODEL_ID_EMBEDDING_CONVERTER, status.message),
                )
                else -> AppResult.Failure(
                    SwapMeError.ModelNotInstalled(
                        missingModelIds = listOf(AppConstants.MODEL_ID_EMBEDDING_CONVERTER),
                        userMessage = "MODEL_NOT_INSTALLED: Pasang crossface_ghost.onnx (OpenRAIL-M) untuk konversi embedding ke ruang laten GHOST.",
                    ),
                )
            }
        }
        val modelPath = status.installedPath
            ?: return AppResult.Failure(SwapMeError.ModelNotInstalled(listOf(AppConstants.MODEL_ID_EMBEDDING_CONVERTER)))

        return try {
            val selection = sessionFactory.createSession(modelPath, preferredProvider)
            selection.session.use { session ->
                coroutineContext.ensureActive()

                val actualInputs = OrtTensorInspector.extractShapes(session.inputInfo)
                val actualOutputs = OrtTensorInspector.extractShapes(session.outputInfo)
                val inputEntry = actualInputs.entries.firstOrNull {
                    it.value.size == 2 && it.value[1] == GhostModelAdapter.EMBEDDING_DIM.toLong()
                } ?: return AppResult.Failure(
                    SwapMeError.ModelIncompatible(
                        modelId = AppConstants.MODEL_ID_EMBEDDING_CONVERTER,
                        reason = "Shape input CrossFace GHOST tidak sesuai. Diharapkan [1, 512], ditemukan $actualInputs.",
                    ),
                )
                val outputEntry = actualOutputs.entries.firstOrNull {
                    it.value.size == 2 && it.value[1] == GhostModelAdapter.EMBEDDING_DIM.toLong()
                } ?: return AppResult.Failure(
                    SwapMeError.ModelIncompatible(
                        modelId = AppConstants.MODEL_ID_EMBEDDING_CONVERTER,
                        reason = "Shape output CrossFace GHOST tidak sesuai. Diharapkan [1, 512], ditemukan $actualOutputs.",
                    ),
                )

                val inputBuffer = FloatBuffer.wrap(arcFaceEmbedding)
                val shape = longArrayOf(1L, GhostModelAdapter.EMBEDDING_DIM.toLong())
                val env = sessionFactory.getOrCreateEnvironment()

                OnnxTensor.createTensor(env, inputBuffer, shape).use { inputTensor ->
                    session.run(mapOf(inputEntry.key to inputTensor)).use { outputs ->
                        coroutineContext.ensureActive()
                        val outVal = outputs.get(outputEntry.key)
                        if (!outVal.isPresent) {
                            return AppResult.Failure(
                                SwapMeError.ModelIncompatible(
                                    modelId = AppConstants.MODEL_ID_EMBEDDING_CONVERTER,
                                    reason = "Output tensor CrossFace '${outputEntry.key}' tidak ditemukan.",
                                ),
                            )
                        }
                        val raw = OrtTensorInspector.readFloatTensorFlat(outVal.get())
                            ?: return AppResult.Failure(
                                SwapMeError.ModelIncompatible(
                                    modelId = AppConstants.MODEL_ID_EMBEDDING_CONVERTER,
                                    reason = "Output tensor CrossFace bukan float32.",
                                ),
                            )
                        val normalized = GhostModelAdapter.validateAndNormalizeEmbedding(
                            raw = raw,
                            modelId = AppConstants.MODEL_ID_EMBEDDING_CONVERTER,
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
                    stage = "CrossFace GHOST Converter",
                    detail = t.message ?: t::class.java.simpleName,
                    cause = t,
                ),
            )
        }
    }
}
