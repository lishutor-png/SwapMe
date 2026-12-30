package com.example.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.example.common.AppConstants
import com.example.common.AppResult
import com.example.common.SwapMeError
import com.example.domain.model.DetailedFaceLandmarks
import com.example.domain.model.FaceBox
import com.example.domain.model.FaceLandmarks
import com.example.domain.model.Point2D
import kotlin.math.max
import kotlin.math.sign

/**
 * Transformasi crop persegi di sekitar bounding box wajah untuk 2DFAN4
 * beserta pemetaan balik dari koordinat heatmap 64x64 ke koordinat gambar asli (0f..1f).
 */
data class FanCropTransform(
    val originalWidth: Int,
    val originalHeight: Int,
    val cropLeftPx: Float,
    val cropTopPx: Float,
    val cropSidePx: Float,
    val heatmapSize: Int = Fan2D4Decoder.HEATMAP_SIZE,
) {
    fun heatmapToNormalizedPoint(hx: Float, hy: Float): Point2D {
        val origX = cropLeftPx + ((hx + 0.5f) / heatmapSize.toFloat()) * cropSidePx
        val origY = cropTopPx + ((hy + 0.5f) / heatmapSize.toFloat()) * cropSidePx
        return Point2D(
            x = (origX / originalWidth.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f),
            y = (origY / originalHeight.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f),
        )
    }

    companion object {
        fun fromFaceBox(
            faceBox: FaceBox,
            originalWidth: Int,
            originalHeight: Int,
            expansionFactor: Float = 1.35f,
        ): FanCropTransform {
            val safeW = originalWidth.coerceAtLeast(1)
            val safeH = originalHeight.coerceAtLeast(1)
            val cx = faceBox.centerX * safeW
            val cy = faceBox.centerY * safeH
            val side = max(faceBox.width * safeW, faceBox.height * safeH) * expansionFactor
            val safeSide = side.coerceAtLeast(16f)
            return FanCropTransform(
                originalWidth = safeW,
                originalHeight = safeH,
                cropLeftPx = cx - safeSide / 2f,
                cropTopPx = cy - safeSide / 2f,
                cropSidePx = safeSide,
            )
        }
    }
}

/**
 * Preprocessor dan decoder heatmap 68 titik landmark untuk 2DFAN4 (`2dfan4.onnx`).
 *
 * Spesifikasi:
 * - Upstream: 1adrianb/face-alignment (BSD-2-Clause License).
 * - Input: `[1, 3, 256, 256]` float32 NCHW, format **RGB**, normalisasi **[0..1]** (`/ 255f`).
 * - Output heatmap: `[1, 68, 64, 64]` float32.
 * - Jika shape output berbeda, mengembalikan MODEL_INCOMPATIBLE secara jujur tanpa menebak.
 */
object Fan2D4Decoder {
    const val INPUT_WIDTH = 256
    const val INPUT_HEIGHT = 256
    const val NUM_LANDMARKS = 68
    const val HEATMAP_SIZE = 64
    const val EXPECTED_OUTPUT_ELEMENTS = NUM_LANDMARKS * HEATMAP_SIZE * HEATMAP_SIZE // 278,528

    fun preprocess(
        bitmap: Bitmap,
        faceBox: FaceBox,
    ): Pair<FloatArray, FanCropTransform> {
        val transform = FanCropTransform.fromFaceBox(faceBox, bitmap.width, bitmap.height)
        val cropBitmap = Bitmap.createBitmap(INPUT_WIDTH, INPUT_HEIGHT, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(INPUT_WIDTH * INPUT_HEIGHT)
        try {
            val canvas = Canvas(cropBitmap)
            canvas.drawColor(Color.BLACK)

            // Hitung area irisan valid di dalam batas gambar asli untuk menghindari stretch pada tepi foto
            val srcLeft = transform.cropLeftPx.coerceIn(0f, bitmap.width.toFloat())
            val srcTop = transform.cropTopPx.coerceIn(0f, bitmap.height.toFloat())
            val srcRight = (transform.cropLeftPx + transform.cropSidePx).coerceIn(0f, bitmap.width.toFloat())
            val srcBottom = (transform.cropTopPx + transform.cropSidePx).coerceIn(0f, bitmap.height.toFloat())

            if (srcRight > srcLeft && srcBottom > srcTop) {
                val scale = INPUT_WIDTH.toFloat() / transform.cropSidePx
                val dstRect = RectF(
                    (srcLeft - transform.cropLeftPx) * scale,
                    (srcTop - transform.cropTopPx) * scale,
                    (srcRight - transform.cropLeftPx) * scale,
                    (srcBottom - transform.cropTopPx) * scale,
                )
                val srcRect = Rect(
                    srcLeft.toInt(),
                    srcTop.toInt(),
                    srcRight.toInt(),
                    srcBottom.toInt(),
                )
                val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(bitmap, srcRect, dstRect, paint)
            }
            cropBitmap.getPixels(pixels, 0, INPUT_WIDTH, 0, 0, INPUT_WIDTH, INPUT_HEIGHT)
        } finally {
            cropBitmap.recycle()
        }

        val planeSize = INPUT_WIDTH * INPUT_HEIGHT
        val nchw = FloatArray(3 * planeSize)
        val inv255 = 1f / 255f
        for (i in 0 until planeSize) {
            val argb = pixels[i]
            nchw[i] = ((argb shr 16) and 0xFF) * inv255
            nchw[planeSize + i] = ((argb shr 8) and 0xFF) * inv255
            nchw[2 * planeSize + i] = (argb and 0xFF) * inv255
        }
        return nchw to transform
    }

    /**
     * Mendekode tensor heatmap datar `[1, 68, 64, 64]` menjadi 68 titik landmark ter-normalisasi
     * dan menurunkan 5 titik landmark kanonik untuk similarity alignment.
     */
    fun decodeHeatmaps(
        heatmaps: FloatArray,
        transform: FanCropTransform,
    ): AppResult<DetailedFaceLandmarks> {
        if (heatmaps.size != EXPECTED_OUTPUT_ELEMENTS) {
            return AppResult.Failure(
                SwapMeError.ModelIncompatible(
                    modelId = AppConstants.MODEL_ID_LANDMARKER,
                    reason = "Ukuran output heatmap 2DFAN4 tidak sesuai. Diharapkan $EXPECTED_OUTPUT_ELEMENTS elemen ([1, 68, 64, 64]), ditemukan ${heatmaps.size}.",
                ),
            )
        }

        val hSize = HEATMAP_SIZE
        val channelStride = hSize * hSize
        val points = ArrayList<Point2D>(NUM_LANDMARKS)

        for (k in 0 until NUM_LANDMARKS) {
            val base = k * channelStride
            var bestVal = Float.NEGATIVE_INFINITY
            var bestX = 0
            var bestY = 0

            for (y in 0 until hSize) {
                val rowBase = base + y * hSize
                for (x in 0 until hSize) {
                    val v = heatmaps[rowBase + x]
                    if (v > bestVal) {
                        bestVal = v
                        bestX = x
                        bestY = y
                    }
                }
            }

            if (!bestVal.isFinite()) {
                return AppResult.Failure(
                    SwapMeError.InferenceFailed(
                        stage = "Alignment Landmark (2DFAN4)",
                        detail = "Nilai heatmap non-finite pada titik landmark #$k.",
                    ),
                )
            }

            // Sub-pixel quarter-step refinement sesuai standar FAN
            var refinedX = bestX.toFloat()
            var refinedY = bestY.toFloat()
            if (bestX in 1 until (hSize - 1)) {
                val diffX = heatmaps[base + bestY * hSize + (bestX + 1)] -
                    heatmaps[base + bestY * hSize + (bestX - 1)]
                refinedX += sign(diffX) * 0.25f
            }
            if (bestY in 1 until (hSize - 1)) {
                val diffY = heatmaps[base + (bestY + 1) * hSize + bestX] -
                    heatmaps[base + (bestY - 1) * hSize + bestX]
                refinedY += sign(diffY) * 0.25f
            }

            points.add(transform.heatmapToNormalizedPoint(refinedX, refinedY))
        }

        return AppResult.Success(
            DetailedFaceLandmarks(
                landmarks68 = points,
                fivePointLandmarks = extractFivePointLandmarks(points),
            ),
        )
    }

    /**
     * Mengekstrak 5 titik kanonik (leftEye, rightEye, noseTip, mouthLeft, mouthRight)
     * dari topologi iBUG-68.
     */
    fun extractFivePointLandmarks(points68: List<Point2D>): FaceLandmarks {
        require(points68.size == NUM_LANDMARKS) { "Dibutuhkan tepat 68 landmark, diterima ${points68.size}." }
        return FaceLandmarks(
            leftEye = meanPoint(points68.subList(36, 42)),
            rightEye = meanPoint(points68.subList(42, 48)),
            noseTip = points68[30],
            mouthLeft = points68[48],
            mouthRight = points68[54],
        )
    }

    private fun meanPoint(pts: List<Point2D>): Point2D {
        var sumX = 0f
        var sumY = 0f
        for (p in pts) {
            sumX += p.x
            sumY += p.y
        }
        val n = pts.size.coerceAtLeast(1).toFloat()
        return Point2D(sumX / n, sumY / n)
    }
}
