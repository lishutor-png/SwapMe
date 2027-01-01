package com.example.domain.model

enum class SwapStage(val label: String, val fraction: Float) {
    IDLE("Siap", 0f),
    VALIDATING_MODELS("Memvalidasi model ONNX lokal…", 0.1f),
    LOADING_IMAGES("Membaca gambar & orientasi EXIF…", 0.2f),
    DETECTING_FACES("Mendeteksi wajah secara lokal…", 0.35f),
    ALIGNING_FACE("Menyelaraskan landmark wajah…", 0.5f),
    SWAPPING_FACE("Menjalankan inferensi face swap…", 0.68f),
    RESTORING_FACE("Memperbaiki detail wajah…", 0.8f),
    BLENDING("Color harmonization & OpenCV blending…", 0.9f),
    CLEANING_TEMP("Membersihkan file sementara…", 0.97f),
    COMPLETED("Selesai", 1f),
}

data class SwapProgress(
    val stage: SwapStage,
    val message: String = stage.label,
    val fraction: Float = stage.fraction,
    val executionProviderUsed: ExecutionProvider? = null,
    val usedCpuFallback: Boolean = false,
)

data class SwapRequest(
    val sourceUriString: String,
    val targetUriString: String,
    val selectedTargetFaceId: Int? = null,
    val settings: InferenceSettings,
)

data class PipelineTelemetry(
    val ramBeforeMb: Double = 0.0,
    val ramPeakMb: Double = 0.0,
    val detectionMs: Long = 0L,
    val alignmentMs: Long = 0L,
    val arcFaceMs: Long = 0L,
    val crossFaceMs: Long = 0L,
    val ghostSwapMs: Long = 0L,
    val blendingMs: Long = 0L,
    val totalMs: Long = 0L,
    val arcFaceProvider: ExecutionProvider? = null,
    val crossFaceProvider: ExecutionProvider? = null,
    val ghostProvider: ExecutionProvider? = null,
    val sessionsClosedCleanly: Boolean = true,
)

data class VectorDiagnosticStats(
    val status: String,
    val dimension: Int,
    val allFinite: Boolean,
    val allZero: Boolean,
    val rawL2Norm: Float? = null,
    val outputL2Norm: Float = 0f,
    val minVal: Float = 0f,
    val maxVal: Float = 0f,
    val meanAbsVal: Float = 0f,
    val provider: ExecutionProvider? = null,
)

data class AlignmentDiagnosticStats(
    val roleLabel: String,
    val landmarkSource: String,
    val templateName: String,
    val outputSize: Int,
    val rotationDegrees: Float,
    val scale: Float,
    val eyeOrderImageLeftToRight: Boolean,
    val mouthOrderImageLeftToRight: Boolean,
    val usedNormalizedScaling: Boolean,
    val fallbackTriggered: Boolean,
)

data class TensorPixelDiagnosticStats(
    val elementCount: Int,
    val allFinite: Boolean,
    val minVal: Float,
    val maxVal: Float,
    val meanVal: Float,
    val nonZeroRatio: Float,
    val assumedChannelOrder: String = "RGB",
    val assumedNormalization: String = "[-1, 1]",
)

data class PipelineDiagnostics(
    val sourceAlignment: AlignmentDiagnosticStats? = null,
    val targetAlignment: AlignmentDiagnosticStats? = null,
    val arcFaceStats: VectorDiagnosticStats? = null,
    val crossFaceStats: VectorDiagnosticStats? = null,
    val arcFaceToCrossFaceCosine: Float? = null,
    val ghostRawStats: TensorPixelDiagnosticStats? = null,
    val targetResolution: String = "",
    val outputResolution: String = "",
    val colorHarmonizationEnabled: Boolean = false,
    val featherStrength: Float = 0f,
)

data class SwapResult(
    val id: String,
    val beforePath: String,
    val afterPath: String,
    val outputWidth: Int,
    val outputHeight: Int,
    val executionProviderUsed: ExecutionProvider,
    val usedCpuFallback: Boolean,
    val restorationApplied: Boolean,
    val durationMs: Long,
    val createdAtEpochMs: Long,
    val rawSwapPath: String? = null,
    val telemetry: PipelineTelemetry? = null,
    val diagnostics: PipelineDiagnostics? = null,
)
