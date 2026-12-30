package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.FaceBox
import com.example.domain.model.InferenceSettings
import com.example.domain.model.LastResultItem
import com.example.domain.model.ModelRole
import com.example.domain.model.ModelSpec
import com.example.domain.model.ModelStatus
import com.example.domain.model.ModelSuiteStatus
import com.example.domain.model.ModelValidationResult
import com.example.domain.model.OutputFormat
import com.example.ui.config.ConfigScreen
import com.example.ui.config.ConfigScreenState
import com.example.ui.home.HomeScreen
import com.example.ui.home.HomeUiState
import com.example.ui.models.ModelsScreen
import com.example.ui.models.ModelsUiState
import com.example.ui.settings.SettingsScreen
import com.example.ui.settings.SettingsUiState
import com.example.ui.splash.SplashScreen
import com.example.ui.theme.SwapMeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SwapMeUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun readyModelSuite(): ModelSuiteStatus {
        val spec = ModelSpec(
            id = "face_swapper",
            role = ModelRole.SWAP,
            displayName = "GHOST 3 256",
            fileName = "ghost_3_256.onnx",
            version = "3.0.0",
            minOpsetVersion = 17,
            required = true,
            minSizeBytes = 1024,
            inputTensorName = "target",
            inputWidth = 256,
            inputHeight = 256,
            licenseRequirement = "Apache-2.0",
            description = "Test",
        )
        return ModelSuiteStatus(
            manifestVersion = 4,
            manifestNotes = "Ready test",
            items = listOf(
                ModelValidationResult(
                    spec = spec,
                    status = ModelStatus.MODEL_READY,
                    isCompatible = true,
                    message = "ready",
                ),
            ),
        )
    }

    @Test
    fun splashScreen_displaysSwapMeBrandAndTagline() {
        composeTestRule.setContent {
            SwapMeTheme {
                SplashScreen(
                    onFinished = {},
                    autoNavigateDelayMs = 0L,
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("splash_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("swapme_logo").assertIsDisplayed()
        composeTestRule.onNodeWithText("SwapMe").assertIsDisplayed()
        composeTestRule.onNodeWithText("Swap Faces. Stay Creative.").assertIsDisplayed()
    }

    @Test
    fun homeScreen_showsPickersLogoModelBannerAndEmptyLastResult() {
        composeTestRule.setContent {
            SwapMeTheme {
                HomeScreen(
                    uiState = HomeUiState(),
                    onSourcePhotoSelected = {},
                    onTargetPhotoSelected = {},
                    onTargetFaceSelected = {},
                    onConsentChanged = {},
                    onDetectFaces = {},
                    onResetPhotos = {},
                    onDismissDetectionMessage = {},
                    onStartSwap = { _, _, _ -> },
                    onOpenModels = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("swapme_logo").assertIsDisplayed()
        composeTestRule.onNodeWithTag("model_not_installed_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_screen_list")
            .performScrollToNode(hasTestTag("source_face_card"))
        composeTestRule.onNodeWithTag("source_face_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_screen_list")
            .performScrollToNode(hasTestTag("target_photo_card"))
        composeTestRule.onNodeWithTag("target_photo_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_screen_list")
            .performScrollToNode(hasTestTag("start_swap_button"))
        composeTestRule.onNodeWithTag("start_swap_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("home_screen_list")
            .performScrollToNode(hasTestTag("last_result_empty_state"))
        composeTestRule.onNodeWithText("Belum ada hasil face swap").assertIsDisplayed()
    }

    @Test
    fun homeScreen_disablesSwapWhenModelsNotReadyEvenWithPhotosAndConsent() {
        val state = HomeUiState(
            sourceUri = "content://local/source.jpg",
            targetUri = "content://local/target.jpg",
            settings = InferenceSettings(consentAcknowledged = true),
            modelSuiteStatus = ModelSuiteStatus(4, "", emptyList()),
        )
        composeTestRule.setContent {
            SwapMeTheme {
                HomeScreen(
                    uiState = state,
                    onSourcePhotoSelected = {},
                    onTargetPhotoSelected = {},
                    onTargetFaceSelected = {},
                    onConsentChanged = {},
                    onDetectFaces = {},
                    onResetPhotos = {},
                    onDismissDetectionMessage = {},
                    onStartSwap = { _, _, _ -> },
                    onOpenModels = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_screen_list")
            .performScrollToNode(hasTestTag("start_swap_button"))
        composeTestRule.onNodeWithTag("start_swap_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("home_screen_list")
            .performScrollToNode(hasTestTag("swap_disabled_reason"))
        composeTestRule.onNodeWithText("Model AI wajib belum siap. Pasang melalui menu Model AI.")
            .assertIsDisplayed()
    }

    @Test
    fun homeScreen_enablesSwapAndConfigWhenPhotosModelsAndConsentReady() {
        var swapTriggered = false
        var configTriggered = false
        val readyState = HomeUiState(
            sourceUri = "content://local/source.jpg",
            targetUri = "content://local/target.jpg",
            targetFaces = listOf(
                FaceBox(0, 0.1f, 0.1f, 0.4f, 0.5f, 0.95f),
            ),
            selectedTargetFaceId = 0,
            modelSuiteStatus = readyModelSuite(),
            settings = InferenceSettings(consentAcknowledged = true),
        )
        composeTestRule.setContent {
            SwapMeTheme {
                HomeScreen(
                    uiState = readyState,
                    onSourcePhotoSelected = {},
                    onTargetPhotoSelected = {},
                    onTargetFaceSelected = {},
                    onConsentChanged = {},
                    onDetectFaces = {},
                    onResetPhotos = {},
                    onDismissDetectionMessage = {},
                    onOpenConfig = { configTriggered = true },
                    onStartSwap = { _, _, _ -> swapTriggered = true },
                    onOpenModels = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("home_screen_list")
            .performScrollToNode(hasTestTag("open_config_button"))
        composeTestRule.onNodeWithTag("open_config_button")
            .assertIsEnabled()
            .performClick()
        assertTrue(configTriggered)

        composeTestRule.onNodeWithTag("home_screen_list")
            .performScrollToNode(hasTestTag("start_swap_button"))
        composeTestRule.onNodeWithTag("start_swap_button")
            .assertIsEnabled()
            .performClick()
        assertTrue(swapTriggered)
    }

    @Test
    fun configScreen_allowsSelectingProviderAndStartingProcess() {
        var chosenProvider: ExecutionProvider? = null
        var started = false
        composeTestRule.setContent {
            SwapMeTheme {
                ConfigScreen(
                    state = ConfigScreenState(
                        sourceUri = "content://local/source.jpg",
                        targetUri = "content://local/target.jpg",
                        selectedTargetFaceId = 0,
                        modelStatus = ModelStatus.MODEL_NOT_INSTALLED,
                        missingRequiredModels = 3,
                        settings = InferenceSettings(consentAcknowledged = true),
                    ),
                    onBack = {},
                    onExecutionProviderChange = { chosenProvider = it },
                    onPreserveResolutionChange = {},
                    onEnableRestorationChange = {},
                    onColorHarmonizationChange = {},
                    onBlendFeatherChange = {},
                    onOutputFormatChange = {},
                    onJpegQualityChange = {},
                    onOpenModels = {},
                    onStartProcess = { started = true },
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("config_screen_list")
            .performScrollToNode(hasTestTag("config_ep_nnapi"))
        composeTestRule.onNodeWithTag("config_ep_nnapi").performClick()
        assertEquals(ExecutionProvider.NNAPI_WITH_CPU_FALLBACK, chosenProvider)

        composeTestRule.onNodeWithTag("config_screen_list")
            .performScrollToNode(hasTestTag("config_start_process_button"))
        composeTestRule.onNodeWithTag("config_start_process_button")
            .assertIsEnabled()
            .performClick()
        assertTrue(started)
    }

    @Test
    fun homeScreen_multiFaceTargetRequiresFaceSelection() {
        val state = HomeUiState(
            sourceUri = "content://local/source.jpg",
            targetUri = "content://local/target.jpg",
            targetFaces = listOf(
                FaceBox(0, 0.1f, 0.1f, 0.35f, 0.45f, 0.9f),
                FaceBox(1, 0.55f, 0.1f, 0.85f, 0.45f, 0.9f),
            ),
            selectedTargetFaceId = null,
            modelSuiteStatus = readyModelSuite(),
            settings = InferenceSettings(consentAcknowledged = true),
        )
        composeTestRule.setContent {
            SwapMeTheme {
                HomeScreen(
                    uiState = state,
                    onSourcePhotoSelected = {},
                    onTargetPhotoSelected = {},
                    onTargetFaceSelected = {},
                    onConsentChanged = {},
                    onDetectFaces = {},
                    onResetPhotos = {},
                    onDismissDetectionMessage = {},
                    onStartSwap = { _, _, _ -> },
                    onOpenModels = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_screen_list")
            .performScrollToNode(hasTestTag("start_swap_button"))
        composeTestRule.onNodeWithTag("start_swap_button").assertIsNotEnabled()
    }

    @Test
    fun homeScreen_showsLastResultCardWithViewAction() {
        var viewedId: String? = null
        val item = LastResultItem(
            id = "last-1",
            beforeImagePath = "/tmp/before.jpg",
            afterImagePath = "/tmp/after.jpg",
            outputWidth = 1080,
            outputHeight = 1440,
            outputFormat = OutputFormat.JPEG,
            executionProvider = ExecutionProvider.CPU_XNNPACK,
            usedCpuFallback = false,
            createdAtEpochMs = 1700000000L,
        )
        composeTestRule.setContent {
            SwapMeTheme {
                HomeScreen(
                    uiState = HomeUiState(lastResult = item),
                    onSourcePhotoSelected = {},
                    onTargetPhotoSelected = {},
                    onTargetFaceSelected = {},
                    onConsentChanged = {},
                    onDetectFaces = {},
                    onResetPhotos = {},
                    onDismissDetectionMessage = {},
                    onStartSwap = { _, _, _ -> },
                    onOpenModels = {},
                    onViewLastResult = { viewedId = it.id },
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_screen_list")
            .performScrollToNode(hasTestTag("last_result_card"))
        composeTestRule.onNodeWithTag("last_result_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("view_last_result_button").performClick()
        assertEquals("last-1", viewedId)
    }

    @Test
    fun modelsScreen_showsModelNotInstalledSlotAndCompatibilityNote() {
        val spec = ModelSpec(
            id = "face_swapper",
            role = ModelRole.SWAP,
            displayName = "Single Face Swapper",
            fileName = "face_swapper.onnx",
            version = "1.0.0",
            minOpsetVersion = 13,
            required = true,
            minSizeBytes = 1024,
            inputTensorName = "target",
            inputWidth = 128,
            inputHeight = 128,
            licenseRequirement = "Apache-2.0",
            description = "Model utama",
        )
        val suite = ModelSuiteStatus(
            manifestVersion = 2,
            manifestNotes = "Offline manifest",
            items = listOf(
                ModelValidationResult(
                    spec = spec,
                    status = ModelStatus.MODEL_NOT_INSTALLED,
                    isCompatible = true,
                    compatibilityNote = "Siap menerima v1.0.0 (Opset ≥13)",
                    message = "missing",
                ),
            ),
        )
        composeTestRule.setContent {
            SwapMeTheme {
                ModelsScreen(
                    uiState = ModelsUiState(suiteStatus = suite),
                    onRefresh = {},
                    onImportModel = { _, _ -> },
                    onRemoveModel = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("models_screen_list")
            .performScrollToNode(hasTestTag("model_slot_face_swapper"))
        composeTestRule.onNodeWithTag("model_slot_face_swapper").assertIsDisplayed()
        composeTestRule.onNodeWithTag("import_model_face_swapper").assertIsDisplayed()
    }

    @Test
    fun settingsScreen_allowsSelectingNnapiFallback() {
        var selectedProvider: ExecutionProvider? = null
        composeTestRule.setContent {
            SwapMeTheme {
                SettingsScreen(
                    uiState = SettingsUiState(),
                    onExecutionProviderChange = { selectedProvider = it },
                    onPreserveResolutionChange = {},
                    onEnableRestorationChange = {},
                    onColorHarmonizationChange = {},
                    onBlendFeatherChange = {},
                    onOutputFormatChange = {},
                    onJpegQualityChange = {},
                    onCleanupTemp = {},
                    onResetConsent = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("ep_nnapi_option").performClick()
        assertEquals(ExecutionProvider.NNAPI_WITH_CPU_FALLBACK, selectedProvider)
    }
}
