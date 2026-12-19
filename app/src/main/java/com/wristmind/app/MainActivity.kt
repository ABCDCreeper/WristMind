package com.wristmind.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.wristmind.app.ui.MainViewModel
import com.wristmind.app.ui.screens.ChatScreen
import com.wristmind.app.ui.screens.ComposeInputScreen
import com.wristmind.app.ui.screens.HistoryScreen
import com.wristmind.app.ui.screens.LanConfigScreen
import com.wristmind.app.ui.screens.ReaderScreen
import com.wristmind.app.ui.screens.SettingsScreen
import com.wristmind.app.ui.theme.WristMindColors
import com.wristmind.app.ui.theme.WristMindTheme

object Routes {
    const val CHAT = "chat"
    const val INPUT = "input"
    const val READER = "reader"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val LAN_CONFIG = "lan_config"
}

/**
 * Main launcher activity hosting WristMind Wear Compose Material 3 UI,
 * SwipeDismissable navigation, screen-on lifecycle, and onStop cancellation.
 */
class MainActivity : ComponentActivity() {

    private lateinit var mainViewModel: MainViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val app = application as WristMindApplication
        mainViewModel = ViewModelProvider(
            this,
            MainViewModel.provideFactory(app)
        )[MainViewModel::class.java]

        setContent {
            val config by mainViewModel.configFlow.collectAsStateWithLifecycle()
            val keepScreenOn by mainViewModel.keepScreenOn.collectAsStateWithLifecycle()

            DisposableEffect(keepScreenOn) {
                if (keepScreenOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                onDispose {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            WristMindTheme(fontScale = config.fontScale) {
                AppScaffold(
                    containerColor = WristMindColors.Background,
                    contentColor = WristMindColors.TextPrimary,
                    timeText = {}
                ) {
                    val navController = rememberSwipeDismissableNavController()
                    fun startNewChatAndOpenInput() {
                        mainViewModel.clearComposeDraft()
                        mainViewModel.newConversation()
                        if (mainViewModel.activeModel.value != null) {
                            navController.navigate(Routes.INPUT) {
                                popUpTo(Routes.CHAT) { inclusive = false }
                                launchSingleTop = true
                            }
                        } else {
                            navController.popBackStack(Routes.CHAT, inclusive = false)
                        }
                    }
                    SwipeDismissableNavHost(
                        navController = navController,
                        startDestination = Routes.CHAT
                    ) {
                        composable(Routes.CHAT) {
                            ChatScreen(
                                viewModel = mainViewModel,
                                onNavigateInput = {
                                    mainViewModel.clearComposeDraft()
                                    navController.navigate(Routes.INPUT) { launchSingleTop = true }
                                },
                                onNavigateHistory = {
                                    navController.navigate(Routes.HISTORY) { launchSingleTop = true }
                                },
                                onNewChat = ::startNewChatAndOpenInput,
                                onNavigateSettings = {
                                    navController.navigate(Routes.SETTINGS) { launchSingleTop = true }
                                },
                                onNavigateLanConfig = {
                                    navController.navigate(Routes.LAN_CONFIG) { launchSingleTop = true }
                                },
                                onOpenReader = { messageId ->
                                    mainViewModel.openReader(messageId)
                                    navController.navigate(Routes.READER) { launchSingleTop = true }
                                },
                                onBranchToInput = {
                                    navController.navigate(Routes.INPUT) { launchSingleTop = true }
                                }
                            )
                        }
                        composable(Routes.READER) {
                            ReaderScreen(
                                viewModel = mainViewModel,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(Routes.INPUT) {
                            ComposeInputScreen(
                                viewModel = mainViewModel,
                                onSubmitted = {
                                    navController.popBackStack(Routes.CHAT, inclusive = false)
                                }
                            )
                        }
                        composable(Routes.HISTORY) {
                            HistoryScreen(
                                viewModel = mainViewModel,
                                onSelectConversation = { id ->
                                    mainViewModel.selectConversation(id)
                                    navController.popBackStack(Routes.CHAT, inclusive = false)
                                },
                                onNewChat = ::startNewChatAndOpenInput
                            )
                        }
                        composable(Routes.SETTINGS) {
                            SettingsScreen(
                                viewModel = mainViewModel,
                                onNavigateLanConfig = {
                                    navController.navigate(Routes.LAN_CONFIG) { launchSingleTop = true }
                                }
                            )
                        }
                        composable(Routes.LAN_CONFIG) {
                            LanConfigScreen(viewModel = mainViewModel)
                        }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (::mainViewModel.isInitialized) {
            if (mainViewModel.isCurrentlyGenerating()) {
                mainViewModel.stopGeneration()
            }
            mainViewModel.stopLanServer()
        }
    }
}
