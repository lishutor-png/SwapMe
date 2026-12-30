package com.example.common

sealed class SwapMeError(
    open val code: String,
    open val userMessage: String,
    open val cause: Throwable? = null,
) {
    data class ModelNotInstalled(
        val missingModelIds: List<String>,
        override val userMessage: String = "Model ONNX lokal belum terpasang (${missingModelIds.joinToString()}). Pasang model resmi melalui Model Manager.",
    ) : SwapMeError(code = "MODEL_NOT_INSTALLED", userMessage = userMessage)

    data class ModelInvalid(
        val modelId: String,
        val reason: String,
        override val userMessage: String = "Model '$modelId' tidak valid: $reason",
        override val cause: Throwable? = null,
    ) : SwapMeError(code = "MODEL_INVALID", userMessage = userMessage, cause = cause)

    data class ModelIncompatible(
        val modelId: String,
        val reason: String,
        override val userMessage: String = "Model '$modelId' tidak kompatibel: $reason",
    ) : SwapMeError(code = "MODEL_INCOMPATIBLE", userMessage = userMessage)

    data class ModelDependencyMissing(
        val modelId: String,
        val missingDependencyIds: List<String>,
        override val userMessage: String = "MODEL_DEPENDENCY_MISSING: '$modelId' membutuhkan dependency wajib yang belum siap: ${missingDependencyIds.joinToString()}.",
    ) : SwapMeError(code = "MODEL_DEPENDENCY_MISSING", userMessage = userMessage)

    data class FaceNotFound(
        val source: String,
        override val userMessage: String = "Tidak ada wajah yang terdeteksi pada $source. Gunakan foto wajah yang jelas, cukup terang, dan tidak tertutup.",
    ) : SwapMeError(code = "FACE_NOT_FOUND", userMessage = userMessage)

    data class MultipleFacesRequireSelection(
        val count: Int,
        override val userMessage: String = "Ditemukan $count wajah pada foto tujuan. Pilih satu wajah target sebelum memproses.",
    ) : SwapMeError(code = "MULTIPLE_FACES_REQUIRE_SELECTION", userMessage = userMessage)

    data class CorruptedImage(
        val source: String,
        override val userMessage: String = "File gambar pada $source rusak atau formatnya tidak didukung.",
        override val cause: Throwable? = null,
    ) : SwapMeError(code = "CORRUPTED_IMAGE", userMessage = userMessage, cause = cause)

    data class ImageTooLarge(
        val width: Int,
        val height: Int,
        val maxDimension: Int,
        override val userMessage: String = "Resolusi gambar (${width}×${height}) melebihi batas aman perangkat (${maxDimension}px). Aktifkan pemrosesan aman atau gunakan foto lebih kecil.",
    ) : SwapMeError(code = "IMAGE_TOO_LARGE", userMessage = userMessage)

    data class OutOfMemory(
        override val userMessage: String = "Memori perangkat tidak cukup untuk memproses gambar beresolusi ini. Coba tutup aplikasi lain atau turunkan ukuran pemrosesan sementara.",
        override val cause: Throwable? = null,
    ) : SwapMeError(code = "OUT_OF_MEMORY", userMessage = userMessage, cause = cause)

    data class InferenceFailed(
        val stage: String,
        val detail: String,
        override val userMessage: String = "Inferensi lokal gagal pada tahap $stage: $detail",
        override val cause: Throwable? = null,
    ) : SwapMeError(code = "INFERENCE_FAILED", userMessage = userMessage, cause = cause)

    data class StorageFailed(
        val detail: String,
        override val userMessage: String = "Gagal mengakses penyimpanan lokal: $detail",
        override val cause: Throwable? = null,
    ) : SwapMeError(code = "STORAGE_FAILED", userMessage = userMessage, cause = cause)

    data class Cancelled(
        override val userMessage: String = "Pemrosesan dibatalkan oleh pengguna. File sementara telah dibersihkan.",
    ) : SwapMeError(code = "CANCELLED", userMessage = userMessage)

    data class MissingInput(
        override val userMessage: String = "Pilih Source Face dan Target Photo terlebih dahulu.",
    ) : SwapMeError(code = "MISSING_INPUT", userMessage = userMessage)

    data class Unexpected(
        val detail: String,
        override val userMessage: String = "Terjadi kesalahan lokal: $detail",
        override val cause: Throwable? = null,
    ) : SwapMeError(code = "UNEXPECTED_ERROR", userMessage = userMessage, cause = cause)
}
