package com.example.ai

import android.graphics.Bitmap
import com.example.common.AppConstants
import com.example.common.AppResult
import com.example.common.SwapMeError
import com.example.domain.model.FaceBox
import com.example.domain.model.FaceLandmarks
import com.example.domain.model.Point2D
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Informasi transformasi letterbox untuk memetakan ulang koordinat deteksi YuNet
 * kembali ke resolusi gambar asli secara presisi tanpa crop permanen.
 */
data class YuNetLetterboxTransform(
    val inputWidth: Int,
    val inputHeight: Int,
    val originalWidth: Int,
    val originalHeight: Int,
    val scale: Float,
    val scaledWidth: Int,
    val scaledHeight: Int,
) {
    fun toNormalizedPoint(xInput: Float, yInput: Float): Point2D {
        val origX = xInput / scale
        val origY = yInput / scale
        return Point2D(
            x = (origX / originalWidth.toFloat()).coerceIn(0f, 1f),
            y = (origY / originalHeight.toFloat()).coerceIn(0f, 1f),
        )
    }

    companion object {
        fun compute(
            originalWidth: Int,
            originalHeight: Int,
            inputWidth: Int = YuNetDecoder.INPUT_WIDTH,
            inputHeight: Int = YuNetDecoder.INPUT_HEIGHT,
        ): YuNetLetterboxTransform {
            val safeW = originalWidth.coerceAtLeast(1)
            val safeH = originalHeight.coerceAtLeast(1)
            val scale = min(inputWidth.toFloat() / safeW, inputHeight.toFloat() / safeH)
            return YuNetLetterboxTransform(
                inputWidth = inputWidth,
                inputHeight = inputHeight,
                originalWidth = safeW,
                originalHeight = safeH,
                scale = scale,
                scaledWidth = (safeW * scale).roundToInt().coerceIn(1, inputWidth),
                scaledHeight = (safeH * scale).roundToInt().coerceIn(1, inputHeight),
            )
        }
    }
}

/**
 * Preprocessor dan decoder resmi untuk model OpenCV Zoo YuNet (`face_detection_yunet_2023mar.onnx`, MIT).
 *
 * Spesifikasi terverifikasi:
 * - Input tensor `input`: float32 NCHW `[1, 3, 640, 640]`, format **BGR**, rentang nilai mentah **[0..255]**
 *   (tanpa pengurangan mean dan tanpa pembagian 255).
 * - Output tensor multi-skala stride {8, 16, 32}:
 *   `cls_{s}` [1, N, 1], `obj_{s}` [1, N, 1], `bbox_{s}` [1, N, 4], `kps_{s}` [1, N, 10].
 * - `cls` dan `obj` sudah melewati Sigmoid di dalam graph ONNX -> score = sqrt(cls * obj).
 * - Decoding anchor (row r, col c, stride s):
 *   cx = (c + bbox[0]) * s, cy = (r + bbox[1]) * s,
 *   w = exp(bbox[2]) * s, h = exp(bbox[3]) * s.
 * - Urutan 5 keypoint OpenCV YuNet (perspektif subjek):
 *   RightEye subjek / kiri gambar (0), LeftEye subjek / kanan gambar (1), NoseTip (2),
 *   RightMouth subjek / kiri gambar (3), LeftMouth subjek / kanan gambar (4).
 *   Dipetakan ke urutan kanonik SwapMe (perspektif gambar, selaras ARCFACE_112_V1/V2):
 *   leftEye (kiri gambar), rightEye (kanan gambar), noseTip, mouthLeft (kiri gambar), mouthRight (kanan gambar).
 */
object YuNetDecoder {
    const val MODEL_ARCHITECTURE = "YuNet-2023mar (MIT)"
    const val INPUT_NAME = "input"
    const val INPUT_WIDTH = 640
    const val INPUT_HEIGHT = 640
    val STRIDES = intArrayOf(8, 16, 32)

    val REQUIRED_OUTPUT_NAMES: List<String> = STRIDES.flatMap { s ->
        listOf("cls_$s", "obj_$s", "bbox_$s", "kps_$s")
    }

    /**
     * Membuat tensor NCHW float32 BGR [0..255] dengan letterbox top-left padding 0.
     * Menggunakan interpolasi bilinear langsung dari buffer piksel tanpa alokasi Bitmap 640x640 sementara.
     */
    fun preprocess(
        bitmap: Bitmap,
        inputWidth: Int = INPUT_WIDTH,
        inputHeight: Int = INPUT_HEIGHT,
    ): Pair<FloatArray, YuNetLetterboxTransform> {
        val srcW = bitmap.width
        val srcH = bitmap.height
        val srcPixels = IntArray(srcW * srcH)
        bitmap.getPixels(srcPixels, 0, srcW, 0, 0, srcW, srcH)
        return packBgrNchwWithLetterbox(
            srcPixels = srcPixels,
            srcWidth = srcW,
            srcHeight = srcH,
            inputWidth = inputWidth,
            inputHeight = inputHeight,
        )
    }

    internal fun packBgrNchwWithLetterbox(
        srcPixels: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        inputWidth: Int = INPUT_WIDTH,
        inputHeight: Int = INPUT_HEIGHT,
    ): Pair<FloatArray, YuNetLetterboxTransform> {
        val transform = YuNetLetterboxTransform.compute(
            originalWidth = srcWidth,
            originalHeight = srcHeight,
            inputWidth = inputWidth,
            inputHeight = inputHeight,
        )
        val planeSize = inputWidth * inputHeight
        val nchw = FloatArray(3 * planeSize) // default 0f untuk padding letterbox bawah/kanan

        val dstW = transform.scaledWidth
        val dstH = transform.scaledHeight
        val scaleX = srcWidth.toFloat() / dstW.toFloat()
        val scaleY = srcHeight.toFloat() / dstH.toFloat()

        for (y in 0 until dstH) {
            val sy = ((y + 0.5f) * scaleY - 0.5f).coerceIn(0f, (srcHeight - 1).coerceAtLeast(0).toFloat())
            val y0 = sy.toInt()
            val y1 = min(y0 + 1, srcHeight - 1)
            val fy = sy - y0
            val wy0 = 1f - fy

            val dstRow = y * inputWidth
            val row0 = y0 * srcWidth
            val row1 = y1 * srcWidth

            for (x in 0 until dstW) {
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

                val b = ((c00 and 0xFF) * w00) + ((c01 and 0xFF) * w01) +
                    ((c10 and 0xFF) * w10) + ((c11 and 0xFF) * w11)
                val g = (((c00 shr 8) and 0xFF) * w00) + (((c01 shr 8) and 0xFF) * w01) +
                    (((c10 shr 8) and 0xFF) * w10) + (((c11 shr 8) and 0xFF) * w11)
                val r = (((c00 shr 16) and 0xFF) * w00) + (((c01 shr 16) and 0xFF) * w01) +
                    (((c10 shr 16) and 0xFF) * w10) + (((c11 shr 16) and 0xFF) * w11)

                val outIdx = dstRow + x
                // YuNet mengharapkan urutan channel BGR [0..255] tanpa normalisasi mean/std
                nchw[outIdx] = b
                nchw[planeSize + outIdx] = g
                nchw[2 * planeSize + outIdx] = r
            }
        }
        return nchw to transform
    }

    /**
     * Mendekode 12 output tensor mentah YuNet menjadi daftar FaceBox ter-normalisasi (0f..1f)
     * lengkap dengan 5 landmark kanonik setelah thresholding dan Non-Maximum Suppression (NMS).
     */
    fun decode(
        outputs: Map<String, FloatArray>,
        transform: YuNetLetterboxTransform,
        confidenceThreshold: Float = 0.60f,
        nmsThreshold: Float = 0.30f,
        maxCandidates: Int = 5000,
    ): AppResult<List<FaceBox>> {
        val missing = REQUIRED_OUTPUT_NAMES.filterNot { outputs.containsKey(it) }
        if (missing.isNotEmpty()) {
            return AppResult.Failure(
                SwapMeError.ModelIncompatible(
                    modelId = AppConstants.MODEL_ID_DETECTOR,
                    reason = "Output tensor YuNet tidak lengkap. Hilang: ${missing.joinToString()}.",
                ),
            )
        }

        val clampedConf = confidenceThreshold.coerceIn(0.05f, 0.99f)
        val clampedNms = nmsThreshold.coerceIn(0.05f, 0.95f)
        val candidates = ArrayList<RawDetection>()

        for (stride in STRIDES) {
            val cols = transform.inputWidth / stride
            val rows = transform.inputHeight / stride
            val anchorCount = cols * rows

            val cls = outputs.getValue("cls_$stride")
            val obj = outputs.getValue("obj_$stride")
            val bbox = outputs.getValue("bbox_$stride")
            val kps = outputs.getValue("kps_$stride")

            if (cls.size != anchorCount ||
                obj.size != anchorCount ||
                bbox.size != anchorCount * 4 ||
                kps.size != anchorCount * 10
            ) {
                return AppResult.Failure(
                    SwapMeError.ModelIncompatible(
                        modelId = AppConstants.MODEL_ID_DETECTOR,
                        reason = "Dimensi output YuNet stride=$stride tidak cocok (anchor=$anchorCount, " +
                            "cls=${cls.size}, obj=${obj.size}, bbox=${bbox.size}, kps=${kps.size}).",
                    ),
                )
            }

            for (r in 0 until rows) {
                val rowOffset = r * cols
                for (c in 0 until cols) {
                    val idx = rowOffset + c
                    val clsScore = cls[idx].coerceIn(0f, 1f)
                    val objScore = obj[idx].coerceIn(0f, 1f)
                    val score = sqrt(clsScore * objScore)
                    if (!score.isFinite() || score < clampedConf) continue

                    val bIdx = idx * 4
                    val cx = (c + bbox[bIdx]) * stride
                    val cy = (r + bbox[bIdx + 1]) * stride
                    val w = exp(bbox[bIdx + 2].coerceIn(-10f, 10f)) * stride
                    val h = exp(bbox[bIdx + 3].coerceIn(-10f, 10f)) * stride
                    if (!w.isFinite() || !h.isFinite() || w <= 1f || h <= 1f) continue

                    val x1 = cx - w / 2f
                    val y1 = cy - h / 2f
                    val x2 = cx + w / 2f
                    val y2 = cy + h / 2f

                    val kIdx = idx * 10
                    // OpenCV YuNet memakai perspektif subjek:
                    // kps[0,1] = right eye subjek (KIRI gambar, x lebih kecil) -> canonical leftEye
                    // kps[2,3] = left eye subjek  (KANAN gambar, x lebih besar) -> canonical rightEye
                    // kps[6,7] = right mouth subjek (KIRI gambar, x lebih kecil) -> canonical mouthLeft
                    // kps[8,9] = left mouth subjek  (KANAN gambar, x lebih besar) -> canonical mouthRight
                    val leftEyeImage = transform.toNormalizedPoint((c + kps[kIdx]) * stride, (r + kps[kIdx + 1]) * stride)
                    val rightEyeImage = transform.toNormalizedPoint((c + kps[kIdx + 2]) * stride, (r + kps[kIdx + 3]) * stride)
                    val noseRaw = transform.toNormalizedPoint((c + kps[kIdx + 4]) * stride, (r + kps[kIdx + 5]) * stride)
                    val mouthLeftImage = transform.toNormalizedPoint((c + kps[kIdx + 6]) * stride, (r + kps[kIdx + 7]) * stride)
                    val mouthRightImage = transform.toNormalizedPoint((c + kps[kIdx + 8]) * stride, (r + kps[kIdx + 9]) * stride)

                    val tl = transform.toNormalizedPoint(x1, y1)
                    val br = transform.toNormalizedPoint(x2, y2)
                    if (br.x <= tl.x || br.y <= tl.y) continue

                    candidates.add(
                        RawDetection(
                            x1 = x1,
                            y1 = y1,
                            x2 = x2,
                            y2 = y2,
                            score = score,
                            normLeft = tl.x,
                            normTop = tl.y,
                            normRight = br.x,
                            normBottom = br.y,
                            landmarks = FaceLandmarks(
                                leftEye = leftEyeImage,
                                rightEye = rightEyeImage,
                                noseTip = noseRaw,
                                mouthLeft = mouthLeftImage,
                                mouthRight = mouthRightImage,
                            ),
                        ),
                    )
                }
            }
        }

        if (candidates.isEmpty()) return AppResult.Success(emptyList())

        val sorted = candidates.sortedByDescending { it.score }.take(maxCandidates)
        val kept = nonMaxSuppression(sorted, clampedNms)
        val result = kept.mapIndexed { idx, det ->
            FaceBox(
                id = idx,
                left = det.normLeft,
                top = det.normTop,
                right = det.normRight,
                bottom = det.normBottom,
                confidence = det.score,
                landmarks = det.landmarks,
            )
        }
        return AppResult.Success(result)
    }

    internal fun nonMaxSuppression(sorted: List<RawDetection>, nmsThreshold: Float): List<RawDetection> {
        val suppressed = BooleanArray(sorted.size)
        val kept = ArrayList<RawDetection>()
        for (i in sorted.indices) {
            if (suppressed[i]) continue
            val current = sorted[i]
            kept.add(current)
            for (j in i + 1 until sorted.size) {
                if (suppressed[j]) continue
                if (computeIoU(current, sorted[j]) > nmsThreshold) {
                    suppressed[j] = true
                }
            }
        }
        return kept
    }

    internal fun computeIoU(a: RawDetection, b: RawDetection): Float {
        val interLeft = max(a.x1, b.x1)
        val interTop = max(a.y1, b.y1)
        val interRight = min(a.x2, b.x2)
        val interBottom = min(a.y2, b.y2)
        val interW = (interRight - interLeft).coerceAtLeast(0f)
        val interH = (interBottom - interTop).coerceAtLeast(0f)
        val interArea = interW * interH
        val areaA = (a.x2 - a.x1).coerceAtLeast(0f) * (a.y2 - a.y1).coerceAtLeast(0f)
        val areaB = (b.x2 - b.x1).coerceAtLeast(0f) * (b.y2 - b.y1).coerceAtLeast(0f)
        val union = areaA + areaB - interArea
        return if (union <= 0f) 0f else interArea / union
    }

    internal data class RawDetection(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val score: Float,
        val normLeft: Float,
        val normTop: Float,
        val normRight: Float,
        val normBottom: Float,
        val landmarks: FaceLandmarks,
    )
}
