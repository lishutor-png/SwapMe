package com.example.ai

import android.graphics.Bitmap
import android.graphics.Color
import com.example.common.AppConstants
import com.example.common.AppResult
import com.example.common.SwapMeError
import com.example.imageprocessing.ImageTransformation
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Adapter kontrak resmi berbasis konfigurasi FaceFusion untuk stack:
 * - ArcFace `arcface_w600k_r50.onnx` (Non-Commercial / InsightFace)
 * - CrossFace `crossface_ghost.onnx` (OpenRAIL-M / FaceFusion embedding converter)
 * - GHOST 3 256 `ghost_3_256.onnx` (Apache-2.0 / ai-forever)
 *
 * Seluruh preprocessing & decoder mengacu pada metadata resmi FaceFusion tanpa fallback
 * ke INSwapper atau SimSwap.
 */
object GhostModelAdapter {
    const val ARCFACE_INPUT_SIZE = 112
    const val EMBEDDING_DIM = 512
    const val GHOST_INPUT_SIZE = 256
    const val GHOST_OUTPUT_ELEMENTS = 3 * GHOST_INPUT_SIZE * GHOST_INPUT_SIZE

    val ARCFACE_TEMPLATE = ImageTransformation.AlignmentTemplate.ARCFACE_112_V2
    val GHOST_TEMPLATE = ImageTransformation.AlignmentTemplate.ARCFACE_112_V1

    // FaceFusion GHOST 3 256 normalization constants
    val GHOST_MEAN = floatArrayOf(0.5f, 0.5f, 0.5f)
    val GHOST_STD = floatArrayOf(0.5f, 0.5f, 0.5f)

    /**
     * Mempersiapkan crop 112x112 RGB untuk ArcFace: `(pixel - 127.5) / 127.5` -> `[-1, 1]`, NCHW.
     */
    fun prepareArcFaceInput(bitmap: Bitmap): FloatArray {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return packRgbNchwNormalized(
            srcPixels = pixels,
            srcWidth = bitmap.width,
            srcHeight = bitmap.height,
            targetSize = ARCFACE_INPUT_SIZE,
            mean = GHOST_MEAN,
            std = GHOST_STD,
        )
    }

    /**
     * Mempersiapkan crop target 256x256 RGB untuk GHOST 3 256:
     * mean `[0.5, 0.5, 0.5]`, std `[0.5, 0.5, 0.5]` -> `[-1, 1]`, NCHW.
     */
    fun prepareGhostTargetInput(bitmap: Bitmap): FloatArray {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return packRgbNchwNormalized(
            srcPixels = pixels,
            srcWidth = bitmap.width,
            srcHeight = bitmap.height,
            targetSize = GHOST_INPUT_SIZE,
            mean = GHOST_MEAN,
            std = GHOST_STD,
        )
    }

    internal fun packRgbNchwNormalized(
        srcPixels: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        targetSize: Int,
        mean: FloatArray,
        std: FloatArray,
    ): FloatArray {
        val planeSize = targetSize * targetSize
        val nchw = FloatArray(3 * planeSize)
        val scaleX = srcWidth.toFloat() / targetSize.toFloat()
        val scaleY = srcHeight.toFloat() / targetSize.toFloat()
        val inv255 = 1f / 255f

        for (y in 0 until targetSize) {
            val sy = ((y + 0.5f) * scaleY - 0.5f).coerceIn(0f, (srcHeight - 1).coerceAtLeast(0).toFloat())
            val y0 = sy.toInt()
            val y1 = min(y0 + 1, srcHeight - 1)
            val fy = sy - y0
            val wy0 = 1f - fy
            val row0 = y0 * srcWidth
            val row1 = y1 * srcWidth
            val dstRow = y * targetSize

            for (x in 0 until targetSize) {
                val sx = ((x + 0.5f) * scaleX - 0.5f).coerceIn(0f, (srcWidth - 1).coerceAtLeast(0).toFloat())
                val x0 = sx.toInt()
                val x1 = min(x0 + 1, srcWidth - 1)
                val fx = sx - x0
                val wx0 = 1f - fx

                val c00 = srcPixels[row0 + x0]
                val c01 = srcPixels[row0 + x1]
                val c10 = srcPixels[row1 + x0]
                val c11 = srcPixels[row1 + x1]

                val w00 = wy0 * wx0
                val w01 = wy0 * fx
                val w10 = fy * wx0
                val w11 = fy * fx

                val r = (((c00 shr 16) and 0xFF) * w00) + (((c01 shr 16) and 0xFF) * w01) +
                    (((c10 shr 16) and 0xFF) * w10) + (((c11 shr 16) and 0xFF) * w11)
                val g = (((c00 shr 8) and 0xFF) * w00) + (((c01 shr 8) and 0xFF) * w01) +
                    (((c10 shr 8) and 0xFF) * w10) + (((c11 shr 8) and 0xFF) * w11)
                val b = ((c00 and 0xFF) * w00) + ((c01 and 0xFF) * w01) +
                    ((c10 and 0xFF) * w10) + ((c11 and 0xFF) * w11)

                val idx = dstRow + x
                nchw[idx] = ((r * inv255) - mean[0]) / std[0]
                nchw[planeSize + idx] = ((g * inv255) - mean[1]) / std[1]
                nchw[2 * planeSize + idx] = ((b * inv255) - mean[2]) / std[2]
            }
        }
        return nchw
    }

    /**
     * Memvalidasi & menormalisasi L2 vektor embedding 512-dim sementara di RAM.
     */
    fun validateAndNormalizeEmbedding(
        raw: FloatArray,
        modelId: String,
    ): AppResult<FloatArray> {
        if (raw.size != EMBEDDING_DIM) {
            return AppResult.Failure(
                SwapMeError.ModelIncompatible(
                    modelId = modelId,
                    reason = "Dimensi embedding tidak sesuai. Diharapkan $EMBEDDING_DIM, ditemukan ${raw.size}.",
                ),
            )
        }
        var sumSq = 0.0
        for (v in raw) {
            if (!v.isFinite()) {
                return AppResult.Failure(
                    SwapMeError.InferenceFailed(
                        stage = "Embedding ($modelId)",
                        detail = "Nilai embedding non-finite terdeteksi.",
                    ),
                )
            }
            sumSq += v.toDouble() * v.toDouble()
        }
        val norm = sqrt(sumSq)
        if (norm < 1e-8) {
            return AppResult.Failure(
                SwapMeError.InferenceFailed(
                    stage = "Embedding ($modelId)",
                    detail = "Vektor embedding bernilai nol/kosong.",
                ),
            )
        }
        val normalized = FloatArray(EMBEDDING_DIM)
        val invNorm = (1.0 / norm).toFloat()
        for (i in raw.indices) {
            normalized[i] = raw[i] * invNorm
        }
        return AppResult.Success(normalized)
    }

    /**
     * Mendekode output tensor `[1, 3, 256, 256]` GHOST (RGB `[-1, 1]`) menjadi array ARGB piksel valid.
     * Memastikan output tidak kosong, bernilai finite, dan berada pada rentang piksel [0..255].
     */
    fun decodeGhostOutputToArgbPixels(outputTensor: FloatArray): AppResult<IntArray> {
        if (outputTensor.size != GHOST_OUTPUT_ELEMENTS) {
            return AppResult.Failure(
                SwapMeError.ModelIncompatible(
                    modelId = AppConstants.MODEL_ID_SWAPPER,
                    reason = "Ukuran output GHOST 3 256 tidak sesuai. Diharapkan $GHOST_OUTPUT_ELEMENTS elemen ([1, 3, 256, 256]), ditemukan ${outputTensor.size}.",
                ),
            )
        }

        val planeSize = GHOST_INPUT_SIZE * GHOST_INPUT_SIZE
        val pixels = IntArray(planeSize)
        var nonZeroCount = 0
        for (i in 0 until planeSize) {
            val rf = outputTensor[i]
            val gf = outputTensor[planeSize + i]
            val bf = outputTensor[2 * planeSize + i]
            if (!rf.isFinite() || !gf.isFinite() || !bf.isFinite()) {
                return AppResult.Failure(
                    SwapMeError.InferenceFailed(
                        stage = "Decode GHOST 3 256",
                        detail = "Output tensor mengandung nilai NaN/Infinity pada piksel #$i.",
                    ),
                )
            }
            val r = (((rf * GHOST_STD[0]) + GHOST_MEAN[0]) * 255f).toInt().coerceIn(0, 255)
            val g = (((gf * GHOST_STD[1]) + GHOST_MEAN[1]) * 255f).toInt().coerceIn(0, 255)
            val b = (((bf * GHOST_STD[2]) + GHOST_MEAN[2]) * 255f).toInt().coerceIn(0, 255)
            if (r > 0 || g > 0 || b > 0) nonZeroCount++
            pixels[i] = Color.argb(255, r, g, b)
        }
        if (nonZeroCount == 0) {
            return AppResult.Failure(
                SwapMeError.InferenceFailed(
                    stage = "Decode GHOST 3 256",
                    detail = "Output wajah hasil swap kosong (seluruh piksel hitam).",
                ),
            )
        }
        return AppResult.Success(pixels)
    }

    fun decodeGhostOutputToBitmap(outputTensor: FloatArray): AppResult<Bitmap> {
        val pixelsRes = decodeGhostOutputToArgbPixels(outputTensor)
        if (pixelsRes is AppResult.Failure) return pixelsRes
        val pixels = (pixelsRes as AppResult.Success).data
        return try {
            val bmp = Bitmap.createBitmap(
                pixels,
                GHOST_INPUT_SIZE,
                GHOST_INPUT_SIZE,
                Bitmap.Config.ARGB_8888,
            )
            AppResult.Success(bmp)
        } catch (oom: OutOfMemoryError) {
            AppResult.Failure(SwapMeError.OutOfMemory(cause = oom))
        }
    }
}
