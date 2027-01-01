package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.ai.AlignedFaceOutput
import com.example.ai.ArcFaceEmbeddingEngine
import com.example.ai.CrossFaceEmbeddingConverter
import com.example.ai.EmbeddingExtractionResult
import com.example.ai.FaceAlignmentEngine
import com.example.ai.FaceDetectionEngine
import com.example.ai.FaceSwapOutput
import com.example.ai.FaceSwapPipeline
import com.example.ai.Fan2D4Decoder
import com.example.ai.GhostFaceSwapEngine
import com.example.ai.GhostModelAdapter
import com.example.ai.InMemoryDiagnosticStore
import com.example.ai.ModelManager
import com.example.ai.OrtSessionFactory
import com.example.ai.PipelineDiagnosticsHelper
import com.example.ai.YuNetDecoder
import com.example.ai.YuNetLetterboxTransform
import com.example.common.AppConstants
import com.example.common.AppResult
import com.example.common.SwapMeError
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.FaceBox
import com.example.domain.model.FaceDetectionResult
import com.example.domain.model.FaceLandmarks
import com.example.domain.model.InferenceSettings
import com.example.domain.model.Point2D
import com.example.imageprocessing.FaceBlender
import com.example.imageprocessing.ImageTransformation
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ln
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Pengujian audit & diagnostik Stage 2B.2 (read-only, tanpa mengubah math pipeline produksi).
 *
 * CATATAN:
 * - Pengujian ini menggunakan data sintetis/geometris untuk membuktikan fakta kode yang terukur
 *   (urutan landmark, sudut rotasi similarity transform, statistik diagnostik RAM, pembersihan bitmap,
 *   dan dampak global color harmonization).
 * - Pengujian ini TIDAK menggantikan validasi bobot `.onnx` asli pada perangkat fisik.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage2B2IdentityAuditTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun audit_yuNetDecodedLandmarks_produceInverted180DegreeAlignmentAgainstArcFaceTemplates() {
        val outputs = LinkedHashMap<String, FloatArray>()
        for (stride in YuNetDecoder.STRIDES) {
            val count = (YuNetDecoder.INPUT_WIDTH / stride) * (YuNetDecoder.INPUT_HEIGHT / stride)
            outputs["cls_$stride"] = FloatArray(count)
            outputs["obj_$stride"] = FloatArray(count)
            outputs["bbox_$stride"] = FloatArray(count * 4)
            outputs["kps_$stride"] = FloatArray(count * 10)
        }
        val stride = 16
        val cols = YuNetDecoder.INPUT_WIDTH / stride
        val row = 20
        val col = 20
        val idx = row * cols + col
        outputs.getValue("cls_$stride")[idx] = 0.90f
        outputs.getValue("obj_$stride")[idx] = 0.95f
        val bbox = outputs.getValue("bbox_$stride")
        bbox[idx * 4 + 2] = ln((160f / stride).toDouble()).toFloat()
        bbox[idx * 4 + 3] = ln((200f / stride).toDouble()).toFloat()

        // Urutan resmi OpenCV YuNet untuk wajah tegak menghadap kamera:
        // kps[0,1] = right eye (subjek) = KIRI gambar (x lebih kecil)
        // kps[2,3] = left eye (subjek)  = KANAN gambar (x lebih besar)
        // kps[4,5] = nose tip
        // kps[6,7] = right mouth (subjek) = KIRI gambar (x lebih kecil)
        // kps[8,9] = left mouth (subjek)  = KANAN gambar (x lebih besar)
        val kps = outputs.getValue("kps_$stride")
        val base = idx * 10
        kps[base + 0] = -2.0f; kps[base + 1] = -2.0f
        kps[base + 2] = +2.0f; kps[base + 3] = -2.0f
        kps[base + 4] = 0.0f; kps[base + 5] = 0.0f
        kps[base + 6] = -1.5f; kps[base + 7] = +2.5f
        kps[base + 8] = +1.5f; kps[base + 9] = +2.5f

        val transform = YuNetLetterboxTransform.compute(640, 640)
        val res = YuNetDecoder.decode(outputs, transform, confidenceThreshold = 0.6f)
        assertTrue(res is AppResult.Success)
        val lm = (res as AppResult.Success).data.single().landmarks!!

        // Verifikasi PERBAIKAN Stage 2B.3: leftEye & mouthLeft selalu di sisi KIRI gambar
        assertTrue(
            "leftEye.x (${lm.leftEye.x}) harus < rightEye.x (${lm.rightEye.x}) untuk wajah tegak.",
            lm.leftEye.x < lm.rightEye.x,
        )
        assertTrue(
            "mouthLeft.x (${lm.mouthLeft.x}) harus < mouthRight.x (${lm.mouthRight.x}) untuk wajah tegak.",
            lm.mouthLeft.x < lm.mouthRight.x,
        )

        val pxLm = lm.asList().map { Point2D(it.x * 640f, it.y * 640f) }
        val imgTransform = ImageTransformation()
        val canonicalV1 = imgTransform.canonicalLandmarks(256, ImageTransformation.AlignmentTemplate.ARCFACE_112_V1)

        val matV1 = imgTransform.estimateSimilarityTransform(pxLm, canonicalV1)
        val rotV1 = Math.toDegrees(atan2(matV1[3].toDouble(), matV1[0].toDouble()))
        val scaleV1 = kotlin.math.hypot(matV1[0].toDouble(), matV1[3].toDouble())
        val meanErrV1 = pxLm.zip(canonicalV1).sumOf { (s, d) ->
            val p = imgTransform.transformPoint(matV1, s)
            kotlin.math.hypot((p.x - d.x).toDouble(), (p.y - d.y).toDouble())
        } / 5.0

        println("STAGE2B3_YUNET_V1: rot=$rotV1°, scale=$scaleV1, meanErr=$meanErrV1 px")
        assertTrue("Rotasi wajah tegak harus < 5° (aktual: $rotV1°).", abs(rotV1) < 5.0)
        assertTrue("Mean alignment error wajah normal harus < 3 px (aktual: $meanErrV1 px).", meanErrV1 < 3.0)

        // Wajah proporsi lebar tetap tegak (tidak terbalik 180°)
        val wideUpright = listOf(
            Point2D(260f, 300f),
            Point2D(380f, 300f),
            Point2D(320f, 320f),
            Point2D(275f, 345f),
            Point2D(365f, 345f),
        )
        val matWide = imgTransform.estimateSimilarityTransform(wideUpright, canonicalV1)
        val rotWide = Math.toDegrees(atan2(matWide[3].toDouble(), matWide[0].toDouble()))
        println("STAGE2B3_YUNET_WIDE_V1: rot=$rotWide°")
        assertTrue("Wajah lebar dengan urutan benar harus tegak < 5° (aktual: $rotWide°).", abs(rotWide) < 5.0)
    }

    @Test
    fun audit_fan2D4ExtractFivePointLandmarks_isUprightForStandardIbug68Order() {
        // Urutan asli iBUG-68 untuk wajah tegak:
        // 36..41 = mata di sisi KIRI gambar (x=20)
        // 42..47 = mata di sisi KANAN gambar (x=44)
        // 30     = hidung (x=32, y=34)
        // 48     = sudut mulut KIRI gambar (x=22, y=46)
        // 54     = sudut mulut KANAN gambar (x=42, y=46)
        val pts68 = MutableList(68) { Point2D(32f, 32f) }
        for (k in 36..41) pts68[k] = Point2D(20f, 24f)
        for (k in 42..47) pts68[k] = Point2D(44f, 24f)
        pts68[30] = Point2D(32f, 34f)
        pts68[48] = Point2D(22f, 46f)
        pts68[54] = Point2D(42f, 46f)

        val five = Fan2D4Decoder.extractFivePointLandmarks(pts68)
        assertTrue(five.leftEye.x < five.rightEye.x)
        assertTrue(five.mouthLeft.x < five.mouthRight.x)

        val imgTransform = ImageTransformation()
        val matV1 = imgTransform.estimateSimilarityTransform(
            five.asList(),
            imgTransform.canonicalLandmarks(256, ImageTransformation.AlignmentTemplate.ARCFACE_112_V1),
        )
        val rotV1 = Math.toDegrees(atan2(matV1[3].toDouble(), matV1[0].toDouble()))
        assertTrue("iBUG-68 asli menghasilkan rotasi tegak ~0° (aktual: $rotV1°).", abs(rotV1) < 5.0)
    }

    @Test
    fun audit_pipelineDiagnostics_capturesScalarStatsAndInRamPreviews_andWipesEmbeddings() = runTest {
        val rawArc = FloatArray(512) { 0.2f }
        val rawCross = FloatArray(512) { 0.1f }
        val arcNorm = (GhostModelAdapter.validateAndNormalizeEmbedding(rawArc, AppConstants.MODEL_ID_RECOGNIZER) as AppResult.Success).data
        val crossNorm = (GhostModelAdapter.validateAndNormalizeEmbedding(rawCross, AppConstants.MODEL_ID_EMBEDDING_CONVERTER) as AppResult.Success).data
        val arcStats = PipelineDiagnosticsHelper.computeVectorStats("OK", rawArc, arcNorm, ExecutionProvider.CPU_XNNPACK)
        val crossStats = PipelineDiagnosticsHelper.computeVectorStats("OK", rawCross, crossNorm, ExecutionProvider.CPU_XNNPACK)

        // Simulasikan wajah tegak untuk menguji jalur 2DFAN4 gagal -> fallback ke YuNet
        val invertedYuNetBox = FaceBox(
            id = 0,
            left = 0.2f,
            top = 0.15f,
            right = 0.8f,
            bottom = 0.85f,
            confidence = 0.92f,
            landmarks = FaceLandmarks(
                leftEye = Point2D(0.65f, 0.35f),
                rightEye = Point2D(0.35f, 0.35f),
                noseTip = Point2D(0.50f, 0.50f),
                mouthLeft = Point2D(0.62f, 0.70f),
                mouthRight = Point2D(0.38f, 0.70f),
            ),
        )

        val detector = object : FaceDetectionEngine {
            override suspend fun detectFaces(
                bitmap: Bitmap,
                roleLabel: String,
                preferredProvider: ExecutionProvider,
            ) = AppResult.Success(FaceDetectionResult(listOf(invertedYuNetBox), bitmap.width, bitmap.height, preferredProvider))
        }
        val failingLandmarker = object : FaceAlignmentEngine {
            override suspend fun detectLandmarks(bitmap: Bitmap, faceBox: FaceBox, preferredProvider: ExecutionProvider) =
                AppResult.Failure(SwapMeError.ModelIncompatible(AppConstants.MODEL_ID_LANDMARKER, "test fallback"))
            override suspend fun alignFace(bitmap: Bitmap, landmarks: FaceLandmarks, outputSize: Int) =
                AppResult.Success(ImageTransformation().alignFaceBitmap(bitmap, landmarks, outputSize))
        }
        val arcEngine = object : ArcFaceEmbeddingEngine {
            override suspend fun extractEmbedding(sourceAligned112: Bitmap, preferredProvider: ExecutionProvider) =
                AppResult.Success(EmbeddingExtractionResult(arcNorm, preferredProvider, false, arcStats))
        }
        val crossEngine = object : CrossFaceEmbeddingConverter {
            override suspend fun convertEmbedding(arcFaceEmbedding: FloatArray, preferredProvider: ExecutionProvider) =
                AppResult.Success(EmbeddingExtractionResult(crossNorm, preferredProvider, false, crossStats))
        }
        val manager = ModelManager(tempFolder.newFolder("diag_m"), { "{}" })
        val rawGhostStats = PipelineDiagnosticsHelper.computeTensorPixelStats(FloatArray(GhostModelAdapter.GHOST_OUTPUT_ELEMENTS) { 0.25f })
        val ghostEngine = object : GhostFaceSwapEngine(manager, OrtSessionFactory()) {
            override suspend fun swapWithConvertedEmbedding(
                convertedSourceEmbedding: FloatArray,
                targetAligned256: Bitmap,
                preferredProvider: ExecutionProvider,
            ): AppResult<FaceSwapOutput> {
                val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(190, 140, 110)) }
                return AppResult.Success(FaceSwapOutput(bmp, preferredProvider, false, rawGhostStats))
            }
        }

        val pipeline = FaceSwapPipeline(
            faceDetectionEngine = detector,
            faceAlignmentEngine = failingLandmarker,
            arcFaceEmbeddingEngine = arcEngine,
            crossFaceConverter = crossEngine,
            ghostFaceSwapEngine = ghostEngine,
            imageTransformation = ImageTransformation(),
            faceBlender = FaceBlender(),
        )

        val src = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
        val tgt = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
        val res = pipeline.run(src, tgt, null, InferenceSettings(), captureDiagnostics = true)
        assertTrue(res is AppResult.Success)
        val out = (res as AppResult.Success).data

        val diag = requireNotNull(out.diagnostics)
        val srcAlign = requireNotNull(diag.sourceAlignment)
        val arcDiag = requireNotNull(diag.arcFaceStats)
        val crossDiag = requireNotNull(diag.crossFaceStats)
        assertEquals("YUNET_5PT_FALLBACK", srcAlign.landmarkSource)
        assertTrue(srcAlign.fallbackTriggered)
        assertFalse(srcAlign.eyeOrderImageLeftToRight)
        assertTrue(
            "Scale alignment dengan landmark terbalik harus kolaps (aktual: ${srcAlign.scale}).",
            srcAlign.scale < 0.5f,
        )
        assertEquals(512, arcDiag.dimension)
        assertEquals(512, crossDiag.dimension)
        assertTrue(requireNotNull(arcDiag.rawL2Norm) > 1.0f) // raw norm != 1.0 tercatat jelas
        assertEquals(1.0f, arcDiag.outputL2Norm, 0.01f)
        assertEquals(1.0f, crossDiag.outputL2Norm, 0.01f)
        assertEquals("320×240", diag.targetResolution)
        assertEquals("320×240", diag.outputResolution)
        assertNotNull(diag.ghostRawStats)

        // Embedding wajib di-wipe segera dari RAM
        assertTrue(arcNorm.all { it == 0f })
        assertTrue(crossNorm.all { it == 0f })

        // In-RAM preview lifecycle & cleanup
        val store = InMemoryDiagnosticStore()
        val firstPreviews = out.diagnosticPreviews
        assertNotNull(firstPreviews)
        assertEquals(112, firstPreviews!!.sourceCrop112?.width)
        assertEquals(256, firstPreviews.targetCrop256?.width)
        assertNotNull(firstPreviews.sourceAlignmentOverlay)
        assertNotNull(firstPreviews.targetAlignmentOverlay)
        assertEquals(256, firstPreviews.rawGhost256?.width)
        assertNotNull(firstPreviews.finalBlendPreview)

        store.replace(firstPreviews)
        assertNotNull(store.get())
        store.clear()
        assertNull(store.get())
        assertTrue(firstPreviews.sourceCrop112!!.isRecycled)
        assertTrue(firstPreviews.targetCrop256!!.isRecycled)
        assertTrue(firstPreviews.rawGhost256!!.isRecycled)
        assertTrue(firstPreviews.finalBlendPreview!!.isRecycled)

        out.blendedFullResBitmap.recycle()
        src.recycle()
        tgt.recycle()
    }

    @Test
    fun audit_faceBlenderHarmonizeColors_isSkewedByNonFaceBackgroundPixels() {
        val skinColor = Color.rgb(200, 150, 120)
        val swappedFace = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).apply {
            eraseColor(skinColor)
        }
        val blender = FaceBlender()
        val landmarks = blender.resolveAlignedLandmarks(100, 100, null)
        val mask = blender.buildFaceMask(100, 100, landmarks, featherStrength = 0.50f)
        // Target crop memiliki area wajah warna kulit di dalam mask anatomis, namun tepi/background dominan biru tua
        val refCrop = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        for (y in 0 until 100) {
            for (x in 0 until 100) {
                val isFace = mask[y * 100 + x] >= 0.70f
                refCrop.setPixel(x, y, if (isFace) skinColor else Color.rgb(10, 20, 90))
            }
        }

        val harmonized = blender.harmonizeColors(swappedFace, refCrop, strength = 0.75f)
        val centerAfter = harmonized.getPixel(50, 50)
        // Verifikasi PERBAIKAN Stage 2B.3: background di luar mask wajah tidak menggeser warna kulit inti
        val redDrop = abs(Color.red(skinColor) - Color.red(centerAfter))
        val greenDrop = abs(Color.green(skinColor) - Color.green(centerAfter))
        val blueDrop = abs(Color.blue(skinColor) - Color.blue(centerAfter))
        println("STAGE2B3_HARMONIZE_DIFF: dR=$redDrop, dG=$greenDrop, dB=$blueDrop")
        assertTrue("Background tidak boleh menggeser channel R (actual=$redDrop)", redDrop <= 2)
        assertTrue("Background tidak boleh menggeser channel G (actual=$greenDrop)", greenDrop <= 2)
        assertTrue("Background tidak boleh menggeser channel B (actual=$blueDrop)", blueDrop <= 2)

        harmonized.recycle()
        swappedFace.recycle()
        refCrop.recycle()
    }
}
