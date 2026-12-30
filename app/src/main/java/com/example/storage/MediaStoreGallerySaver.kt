package com.example.storage

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.common.AppConstants
import com.example.common.AppResult
import com.example.common.SwapMeError
import com.example.domain.model.OutputFormat
import java.io.File
import java.io.FileOutputStream

/**
 * Menyimpan hasil gambar JPEG/PNG ke galeri pengguna (Pictures/SwapMe) menggunakan MediaStore.
 * Tidak memerlukan izin penyimpanan luas pada Android 10+.
 */
class MediaStoreGallerySaver(
    private val context: Context,
) {
    fun saveImageFileToGallery(
        localImagePath: String,
        format: OutputFormat,
        jpegQuality: Int,
    ): AppResult<Uri> {
        val file = File(localImagePath)
        if (!file.exists()) {
            return AppResult.Failure(
                SwapMeError.StorageFailed("File hasil tidak ditemukan di penyimpanan lokal."),
            )
        }

        val bitmap = BitmapFactory.decodeFile(file.absolutePath)
            ?: return AppResult.Failure(
                SwapMeError.CorruptedImage("file hasil"),
            )

        return try {
            saveBitmapToGallery(bitmap, format, jpegQuality)
        } finally {
            bitmap.recycle()
        }
    }

    fun saveBitmapToGallery(
        bitmap: Bitmap,
        format: OutputFormat,
        jpegQuality: Int,
    ): AppResult<Uri> {
        val fileName = "SwapMe_${System.currentTimeMillis()}.${format.extension}"
        val compressFormat = when (format) {
            OutputFormat.JPEG -> Bitmap.CompressFormat.JPEG
            OutputFormat.PNG -> Bitmap.CompressFormat.PNG
        }
        val quality = if (format == OutputFormat.PNG) 100 else jpegQuality.coerceIn(60, 100)

        return try {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, AppConstants.GALLERY_RELATIVE_PATH)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }

            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }

            val uri = resolver.insert(collection, values)
                ?: return fallbackAppExternalSave(bitmap, fileName, compressFormat, quality)

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    if (!bitmap.compress(compressFormat, quality, out)) {
                        throw IllegalStateException("Gagal mengompresi gambar ke format ${format.label}.")
                    }
                } ?: throw IllegalStateException("Tidak dapat membuka output stream MediaStore.")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val finalizeValues = ContentValues().apply {
                        put(MediaStore.Images.Media.IS_PENDING, 0)
                    }
                    resolver.update(uri, finalizeValues, null, null)
                }
                AppResult.Success(uri)
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                AppResult.Failure(
                    SwapMeError.StorageFailed(t.message ?: "Gagal menulis ke MediaStore.", cause = t),
                )
            }
        } catch (t: Throwable) {
            AppResult.Failure(
                SwapMeError.StorageFailed(t.message ?: "Gagal menyimpan gambar ke galeri.", cause = t),
            )
        }
    }

    private fun fallbackAppExternalSave(
        bitmap: Bitmap,
        fileName: String,
        compressFormat: Bitmap.CompressFormat,
        quality: Int,
    ): AppResult<Uri> {
        return try {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir
            val targetDir = File(dir, "SwapMe").apply { mkdirs() }
            val file = File(targetDir, fileName)
            FileOutputStream(file).use { out ->
                bitmap.compress(compressFormat, quality, out)
            }
            AppResult.Success(Uri.fromFile(file))
        } catch (t: Throwable) {
            AppResult.Failure(
                SwapMeError.StorageFailed(t.message ?: "Fallback penyimpanan gagal.", cause = t),
            )
        }
    }
}
