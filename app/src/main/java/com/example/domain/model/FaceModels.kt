package com.example.domain.model

data class Point2D(
    val x: Float,
    val y: Float,
)

/**
 * Normalized bounding box (0f..1f relative to image width/height)
 * so overlays scale accurately across preview aspect ratios and original resolutions.
 */
data class FaceBox(
    val id: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val confidence: Float,
    val landmarks: FaceLandmarks? = null,
    val landmarks68: List<Point2D>? = null,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = left + width / 2f
    val centerY: Float get() = top + height / 2f
}

/**
 * 5 key facial landmarks normalized to image space (0f..1f) or canonical template space.
 * Urutan kanonik SwapMe (selaras dengan ARCFACE_REFERENCE_112):
 * leftEye, rightEye, noseTip, mouthLeft, mouthRight.
 */
data class FaceLandmarks(
    val leftEye: Point2D,
    val rightEye: Point2D,
    val noseTip: Point2D,
    val mouthLeft: Point2D,
    val mouthRight: Point2D,
) {
    fun asList(): List<Point2D> = listOf(leftEye, rightEye, noseTip, mouthLeft, mouthRight)
}

/**
 * Hasil ekstraksi 68 landmark (2DFAN4) yang dipetakan kembali ke koordinat gambar asli ter-normalisasi (0f..1f),
 * beserta 5 titik kanonik yang diturunkan dari titik mata, hidung, dan sudut mulut.
 */
data class DetailedFaceLandmarks(
    val landmarks68: List<Point2D>,
    val fivePointLandmarks: FaceLandmarks,
)

data class AlignedFace(
    val targetWidth: Int,
    val targetHeight: Int,
    val transformMatrix: FloatArray, // 2x3 row-major affine matrix
    val inverseMatrix: FloatArray,   // 2x3 row-major inverse affine matrix
    val sourceLandmarks: FaceLandmarks,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AlignedFace) return false
        return targetWidth == other.targetWidth &&
            targetHeight == other.targetHeight &&
            transformMatrix.contentEquals(other.transformMatrix) &&
            inverseMatrix.contentEquals(other.inverseMatrix) &&
            sourceLandmarks == other.sourceLandmarks
    }

    override fun hashCode(): Int {
        var result = targetWidth
        result = 31 * result + targetHeight
        result = 31 * result + transformMatrix.contentHashCode()
        result = 31 * result + inverseMatrix.contentHashCode()
        result = 31 * result + sourceLandmarks.hashCode()
        return result
    }
}

data class FaceDetectionResult(
    val faces: List<FaceBox>,
    val imageWidth: Int,
    val imageHeight: Int,
    val executionProviderUsed: ExecutionProvider,
    val usedCpuFallback: Boolean = false,
    val confidenceThresholdUsed: Float = 0.6f,
    val modelArchitecture: String? = null,
)

data class ImageMetadata(
    val width: Int,
    val height: Int,
    val exifOrientation: Int,
    val mimeType: String?,
    val fileSizeBytes: Long,
)
