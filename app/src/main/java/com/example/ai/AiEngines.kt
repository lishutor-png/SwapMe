package com.example.ai

import android.graphics.Bitmap
import com.example.common.AppResult
import com.example.domain.model.AlignedFace
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.FaceBox
import com.example.domain.model.FaceDetectionResult
import com.example.domain.model.FaceLandmarks

/**
 * Kontrak engine deteksi wajah lokal.
 * Implementasi produksi wajib memuat model ONNX lokal dan tidak mengirim gambar ke cloud.
 */
interface FaceDetectionEngine {
    suspend fun detectFaces(
        bitmap: Bitmap,
        roleLabel: String,
        preferredProvider: ExecutionProvider,
    ): AppResult<FaceDetectionResult>

    suspend fun detectFaces(
        bitmap: Bitmap,
        roleLabel: String,
        preferredProvider: ExecutionProvider,
        confidenceThreshold: Float,
        nmsThreshold: Float,
    ): AppResult<FaceDetectionResult> = detectFaces(bitmap, roleLabel, preferredProvider)
}

/**
 * Kontrak engine ekstraksi 5/68 titik landmark & alignment wajah (similarity affine transform).
 */
interface FaceAlignmentEngine {
    suspend fun detectLandmarks(
        bitmap: Bitmap,
        faceBox: FaceBox,
        preferredProvider: ExecutionProvider,
    ): AppResult<FaceLandmarks>

    suspend fun detectDetailedLandmarks(
        bitmap: Bitmap,
        faceBox: FaceBox,
        preferredProvider: ExecutionProvider,
    ): AppResult<com.example.domain.model.DetailedFaceLandmarks> {
        return AppResult.Failure(
            com.example.common.SwapMeError.ModelNotInstalled(
                missingModelIds = listOf(com.example.common.AppConstants.MODEL_ID_LANDMARKER),
            ),
        )
    }

    suspend fun alignFace(
        bitmap: Bitmap,
        landmarks: FaceLandmarks,
        outputSize: Int,
    ): AppResult<AlignedFaceOutput>
}

data class AlignedFaceOutput(
    val alignedBitmap: Bitmap,
    val metadata: AlignedFace,
)

/**
 * Kontrak engine Single Face Swap berbasis ONNX Runtime lokal.
 * Embedding wajah hanya hidup di memori selama sesi inferensi dan tidak boleh disimpan permanen.
 */
interface FaceSwapEngine {
    suspend fun swapFace(
        sourceAligned: Bitmap,
        targetAligned: Bitmap,
        preferredProvider: ExecutionProvider,
    ): AppResult<FaceSwapOutput>
}

data class FaceSwapOutput(
    val swappedFaceBitmap: Bitmap,
    val executionProviderUsed: ExecutionProvider,
    val usedCpuFallback: Boolean,
    val rawTensorStats: com.example.domain.model.TensorPixelDiagnosticStats? = null,
)

/**
 * Kontrak engine Face Restoration opsional (meningkatkan ketajaman wajah hasil swap).
 */
interface FaceRestorationEngine {
    suspend fun restoreFace(
        swappedFaceBitmap: Bitmap,
        preferredProvider: ExecutionProvider,
    ): AppResult<FaceRestorationOutput>
}

data class FaceRestorationOutput(
    val restoredBitmap: Bitmap,
    val applied: Boolean,
    val executionProviderUsed: ExecutionProvider,
    val usedCpuFallback: Boolean,
)
