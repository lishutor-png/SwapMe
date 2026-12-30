package com.example.domain.model

enum class ExecutionProvider(val label: String) {
    CPU_XNNPACK("CPU / XNNPACK"),
    NNAPI_WITH_CPU_FALLBACK("NNAPI + CPU Fallback"),
}

enum class OutputFormat(val label: String, val extension: String, val mimeType: String) {
    JPEG("JPEG", "jpg", "image/jpeg"),
    PNG("PNG", "png", "image/png"),
}

data class InferenceSettings(
    val executionProvider: ExecutionProvider = ExecutionProvider.CPU_XNNPACK,
    val preserveOriginalResolution: Boolean = true,
    val enableFaceRestoration: Boolean = true,
    val enableColorHarmonization: Boolean = true,
    val blendFeatherStrength: Float = 0.65f,
    val defaultOutputFormat: OutputFormat = OutputFormat.JPEG,
    val jpegQuality: Int = 95,
    val consentAcknowledged: Boolean = false,
    val detectionConfidenceThreshold: Float = 0.60f,
    val detectionNmsThreshold: Float = 0.30f,
    val showDebugLandmarks: Boolean = true,
)
