package com.example.ai

import ai.onnxruntime.OnnxTensor
import android.os.Debug
import com.example.common.AppConstants
import com.example.common.AppResult
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.ModelSpec
import com.example.domain.model.ModelStatus
import java.io.File
import java.nio.FloatBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/**
 * Status granular validasi model ONNX asli (Stage 2B.1).
 * Membedakan secara tegas antara file ditemukan, hash terverifikasi, metadata cocok,
 * session berhasil dibuat, dan inferensi asli berhasil dijalankan.
 */
enum class RealModelValidationStage(val label: String) {
    MODEL_FILE_FOUND("MODEL_FILE_FOUND"),
    MODEL_HASH_VERIFIED("MODEL_HASH_VERIFIED"),
    MODEL_METADATA_VERIFIED("MODEL_METADATA_VERIFIED"),
    MODEL_SESSION_CREATED("MODEL_SESSION_CREATED"),
    REAL_INFERENCE_SUCCESS("REAL_INFERENCE_SUCCESS"),
    MODEL_VALIDATION_FAILED("MODEL_VALIDATION_FAILED"),
}

data class RealModelValidationEntry(
    val modelId: String,
    val displayName: String,
    val fileName: String,
    val stage: RealModelValidationStage,
    val fileFound: Boolean = false,
    val fileSizeBytes: Long? = null,
    val computedSha256: String? = null,
    val expectedSha256: String? = null,
    val hashStatus: String = "-",
    val detectedOpset: Int? = null,
    val actualInputsSummary: String = "-",
    val actualOutputsSummary: String = "-",
    val tensorContractMatched: Boolean = false,
    val sessionCreated: Boolean = false,
    val inferenceExecuted: Boolean = false,
    val outputFiniteAndValid: Boolean = false,
    val sessionClosedCleanly: Boolean = false,
    val providerRequested: ExecutionProvider = ExecutionProvider.CPU_XNNPACK,
    val providerUsed: ExecutionProvider? = null,
    val usedCpuFallback: Boolean = false,
    val ramBeforeMb: Double = 0.0,
    val ramAfterLoadMb: Double = 0.0,
    val ramPeakMb: Double = 0.0,
    val loadTimeMs: Long = 0L,
    val inferenceTimeMs: Long = 0L,
    val detail: String = "",
)

/**
 * Validator model ONNX asli berbasis ONNX Runtime Android.
 *
 * Ketentuan Stage 2B.1:
 * - Tidak menggunakan fake engine atau mock inference.
 * - Membuka setiap session secara sekuensial dan langsung menutupnya (`use {}`) untuk mencegah OOM (ghost_3_256.onnx ~856 MB).
 * - Tidak pernah mengunduh model otomatis atau menyimpan embedding/data wajah.
 * - Tidak memaksakan inferensi bila metadata/tensor berbeda dari kontrak manifest.
 */
class RealModelValidator(
    private val modelManager: ModelManager,
    private val sessionFactory: OrtSessionFactory,
) {
    suspend fun validateAllRequiredModels(
        preferredProvider: ExecutionProvider = ExecutionProvider.CPU_XNNPACK,
    ): List<RealModelValidationEntry> {
        val manifestRes = modelManager.loadManifest()
        if (manifestRes is AppResult.Failure) return emptyList()
        val requiredSpecs = (manifestRes as AppResult.Success).data.models.filter { it.required }
        return requiredSpecs.map { spec ->
            coroutineContext.ensureActive()
            validateSingleModel(spec, preferredProvider)
        }
    }

    suspend fun validateSingleModel(
        spec: ModelSpec,
        preferredProvider: ExecutionProvider = ExecutionProvider.CPU_XNNPACK,
    ): RealModelValidationEntry {
        val ramBefore = currentHeapUsedMb()
        val expectedHash = spec.expectedSha256?.takeIf { it.isNotBlank() }
        val file = modelManager.getInstalledModelPath(spec.id)?.let { File(it) }
        if (file == null || !file.exists() || !file.isFile) {
            return RealModelValidationEntry(
                modelId = spec.id,
                displayName = spec.displayName,
                fileName = spec.fileName,
                stage = RealModelValidationStage.MODEL_VALIDATION_FAILED,
                fileFound = false,
                expectedSha256 = expectedHash,
                hashStatus = if (expectedHash == null) "UNPINNED" else "MISSING_FILE",
                providerRequested = preferredProvider,
                ramBeforeMb = ramBefore,
                detail = "MODEL_NOT_INSTALLED: file ${spec.fileName} tidak ditemukan di penyimpanan lokal.",
            )
        }

        // Tahap 1: MODEL_FILE_FOUND + ukuran file
        val fileSize = file.length()
        if (fileSize < spec.minSizeBytes) {
            return RealModelValidationEntry(
                modelId = spec.id,
                displayName = spec.displayName,
                fileName = spec.fileName,
                stage = RealModelValidationStage.MODEL_VALIDATION_FAILED,
                fileFound = true,
                fileSizeBytes = fileSize,
                expectedSha256 = expectedHash,
                hashStatus = if (expectedHash == null) "UNPINNED" else "NOT_CHECKED",
                providerRequested = preferredProvider,
                ramBeforeMb = ramBefore,
                detail = "Ukuran file tidak memenuhi batas minimal ($fileSize < ${spec.minSizeBytes} byte).",
            )
        }

        // Tahap 2: SHA-256 (jujur jika manifest null -> UNPINNED)
        val sha256 = modelManager.computeSha256(file)
        val hashStatus: String
        if (expectedHash != null) {
            if (!sha256.equals(expectedHash, ignoreCase = true)) {
                return RealModelValidationEntry(
                    modelId = spec.id,
                    displayName = spec.displayName,
                    fileName = spec.fileName,
                    stage = RealModelValidationStage.MODEL_VALIDATION_FAILED,
                    fileFound = true,
                    fileSizeBytes = fileSize,
                    computedSha256 = sha256,
                    expectedSha256 = expectedHash,
                    hashStatus = "MISMATCH",
                    providerRequested = preferredProvider,
                    ramBeforeMb = ramBefore,
                    detail = "SHA-256 tidak cocok dengan manifest.",
                )
            }
            hashStatus = "MATCH"
        } else {
            hashStatus = "UNPINNED"
        }

        // Tahap 3: Opset header check
        val detectedOpset = OnnxOpsetInspector.readDefaultOpset(file)
        if (detectedOpset != null) {
            val opsetCheck = modelManager.validateOpsetCompatibility(spec, detectedOpset)
            if (opsetCheck is AppResult.Failure) {
                return RealModelValidationEntry(
                    modelId = spec.id,
                    displayName = spec.displayName,
                    fileName = spec.fileName,
                    stage = RealModelValidationStage.MODEL_VALIDATION_FAILED,
                    fileFound = true,
                    fileSizeBytes = fileSize,
                    computedSha256 = sha256,
                    expectedSha256 = expectedHash,
                    hashStatus = hashStatus,
                    detectedOpset = detectedOpset,
                    providerRequested = preferredProvider,
                    ramBeforeMb = ramBefore,
                    detail = opsetCheck.error.userMessage,
                )
            }
        }

        // Tahap 4 & 5: Buka OrtSession asli, validasi metadata tensor, lalu jalankan real inference uji
        val loadStartNs = System.nanoTime()
        var sessionCreated = false
        var closedCleanly = false
        var providerUsed: ExecutionProvider? = null
        var usedCpuFallback = false
        var actualInShapes: Map<String, List<Long>> = emptyMap()
        var actualOutShapes: Map<String, List<Long>> = emptyMap()
        var actualInTypes: Map<String, String> = emptyMap()
        var actualOutTypes: Map<String, String> = emptyMap()

        return try {
            coroutineContext.ensureActive()
            val selection = sessionFactory.createSession(file.absolutePath, preferredProvider)
            val loadMs = (System.nanoTime() - loadStartNs) / 1_000_000L
            val ramAfterLoad = currentHeapUsedMb()
            var ramPeak = maxOf(ramBefore, ramAfterLoad)
            sessionCreated = true
            providerUsed = selection.providerUsed
            usedCpuFallback = selection.usedCpuFallback

            val result = selection.session.use { session ->
                actualInShapes = OrtTensorInspector.extractShapes(session.inputInfo)
                actualOutShapes = OrtTensorInspector.extractShapes(session.outputInfo)
                actualInTypes = OrtTensorInspector.extractDataTypes(session.inputInfo)
                actualOutTypes = OrtTensorInspector.extractDataTypes(session.outputInfo)

                val inSummary = actualInShapes.entries.joinToString {
                    "${it.key}:${it.value}(${actualInTypes[it.key] ?: "?"})"
                }
                val outSummary = actualOutShapes.entries.joinToString {
                    "${it.key}:${it.value}(${actualOutTypes[it.key] ?: "?"})"
                }

                // Hentikan bila kontrak tensor berbeda — jangan memaksakan inferensi
                val contractRes = modelManager.validateTensorContract(
                    spec = spec,
                    actualInputs = actualInShapes,
                    actualOutputs = actualOutShapes,
                    actualInputTypes = actualInTypes,
                    actualOutputTypes = actualOutTypes,
                )
                if (contractRes is AppResult.Failure) {
                    return@use RealModelValidationEntry(
                        modelId = spec.id,
                        displayName = spec.displayName,
                        fileName = spec.fileName,
                        stage = RealModelValidationStage.MODEL_SESSION_CREATED,
                        fileFound = true,
                        fileSizeBytes = fileSize,
                        computedSha256 = sha256,
                        expectedSha256 = expectedHash,
                        hashStatus = hashStatus,
                        detectedOpset = detectedOpset,
                        actualInputsSummary = inSummary,
                        actualOutputsSummary = outSummary,
                        tensorContractMatched = false,
                        sessionCreated = true,
                        inferenceExecuted = false,
                        providerRequested = preferredProvider,
                        providerUsed = providerUsed,
                        usedCpuFallback = usedCpuFallback,
                        ramBeforeMb = ramBefore,
                        ramAfterLoadMb = ramAfterLoad,
                        ramPeakMb = ramPeak,
                        loadTimeMs = loadMs,
                        detail = "MODEL_INCOMPATIBLE: ${contractRes.error.userMessage}",
                    )
                }

                // Jalankan real inference menggunakan tensor input float32 sesuai kontrak model
                coroutineContext.ensureActive()
                val env = sessionFactory.getOrCreateEnvironment()
                val inputTensors = LinkedHashMap<String, OnnxTensor>()
                val inferStartNs = System.nanoTime()
                try {
                    for ((name, rawShape) in actualInShapes) {
                        val concreteShape = LongArray(rawShape.size) { idx ->
                            val d = rawShape[idx]
                            if (d > 0L) d else 1L
                        }
                        val count = concreteShape.fold(1L) { acc, v -> acc * v }.toInt()
                        val data = FloatArray(count) { i ->
                            // Nilai uji sintetis netral & valid range (bukan data wajah nyata)
                            if (spec.id == AppConstants.MODEL_ID_DETECTOR) 128f else ((i % 17) - 8) * 0.05f
                        }
                        inputTensors[name] = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), concreteShape)
                    }
                    session.run(inputTensors).use { outputs ->
                        val inferMs = (System.nanoTime() - inferStartNs) / 1_000_000L
                        ramPeak = maxOf(ramPeak, currentHeapUsedMb())
                        var allFinite = true
                        var invalidDetail = ""
                        for ((outName, expectedShape) in actualOutShapes) {
                            val ov = outputs.get(outName)
                            if (!ov.isPresent) {
                                allFinite = false
                                invalidDetail = "Output '$outName' tidak hadir saat inferensi."
                                break
                            }
                            val flat = OrtTensorInspector.readFloatTensorFlat(ov.get())
                            if (flat == null || flat.isEmpty()) {
                                allFinite = false
                                invalidDetail = "Output '$outName' kosong atau bukan float32."
                                break
                            }
                            val expectedCount = expectedShape
                                .map { if (it > 0L) it else 1L }
                                .fold(1L) { acc, v -> acc * v }
                            if (flat.size.toLong() != expectedCount) {
                                allFinite = false
                                invalidDetail = "Jumlah elemen '$outName'=${flat.size}, diharapkan $expectedCount."
                                break
                            }
                            if (flat.any { !it.isFinite() }) {
                                allFinite = false
                                invalidDetail = "Output '$outName' mengandung NaN/Infinity."
                                break
                            }
                        }

                        RealModelValidationEntry(
                            modelId = spec.id,
                            displayName = spec.displayName,
                            fileName = spec.fileName,
                            stage = if (allFinite) {
                                RealModelValidationStage.REAL_INFERENCE_SUCCESS
                            } else {
                                RealModelValidationStage.MODEL_VALIDATION_FAILED
                            },
                            fileFound = true,
                            fileSizeBytes = fileSize,
                            computedSha256 = sha256,
                            expectedSha256 = expectedHash,
                            hashStatus = hashStatus,
                            detectedOpset = detectedOpset,
                            actualInputsSummary = inSummary,
                            actualOutputsSummary = outSummary,
                            tensorContractMatched = true,
                            sessionCreated = true,
                            inferenceExecuted = true,
                            outputFiniteAndValid = allFinite,
                            providerRequested = preferredProvider,
                            providerUsed = providerUsed,
                            usedCpuFallback = usedCpuFallback,
                            ramBeforeMb = ramBefore,
                            ramAfterLoadMb = ramAfterLoad,
                            ramPeakMb = ramPeak,
                            loadTimeMs = loadMs,
                            inferenceTimeMs = inferMs,
                            detail = if (allFinite) {
                                val hashWarn = if (hashStatus == "UNPINNED") {
                                    " (UNPINNED — integritas hash belum terverifikasi terhadap manifest)."
                                } else {
                                    "."
                                }
                                "Inferensi ONNX asli sukses, seluruh output finite & sesuai dimensi$hashWarn"
                            } else {
                                invalidDetail
                            },
                        )
                    }
                } finally {
                    inputTensors.values.forEach { runCatching { it.close() } }
                }
            }
            closedCleanly = true
            result.copy(sessionClosedCleanly = closedCleanly)
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            RealModelValidationEntry(
                modelId = spec.id,
                displayName = spec.displayName,
                fileName = spec.fileName,
                stage = RealModelValidationStage.MODEL_VALIDATION_FAILED,
                fileFound = true,
                fileSizeBytes = fileSize,
                computedSha256 = sha256,
                expectedSha256 = expectedHash,
                hashStatus = hashStatus,
                detectedOpset = detectedOpset,
                sessionCreated = sessionCreated,
                sessionClosedCleanly = true,
                providerRequested = preferredProvider,
                providerUsed = providerUsed,
                usedCpuFallback = usedCpuFallback,
                ramBeforeMb = ramBefore,
                ramPeakMb = currentHeapUsedMb(),
                detail = "OUT_OF_MEMORY saat memuat/menjalankan ${spec.fileName}: ${oom.message ?: "heap/native penuh"}",
            )
        } catch (t: Throwable) {
            RealModelValidationEntry(
                modelId = spec.id,
                displayName = spec.displayName,
                fileName = spec.fileName,
                stage = if (sessionCreated) {
                    RealModelValidationStage.MODEL_SESSION_CREATED
                } else {
                    RealModelValidationStage.MODEL_VALIDATION_FAILED
                },
                fileFound = true,
                fileSizeBytes = fileSize,
                computedSha256 = sha256,
                expectedSha256 = expectedHash,
                hashStatus = hashStatus,
                detectedOpset = detectedOpset,
                sessionCreated = sessionCreated,
                sessionClosedCleanly = true,
                providerRequested = preferredProvider,
                providerUsed = providerUsed,
                usedCpuFallback = usedCpuFallback,
                ramBeforeMb = ramBefore,
                ramPeakMb = currentHeapUsedMb(),
                detail = "${t::class.java.simpleName}: ${t.message ?: "gagal validasi model"}",
            )
        }
    }

    companion object {
        fun currentHeapUsedMb(): Double {
            val rt = Runtime.getRuntime()
            val jvmUsed = (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
            val nativeUsed = runCatching { Debug.getNativeHeapAllocatedSize() }.getOrDefault(0L)
            return (jvmUsed + nativeUsed) / (1024.0 * 1024.0)
        }
    }
}
