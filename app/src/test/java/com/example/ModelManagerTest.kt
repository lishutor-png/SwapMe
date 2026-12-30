package com.example

import com.example.ai.ModelManager
import com.example.common.AppResult
import com.example.common.SwapMeError
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.ModelStatus
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun manifestJson(
        expectedSha256: String? = null,
        minOpsetVersion: Int = 11,
        minSupportedAppVersion: String = "1.0",
        supportedProviders: String = """["CPU_XNNPACK", "NNAPI_WITH_CPU_FALLBACK"]""",
    ): String {
        val shaValue = if (expectedSha256 != null) "\"$expectedSha256\"" else "null"
        return """
            {
              "manifestVersion": 2,
              "updatedAt": "2026-12-30",
              "minSupportedAppVersion": "$minSupportedAppVersion",
              "notes": "SwapMe test manifest",
              "models": [
                {
                  "id": "face_swapper",
                  "role": "SWAP",
                  "displayName": "Test Swapper",
                  "fileName": "face_swapper.onnx",
                  "version": "1.2.0",
                  "minOpsetVersion": $minOpsetVersion,
                  "supportedExecutionProviders": $supportedProviders,
                  "required": true,
                  "minSizeBytes": 16,
                  "expectedSha256": $shaValue,
                  "inputTensorName": "target",
                  "inputWidth": 128,
                  "inputHeight": 128,
                  "licenseRequirement": "MIT",
                  "description": "Model test"
                }
              ]
            }
        """.trimIndent()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun inspectAllModels_whenNoFilesInstalled_returnsModelNotInstalled() {
        val modelsDir = tempFolder.newFolder("models_missing")
        val manager = ModelManager(modelsDir, { manifestJson() })

        val status = manager.inspectAllModels()
        assertEquals(ModelStatus.MODEL_NOT_INSTALLED, status.overallStatus)
        assertEquals(listOf("face_swapper"), status.missingRequiredIds)
        assertTrue(status.items.first().isCompatible)
    }

    @Test
    fun installModelStream_validFileWithMatchingSha_returnsModelReady() {
        val modelsDir = tempFolder.newFolder("models_valid")
        val payload = ByteArray(64) { it.toByte() }
        val expectedHash = sha256(payload)
        val manager = ModelManager(modelsDir, { manifestJson(expectedHash) })

        val installRes = manager.installModelStream("face_swapper", ByteArrayInputStream(payload))
        assertTrue(installRes is AppResult.Success)
        val validation = (installRes as AppResult.Success).data
        assertEquals(ModelStatus.MODEL_READY, validation.status)
        assertEquals(expectedHash, validation.computedSha256)
        assertEquals("1.2.0", validation.detectedVersion)
        assertTrue(validation.isCompatible)

        assertEquals(ModelStatus.MODEL_READY, manager.inspectAllModels().overallStatus)
        assertTrue(File(modelsDir, "face_swapper.onnx").exists())
    }

    @Test
    fun installModelStream_tooSmallOrWrongSha_rejectsAsInvalid() {
        val modelsDir = tempFolder.newFolder("models_invalid")
        val tinyPayload = ByteArray(4) { 1 }
        val manager = ModelManager(modelsDir, { manifestJson() })

        val tinyRes = manager.installModelStream("face_swapper", ByteArrayInputStream(tinyPayload))
        assertTrue(tinyRes is AppResult.Failure)
        assertTrue((tinyRes as AppResult.Failure).error is SwapMeError.ModelInvalid)

        val mismatchManager = ModelManager(modelsDir, { manifestJson("deadbeef".repeat(8)) })
        val validSizePayload = ByteArray(64) { 2 }
        val shaRes = mismatchManager.installModelStream("face_swapper", ByteArrayInputStream(validSizePayload))
        assertTrue(shaRes is AppResult.Failure)
        assertTrue((shaRes as AppResult.Failure).error is SwapMeError.ModelInvalid)
    }

    @Test
    fun checkCompatibility_opsetTooHighOrAppVersionTooOld_returnsIncompatible() {
        val modelsDir = tempFolder.newFolder("models_incompat")
        val highOpsetManager = ModelManager(
            modelsDirectory = modelsDir,
            manifestProvider = { manifestJson(minOpsetVersion = 99) },
            maxSupportedOpset = 21,
        )
        val opsetRes = highOpsetManager.installModelStream(
            "face_swapper",
            ByteArrayInputStream(ByteArray(64) { 5 }),
        )
        assertTrue(opsetRes is AppResult.Failure)
        assertTrue((opsetRes as AppResult.Failure).error is SwapMeError.ModelIncompatible)

        val oldAppManager = ModelManager(
            modelsDirectory = modelsDir,
            manifestProvider = { manifestJson(minSupportedAppVersion = "2.5") },
            appVersion = "1.0",
        )
        val appStatus = oldAppManager.inspectAllModels()
        assertFalse(appStatus.items.first().isCompatible)
    }

    @Test
    fun isProviderSupported_verifiesCpuAndNnapiFlags() {
        val modelsDir = tempFolder.newFolder("models_ep")
        val manager = ModelManager(
            modelsDir,
            { manifestJson(supportedProviders = """["CPU_XNNPACK"]""") },
        )
        val spec = manager.inspectAllModels().items.first().spec
        assertTrue(manager.isProviderSupported(spec, ExecutionProvider.CPU_XNNPACK))
        assertFalse(manager.isProviderSupported(spec, ExecutionProvider.NNAPI_WITH_CPU_FALLBACK))
    }

    @Test
    fun removeModel_deletesFileAndRestoresModelNotInstalled() {
        val modelsDir = tempFolder.newFolder("models_remove")
        val payload = ByteArray(64) { 3 }
        val manager = ModelManager(modelsDir, { manifestJson() })
        manager.installModelStream("face_swapper", ByteArrayInputStream(payload))

        val removeRes = manager.removeModel("face_swapper")
        assertTrue(removeRes is AppResult.Success)
        assertEquals(ModelStatus.MODEL_NOT_INSTALLED, (removeRes as AppResult.Success).data.overallStatus)
    }
}
