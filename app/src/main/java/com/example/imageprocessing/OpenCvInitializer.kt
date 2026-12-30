package com.example.imageprocessing

import org.opencv.android.OpenCVLoader

data class OpenCvStatus(
    val initialized: Boolean,
    val detail: String,
)

/**
 * Inisialisasi OpenCV Android secara aman agar tidak menyebabkan crash
 * saat dijalankan pada perangkat khusus atau lingkungan JVM unit test.
 */
object OpenCvInitializer {
    @Volatile
    private var cachedStatus: OpenCvStatus? = null

    fun ensureInitialized(): OpenCvStatus {
        cachedStatus?.let { return it }
        return synchronized(this) {
            cachedStatus?.let { return it }
            val result = try {
                val ok = OpenCVLoader.initLocal()
                if (ok) {
                    OpenCvStatus(true, "OpenCV native berhasil dimuat secara lokal.")
                } else {
                    OpenCvStatus(false, "OpenCV native tidak tersedia; fallback pemrosesan Bitmap aktif.")
                }
            } catch (t: Throwable) {
                OpenCvStatus(
                    initialized = false,
                    detail = "OpenCV native belum aktif (${t.message ?: t::class.java.simpleName}).",
                )
            }
            cachedStatus = result
            result
        }
    }
}
