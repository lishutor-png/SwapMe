package com.example.imageprocessing

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.example.common.AppConstants
import com.example.common.AppResult
import com.example.common.SwapMeError
import com.example.domain.model.ImageMetadata
import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlin.math.max

/**
 * Menangani pembacaan gambar aman, koreksi orientasi EXIF, pencegahan OutOfMemoryError,
 * deteksi gambar rusak/terlalu besar, serta normalisasi tensor NCHW yang konsisten.
 */
class ImagePreprocessor(
    private val maxAllowedDimension: Int = AppConstants.MAX_SAFE_IMAGE_DIMENSION,
) {

    fun decodeImageFromUri(
        contentResolver: ContentResolver,
        uri: Uri,
        roleLabel: String,
        preserveOriginalResolution: Boolean,
    ): AppResult<Pair<Bitmap, ImageMetadata>> {
        return try {
            val mimeType = contentResolver.getType(uri)
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return AppResult.Failure(
                    SwapMeError.CorruptedImage(roleLabel),
                )

            decodeImageFromBytes(
                bytes = bytes,
                roleLabel = roleLabel,
                mimeType = mimeType,
                preserveOriginalResolution = preserveOriginalResolution,
            )
        } catch (oom: OutOfMemoryError) {
            AppResult.Failure(SwapMeError.OutOfMemory(cause = oom))
        } catch (t: Throwable) {
            AppResult.Failure(SwapMeError.CorruptedImage(roleLabel, cause = t))
        }
    }

    fun decodeImageFromBytes(
        bytes: ByteArray,
        roleLabel: String,
        mimeType: String? = null,
        preserveOriginalResolution: Boolean = true,
    ): AppResult<Pair<Bitmap, ImageMetadata>> {
        if (bytes.isEmpty() || !hasKnownImageHeader(bytes)) {
            return AppResult.Failure(SwapMeError.CorruptedImage(roleLabel))
        }

        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val rawW = bounds.outWidth
            val rawH = bounds.outHeight
            if (rawW <= 0 || rawH <= 0) {
                return AppResult.Failure(SwapMeError.CorruptedImage(roleLabel))
            }

            if (rawW > maxAllowedDimension || rawH > maxAllowedDimension) {
                return AppResult.Failure(
                    SwapMeError.ImageTooLarge(rawW, rawH, maxAllowedDimension),
                )
            }

            val sampleSize = if (preserveOriginalResolution) {
                1
            } else {
                calculateInSampleSize(rawW, rawH, AppConstants.DEFAULT_SAFE_DECODE_DIMENSION)
            }

            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inMutable = false
            }

            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                ?: return AppResult.Failure(SwapMeError.CorruptedImage(roleLabel))

            val exifOrientation = readExifOrientation(ByteArrayInputStream(bytes))
            val rotated = applyExifOrientation(decoded, exifOrientation)
            if (rotated !== decoded) {
                decoded.recycle()
            }

            val metadata = ImageMetadata(
                width = rotated.width,
                height = rotated.height,
                exifOrientation = exifOrientation,
                mimeType = mimeType ?: bounds.outMimeType,
                fileSizeBytes = bytes.size.toLong(),
            )
            AppResult.Success(rotated to metadata)
        } catch (oom: OutOfMemoryError) {
            AppResult.Failure(SwapMeError.OutOfMemory(cause = oom))
        } catch (t: Throwable) {
            AppResult.Failure(SwapMeError.CorruptedImage(roleLabel, cause = t))
        }
    }

    fun calculateInSampleSize(width: Int, height: Int, maxTargetDimension: Int): Int {
        if (width <= 0 || height <= 0 || maxTargetDimension <= 0) return 1
        var sampleSize = 1
        val largest = max(width, height)
        while ((largest / sampleSize) > maxTargetDimension) {
            sampleSize *= 2
        }
        return sampleSize
    }

    fun readExifOrientation(inputStream: InputStream): Int {
        return try {
            inputStream.use { stream ->
                val exif = ExifInterface(stream)
                exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }
        } catch (_: Throwable) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    fun exifOrientationToDegrees(orientation: Int): Pair<Float, Boolean> {
        return when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f to false
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f to false
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f to false
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> 0f to true
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180f to true
            ExifInterface.ORIENTATION_TRANSPOSE -> 90f to true
            ExifInterface.ORIENTATION_TRANSVERSE -> 270f to true
            else -> 0f to false
        }
    }

    fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val (degrees, flipHorizontal) = exifOrientationToDegrees(orientation)
        if (degrees == 0f && !flipHorizontal) return bitmap
        val matrix = Matrix().apply {
            if (flipHorizontal) postScale(-1f, 1f)
            if (degrees != 0f) postRotate(degrees)
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    /**
     * Mengonversi Bitmap ARGB ke array float32 NCHW [1, 3, H, W] dengan normalisasi konsisten.
     */
    fun bitmapToNchwFloatArray(
        bitmap: Bitmap,
        targetWidth: Int,
        targetHeight: Int,
        mean: FloatArray = floatArrayOf(127.5f, 127.5f, 127.5f),
        std: FloatArray = floatArrayOf(128.0f, 128.0f, 128.0f),
        bgrOrder: Boolean = false,
    ): FloatArray {
        val scaled = if (bitmap.width == targetWidth && bitmap.height == targetHeight) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
        }
        val pixels = IntArray(targetWidth * targetHeight)
        scaled.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight)
        if (scaled !== bitmap) scaled.recycle()

        return pixelsToNchwFloatArray(
            argbPixels = pixels,
            width = targetWidth,
            height = targetHeight,
            mean = mean,
            std = std,
            bgrOrder = bgrOrder,
        )
    }

    /**
     * Fungsi murni (mudah diuji di JVM unit test tanpa tergantung Canvas/GPU).
     */
    fun pixelsToNchwFloatArray(
        argbPixels: IntArray,
        width: Int,
        height: Int,
        mean: FloatArray = floatArrayOf(127.5f, 127.5f, 127.5f),
        std: FloatArray = floatArrayOf(128.0f, 128.0f, 128.0f),
        bgrOrder: Boolean = false,
    ): FloatArray {
        val channelSize = width * height
        require(argbPixels.size == channelSize) {
            "Jumlah pixel (${argbPixels.size}) tidak sesuai dengan ${width}x$height."
        }
        val output = FloatArray(3 * channelSize)
        for (i in 0 until channelSize) {
            val px = argbPixels[i]
            val r = ((px shr 16) and 0xFF).toFloat()
            val g = ((px shr 8) and 0xFF).toFloat()
            val b = (px and 0xFF).toFloat()
            val c0 = if (bgrOrder) b else r
            val c1 = g
            val c2 = if (bgrOrder) r else b
            output[i] = (c0 - mean[0]) / std[0]
            output[channelSize + i] = (c1 - mean[1]) / std[1]
            output[2 * channelSize + i] = (c2 - mean[2]) / std[2]
        }
        return output
    }

    /**
     * Memeriksa signature header byte file gambar (JPEG, PNG, WebP, GIF, BMP, HEIC/HEIF)
     * agar file rusak/non-gambar langsung ditolak sebelum alokasi Bitmap.
     */
    fun hasKnownImageHeader(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        val isJpeg = b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF
        val isPng = b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47
        val isGif = b0 == 0x47 && b1 == 0x49 && b2 == 0x46
        val isBmp = b0 == 0x42 && b1 == 0x4D
        val isWebp = b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46 &&
            bytes[8].toInt().toChar() == 'W' && bytes[9].toInt().toChar() == 'E' &&
            bytes[10].toInt().toChar() == 'B' && bytes[11].toInt().toChar() == 'P'
        val isHeif = bytes[4].toInt().toChar() == 'f' && bytes[5].toInt().toChar() == 't' &&
            bytes[6].toInt().toChar() == 'y' && bytes[7].toInt().toChar() == 'p'
        return isJpeg || isPng || isGif || isBmp || isWebp || isHeif
    }
}
