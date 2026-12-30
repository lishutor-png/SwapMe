package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AlignedFaceOutput
import com.example.ai.ArcFaceEmbeddingEngine
import com.example.ai.CrossFaceEmbeddingConverter
import com.example.ai.EmbeddingExtractionResult
import com.example.ai.FaceAlignmentEngine
import com.example.ai.FaceDetectionEngine
import com.example.ai.FaceSwapPipeline
import com.example.ai.GhostFaceSwapEngine
import com.example.ai.GhostModelAdapter
import com.example.ai.ModelManager
import com.example.ai.OrtSessionFactory
import com.example.ai.TensorProbeResult
import com.example.common.AppConstants
import com.example.common.AppResult
import com.example.common.SwapMeError
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.FaceBox
import com.example.domain.model.FaceDetectionResult
import com.example.domain.model.FaceLandmarks
import com.example.domain.model.InferenceSettings
import com.example.domain.model.ModelLocation
import com.example.domain.model.ModelRole
import com.example.domain.model.ModelSpec
import com.example.domain.model.ModelStatus
import com.example.domain.model.ModelSuiteStatus
import com.example.domain.model.ModelValidationResult
import com.example.domain.model.Point2D
import com.example.domain.model.TensorContract
import com.example.imageprocessing.FaceBlender
import com.example.imageprocessing.ImageTransformation
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Pengujian UNIT & PIPELINE untuk SwapMe Stage 2B (GHOST 3 256 + CrossFace GHOST + ArcFace).
 *
 * CATATAN KEJUJURAN:
 * - Pengujian ini memvalidasi manifest v4, dependency graph, SHA-256, kontrak tensor,
 *   normalisasi/decoding `GhostModelAdapter`, template alignment FaceFusion, orkestrasi
 *   `FaceSwapPipeline`, pembersihan embedding di RAM, cancellation, OOM, dan CPU fallback.
 * - Pengujian ini menggunakan fake engine terisolasi (BUKAN bobot `.onnx` nyata 856 MB)
 *   sehingga TIDAK membuktikan kualitas visual face swap pada perangkat fisik.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage2BGhostPipelineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun testManifestJson(
        minSizeBytes: Long = 16L,
        expectedGhostSha256: String? = null,
    ): String {
        val shaJson = if (expectedGhostSha256 != null) "\"$expectedGhostSha256\"" else "null"
        return """
        {
          "manifestVersion": 4,
          "updatedAt": "2026-12-30",
          "minSupportedAppVersion": "1.0",
          "notes": "Test GHOST stack",
          "models": [
            {
              "id": "face_detector",
              "role": "DETECTION",
              "displayName": "YuNet",
              "fileName": "face_detection_yunet_2023mar.onnx",
              "required": true,
              "minSizeBytes": $minSizeBytes,
              "inputTensorName": "input",
              "inputShape": [1, 3, 640, 640],
              "additionalInputs": [],
              "expectedOutputs": [],
              "dependencies": [],
              "inputWidth": 640,
              "inputHeight": 640,
              "licenseRequirement": "MIT",
              "description": "test"
            },
            {
              "id": "face_landmarker",
              "role": "ALIGNMENT",
              "displayName": "2DFAN4",
              "fileName": "2dfan4.onnx",
              "required": true,
              "minSizeBytes": $minSizeBytes,
              "inputTensorName": "input",
              "inputShape": [1, 3, 256, 256],
              "additionalInputs": [],
              "expectedOutputs": [],
              "dependencies": ["face_detector"],
              "inputWidth": 256,
              "inputHeight": 256,
              "licenseRequirement": "BSD-2-Clause",
              "description": "test"
            },
            {
              "id": "face_recognizer",
              "role": "RECOGNITION",
              "displayName": "ArcFace",
              "fileName": "arcface_w600k_r50.onnx",
              "required": true,
              "minSizeBytes": $minSizeBytes,
              "inputTensorName": "input.1",
              "inputShape": [1, 3, 112, 112],
              "additionalInputs": [],
              "expectedOutputs": [{ "name": "683", "shape": [1, 512], "dataType": "FLOAT" }],
              "dependencies": ["face_detector", "face_landmarker"],
              "inputWidth": 112,
              "inputHeight": 112,
              "licenseRequirement": "Non-Commercial",
              "description": "test"
            },
            {
              "id": "embedding_converter",
              "role": "EMBEDDING_CONVERTER",
              "displayName": "CrossFace GHOST",
              "fileName": "crossface_ghost.onnx",
              "required": true,
              "minSizeBytes": $minSizeBytes,
              "inputTensorName": "input",
              "inputShape": [1, 512],
              "additionalInputs": [],
              "expectedOutputs": [{ "name": "output", "shape": [1, 512], "dataType": "FLOAT" }],
              "dependencies": ["face_recognizer"],
              "inputWidth": 512,
              "inputHeight": 1,
              "licenseRequirement": "OpenRAIL-M",
              "description": "test"
            },
            {
              "id": "face_swapper",
              "role": "SWAP",
              "displayName": "GHOST 3 256",
              "fileName": "ghost_3_256.onnx",
              "required": true,
              "minSizeBytes": $minSizeBytes,
              "expectedSha256": $shaJson,
              "inputTensorName": "target",
              "inputShape": [1, 3, 256, 256],
              "additionalInputs": [{ "name": "source", "shape": [1, 512], "dataType": "FLOAT" }],
              "expectedOutputs": [{ "name": "output", "shape": [1, 3, 256, 256], "dataType": "FLOAT" }],
              "dependencies": ["face_detector", "face_landmarker", "face_recognizer", "embedding_converter"],
              "inputWidth": 256,
              "inputHeight": 256,
              "licenseRequirement": "Apache-2.0",
              "description": "test"
            }
          ]
        }
        """.trimIndent()
    }

    private fun writeDummyFile(dir: File, fileName: String, content: ByteArray = ByteArray(64) { 1 }): File {
        return File(dir, fileName).apply { writeBytes(content) }
    }

    private fun sampleLandmarks(offsetX: Float = 0f): FaceLandmarks = FaceLandmarks(
        leftEye = Point2D(0.35f + offsetX, 0.35f),
        rightEye = Point2D(0.65f + offsetX, 0.35f),
        noseTip = Point2D(0.50f + offsetX, 0.50f),
        mouthLeft = Point2D(0.38f + offsetX, 0.70f),
        mouthRight = Point2D(0.62f + offsetX, 0.70f),
    )

    private fun sampleFace(id: Int, left: Float = 0.2f, right: Float = 0.8f): FaceBox = FaceBox(
        id = id,
        left = left,
        top = 0.15f,
        right = right,
        bottom = 0.85f,
        confidence = 0.94f,
        landmarks = sampleLandmarks(),
    )

    private fun buildPipeline(
        sourceFaces: List<FaceBox> = listOf(sampleFace(0)),
        targetFaces: List<FaceBox> = listOf(sampleFace(0)),
        onArcFace: () -> AppResult<EmbeddingExtractionResult> = {
            AppResult.Success(
                EmbeddingExtractionResult(
                    embedding = FloatArray(512) { 0.05f },
                    executionProviderUsed = ExecutionProvider.CPU_XNNPACK,
                    usedCpuFallback = false,
                ),
            )
        },
        onCrossFace: (FloatArray) -> AppResult<EmbeddingExtractionResult> = {
            AppResult.Success(
                EmbeddingExtractionResult(
                    embedding = FloatArray(512) { 0.04f },
                    executionProviderUsed = ExecutionProvider.CPU_XNNPACK,
                    usedCpuFallback = false,
                ),
            )
        },
        onGhostSwap: (FloatArray, Bitmap) -> AppResult<com.example.ai.FaceSwapOutput> = { _, target256 ->
            val out = Bitmap.createBitmap(target256.width, target256.height, Bitmap.Config.ARGB_8888)
            out.setPixel(10, 10, Color.rgb(180, 120, 90))
            AppResult.Success(
                com.example.ai.FaceSwapOutput(
                    swappedFaceBitmap = out,
                    executionProviderUsed = ExecutionProvider.CPU_XNNPACK,
                    usedCpuFallback = false,
                ),
            )
        },
    ): FaceSwapPipeline {
        val detector = object : FaceDetectionEngine {
            override suspend fun detectFaces(
                bitmap: Bitmap,
                roleLabel: String,
                preferredProvider: ExecutionProvider,
            ): AppResult<FaceDetectionResult> {
                val faces = if (roleLabel.contains("Source", ignoreCase = true)) sourceFaces else targetFaces
                return AppResult.Success(FaceDetectionResult(faces, bitmap.width, bitmap.height, preferredProvider))
            }
        }
        val aligner = object : FaceAlignmentEngine {
            override suspend fun detectLandmarks(
                bitmap: Bitmap,
                faceBox: FaceBox,
                preferredProvider: ExecutionProvider,
            ): AppResult<FaceLandmarks> = AppResult.Success(faceBox.landmarks ?: sampleLandmarks())

            override suspend fun alignFace(
                bitmap: Bitmap,
                landmarks: FaceLandmarks,
                outputSize: Int,
            ): AppResult<AlignedFaceOutput> =
                AppResult.Success(ImageTransformation().alignFaceBitmap(bitmap, landmarks, outputSize))
        }
        val arcFace = object : ArcFaceEmbeddingEngine {
            override suspend fun extractEmbedding(
                sourceAligned112: Bitmap,
                preferredProvider: ExecutionProvider,
            ): AppResult<EmbeddingExtractionResult> = onArcFace()
        }
        val crossFace = object : CrossFaceEmbeddingConverter {
            override suspend fun convertEmbedding(
                arcFaceEmbedding: FloatArray,
                preferredProvider: ExecutionProvider,
            ): AppResult<EmbeddingExtractionResult> = onCrossFace(arcFaceEmbedding)
        }
        val manager = ModelManager(tempFolder.newFolder("unused_${System.nanoTime()}"), { testManifestJson() })
        val controlledGhost = object : GhostFaceSwapEngine(manager, OrtSessionFactory()) {
            override suspend fun swapWithConvertedEmbedding(
                convertedSourceEmbedding: FloatArray,
                targetAligned256: Bitmap,
                preferredProvider: ExecutionProvider,
            ): AppResult<com.example.ai.FaceSwapOutput> = onGhostSwap(convertedSourceEmbedding, targetAligned256)
        }
        return FaceSwapPipeline(
            faceDetectionEngine = detector,
            faceAlignmentEngine = aligner,
            arcFaceEmbeddingEngine = arcFace,
            crossFaceConverter = crossFace,
            ghostFaceSwapEngine = controlledGhost,
            imageTransformation = ImageTransformation(),
            faceBlender = FaceBlender(),
        )
    }

    @Test
    fun manifestV4_parsesAllFiveGhostStackModelsDependenciesHashesAndLicenses() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manifestJson = context.assets.open(AppConstants.MODEL_MANIFEST_ASSET_PATH)
            .bufferedReader()
            .use { it.readText() }
        val manager = ModelManager(tempFolder.newFolder("m_v4"), { manifestJson })
        val status = manager.inspectAllModels()

        assertEquals(4, status.manifestVersion)
        assertEquals(ModelStatus.MODEL_NOT_INSTALLED, status.overallStatus)

        val detector = status.itemById(AppConstants.MODEL_ID_DETECTOR)!!.spec
        assertEquals(ModelRole.DETECTION, detector.role)
        assertEquals("8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4", detector.expectedSha256)
        assertTrue(detector.licenseRequirement.contains("MIT"))

        val landmarker = status.itemById(AppConstants.MODEL_ID_LANDMARKER)!!.spec
        assertEquals(ModelRole.ALIGNMENT, landmarker.role)
        assertNull(landmarker.expectedSha256)
        assertEquals(listOf("face_detector"), landmarker.dependencies)

        val recognizer = status.itemById(AppConstants.MODEL_ID_RECOGNIZER)!!.spec
        assertEquals(ModelRole.RECOGNITION, recognizer.role)
        assertEquals("arcface_w600k_r50.onnx", recognizer.fileName)
        assertEquals("f1f79dc3b0b79a69f94799af1fffebff09fbd78fd96a275fd8f0cbbea23270d1", recognizer.expectedSha256)
        assertTrue(recognizer.licenseRequirement.contains("Non-Commercial"))
        assertEquals(listOf(1L, 3L, 112L, 112L), recognizer.inputShape)
        assertEquals(listOf(1L, 512L), recognizer.expectedOutputs.single().shape)

        val converter = status.itemById(AppConstants.MODEL_ID_EMBEDDING_CONVERTER)!!.spec
        assertEquals(ModelRole.EMBEDDING_CONVERTER, converter.role)
        assertEquals("crossface_ghost.onnx", converter.fileName)
        assertNull(converter.expectedSha256)
        assertTrue(converter.licenseRequirement.contains("OpenRAIL-M"))
        assertEquals(listOf("face_recognizer"), converter.dependencies)

        val swapper = status.itemById(AppConstants.MODEL_ID_SWAPPER)!!.spec
        assertEquals(ModelRole.SWAP, swapper.role)
        assertEquals("ghost_3_256.onnx", swapper.fileName)
        assertEquals("308d87f565e881b8872a5cbe711f97faeda6643e5d2b95ef757cc92a58662abd", swapper.expectedSha256)
        assertTrue(swapper.licenseRequirement.contains("Apache-2.0"))
        assertEquals("target", swapper.inputTensorName)
        assertEquals(listOf(1L, 3L, 256L, 256L), swapper.inputShape)
        assertEquals("source", swapper.additionalInputs.single().name)
        assertEquals(listOf(1L, 512L), swapper.additionalInputs.single().shape)
        assertEquals(
            listOf("face_detector", "face_landmarker", "face_recognizer", "embedding_converter"),
            swapper.dependencies,
        )

        val restorer = status.itemById(AppConstants.MODEL_ID_RESTORER)!!.spec
        assertFalse(restorer.required)
    }

    @Test
    fun completeDependencyStack_reportsEngineReady() {
        val dir = tempFolder.newFolder("all_models")
        listOf(
            "face_detection_yunet_2023mar.onnx",
            "2dfan4.onnx",
            "arcface_w600k_r50.onnx",
            "crossface_ghost.onnx",
            "ghost_3_256.onnx",
        ).forEach { writeDummyFile(dir, it) }

        val manager = ModelManager(dir, { testManifestJson() })
        val suite = manager.inspectAllModels()

        assertTrue(suite.engineReady)
        assertTrue(suite.requiredModelsReady)
        assertEquals(ModelStatus.ENGINE_READY, suite.overallStatus)
        assertEquals(ModelStatus.ENGINE_READY, suite.itemById(AppConstants.MODEL_ID_SWAPPER)?.status)
        assertEquals(ModelStatus.MODEL_READY, suite.itemById(AppConstants.MODEL_ID_DETECTOR)?.status)
    }

    @Test
    fun missingSingleDependency_reportsModelDependencyMissingInManagerAndPipeline() {
        val dir = tempFolder.newFolder("missing_crossface")
        // Pasang semua kecuali crossface_ghost.onnx
        listOf(
            "face_detection_yunet_2023mar.onnx",
            "2dfan4.onnx",
            "arcface_w600k_r50.onnx",
            "ghost_3_256.onnx",
        ).forEach { writeDummyFile(dir, it) }

        val manager = ModelManager(dir, { testManifestJson() })
        val suite = manager.inspectAllModels()
        val swapper = suite.itemById(AppConstants.MODEL_ID_SWAPPER)!!

        assertEquals(ModelStatus.MODEL_DEPENDENCY_MISSING, swapper.status)
        assertEquals(listOf(AppConstants.MODEL_ID_EMBEDDING_CONVERTER), swapper.missingDependencies)
        assertEquals(ModelStatus.MODEL_DEPENDENCY_MISSING, suite.overallStatus)
        assertFalse(suite.engineReady)

        val pipeline = buildPipeline()
        val depCheck = pipeline.validateDependencies(suite)
        assertTrue(depCheck is AppResult.Failure)
        assertEquals("MODEL_DEPENDENCY_MISSING", (depCheck as AppResult.Failure).error.code)
    }

    @Test
    fun sha256Mismatch_returnsModelInvalid() {
        val dir = tempFolder.newFolder("bad_sha")
        writeDummyFile(dir, "ghost_3_256.onnx", ByteArray(64) { 42 })
        val manager = ModelManager(
            modelsDirectory = dir,
            manifestProvider = {
                testManifestJson(
                    expectedGhostSha256 = "308d87f565e881b8872a5cbe711f97faeda6643e5d2b95ef757cc92a58662abd",
                )
            },
        )
        val suite = manager.inspectAllModels()
        val swapper = suite.itemById(AppConstants.MODEL_ID_SWAPPER)!!
        assertEquals(ModelStatus.MODEL_INVALID, swapper.status)
        assertEquals(ModelStatus.MODEL_INVALID, suite.overallStatus)
        assertTrue(swapper.message.contains("SHA-256"))
    }

    @Test
    fun tensorMismatch_additionalInputAndGhostOutput_returnsModelIncompatible() {
        val manager = ModelManager(tempFolder.newFolder("tensor_chk"), { testManifestJson() })
        val swapSpec = manager.loadManifest().let { (it as AppResult.Success).data.models.last() }

        // Input tambahan `source` hilang
        val missingSource = manager.validateTensorContract(
            spec = swapSpec,
            actualInputs = mapOf("target" to listOf(1L, 3L, 256L, 256L)),
            actualOutputs = mapOf("output" to listOf(1L, 3L, 256L, 256L)),
        )
        assertTrue(missingSource is AppResult.Failure)
        assertEquals("MODEL_INCOMPATIBLE", (missingSource as AppResult.Failure).error.code)

        // Shape `source` salah ([1, 256] bukan [1, 512])
        val wrongSourceShape = manager.validateTensorContract(
            spec = swapSpec,
            actualInputs = mapOf(
                "target" to listOf(1L, 3L, 256L, 256L),
                "source" to listOf(1L, 256L),
            ),
            actualOutputs = mapOf("output" to listOf(1L, 3L, 256L, 256L)),
        )
        assertTrue(wrongSourceShape is AppResult.Failure)
        assertEquals("MODEL_INCOMPATIBLE", (wrongSourceShape as AppResult.Failure).error.code)

        // Output GHOST bukan [1, 3, 256, 256]
        val badOut = GhostModelAdapter.decodeGhostOutputToArgbPixels(FloatArray(3 * 128 * 128))
        assertTrue(badOut is AppResult.Failure)
        assertEquals("MODEL_INCOMPATIBLE", (badOut as AppResult.Failure).error.code)
    }

    @Test
    fun ghostModelAdapter_rgbNchwNormalization_embeddingL2_andOutputRangeValidation() {
        // 1. RGB NCHW normalisasi mean=[0.5,0.5,0.5], std=[0.5,0.5,0.5]
        val src = IntArray(4 * 4) { Color.rgb(255, 128, 0) }
        val nchw = GhostModelAdapter.packRgbNchwNormalized(
            srcPixels = src,
            srcWidth = 4,
            srcHeight = 4,
            targetSize = 4,
            mean = GhostModelAdapter.GHOST_MEAN,
            std = GhostModelAdapter.GHOST_STD,
        )
        val plane = 16
        assertEquals(1.0f, nchw[0], 0.01f)
        assertEquals((128f / 255f - 0.5f) / 0.5f, nchw[plane], 0.01f)
        assertEquals(-1.0f, nchw[2 * plane], 0.01f)

        // 2. Normalisasi L2 embedding 512-dim
        val raw = FloatArray(512) { 3f }
        val normRes = GhostModelAdapter.validateAndNormalizeEmbedding(raw, AppConstants.MODEL_ID_RECOGNIZER)
        assertTrue(normRes is AppResult.Success)
        val normalized = (normRes as AppResult.Success).data
        val l2 = sqrt(normalized.sumOf { (it * it).toDouble() })
        assertEquals(1.0, l2, 1e-4)

        // Tolak dimensi salah, NaN, dan vektor nol
        assertEquals(
            "MODEL_INCOMPATIBLE",
            (GhostModelAdapter.validateAndNormalizeEmbedding(FloatArray(128), "x") as AppResult.Failure).error.code,
        )
        val nanArr = FloatArray(512) { 1f }.also { it[10] = Float.NaN }
        assertTrue(GhostModelAdapter.validateAndNormalizeEmbedding(nanArr, "x") is AppResult.Failure)
        assertTrue(GhostModelAdapter.validateAndNormalizeEmbedding(FloatArray(512), "x") is AppResult.Failure)

        // 3. Decode output GHOST valid, clamp [0..255], tolak NaN & all-black
        val validTensor = FloatArray(GhostModelAdapter.GHOST_OUTPUT_ELEMENTS) { 0.2f }
        // Uji clamp di luar [-1, 1]
        validTensor[0] = 2.0f
        validTensor[GhostModelAdapter.GHOST_INPUT_SIZE * GhostModelAdapter.GHOST_INPUT_SIZE] = -2.0f
        val decoded = GhostModelAdapter.decodeGhostOutputToArgbPixels(validTensor)
        assertTrue(decoded is AppResult.Success)
        val pixels = (decoded as AppResult.Success).data
        assertEquals(256 * 256, pixels.size)
        assertEquals(255, Color.red(pixels[0]))
        assertEquals(0, Color.green(pixels[0]))
        assertEquals(255, Color.alpha(pixels[0]))

        val allBlack = FloatArray(GhostModelAdapter.GHOST_OUTPUT_ELEMENTS) { -1.0f }
        assertTrue(GhostModelAdapter.decodeGhostOutputToArgbPixels(allBlack) is AppResult.Failure)

        val withNan = FloatArray(GhostModelAdapter.GHOST_OUTPUT_ELEMENTS) { 0.1f }.also { it[5] = Float.POSITIVE_INFINITY }
        assertTrue(GhostModelAdapter.decodeGhostOutputToArgbPixels(withNan) is AppResult.Failure)
    }

    @Test
    fun alignmentTemplates_arcfaceV1AndV2_matchOfficialFaceFusionCoordinates() {
        val transform = ImageTransformation()
        val v1 = transform.canonicalLandmarks(256, ImageTransformation.AlignmentTemplate.ARCFACE_112_V1)
        val v2 = transform.canonicalLandmarks(112, ImageTransformation.AlignmentTemplate.ARCFACE_112_V2)

        assertEquals(0.35473214f * 256f, v1[0].x, 0.01f)
        assertEquals(0.64526786f * 256f, v1[1].x, 0.01f)
        assertEquals(0.34191607f * 112f, v2[0].x, 0.01f)
        assertEquals(0.65653393f * 112f, v2[1].x, 0.01f)
        assertTrue(abs(AppConstants.ARCFACE_112_V1_TEMPLATE[0].first - AppConstants.ARCFACE_112_V2_TEMPLATE[0].first) > 0.01f)
    }

    @Test
    fun ghostFaceSwapEngine_directBitmapSwap_rejectsWithoutCrossFaceEmbedding() = runTest {
        val missingDir = tempFolder.newFolder("ghost_missing")
        val missingMgr = ModelManager(missingDir, { testManifestJson() })
        val missingEngine = GhostFaceSwapEngine(missingMgr, OrtSessionFactory())
        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val resMissing = missingEngine.swapFace(bmp, bmp, ExecutionProvider.CPU_XNNPACK)
        assertTrue(resMissing is AppResult.Failure)
        assertEquals("MODEL_NOT_INSTALLED", (resMissing as AppResult.Failure).error.code)

        val readyDir = tempFolder.newFolder("ghost_ready")
        listOf(
            "face_detection_yunet_2023mar.onnx",
            "2dfan4.onnx",
            "arcface_w600k_r50.onnx",
            "crossface_ghost.onnx",
            "ghost_3_256.onnx",
        ).forEach { writeDummyFile(readyDir, it) }
        val readyMgr = ModelManager(readyDir, { testManifestJson() })
        val readyEngine = GhostFaceSwapEngine(readyMgr, OrtSessionFactory())
        val resReady = readyEngine.swapFace(bmp, bmp, ExecutionProvider.CPU_XNNPACK)
        assertTrue(resReady is AppResult.Failure)
        assertEquals("MODEL_DEPENDENCY_MISSING", (resReady as AppResult.Failure).error.code)
        bmp.recycle()
    }

    @Test
    fun pipeline_happyPath_preservesResolution_wipesEmbeddings_andPropagatesCpuFallback() = runTest {
        val rawArr = FloatArray(512) { 0.05f }
        val convArr = FloatArray(512) { 0.04f }
        val pipeline = buildPipeline(
            onArcFace = {
                AppResult.Success(
                    EmbeddingExtractionResult(
                        embedding = rawArr,
                        executionProviderUsed = ExecutionProvider.CPU_XNNPACK,
                        usedCpuFallback = true,
                    ),
                )
            },
            onCrossFace = {
                AppResult.Success(
                    EmbeddingExtractionResult(
                        embedding = convArr,
                        executionProviderUsed = ExecutionProvider.CPU_XNNPACK,
                        usedCpuFallback = false,
                    ),
                )
            },
        )
        val src = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        val tgt = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
        tgt.setPixel(0, 0, Color.rgb(12, 34, 56))

        val res = pipeline.run(
            sourceBitmap = src,
            targetBitmap = tgt,
            selectedTargetFaceId = null,
            settings = InferenceSettings(executionProvider = ExecutionProvider.NNAPI_WITH_CPU_FALLBACK),
        )
        assertTrue(res is AppResult.Success)
        val out = (res as AppResult.Success).data
        assertEquals(320, out.blendedFullResBitmap.width)
        assertEquals(240, out.blendedFullResBitmap.height)
        assertTrue(out.usedCpuFallback)
        // Verifikasi kedua array embedding dihapus dari RAM segera setelah selesai
        assertTrue(rawArr.all { it == 0f })
        assertTrue(convArr.all { it == 0f })
        // Verifikasi piksel sudut di luar mask wajah tidak berubah
        assertEquals(Color.rgb(12, 34, 56), out.blendedFullResBitmap.getPixel(0, 0))
        out.blendedFullResBitmap.recycle()
        src.recycle()
        tgt.recycle()
    }

    @Test
    fun pipeline_sourceFaceMissing_returnsFaceNotFound() = runTest {
        val pipeline = buildPipeline(sourceFaces = emptyList())
        val src = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val tgt = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val res = pipeline.run(src, tgt, null, InferenceSettings())
        assertTrue(res is AppResult.Failure)
        assertEquals("FACE_NOT_FOUND", (res as AppResult.Failure).error.code)
        src.recycle()
        tgt.recycle()
    }

    @Test
    fun pipeline_targetFaceMissing_returnsFaceNotFound() = runTest {
        val pipeline = buildPipeline(targetFaces = emptyList())
        val src = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val tgt = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val res = pipeline.run(src, tgt, null, InferenceSettings())
        assertTrue(res is AppResult.Failure)
        assertEquals("FACE_NOT_FOUND", (res as AppResult.Failure).error.code)
        src.recycle()
        tgt.recycle()
    }

    @Test
    fun pipeline_multipleFaces_requiresSelection_andPicksSelectedTargetFace() = runTest {
        val face0 = sampleFace(id = 0, left = 0.05f, right = 0.45f)
        val face1 = sampleFace(id = 1, left = 0.55f, right = 0.95f)
        val pipeline = buildPipeline(targetFaces = listOf(face0, face1))
        val src = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        val tgt = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)

        val unchosen = pipeline.run(src, tgt, selectedTargetFaceId = null, settings = InferenceSettings())
        assertTrue(unchosen is AppResult.Failure)
        assertEquals("MULTIPLE_FACES_REQUIRE_SELECTION", (unchosen as AppResult.Failure).error.code)

        val chosen = pipeline.run(src, tgt, selectedTargetFaceId = 1, settings = InferenceSettings())
        assertTrue(chosen is AppResult.Success)
        val out = (chosen as AppResult.Success).data
        assertEquals(1, out.selectedTargetFace.id)
        out.blendedFullResBitmap.recycle()
        src.recycle()
        tgt.recycle()
    }

    @Test
    fun pipeline_cancellation_propagatesAndWipesEmbeddings() = runTest {
        val rawArr = FloatArray(512) { 0.25f }
        val pipeline = buildPipeline(
            onArcFace = {
                AppResult.Success(
                    EmbeddingExtractionResult(rawArr, ExecutionProvider.CPU_XNNPACK, false),
                )
            },
            onCrossFace = { throw CancellationException("Cancelled mid-pipeline") },
        )
        val src = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val tgt = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)

        var cancelled = false
        try {
            pipeline.run(src, tgt, null, InferenceSettings())
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
        assertTrue(rawArr.all { it == 0f })
        src.recycle()
        tgt.recycle()
    }

    @Test
    fun pipeline_outOfMemory_returnsOutOfMemoryErrorAndWipesEmbeddings() = runTest {
        val rawArr = FloatArray(512) { 0.1f }
        val convArr = FloatArray(512) { 0.2f }
        val pipeline = buildPipeline(
            onArcFace = {
                AppResult.Success(
                    EmbeddingExtractionResult(rawArr, ExecutionProvider.CPU_XNNPACK, false),
                )
            },
            onCrossFace = {
                AppResult.Success(
                    EmbeddingExtractionResult(convArr, ExecutionProvider.CPU_XNNPACK, false),
                )
            },
            onGhostSwap = { _, _ -> throw OutOfMemoryError("Simulated 856MB OOM") },
        )
        val src = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val tgt = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)

        val res = pipeline.run(src, tgt, null, InferenceSettings())
        assertTrue(res is AppResult.Failure)
        assertEquals("OUT_OF_MEMORY", (res as AppResult.Failure).error.code)
        assertTrue(rawArr.all { it == 0f })
        assertTrue(convArr.all { it == 0f })
        src.recycle()
        tgt.recycle()
    }
}
