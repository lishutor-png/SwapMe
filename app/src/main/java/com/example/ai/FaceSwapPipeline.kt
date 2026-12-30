package com.example.ai

import android.graphics.Bitmap
import com.example.common.AppConstants
import com.example.common.AppResult
import com.example.common.SwapMeError
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.FaceBox
import com.example.domain.model.FaceLandmarks
import com.example.domain.model.InferenceSettings
import com.example.domain.model.ModelStatus
import com.example.domain.model.ModelSuiteStatus
import com.example.domain.model.SwapProgress
import com.example.domain.model.SwapStage
import com.example.imageprocessing.FaceBlender
import com.example.imageprocessing.ImageTransformation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

data class FaceSwapPipelineOutput(
    val blendedFullResBitmap: Bitmap,
    val selectedTargetFace: FaceBox,
    val executionProviderUsed: ExecutionProvider,
    val usedCpuFallback: Boolean,
    val rawSwappedFace256: Bitmap? = null,
    val telemetry: com.example.domain.model.PipelineTelemetry? = null,
)

/**
 * Orkestrator 12 langkah resmi untuk pipeline Single Face Swap **GHOST 3 256** 100% offline:
 * 1. Validasi gambar sumber & target (sudah di-decode EXIF & magic-byte)
 * 2. Verifikasi seluruh 5 dependency wajib (YuNet, 2DFAN4, ArcFace, CrossFace GHOST, GHOST 3 256)
 * 3. Deteksi wajah sumber & target (YuNet)
 * 4. Pilih satu wajah target (menolak ambigu jika >1 wajah tanpa pilihan)
 * 5. Alignment wajah sumber (`arcface_112_v2`) & target (`arcface_112_v1`) menggunakan 5/68 landmark
 * 6. Ekstraksi embedding identitas sumber (ArcFace w600k_r50 — hanya di RAM)
 * 7. Konversi embedding (CrossFace GHOST — hanya di RAM)
 * 8. Siapkan crop target 256×256
 * 9. Jalankan inferensi GHOST 3 256
 * 10. Decode output tensor & validasi piksel
 * 11. Kembalikan ke koordinat resolusi ASLI foto target (inverse affine matrix)
 * 12. Blending lembut ke area wajah saja (piksel luar mask tidak diubah)
 */
class FaceSwapPipeline(
    private val faceDetectionEngine: FaceDetectionEngine,
    private val faceAlignmentEngine: FaceAlignmentEngine,
    private val arcFaceEmbeddingEngine: ArcFaceEmbeddingEngine,
    private val crossFaceConverter: CrossFaceEmbeddingConverter,
    private val ghostFaceSwapEngine: GhostFaceSwapEngine,
    private val imageTransformation: ImageTransformation,
    private val faceBlender: FaceBlender,
) {
    /**
     * Memvalidasi kesiapan seluruh stack GHOST 3 256 sebelum memulai inferensi.
     */
    fun validateDependencies(suite: ModelSuiteStatus): AppResult<Unit> {
        val required = listOf(
            AppConstants.MODEL_ID_DETECTOR,
            AppConstants.MODEL_ID_LANDMARKER,
            AppConstants.MODEL_ID_RECOGNIZER,
            AppConstants.MODEL_ID_EMBEDDING_CONVERTER,
            AppConstants.MODEL_ID_SWAPPER,
        )
        val items = required.map { id -> id to suite.itemById(id) }
        val invalid = items.firstOrNull { it.second?.status == ModelStatus.MODEL_INVALID }
        if (invalid != null) {
            return AppResult.Failure(
                SwapMeError.ModelInvalid(invalid.first, invalid.second?.message ?: "Model tidak valid."),
            )
        }
        val incompatible = items.firstOrNull { it.second?.status == ModelStatus.MODEL_INCOMPATIBLE }
        if (incompatible != null) {
            return AppResult.Failure(
                SwapMeError.ModelIncompatible(incompatible.first, incompatible.second?.message ?: "Model tidak kompatibel."),
            )
        }
        val missing = items.filter {
            val st = it.second?.status
            st != ModelStatus.MODEL_READY && st != ModelStatus.ENGINE_READY && st != ModelStatus.MODEL_DEPENDENCY_MISSING
        }.map { it.first }
        if (missing.isNotEmpty()) {
            val swapperInstalled = suite.itemById(AppConstants.MODEL_ID_SWAPPER)?.status == ModelStatus.MODEL_DEPENDENCY_MISSING
            return if (swapperInstalled) {
                AppResult.Failure(
                    SwapMeError.ModelDependencyMissing(
                        modelId = AppConstants.MODEL_ID_SWAPPER,
                        missingDependencyIds = missing,
                    ),
                )
            } else {
                AppResult.Failure(SwapMeError.ModelNotInstalled(missingModelIds = missing))
            }
        }
        return AppResult.Success(Unit)
    }

    suspend fun run(
        sourceBitmap: Bitmap,
        targetBitmap: Bitmap,
        selectedTargetFaceId: Int?,
        settings: InferenceSettings,
        captureRawSwapForInspection: Boolean = false,
        onProgress: suspend (SwapProgress) -> Unit = {},
    ): AppResult<FaceSwapPipelineOutput> {
        var sourceAligned112: Bitmap? = null
        var targetAligned256: Bitmap? = null
        var swappedFace256: Bitmap? = null
        var rawSwapCopyForInspection: Bitmap? = null
        var harmonizedFace: Bitmap? = null
        var rawEmbedding: EmbeddingExtractionResult? = null
        var convertedEmbedding: EmbeddingExtractionResult? = null

        val pipelineStartNs = System.nanoTime()
        val ramBeforeMb = RealModelValidator.currentHeapUsedMb()
        var ramPeakMb = ramBeforeMb
        var detectionMs = 0L
        var alignmentMs = 0L
        var arcFaceMs = 0L
        var crossFaceMs = 0L
        var ghostSwapMs = 0L
        var blendingMs = 0L

        return try {
            onProgress(SwapProgress(SwapStage.DETECTING_FACES))
            coroutineContext.ensureActive()
            val detectStartNs = System.nanoTime()

            // Langkah 3: Deteksi wajah pada foto sumber dan tujuan
            val srcDet = faceDetectionEngine.detectFaces(
                bitmap = sourceBitmap,
                roleLabel = "Source Face",
                preferredProvider = settings.executionProvider,
                confidenceThreshold = settings.detectionConfidenceThreshold,
                nmsThreshold = settings.detectionNmsThreshold,
            )
            if (srcDet is AppResult.Failure) return srcDet
            val srcFaces = (srcDet as AppResult.Success).data.faces
            if (srcFaces.isEmpty()) {
                return AppResult.Failure(SwapMeError.FaceNotFound("Source Face"))
            }

            val tgtDet = faceDetectionEngine.detectFaces(
                bitmap = targetBitmap,
                roleLabel = "Target Photo",
                preferredProvider = settings.executionProvider,
                confidenceThreshold = settings.detectionConfidenceThreshold,
                nmsThreshold = settings.detectionNmsThreshold,
            )
            if (tgtDet is AppResult.Failure) return tgtDet
            val tgtFaces = (tgtDet as AppResult.Success).data.faces
            if (tgtFaces.isEmpty()) {
                return AppResult.Failure(SwapMeError.FaceNotFound("Target Photo"))
            }

            // Langkah 4: Pilih wajah target yang akurat
            val chosenTargetFace = when {
                tgtFaces.size == 1 -> tgtFaces.first()
                selectedTargetFaceId != null -> tgtFaces.firstOrNull { it.id == selectedTargetFaceId }
                    ?: tgtFaces.first()
                else -> return AppResult.Failure(SwapMeError.MultipleFacesRequireSelection(tgtFaces.size))
            }

            detectionMs = (System.nanoTime() - detectStartNs) / 1_000_000L
            ramPeakMb = maxOf(ramPeakMb, RealModelValidator.currentHeapUsedMb())

            // Langkah 5: Ekstraksi landmark & alignment sesuai template resmi masing-masing model
            onProgress(SwapProgress(SwapStage.ALIGNING_FACE))
            coroutineContext.ensureActive()
            val alignStartNs = System.nanoTime()

            val srcLmRes = resolveLandmarks(sourceBitmap, srcFaces.first(), settings.executionProvider)
            if (srcLmRes is AppResult.Failure) return srcLmRes
            val tgtLmRes = resolveLandmarks(targetBitmap, chosenTargetFace, settings.executionProvider)
            if (tgtLmRes is AppResult.Failure) return tgtLmRes

            val srcLandmarksPx = toPixelLandmarks((srcLmRes as AppResult.Success).data, sourceBitmap.width, sourceBitmap.height)
            val tgtLandmarksPx = toPixelLandmarks((tgtLmRes as AppResult.Success).data, targetBitmap.width, targetBitmap.height)

            val srcAligned = imageTransformation.alignFaceBitmap(
                source = sourceBitmap,
                landmarks = srcLandmarksPx,
                outputSize = GhostModelAdapter.ARCFACE_INPUT_SIZE,
                template = GhostModelAdapter.ARCFACE_TEMPLATE,
            )
            sourceAligned112 = srcAligned.alignedBitmap

            val tgtAligned = imageTransformation.alignFaceBitmap(
                source = targetBitmap,
                landmarks = tgtLandmarksPx,
                outputSize = GhostModelAdapter.GHOST_INPUT_SIZE,
                template = GhostModelAdapter.GHOST_TEMPLATE,
            )
            targetAligned256 = tgtAligned.alignedBitmap
            alignmentMs = (System.nanoTime() - alignStartNs) / 1_000_000L
            ramPeakMb = maxOf(ramPeakMb, RealModelValidator.currentHeapUsedMb())

            // Langkah 6: Ekstraksi embedding ArcFace (sementara di RAM)
            onProgress(SwapProgress(SwapStage.SWAPPING_FACE))
            coroutineContext.ensureActive()
            val arcStartNs = System.nanoTime()

            val arcRes = arcFaceEmbeddingEngine.extractEmbedding(
                sourceAligned112 = sourceAligned112,
                preferredProvider = settings.executionProvider,
            )
            if (arcRes is AppResult.Failure) return arcRes
            rawEmbedding = (arcRes as AppResult.Success).data
            arcFaceMs = (System.nanoTime() - arcStartNs) / 1_000_000L
            ramPeakMb = maxOf(ramPeakMb, RealModelValidator.currentHeapUsedMb())

            // Langkah 7: Konversi embedding menggunakan CrossFace GHOST (sementara di RAM)
            val crossStartNs = System.nanoTime()
            val crossRes = crossFaceConverter.convertEmbedding(
                arcFaceEmbedding = rawEmbedding.embedding,
                preferredProvider = settings.executionProvider,
            )
            if (crossRes is AppResult.Failure) return crossRes
            convertedEmbedding = (crossRes as AppResult.Success).data
            crossFaceMs = (System.nanoTime() - crossStartNs) / 1_000_000L
            ramPeakMb = maxOf(ramPeakMb, RealModelValidator.currentHeapUsedMb())

            // Langkah 8-10: Inferensi GHOST 3 256 & decode output tensor
            val ghostStartNs = System.nanoTime()
            val swapRes = ghostFaceSwapEngine.swapWithConvertedEmbedding(
                convertedSourceEmbedding = convertedEmbedding.embedding,
                targetAligned256 = targetAligned256,
                preferredProvider = settings.executionProvider,
            )
            if (swapRes is AppResult.Failure) return swapRes
            val swapOutput = (swapRes as AppResult.Success).data
            swappedFace256 = swapOutput.swappedFaceBitmap
            ghostSwapMs = (System.nanoTime() - ghostStartNs) / 1_000_000L
            ramPeakMb = maxOf(ramPeakMb, RealModelValidator.currentHeapUsedMb())

            if (captureRawSwapForInspection) {
                rawSwapCopyForInspection = swappedFace256.copy(Bitmap.Config.ARGB_8888, false)
            }

            // Langkah 11-12: Color harmonization & blending kembali ke koordinat resolusi asli
            onProgress(
                SwapProgress(
                    stage = SwapStage.BLENDING,
                    executionProviderUsed = swapOutput.executionProviderUsed,
                    usedCpuFallback = swapOutput.usedCpuFallback ||
                        rawEmbedding.usedCpuFallback ||
                        convertedEmbedding.usedCpuFallback,
                ),
            )
            coroutineContext.ensureActive()
            val blendStartNs = System.nanoTime()

            val faceForBlend = if (settings.enableColorHarmonization) {
                harmonizedFace = faceBlender.harmonizeColors(
                    sourceFace = swappedFace256,
                    referenceFace = targetAligned256,
                    strength = 0.75f,
                )
                harmonizedFace
            } else {
                swappedFace256
            }

            val blended = faceBlender.blendBackOntoOriginal(
                originalFullRes = targetBitmap,
                swappedAlignedFace = faceForBlend,
                alignment = tgtAligned.metadata,
                featherStrength = settings.blendFeatherStrength,
            )
            blendingMs = (System.nanoTime() - blendStartNs) / 1_000_000L
            val totalMs = (System.nanoTime() - pipelineStartNs) / 1_000_000L
            ramPeakMb = maxOf(ramPeakMb, RealModelValidator.currentHeapUsedMb())

            val telemetry = com.example.domain.model.PipelineTelemetry(
                ramBeforeMb = ramBeforeMb,
                ramPeakMb = ramPeakMb,
                detectionMs = detectionMs,
                alignmentMs = alignmentMs,
                arcFaceMs = arcFaceMs,
                crossFaceMs = crossFaceMs,
                ghostSwapMs = ghostSwapMs,
                blendingMs = blendingMs,
                totalMs = totalMs,
                arcFaceProvider = rawEmbedding.executionProviderUsed,
                crossFaceProvider = convertedEmbedding.executionProviderUsed,
                ghostProvider = swapOutput.executionProviderUsed,
                sessionsClosedCleanly = true,
            )

            AppResult.Success(
                FaceSwapPipelineOutput(
                    blendedFullResBitmap = blended,
                    selectedTargetFace = chosenTargetFace,
                    executionProviderUsed = swapOutput.executionProviderUsed,
                    usedCpuFallback = swapOutput.usedCpuFallback ||
                        rawEmbedding.usedCpuFallback ||
                        convertedEmbedding.usedCpuFallback,
                    rawSwappedFace256 = rawSwapCopyForInspection,
                    telemetry = telemetry,
                ),
            )
        } catch (ce: CancellationException) {
            rawSwapCopyForInspection?.recycle()
            throw ce
        } catch (oom: OutOfMemoryError) {
            rawSwapCopyForInspection?.recycle()
            AppResult.Failure(SwapMeError.OutOfMemory(cause = oom))
        } catch (t: Throwable) {
            rawSwapCopyForInspection?.recycle()
            AppResult.Failure(
                SwapMeError.Unexpected(t.message ?: t::class.java.simpleName, cause = t),
            )
        } finally {
            // Hapus vektor embedding dari RAM segera (tanpa penyimpanan permanen!)
            rawEmbedding?.wipe()
            convertedEmbedding?.wipe()
            if (harmonizedFace !== swappedFace256) harmonizedFace?.recycle()
            swappedFace256?.recycle()
            sourceAligned112?.recycle()
            targetAligned256?.recycle()
        }
    }

    private suspend fun resolveLandmarks(
        bitmap: Bitmap,
        box: FaceBox,
        provider: ExecutionProvider,
    ): AppResult<FaceLandmarks> {
        val detailed = faceAlignmentEngine.detectDetailedLandmarks(bitmap, box, provider)
        if (detailed is AppResult.Success) {
            return AppResult.Success(detailed.data.fivePointLandmarks)
        }
        val yuNetFive = box.landmarks
        if (yuNetFive != null) return AppResult.Success(yuNetFive)
        return faceAlignmentEngine.detectLandmarks(bitmap, box, provider)
    }

    /**
     * Memastikan koordinat landmark selalu dalam ruang piksel gambar asli saat estimasi matriks affine.
     */
    internal fun toPixelLandmarks(lm: FaceLandmarks, width: Int, height: Int): FaceLandmarks {
        val alreadyNormalized = lm.asList().all { it.x in 0f..1.05f && it.y in 0f..1.05f }
        if (!alreadyNormalized) return lm
        val w = width.toFloat()
        val h = height.toFloat()
        return FaceLandmarks(
            leftEye = lm.leftEye.copy(x = lm.leftEye.x * w, y = lm.leftEye.y * h),
            rightEye = lm.rightEye.copy(x = lm.rightEye.x * w, y = lm.rightEye.y * h),
            noseTip = lm.noseTip.copy(x = lm.noseTip.x * w, y = lm.noseTip.y * h),
            mouthLeft = lm.mouthLeft.copy(x = lm.mouthLeft.x * w, y = lm.mouthLeft.y * h),
            mouthRight = lm.mouthRight.copy(x = lm.mouthRight.x * w, y = lm.mouthRight.y * h),
        )
    }
}
