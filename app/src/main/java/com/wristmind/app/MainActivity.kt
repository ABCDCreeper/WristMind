package com.wristmind.app

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.wristmind.app.data.config.PromptPreset
import com.wristmind.app.tile.WristMindTileService
import com.wristmind.app.ui.MainViewModel
import com.wristmind.app.ui.screens.ChatScreen
import com.wristmind.app.ui.screens.ComposeInputScreen
import com.wristmind.app.ui.screens.FetchModelsScreen
import com.wristmind.app.ui.screens.HistoryScreen
import com.wristmind.app.ui.screens.LanConfigScreen
import com.wristmind.app.ui.screens.ReaderScreen
import com.wristmind.app.ui.screens.SettingsScreen
import com.wristmind.app.ui.theme.WristMindColors
import com.wristmind.app.ui.theme.WristMindTheme
import kotlinx.coroutines.flow.MutableStateFlow

object Routes {
    const val CHAT = "chat"
    const val INPUT = "input"
    const val READER = "reader"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val FETCH_MODELS = "fetch_models"
    const val LAN_CONFIG = "lan_config"
}

/**
 * Main launcher activity hosting WristMind Wear Compose Material 3 UI,
 * SwipeDismissable navigation, screen-on lifecycle, and onStop cancellation.
 */
class MainActivity : ComponentActivity() {

    private lateinit var mainViewModel: MainViewModel
    private val pendingTileAction = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val app = application as WristMindApplication
        mainViewModel = ViewModelProvider(
            this,
            MainViewModel.provideFactory(app)
        )[MainViewModel::class.java]
        consumeTileIntent(intent)

        setContent {
            val config by mainViewModel.configFlow.collectAsStateWithLifecycle()
            val keepScreenOn by mainViewModel.keepScreenOn.collectAsStateWithLifecycle()
            val tileAction by pendingTileAction.collectAsStateWithLifecycle()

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

                    LaunchedEffect(tileAction) {
                        val action = tileAction ?: return@LaunchedEffect
                        pendingTileAction.value = null
                        when (action) {
                            WristMindTileService.ACTION_ASK -> startNewChatAndOpenInput()
                            WristMindTileService.ACTION_ZH_ESSAY -> {
                                mainViewModel.setPromptPreset(PromptPreset.CHINESE_ESSAY)
                                mainViewModel.newConversation()
                                val prefill = mainViewModel.configFlow.value.quickPrompts
                                    .firstOrNull { it.id == "zh_essay" }?.prompt
                                    ?: "请写一篇约850字的语文议论文，观点与结构清晰、合理分段，输出终稿前先调用 count_text 核对字数。题目/材料："
                                mainViewModel.prepareComposeDraft(prefillText = prefill, bannerLabel = "语文议论文 · 850字")
                                if (mainViewModel.activeModel.value != null) {
                                    navController.navigate(Routes.INPUT) {
                                        popUpTo(Routes.CHAT) { inclusive = false }
                                        launchSingleTop = true
                                    }
                                } else {
                                    navController.popBackStack(Routes.CHAT, inclusive = false)
                                }
                            }
                            WristMindTileService.ACTION_EN_ESSAY -> {
                                mainViewModel.setPromptPreset(PromptPreset.ENGLISH_ESSAY)
                                mainViewModel.newConversation()
                                val prefill = mainViewModel.configFlow.value.quickPrompts
                                    .firstOrNull { it.id == "en_essay" }?.prompt
                                    ?: "请写一篇约180词的英语作文，结构清晰、合理分段，输出终稿前先调用 count_text 核对词数。题目/要求："
                                mainViewModel.prepareComposeDraft(prefillText = prefill, bannerLabel = "英语作文 · 180词")
                                if (mainViewModel.activeModel.value != null) {
                                    navController.navigate(Routes.INPUT) {
                                        popUpTo(Routes.CHAT) { inclusive = false }
                                        launchSingleTop = true
                                    }
                                } else {
                                    navController.popBackStack(Routes.CHAT, inclusive = false)
                                }
                            }
                            WristMindTileService.ACTION_RESUME -> {
                                navController.popBackStack(Routes.CHAT, inclusive = false)
                            }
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
                                },
                                onNavigateFetchModels = {
                                    navController.navigate(Routes.FETCH_MODELS) { launchSingleTop = true }
                                }
                            )
                        }
                        composable(Routes.FETCH_MODELS) {
                            FetchModelsScreen(viewModel = mainViewModel)
                        }
                        composable(Routes.LAN_CONFIG) {
                            LanConfigScreen(viewModel = mainViewModel)
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeTileIntent(intent)
    }

    private fun consumeTileIntent(intent: Intent?) {
        val action = intent?.getStringExtra(WristMindTileService.EXTRA_TILE_ACTION) ?: return
        pendingTileAction.value = action
        intent.removeExtra(WristMindTileService.EXTRA_TILE_ACTION)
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
