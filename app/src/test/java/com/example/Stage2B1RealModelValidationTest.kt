package com.example

import android.content.Context
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import com.example.ai.FaceSwapPipeline
import com.example.ai.GhostFaceSwapEngine
import com.example.ai.ModelManager
import com.example.ai.OnnxArcFaceEmbeddingEngine
import com.example.ai.OnnxCrossFaceEmbeddingConverter
import com.example.ai.OnnxFaceAlignmentEngine
import com.example.ai.OnnxFaceDetectionEngine
import com.example.ai.OrtSessionFactory
import com.example.ai.RealModelValidationStage
import com.example.ai.RealModelValidator
import com.example.common.AppConstants
import com.example.common.AppResult
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.InferenceSettings
import com.example.imageprocessing.FaceBlender
import com.example.imageprocessing.ImagePreprocessor
import com.example.imageprocessing.ImageTransformation
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Pengujian INTEGRASI MODEL ONNX ASLI — Stage 2B.1.
 *
 * ATURAN KEJUJURAN:
 * - TIDAK menggunakan fake engine atau mock inference.
 * - Jika bobot `.onnx` asli tidak tersedia melalui `-Dswapme.models.dir=/path/ke/models`,
 *   pengujian ini di-skip (`NOT RUN`), BUKAN `PASS`.
 * - Untuk menjalankan end-to-end dengan foto uji lokal:
 *   `./gradlew :app:testDebugUnitTest --tests "com.example.Stage2B1RealModelValidationTest" \
 *     -Dswapme.models.dir=/path/to/models \
 *     -Dswapme.test.source=/path/to/source.jpg \
 *     -Dswapme.test.target=/path/to/target.jpg`
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage2B1RealModelValidationTest {

    private fun resolveModelsDir(): File? {
        val raw = System.getProperty("swapme.models.dir")?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val dir = File(raw)
        return dir.takeIf { it.exists() && it.isDirectory }
    }

    private fun createRealModelManager(modelsDir: File): ModelManager {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manifestJson = context.assets.open(AppConstants.MODEL_MANIFEST_ASSET_PATH)
            .bufferedReader()
            .use { it.readText() }
        return ModelManager(modelsDirectory = modelsDir, manifestProvider = { manifestJson })
    }

    @Test
    fun realOnnxModels_loadMetadataCreateSessionRunInferenceAndCloseCleanly() = runTest {
        val modelsDir = resolveModelsDir()
        assumeTrue(
            "NOT RUN: -Dswapme.models.dir tidak diset atau direktori bobot ONNX asli tidak ditemukan.",
            modelsDir != null,
        )

        val manager = createRealModelManager(modelsDir!!)
        val sessionFactory = OrtSessionFactory()
        try {
            val validator = RealModelValidator(manager, sessionFactory)
            val entries = validator.validateAllRequiredModels(ExecutionProvider.CPU_XNNPACK)
            assertEquals(5, entries.size)
            entries.forEach { entry ->
                assertTrue(
                    "Model ${entry.fileName} gagal: stage=${entry.stage} detail=${entry.detail}",
                    entry.stage == RealModelValidationStage.REAL_INFERENCE_SUCCESS,
                )
                assertTrue("Session ${entry.fileName} tidak ditutup bersih", entry.sessionClosedCleanly)
                assertTrue("Output ${entry.fileName} mengandung NaN/Inf atau tidak valid", entry.outputFiniteAndValid)
            }
        } finally {
            sessionFactory.close()
        }
    }

    @Test
    fun realEndToEndGhostSwap_preservesTargetResolutionAndProducesRealOutput() = runTest {
        val modelsDir = resolveModelsDir()
        assumeTrue(
            "NOT RUN: -Dswapme.models.dir tidak diset.",
            modelsDir != null,
        )
        val srcPath = System.getProperty("swapme.test.source")?.trim().orEmpty()
        val tgtPath = System.getProperty("swapme.test.target")?.trim().orEmpty()
        val srcFile = srcPath.takeIf { it.isNotEmpty() }?.let { File(it) }?.takeIf { it.exists() }
        val tgtFile = tgtPath.takeIf { it.isNotEmpty() }?.let { File(it) }?.takeIf { it.exists() }
        assumeTrue(
            "NOT RUN: -Dswapme.test.source atau -Dswapme.test.target tidak ditemukan.",
            srcFile != null && tgtFile != null,
        )

        val srcBmp = BitmapFactory.decodeFile(srcFile!!.absolutePath)!!
        val tgtBmp = BitmapFactory.decodeFile(tgtFile!!.absolutePath)!!
        val manager = createRealModelManager(modelsDir!!)
        val sessionFactory = OrtSessionFactory()
        val transformation = ImageTransformation()
        try {
            val pipeline = FaceSwapPipeline(
                faceDetectionEngine = OnnxFaceDetectionEngine(manager, sessionFactory, ImagePreprocessor()),
                faceAlignmentEngine = OnnxFaceAlignmentEngine(manager, sessionFactory, transformation),
                arcFaceEmbeddingEngine = OnnxArcFaceEmbeddingEngine(manager, sessionFactory),
                crossFaceConverter = OnnxCrossFaceEmbeddingConverter(manager, sessionFactory),
                ghostFaceSwapEngine = GhostFaceSwapEngine(manager, sessionFactory),
                imageTransformation = transformation,
                faceBlender = FaceBlender(),
            )
            val suite = manager.inspectAllModels()
            assertTrue("Dependency stack tidak siap: ${suite.overallStatus}", pipeline.validateDependencies(suite) is AppResult.Success)

            val res = pipeline.run(
                sourceBitmap = srcBmp,
                targetBitmap = tgtBmp,
                selectedTargetFaceId = null,
                settings = InferenceSettings(executionProvider = ExecutionProvider.CPU_XNNPACK),
                captureRawSwapForInspection = true,
            )
            assertTrue("End-to-end swap gagal: $res", res is AppResult.Success)
            val out = (res as AppResult.Success).data
            assertEquals(tgtBmp.width, out.blendedFullResBitmap.width)
            assertEquals(tgtBmp.height, out.blendedFullResBitmap.height)
            out.rawSwappedFace256?.recycle()
            out.blendedFullResBitmap.recycle()
        } finally {
            srcBmp.recycle()
            tgtBmp.recycle()
            sessionFactory.close()
        }
    }
}
