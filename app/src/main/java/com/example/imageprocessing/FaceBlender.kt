package com.example.imageprocessing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import com.example.common.AppConstants
import com.example.domain.model.AlignedFace
import com.example.domain.model.FaceLandmarks
import com.example.domain.model.Point2D
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Menggabungkan wajah hasil swap kembali ke foto tujuan pada resolusi ASLI
 * menggunakan mask wajah anatomis berbasis landmark, harmonisasi warna hanya pada
 * area wajah valid (mengecualikan background, rambut/hijab, pakaian, dan padding),
 * serta feathering halus khusus di zona tepi wajah agar area inti tetap tajam.
 */
class FaceBlender {

    fun harmonizeColors(
        sourceFace: Bitmap,
        referenceFace: Bitmap,
        strength: Float = 0.75f,
        alignment: AlignedFace? = null,
        faceMask: FloatArray? = null,
    ): Bitmap {
        val factor = strength.coerceIn(0f, 1f)
        if (factor == 0f) return sourceFace

        val width = sourceFace.width
        val height = sourceFace.height
        val pixelCount = width * height
        val srcPixels = IntArray(pixelCount)
        sourceFace.getPixels(srcPixels, 0, width, 0, 0, width, height)

        val refScaled = if (referenceFace.width == width && referenceFace.height == height) {
            referenceFace
        } else {
            Bitmap.createScaledBitmap(referenceFace, width, height, true)
        }
        val refPixels = IntArray(pixelCount)
        refScaled.getPixels(refPixels, 0, width, 0, 0, width, height)
        if (refScaled !== referenceFace) refScaled.recycle()

        val mask = if (faceMask != null && faceMask.size == pixelCount) {
            faceMask
        } else {
            val landmarks = resolveAlignedLandmarks(width, height, alignment)
            buildFaceMask(width, height, landmarks, featherStrength = 0.50f)
        }

        // Ambil statistik warna hanya dari area wajah inti yang valid (opaque di kedua bitmap)
        val srcStats = computeMaskedChannelStats(srcPixels, refPixels, mask, minMask = 0.75f)
            ?: computeMaskedChannelStats(srcPixels, refPixels, mask, minMask = 0.10f)
            ?: return sourceFace.copy(Bitmap.Config.ARGB_8888, false)
        val refStats = computeMaskedChannelStats(refPixels, srcPixels, mask, minMask = 0.75f)
            ?: computeMaskedChannelStats(refPixels, srcPixels, mask, minMask = 0.10f)
            ?: return sourceFace.copy(Bitmap.Config.ARGB_8888, false)

        val outPixels = IntArray(pixelCount)
        for (i in srcPixels.indices) {
            val px = srcPixels[i]
            val a = Color.alpha(px)
            val m = mask[i]
            if (m <= 0f || a == 0) {
                outPixels[i] = px
            } else {
                val localFactor = (factor * m).toDouble()
                val r = adjustChannel(Color.red(px), srcStats.meanR, srcStats.stdR, refStats.meanR, refStats.stdR, localFactor)
                val g = adjustChannel(Color.green(px), srcStats.meanG, srcStats.stdG, refStats.meanG, refStats.stdG, localFactor)
                val b = adjustChannel(Color.blue(px), srcStats.meanB, srcStats.stdB, refStats.meanB, refStats.stdB, localFactor)
                outPixels[i] = Color.argb(a, r, g, b)
            }
        }

        return Bitmap.createBitmap(outPixels, width, height, Bitmap.Config.ARGB_8888)
    }

    fun blendBackOntoOriginal(
        originalFullRes: Bitmap,
        swappedAlignedFace: Bitmap,
        alignment: AlignedFace,
        featherStrength: Float = 0.65f,
    ): Bitmap {
        val result = originalFullRes.copy(Bitmap.Config.ARGB_8888, true)
        val landmarks = resolveAlignedLandmarks(
            swappedAlignedFace.width,
            swappedAlignedFace.height,
            alignment,
        )
        val mask = buildFaceMask(
            width = swappedAlignedFace.width,
            height = swappedAlignedFace.height,
            alignedLandmarks = landmarks,
            featherStrength = featherStrength,
        )
        val maskedFace = applyFaceMask(swappedAlignedFace, mask)

        val inv = alignment.inverseMatrix
        val matrix = Matrix().apply {
            setValues(
                floatArrayOf(
                    inv[0], inv[1], inv[2],
                    inv[3], inv[4], inv[5],
                    0f, 0f, 1f,
                ),
            )
        }

        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(maskedFace, matrix, paint)
        maskedFace.recycle()
        return result
    }

    /**
     * Membangun mask wajah anatomis (bukan lingkaran penuh) berdasarkan 5 titik landmark
     * yang sudah diproyeksikan ke ruang crop wajah:
     * - Zona inti (mata, hidung, mulut) selalu bernilai 1.0f (tajam, tanpa ghosting/double exposure).
     * - Feathering smoothstep hanya diterapkan di pita transisi tepi luar wajah.
     * - Seluruh area di luar mask bernilai tepat 0.0f sehingga background/hijab/baju target utuh.
     */
    internal fun buildFaceMask(
        width: Int,
        height: Int,
        alignedLandmarks: FaceLandmarks,
        featherStrength: Float = 0.65f,
    ): FloatArray {
        val mask = FloatArray(width * height)
        if (width <= 0 || height <= 0) return mask

        val leftEye = alignedLandmarks.leftEye
        val rightEye = alignedLandmarks.rightEye
        val mouthMid = Point2D(
            x = (alignedLandmarks.mouthLeft.x + alignedLandmarks.mouthRight.x) * 0.5f,
            y = (alignedLandmarks.mouthLeft.y + alignedLandmarks.mouthRight.y) * 0.5f,
        )
        val eyeMid = Point2D(
            x = (leftEye.x + rightEye.x) * 0.5f,
            y = (leftEye.y + rightEye.y) * 0.5f,
        )

        val dx = rightEye.x - leftEye.x
        val dy = rightEye.y - leftEye.y
        val eyeDist = hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(minOf(width, height) * 0.1f)

        // Vektor basis lokal wajah: u = kiri->kanan mata, v = atas->bawah menuju mulut
        val ux = dx / eyeDist
        val uy = dy / eyeDist
        var vx = -uy
        var vy = ux
        val toMouthX = mouthMid.x - eyeMid.x
        val toMouthY = mouthMid.y - eyeMid.y
        val rawEyeToMouth = toMouthX * vx + toMouthY * vy
        if (rawEyeToMouth < 0f) {
            vx = -vx
            vy = -vy
        }
        val eyeToMouth = kotlin.math.abs(rawEyeToMouth).coerceAtLeast(eyeDist * 0.7f)

        // Pusat geometri wajah (sedikit di atas ujung hidung, bukan tengah persegi crop)
        val centerX = eyeMid.x + vx * (eyeToMouth * 0.42f)
        val centerY = eyeMid.y + vy * (eyeToMouth * 0.42f)

        // Radius anatomis: dahi/pelipis sedikit melebar, rahang/dagu meruncing halus
        val rxBase = eyeDist * 1.15f
        val ryTop = eyeToMouth * 1.15f
        val ryBottom = eyeToMouth * 1.10f

        // Zona feathering hanya di pita luar (0.05..0.25 dari radius), menjamin inti mata/hidung/mulut = 1.0f
        val featherWidth = (featherStrength.coerceIn(0.05f, 0.90f) * 0.28f).coerceIn(0.05f, 0.25f)
        val innerEdge = 1f - featherWidth

        for (y in 0 until height) {
            val py = y + 0.5f - centerY
            val rowOffset = y * width
            for (x in 0 until width) {
                val px = x + 0.5f - centerX
                val u = px * ux + py * uy
                val v = px * vx + py * vy

                val ry = if (v < 0f) ryTop else ryBottom
                val vNorm = (v / ry).coerceIn(-1.5f, 1.5f)
                val taper = if (v < 0f) {
                    1f - 0.08f * vNorm * vNorm
                } else {
                    1f - 0.22f * vNorm * vNorm
                }
                val rx = (rxBase * taper).coerceAtLeast(eyeDist * 0.35f)

                val normU = u / rx
                val normV = v / ry
                val d = sqrt(normU * normU + normV * normV)

                val alpha = when {
                    d <= innerEdge -> 1f
                    d >= 1f -> 0f
                    else -> {
                        val t = (1f - d) / (1f - innerEdge)
                        t * t * (3f - 2f * t) // smoothstep
                    }
                }
                mask[rowOffset + x] = alpha
            }
        }
        return mask
    }

    internal fun applyFaceMask(faceBitmap: Bitmap, mask: FloatArray): Bitmap {
        val w = faceBitmap.width
        val h = faceBitmap.height
        val pixels = IntArray(w * h)
        faceBitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val px = pixels[i]
            val srcA = Color.alpha(px)
            val m = mask[i].coerceIn(0f, 1f)
            val outA = (srcA * m).roundToInt().coerceIn(0, 255)
            pixels[i] = if (outA == 0) {
                Color.TRANSPARENT
            } else {
                (outA shl 24) or (px and 0x00FFFFFF)
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    internal fun resolveAlignedLandmarks(
        width: Int,
        height: Int,
        alignment: AlignedFace?,
    ): FaceLandmarks {
        if (alignment != null && alignment.transformMatrix.size == 6) {
            val scaleX = width.toFloat() / alignment.targetWidth.coerceAtLeast(1).toFloat()
            val scaleY = height.toFloat() / alignment.targetHeight.coerceAtLeast(1).toFloat()
            val m = alignment.transformMatrix
            fun proj(p: Point2D): Point2D {
                val tx = m[0] * p.x + m[1] * p.y + m[2]
                val ty = m[3] * p.x + m[4] * p.y + m[5]
                return Point2D(tx * scaleX, ty * scaleY)
            }
            val projected = FaceLandmarks(
                leftEye = proj(alignment.sourceLandmarks.leftEye),
                rightEye = proj(alignment.sourceLandmarks.rightEye),
                noseTip = proj(alignment.sourceLandmarks.noseTip),
                mouthLeft = proj(alignment.sourceLandmarks.mouthLeft),
                mouthRight = proj(alignment.sourceLandmarks.mouthRight),
            )
            val allFinite = projected.asList().all { it.x.isFinite() && it.y.isFinite() }
            if (allFinite) {
                val eyeDist = hypot(
                    (projected.rightEye.x - projected.leftEye.x).toDouble(),
                    (projected.rightEye.y - projected.leftEye.y).toDouble(),
                ).toFloat()
                val eyeMidX = (projected.leftEye.x + projected.rightEye.x) * 0.5f
                val eyeMidY = (projected.leftEye.y + projected.rightEye.y) * 0.5f
                val minSide = minOf(width, height).toFloat()
                val validGeom = eyeDist in (minSide * 0.12f)..(minSide * 0.85f) &&
                    eyeMidX in 0f..width.toFloat() &&
                    eyeMidY in 0f..height.toFloat()
                if (validGeom) return projected
            }
        }
        return canonicalV1Landmarks(width, height)
    }

    private fun canonicalV1Landmarks(width: Int, height: Int): FaceLandmarks {
        val t = AppConstants.ARCFACE_112_V1_TEMPLATE
        val w = width.toFloat()
        val h = height.toFloat()
        return FaceLandmarks(
            leftEye = Point2D(t[0].first * w, t[0].second * h),
            rightEye = Point2D(t[1].first * w, t[1].second * h),
            noseTip = Point2D(t[2].first * w, t[2].second * h),
            mouthLeft = Point2D(t[3].first * w, t[3].second * h),
            mouthRight = Point2D(t[4].first * w, t[4].second * h),
        )
    }

    private data class RgbStats(
        val meanR: Double,
        val stdR: Double,
        val meanG: Double,
        val stdG: Double,
        val meanB: Double,
        val stdB: Double,
    )

    private fun computeMaskedChannelStats(
        pixels: IntArray,
        otherPixels: IntArray,
        mask: FloatArray,
        minMask: Float,
    ): RgbStats? {
        var count = 0
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        for (i in pixels.indices) {
            if (mask[i] < minMask) continue
            val px = pixels[i]
            val opx = otherPixels[i]
            if (Color.alpha(px) < 128 || Color.alpha(opx) < 128) continue
            sumR += Color.red(px)
            sumG += Color.green(px)
            sumB += Color.blue(px)
            count++
        }
        if (count == 0) return null
        val n = count.toDouble()
        val meanR = sumR / n
        val meanG = sumG / n
        val meanB = sumB / n

        var varR = 0.0
        var varG = 0.0
        var varB = 0.0
        for (i in pixels.indices) {
            if (mask[i] < minMask) continue
            val px = pixels[i]
            val opx = otherPixels[i]
            if (Color.alpha(px) < 128 || Color.alpha(opx) < 128) continue
            val dr = Color.red(px) - meanR
            val dg = Color.green(px) - meanG
            val db = Color.blue(px) - meanB
            varR += dr * dr
            varG += dg * dg
            varB += db * db
        }

        return RgbStats(
            meanR = meanR,
            stdR = max(sqrt(varR / n), 1.0),
            meanG = meanG,
            stdG = max(sqrt(varG / n), 1.0),
            meanB = meanB,
            stdB = max(sqrt(varB / n), 1.0),
        )
    }

    private fun adjustChannel(
        value: Int,
        srcMean: Double,
        srcStd: Double,
        refMean: Double,
        refStd: Double,
        factor: Double,
    ): Int {
        // Batasi rasio kontras & pergeseran rata-rata agar warna kulit tidak berubah ekstrem
        val clampedRatio = (refStd / srcStd).coerceIn(0.65, 1.45)
        val clampedMeanShift = (refMean - srcMean).coerceIn(-45.0, 45.0)
        val transferred = ((value - srcMean) * clampedRatio) + srcMean + clampedMeanShift
        val blended = value * (1.0 - factor) + transferred * factor
        return blended.roundToInt().coerceIn(0, 255)
    }
}
