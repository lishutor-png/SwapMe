package com.example.domain.model

import com.squareup.moshi.JsonClass

enum class ModelRole {
    DETECTION,
    ALIGNMENT,
    RECOGNITION,
    EMBEDDING_CONVERTER,
    SWAP,
    RESTORATION,
}

enum class ModelStatus {
    MODEL_NOT_INSTALLED,
    MODEL_READY,
    MODEL_INVALID,
    MODEL_INCOMPATIBLE,
    MODEL_DEPENDENCY_MISSING,
    ENGINE_READY,
}

@JsonClass(generateAdapter = true)
data class ModelManifest(
    val manifestVersion: Int,
    val updatedAt: String,
    val minSupportedAppVersion: String = "1.0",
    val notes: String,
    val models: List<ModelSpec>,
)

@JsonClass(generateAdapter = true)
data class TensorContract(
    val name: String,
    val shape: List<Long>,
    val dataType: String = "FLOAT",
)

@JsonClass(generateAdapter = true)
data class ModelSpec(
    val id: String,
    val role: ModelRole,
    val displayName: String,
    val fileName: String,
    val version: String = "1.0.0",
    val minOpsetVersion: Int = 11,
    val supportedExecutionProviders: List<String> = listOf("CPU_XNNPACK", "NNAPI_WITH_CPU_FALLBACK"),
    val required: Boolean,
    val minSizeBytes: Long,
    val expectedSha256: String? = null,
    val inputTensorName: String,
    val inputShape: List<Long> = emptyList(),
    val additionalInputs: List<TensorContract> = emptyList(),
    val expectedOutputs: List<TensorContract> = emptyList(),
    val dependencies: List<String> = emptyList(),
    val inputWidth: Int,
    val inputHeight: Int,
    val sourceUrl: String = "",
    val licenseRequirement: String,
    val description: String,
)

data class ModelValidationResult(
    val spec: ModelSpec,
    val status: ModelStatus,
    val installedPath: String? = null,
    val installedSizeBytes: Long? = null,
    val computedSha256: String? = null,
    val detectedVersion: String? = null,
    val detectedOpset: Int? = null,
    val tensorValidationPassed: Boolean? = null,
    val actualInputSummary: String? = null,
    val actualOutputSummary: String? = null,
    val missingDependencies: List<String> = emptyList(),
    val isCompatible: Boolean = false,
    val compatibilityNote: String = "",
    val source: ModelLocation? = null,
    val message: String,
)

enum class ModelLocation {
    INTERNAL_STORAGE,
    APP_ASSETS,
}

data class ModelSuiteStatus(
    val manifestVersion: Int,
    val manifestNotes: String,
    val items: List<ModelValidationResult>,
) {
    val requiredModelsReady: Boolean
        get() {
            val required = items.filter { it.spec.required }
            return required.isNotEmpty() && required.all {
                it.status == ModelStatus.MODEL_READY || it.status == ModelStatus.ENGINE_READY
            }
        }

    val missingRequiredIds: List<String>
        get() = items.filter {
            it.spec.required && it.status != ModelStatus.MODEL_READY && it.status != ModelStatus.ENGINE_READY
        }.map { it.spec.id }

    val engineReady: Boolean
        get() = requiredModelsReady

    val overallStatus: ModelStatus
        get() {
            val required = items.filter { it.spec.required }
            val hasDependencyGraph = items.any { it.spec.dependencies.isNotEmpty() }
            return when {
                items.isEmpty() -> ModelStatus.MODEL_NOT_INSTALLED
                required.any { it.status == ModelStatus.MODEL_INVALID } -> ModelStatus.MODEL_INVALID
                required.any { it.status == ModelStatus.MODEL_INCOMPATIBLE } -> ModelStatus.MODEL_INCOMPATIBLE
                requiredModelsReady -> if (hasDependencyGraph) ModelStatus.ENGINE_READY else ModelStatus.MODEL_READY
                required.any { it.status == ModelStatus.MODEL_DEPENDENCY_MISSING } -> ModelStatus.MODEL_DEPENDENCY_MISSING
                else -> ModelStatus.MODEL_NOT_INSTALLED
            }
        }

    fun itemById(id: String): ModelValidationResult? = items.firstOrNull { it.spec.id == id }
}
