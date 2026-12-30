package com.example

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AlignedFaceOutput
import com.example.ai.FaceAlignmentEngine
import com.example.ai.FaceDetectionEngine
import com.example.ai.FaceRestorationEngine
import com.example.ai.FaceRestorationOutput
import com.example.ai.FaceSwapEngine
import com.example.ai.FaceSwapOutput
import com.example.common.AppResult
import com.example.common.DispatcherProvider
import com.example.common.SwapMeError
import com.example.data.DefaultSwapRepository
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.FaceBox
import com.example.domain.model.FaceDetectionResult
import com.example.domain.model.FaceLandmarks
import com.example.domain.model.LastResultItem
import com.example.domain.model.InferenceSettings
import com.example.domain.model.ModelLocation
import com.example.domain.model.ModelRole
import com.example.domain.model.ModelSpec
import com.example.domain.model.ModelStatus
import com.example.domain.model.ModelSuiteStatus
import com.example.domain.model.ModelValidationResult
import com.example.domain.model.OutputFormat
import com.example.domain.model.SwapRequest
import com.example.domain.repository.LastResultRepository
import com.example.domain.repository.ModelRepository
import com.example.domain.repository.SwapPipelineEvent
import com.example.imageprocessing.FaceBlender
import com.example.imageprocessing.ImagePreprocessor
import com.example.imageprocessing.TempFileManager
import com.example.storage.LocalFileStorage
import com.example.storage.MediaStoreGallerySaver
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SwapPipelineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatchers = object : DispatcherProvider {
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
    }

    private fun createTempPng(name: String): Uri {
        val file = tempFolder.newFile(name)
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return Uri.fromFile(file)
    }

    private fun fakeModelRepo(ready: Boolean): ModelRepository {
        val status = if (ready) ModelStatus.MODEL_READY else ModelStatus.MODEL_NOT_INSTALLED
        val spec = ModelSpec(
            id = "face_detector",
            role = ModelRole.DETECTION,
            displayName = "Detector",
            fileName = "face_detector.onnx",
            required = true,
            minSizeBytes = 10,
            inputTensorName = "input",
            inputWidth = 640,
            inputHeight = 640,
            licenseRequirement = "Apache-2.0",
            description = "Test",
        )
        val suite = ModelSuiteStatus(
            manifestVersion = 1,
            manifestNotes = "",
            items = listOf(
                ModelValidationResult(spec, status, source = ModelLocation.INTERNAL_STORAGE, message = ""),
            ),
        )
        return object : ModelRepository {
            override val modelSuiteStatus: Flow<ModelSuiteStatus> = MutableStateFlow(suite)
            override suspend fun refreshStatus(): ModelSuiteStatus = suite
            override suspend fun importModelFromUri(modelId: String, uri: Uri) =
                AppResult.Failure(SwapMeError.ModelNotInstalled(listOf(modelId)))
            override suspend fun removeModel(modelId: String) = AppResult.Success(suite)
            override fun getInstalledModelPath(modelId: String): String? = if (ready) "/tmp/$modelId.onnx" else null
        }
    }

    private fun emptyLastResultRepo(
        initial: LastResultItem? = null,
    ): Pair<LastResultRepository, MutableStateFlow<LastResultItem?>> {
        val state = MutableStateFlow(initial)
        val repo = object : LastResultRepository {
            override fun observeLastResult(): Flow<LastResultItem?> = state
            override suspend fun saveLastResult(item: LastResultItem): AppResult<Unit> {
                state.value = item
                return AppResult.Success(Unit)
            }
            override suspend fun deleteLastResult(): AppResult<Unit> {
                state.value = null
                return AppResult.Success(Unit)
            }
        }
        return repo to state
    }

    private fun buildRepo(
        modelsReady: Boolean,
        detectionResult: AppResult<FaceDetectionResult>,
        lastResultRepo: LastResultRepository = emptyLastResultRepo().first,
    ): Pair<DefaultSwapRepository, TempFileManager> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempMgr = TempFileManager(tempFolder.newFolder("tmp_${System.nanoTime()}"))
        val fileStorage = LocalFileStorage(tempFolder.newFolder("res_${System.nanoTime()}"))
        val repo = DefaultSwapRepository(
            contentResolver = context.contentResolver,
            modelRepository = fakeModelRepo(modelsReady),
            lastResultRepository = lastResultRepo,
            preprocessor = ImagePreprocessor(),
            faceDetectionEngine = object : FaceDetectionEngine {
                override suspend fun detectFaces(
                    bitmap: Bitmap,
                    roleLabel: String,
                    preferredProvider: ExecutionProvider,
                ) = detectionResult
            },
            faceAlignmentEngine = object : FaceAlignmentEngine {
                override suspend fun detectLandmarks(
                    bitmap: Bitmap,
                    faceBox: FaceBox,
                    preferredProvider: ExecutionProvider,
                ) = AppResult.Failure(SwapMeError.ModelNotInstalled(listOf("face_landmarker")))
                override suspend fun alignFace(
                    bitmap: Bitmap,
                    landmarks: FaceLandmarks,
                    outputSize: Int,
                ): AppResult<AlignedFaceOutput> = AppResult.Failure(SwapMeError.Unexpected("unused"))
            },
            faceSwapEngine = object : FaceSwapEngine {
                override suspend fun swapFace(
                    sourceAligned: Bitmap,
                    targetAligned: Bitmap,
                    preferredProvider: ExecutionProvider,
                ): AppResult<FaceSwapOutput> = AppResult.Failure(SwapMeError.ModelNotInstalled(listOf("face_swapper")))
            },
            faceRestorationEngine = object : FaceRestorationEngine {
                override suspend fun restoreFace(
                    swappedFaceBitmap: Bitmap,
                    preferredProvider: ExecutionProvider,
                ): AppResult<FaceRestorationOutput> = AppResult.Success(
                    FaceRestorationOutput(swappedFaceBitmap, false, ExecutionProvider.CPU_XNNPACK, false),
                )
            },
            faceBlender = FaceBlender(),
            tempFileManager = tempMgr,
            localFileStorage = fileStorage,
            gallerySaver = MediaStoreGallerySaver(context),
            dispatchers = testDispatchers,
        )
        return repo to tempMgr
    }

    @Test
    fun executeFaceSwap_whenModelsMissing_returnsModelNotInstalled() = runTest {
        val src = createTempPng("src1.png")
        val tgt = createTempPng("tgt1.png")
        val (repo, tempMgr) = buildRepo(
            modelsReady = false,
            detectionResult = AppResult.Failure(SwapMeError.FaceNotFound("test")),
        )
        tempMgr.createTempFile("leftover", "tmp").writeText("scratch")

        val events = repo.executeFaceSwap(
            SwapRequest(src.toString(), tgt.toString(), null, InferenceSettings()),
        ).toList()

        val failed = events.filterIsInstance<SwapPipelineEvent.Failed>().single()
        assertTrue(failed.error is SwapMeError.ModelNotInstalled)
        assertEquals(0L, tempMgr.currentTempUsageBytes())
    }

    @Test
    fun executeFaceSwap_whenNoFaceFound_returnsFaceNotFound() = runTest {
        val src = createTempPng("src2.png")
        val tgt = createTempPng("tgt2.png")
        val (repo, _) = buildRepo(
            modelsReady = true,
            detectionResult = AppResult.Success(
                FaceDetectionResult(emptyList(), 64, 64, ExecutionProvider.CPU_XNNPACK),
            ),
        )

        val events = repo.executeFaceSwap(
            SwapRequest(src.toString(), tgt.toString(), null, InferenceSettings()),
        ).toList()

        val failed = events.filterIsInstance<SwapPipelineEvent.Failed>().single()
        assertTrue(failed.error is SwapMeError.FaceNotFound)
    }

    @Test
    fun executeFaceSwap_whenMultipleFacesWithoutSelection_requiresUserChoice() = runTest {
        val src = createTempPng("src3.png")
        val tgt = createTempPng("tgt3.png")
        val twoFaces = listOf(
            FaceBox(0, 0.1f, 0.1f, 0.4f, 0.5f, 0.9f),
            FaceBox(1, 0.5f, 0.1f, 0.9f, 0.5f, 0.9f),
        )
        val (repo, _) = buildRepo(
            modelsReady = true,
            detectionResult = AppResult.Success(
                FaceDetectionResult(twoFaces, 64, 64, ExecutionProvider.CPU_XNNPACK),
            ),
        )

        val events = repo.executeFaceSwap(
            SwapRequest(src.toString(), tgt.toString(), selectedTargetFaceId = null, InferenceSettings()),
        ).toList()

        val failed = events.filterIsInstance<SwapPipelineEvent.Failed>().single()
        assertTrue(failed.error is SwapMeError.MultipleFacesRequireSelection)
    }

    @Test
    fun executeFaceSwap_whenCorruptedImage_returnsCorruptedImageError() = runTest {
        val badFile = File(tempFolder.root, "corrupt.jpg").apply { writeText("corrupt-bytes") }
        val tgt = createTempPng("tgt4.png")
        val (repo, _) = buildRepo(
            modelsReady = true,
            detectionResult = AppResult.Success(
                FaceDetectionResult(emptyList(), 64, 64, ExecutionProvider.CPU_XNNPACK),
            ),
        )

        val events = repo.executeFaceSwap(
            SwapRequest(Uri.fromFile(badFile).toString(), tgt.toString(), null, InferenceSettings()),
        ).toList()

        val failed = events.filterIsInstance<SwapPipelineEvent.Failed>().single()
        assertTrue(failed.error is SwapMeError.CorruptedImage)
    }

    @Test
    fun executeFaceSwap_whenNewSwapFails_preservesPreviousLastResult() = runTest {
        val src = createTempPng("src_keep.png")
        val tgt = createTempPng("tgt_keep.png")
        val existing = LastResultItem(
            id = "prev-valid",
            beforeImagePath = "/internal/before_prev.jpg",
            afterImagePath = "/internal/after_prev.jpg",
            outputWidth = 1080,
            outputHeight = 1440,
            outputFormat = OutputFormat.JPEG,
            executionProvider = ExecutionProvider.CPU_XNNPACK,
            usedCpuFallback = false,
            createdAtEpochMs = 1700000000L,
        )
        val (lastResultRepo, state) = emptyLastResultRepo(initial = existing)
        val (repo, _) = buildRepo(
            modelsReady = true,
            detectionResult = AppResult.Success(
                FaceDetectionResult(emptyList(), 64, 64, ExecutionProvider.CPU_XNNPACK),
            ),
            lastResultRepo = lastResultRepo,
        )

        val events = repo.executeFaceSwap(
            SwapRequest(src.toString(), tgt.toString(), null, InferenceSettings()),
        ).toList()

        assertTrue(events.any { it is SwapPipelineEvent.Failed })
        assertEquals("prev-valid", state.value?.id)
        assertEquals("/internal/after_prev.jpg", state.value?.afterImagePath)
    }
}
