package com.example.ai

import com.example.common.AppConstants
import com.example.common.AppResult
import com.example.common.SwapMeError
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.ModelLocation
import com.example.domain.model.ModelManifest
import com.example.domain.model.ModelSpec
import com.example.domain.model.ModelStatus
import com.example.domain.model.ModelSuiteStatus
import com.example.domain.model.ModelValidationResult
import com.example.domain.model.TensorContract
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * Snapshot metadata input/output tensor aktual dari sesi ONNX Runtime atau inspeksi uji.
 */
data class TensorProbeResult(
    val inputs: Map<String, List<Long>>,
    val outputs: Map<String, List<Long>>,
    val detectedOpset: Int? = null,
    val inputDataTypes: Map<String, String> = emptyMap(),
    val outputDataTypes: Map<String, String> = emptyMap(),
)

/**
 * Pembaca metadata opset ONNX (ModelProto field 8: opset_import -> OperatorSetIdProto field 2: version)
 * secara ringan dan aman tanpa memuat seluruh bobot model ke memori.
 */
object OnnxOpsetInspector {
    fun readDefaultOpset(file: File): Int? {
        return try {
            val maxBytes = minOf(file.length(), 1024L * 1024L).toInt()
            if (maxBytes <= 0) return null
            val bytes = ByteArray(maxBytes)
            file.inputStream().use { input ->
                var offset = 0
                while (offset < maxBytes) {
                    val read = input.read(bytes, offset, maxBytes - offset)
                    if (read <= 0) break
                    offset += read
                }
            }
            readDefaultOpsetFromBytes(bytes)
        } catch (_: Throwable) {
            null
        }
    }

    fun readDefaultOpsetFromBytes(bytes: ByteArray): Int? {
        var idx = 0
        var foundOpset: Int? = null
        while (idx < bytes.size) {
            val tagPair = readVarint(bytes, idx) ?: break
            val tag = tagPair.first
            idx = tagPair.second
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()

            when (wireType) {
                0 -> { // varint
                    val v = readVarint(bytes, idx) ?: break
                    idx = v.second
                }
                1 -> idx += 8 // 64-bit
                2 -> { // length-delimited
                    val lenPair = readVarint(bytes, idx) ?: break
                    val len = lenPair.first.toInt()
                    idx = lenPair.second
                    if (len < 0 || idx + len > bytes.size) break
                    if (fieldNumber == 8) { // ModelProto.opset_import
                        val parsed = parseOperatorSetId(bytes, idx, idx + len)
                        if (parsed != null && parsed > 0) {
                            // Domain default ("") diprioritaskan; jika belum ada simpan kandidat pertama
                            if (parsed.domain.isEmpty() || foundOpset == null) {
                                foundOpset = parsed.version
                                if (parsed.domain.isEmpty()) return foundOpset
                            }
                        }
                    }
                    idx += len
                }
                5 -> idx += 4 // 32-bit
                else -> return foundOpset
            }
        }
        return foundOpset
    }

    private data class OpsetEntry(val domain: String, val version: Int) {
        operator fun compareTo(other: Int): Int = version.compareTo(other)
    }

    private fun parseOperatorSetId(bytes: ByteArray, start: Int, end: Int): OpsetEntry? {
        var idx = start
        var domain = ""
        var version = 0
        while (idx < end) {
            val tagPair = readVarint(bytes, idx, end) ?: return null
            val tag = tagPair.first
            idx = tagPair.second
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()
            when {
                fieldNumber == 1 && wireType == 2 -> {
                    val lenPair = readVarint(bytes, idx, end) ?: return null
                    val len = lenPair.first.toInt()
                    idx = lenPair.second
                    if (len < 0 || idx + len > end) return null
                    domain = bytes.decodeToString(idx, idx + len)
                    idx += len
                }
                fieldNumber == 2 && wireType == 0 -> {
                    val v = readVarint(bytes, idx, end) ?: return null
                    version = v.first.toInt()
                    idx = v.second
                }
                wireType == 0 -> {
                    val v = readVarint(bytes, idx, end) ?: return null
                    idx = v.second
                }
                wireType == 1 -> idx += 8
                wireType == 2 -> {
                    val lenPair = readVarint(bytes, idx, end) ?: return null
                    idx = lenPair.second + lenPair.first.toInt()
                }
                wireType == 5 -> idx += 4
                else -> return null
            }
        }
        return if (version > 0) OpsetEntry(domain, version) else null
    }

    private fun readVarint(bytes: ByteArray, start: Int, limit: Int = bytes.size): Pair<Long, Int>? {
        var result = 0L
        var shift = 0
        var idx = start
        while (idx < limit && shift < 64) {
            val b = bytes[idx].toLong() and 0xFFL
            result = result or ((b and 0x7FL) shl shift)
            idx++
            if ((b and 0x80L) == 0L) return result to idx
            shift += 7
        }
        return null
    }
}

/**
 * Mengelola manifest model lokal untuk SwapMe:
 * - Memeriksa ketersediaan file model lokal
 * - Memvalidasi integritas (ukuran minimal, format, checksum SHA-256)
 * - Memeriksa versi, ONNX opset, kontrak input/output tensor, serta Execution Provider
 * - Membedakan secara tegas: MODEL_NOT_INSTALLED, MODEL_INVALID, MODEL_INCOMPATIBLE
 * - Mengimpor file .onnx lokal melalui Android SAF tanpa mengunduh otomatis
 */
class ModelManager(
    private val modelsDirectory: File,
    private val manifestProvider: () -> String,
    private val assetModelExists: (String) -> Long? = { null },
    private val appVersion: String = AppConstants.APP_VERSION,
    private val maxSupportedOpset: Int = AppConstants.MAX_SUPPORTED_ONNX_OPSET,
    private val tensorProbe: ((File) -> TensorProbeResult?)? = null,
    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build(),
) {

    private val manifestAdapter = moshi.adapter(ModelManifest::class.java)

    fun loadManifest(): AppResult<ModelManifest> {
        return try {
            val rawJson = manifestProvider()
            val manifest = manifestAdapter.fromJson(rawJson)
                ?: return AppResult.Failure(
                    SwapMeError.ModelInvalid(
                        modelId = "manifest",
                        reason = "Isi model_manifest.json kosong atau tidak dapat diparse.",
                    ),
                )
            AppResult.Success(manifest)
        } catch (t: Throwable) {
            AppResult.Failure(
                SwapMeError.ModelInvalid(
                    modelId = "manifest",
                    reason = t.message ?: "Format manifest JSON tidak valid.",
                    cause = t,
                ),
            )
        }
    }

    fun inspectAllModels(): ModelSuiteStatus {
        val manifestResult = loadManifest()
        if (manifestResult is AppResult.Failure) {
            return ModelSuiteStatus(
                manifestVersion = 0,
                manifestNotes = manifestResult.error.userMessage,
                items = emptyList(),
            )
        }

        val manifest = (manifestResult as AppResult.Success).data
        val appCompatible = compareVersions(appVersion, manifest.minSupportedAppVersion) >= 0
        val rawResults = manifest.models.map { spec ->
            validateModelSpec(spec, appCompatible, manifest.minSupportedAppVersion)
        }
        val statusById = rawResults.associateBy { it.spec.id }
        val resolvedResults = rawResults.map { res ->
            if (res.status == ModelStatus.MODEL_READY && res.spec.dependencies.isNotEmpty()) {
                val missingDeps = res.spec.dependencies.filter { depId ->
                    val depStatus = statusById[depId]?.status
                    depStatus != ModelStatus.MODEL_READY && depStatus != ModelStatus.ENGINE_READY
                }
                if (missingDeps.isNotEmpty()) {
                    res.copy(
                        status = ModelStatus.MODEL_DEPENDENCY_MISSING,
                        missingDependencies = missingDeps,
                        compatibilityNote = "MODEL_DEPENDENCY_MISSING · butuh: ${missingDeps.joinToString()}",
                        message = "Model valid, namun dependency wajib belum siap: ${missingDeps.joinToString()}.",
                    )
                } else {
                    res.copy(
                        status = ModelStatus.ENGINE_READY,
                        missingDependencies = emptyList(),
                        compatibilityNote = "${res.compatibilityNote} · ENGINE_READY",
                    )
                }
            } else {
                res
            }
        }
        return ModelSuiteStatus(
            manifestVersion = manifest.manifestVersion,
            manifestNotes = manifest.notes,
            items = resolvedResults,
        )
    }

    fun validateModelSpec(
        spec: ModelSpec,
        appVersionCompatible: Boolean = true,
        minAppVersion: String = AppConstants.APP_VERSION,
    ): ModelValidationResult {
        val compatibilityError = checkSpecCompatibility(spec, appVersionCompatible, minAppVersion)
        val internalFile = File(modelsDirectory, spec.fileName)
        if (internalFile.exists() && internalFile.isFile) {
            return validateFile(spec, internalFile, ModelLocation.INTERNAL_STORAGE, compatibilityError)
        }

        val assetSize = assetModelExists(spec.fileName)
        if (assetSize != null && assetSize > 0L) {
            return when {
                compatibilityError != null -> ModelValidationResult(
                    spec = spec,
                    status = ModelStatus.MODEL_INCOMPATIBLE,
                    installedPath = "assets/${AppConstants.INTERNAL_MODELS_DIR}/${spec.fileName}",
                    installedSizeBytes = assetSize,
                    detectedVersion = spec.version,
                    isCompatible = false,
                    compatibilityNote = compatibilityError,
                    source = ModelLocation.APP_ASSETS,
                    message = compatibilityError,
                )
                assetSize < spec.minSizeBytes -> ModelValidationResult(
                    spec = spec,
                    status = ModelStatus.MODEL_INVALID,
                    installedPath = "assets/${AppConstants.INTERNAL_MODELS_DIR}/${spec.fileName}",
                    installedSizeBytes = assetSize,
                    detectedVersion = spec.version,
                    isCompatible = false,
                    compatibilityNote = "Ukuran file aset di bawah batas minimal.",
                    source = ModelLocation.APP_ASSETS,
                    message = "File aset terlalu kecil ($assetSize byte, minimal ${spec.minSizeBytes} byte).",
                )
                else -> ModelValidationResult(
                    spec = spec,
                    status = ModelStatus.MODEL_READY,
                    installedPath = "assets/${AppConstants.INTERNAL_MODELS_DIR}/${spec.fileName}",
                    installedSizeBytes = assetSize,
                    detectedVersion = spec.version,
                    isCompatible = true,
                    compatibilityNote = "Kompatibel · v${spec.version} · Opset ≥${spec.minOpsetVersion}",
                    source = ModelLocation.APP_ASSETS,
                    message = "Model lokal terverifikasi di aset aplikasi.",
                )
            }
        }

        return ModelValidationResult(
            spec = spec,
            status = ModelStatus.MODEL_NOT_INSTALLED,
            detectedVersion = null,
            isCompatible = compatibilityError == null,
            compatibilityNote = compatibilityError
                ?: "Siap menerima v${spec.version} (Opset ≥${spec.minOpsetVersion}, ${spec.supportedExecutionProviders.joinToString()}).",
            message = "MODEL_NOT_INSTALLED — pasang ${spec.fileName} secara lokal untuk mengaktifkan fitur ini.",
        )
    }

    fun isProviderSupported(spec: ModelSpec, provider: ExecutionProvider): Boolean {
        return spec.supportedExecutionProviders.any { it.equals(provider.name, ignoreCase = true) }
    }

    /**
     * Memvalidasi kontrak nama dan shape input/output tensor aktual dari OrtSession terhadap manifest.
     * Dimensi dinamis (<= 0) pada model diizinkan cocok dengan dimensi eksplisit manifest.
     */
    fun validateTensorContract(
        spec: ModelSpec,
        actualInputs: Map<String, List<Long>>,
        actualOutputs: Map<String, List<Long>>,
        actualInputTypes: Map<String, String> = emptyMap(),
        actualOutputTypes: Map<String, String> = emptyMap(),
    ): AppResult<Unit> {
        if (actualInputs.isEmpty()) {
            return AppResult.Failure(
                SwapMeError.ModelIncompatible(
                    modelId = spec.id,
                    reason = "Model tidak memiliki tensor input.",
                ),
            )
        }

        val expectedInputShape = spec.inputShape.ifEmpty {
            listOf(1L, 3L, spec.inputHeight.toLong(), spec.inputWidth.toLong())
        }
        val matchedInputShape = actualInputs[spec.inputTensorName]
            ?: return AppResult.Failure(
                SwapMeError.ModelIncompatible(
                    modelId = spec.id,
                    reason = "Input tensor '${spec.inputTensorName}' tidak ditemukan. Ditemukan: ${actualInputs.keys.joinToString()}.",
                ),
            )
        if (!shapesCompatible(expectedInputShape, matchedInputShape)) {
            return AppResult.Failure(
                SwapMeError.ModelIncompatible(
                    modelId = spec.id,
                    reason = "Shape input '${spec.inputTensorName}' tidak sesuai. Diharapkan $expectedInputShape, ditemukan $matchedInputShape.",
                ),
            )
        }

        spec.additionalInputs.forEach { extra ->
            val extraActual = actualInputs[extra.name]
                ?: return AppResult.Failure(
                    SwapMeError.ModelIncompatible(
                        modelId = spec.id,
                        reason = "Input tensor tambahan '${extra.name}' tidak ditemukan. Ditemukan: ${actualInputs.keys.joinToString()}.",
                    ),
                )
            if (!shapesCompatible(extra.shape, extraActual)) {
                return AppResult.Failure(
                    SwapMeError.ModelIncompatible(
                        modelId = spec.id,
                        reason = "Shape input '${extra.name}' tidak sesuai. Diharapkan ${extra.shape}, ditemukan $extraActual.",
                    ),
                )
            }
        }

        if (actualInputTypes.isNotEmpty()) {
            val primaryType = actualInputTypes[spec.inputTensorName]
            if (primaryType != null && !primaryType.equals("FLOAT", ignoreCase = true)) {
                return AppResult.Failure(
                    SwapMeError.ModelIncompatible(
                        modelId = spec.id,
                        reason = "Tipe data input '${spec.inputTensorName}' bukan FLOAT (ditemukan: $primaryType).",
                    ),
                )
            }
            spec.additionalInputs.forEach { extra ->
                val t = actualInputTypes[extra.name]
                if (t != null && !t.equals(extra.dataType, ignoreCase = true)) {
                    return AppResult.Failure(
                        SwapMeError.ModelIncompatible(
                            modelId = spec.id,
                            reason = "Tipe data input '${extra.name}' tidak sesuai. Diharapkan ${extra.dataType}, ditemukan $t.",
                        ),
                    )
                }
            }
        }

        spec.expectedOutputs.forEach { contract ->
            val actualShape = actualOutputs[contract.name]
                ?: return AppResult.Failure(
                    SwapMeError.ModelIncompatible(
                        modelId = spec.id,
                        reason = "Output tensor '${contract.name}' tidak ditemukan. Ditemukan: ${actualOutputs.keys.joinToString()}.",
                    ),
                )
            if (!shapesCompatible(contract.shape, actualShape)) {
                return AppResult.Failure(
                    SwapMeError.ModelIncompatible(
                        modelId = spec.id,
                        reason = "Shape output '${contract.name}' tidak sesuai. Diharapkan ${contract.shape}, ditemukan $actualShape.",
                    ),
                )
            }
            if (actualOutputTypes.isNotEmpty()) {
                val outType = actualOutputTypes[contract.name]
                if (outType != null && !outType.equals(contract.dataType, ignoreCase = true)) {
                    return AppResult.Failure(
                        SwapMeError.ModelIncompatible(
                            modelId = spec.id,
                            reason = "Tipe data output '${contract.name}' tidak sesuai. Diharapkan ${contract.dataType}, ditemukan $outType.",
                        ),
                    )
                }
            }
        }
        return AppResult.Success(Unit)
    }

    /**
     * Memvalidasi kesesuaian kontrak opset model terhadap manifest dan batas runtime.
     */
    fun validateOpsetCompatibility(spec: ModelSpec, detectedOpset: Int): AppResult<Unit> {
        if (detectedOpset < spec.minOpsetVersion) {
            return AppResult.Failure(
                SwapMeError.ModelIncompatible(
                    modelId = spec.id,
                    reason = "ONNX Opset model ($detectedOpset) lebih rendah dari minimum manifest (${spec.minOpsetVersion}).",
                ),
            )
        }
        if (detectedOpset > maxSupportedOpset) {
            return AppResult.Failure(
                SwapMeError.ModelIncompatible(
                    modelId = spec.id,
                    reason = "ONNX Opset model ($detectedOpset) melebihi batas runtime ($maxSupportedOpset).",
                ),
            )
        }
        return AppResult.Success(Unit)
    }

    fun installModelStream(modelId: String, inputStream: InputStream): AppResult<ModelValidationResult> {
        val manifestResult = loadManifest()
        if (manifestResult is AppResult.Failure) return manifestResult
        val manifest = (manifestResult as AppResult.Success).data
        val spec = manifest.models.firstOrNull { it.id == modelId }
            ?: return AppResult.Failure(
                SwapMeError.ModelInvalid(modelId, "ID model tidak terdaftar di manifest."),
            )

        val appCompatible = compareVersions(appVersion, manifest.minSupportedAppVersion) >= 0
        val compatibilityError = checkSpecCompatibility(spec, appCompatible, manifest.minSupportedAppVersion)
        if (compatibilityError != null) {
            return AppResult.Failure(SwapMeError.ModelIncompatible(spec.id, compatibilityError))
        }

        return try {
            if (!modelsDirectory.exists()) modelsDirectory.mkdirs()
            val tempFile = File(modelsDirectory, "${spec.fileName}.tmp")
            val targetFile = File(modelsDirectory, spec.fileName)

            inputStream.use { src ->
                tempFile.outputStream().use { dst ->
                    src.copyTo(dst)
                }
            }

            val validation = validateFile(spec, tempFile, ModelLocation.INTERNAL_STORAGE, null)
            if (validation.status == ModelStatus.MODEL_INCOMPATIBLE) {
                tempFile.delete()
                return AppResult.Failure(
                    SwapMeError.ModelIncompatible(spec.id, validation.message),
                )
            }
            if (validation.status != ModelStatus.MODEL_READY) {
                tempFile.delete()
                return AppResult.Failure(
                    SwapMeError.ModelInvalid(spec.id, validation.message),
                )
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            AppResult.Success(
                validation.copy(installedPath = targetFile.absolutePath),
            )
        } catch (t: Throwable) {
            AppResult.Failure(
                SwapMeError.StorageFailed(
                    detail = t.message ?: "Gagal menyimpan file model ke penyimpanan internal.",
                    cause = t,
                ),
            )
        }
    }

    fun removeModel(modelId: String): AppResult<ModelSuiteStatus> {
        val manifestResult = loadManifest()
        if (manifestResult is AppResult.Failure) return manifestResult
        val spec = (manifestResult as AppResult.Success).data.models.firstOrNull { it.id == modelId }
            ?: return AppResult.Failure(
                SwapMeError.ModelInvalid(modelId, "ID model tidak terdaftar di manifest."),
            )

        val file = File(modelsDirectory, spec.fileName)
        if (file.exists() && !file.delete()) {
            return AppResult.Failure(
                SwapMeError.StorageFailed("Tidak dapat menghapus file ${spec.fileName}."),
            )
        }
        return AppResult.Success(inspectAllModels())
    }

    fun getInstalledModelPath(modelId: String): String? {
        val result = inspectAllModels().itemById(modelId) ?: return null
        return if (
            result.status == ModelStatus.MODEL_READY ||
            result.status == ModelStatus.ENGINE_READY ||
            result.status == ModelStatus.MODEL_DEPENDENCY_MISSING
        ) {
            result.installedPath
        } else {
            null
        }
    }

    fun getModelStatus(modelId: String): ModelValidationResult? =
        inspectAllModels().itemById(modelId)

    private fun checkSpecCompatibility(
        spec: ModelSpec,
        appVersionCompatible: Boolean,
        minAppVersion: String,
    ): String? {
        if (!appVersionCompatible) {
            return "Manifest membutuhkan SwapMe versi ≥$minAppVersion (saat ini v$appVersion)."
        }
        if (spec.minOpsetVersion > maxSupportedOpset) {
            return "Model membutuhkan ONNX Opset ≥${spec.minOpsetVersion} (runtime mendukung hingga Opset $maxSupportedOpset)."
        }
        if (spec.supportedExecutionProviders.none { it.equals(ExecutionProvider.CPU_XNNPACK.name, ignoreCase = true) }) {
            return "Model tidak mendukung baseline CPU_XNNPACK yang diwajibkan untuk fallback aman."
        }
        return null
    }

    private fun validateFile(
        spec: ModelSpec,
        file: File,
        location: ModelLocation,
        compatibilityError: String?,
    ): ModelValidationResult {
        val size = file.length()
        if (size < spec.minSizeBytes) {
            return ModelValidationResult(
                spec = spec,
                status = ModelStatus.MODEL_INVALID,
                installedPath = file.absolutePath,
                installedSizeBytes = size,
                detectedVersion = spec.version,
                isCompatible = false,
                compatibilityNote = "Ukuran file tidak memenuhi spesifikasi minimal.",
                source = location,
                message = "Ukuran file tidak sesuai ($size byte, minimal ${spec.minSizeBytes} byte).",
            )
        }

        if (compatibilityError != null) {
            return ModelValidationResult(
                spec = spec,
                status = ModelStatus.MODEL_INCOMPATIBLE,
                installedPath = file.absolutePath,
                installedSizeBytes = size,
                detectedVersion = spec.version,
                isCompatible = false,
                compatibilityNote = compatibilityError,
                source = location,
                message = compatibilityError,
            )
        }

        val sha256 = computeSha256(file)
        if (!spec.expectedSha256.isNullOrBlank() && !sha256.equals(spec.expectedSha256, ignoreCase = true)) {
            return ModelValidationResult(
                spec = spec,
                status = ModelStatus.MODEL_INVALID,
                installedPath = file.absolutePath,
                installedSizeBytes = size,
                computedSha256 = sha256,
                detectedVersion = spec.version,
                isCompatible = false,
                compatibilityNote = "Integritas checksum gagal.",
                source = location,
                message = "Checksum SHA-256 tidak cocok dengan manifest.",
            )
        }

        val probe = tensorProbe?.invoke(file)
        val detectedOpset = probe?.detectedOpset ?: OnnxOpsetInspector.readDefaultOpset(file)
        if (detectedOpset != null) {
            val opsetRes = validateOpsetCompatibility(spec, detectedOpset)
            if (opsetRes is AppResult.Failure) {
                return ModelValidationResult(
                    spec = spec,
                    status = ModelStatus.MODEL_INCOMPATIBLE,
                    installedPath = file.absolutePath,
                    installedSizeBytes = size,
                    computedSha256 = sha256,
                    detectedVersion = spec.version,
                    detectedOpset = detectedOpset,
                    tensorValidationPassed = false,
                    isCompatible = false,
                    compatibilityNote = opsetRes.error.userMessage,
                    source = location,
                    message = opsetRes.error.userMessage,
                )
            }
        }

        var tensorPassed: Boolean? = null
        var inputSummary: String? = null
        var outputSummary: String? = null
        if (probe != null) {
            inputSummary = probe.inputs.entries.joinToString { "${it.key}:${it.value}" }
            outputSummary = if (probe.outputs.size <= 4) {
                probe.outputs.entries.joinToString { "${it.key}:${it.value}" }
            } else {
                "${probe.outputs.size} tensor (${probe.outputs.keys.take(4).joinToString()}…)"
            }
            val contractRes = validateTensorContract(
                spec = spec,
                actualInputs = probe.inputs,
                actualOutputs = probe.outputs,
                actualInputTypes = probe.inputDataTypes,
                actualOutputTypes = probe.outputDataTypes,
            )
            if (contractRes is AppResult.Failure) {
                return ModelValidationResult(
                    spec = spec,
                    status = ModelStatus.MODEL_INCOMPATIBLE,
                    installedPath = file.absolutePath,
                    installedSizeBytes = size,
                    computedSha256 = sha256,
                    detectedVersion = spec.version,
                    detectedOpset = detectedOpset,
                    tensorValidationPassed = false,
                    actualInputSummary = inputSummary,
                    actualOutputSummary = outputSummary,
                    isCompatible = false,
                    compatibilityNote = contractRes.error.userMessage,
                    source = location,
                    message = contractRes.error.userMessage,
                )
            }
            tensorPassed = true
        }

        val hashUnpinned = spec.expectedSha256.isNullOrBlank()
        val opsetLabel = if (detectedOpset != null) "Opset $detectedOpset" else "Opset ≥${spec.minOpsetVersion}"
        val tensorLabel = if (tensorPassed == true) " · Tensor OK" else ""
        val hashLabel = if (hashUnpinned) " · SHA-256 belum dikunci" else " · SHA-256 cocok"
        return ModelValidationResult(
            spec = spec,
            status = ModelStatus.MODEL_READY,
            installedPath = file.absolutePath,
            installedSizeBytes = size,
            computedSha256 = sha256,
            detectedVersion = spec.version,
            detectedOpset = detectedOpset,
            tensorValidationPassed = tensorPassed,
            actualInputSummary = inputSummary,
            actualOutputSummary = outputSummary,
            isCompatible = true,
            compatibilityNote = "Kompatibel · v${spec.version} · $opsetLabel$tensorLabel$hashLabel",
            source = location,
            message = if (hashUnpinned) {
                "File model terbaca lokal (SHA-256 manifest masih null — verifikasi sumber & identitas artefak secara manual)."
            } else {
                "Model siap digunakan secara lokal (versi, kompatibilitas & SHA-256 terverifikasi)."
            },
        )
    }

    private fun shapesCompatible(expected: List<Long>, actual: List<Long>): Boolean {
        if (expected.size != actual.size) return false
        for (i in expected.indices) {
            val exp = expected[i]
            val act = actual[i]
            if (exp > 0 && act > 0 && exp != act) return false
        }
        return true
    }

    internal fun compareVersions(a: String, b: String): Int {
        val partsA = a.split(".").map { it.toIntOrNull() ?: 0 }
        val partsB = b.split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(partsA.size, partsB.size)
        for (i in 0 until maxLen) {
            val va = partsA.getOrElse(i) { 0 }
            val vb = partsB.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(8192)
            var bytesRead = input.read(buffer)
            while (bytesRead != -1) {
                digest.update(buffer, 0, bytesRead)
                bytesRead = input.read(buffer)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
