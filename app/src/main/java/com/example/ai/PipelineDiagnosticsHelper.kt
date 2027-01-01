package com.example.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.domain.model.AlignmentDiagnosticStats
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.FaceLandmarks
import com.example.domain.model.Point2D
import com.example.domain.model.TensorPixelDiagnosticStats
import com.example.domain.model.VectorDiagnosticStats
import com.example.imageprocessing.ImageTransformation
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Kumpulan bitmap pratinjau diagnostik internal yang hanya hidup di RAM.
 * Tidak pernah ditulis ke Room, DataStore, galeri, maupun penyimpanan permanen.
 */
data class InMemoryDiagnosticPreviews(
    val sourceCrop112: Bitmap? = null,
    val targetCrop256: Bitmap? = null,
    val sourceAlignmentOverlay: Bitmap? = null,
    val targetAlignmentOverlay: Bitmap? = null,
    val rawGhost256: Bitmap? = null,
    val finalBlendPreview: Bitmap? = null,
) {
    fun recycleAll() {
        listOf(
            sourceCrop112,
            targetCrop256,
            sourceAlignmentOverlay,
            targetAlignmentOverlay,
            rawGhost256,
            finalBlendPreview,
        ).forEach { bmp ->
            if (bmp != null && !bmp.isRecycled) {
                bmp.recycle()
            }
        }
    }
}

/**
 * Penyimpanan single-slot di RAM untuk pratinjau diagnostik Stage 2B.2.
 * Setiap penggantian atau pembersihan langsung melakukan `recycle()` pada bitmap sebelumnya.
 */
class InMemoryDiagnosticStore {
    @Volatile
    private var current: InMemoryDiagnosticPreviews? = null

    @Synchronized
    fun replace(next: InMemoryDiagnosticPreviews?) {
        val old = current
        current = next
        if (old !== next) {
            old?.recycleAll()
        }
    }

    fun get(): InMemoryDiagnosticPreviews? = current

    @Synchronized
    fun clear() {
        val old = current
        current = null
        old?.recycleAll()
    }
}

/**
 * Helper read-only untuk mengumpulkan statistik skalar diagnostik tanpa menyimpan atau mencatat
 * vektor embedding mentah dan tanpa mengubah perhitungan pipeline produksi.
 */
object PipelineDiagnosticsHelper {

    fun computeVectorStats(
        status: String,
        raw: FloatArray?,
        output: FloatArray,
        provider: ExecutionProvider?,
    ): VectorDiagnosticStats {
        var rawNorm: Float? = null
        if (raw != null && raw.isNotEmpty()) {
            var sumSqRaw = 0.0
            var rawFinite = true
            for (v in raw) {
                if (!v.isFinite()) {
                    rawFinite = false
                    break
                }
                sumSqRaw += v.toDouble() * v.toDouble()
            }
            rawNorm = if (rawFinite) sqrt(sumSqRaw).toFloat() else Float.NaN
        }

        if (output.isEmpty()) {
            return VectorDiagnosticStats(
                status = status,
                dimension = 0,
                allFinite = true,
                allZero = true,
                rawL2Norm = rawNorm,
                provider = provider,
            )
        }

        var allFinite = true
        var allZero = true
        var sumSq = 0.0
        var sumAbs = 0.0
        var minVal = Float.POSITIVE_INFINITY
        var maxVal = Float.NEGATIVE_INFINITY
        for (v in output) {
            if (!v.isFinite()) {
                allFinite = false
            } else {
                if (v != 0f) allZero = false
                sumSq += v.toDouble() * v.toDouble()
                sumAbs += kotlin.math.abs(v.toDouble())
                if (v < minVal) minVal = v
                if (v > maxVal) maxVal = v
            }
        }
        return VectorDiagnosticStats(
            status = status,
            dimension = output.size,
            allFinite = allFinite,
            allZero = allZero,
            rawL2Norm = rawNorm,
            outputL2Norm = if (allFinite) sqrt(sumSq).toFloat() else Float.NaN,
            minVal = if (minVal.isFinite()) minVal else 0f,
            maxVal = if (maxVal.isFinite()) maxVal else 0f,
            meanAbsVal = if (allFinite) (sumAbs / output.size).toFloat() else Float.NaN,
            provider = provider,
        )
    }

    fun computeCosineSimilarity(a: FloatArray, b: FloatArray): Float? {
        if (a.size != b.size || a.isEmpty()) return null
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            val va = a[i].toDouble()
            val vb = b[i].toDouble()
            if (!va.isFinite() || !vb.isFinite()) return null
            dot += va * vb
            normA += va * va
            normB += vb * vb
        }
        val denom = sqrt(normA) * sqrt(normB)
        if (denom < 1e-12) return null
        return (dot / denom).toFloat()
    }

    fun computeTensorPixelStats(tensor: FloatArray): TensorPixelDiagnosticStats {
        if (tensor.isEmpty()) {
            return TensorPixelDiagnosticStats(
                elementCount = 0,
                allFinite = true,
                minVal = 0f,
                maxVal = 0f,
                meanVal = 0f,
                nonZeroRatio = 0f,
            )
        }
        var allFinite = true
        var minVal = Float.POSITIVE_INFINITY
        var maxVal = Float.NEGATIVE_INFINITY
        var sum = 0.0
        var nonZero = 0
        for (v in tensor) {
            if (!v.isFinite()) {
                allFinite = false
            } else {
                if (v < minVal) minVal = v
                if (v > maxVal) maxVal = v
                sum += v.toDouble()
                if (v != 0f) nonZero++
            }
        }
        return TensorPixelDiagnosticStats(
            elementCount = tensor.size,
            allFinite = allFinite,
            minVal = if (minVal.isFinite()) minVal else 0f,
            maxVal = if (maxVal.isFinite()) maxVal else 0f,
            meanVal = if (allFinite) (sum / tensor.size).toFloat() else Float.NaN,
            nonZeroRatio = nonZero.toFloat() / tensor.size.toFloat(),
        )
    }

    fun buildAlignmentStats(
        roleLabel: String,
        landmarkSource: String,
        template: ImageTransformation.AlignmentTemplate,
        outputSize: Int,
        transformMatrix: FloatArray,
        pixelLandmarks: FaceLandmarks,
        usedNormalizedScaling: Boolean,
        fallbackTriggered: Boolean,
    ): AlignmentDiagnosticStats {
        val a = transformMatrix.getOrElse(0) { 1f }.toDouble()
        val b = transformMatrix.getOrElse(3) { 0f }.toDouble()
        val rotationDeg = Math.toDegrees(atan2(b, a)).toFloat()
        val scale = hypot(a, b).toFloat()
        return AlignmentDiagnosticStats(
            roleLabel = roleLabel,
            landmarkSource = landmarkSource,
            templateName = when (template) {
                ImageTransformation.AlignmentTemplate.ARCFACE_112_V1 -> "arcface_112_v1"
                ImageTransformation.AlignmentTemplate.ARCFACE_112_V2 -> "arcface_112_v2"
            },
            outputSize = outputSize,
            rotationDegrees = rotationDeg,
            scale = scale,
            eyeOrderImageLeftToRight = pixelLandmarks.leftEye.x < pixelLandmarks.rightEye.x,
            mouthOrderImageLeftToRight = pixelLandmarks.mouthLeft.x < pixelLandmarks.mouthRight.x,
            usedNormalizedScaling = usedNormalizedScaling,
            fallbackTriggered = fallbackTriggered,
        )
    }

    /**
     * Menggambar overlay diagnostik pada salinan crop yang sudah di-align:
     * - Lingkaran hijau: 5 titik template kanonik tujuan
     * - Lingkaran cyan/merah: hasil proyeksi matriks affine dari 5 titik landmark terdeteksi
     */
    fun renderAlignmentOverlay(
        alignedCrop: Bitmap,
        pixelLandmarks: FaceLandmarks,
        forwardMatrix: FloatArray,
        canonicalPoints: List<Point2D>,
        rotationDegrees: Float,
        transformation: ImageTransformation,
    ): Bitmap {
        val overlay = alignedCrop.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(overlay)
        val r = max(2.5f, overlay.width * 0.022f)

        val canonicalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.GREEN
            style = Paint.Style.STROKE
            strokeWidth = max(1.5f, overlay.width * 0.01f)
        }
        val detectedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.CYAN
            style = Paint.Style.FILL
        }
        val eyeLeftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.RED
            style = Paint.Style.FILL
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.YELLOW
            style = Paint.Style.STROKE
            strokeWidth = max(1f, overlay.width * 0.008f)
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = max(10f, overlay.width * 0.065f)
            setShadowLayer(2f, 1f, 1f, Color.BLACK)
        }

        val projected = pixelLandmarks.asList().map { transformation.transformPoint(forwardMatrix, it) }
        for (i in canonicalPoints.indices) {
            val c = canonicalPoints[i]
            canvas.drawCircle(c.x, c.y, r * 1.25f, canonicalPaint)
            if (i < projected.size) {
                val p = projected[i]
                canvas.drawLine(p.x, p.y, c.x, c.y, linePaint)
                canvas.drawCircle(p.x, p.y, r * 0.85f, if (i == 0) eyeLeftPaint else detectedPaint)
            }
        }
        val label = String.format(java.util.Locale.US, "rot=%.1f°", rotationDegrees)
        canvas.drawText(label, 6f, textPaint.textSize + 4f, textPaint)
        return overlay
    }

    fun downscaleForPreview(source: Bitmap, maxSide: Int = 512): Bitmap {
        val w = source.width
        val h = source.height
        val largest = max(w, h)
        if (largest <= maxSide) {
            return source.copy(Bitmap.Config.ARGB_8888, false)
        }
        val factor = maxSide.toFloat() / largest.toFloat()
        val dstW = (w * factor).roundToInt().coerceAtLeast(1)
        val dstH = (h * factor).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, dstW, dstH, true)
    }
}
