package com.example.data

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import com.example.ai.FaceAlignmentEngine
import com.example.ai.FaceDetectionEngine
import com.example.ai.FaceRestorationEngine
import com.example.ai.FaceSwapEngine
import com.example.common.AppResult
import com.example.common.DispatcherProvider
import com.example.common.SwapMeError
import com.example.domain.model.FaceDetectionResult
import com.example.domain.model.LastResultItem
import com.example.domain.model.InferenceSettings
import com.example.domain.model.OutputFormat
import com.example.domain.model.SwapProgress
import com.example.domain.model.SwapRequest
import com.example.domain.model.SwapResult
import com.example.domain.model.SwapStage
import com.example.domain.repository.LastResultRepository
import com.example.domain.repository.ModelRepository
import com.example.domain.repository.SwapPipelineEvent
import com.example.domain.repository.SwapRepository
import com.example.imageprocessing.FaceBlender
import com.example.imageprocessing.ImagePreprocessor
import com.example.imageprocessing.TempFileManager
import com.example.storage.LocalFileStorage
import com.example.storage.MediaStoreGallerySaver
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * Orkestrator pipeline Single Face Swap 100% offline.
 * Memastikan:
 * - Tidak pernah mengklaim hasil palsu jika model belum tersedia (MODEL_NOT_INSTALLED)
 * - Resolusi asli dipertahankan saat blending akhir tanpa crop permanen
 * - File sementara selalu dibersihkan pada blok finally (termasuk saat dibatalkan)
 * - Tidak ada embedding wajah yang disimpan permanen
 */
class DefaultSwapRepository(
    private val contentResolver: ContentResolver,
    private val modelRepository: ModelRepository,
    private val lastResultRepository: LastResultRepository,
    private val preprocessor: ImagePreprocessor,
    private val faceDetectionEngine: FaceDetectionEngine,
    private val faceAlignmentEngine: FaceAlignmentEngine,
    private val faceSwapEngine: FaceSwapEngine,
    private val faceRestorationEngine: FaceRestorationEngine,
    private val faceBlender: FaceBlender,
    private val tempFileManager: TempFileManager,
    private val localFileStorage: LocalFileStorage,
    private val gallerySaver: MediaStoreGallerySaver,
    private val dispatchers: DispatcherProvider,
    private val faceSwapPipeline: com.example.ai.FaceSwapPipeline? = null,
    private val diagnosticStore: com.example.ai.InMemoryDiagnosticStore? = null,
) : SwapRepository {

    override suspend fun detectFacesInImage(
        imageUriString: String,
        roleLabel: String,
        settings: InferenceSettings,
    ): AppResult<FaceDetectionResult> = withContext(dispatchers.default) {
        val suite = modelRepository.refreshStatus()
        val detectorStatus = suite.itemById(com.example.common.AppConstants.MODEL_ID_DETECTOR)
        when (detectorStatus?.status) {
            com.example.domain.model.ModelStatus.MODEL_READY -> Unit
            com.example.domain.model.ModelStatus.MODEL_INVALID -> return@withContext AppResult.Failure(
                SwapMeError.ModelInvalid(
                    modelId = com.example.common.AppConstants.MODEL_ID_DETECTOR,
                    reason = detectorStatus.message,
                ),
            )
            com.example.domain.model.ModelStatus.MODEL_INCOMPATIBLE -> return@withContext AppResult.Failure(
                SwapMeError.ModelIncompatible(
                    modelId = com.example.common.AppConstants.MODEL_ID_DETECTOR,
                    reason = detectorStatus.message,
                ),
            )
            else -> return@withContext AppResult.Failure(
                SwapMeError.ModelNotInstalled(
                    missingModelIds = listOf(com.example.common.AppConstants.MODEL_ID_DETECTOR),
                    userMessage = "MODEL_NOT_INSTALLED: Pasang face_detection_yunet_2023mar.onnx (MIT) melalui Model Manager untuk mengaktifkan deteksi wajah otomatis.",
                ),
            )
        }

        val decodeResult = preprocessor.decodeImageFromUri(
            contentResolver = contentResolver,
            uri = Uri.parse(imageUriString),
            roleLabel = roleLabel,
            preserveOriginalResolution = settings.preserveOriginalResolution,
        )
        if (decodeResult is AppResult.Failure) return@withContext decodeResult

        val (bitmap, _) = (decodeResult as AppResult.Success).data
        try {
            coroutineContext.ensureActive()
            val detRes = faceDetectionEngine.detectFaces(
                bitmap = bitmap,
                roleLabel = roleLabel,
                preferredProvider = settings.executionProvider,
                confidenceThreshold = settings.detectionConfidenceThreshold,
                nmsThreshold = settings.detectionNmsThreshold,
            )
            if (detRes !is AppResult.Success) return@withContext detRes

            val landmarkerStatus = suite.itemById(com.example.common.AppConstants.MODEL_ID_LANDMARKER)?.status
            val landmarkerReady = landmarkerStatus == com.example.domain.model.ModelStatus.MODEL_READY ||
                landmarkerStatus == com.example.domain.model.ModelStatus.ENGINE_READY ||
                landmarkerStatus == com.example.domain.model.ModelStatus.MODEL_DEPENDENCY_MISSING
            if (!landmarkerReady || detRes.data.faces.isEmpty()) {
                return@withContext detRes
            }

            // Opsional perkaya setiap wajah dengan 68 landmark 2DFAN4 bila model terpasang dan kompatibel
            val enrichedFaces = detRes.data.faces.map { box ->
                coroutineContext.ensureActive()
                when (val lmRes = faceAlignmentEngine.detectDetailedLandmarks(bitmap, box, settings.executionProvider)) {
                    is AppResult.Success -> box.copy(
                        landmarks = lmRes.data.fivePointLandmarks,
                        landmarks68 = lmRes.data.landmarks68,
                    )
                    is AppResult.Failure -> box
                }
            }
            AppResult.Success(detRes.data.copy(faces = enrichedFaces))
        } catch (_: CancellationException) {
            AppResult.Failure(SwapMeError.Cancelled())
        } finally {
            bitmap.recycle()
            tempFileManager.cleanupAll()
        }
    }

    override fun executeFaceSwap(request: SwapRequest): Flow<SwapPipelineEvent> = flow {
        val startTime = System.currentTimeMillis()
        var sourceBitmap: Bitmap? = null
        var targetBitmap: Bitmap? = null
        var sourceAlignedBitmap: Bitmap? = null
        var targetAlignedBitmap: Bitmap? = null
        var swappedFaceBitmap: Bitmap? = null
        var restoredFaceBitmap: Bitmap? = null
        var finalOutputBitmap: Bitmap? = null

        try {
            diagnosticStore?.clear()
            emit(SwapPipelineEvent.Progress(SwapProgress(SwapStage.VALIDATING_MODELS)))
            coroutineContext.ensureActive()

            val suite = modelRepository.refreshStatus()
            if (faceSwapPipeline != null) {
                val depCheck = faceSwapPipeline.validateDependencies(suite)
                if (depCheck is AppResult.Failure) {
                    emit(SwapPipelineEvent.Failed(depCheck.error))
                    return@flow
                }
            } else if (!suite.requiredModelsReady) {
                emit(
                    SwapPipelineEvent.Failed(
                        SwapMeError.ModelNotInstalled(suite.missingRequiredIds),
                    ),
                )
                return@flow
            }

            emit(SwapPipelineEvent.Progress(SwapProgress(SwapStage.LOADING_IMAGES)))
            coroutineContext.ensureActive()

            val srcDecoded = preprocessor.decodeImageFromUri(
                contentResolver = contentResolver,
                uri = Uri.parse(request.sourceUriString),
                roleLabel = "Source Face",
                preserveOriginalResolution = request.settings.preserveOriginalResolution,
            )
            if (srcDecoded is AppResult.Failure) {
                emit(SwapPipelineEvent.Failed(srcDecoded.error))
                return@flow
            }
            sourceBitmap = (srcDecoded as AppResult.Success).data.first

            val tgtDecoded = preprocessor.decodeImageFromUri(
                contentResolver = contentResolver,
                uri = Uri.parse(request.targetUriString),
                roleLabel = "Target Photo",
                preserveOriginalResolution = request.settings.preserveOriginalResolution,
            )
            if (tgtDecoded is AppResult.Failure) {
                emit(SwapPipelineEvent.Failed(tgtDecoded.error))
                return@flow
            }
            targetBitmap = (tgtDecoded as AppResult.Success).data.first

            if (faceSwapPipeline != null) {
                val pipelineRes = faceSwapPipeline.run(
                    sourceBitmap = sourceBitmap,
                    targetBitmap = targetBitmap,
                    selectedTargetFaceId = request.selectedTargetFaceId,
                    settings = request.settings,
                    captureRawSwapForInspection = true,
                    captureDiagnostics = diagnosticStore != null,
                    onProgress = { prog -> emit(SwapPipelineEvent.Progress(prog)) },
                )
                if (pipelineRes is AppResult.Failure) {
                    emit(SwapPipelineEvent.Failed(pipelineRes.error))
                    return@flow
                }
                val output = (pipelineRes as AppResult.Success).data
                diagnosticStore?.replace(output.diagnosticPreviews)
                finalOutputBitmap = output.blendedFullResBitmap
                val resultId = UUID.randomUUID().toString()
                val isPng = request.settings.defaultOutputFormat == OutputFormat.PNG
                val ext = if (isPng) "png" else "jpg"
                val beforeFile = localFileStorage.saveBitmap("before_$resultId.$ext", targetBitmap, isPng)
                val afterFile = localFileStorage.saveBitmap("after_$resultId.$ext", finalOutputBitmap, isPng)
                val rawSwapFile = output.rawSwappedFace256?.let { rawBmp ->
                    try {
                        localFileStorage.saveBitmap("raw_ghost_$resultId.png", rawBmp, isPng = true)
                    } finally {
                        rawBmp.recycle()
                    }
                }
                val durationMs = System.currentTimeMillis() - startTime
                val createdAt = System.currentTimeMillis()
                val result = SwapResult(
                    id = resultId,
                    beforePath = beforeFile.absolutePath,
                    afterPath = afterFile.absolutePath,
                    outputWidth = finalOutputBitmap.width,
                    outputHeight = finalOutputBitmap.height,
                    executionProviderUsed = output.executionProviderUsed,
                    usedCpuFallback = output.usedCpuFallback,
                    restorationApplied = false, // GFPGAN ditunda ke Stage 2C
                    durationMs = durationMs,
                    createdAtEpochMs = createdAt,
                    rawSwapPath = rawSwapFile?.absolutePath,
                    telemetry = output.telemetry,
                    diagnostics = output.diagnostics,
                )
                lastResultRepository.saveLastResult(
                    LastResultItem(
                        id = resultId,
                        beforeImagePath = beforeFile.absolutePath,
                        afterImagePath = afterFile.absolutePath,
                        rawSwapPath = rawSwapFile?.absolutePath,
                        outputWidth = result.outputWidth,
                        outputHeight = result.outputHeight,
                        outputFormat = request.settings.defaultOutputFormat,
                        executionProvider = output.executionProviderUsed,
                        usedCpuFallback = output.usedCpuFallback,
                        createdAtEpochMs = createdAt,
                    ),
                )
                emit(SwapPipelineEvent.Progress(SwapProgress(SwapStage.COMPLETED)))
                emit(SwapPipelineEvent.Completed(result))
                return@flow
            }

            emit(SwapPipelineEvent.Progress(SwapProgress(SwapStage.DETECTING_FACES)))
            coroutineContext.ensureActive()

            val srcDetect = faceDetectionEngine.detectFaces(
                bitmap = sourceBitmap,
                roleLabel = "Source Face",
                preferredProvider = request.settings.executionProvider,
            )
            if (srcDetect is AppResult.Failure) {
                emit(SwapPipelineEvent.Failed(srcDetect.error))
                return@flow
            }
            val srcFaces = (srcDetect as AppResult.Success).data.faces
            if (srcFaces.isEmpty()) {
                emit(SwapPipelineEvent.Failed(SwapMeError.FaceNotFound("Source Face")))
                return@flow
            }

            val tgtDetect = faceDetectionEngine.detectFaces(
                bitmap = targetBitmap,
                roleLabel = "Target Photo",
                preferredProvider = request.settings.executionProvider,
            )
            if (tgtDetect is AppResult.Failure) {
                emit(SwapPipelineEvent.Failed(tgtDetect.error))
                return@flow
            }
            val tgtFaces = (tgtDetect as AppResult.Success).data.faces
            if (tgtFaces.isEmpty()) {
                emit(SwapPipelineEvent.Failed(SwapMeError.FaceNotFound("Target Photo")))
                return@flow
            }

            val chosenTargetFace = when {
                tgtFaces.size == 1 -> tgtFaces.first()
                request.selectedTargetFaceId != null -> tgtFaces.firstOrNull {
                    it.id == request.selectedTargetFaceId
                } ?: tgtFaces.first()
                else -> {
                    emit(
                        SwapPipelineEvent.Failed(
                            SwapMeError.MultipleFacesRequireSelection(tgtFaces.size),
                        ),
                    )
                    return@flow
                }
            }

            emit(SwapPipelineEvent.Progress(SwapProgress(SwapStage.ALIGNING_FACE)))
            coroutineContext.ensureActive()

            val srcLandmarks = faceAlignmentEngine.detectLandmarks(
                sourceBitmap,
                srcFaces.first(),
                request.settings.executionProvider,
            )
            if (srcLandmarks is AppResult.Failure) {
                emit(SwapPipelineEvent.Failed(srcLandmarks.error))
                return@flow
            }

            val tgtLandmarks = faceAlignmentEngine.detectLandmarks(
                targetBitmap,
                chosenTargetFace,
                request.settings.executionProvider,
            )
            if (tgtLandmarks is AppResult.Failure) {
                emit(SwapPipelineEvent.Failed(tgtLandmarks.error))
                return@flow
            }

            val srcAlignedRes = faceAlignmentEngine.alignFace(
                sourceBitmap,
                (srcLandmarks as AppResult.Success).data,
                outputSize = 112,
            )
            if (srcAlignedRes is AppResult.Failure) {
                emit(SwapPipelineEvent.Failed(srcAlignedRes.error))
                return@flow
            }
            val srcAligned = (srcAlignedRes as AppResult.Success).data
            sourceAlignedBitmap = srcAligned.alignedBitmap

            val tgtAlignedRes = faceAlignmentEngine.alignFace(
                targetBitmap,
                (tgtLandmarks as AppResult.Success).data,
                outputSize = 128,
            )
            if (tgtAlignedRes is AppResult.Failure) {
                emit(SwapPipelineEvent.Failed(tgtAlignedRes.error))
                return@flow
            }
            val tgtAligned = (tgtAlignedRes as AppResult.Success).data
            targetAlignedBitmap = tgtAligned.alignedBitmap

            emit(SwapPipelineEvent.Progress(SwapProgress(SwapStage.SWAPPING_FACE)))
            coroutineContext.ensureActive()

            val swapRes = faceSwapEngine.swapFace(
                sourceAligned = sourceAlignedBitmap,
                targetAligned = targetAlignedBitmap,
                preferredProvider = request.settings.executionProvider,
            )
            if (swapRes is AppResult.Failure) {
                emit(SwapPipelineEvent.Failed(swapRes.error))
                return@flow
            }
            val swapOutput = (swapRes as AppResult.Success).data
            swappedFaceBitmap = swapOutput.swappedFaceBitmap

            var restorationApplied = false
            val faceForBlend = if (request.settings.enableFaceRestoration) {
                emit(SwapPipelineEvent.Progress(SwapProgress(SwapStage.RESTORING_FACE)))
                coroutineContext.ensureActive()
                val restoreRes = faceRestorationEngine.restoreFace(
                    swappedFaceBitmap = swappedFaceBitmap,
                    preferredProvider = request.settings.executionProvider,
                )
                if (restoreRes is AppResult.Failure) {
                    emit(SwapPipelineEvent.Failed(restoreRes.error))
                    return@flow
                }
                val restored = (restoreRes as AppResult.Success).data
                restorationApplied = restored.applied
                restoredFaceBitmap = restored.restoredBitmap
                restored.restoredBitmap
            } else {
                swappedFaceBitmap
            }

            emit(
                SwapPipelineEvent.Progress(
                    SwapProgress(
                        stage = SwapStage.BLENDING,
                        executionProviderUsed = swapOutput.executionProviderUsed,
                        usedCpuFallback = swapOutput.usedCpuFallback,
                    ),
                ),
            )
            coroutineContext.ensureActive()

            val harmonized = if (request.settings.enableColorHarmonization) {
                faceBlender.harmonizeColors(
                    sourceFace = faceForBlend,
                    referenceFace = targetAlignedBitmap,
                    strength = 0.75f,
                    alignment = tgtAligned.metadata,
                )
            } else {
                faceForBlend
            }

            finalOutputBitmap = faceBlender.blendBackOntoOriginal(
                originalFullRes = targetBitmap,
                swappedAlignedFace = harmonized,
                alignment = tgtAligned.metadata,
                featherStrength = request.settings.blendFeatherStrength,
            )
            if (harmonized !== faceForBlend) {
                harmonized.recycle()
            }

            val resultId = UUID.randomUUID().toString()
            val isPng = request.settings.defaultOutputFormat == OutputFormat.PNG
            val ext = if (isPng) "png" else "jpg"
            val beforeFile = localFileStorage.saveBitmap("before_$resultId.$ext", targetBitmap, isPng)
            val afterFile = localFileStorage.saveBitmap("after_$resultId.$ext", finalOutputBitmap, isPng)
            val durationMs = System.currentTimeMillis() - startTime
            val createdAt = System.currentTimeMillis()

            val result = SwapResult(
                id = resultId,
                beforePath = beforeFile.absolutePath,
                afterPath = afterFile.absolutePath,
                outputWidth = finalOutputBitmap.width,
                outputHeight = finalOutputBitmap.height,
                executionProviderUsed = swapOutput.executionProviderUsed,
                usedCpuFallback = swapOutput.usedCpuFallback,
                restorationApplied = restorationApplied,
                durationMs = durationMs,
                createdAtEpochMs = createdAt,
            )

            lastResultRepository.saveLastResult(
                LastResultItem(
                    id = resultId,
                    beforeImagePath = beforeFile.absolutePath,
                    afterImagePath = afterFile.absolutePath,
                    rawSwapPath = null,
                    outputWidth = result.outputWidth,
                    outputHeight = result.outputHeight,
                    outputFormat = request.settings.defaultOutputFormat,
                    executionProvider = swapOutput.executionProviderUsed,
                    usedCpuFallback = swapOutput.usedCpuFallback,
                    createdAtEpochMs = createdAt,
                ),
            )

            emit(SwapPipelineEvent.Progress(SwapProgress(SwapStage.COMPLETED)))
            emit(SwapPipelineEvent.Completed(result))
        } catch (_: CancellationException) {
            emit(SwapPipelineEvent.Failed(SwapMeError.Cancelled()))
        } catch (oom: OutOfMemoryError) {
            emit(SwapPipelineEvent.Failed(SwapMeError.OutOfMemory(cause = oom)))
        } catch (t: Throwable) {
            emit(
                SwapPipelineEvent.Failed(
                    SwapMeError.Unexpected(t.message ?: t::class.java.simpleName, cause = t),
                ),
            )
        } finally {
            // Jangan pernah meninggalkan bitmap atau file sementara di memori/cache
            sourceAlignedBitmap?.recycle()
            targetAlignedBitmap?.recycle()
            if (restoredFaceBitmap !== swappedFaceBitmap) restoredFaceBitmap?.recycle()
            swappedFaceBitmap?.recycle()
            finalOutputBitmap?.recycle()
            sourceBitmap?.recycle()
            targetBitmap?.recycle()
            tempFileManager.cleanupAll()
        }
    }.flowOn(dispatchers.default)

    override suspend fun saveResultToGallery(
        localImagePath: String,
        format: OutputFormat,
        jpegQuality: Int,
    ): AppResult<Uri> = withContext(dispatchers.io) {
        gallerySaver.saveImageFileToGallery(localImagePath, format, jpegQuality)
    }

    override suspend fun cleanupTemporaryFiles(): Long = withContext(dispatchers.io) {
        tempFileManager.cleanupAll()
    }
}
