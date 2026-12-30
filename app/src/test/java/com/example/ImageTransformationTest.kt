package com.example

import com.example.domain.model.FaceBox
import com.example.domain.model.Point2D
import com.example.imageprocessing.ImageTransformation
import org.junit.Assert.assertEquals
import org.junit.Test

class ImageTransformationTest {

    private val transformation = ImageTransformation()

    @Test
    fun estimateSimilarityTransform_roundTripMatchesPoints() {
        val src = listOf(
            Point2D(10f, 20f),
            Point2D(50f, 20f),
            Point2D(30f, 40f),
            Point2D(15f, 60f),
            Point2D(45f, 60f),
        )
        // Scaled by 2x and translated by (+12, -5)
        val dst = src.map { Point2D(it.x * 2f + 12f, it.y * 2f - 5f) }

        val forward = transformation.estimateSimilarityTransform(src, dst)
        val inverse = transformation.invertAffineMatrix(forward)

        src.zip(dst).forEach { (s, d) ->
            val projected = transformation.transformPoint(forward, s)
            assertEquals(d.x, projected.x, 0.01f)
            assertEquals(d.y, projected.y, 0.01f)

            val back = transformation.transformPoint(inverse, projected)
            assertEquals(s.x, back.x, 0.01f)
            assertEquals(s.y, back.y, 0.01f)
        }
    }

    @Test
    fun canonicalLandmarks_scalesProportionallyFrom112() {
        val pts224 = transformation.canonicalLandmarks(224)
        val pts112 = transformation.canonicalLandmarks(112)
        assertEquals(5, pts224.size)
        assertEquals(pts112[0].x * 2f, pts224[0].x, 0.001f)
        assertEquals(pts112[0].y * 2f, pts224[0].y, 0.001f)
    }

    @Test
    fun clampFaceBox_constrainsCoordinatesWithinUnitBounds() {
        val raw = FaceBox(id = 0, left = -0.2f, top = -0.1f, right = 1.4f, bottom = 1.2f, confidence = 0.9f)
        val clamped = transformation.clampFaceBox(raw)
        assertEquals(0f, clamped.left, 0.0001f)
        assertEquals(0f, clamped.top, 0.0001f)
        assertEquals(1f, clamped.right, 0.0001f)
        assertEquals(1f, clamped.bottom, 0.0001f)
    }
}
