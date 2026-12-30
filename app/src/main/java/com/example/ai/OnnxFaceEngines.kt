package com.example.ai

import ai.onnxruntime.NodeInfo
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import com.example.common.AppConstants
import com.example.common.AppResult
import com.example.common.SwapMeError
import com.example.domain.model.DetailedFaceLandmarks
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.FaceBox
import com.example.domain.model.FaceDetectionResult
import com.example.domain.model.FaceLandmarks
import com.example.imageprocessing.ImagePreprocessor
import com.example.imageprocessing.ImageTransformation
import java.nio.FloatBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/**
 * Helper inspeksi metadata tensor `OrtSession` (nama & shape aktual)
 * untuk memverifikasi kontrak input/output secara ketat sebelum inferensi.
 */
internal object OrtTensorInspector {
    fun extractShapes(nodeMap: Map<String, NodeInfo>): Map<String, List<Long>> {
        val result = LinkedHashMap<String, List<Long>>()
        for ((name, nodeInfo) in nodeMap) {
            val info = nodeInfo.info
            if (info is TensorInfo) {
                result[name] = info.shape.toList()
            } else {
                result[name] = emptyList()
            }
        }
        return result
    }

    fun extractDataTypes(nodeMap: Map<String, NodeInfo>): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for ((name, nodeInfo) in nodeMap) {
            val info = nodeInfo.info
            if (info is TensorInfo) {
                result[name] = info.type.name
            } else {
                result[name] = "UNKNOWN"
            }
        }
        return result
    }

    fun readFloatTensorFlat(value: Any?): FloatArray? {
        val tensor = value as? OnnxTensor ?: return null
        val buffer = tensor.floatBuffer ?: return null
        val dup = buffer.duplicate()
        dup.rewind()
        val out = FloatArray(dup.remaining())
        dup.get(out)
        return out
    }
}

/**
 * Implementasi produksi FaceDetectionEngine untuk model resmi OpenCV Zoo YuNet
 * (`face_detection_yunet_2023mar.onnx`, lisensi MIT) melalui ONNX Runtime lokal.
 *
 * - Jujur: mengembalikan MODEL_NOT_INSTALLED jika file model belum tersedia.
 * - Ketat: memvalidasi kontrak nama & shape input/output sebelum inferensi (MODEL_INCOMPATIBLE).
 * - Presisi: preprocessing BGR [0..255] NCHW letterbox dan decoding 12 output stride 8/16/32.
 * - Aman: mendukung pembatalan coroutine, CPU/XNNPACK baseline, dan NNAPI fallback.
 */
class OnnxFaceDetectionEngine(
    private val modelManager: ModelManager,
    private val sessionFactory: OrtSessionFactory,
    private val preprocessor: ImagePreprocessor,
) : FaceDetectionEngine {

    override suspend fun detectFaces(
        bitmap: Bitmap,
        roleLabel: String,
        preferredProvider: ExecutionProvider,
    ): AppResult<FaceDetectionResult> = detectFaces(
        bitmap = bitmap,
        roleLabel = roleLabel,
        preferredProvider = preferredProvider,
        confidenceThreshold = 0.60f,
        nmsThreshold = 0.30f,
    )

    override suspend fun detectFaces(
        bitmap: Bitmap,
        roleLabel: String,
        preferredProvider: ExecutionProvider,
        confidenceThreshold: Float,
        nmsThreshold: Float,
    ): AppResult<FaceDetectionResult> {
        coroutineContext.ensureActive()

        val modelValidation = modelManager.inspectAllModels().itemById(AppConstants.MODEL_ID_DETECTOR)
        if (modelValidation == null || modelValidation.status != com.example.domain.model.ModelStatus.MODEL_READY) {
            return when (modelValidation?.status) {
                com.example.domain.model.ModelStatus.MODEL_INVALID -> AppResult.Failure(
                    SwapMeError.ModelInvalid(AppConstants.MODEL_ID_DETECTOR, modelValidation.message),
                )
                com.example.domain.model.ModelStatus.MODEL_INCOMPATIBLE -> AppResult.Failure(
                    SwapMeError.ModelIncompatible(AppConstants.MODEL_ID_DETECTOR, modelValidation.message),
                )
                else -> AppResult.Failure(
                    SwapMeError.ModelNotInstalled(
                        missingModelIds = listOf(AppConstants.MODEL_ID_DETECTOR),
                        userMessage = "MODEL_NOT_INSTALLED: Pasang face_detection_yunet_2023mar.onnx (MIT) melalui Model Manager untuk mengaktifkan deteksi wajah otomatis pada $roleLabel.",
                    ),
                )
            }
        }

        val modelPath = modelValidation.installedPath
            ?: return AppResult.Failure(
                SwapMeError.ModelNotInstalled(listOf(AppConstants.MODEL_ID_DETECTOR)),
            )

        val spec = modelValidation.spec
        return try {
            val selection = sessionFactory.createSession(modelPath, preferredProvider)
            selection.session.use { session ->
                coroutineContext.ensureActive()

                val actualInputs = OrtTensorInspector.extractShapes(session.inputInfo)
                val actualOutputs = OrtTensorInspector.extractShapes(session.outputInfo)
                val contractCheck = modelManager.validateTensorContract(spec, actualInputs, actualOutputs)
                if (contractCheck is AppResult.Failure) return contractCheck

                val inputW = spec.inputWidth
                val inputH = spec.inputHeight
                val (nchwData, transform) = YuNetDecoder.preprocess(
                    bitmap = bitmap,
                    inputWidth = inputW,
                    inputHeight = inputH,
                )
                coroutineContext.ensureActive()

                val env = sessionFactory.getOrCreateEnvironment()
                val inputName = spec.inputTensorName
                val shape = longArrayOf(1, 3, inputH.toLong(), inputW.toLong())

                OnnxTensor.createTensor(env, FloatBuffer.wrap(nchwData), shape).use { inputTensor ->
                    session.run(mapOf(inputName to inputTensor)).use { outputs ->
                        coroutineContext.ensureActive()

                        val rawOutputs = HashMap<String, FloatArray>(YuNetDecoder.REQUIRED_OUTPUT_NAMES.size)
                        for (name in YuNetDecoder.REQUIRED_OUTPUT_NAMES) {
                            val optionalVal = outputs.get(name)
                            if (!optionalVal.isPresent) {
                                return AppResult.Failure(
                                    SwapMeError.ModelIncompatible(
                                        modelId = spec.id,
                                        reason = "Output tensor YuNet '$name' tidak ditemukan saat inferensi.",
                                    ),
                                )
                            }
                            val flat = OrtTensorInspector.readFloatTensorFlat(optionalVal.get())
                                ?: return AppResult.Failure(
                                    SwapMeError.ModelIncompatible(
                                        modelId = spec.id,
                                        reason = "Output tensor '$name' bukan float32 tensor yang valid.",
                                    ),
                                )
                            rawOutputs[name] = flat
                        }

                        val decoded = YuNetDecoder.decode(
                            outputs = rawOutputs,
                            transform = transform,
                            confidenceThreshold = confidenceThreshold,
                            nmsThreshold = nmsThreshold,
                        )
                        if (decoded is AppResult.Failure) return decoded

                        val faces = (decoded as AppResult.Success).data
                        AppResult.Success(
                            FaceDetectionResult(
                                faces = faces,
                                imageWidth = bitmap.width,
                                imageHeight = bitmap.height,
                                executionProviderUsed = selection.providerUsed,
                                usedCpuFallback = selection.usedCpuFallback,
                                confidenceThresholdUsed = confidenceThreshold,
                                modelArchitecture = YuNetDecoder.MODEL_ARCHITECTURE,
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
                    stage = "Deteksi Wajah (YuNet)",
                    detail = t.message ?: t::class.java.simpleName,
                    cause = t,
                ),
            )
        }
    }
}

/**
 * Implementasi FaceAlignmentEngine menggunakan 2DFAN4 (`2dfan4.onnx`) untuk ekstraksi 68 landmark
 * serta similarity affine transform (5 titik kanonik ArcFace) untuk alignment wajah.
 */
class OnnxFaceAlignmentEngine(
    private val modelManager: ModelManager,
    private val sessionFactory: OrtSessionFactory,
    private val transformation: ImageTransformation,
) : FaceAlignmentEngine {

    override suspend fun detectLandmarks(
        bitmap: Bitmap,
        faceBox: FaceBox,
        preferredProvider: ExecutionProvider,
    ): AppResult<FaceLandmarks> {
        val detailed = detectDetailedLandmarks(bitmap, faceBox, preferredProvider)
        if (detailed is AppResult.Success) {
            return AppResult.Success(detailed.data.fivePointLandmarks)
        }
        // Jika 2DFAN4 belum terpasang tetapi YuNet sudah menyediakan 5 titik asli, gunakan 5 titik YuNet
        val existingYuNet5 = faceBox.landmarks
        if (existingYuNet5 != null) return AppResult.Success(existingYuNet5)
        return detailed as AppResult.Failure
    }

    override suspend fun detectDetailedLandmarks(
        bitmap: Bitmap,
        faceBox: FaceBox,
        preferredProvider: ExecutionProvider,
    ): AppResult<DetailedFaceLandmarks> {
        coroutineContext.ensureActive()

        val modelValidation = modelManager.inspectAllModels().itemById(AppConstants.MODEL_ID_LANDMARKER)
        val isUsable = modelValidation?.status == com.example.domain.model.ModelStatus.MODEL_READY ||
            modelValidation?.status == com.example.domain.model.ModelStatus.ENGINE_READY ||
            modelValidation?.status == com.example.domain.model.ModelStatus.MODEL_DEPENDENCY_MISSING
        if (modelValidation == null || !isUsable) {
            return when (modelValidation?.status) {
                com.example.domain.model.ModelStatus.MODEL_INVALID -> AppResult.Failure(
                    SwapMeError.ModelInvalid(AppConstants.MODEL_ID_LANDMARKER, modelValidation.message),
                )
                com.example.domain.model.ModelStatus.MODEL_INCOMPATIBLE -> AppResult.Failure(
                    SwapMeError.ModelIncompatible(AppConstants.MODEL_ID_LANDMARKER, modelValidation.message),
                )
                else -> AppResult.Failure(
                    SwapMeError.ModelNotInstalled(
                        missingModelIds = listOf(AppConstants.MODEL_ID_LANDMARKER),
                        userMessage = "MODEL_NOT_INSTALLED: Pasang 2dfan4.onnx untuk ekstraksi 68 titik landmark wajah.",
                    ),
                )
            }
        }

        val modelPath = modelValidation.installedPath
            ?: return AppResult.Failure(SwapMeError.ModelNotInstalled(listOf(AppConstants.MODEL_ID_LANDMARKER)))
        val spec = modelValidation.spec

        return try {
            val selection = sessionFactory.createSession(modelPath, preferredProvider)
            selection.session.use { session ->
                coroutineContext.ensureActive()

                val actualInputs = OrtTensorInspector.extractShapes(session.inputInfo)
                val actualOutputs = OrtTensorInspector.extractShapes(session.outputInfo)
                // Izinkan nama node input/output ekspor 2DFAN4 yang umum selama shape tepat [1,3,256,256] -> [1,68,64,64]
                val inputEntry = actualInputs.entries.firstOrNull {
                    it.value.size == 4 &&
                        (it.value[1] == 3L) &&
                        (it.value[2] == Fan2D4Decoder.INPUT_HEIGHT.toLong()) &&
                        (it.value[3] == Fan2D4Decoder.INPUT_WIDTH.toLong())
                } ?: return AppResult.Failure(
                    SwapMeError.ModelIncompatible(
                        modelId = spec.id,
                        reason = "Shape input 2DFAN4 tidak sesuai. Diharapkan [1, 3, 256, 256], ditemukan $actualInputs.",
                    ),
                )

                val heatmapOutputEntry = actualOutputs.entries.firstOrNull {
                    it.value.size == 4 &&
                        it.value[1] == Fan2D4Decoder.NUM_LANDMARKS.toLong() &&
                        it.value[2] == Fan2D4Decoder.HEATMAP_SIZE.toLong() &&
                        it.value[3] == Fan2D4Decoder.HEATMAP_SIZE.toLong()
                } ?: return AppResult.Failure(
                    SwapMeError.ModelIncompatible(
                        modelId = spec.id,
                        reason = "Shape output heatmap 2DFAN4 tidak sesuai. Diharapkan [1, 68, 64, 64], ditemukan $actualOutputs.",
                    ),
                )

                val (nchw, cropTransform) = Fan2D4Decoder.preprocess(bitmap, faceBox)
                coroutineContext.ensureActive()

                val env = sessionFactory.getOrCreateEnvironment()
                val shape = longArrayOf(
                    1,
                    3,
                    Fan2D4Decoder.INPUT_HEIGHT.toLong(),
                    Fan2D4Decoder.INPUT_WIDTH.toLong(),
                )
                OnnxTensor.createTensor(env, FloatBuffer.wrap(nchw), shape).use { inputTensor ->
                    session.run(mapOf(inputEntry.key to inputTensor)).use { outputs ->
                        coroutineContext.ensureActive()
                        val outVal = outputs.get(heatmapOutputEntry.key)
                        if (!outVal.isPresent) {
                            return AppResult.Failure(
                                SwapMeError.ModelIncompatible(
                                    modelId = spec.id,
                                    reason = "Output heatmap '${heatmapOutputEntry.key}' tidak ditemukan saat inferensi.",
                                ),
                            )
                        }
                        val flat = OrtTensorInspector.readFloatTensorFlat(outVal.get())
                            ?: return AppResult.Failure(
                                SwapMeError.ModelIncompatible(
                                    modelId = spec.id,
                                    reason = "Output heatmap '${heatmapOutputEntry.key}' bukan tensor float32.",
                                ),
                            )
                        Fan2D4Decoder.decodeHeatmaps(flat, cropTransform)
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
                    stage = "Alignment Landmark (2DFAN4)",
                    detail = t.message ?: t::class.java.simpleName,
                    cause = t,
                ),
            )
        }
    }

    override suspend fun alignFace(
        bitmap: Bitmap,
        landmarks: FaceLandmarks,
        outputSize: Int,
    ): AppResult<AlignedFaceOutput> {
        return try {
            val aligned = transformation.alignFaceBitmap(bitmap, landmarks, outputSize)
            AppResult.Success(aligned)
        } catch (oom: OutOfMemoryError) {
            AppResult.Failure(SwapMeError.OutOfMemory(cause = oom))
        } catch (t: Throwable) {
            AppResult.Failure(
                SwapMeError.InferenceFailed(
                    stage = "Transformasi Alignment",
                    detail = t.message ?: t::class.java.simpleName,
                    cause = t,
                ),
            )
        }
    }
}

/**
 * Implementasi FaceSwapEngine berbasis ONNX Runtime lokal.
 * Menjamin tidak pernah membuat hasil swap palsu jika model belum tersedia.
 */
class OnnxFaceSwapEngine(
    private val modelManager: ModelManager,
    private val sessionFactory: OrtSessionFactory,
) : FaceSwapEngine {

    override suspend fun swapFace(
        sourceAligned: Bitmap,
        targetAligned: Bitmap,
        preferredProvider: ExecutionProvider,
    ): AppResult<FaceSwapOutput> {
        val modelPath = modelManager.getInstalledModelPath(AppConstants.MODEL_ID_SWAPPER)
            ?: return AppResult.Failure(
                SwapMeError.ModelNotInstalled(
                    missingModelIds = listOf(AppConstants.MODEL_ID_SWAPPER),
                    userMessage = "MODEL_NOT_INSTALLED: Pasang face_swapper.onnx berlisensi sah untuk menjalankan pertukaran wajah lokal.",
                ),
            )

        return try {
            val selection = sessionFactory.createSession(modelPath, preferredProvider)
            selection.session.use {
                AppResult.Failure(
                    SwapMeError.InferenceFailed(
                        stage = "Face Swap",
                        detail = "Sesi ONNX Runtime aktif (${selection.providerUsed.label}), namun skema input/output tensor khusus model face_swapper.onnx belum diikat pada Tahap 2A. Tidak ada simulasi palsu yang dihasilkan.",
                    ),
                )
            }
        } catch (oom: OutOfMemoryError) {
            AppResult.Failure(SwapMeError.OutOfMemory(cause = oom))
        } catch (t: Throwable) {
            AppResult.Failure(
                SwapMeError.InferenceFailed(
                    stage = "Face Swap",
                    detail = t.message ?: t::class.java.simpleName,
                    cause = t,
                ),
            )
        }
    }
}

/**
 * Implementasi FaceRestorationEngine opsional berbasis ONNX Runtime lokal.
 */
class OnnxFaceRestorationEngine(
    private val modelManager: ModelManager,
    private val sessionFactory: OrtSessionFactory,
) : FaceRestorationEngine {

    override suspend fun restoreFace(
        swappedFaceBitmap: Bitmap,
        preferredProvider: ExecutionProvider,
    ): AppResult<FaceRestorationOutput> {
        val modelPath = modelManager.getInstalledModelPath(AppConstants.MODEL_ID_RESTORER)
            ?: return AppResult.Success(
                FaceRestorationOutput(
                    restoredBitmap = swappedFaceBitmap,
                    applied = false,
                    executionProviderUsed = ExecutionProvider.CPU_XNNPACK,
                    usedCpuFallback = false,
                ),
            )

        return try {
            val selection = sessionFactory.createSession(modelPath, preferredProvider)
            selection.session.use {
                AppResult.Success(
                    FaceRestorationOutput(
                        restoredBitmap = swappedFaceBitmap,
                        applied = false,
                        executionProviderUsed = selection.providerUsed,
                        usedCpuFallback = selection.usedCpuFallback,
                    ),
                )
            }
        } catch (t: Throwable) {
            AppResult.Failure(
                SwapMeError.InferenceFailed(
                    stage = "Face Restoration",
                    detail = t.message ?: t::class.java.simpleName,
                    cause = t,
                ),
            )
        }
    }
}
