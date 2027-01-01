package com.example.navigation

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.common.AppContainer
import com.example.ui.config.ConfigScreen
import com.example.ui.config.ConfigScreenState
import com.example.ui.home.HomeScreen
import com.example.ui.home.HomeViewModel
import com.example.ui.models.ModelsScreen
import com.example.ui.models.ModelsViewModel
import com.example.ui.process.ResultScreen
import com.example.ui.process.ResultViewModel
import com.example.ui.settings.SettingsScreen
import com.example.ui.settings.SettingsViewModel
import com.example.ui.splash.SplashScreen

object SwapMeRoutes {
    const val SPLASH = "splash"
    const val HOME = "home"
    const val CONFIG = "config"
    const val RESULT = "result"
    const val MODELS = "models"
    const val SETTINGS = "settings"
}

private data class TopLevelDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

private val topLevelDestinations = listOf(
    TopLevelDestination(
        route = SwapMeRoutes.HOME,
        labelRes = R.string.nav_home,
        selectedIcon = Icons.Rounded.Home,
        unselectedIcon = Icons.Outlined.Home,
        testTag = "nav_home",
    ),
    TopLevelDestination(
        route = SwapMeRoutes.MODELS,
        labelRes = R.string.nav_models,
        selectedIcon = Icons.Rounded.Memory,
        unselectedIcon = Icons.Outlined.Memory,
        testTag = "nav_models",
    ),
    TopLevelDestination(
        route = SwapMeRoutes.SETTINGS,
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Rounded.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_settings",
    ),
)

@Composable
fun SwapMeApp(
    container: AppContainer,
    startDestination: String = SwapMeRoutes.SPLASH,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val route = currentDestination?.route
    val showChrome = route != SwapMeRoutes.SPLASH &&
        route != SwapMeRoutes.CONFIG &&
        route != SwapMeRoutes.RESULT

    val homeViewModel = remember {
        HomeViewModel(
            checkModelsUseCase = container.checkModelsUseCase,
            detectFacesUseCase = container.detectFacesUseCase,
            settingsRepository = container.settingsRepository,
            manageLastResultUseCase = container.manageLastResultUseCase,
        )
    }
    val resultViewModel = remember {
        ResultViewModel(
            executeFaceSwapUseCase = container.executeFaceSwapUseCase,
            saveResultToGalleryUseCase = container.saveResultToGalleryUseCase,
            swapRepository = container.swapRepository,
            settingsRepository = container.settingsRepository,
            diagnosticStore = container.diagnosticStore,
        )
    }
    val modelsViewModel = remember {
        ModelsViewModel(
            modelRepository = container.modelRepository,
            realModelValidator = container.realModelValidator,
        )
    }
    val settingsViewModel = remember {
        SettingsViewModel(
            settingsRepository = container.settingsRepository,
            swapRepository = container.swapRepository,
            openCvStatus = container.openCvStatus,
            ortSessionFactory = container.ortSessionFactory,
        )
    }

    fun navigateTopLevel(targetRoute: String) {
        navController.navigate(targetRoute) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (showChrome && !useRail) {
                    NavigationBar(
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars),
                        containerColor = MaterialTheme.colorScheme.background,
                        tonalElevation = 0.dp,
                    ) {
                        topLevelDestinations.forEach { dest ->
                            val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes),
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                modifier = Modifier.testTag(dest.testTag),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (showChrome && useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        topLevelDestinations.forEach { dest ->
                            val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes),
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                modifier = Modifier.testTag(dest.testTag),
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = startDestination,
                    modifier = Modifier.weight(1f),
                ) {
                    composable(SwapMeRoutes.SPLASH) {
                        SplashScreen(
                            onFinished = {
                                navController.navigate(SwapMeRoutes.HOME) {
                                    popUpTo(SwapMeRoutes.SPLASH) { inclusive = true }
                                    launchSingleTop = true
                                }
                            },
                        )
                    }

                    composable(SwapMeRoutes.HOME) {
                        val state by homeViewModel.uiState.collectAsStateWithLifecycle()
                        HomeScreen(
                            uiState = state,
                            onSourcePhotoSelected = homeViewModel::onSourcePhotoSelected,
                            onTargetPhotoSelected = homeViewModel::onTargetPhotoSelected,
                            onTargetFaceSelected = homeViewModel::onTargetFaceSelected,
                            onConsentChanged = homeViewModel::onConsentChanged,
                            onDetectFaces = homeViewModel::runAutoFaceDetection,
                            onCancelDetectFaces = homeViewModel::cancelFaceDetection,
                            onResetPhotos = homeViewModel::resetPhotos,
                            onDismissDetectionMessage = homeViewModel::dismissDetectionMessage,
                            onOpenConfig = { navController.navigate(SwapMeRoutes.CONFIG) },
                            onStartSwap = { src, tgt, faceId ->
                                resultViewModel.startSwap(src, tgt, faceId)
                                navController.navigate(SwapMeRoutes.RESULT)
                            },
                            onOpenModels = { navigateTopLevel(SwapMeRoutes.MODELS) },
                            onOpenSettings = { navigateTopLevel(SwapMeRoutes.SETTINGS) },
                            onViewLastResult = { item ->
                                resultViewModel.loadLastResult(item)
                                navController.navigate(SwapMeRoutes.RESULT)
                            },
                            onDeleteLastResult = homeViewModel::deleteLastResult,
                        )
                    }

                    composable(SwapMeRoutes.CONFIG) {
                        val homeState by homeViewModel.uiState.collectAsStateWithLifecycle()
                        val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()
                        ConfigScreen(
                            state = ConfigScreenState(
                                sourceUri = homeState.sourceUri,
                                targetUri = homeState.targetUri,
                                selectedTargetFaceId = homeState.selectedTargetFaceId,
                                modelStatus = homeState.modelOverallStatus,
                                missingRequiredModels = homeState.modelSuiteStatus.missingRequiredIds.size,
                                settings = settingsState.settings,
                            ),
                            onBack = { navController.popBackStack() },
                            onExecutionProviderChange = settingsViewModel::setExecutionProvider,
                            onPreserveResolutionChange = settingsViewModel::setPreserveResolution,
                            onEnableRestorationChange = settingsViewModel::setEnableRestoration,
                            onColorHarmonizationChange = settingsViewModel::setColorHarmonization,
                            onBlendFeatherChange = settingsViewModel::setBlendFeatherStrength,
                            onOutputFormatChange = settingsViewModel::setOutputFormat,
                            onJpegQualityChange = settingsViewModel::setJpegQuality,
                            onOpenModels = { navigateTopLevel(SwapMeRoutes.MODELS) },
                            onStartProcess = {
                                val src = homeState.sourceUri ?: return@ConfigScreen
                                val tgt = homeState.targetUri ?: return@ConfigScreen
                                resultViewModel.startSwap(src, tgt, homeState.selectedTargetFaceId)
                                navController.navigate(SwapMeRoutes.RESULT)
                            },
                        )
                    }

                    composable(SwapMeRoutes.RESULT) {
                        val state by resultViewModel.uiState.collectAsStateWithLifecycle()
                        ResultScreen(
                            uiState = state,
                            onBack = { navController.popBackStack() },
                            onCancel = resultViewModel::cancelProcessing,
                            onRetry = resultViewModel::retryLast,
                            onSaveGallery = resultViewModel::saveToGallery,
                            onOpenModels = { navigateTopLevel(SwapMeRoutes.MODELS) },
                            onNewSwap = {
                                resultViewModel.clearDiagnostics()
                                homeViewModel.resetPhotos()
                                navController.popBackStack(SwapMeRoutes.HOME, inclusive = false)
                            },
                            diagnosticPreviewsProvider = resultViewModel::getDiagnosticPreviews,
                            onClearDiagnostics = resultViewModel::clearDiagnostics,
                        )
                    }

                    composable(SwapMeRoutes.MODELS) {
                        val state by modelsViewModel.uiState.collectAsStateWithLifecycle()
                        ModelsScreen(
                            uiState = state,
                            onRefresh = modelsViewModel::refresh,
                            onImportModel = modelsViewModel::importModel,
                            onRemoveModel = modelsViewModel::removeModel,
                            onRunRealValidation = modelsViewModel::runRealValidation,
                        )
                    }

                    composable(SwapMeRoutes.SETTINGS) {
                        val state by settingsViewModel.uiState.collectAsStateWithLifecycle()
                        SettingsScreen(
                            uiState = state,
                            onExecutionProviderChange = settingsViewModel::setExecutionProvider,
                            onPreserveResolutionChange = settingsViewModel::setPreserveResolution,
                            onEnableRestorationChange = settingsViewModel::setEnableRestoration,
                            onColorHarmonizationChange = settingsViewModel::setColorHarmonization,
                            onBlendFeatherChange = settingsViewModel::setBlendFeatherStrength,
                            onOutputFormatChange = settingsViewModel::setOutputFormat,
                            onJpegQualityChange = settingsViewModel::setJpegQuality,
                            onDetectionConfidenceChange = settingsViewModel::setDetectionConfidenceThreshold,
                            onDetectionNmsChange = settingsViewModel::setDetectionNmsThreshold,
                            onShowDebugLandmarksChange = settingsViewModel::setShowDebugLandmarks,
                            onCleanupTemp = settingsViewModel::cleanupTempFiles,
                            onResetConsent = settingsViewModel::resetConsentReminder,
                            onOpenModels = { navigateTopLevel(SwapMeRoutes.MODELS) },
                        )
                    }
                }
            }
        }
    }
}
