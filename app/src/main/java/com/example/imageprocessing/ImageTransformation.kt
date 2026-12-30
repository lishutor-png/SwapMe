package com.example.imageprocessing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import com.example.ai.AlignedFaceOutput
import com.example.common.AppConstants
import com.example.domain.model.AlignedFace
import com.example.domain.model.FaceBox
import com.example.domain.model.FaceLandmarks
import com.example.domain.model.Point2D
import kotlin.math.abs

/**
 * Menyediakan matematika transformasi similarity affine 2D murni (untuk 5-point ArcFace alignment),
 * inversi matriks untuk mengembalikan wajah ke resolusi foto asli tanpa crop permanen,
 * serta bridge OpenCV warpAffine jika native library tersedia.
 */
class ImageTransformation {

    /**
     * Menghitung matriks similarity 2D (scale, rotation, tx, ty) least-squares
     * dalam format row-major 2x3: [a, -b, tx, b, a, ty]
     */
    fun estimateSimilarityTransform(
        srcPoints: List<Point2D>,
        dstPoints: List<Point2D>,
    ): FloatArray {
        require(srcPoints.size >= 2 && srcPoints.size == dstPoints.size) {
            "Dibutuhkan minimal 2 pasang titik landmark yang sama jumlahnya."
        }
        val n = srcPoints.size.toDouble()
        var srcMeanX = 0.0
        var srcMeanY = 0.0
        var dstMeanX = 0.0
        var dstMeanY = 0.0

        for (i in srcPoints.indices) {
            srcMeanX += srcPoints[i].x
            srcMeanY += srcPoints[i].y
            dstMeanX += dstPoints[i].x
            dstMeanY += dstPoints[i].y
        }
        srcMeanX /= n
        srcMeanY /= n
        dstMeanX /= n
        dstMeanY /= n

        var denom = 0.0
        var numA = 0.0
        var numB = 0.0

        for (i in srcPoints.indices) {
            val sx = srcPoints[i].x - srcMeanX
            val sy = srcPoints[i].y - srcMeanY
            val dx = dstPoints[i].x - dstMeanX
            val dy = dstPoints[i].y - dstMeanY
            denom += sx * sx + sy * sy
            numA += sx * dx + sy * dy
            numB += sx * dy - sy * dx
        }

        if (abs(denom) < 1e-8) {
            return floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f)
        }

        val a = numA / denom
        val b = numB / denom
        val tx = dstMeanX - (a * srcMeanX - b * srcMeanY)
        val ty = dstMeanY - (b * srcMeanX + a * srcMeanY)

        return floatArrayOf(
            a.toFloat(),
            (-b).toFloat(),
            tx.toFloat(),
            b.toFloat(),
            a.toFloat(),
            ty.toFloat(),
        )
    }

    /**
     * Menghitung invers matriks affine 2x3 row-major.
     */
    fun invertAffineMatrix(m: FloatArray): FloatArray {
        require(m.size == 6) { "Matriks affine harus berukuran 6 elemen (2x3)." }
        val a = m[0].toDouble()
        val b = m[1].toDouble()
        val tx = m[2].toDouble()
        val c = m[3].toDouble()
        val d = m[4].toDouble()
        val ty = m[5].toDouble()

        val det = a * d - b * c
        if (abs(det) < 1e-8) {
            return floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f)
        }

        val invDet = 1.0 / det
        val ia = d * invDet
        val ib = -b * invDet
        val ic = -c * invDet
        val id = a * invDet
        val itx = -(ia * tx + ib * ty)
        val ity = -(ic * tx + id * ty)

        return floatArrayOf(
            ia.toFloat(),
            ib.toFloat(),
            itx.toFloat(),
            ic.toFloat(),
            id.toFloat(),
            ity.toFloat(),
        )
    }

    fun transformPoint(matrix: FloatArray, point: Point2D): Point2D {
        val x = matrix[0] * point.x + matrix[1] * point.y + matrix[2]
        val y = matrix[3] * point.x + matrix[4] * point.y + matrix[5]
        return Point2D(x, y)
    }

    enum class AlignmentTemplate {
        ARCFACE_112_V1,
        ARCFACE_112_V2,
    }

    fun canonicalLandmarks(outputSize: Int): List<Point2D> =
        canonicalLandmarks(outputSize, AlignmentTemplate.ARCFACE_112_V2)

    fun canonicalLandmarks(
        outputSize: Int,
        template: AlignmentTemplate,
    ): List<Point2D> {
        val normalized = when (template) {
            AlignmentTemplate.ARCFACE_112_V1 -> AppConstants.ARCFACE_112_V1_TEMPLATE
            AlignmentTemplate.ARCFACE_112_V2 -> AppConstants.ARCFACE_112_V2_TEMPLATE
        }
        return normalized.map { (nx, ny) ->
            Point2D(nx * outputSize.toFloat(), ny * outputSize.toFloat())
        }
    }

    fun clampFaceBox(box: FaceBox): FaceBox {
        val left = box.left.coerceIn(0f, 1f)
        val top = box.top.coerceIn(0f, 1f)
        val right = box.right.coerceIn(left, 1f)
        val bottom = box.bottom.coerceIn(top, 1f)
        return box.copy(left = left, top = top, right = right, bottom = bottom)
    }

    fun alignFaceBitmap(
        source: Bitmap,
        landmarks: FaceLandmarks,
        outputSize: Int,
    ): AlignedFaceOutput = alignFaceBitmap(
        source = source,
        landmarks = landmarks,
        outputSize = outputSize,
        template = AlignmentTemplate.ARCFACE_112_V2,
    )

    fun alignFaceBitmap(
        source: Bitmap,
        landmarks: FaceLandmarks,
        outputSize: Int,
        template: AlignmentTemplate,
    ): AlignedFaceOutput {
        val dstPoints = canonicalLandmarks(outputSize, template)
        val forward = estimateSimilarityTransform(landmarks.asList(), dstPoints)
        val inverse = invertAffineMatrix(forward)

        val androidMatrix = Matrix().apply {
            setValues(
                floatArrayOf(
                    forward[0], forward[1], forward[2],
                    forward[3], forward[4], forward[5],
                    0f, 0f, 1f,
                ),
            )
        }

        val aligned = Bitmap.createBitmap(outputSize, outputSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(aligned)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        canvas.drawBitmap(source, androidMatrix, paint)

        return AlignedFaceOutput(
            alignedBitmap = aligned,
            metadata = AlignedFace(
                targetWidth = outputSize,
                targetHeight = outputSize,
                transformMatrix = forward,
                inverseMatrix = inverse,
                sourceLandmarks = landmarks,
            ),
        )
    }
}
