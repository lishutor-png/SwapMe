package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.ai.FaceAlignmentEngine
import com.example.ai.FaceDetectionEngine
import com.example.ai.FaceSwapPipeline
import com.example.ai.Fan2D4Decoder
import com.example.ai.GhostFaceSwapEngine
import com.example.ai.GhostModelAdapter
import com.example.ai.ModelManager
import com.example.ai.OrtSessionFactory
import com.example.ai.YuNetDecoder
import com.example.ai.YuNetLetterboxTransform
import com.example.common.AppConstants
import com.example.common.AppResult
import com.example.domain.model.FaceLandmarks
import com.example.domain.model.NormalizedLandmarks
import com.example.domain.model.Point2D
import com.example.imageprocessing.FaceBlender
import com.example.imageprocessing.ImageTransformation
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pengujian verifikasi Stage 2B.3:
 * - A. Perbaikan urutan landmark YuNetDecoder (image left-to-right) & alignment tanpa regresi Fan2D4Decoder.
 * - B. Mask wajah berbasis landmark FaceBlender (tidak bocor ke background, area inti tajam,
 *      feathering khusus tepi, harmonisasi warna bebas bias background/padding, resolusi penuh target utuh).
 * - C. Tipe koordinat eksplisit NormalizedLandmarks & PixelLandmarks (tanpa heuristik 0..1.05,
 *      mempertahankan -0.02 dan 1.08 sampai clipping eksplisit).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Stage2B3RepairTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun yuNetFixed_mapsImageLeftToRight_uprightAlignmentAndLowError() {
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
        val idx = 20 * cols + 20
        outputs.getValue("cls_$stride")[idx] = 0.90f
        outputs.getValue("obj_$stride")[idx] = 0.95f
        val bbox = outputs.getValue("bbox_$stride")
        bbox[idx * 4 + 2] = ln((160f / stride).toDouble()).toFloat()
        bbox[idx * 4 + 3] = ln((200f / stride).toDouble()).toFloat()

        // Fixture wajah tegak OpenCV YuNet (kps[0,1] = kiri gambar, kps[2,3] = kanan gambar)
        val kps = outputs.getValue("kps_$stride")
        val base = idx * 10
        kps[base + 0] = -2.0f; kps[base + 1] = -2.0f
        kps[base + 2] = +2.0f; kps[base + 3] = -2.0f
        kps[base + 4] = 0.0f; kps[base + 5] = 0.0f
        kps[base + 6] = -1.5f; kps[base + 7] = +2.5f
        kps[base + 8] = +1.5f; kps[base + 9] = +2.5f

        val res = YuNetDecoder.decode(outputs, YuNetLetterboxTransform.compute(640, 640), confidenceThreshold = 0.6f)
        assertTrue(res is AppResult.Success)
        val lm = (res as AppResult.Success).data.single().landmarks!!

        assertTrue("leftEye.x (${lm.leftEye.x}) harus < rightEye.x (${lm.rightEye.x})", lm.leftEye.x < lm.rightEye.x)
        assertTrue("mouthLeft.x (${lm.mouthLeft.x}) harus < mouthRight.x (${lm.mouthRight.x})", lm.mouthLeft.x < lm.mouthRight.x)

        val pxLm = NormalizedLandmarks(lm).toPixelLandmarks(640, 640).value.asList()
        val imgTransform = ImageTransformation()
        val canonicalV1 = imgTransform.canonicalLandmarks(256, ImageTransformation.AlignmentTemplate.ARCFACE_112_V1)
        val mat = imgTransform.estimateSimilarityTransform(pxLm, canonicalV1)
        val rotDeg = Math.toDegrees(atan2(mat[3].toDouble(), mat[0].toDouble()))
        val meanErrPx = pxLm.zip(canonicalV1).sumOf { (s, d) ->
            val p = imgTransform.transformPoint(mat, s)
            hypot((p.x - d.x).toDouble(), (p.y - d.y).toDouble())
        } / 5.0

        assertTrue("Rotasi absolut harus < 5° (aktual: $rotDeg°)", abs(rotDeg) < 5.0)
        assertTrue("Mean alignment error harus < 3 px (aktual: $meanErrPx px)", meanErrPx < 3.0)
    }

    @Test
    fun fan2D4_noRegression_uprightIbug68Order() {
        val pts = MutableList(68) { Point2D(0.5f, 0.5f) }
        for (k in 36..41) pts[k] = Point2D(0.35f, 0.45f)
        for (k in 42..47) pts[k] = Point2D(0.65f, 0.45f)
        pts[30] = Point2D(0.50f, 0.61f)
        pts[48] = Point2D(0.38f, 0.78f)
        pts[54] = Point2D(0.62f, 0.78f)

        val five = Fan2D4Decoder.extractFivePointLandmarks(pts)
        assertTrue(five.leftEye.x < five.rightEye.x)
        assertTrue(five.mouthLeft.x < five.mouthRight.x)
        assertTrue(five.noseTip.y > five.leftEye.y)
        assertTrue(five.noseTip.y < five.mouthLeft.y)
    }

    @Test
    fun faceBlender_maskDoesNotLeakToBackground_preservesTargetOutsideMaskAndOriginalResolution() {
        val targetW = 640
        val targetH = 480
        val bgColor = Color.rgb(12, 34, 180)
        val swappedColor = Color.rgb(220, 40, 40)

        val targetFull = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888).apply {
            eraseColor(bgColor)
        }
        val targetLandmarks = FaceLandmarks(
            leftEye = Point2D(260f, 200f),
            rightEye = Point2D(380f, 200f),
            noseTip = Point2D(320f, 250f),
            mouthLeft = Point2D(272f, 305f),
            mouthRight = Point2D(368f, 305f),
        )
        val imgTransform = ImageTransformation()
        val aligned = imgTransform.alignFaceBitmap(
            source = targetFull,
            landmarks = targetLandmarks,
            outputSize = 256,
            template = ImageTransformation.AlignmentTemplate.ARCFACE_112_V1,
        )
        val swapped256 = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply {
            eraseColor(swappedColor)
        }

        val blended = FaceBlender().blendBackOntoOriginal(
            originalFullRes = targetFull,
            swappedAlignedFace = swapped256,
            alignment = aligned.metadata,
            featherStrength = 0.65f,
        )

        // Resolusi asli target harus terjaga
        assertEquals(targetW, blended.width)
        assertEquals(targetH, blended.height)

        // Piksel di tengah hidung harus terganti penuh oleh wajah hasil swap
        val nosePx = blended.getPixel(320, 250)
        assertEquals(swappedColor, nosePx)

        // Sudut foto, area luar wajah (rambut/hijab/baju/latar) harus 100% utuh warna target asli
        val outsidePoints = listOf(
            0 to 0,
            639 to 0,
            0 to 479,
            639 to 479,
            320 to 40,   // jauh di atas dahi / background
            320 to 460,  // jauh di bawah dagu / baju
            80 to 240,   // kiri luar wajah / background
            560 to 240,  // kanan luar wajah / background
        )
        for ((x, y) in outsidePoints) {
            assertEquals("Piksel luar mask di ($x,$y) tidak boleh bocor!", bgColor, blended.getPixel(x, y))
        }

        // Sudut crop wajah 256x256 (di dalam persegi crop namun di luar kontur oval wajah) juga harus tetap background
        val cropCornerMapped = imgTransform.transformPoint(aligned.metadata.inverseMatrix, Point2D(4f, 4f))
        assertEquals(
            "Sudut crop di luar mask wajah harus mempertahankan background target!",
            bgColor,
            blended.getPixel(cropCornerMapped.x.roundToInt(), cropCornerMapped.y.roundToInt()),
        )

        aligned.alignedBitmap.recycle()
        swapped256.recycle()
        targetFull.recycle()
        blended.recycle()
    }

    @Test
    fun faceBlender_backgroundAndPaddingDoNotSkewSkinColorHarmonization() {
        val skinColor = Color.rgb(198, 148, 118)
        val swappedFace = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply {
            eraseColor(skinColor)
        }
        val refCrop = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val blender = FaceBlender()
        val landmarks = blender.resolveAlignedLandmarks(256, 256, null)
        val mask = blender.buildFaceMask(256, 256, landmarks, featherStrength = 0.50f)

        // Area wajah valid diberi warna kulit identik; area luar wajah diberi warna latar ekstrem & padding transparan
        for (y in 0 until 256) {
            for (x in 0 until 256) {
                val m = mask[y * 256 + x]
                val px = when {
                    m >= 0.70f -> skinColor
                    x < 30 || x > 225 -> Color.TRANSPARENT // padding hitam transparan
                    else -> Color.rgb(5, 180, 15)          // background/hijab hijau mencolok
                }
                refCrop.setPixel(x, y, px)
            }
        }

        val harmonized = blender.harmonizeColors(swappedFace, refCrop, strength = 0.75f)
        val noseAfter = harmonized.getPixel(128, 156)
        assertTrue("ΔR terlalu besar: ${abs(Color.red(skinColor) - Color.red(noseAfter))}", abs(Color.red(skinColor) - Color.red(noseAfter)) <= 2)
        assertTrue("ΔG terlalu besar: ${abs(Color.green(skinColor) - Color.green(noseAfter))}", abs(Color.green(skinColor) - Color.green(noseAfter)) <= 2)
        assertTrue("ΔB terlalu besar: ${abs(Color.blue(skinColor) - Color.blue(noseAfter))}", abs(Color.blue(skinColor) - Color.blue(noseAfter)) <= 2)

        harmonized.recycle()
        swappedFace.recycle()
        refCrop.recycle()
    }

    @Test
    fun faceBlender_coreFaceAreaStaysSharp_withAlpha255_noDoubleExposure() {
        val blender = FaceBlender()
        val size = 256
        val landmarks = blender.resolveAlignedLandmarks(size, size, null)
        // Uji bahkan pada featherStrength tinggi (0.9f)
        val mask = blender.buildFaceMask(size, size, landmarks, featherStrength = 0.90f)

        val solid = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(200, 150, 120))
        }
        val masked = blender.applyFaceMask(solid, mask)

        for ((idx, pt) in landmarks.asList().withIndex()) {
            val alpha = Color.alpha(masked.getPixel(pt.x.roundToInt(), pt.y.roundToInt()))
            assertEquals("Landmark inti #$idx harus tajam penuh (alpha=255), aktual=$alpha", 255, alpha)
        }

        solid.recycle()
        masked.recycle()
    }

    @Test
    fun faceBlender_featheringAppliedOnlyOnOuterEdgeTransitionZone() {
        val blender = FaceBlender()
        val size = 256
        val landmarks = blender.resolveAlignedLandmarks(size, size, null)
        val mask = blender.buildFaceMask(size, size, landmarks, featherStrength = 0.65f)

        // Sampel garis horizontal dari pusat hidung (x=128) menuju tepi kanan (x=255) pada y=151
        val y = 151
        var sawCoreFull = false
        var sawTransition = false
        var sawOutsideZero = false
        var prev = 1.0f

        for (x in 128 until size) {
            val v = mask[y * size + x]
            assertTrue("Mask harus monoton turun ke arah tepi di x=$x ($v > $prev)", v <= prev + 1e-4f)
            prev = v
            if (v == 1f) sawCoreFull = true
            else if (v in 0.01f..0.99f) sawTransition = true
            else if (v == 0f) sawOutsideZero = true
        }

        assertTrue("Harus memiliki zona inti tajam (1.0)", sawCoreFull)
        assertTrue("Harus memiliki zona transisi feathering tepi (0..1)", sawTransition)
        assertTrue("Harus memiliki zona luar mask murni (0.0)", sawOutsideZero)
    }

    @Test
    fun faceBlender_colorHarmonizationBoundsExtremeShift() {
        val skinColor = Color.rgb(180, 140, 110)
        val swappedFace = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply {
            eraseColor(skinColor)
        }
        val extremeRef = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(20, 20, 250)) // warna referensi sangat ekstrem
        }
        val harmonized = FaceBlender().harmonizeColors(swappedFace, extremeRef, strength = 1.0f)
        val noseAfter = harmonized.getPixel(128, 156)

        // Pergeseran warna per-channel harus dibatasi (<= 45) agar warna kulit tidak berubah ekstrem
        assertTrue(abs(Color.red(skinColor) - Color.red(noseAfter)) <= 46)
        assertTrue(abs(Color.green(skinColor) - Color.green(noseAfter)) <= 46)
        assertTrue(abs(Color.blue(skinColor) - Color.blue(noseAfter)) <= 46)

        harmonized.recycle()
        swappedFace.recycle()
        extremeRef.recycle()
    }

    @Test
    fun explicitLandmarks_toPixelLandmarks_preservesOutOfBoundsCoordinates_neg002And108() {
        val norm = NormalizedLandmarks(
            FaceLandmarks(
                leftEye = Point2D(-0.02f, 0.40f),
                rightEye = Point2D(1.08f, 0.42f),
                noseTip = Point2D(0.50f, 0.60f),
                mouthLeft = Point2D(0.30f, -0.02f),
                mouthRight = Point2D(0.70f, 1.08f),
            ),
        )
        val dummyPipeline = FaceSwapPipeline(
            faceDetectionEngine = object : FaceDetectionEngine {
                override suspend fun detectFaces(bitmap: Bitmap, roleLabel: String, preferredProvider: com.example.domain.model.ExecutionProvider) =
                    throw UnsupportedOperationException()
            },
            faceAlignmentEngine = object : FaceAlignmentEngine {
                override suspend fun detectLandmarks(bitmap: Bitmap, faceBox: com.example.domain.model.FaceBox, preferredProvider: com.example.domain.model.ExecutionProvider) =
                    throw UnsupportedOperationException()
                override suspend fun alignFace(bitmap: Bitmap, landmarks: FaceLandmarks, outputSize: Int) =
                    throw UnsupportedOperationException()
            },
            arcFaceEmbeddingEngine = object : com.example.ai.ArcFaceEmbeddingEngine {
                override suspend fun extractEmbedding(sourceAligned112: Bitmap, preferredProvider: com.example.domain.model.ExecutionProvider) =
                    throw UnsupportedOperationException()
            },
            crossFaceConverter = object : com.example.ai.CrossFaceEmbeddingConverter {
                override suspend fun convertEmbedding(arcFaceEmbedding: FloatArray, preferredProvider: com.example.domain.model.ExecutionProvider) =
                    throw UnsupportedOperationException()
            },
            ghostFaceSwapEngine = GhostFaceSwapEngine(ModelManager(tempFolder.newFolder("m2b3"), { "{}" }), OrtSessionFactory()),
            imageTransformation = ImageTransformation(),
            faceBlender = FaceBlender(),
        )

        val width = 1000
        val height = 800
        val px = dummyPipeline.toPixelLandmarks(norm, width, height)

        // Tidak boleh salah dianggap piksel mentah & nilai di luar batas harus dipertahankan utuh
        assertEquals(-20f, px.value.leftEye.x, 0.01f)
        assertEquals(1080f, px.value.rightEye.x, 0.01f)
        assertEquals(500f, px.value.noseTip.x, 0.01f)
        assertEquals(-16f, px.value.mouthLeft.y, 0.01f)
        assertEquals(864f, px.value.mouthRight.y, 0.01f)

        // Clipping hanya terjadi ketika clippedToImage() dipanggil secara eksplisit
        val clipped = px.clippedToImage(width, height)
        assertEquals(0f, clipped.value.leftEye.x, 0.01f)
        assertEquals(999f, clipped.value.rightEye.x, 0.01f)
        assertEquals(0f, clipped.value.mouthLeft.y, 0.01f)
        assertEquals(799f, clipped.value.mouthRight.y, 0.01f)
    }
}
