package com.example.common

import android.content.Context
import androidx.room.Room
import com.example.ai.ArcFaceEmbeddingEngine
import com.example.ai.CrossFaceEmbeddingConverter
import com.example.ai.FaceAlignmentEngine
import com.example.ai.FaceDetectionEngine
import com.example.ai.FaceRestorationEngine
import com.example.ai.FaceSwapEngine
import com.example.ai.FaceSwapPipeline
import com.example.ai.GhostFaceSwapEngine
import com.example.ai.ModelManager
import com.example.ai.OnnxArcFaceEmbeddingEngine
import com.example.ai.OnnxCrossFaceEmbeddingConverter
import com.example.ai.OnnxFaceAlignmentEngine
import com.example.ai.OnnxFaceDetectionEngine
import com.example.ai.OnnxFaceRestorationEngine
import com.example.ai.OrtSessionFactory
import com.example.ai.RealModelValidator
import com.example.data.DataStoreSettingsRepository
import com.example.data.DefaultModelRepository
import com.example.data.DefaultSwapRepository
import com.example.data.RoomLastResultRepository
import com.example.domain.repository.LastResultRepository
import com.example.domain.repository.ModelRepository
import com.example.domain.repository.SettingsRepository
import com.example.domain.repository.SwapRepository
import com.example.domain.usecase.CheckModelsUseCase
import com.example.domain.usecase.DetectFacesUseCase
import com.example.domain.usecase.ExecuteFaceSwapUseCase
import com.example.domain.usecase.ManageLastResultUseCase
import com.example.domain.usecase.SaveResultToGalleryUseCase
import com.example.imageprocessing.FaceBlender
import com.example.imageprocessing.ImagePreprocessor
import com.example.imageprocessing.ImageTransformation
import com.example.imageprocessing.OpenCvInitializer
import com.example.imageprocessing.OpenCvStatus
import com.example.imageprocessing.TempFileManager
import com.example.storage.HistoryDatabase
import com.example.storage.LocalFileStorage
import com.example.storage.LocalSettingsDataStore
import com.example.storage.MediaStoreGallerySaver
import java.io.File

/**
 * Manual Dependency Injection container untuk SwapMe.
 * Menghindari overhead annotation processor dan menjaga arsitektur bersih & mudah diuji.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val dispatchers: DispatcherProvider = DefaultDispatcherProvider()

    val openCvStatus: OpenCvStatus by lazy { OpenCvInitializer.ensureInitialized() }
    val ortSessionFactory: OrtSessionFactory by lazy { OrtSessionFactory() }

    val imagePreprocessor: ImagePreprocessor by lazy { ImagePreprocessor() }
    val imageTransformation: ImageTransformation by lazy { ImageTransformation() }
    val faceBlender: FaceBlender by lazy { FaceBlender() }

    val tempFileManager: TempFileManager by lazy {
        TempFileManager(File(appContext.cacheDir, AppConstants.TEMP_CACHE_SUBDIR))
    }

    val localFileStorage: LocalFileStorage by lazy {
        LocalFileStorage(File(appContext.filesDir, AppConstants.LOCAL_RESULTS_DIR))
    }

    val gallerySaver: MediaStoreGallerySaver by lazy {
        MediaStoreGallerySaver(appContext)
    }

    val modelManager: ModelManager by lazy {
        ModelManager(
            modelsDirectory = File(appContext.filesDir, AppConstants.INTERNAL_MODELS_DIR),
            manifestProvider = {
                appContext.assets.open(AppConstants.MODEL_MANIFEST_ASSET_PATH)
                    .bufferedReader()
                    .use { it.readText() }
            },
            assetModelExists = { fileName ->
                runCatching {
                    val assetPath = "${AppConstants.INTERNAL_MODELS_DIR}/$fileName"
                    appContext.assets.openFd(assetPath).use { it.length }
                }.getOrNull()
            },
        )
    }

    val faceDetectionEngine: FaceDetectionEngine by lazy {
        OnnxFaceDetectionEngine(modelManager, ortSessionFactory, imagePreprocessor)
    }

    val faceAlignmentEngine: FaceAlignmentEngine by lazy {
        OnnxFaceAlignmentEngine(modelManager, ortSessionFactory, imageTransformation)
    }

    val arcFaceEmbeddingEngine: ArcFaceEmbeddingEngine by lazy {
        OnnxArcFaceEmbeddingEngine(modelManager, ortSessionFactory)
    }

    val crossFaceEmbeddingConverter: CrossFaceEmbeddingConverter by lazy {
        OnnxCrossFaceEmbeddingConverter(modelManager, ortSessionFactory)
    }

    val ghostFaceSwapEngine: GhostFaceSwapEngine by lazy {
        GhostFaceSwapEngine(modelManager, ortSessionFactory)
    }

    val faceSwapEngine: FaceSwapEngine by lazy { ghostFaceSwapEngine }

    val faceSwapPipeline: FaceSwapPipeline by lazy {
        FaceSwapPipeline(
            faceDetectionEngine = faceDetectionEngine,
            faceAlignmentEngine = faceAlignmentEngine,
            arcFaceEmbeddingEngine = arcFaceEmbeddingEngine,
            crossFaceConverter = crossFaceEmbeddingConverter,
            ghostFaceSwapEngine = ghostFaceSwapEngine,
            imageTransformation = imageTransformation,
            faceBlender = faceBlender,
        )
    }

    val faceRestorationEngine: FaceRestorationEngine by lazy {
        OnnxFaceRestorationEngine(modelManager, ortSessionFactory)
    }

    val realModelValidator: RealModelValidator by lazy {
        RealModelValidator(modelManager, ortSessionFactory)
    }

    val diagnosticStore: com.example.ai.InMemoryDiagnosticStore by lazy {
        com.example.ai.InMemoryDiagnosticStore()
    }

    private val historyDatabase: HistoryDatabase by lazy {
        Room.databaseBuilder(
            appContext,
            HistoryDatabase::class.java,
            "swapme_local_history.db",
        ).addMigrations(HistoryDatabase.MIGRATION_1_2)
            .build()
    }

    private val settingsDataStore: LocalSettingsDataStore by lazy {
        LocalSettingsDataStore(appContext)
    }

    val modelRepository: ModelRepository by lazy {
        DefaultModelRepository(modelManager, appContext.contentResolver, dispatchers)
    }

    val lastResultRepository: LastResultRepository by lazy {
        RoomLastResultRepository(historyDatabase.lastResultDao(), localFileStorage, dispatchers)
    }

    val settingsRepository: SettingsRepository by lazy {
        DataStoreSettingsRepository(settingsDataStore)
    }

    val swapRepository: SwapRepository by lazy {
        DefaultSwapRepository(
            contentResolver = appContext.contentResolver,
            modelRepository = modelRepository,
            lastResultRepository = lastResultRepository,
            preprocessor = imagePreprocessor,
            faceDetectionEngine = faceDetectionEngine,
            faceAlignmentEngine = faceAlignmentEngine,
            faceSwapEngine = faceSwapEngine,
            faceRestorationEngine = faceRestorationEngine,
            faceBlender = faceBlender,
            tempFileManager = tempFileManager,
            localFileStorage = localFileStorage,
            gallerySaver = gallerySaver,
            dispatchers = dispatchers,
            faceSwapPipeline = faceSwapPipeline,
            diagnosticStore = diagnosticStore,
        )
    }

    val checkModelsUseCase by lazy { CheckModelsUseCase(modelRepository) }
    val detectFacesUseCase by lazy { DetectFacesUseCase(swapRepository) }
    val executeFaceSwapUseCase by lazy { ExecuteFaceSwapUseCase(swapRepository) }
    val saveResultToGalleryUseCase by lazy { SaveResultToGalleryUseCase(swapRepository) }
    val manageLastResultUseCase by lazy { ManageLastResultUseCase(lastResultRepository) }
}
