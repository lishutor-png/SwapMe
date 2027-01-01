package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AlignedFaceOutput
import com.example.ai.FaceAlignmentEngine
import com.example.ai.FaceDetectionEngine
import com.example.ai.FaceRestorationEngine
import com.example.ai.FaceRestorationOutput
import com.example.ai.FaceSwapEngine
import com.example.ai.FaceSwapOutput
import com.example.ai.Fan2D4Decoder
import com.example.ai.FanCropTransform
import com.example.ai.ModelManager
import com.example.ai.OnnxOpsetInspector
import com.example.ai.TensorProbeResult
import com.example.ai.YuNetDecoder
import com.example.ai.YuNetLetterboxTransform
import com.example.common.AppConstants
import com.example.common.AppResult
import com.example.common.DispatcherProvider
import com.example.common.SwapMeError
import com.example.data.DefaultSwapRepository
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.FaceBox
import com.example.domain.model.FaceDetectionResult
import com.example.domain.model.FaceLandmarks
import com.example.domain.model.LastResultItem
import com.example.domain.model.InferenceSettings
import com.example.domain.model.ModelLocation
import com.example.domain.model.ModelRole
import com.example.domain.model.ModelSpec
import com.example.domain.model.ModelStatus
import com.example.domain.model.ModelSuiteStatus
import com.example.domain.model.ModelValidationResult
import com.example.domain.model.SwapRequest
import com.example.domain.model.TensorContract
import com.example.domain.repository.LastResultRepository
import com.example.domain.repository.ModelRepository
import com.example.domain.repository.SwapPipelineEvent
import com.example.imageprocessing.FaceBlender
import com.example.imageprocessing.ImagePreprocessor
import com.example.imageprocessing.TempFileManager
import com.example.storage.LocalFileStorage
import com.example.storage.MediaStoreGallerySaver
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.ln
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage2ADetectionAndAlignmentTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatchers = object : DispatcherProvider {
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
    }

    private fun emptyYuNetOutputs(
        inputW: Int = YuNetDecoder.INPUT_WIDTH,
        inputH: Int = YuNetDecoder.INPUT_HEIGHT,
    ): MutableMap<String, FloatArray> {
        val map = LinkedHashMap<String, FloatArray>()
        for (stride in YuNetDecoder.STRIDES) {
            val count = (inputW / stride) * (inputH / stride)
            map["cls_$stride"] = FloatArray(count)
            map["obj_$stride"] = FloatArray(count)
            map["bbox_$stride"] = FloatArray(count * 4)
            map["kps_$stride"] = FloatArray(count * 10)
        }
        return map
    }

    private fun putYuNetAnchor(
        outputs: MutableMap<String, FloatArray>,
        stride: Int,
        row: Int,
        col: Int,
        clsScore: Float,
        objScore: Float,
        boxW: Float,
        boxH: Float,
        rightEyeDxDy: Pair<Float, Float> = -1f to -1f,
        leftEyeDxDy: Pair<Float, Float> = 1f to -1f,
        noseDxDy: Pair<Float, Float> = 0f to 0f,
        rightMouthDxDy: Pair<Float, Float> = -0.8f to 1f,
        leftMouthDxDy: Pair<Float, Float> = 0.8f to 1f,
        inputW: Int = YuNetDecoder.INPUT_WIDTH,
    ) {
        val cols = inputW / stride
        val idx = row * cols + col
        outputs.getValue("cls_$stride")[idx] = clsScore
        outputs.getValue("obj_$stride")[idx] = objScore
        val bbox = outputs.getValue("bbox_$stride")
        bbox[idx * 4 + 0] = 0f
        bbox[idx * 4 + 1] = 0f
        bbox[idx * 4 + 2] = ln((boxW / stride).toDouble()).toFloat()
        bbox[idx * 4 + 3] = ln((boxH / stride).toDouble()).toFloat()

        val kps = outputs.getValue("kps_$stride")
        val base = idx * 10
        kps[base + 0] = rightEyeDxDy.first
        kps[base + 1] = rightEyeDxDy.second
        kps[base + 2] = leftEyeDxDy.first
        kps[base + 3] = leftEyeDxDy.second
        kps[base + 4] = noseDxDy.first
        kps[base + 5] = noseDxDy.second
        kps[base + 6] = rightMouthDxDy.first
        kps[base + 7] = rightMouthDxDy.second
        kps[base + 8] = leftMouthDxDy.first
        kps[base + 9] = leftMouthDxDy.second
    }

    @Test
    fun faceDetected_decodesBboxConfidenceAndSwapsLeftRightEyeCorrectly() {
        val outputs = emptyYuNetOutputs()
        putYuNetAnchor(
            outputs = outputs,
            stride = 16,
            row = 20, // cy = 320
            col = 20, // cx = 320
            clsScore = 0.81f,
            objScore = 1.0f, // sqrt(0.81 * 1.0) = 0.90
            boxW = 160f,
            boxH = 200f,
            rightEyeDxDy = -2f to -2f, // (20 - 2) * 16 = 288
            leftEyeDxDy = 2f to -2f,   // (20 + 2) * 16 = 352
            noseDxDy = 0f to 0f,       // 320, 320
            rightMouthDxDy = -1.5f to 2.5f,
            leftMouthDxDy = 1.5f to 2.5f,
        )
        val transform = YuNetLetterboxTransform.compute(originalWidth = 640, originalHeight = 640)
        val res = YuNetDecoder.decode(outputs, transform, confidenceThreshold = 0.6f, nmsThreshold = 0.3f)
        assertTrue(res is AppResult.Success)
        val faces = (res as AppResult.Success).data
        assertEquals(1, faces.size)

        val face = faces.first()
        assertEquals(0.90f, face.confidence, 0.01f)
        assertEquals(240f / 640f, face.left, 0.01f)
        assertEquals(220f / 640f, face.top, 0.01f)
        assertEquals(400f / 640f, face.right, 0.01f)
        assertEquals(420f / 640f, face.bottom, 0.01f)

        val lm = face.landmarks!!
        // Pemetaan OpenCV YuNet (perspektif subjek [RightEye, LeftEye]) -> kanonik gambar [leftEye, rightEye]
        assertEquals(288f / 640f, lm.leftEye.x, 0.01f)
        assertEquals(352f / 640f, lm.rightEye.x, 0.01f)
        assertEquals(320f / 640f, lm.noseTip.x, 0.01f)
        assertTrue(lm.leftEye.x < lm.rightEye.x)
        assertTrue(lm.mouthLeft.x < lm.mouthRight.x)
    }

    @Test
    fun yuNetPreprocess_encodesRawBgr0To255WithTopLeftLetterbox() {
        val pixels = IntArray(100 * 50) { Color.rgb(220, 100, 40) } // R=220, G=100, B=40
        val (nchw, transform) = YuNetDecoder.packBgrNchwWithLetterbox(
            srcPixels = pixels,
            srcWidth = 100,
            srcHeight = 50,
        )

        val plane = YuNetDecoder.INPUT_WIDTH * YuNetDecoder.INPUT_HEIGHT
        assertEquals(640, transform.scaledWidth)
        assertEquals(320, transform.scaledHeight)
        // Pixel (0, 0) harus BGR mentah tanpa pembagian 255 atau mean subtraction
        assertEquals(40f, nchw[0], 0.5f)
        assertEquals(100f, nchw[plane], 0.5f)
        assertEquals(220f, nchw[2 * plane], 0.5f)
        // Pixel padding bawah (row 500) harus bernilai 0
        val padIdx = 500 * 640 + 10
        assertEquals(0f, nchw[padIdx], 0.01f)
        assertEquals(0f, nchw[plane + padIdx], 0.01f)
        assertEquals(0f, nchw[2 * plane + padIdx], 0.01f)
    }

    @Test
    fun noFace_belowThresholdReturnsEmptyList() {
        val outputs = emptyYuNetOutputs()
        putYuNetAnchor(outputs, stride = 16, row = 10, col = 10, clsScore = 0.25f, objScore = 0.25f, boxW = 100f, boxH = 120f)
        val transform = YuNetLetterboxTransform.compute(640, 640)
        val res = YuNetDecoder.decode(outputs, transform, confidenceThreshold = 0.6f)
        assertTrue(res is AppResult.Success)
        assertTrue((res as AppResult.Success).data.isEmpty())
    }

    @Test
    fun multipleFaces_keepsDistinctAndAppliesNmsToDuplicates() {
        val outputs = emptyYuNetOutputs()
        // Wajah #1 + duplikat bertumpuk di stride 16
        putYuNetAnchor(outputs, stride = 16, row = 15, col = 10, clsScore = 0.90f, objScore = 0.95f, boxW = 140f, boxH = 160f)
        putYuNetAnchor(outputs, stride = 16, row = 15, col = 11, clsScore = 0.75f, objScore = 0.85f, boxW = 140f, boxH = 160f)
        // Wajah #2 terpisah jauh di kanan
        putYuNetAnchor(outputs, stride = 16, row = 15, col = 30, clsScore = 0.85f, objScore = 0.90f, boxW = 140f, boxH = 160f)

        val transform = YuNetLetterboxTransform.compute(1280, 720)
        val res = YuNetDecoder.decode(outputs, transform, confidenceThreshold = 0.60f, nmsThreshold = 0.30f)
        assertTrue(res is AppResult.Success)
        val faces = (res as AppResult.Success).data
        assertEquals(2, faces.size)
        assertEquals(0, faces[0].id)
        assertEquals(1, faces[1].id)
        assertTrue(faces[0].confidence >= faces[1].confidence)
    }

    @Test
    fun smallFace_detectedViaStride8AnchorHead() {
        val outputs = emptyYuNetOutputs()
        putYuNetAnchor(outputs, stride = 8, row = 40, col = 40, clsScore = 0.80f, objScore = 0.80f, boxW = 36f, boxH = 42f)
        val transform = YuNetLetterboxTransform.compute(1920, 1080)
        val res = YuNetDecoder.decode(outputs, transform, confidenceThreshold = 0.60f)
        assertTrue(res is AppResult.Success)
        val faces = (res as AppResult.Success).data
        assertEquals(1, faces.size)
        assertTrue(faces.first().width < 0.1f)
    }

    @Test
    fun occludedFace_respectsConfigurableConfidenceThreshold() {
        val outputs = emptyYuNetOutputs()
        // Skor gabungan = sqrt(0.36 * 0.64) = 0.48 (misalnya wajah sebagian tertutup masker/tangan)
        putYuNetAnchor(outputs, stride = 16, row = 20, col = 20, clsScore = 0.36f, objScore = 0.64f, boxW = 150f, boxH = 180f)
        val transform = YuNetLetterboxTransform.compute(640, 640)

        val strict = YuNetDecoder.decode(outputs, transform, confidenceThreshold = 0.65f)
        assertTrue(strict is AppResult.Success)
        assertTrue((strict as AppResult.Success).data.isEmpty())

        val permissive = YuNetDecoder.decode(outputs, transform, confidenceThreshold = 0.40f)
        assertTrue(permissive is AppResult.Success)
        assertEquals(1, (permissive as AppResult.Success).data.size)
    }

    @Test
    fun tiltedPhoto_preservesRotatedExifDimensionsAndTiltedLandmarks() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val jpegFile = tempFolder.newFile("tilted_exif90.jpg")
        val bmp = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        FileOutputStream(jpegFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bmp.recycle()
        ExifInterface(jpegFile).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }

        val decodeRes = ImagePreprocessor().decodeImageFromUri(
            contentResolver = context.contentResolver,
            uri = Uri.fromFile(jpegFile),
            roleLabel = "Target Photo",
            preserveOriginalResolution = true,
        )
        assertTrue(decodeRes is AppResult.Success)
        val (decodedBmp, meta) = (decodeRes as AppResult.Success).data
        assertEquals(ExifInterface.ORIENTATION_ROTATE_90, meta.exifOrientation)
        // Verifikasi orientasi EXIF 90° memutar koordinat secara presisi
        assertEquals(80, decodedBmp.width)
        assertEquals(120, decodedBmp.height)
        decodedBmp.recycle()

        // Verifikasi YuNet mempertahankan kemiringan sudut mata (miring 30°-45°)
        val outputs = emptyYuNetOutputs()
        putYuNetAnchor(
            outputs = outputs,
            stride = 16,
            row = 20,
            col = 20,
            clsScore = 0.9f,
            objScore = 0.9f,
            boxW = 140f,
            boxH = 160f,
            rightEyeDxDy = -2f to -3f,
            leftEyeDxDy = 2f to 1f,
        )
        val transform = YuNetLetterboxTransform.compute(80, 120)
        val det = YuNetDecoder.decode(outputs, transform, confidenceThreshold = 0.6f)
        val lm = (det as AppResult.Success).data.single().landmarks!!
        assertTrue(lm.leftEye.y < lm.rightEye.y)
    }

    @Test
    fun fan2D4DecodeHeatmaps_extracts68AndCanonical5Landmarks() {
        val heatmaps = FloatArray(Fan2D4Decoder.EXPECTED_OUTPUT_ELEMENTS)
        val channelStride = Fan2D4Decoder.HEATMAP_SIZE * Fan2D4Decoder.HEATMAP_SIZE
        // Standar iBUG-68 (perspektif gambar):
        // mata kiri gambar (36..41) sekitar (20, 24), mata kanan gambar (42..47) sekitar (44, 24),
        // hidung (30) di (32, 34), mulut kiri gambar (48) di (22, 46), mulut kanan gambar (54) di (42, 46)
        for (k in 0 until Fan2D4Decoder.NUM_LANDMARKS) {
            val (px, py) = when (k) {
                in 36..41 -> 20 to 24
                in 42..47 -> 44 to 24
                30 -> 32 to 34
                48 -> 22 to 46
                54 -> 42 to 46
                else -> 32 to 32
            }
            heatmaps[k * channelStride + py * 64 + px] = 10f
            // Tambah gradien tetangga kanan untuk verifikasi sub-pixel refinement
            heatmaps[k * channelStride + py * 64 + (px + 1)] = 5f
        }
        val box = FaceBox(0, 0.2f, 0.2f, 0.8f, 0.8f, 0.95f)
        val crop = FanCropTransform.fromFaceBox(box, 1000, 1000)
        val res = Fan2D4Decoder.decodeHeatmaps(heatmaps, crop)
        assertTrue(res is AppResult.Success)
        val detailed = (res as AppResult.Success).data
        assertEquals(68, detailed.landmarks68.size)
        assertTrue(detailed.fivePointLandmarks.leftEye.x < detailed.fivePointLandmarks.rightEye.x)
        assertTrue(detailed.fivePointLandmarks.mouthLeft.x < detailed.fivePointLandmarks.mouthRight.x)
        assertTrue(detailed.fivePointLandmarks.noseTip.y > detailed.fivePointLandmarks.leftEye.y)
        assertTrue(detailed.fivePointLandmarks.noseTip.y < detailed.fivePointLandmarks.mouthLeft.y)
    }

    @Test
    fun tensorMismatch_returnsModelIncompatibleForYuNetAnd2DFan4() {
        val badYuNet = emptyYuNetOutputs().apply { remove("kps_8") }
        val resYuNet = YuNetDecoder.decode(badYuNet, YuNetLetterboxTransform.compute(640, 640))
        assertTrue(resYuNet is AppResult.Failure)
        assertEquals("MODEL_INCOMPATIBLE", (resYuNet as AppResult.Failure).error.code)

        val badFan = FloatArray(68 * 2) // Bukan [1, 68, 64, 64]
        val resFan = Fan2D4Decoder.decodeHeatmaps(
            badFan,
            FanCropTransform.fromFaceBox(FaceBox(0, 0.1f, 0.1f, 0.9f, 0.9f, 0.9f), 512, 512),
        )
        assertTrue(resFan is AppResult.Failure)
        assertEquals("MODEL_INCOMPATIBLE", (resFan as AppResult.Failure).error.code)
    }

    @Test
    fun modelManager_manifestV3ParsesYuNetAnd2DFan4AndDetectsTensorAndOpsetMismatch() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manifestJson = context.assets.open(AppConstants.MODEL_MANIFEST_ASSET_PATH)
            .bufferedReader()
            .use { it.readText() }
        val modelsDir = tempFolder.newFolder("models_v3")
        val manager = ModelManager(modelsDir, { manifestJson })

        val status = manager.inspectAllModels()
        assertEquals(4, status.manifestVersion)
        assertEquals(ModelStatus.MODEL_NOT_INSTALLED, status.overallStatus)

        val yunetSpec = status.itemById(AppConstants.MODEL_ID_DETECTOR)!!.spec
        assertEquals("face_detection_yunet_2023mar.onnx", yunetSpec.fileName)
        assertEquals(12, yunetSpec.expectedOutputs.size)
        assertEquals(
            "8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4",
            yunetSpec.expectedSha256,
        )
        assertTrue(yunetSpec.licenseRequirement.contains("MIT"))

        val fanSpec = status.itemById(AppConstants.MODEL_ID_LANDMARKER)!!.spec
        assertEquals("2dfan4.onnx", fanSpec.fileName)
        assertEquals(listOf(1L, 68L, 64L, 64L), fanSpec.expectedOutputs.first().shape)

        // Verifikasi tensor mismatch probe memicu MODEL_INCOMPATIBLE
        val probeManager = ModelManager(
            modelsDirectory = tempFolder.newFolder("models_probe"),
            manifestProvider = { manifestJson },
            tensorProbe = {
                TensorProbeResult(
                    inputs = mapOf("wrong_input" to listOf(1L, 3L, 320L, 320L)),
                    outputs = emptyMap(),
                    detectedOpset = 17,
                )
            },
        )
        val probeRes = probeManager.installModelStream(
            AppConstants.MODEL_ID_LANDMARKER,
            ByteArrayInputStream(ByteArray(1048576 + 16) { 7 }),
        )
        assertTrue(probeRes is AppResult.Failure)
        assertEquals("MODEL_INCOMPATIBLE", (probeRes as AppResult.Failure).error.code)

        // Verifikasi pembaca protobuf opset_import sintetis (ModelProto field 8 -> domain="" version=17)
        val syntheticOnnx = byteArrayOf(
            0x42, 0x04, // field 8 (opset_import), len 4
            0x0A, 0x00, // field 1 (domain), ""
            0x10, 17,   // field 2 (version), 17
        )
        assertEquals(17, OnnxOpsetInspector.readDefaultOpsetFromBytes(syntheticOnnx))
    }

    @Test
    fun modelNotInstalled_corruptedPhoto_andCancellation_handledHonestly() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val validPng = tempFolder.newFile("valid.png")
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        FileOutputStream(validPng).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        val corruptFile = tempFolder.newFile("bad.jpg").apply { writeText("invalid-bytes") }

        fun makeSuite(ready: Boolean): ModelSuiteStatus {
            val spec = ModelSpec(
                id = AppConstants.MODEL_ID_DETECTOR,
                role = ModelRole.DETECTION,
                displayName = "YuNet",
                fileName = "face_detection_yunet_2023mar.onnx",
                required = true,
                minSizeBytes = 10,
                inputTensorName = "input",
                inputShape = listOf(1, 3, 640, 640),
                expectedOutputs = listOf(TensorContract("cls_8", listOf(1, 6400, 1))),
                inputWidth = 640,
                inputHeight = 640,
                licenseRequirement = "MIT",
                description = "Test",
            )
            return ModelSuiteStatus(
                manifestVersion = 3,
                manifestNotes = "",
                items = listOf(
                    ModelValidationResult(
                        spec = spec,
                        status = if (ready) ModelStatus.MODEL_READY else ModelStatus.MODEL_NOT_INSTALLED,
                        source = ModelLocation.INTERNAL_STORAGE,
                        message = "",
                    ),
                ),
            )
        }

        val emptyLastResult = object : LastResultRepository {
            override fun observeLastResult(): Flow<LastResultItem?> = MutableStateFlow(null)
            override suspend fun saveLastResult(item: LastResultItem) = AppResult.Success(Unit)
            override suspend fun deleteLastResult() = AppResult.Success(Unit)
        }

        fun makeRepo(ready: Boolean, throwCancel: Boolean): Pair<DefaultSwapRepository, TempFileManager> {
            val tempMgr = TempFileManager(tempFolder.newFolder("tmp_${System.nanoTime()}"))
            val suite = makeSuite(ready)
            val modelRepo = object : ModelRepository {
                override val modelSuiteStatus: Flow<ModelSuiteStatus> = MutableStateFlow(suite)
                override suspend fun refreshStatus() = suite
                override suspend fun importModelFromUri(modelId: String, uri: Uri) =
                    AppResult.Failure(SwapMeError.ModelNotInstalled(listOf(modelId)))
                override suspend fun removeModel(modelId: String) = AppResult.Success(suite)
                override fun getInstalledModelPath(modelId: String): String? = null
            }
            val repo = DefaultSwapRepository(
                contentResolver = context.contentResolver,
                modelRepository = modelRepo,
                lastResultRepository = emptyLastResult,
                preprocessor = ImagePreprocessor(),
                faceDetectionEngine = object : FaceDetectionEngine {
                    override suspend fun detectFaces(
                        bitmap: Bitmap,
                        roleLabel: String,
                        preferredProvider: ExecutionProvider,
                    ): AppResult<FaceDetectionResult> {
                        if (throwCancel) throw CancellationException("User cancelled")
                        return AppResult.Success(FaceDetectionResult(emptyList(), 64, 64, preferredProvider))
                    }
                },
                faceAlignmentEngine = object : FaceAlignmentEngine {
                    override suspend fun detectLandmarks(
                        bitmap: Bitmap,
                        faceBox: FaceBox,
                        preferredProvider: ExecutionProvider,
                    ) = AppResult.Failure(SwapMeError.ModelNotInstalled(listOf(AppConstants.MODEL_ID_LANDMARKER)))
                    override suspend fun alignFace(
                        bitmap: Bitmap,
                        landmarks: FaceLandmarks,
                        outputSize: Int,
                    ): AppResult<AlignedFaceOutput> = AppResult.Failure(SwapMeError.Unexpected("unused"))
                },
                faceSwapEngine = object : FaceSwapEngine {
                    override suspend fun swapFace(
                        sourceAligned: Bitmap,
                        targetAligned: Bitmap,
                        preferredProvider: ExecutionProvider,
                    ): AppResult<FaceSwapOutput> = AppResult.Failure(SwapMeError.ModelNotInstalled(listOf(AppConstants.MODEL_ID_SWAPPER)))
                },
                faceRestorationEngine = object : FaceRestorationEngine {
                    override suspend fun restoreFace(
                        swappedFaceBitmap: Bitmap,
                        preferredProvider: ExecutionProvider,
                    ): AppResult<FaceRestorationOutput> = AppResult.Success(
                        FaceRestorationOutput(swappedFaceBitmap, false, preferredProvider, false),
                    )
                },
                faceBlender = FaceBlender(),
                tempFileManager = tempMgr,
                localFileStorage = LocalFileStorage(tempFolder.newFolder("res_${System.nanoTime()}")),
                gallerySaver = MediaStoreGallerySaver(context),
                dispatchers = testDispatchers,
            )
            return repo to tempMgr
        }

        // 1. Model tidak ditemukan
        val (missingRepo, _) = makeRepo(ready = false, throwCancel = false)
        val missingRes = missingRepo.detectFacesInImage(Uri.fromFile(validPng).toString(), "Source Face", InferenceSettings())
        assertTrue(missingRes is AppResult.Failure)
        assertEquals("MODEL_NOT_INSTALLED", (missingRes as AppResult.Failure).error.code)

        // 2. Foto rusak
        val (corruptRepo, _) = makeRepo(ready = true, throwCancel = false)
        val corruptRes = corruptRepo.detectFacesInImage(Uri.fromFile(corruptFile).toString(), "Target Photo", InferenceSettings())
        assertTrue(corruptRes is AppResult.Failure)
        assertEquals("CORRUPTED_IMAGE", (corruptRes as AppResult.Failure).error.code)

        // 3. Pembatalan proses membersihkan temp files
        val (cancelRepo, cancelTmp) = makeRepo(ready = true, throwCancel = true)
        cancelTmp.createTempFile("stage2a", "tmp").writeText("scratch")
        val events = cancelRepo.executeFaceSwap(
            SwapRequest(Uri.fromFile(validPng).toString(), Uri.fromFile(validPng).toString(), null, InferenceSettings()),
        ).toList()
        val failed = events.filterIsInstance<SwapPipelineEvent.Failed>().single()
        assertEquals("CANCELLED", failed.error.code)
        assertEquals(0L, cancelTmp.currentTempUsageBytes())
    }
}
