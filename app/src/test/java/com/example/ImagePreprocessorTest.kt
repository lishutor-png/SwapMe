package com.example

import androidx.exifinterface.media.ExifInterface
import com.example.common.AppResult
import com.example.common.SwapMeError
import com.example.imageprocessing.ImagePreprocessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ImagePreprocessorTest {

    private val preprocessor = ImagePreprocessor(maxAllowedDimension = 2048)

    @Test
    fun pixelsToNchwFloatArray_rgbOrder_normalizesConsistently() {
        // 2x1 pixels: pure red (255,0,0) and pure blue (0,0,255)
        val pixels = intArrayOf(
            (0xFF shl 24) or (255 shl 16) or (0 shl 8) or 0,
            (0xFF shl 24) or (0 shl 16) or (0 shl 8) or 255,
        )
        val tensor = preprocessor.pixelsToNchwFloatArray(
            argbPixels = pixels,
            width = 2,
            height = 1,
            mean = floatArrayOf(127.5f, 127.5f, 127.5f),
            std = floatArrayOf(127.5f, 127.5f, 127.5f),
            bgrOrder = false,
        )
        assertEquals(6, tensor.size)
        // R channel
        assertEquals(1f, tensor[0], 0.001f)
        assertEquals(-1f, tensor[1], 0.001f)
        // G channel
        assertEquals(-1f, tensor[2], 0.001f)
        assertEquals(-1f, tensor[3], 0.001f)
        // B channel
        assertEquals(-1f, tensor[4], 0.001f)
        assertEquals(1f, tensor[5], 0.001f)
    }

    @Test
    fun pixelsToNchwFloatArray_bgrOrder_swapsRedAndBlue() {
        val pixels = intArrayOf((0xFF shl 24) or (255 shl 16) or (128 shl 8) or 0)
        val tensor = preprocessor.pixelsToNchwFloatArray(
            argbPixels = pixels,
            width = 1,
            height = 1,
            mean = floatArrayOf(0f, 0f, 0f),
            std = floatArrayOf(255f, 255f, 255f),
            bgrOrder = true,
        )
        assertEquals(0f, tensor[0], 0.001f) // B
        assertEquals(128f / 255f, tensor[1], 0.001f) // G
        assertEquals(1f, tensor[2], 0.001f) // R
    }

    @Test
    fun exifOrientationMapping_returnsExpectedDegreesAndFlip() {
        assertEquals(90f to false, preprocessor.exifOrientationToDegrees(ExifInterface.ORIENTATION_ROTATE_90))
        assertEquals(180f to false, preprocessor.exifOrientationToDegrees(ExifInterface.ORIENTATION_ROTATE_180))
        assertEquals(270f to false, preprocessor.exifOrientationToDegrees(ExifInterface.ORIENTATION_ROTATE_270))
        assertEquals(0f to true, preprocessor.exifOrientationToDegrees(ExifInterface.ORIENTATION_FLIP_HORIZONTAL))
        assertEquals(0f to false, preprocessor.exifOrientationToDegrees(ExifInterface.ORIENTATION_NORMAL))
    }

    @Test
    fun calculateInSampleSize_scalesPowerOfTwoSafely() {
        assertEquals(1, preprocessor.calculateInSampleSize(1200, 900, 2048))
        assertEquals(2, preprocessor.calculateInSampleSize(4000, 3000, 2048))
        assertEquals(4, preprocessor.calculateInSampleSize(8000, 6000, 2048))
    }

    @Test
    fun decodeImageFromBytes_emptyOrCorrupted_returnsCorruptedImageError() {
        val emptyRes = preprocessor.decodeImageFromBytes(ByteArray(0), "Source Face")
        assertTrue(emptyRes is AppResult.Failure)
        assertTrue((emptyRes as AppResult.Failure).error is SwapMeError.CorruptedImage)

        val garbageRes = preprocessor.decodeImageFromBytes("not-an-image".toByteArray(), "Target Photo")
        assertTrue(garbageRes is AppResult.Failure)
        assertTrue((garbageRes as AppResult.Failure).error is SwapMeError.CorruptedImage)
    }

    @Test
    fun decodeImageFromBytes_oversizedImage_returnsImageTooLarge() {
        // Minimal valid PNG header with dimensions 4096x4096 (exceeds test cap 2048)
        val bitmap = android.graphics.Bitmap.createBitmap(100, 100, android.graphics.Bitmap.Config.ARGB_8888)
        val stream = java.io.ByteArrayOutputStream()
        bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream)
        bitmap.recycle()

        val strictPreprocessor = ImagePreprocessor(maxAllowedDimension = 64)
        val res = strictPreprocessor.decodeImageFromBytes(stream.toByteArray(), "Target Photo")
        assertTrue(res is AppResult.Failure)
        assertTrue((res as AppResult.Failure).error is SwapMeError.ImageTooLarge)
    }
}
