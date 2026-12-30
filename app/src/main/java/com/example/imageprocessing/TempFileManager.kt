package com.example.imageprocessing

import java.io.File
import java.util.UUID

/**
 * Mengelola file sementara pemrosesan gambar lokal dan menjamin pembersihan
 * segera setelah pemrosesan selesai, gagal, atau dibatalkan.
 */
class TempFileManager(
    private val tempDirectory: File,
) {
    fun createTempFile(prefix: String, extension: String): File {
        if (!tempDirectory.exists()) tempDirectory.mkdirs()
        return File(tempDirectory, "${prefix}_${UUID.randomUUID()}.$extension")
    }

    fun cleanupAll(): Long {
        if (!tempDirectory.exists()) return 0L
        var freedBytes = 0L
        tempDirectory.listFiles()?.forEach { file ->
            if (file.isFile) {
                val size = file.length()
                if (file.delete()) freedBytes += size
            } else if (file.isDirectory) {
                freedBytes += calculateDirectorySize(file)
                file.deleteRecursively()
            }
        }
        return freedBytes
    }

    fun currentTempUsageBytes(): Long = calculateDirectorySize(tempDirectory)

    private fun calculateDirectorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
