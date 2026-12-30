package com.example.storage

import android.graphics.Bitmap
import java.io.File
import java.io.FileOutputStream

/**
 * Mengelola penyimpanan file hasil face swap terakhir di penyimpanan internal aplikasi
 * (tanpa menyimpan embedding wajah atau menghapus file foto asli milik pengguna).
 */
class LocalFileStorage(
    private val resultsDirectory: File,
) {
    fun saveBitmap(fileName: String, bitmap: Bitmap, isPng: Boolean): File {
        if (!resultsDirectory.exists()) resultsDirectory.mkdirs()
        val file = File(resultsDirectory, fileName)
        val format = if (isPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        FileOutputStream(file).use { out ->
            bitmap.compress(format, 95, out)
        }
        return file
    }

    /**
     * Memastikan hanya file di dalam direktori internal hasil SwapMe yang boleh dihapus.
     * File foto asli pengguna di luar direktori internal tidak akan pernah disentuh.
     */
    fun isManagedInternalPath(path: String): Boolean {
        if (path.isBlank()) return false
        return runCatching {
            val baseDir = resultsDirectory.canonicalFile
            val target = File(path).canonicalFile
            target.path.startsWith(baseDir.path + File.separator)
        }.getOrDefault(false)
    }

    fun deleteFileIfExists(path: String) {
        if (!isManagedInternalPath(path)) return
        val file = File(path)
        if (file.exists()) file.delete()
    }

    fun clearAllResults() {
        if (!resultsDirectory.exists()) return
        resultsDirectory.listFiles()?.forEach { it.deleteRecursively() }
    }
}
