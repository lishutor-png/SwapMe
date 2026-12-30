package com.example.ai

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.example.domain.model.ExecutionProvider
import java.io.Closeable

data class RuntimeCapabilityStatus(
    val ortAvailable: Boolean,
    val ortVersion: String,
    val detail: String,
)

/**
 * Factory sesi ONNX Runtime Android dengan CPU/XNNPACK sebagai baseline dan NNAPI opsional.
 */
class OrtSessionFactory(
    private val selector: ExecutionProviderSelector = ExecutionProviderSelector(),
) : Closeable {

    private var cachedEnv: OrtEnvironment? = null

    fun checkRuntimeAvailability(): RuntimeCapabilityStatus {
        return try {
            val env = getOrCreateEnvironment()
            RuntimeCapabilityStatus(
                ortAvailable = true,
                ortVersion = env.version ?: "unknown",
                detail = "ONNX Runtime Android siap (CPU/XNNPACK baseline aktif)",
            )
        } catch (t: Throwable) {
            RuntimeCapabilityStatus(
                ortAvailable = false,
                ortVersion = "-",
                detail = "Native ONNX Runtime belum aktif di lingkungan ini: ${t.message ?: t::class.java.simpleName}",
            )
        }
    }

    fun getOrCreateEnvironment(): OrtEnvironment {
        return cachedEnv ?: synchronized(this) {
            cachedEnv ?: OrtEnvironment.getEnvironment().also { cachedEnv = it }
        }
    }

    fun createSession(
        modelPath: String,
        preferredProvider: ExecutionProvider,
    ): SessionSelectionResult<OrtSession> {
        val env = getOrCreateEnvironment()
        return selector.createWithFallback(
            requestedProvider = preferredProvider,
            createNnapi = {
                OrtSession.SessionOptions().use { options ->
                    options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                    options.addNnapi()
                    env.createSession(modelPath, options)
                }
            },
            createCpuXnnpack = {
                OrtSession.SessionOptions().use { options ->
                    options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                    options.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
                    try {
                        options.addXnnpack(emptyMap())
                    } catch (_: Throwable) {
                        // Tetap gunakan CPU execution provider standar bila XNNPACK EP tidak tersedia pada ABI tertentu
                    }
                    env.createSession(modelPath, options)
                }
            },
        )
    }

    /**
     * Inspeksi metadata input/output tensor (nama, shape, tipe data) menggunakan OrtSession asli
     * lalu langsung menutup session agar memori native tidak tertahan (penting untuk ghost_3_256.onnx ~856 MB).
     */
    fun probeModelMetadata(modelPath: String): TensorProbeResult {
        val env = getOrCreateEnvironment()
        OrtSession.SessionOptions().use { options ->
            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT)
            options.setIntraOpNumThreads(1)
            env.createSession(modelPath, options).use { session ->
                val inputShapes = OrtTensorInspector.extractShapes(session.inputInfo)
                val outputShapes = OrtTensorInspector.extractShapes(session.outputInfo)
                val inputTypes = OrtTensorInspector.extractDataTypes(session.inputInfo)
                val outputTypes = OrtTensorInspector.extractDataTypes(session.outputInfo)
                return TensorProbeResult(
                    inputs = inputShapes,
                    outputs = outputShapes,
                    inputDataTypes = inputTypes,
                    outputDataTypes = outputTypes,
                    detectedOpset = OnnxOpsetInspector.readDefaultOpset(java.io.File(modelPath)),
                )
            }
        }
    }

    override fun close() {
        cachedEnv?.close()
        cachedEnv = null
    }
}
