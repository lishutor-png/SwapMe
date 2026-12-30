package com.example.imageprocessing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import com.example.domain.model.AlignedFace
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Menggabungkan wajah hasil swap kembali ke foto tujuan pada resolusi ASLI
 * menggunakan color harmonization (penyelarasan rata-rata & simpangan baku warna)
 * serta feather mask alpha blending tanpa crop permanen pada foto asli.
 */
class FaceBlender {

    fun harmonizeColors(
        sourceFace: Bitmap,
        referenceFace: Bitmap,
        strength: Float = 0.75f,
    ): Bitmap {
        val factor = strength.coerceIn(0f, 1f)
        if (factor == 0f) return sourceFace

        val width = sourceFace.width
        val height = sourceFace.height
        val srcPixels = IntArray(width * height)
        sourceFace.getPixels(srcPixels, 0, width, 0, 0, width, height)

        val refScaled = if (referenceFace.width == width && referenceFace.height == height) {
            referenceFace
        } else {
            Bitmap.createScaledBitmap(referenceFace, width, height, true)
        }
        val refPixels = IntArray(width * height)
        refScaled.getPixels(refPixels, 0, width, 0, 0, width, height)
        if (refScaled !== referenceFace) refScaled.recycle()

        val srcStats = computeChannelStats(srcPixels)
        val refStats = computeChannelStats(refPixels)

        val outPixels = IntArray(srcPixels.size)
        for (i in srcPixels.indices) {
            val px = srcPixels[i]
            val a = Color.alpha(px)
            val r = adjustChannel(Color.red(px), srcStats.meanR, srcStats.stdR, refStats.meanR, refStats.stdR, factor)
            val g = adjustChannel(Color.green(px), srcStats.meanG, srcStats.stdG, refStats.meanG, refStats.stdG, factor)
            val b = adjustChannel(Color.blue(px), srcStats.meanB, srcStats.stdB, refStats.meanB, refStats.stdB, factor)
            outPixels[i] = Color.argb(a, r, g, b)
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
        val maskedFace = applySoftFeatherMask(swappedAlignedFace, featherStrength)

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

    private fun applySoftFeatherMask(faceBitmap: Bitmap, featherStrength: Float): Bitmap {
        val w = faceBitmap.width
        val h = faceBitmap.height
        val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawBitmap(faceBitmap, 0f, 0f, null)

        val radius = max(w, h) * 0.48f
        val innerStop = (1f - featherStrength.coerceIn(0.1f, 0.9f)).coerceIn(0.15f, 0.85f)
        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w / 2f,
                h / 2f,
                radius,
                intArrayOf(Color.WHITE, Color.WHITE, Color.TRANSPARENT),
                floatArrayOf(0f, innerStop, 1f),
                Shader.TileMode.CLAMP,
            )
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), maskPaint)
        return output
    }

    private data class RgbStats(
        val meanR: Double,
        val stdR: Double,
        val meanG: Double,
        val stdG: Double,
        val meanB: Double,
        val stdB: Double,
    )

    private fun computeChannelStats(pixels: IntArray): RgbStats {
        if (pixels.isEmpty()) return RgbStats(0.0, 1.0, 0.0, 1.0, 0.0, 1.0)
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        for (px in pixels) {
            sumR += Color.red(px)
            sumG += Color.green(px)
            sumB += Color.blue(px)
        }
        val n = pixels.size.toDouble()
        val meanR = sumR / n
        val meanG = sumG / n
        val meanB = sumB / n

        var varR = 0.0
        var varG = 0.0
        var varB = 0.0
        for (px in pixels) {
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
        factor: Float,
    ): Int {
        val transferred = ((value - srcMean) * (refStd / srcStd)) + refMean
        val blended = value * (1.0 - factor) + transferred * factor
        return blended.toInt().coerceIn(0, 255)
    }
}
