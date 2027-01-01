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

/**
 * Implementasi FaceSwapEngine khusus untuk **GHOST 3 256 (`ghost_3_256.onnx`, Apache-2.0)**.
 *
 * Ketentuan ketat Stage 2B:
 * - TIDAK menggunakan INSwapper, SimSwap, atau model lain sebagai fallback otomatis.
 * - Membutuhkan embedding hasil konversi CrossFace GHOST (`[1, 512]`) dan crop target 256x256 (`arcface_112_v1`).
 * - Memvalidasi kontrak tensor input/output aktual sebelum inferensi.
 * - Menangani pembatalan coroutine, OutOfMemoryError, dan CPU/XNNPACK fallback.
 */
open class GhostFaceSwapEngine(
    private val modelManager: ModelManager,
    private val sessionFactory: OrtSessionFactory,
) : FaceSwapEngine {

    /**
     * Antarmuka dasar FaceSwapEngine hanya menerima bitmap sehingga GHOST 3 256
     * menolak eksekusi langsung tanpa embedding CrossFace (mencegah simulasi palsu).
     */
    override suspend fun swapFace(
        sourceAligned: Bitmap,
        targetAligned: Bitmap,
        preferredProvider: ExecutionProvider,
    ): AppResult<FaceSwapOutput> {
        val status = modelManager.getModelStatus(AppConstants.MODEL_ID_SWAPPER)
        return when (status?.status) {
            ModelStatus.MODEL_INVALID -> AppResult.Failure(
                SwapMeError.ModelInvalid(AppConstants.MODEL_ID_SWAPPER, status.message),
            )
            ModelStatus.MODEL_INCOMPATIBLE -> AppResult.Failure(
                SwapMeError.ModelIncompatible(AppConstants.MODEL_ID_SWAPPER, status.message),
            )
            ModelStatus.MODEL_DEPENDENCY_MISSING -> AppResult.Failure(
                SwapMeError.ModelDependencyMissing(AppConstants.MODEL_ID_SWAPPER, status.missingDependencies),
            )
            ModelStatus.ENGINE_READY, ModelStatus.MODEL_READY -> AppResult.Failure(
                SwapMeError.ModelDependencyMissing(
                    modelId = AppConstants.MODEL_ID_SWAPPER,
                    missingDependencyIds = listOf(
                        AppConstants.MODEL_ID_RECOGNIZER,
                        AppConstants.MODEL_ID_EMBEDDING_CONVERTER,
                    ),
                    userMessage = "GHOST 3 256 wajib menerima embedding 512-dim hasil ArcFace + CrossFace GHOST melalui FaceSwapPipeline.",
                ),
            )
            else -> AppResult.Failure(
                SwapMeError.ModelNotInstalled(
                    missingModelIds = listOf(AppConstants.MODEL_ID_SWAPPER),
                    userMessage = "MODEL_NOT_INSTALLED: Pasang ghost_3_256.onnx (Apache-2.0) beserta dependency wajibnya.",
                ),
            )
        }
    }

    /**
     * Inferensi utama GHOST 3 256 menggunakan embedding hasil `crossface_ghost.onnx`
     * dan crop wajah target 256×256 yang sudah di-align dengan `arcface_112_v1`.
     */
    open suspend fun swapWithConvertedEmbedding(
        convertedSourceEmbedding: FloatArray,
        targetAligned256: Bitmap,
        preferredProvider: ExecutionProvider,
    ): AppResult<FaceSwapOutput> {
        coroutineContext.ensureActive()

        if (convertedSourceEmbedding.size != GhostModelAdapter.EMBEDDING_DIM) {
            return AppResult.Failure(
                SwapMeError.ModelIncompatible(
                    modelId = AppConstants.MODEL_ID_SWAPPER,
                    reason = "Embedding CrossFace harus 512-dim, diterima ${convertedSourceEmbedding.size}.",
                ),
            )
        }

        val suite = modelManager.inspectAllModels()
        val status = suite.itemById(AppConstants.MODEL_ID_SWAPPER)
        if (status == null) {
            return AppResult.Failure(SwapMeError.ModelNotInstalled(listOf(AppConstants.MODEL_ID_SWAPPER)))
        }
        when (status.status) {
            ModelStatus.MODEL_NOT_INSTALLED -> return AppResult.Failure(
                SwapMeError.ModelNotInstalled(
                    missingModelIds = listOf(AppConstants.MODEL_ID_SWAPPER),
                    userMessage = "MODEL_NOT_INSTALLED: Pasang ghost_3_256.onnx (Apache-2.0) melalui Model Manager.",
                ),
            )
            ModelStatus.MODEL_INVALID -> return AppResult.Failure(
                SwapMeError.ModelInvalid(AppConstants.MODEL_ID_SWAPPER, status.message),
            )
            ModelStatus.MODEL_INCOMPATIBLE -> return AppResult.Failure(
                SwapMeError.ModelIncompatible(AppConstants.MODEL_ID_SWAPPER, status.message),
            )
            ModelStatus.MODEL_DEPENDENCY_MISSING -> return AppResult.Failure(
                SwapMeError.ModelDependencyMissing(AppConstants.MODEL_ID_SWAPPER, status.missingDependencies),
            )
            ModelStatus.MODEL_READY, ModelStatus.ENGINE_READY -> Unit
        }

        val modelPath = status.installedPath
            ?: return AppResult.Failure(SwapMeError.ModelNotInstalled(listOf(AppConstants.MODEL_ID_SWAPPER)))

        return try {
            val selection = sessionFactory.createSession(modelPath, preferredProvider)
            selection.session.use { session ->
                coroutineContext.ensureActive()

                val actualInputs = OrtTensorInspector.extractShapes(session.inputInfo)
                val actualOutputs = OrtTensorInspector.extractShapes(session.outputInfo)

                val targetInputEntry = actualInputs.entries.firstOrNull {
                    it.value.size == 4 &&
                        it.value[1] == 3L &&
                        it.value[2] == GhostModelAdapter.GHOST_INPUT_SIZE.toLong() &&
                        it.value[3] == GhostModelAdapter.GHOST_INPUT_SIZE.toLong()
                } ?: return AppResult.Failure(
                    SwapMeError.ModelIncompatible(
                        modelId = AppConstants.MODEL_ID_SWAPPER,
                        reason = "Input crop target GHOST 3 256 tidak ditemukan ([1, 3, 256, 256]). Aktual: $actualInputs.",
                    ),
                )

                val sourceInputEntry = actualInputs.entries.firstOrNull {
                    it.value.size == 2 && it.value[1] == GhostModelAdapter.EMBEDDING_DIM.toLong()
                } ?: return AppResult.Failure(
                    SwapMeError.ModelIncompatible(
                        modelId = AppConstants.MODEL_ID_SWAPPER,
                        reason = "Input embedding source GHOST 3 256 tidak ditemukan ([1, 512]). Aktual: $actualInputs.",
                    ),
                )

                val outputEntry = actualOutputs.entries.firstOrNull {
                    it.value.size == 4 &&
                        it.value[1] == 3L &&
                        it.value[2] == GhostModelAdapter.GHOST_INPUT_SIZE.toLong() &&
                        it.value[3] == GhostModelAdapter.GHOST_INPUT_SIZE.toLong()
                } ?: return AppResult.Failure(
                    SwapMeError.ModelIncompatible(
                        modelId = AppConstants.MODEL_ID_SWAPPER,
                        reason = "Output tensor GHOST 3 256 tidak sesuai ([1, 3, 256, 256]). Aktual: $actualOutputs.",
                    ),
                )

                val targetTensorData = GhostModelAdapter.prepareGhostTargetInput(targetAligned256)
                coroutineContext.ensureActive()

                val env = sessionFactory.getOrCreateEnvironment()
                val targetShape = longArrayOf(
                    1L,
                    3L,
                    GhostModelAdapter.GHOST_INPUT_SIZE.toLong(),
                    GhostModelAdapter.GHOST_INPUT_SIZE.toLong(),
                )
                val sourceShape = longArrayOf(1L, GhostModelAdapter.EMBEDDING_DIM.toLong())

                OnnxTensor.createTensor(env, FloatBuffer.wrap(targetTensorData), targetShape).use { targetTensor ->
                    OnnxTensor.createTensor(env, FloatBuffer.wrap(convertedSourceEmbedding), sourceShape).use { sourceTensor ->
                        val inputs = mapOf(
                            targetInputEntry.key to targetTensor,
                            sourceInputEntry.key to sourceTensor,
                        )
                        session.run(inputs).use { outputs ->
                            coroutineContext.ensureActive()
                            val outVal = outputs.get(outputEntry.key)
                            if (!outVal.isPresent) {
                                return AppResult.Failure(
                                    SwapMeError.ModelIncompatible(
                                        modelId = AppConstants.MODEL_ID_SWAPPER,
                                        reason = "Output tensor '${outputEntry.key}' tidak ditemukan saat inferensi.",
                                    ),
                                )
                            }
                            val rawOut = OrtTensorInspector.readFloatTensorFlat(outVal.get())
                                ?: return AppResult.Failure(
                                    SwapMeError.ModelIncompatible(
                                        modelId = AppConstants.MODEL_ID_SWAPPER,
                                        reason = "Output tensor GHOST 3 256 bukan float32.",
                                    ),
                                )
                            val rawStats = PipelineDiagnosticsHelper.computeTensorPixelStats(rawOut)
                            val decoded = GhostModelAdapter.decodeGhostOutputToBitmap(rawOut)
                            if (decoded is AppResult.Failure) return decoded
                            AppResult.Success(
                                FaceSwapOutput(
                                    swappedFaceBitmap = (decoded as AppResult.Success).data,
                                    executionProviderUsed = selection.providerUsed,
                                    usedCpuFallback = selection.usedCpuFallback,
                                    rawTensorStats = rawStats,
                                ),
                            )
                        }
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
                    stage = "GHOST 3 256 Swap",
                    detail = t.message ?: t::class.java.simpleName,
                    cause = t,
                ),
            )
        }
    }
}
