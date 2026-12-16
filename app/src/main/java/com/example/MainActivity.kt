package com.example

import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AppScreen
import com.example.ui.*

class MainActivity : ComponentActivity() {
    private val viewModel: GameViewModel by viewModels()
    private var glView: GLSurfaceView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        setContent {
            AreneRoyaleTheme {
                val ui by viewModel.uiState.collectAsStateWithLifecycle()
                val lan by viewModel.lanState.collectAsStateWithLifecycle()

                Box(modifier = Modifier.fillMaxSize()) {
                    // Persistent OpenGL ES 3.0 3D Viewport
                    AndroidView(
                        factory = { ctx ->
                            GLSurfaceView(ctx).apply {
                                setEGLContextClientVersion(3)
                                preserveEGLContextOnPause = true
                                setRenderer(viewModel.renderer)
                                renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                                glView = this
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    when (ui.screen) {
                        AppScreen.SPLASH -> SplashScreen(
                            progress = ui.splashProgress,
                            statusText = ui.splashStatus,
                            ready = ui.splashReady,
                            updateInfo = ui.updateInfo,
                            onUpdateClick = { viewModel.downloadAndInstallUpdate(this@MainActivity) },
                            onRecheckUpdates = { viewModel.checkForUpdates(3000L) },
                            onTapPlay = viewModel::dismissSplash
                        )
                        AppScreen.LOBBY -> LobbyScreen(
                            profile = ui.profile,
                            loadout = ui.loadout,
                            matchCfg = ui.matchCfg,
                            isPaused = ui.isPaused,
                            leaderboard = ui.hud.leaderboard,
                            updateInfo = ui.updateInfo,
                            showTutorialDialog = ui.showTutorialDialog,
                            onSelectTab = viewModel::navigateTo,
                            onRenameProfile = viewModel::renameProfile,
                            onSelectMap = { id -> viewModel.updateMatchConfig { it.copy(mapIndex = id) } },
                            onUpdateLoadout = viewModel::updateLoadout,
                            onOpenModes = { viewModel.navigateTo(AppScreen.MODES) },
                            onPlayOrResume = viewModel::onPlayOrResumeClicked,
                            onQuitMatch = viewModel::returnToLobbyFromMatch,
                            onOrbitCharacter = { d -> viewModel.simulation.lobbyOrbitYaw += d },
                            onUpdateClick = { viewModel.downloadAndInstallUpdate(this@MainActivity) },
                            onConfirmTutorial = viewModel::confirmTutorialAndPlay,
                            onDismissTutorial = viewModel::dismissTutorial
                        )
                        AppScreen.CUSTOMIZER -> CustomizerScreen(
                            profile = ui.profile,
                            loadout = ui.loadout,
                            selectedCustTab = ui.selectedCustTab,
                            selectedWeaponCat = ui.selectedWeaponCat,
                            onSelectTab = viewModel::navigateTo,
                            onRenameProfile = viewModel::renameProfile,
                            onSelectCustTab = viewModel::setCustTab,
                            onSelectWeaponCat = viewModel::setWeaponCategory,
                            onUpdateLoadout = viewModel::updateLoadout,
                            onRandomize = viewModel::randomizeLook,
                            onReset = viewModel::resetLook,
                            onOrbitCharacter = { d -> viewModel.simulation.lobbyOrbitYaw += d },
                            onBack = { viewModel.handleBackPressed() }
                        )
                        AppScreen.SETTINGS -> SettingsScreen(
                            profile = ui.profile,
                            loadout = ui.loadout,
                            settings = ui.settings,
                            selectedSetTab = ui.selectedSetTab,
                            showCreditsDialog = ui.showCreditsDialog,
                            updateInfo = ui.updateInfo,
                            onSelectTab = viewModel::navigateTo,
                            onRenameProfile = viewModel::renameProfile,
                            onSelectSetTab = viewModel::setSetTab,
                            onUpdateSettings = viewModel::updateSettings,
                            onToggleCredits = viewModel::setShowCredits,
                            onCheckUpdates = { viewModel.checkForUpdates(8500L) },
                            onUpdateClick = { viewModel.downloadAndInstallUpdate(this@MainActivity) },
                            onBack = { viewModel.handleBackPressed() }
                        )
                        AppScreen.MODES -> ModesScreen(
                            matchCfg = ui.matchCfg,
                            onUpdateMatchCfg = viewModel::updateMatchConfig,
                            onOpenLan = { viewModel.navigateTo(AppScreen.LAN) },
                            onBack = { viewModel.handleBackPressed() }
                        )
                        AppScreen.LAN -> LanScreen(
                            lanState = lan,
                            profile = ui.profile,
                            loadout = ui.loadout,
                            selectedCustTab = ui.selectedCustTab,
                            selectedWeaponCat = ui.selectedWeaponCat,
                            onRenameProfile = viewModel::renameProfile,
                            onSelectCustTab = viewModel::setCustTab,
                            onSelectWeaponCat = viewModel::setWeaponCategory,
                            onUpdateLoadout = viewModel::updateLoadout,
                            onRandomizeLook = viewModel::randomizeLook,
                            onResetLook = viewModel::resetLook,
                            onOrbitCharacter = { d -> viewModel.simulation.lobbyOrbitYaw += d },
                            onUpdateShowcaseView = viewModel::updateLobbyShowcaseView,
                            onHostStart = viewModel::startLanHost,
                            onClientBrowse = viewModel::startLanClientBrowse,
                            onConnectCode = viewModel::connectLanCode,
                            onRefreshReconnect = viewModel::refreshLan,
                            onUpdateHostCfg = viewModel::updateLanHostConfig,
                            onSetSoloNoBots = viewModel::setLanSoloNoBots,
                            onToggleReady = viewModel::toggleLanReady,
                            onSelectMemberTeam = viewModel::setLanMemberTeam,
                            onLaunchMatch = viewModel::launchLanMatch,
                            onBack = { viewModel.handleBackPressed() }
                        )
                        AppScreen.IN_GAME -> HudOverlay(
                            hud = ui.hud,
                            settings = ui.settings,
                            input = viewModel.simulation.input,
                            leavePausePrompt = ui.leavePausePrompt,
                            onConfirmLeaveContinue = viewModel::confirmLeavePauseContinue,
                            onQuitMatch = viewModel::returnToLobbyFromMatch,
                            onPause = viewModel::togglePause,
                            onToggleCamera = viewModel::toggleThirdPerson
                        )
                        AppScreen.RESULTS -> ui.endResult?.let { res ->
                            ResultsScreen(
                                result = res,
                                profile = ui.profile,
                                lanState = lan,
                                onReplay = viewModel::onPlayOrResumeClicked,
                                onLanRematchVote = viewModel::proposeOrVoteLanRematch,
                                onLanForceRematch = viewModel::forceLaunchLanRematch,
                                onLobby = viewModel::returnToLobbyFromMatch
                            )
                        }
                    }

                    if (ui.loadingOverlayVisible) {
                        LoadingOverlay(progress = ui.loadingProgress, text = ui.loadingText)
                    }
                }
            }
        }
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    override fun onResume() {
        super.onResume()
        glView?.onResume()
        viewModel.resumePendingApkInstallIfAuthorized(this)
    }

    override fun onPause() {
        super.onPause()
        glView?.onPause()
    }
}
