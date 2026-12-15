package com.flipnative.app

import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import com.flipnative.app.data.*
import com.flipnative.app.engine.*
import com.flipnative.app.model.*
import com.flipnative.app.ui.components.UpdateSheet
import com.flipnative.app.ui.screens.*
import com.flipnative.app.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class MainTab(val label: String) {
    LIBRARY("Library"),
    SETTINGS("Settings"),
    LOGS("Logs")
}

class MainActivity : ComponentActivity() {
    private lateinit var settingsRepo: SettingsRepository
    private lateinit var profileRepo: ProfileRepository
    private lateinit var libraryRepo: LibraryRepository
    private lateinit var buildManager: BuildManager

    private val sessionController = FlipSessionController()
    private val gamepadMapper = GamepadMapper()

    private var appSettingsState = mutableStateOf(AppSettings())
    private var gamesState = mutableStateOf<List<GameEntry>>(emptyList())
    private var scanningState = mutableStateOf(false)
    private var dualScreenDisplayState = mutableStateOf<Display?>(null)

    private var launchingGameState = mutableStateOf<GameEntry?>(null)
    private var launchingStageState = mutableStateOf("")
    private var activeGameState = mutableStateOf<GameEntry?>(null)
    private var buildTargetState = mutableStateOf<GameEntry?>(null)
    private var profileTargetState = mutableStateOf<GameEntry?>(null)

    private var availableUpdateState = mutableStateOf<ReleaseInfo?>(null)
    private var showUpdaterSheetState = mutableStateOf(false)

    private var screensSwappedState = mutableStateOf(false)
    private var layoutModeState = mutableStateOf(ScreenLayoutMode.STACKED)
    private var quickMenuOpenState = mutableStateOf(false)
    private var snackbarMessageState = mutableStateOf<String?>(null)

    private var presentation: DualScreenPresentation? = null

    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val displayName = DocumentFile.fromTreeUri(this, uri)?.name ?: uri.lastPathSegment
            val updated = appSettingsState.value.copy(
                romFolderUri = uri.toString(),
                romFolderDisplayName = displayName
            )
            appSettingsState.value = updated
            settingsRepo.save(updated)
            LogManager.i("App", "Selected ROM folder: $displayName")
            rescanLibrary()
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = refreshSecondaryDisplay()
        override fun onDisplayRemoved(displayId: Int) = refreshSecondaryDisplay()
        override fun onDisplayChanged(displayId: Int) = refreshSecondaryDisplay()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        settingsRepo = SettingsRepository(this)
        profileRepo = ProfileRepository(this)
        libraryRepo = LibraryRepository(this, profileRepo)
        buildManager = BuildManager(this, libraryRepo)

        appSettingsState.value = settingsRepo.load()
        LogManager.i("App", "Flip Native v${BuildConfig.VERSION_NAME} initialized (${profileRepo.getBundledProfileCount()} profiles)")

        val dm = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        dm.registerDisplayListener(displayListener, null)
        refreshSecondaryDisplay()
        rescanLibrary()

        // Non-intrusive background update check
        lifecycleScope.launch {
            UpdateManager.checkForUpdate().onSuccess { rel ->
                availableUpdateState.value = rel
            }
        }

        // Back button & Back gesture cleanly toggle the animated Floating Quick Menu
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    activeGameState.value != null -> {
                        val next = !quickMenuOpenState.value
                        quickMenuOpenState.value = next
                        sessionController.setPaused(next)
                    }
                    buildTargetState.value != null -> buildTargetState.value = null
                    profileTargetState.value != null -> profileTargetState.value = null
                    else -> finish()
                }
            }
        })

        setContent {
            FlipNativeTheme {
                val snackbarHostState = remember { SnackbarHostState() }
                val pendingMsg by snackbarMessageState
                LaunchedEffect(pendingMsg) {
                    if (pendingMsg != null) {
                        snackbarHostState.showSnackbar(pendingMsg!!)
                        snackbarMessageState.value = null
                    }
                }

                val launchingGame by launchingGameState
                val activeGame by activeGameState
                val buildTarget by buildTargetState
                val profileTarget by profileTargetState
                val settings by appSettingsState
                val dualDisplay by dualScreenDisplayState
                val dualActive = dualDisplay != null && settings.dualScreenAutoDetect

                if (launchingGame != null) {
                    // Clean Monochrome Game Loading Screen
                    GameLaunchOverlay(game = launchingGame!!, stage = launchingStageState.value)
                } else if (activeGame != null) {
                    PlayScreen(
                        game = activeGame!!,
                        session = sessionController,
                        gamepadMapper = gamepadMapper,
                        settings = settings,
                        shaderProfiles = profileRepo.getShaderProfiles(),
                        resolveShaderSource = { prof -> profileRepo.loadActiveShaderSource(prof) },
                        dualScreenActive = dualActive,
                        screensSwapped = screensSwappedState.value,
                        layoutMode = layoutModeState.value,
                        menuOpen = quickMenuOpenState.value,
                        onSwapScreens = { toggleSwapScreens() },
                        onSelectLayout = { layoutModeState.value = it },
                        onUpdateGameProfile = { updatedProf ->
                            profileRepo.saveUserOverride(updatedProf)
                            activeGameState.value = activeGameState.value?.copy(profile = updatedProf)
                        },
                        onShaderUpdated = { glsl -> presentation?.updateShader(glsl) },
                        onToggleMenu = { quickMenuOpenState.value = it },
                        onSaveState = { slot ->
                            val ok = FlipNativeBridge.nativeSaveState(libraryRepo.getStatePathForGame(activeGame!!, slot))
                            snackbarMessageState.value = if (ok) "Saved state to Slot $slot" else "Failed to save state"
                        },
                        onLoadState = { slot ->
                            val ok = FlipNativeBridge.nativeLoadState(libraryRepo.getStatePathForGame(activeGame!!, slot))
                            snackbarMessageState.value = if (ok) "Loaded state from Slot $slot" else "No save state in Slot $slot"
                        },
                        onShareLogs = { LogManager.shareLogs(this@MainActivity) },
                        onExitGame = { stopActiveGame() }
                    )
                } else if (buildTarget != null) {
                    BuildScreen(
                        game = buildTarget!!,
                        buildManager = buildManager,
                        onBack = { buildTargetState.value = null },
                        onBuildChanged = { rescanLibrary() },
                        onPlayGame = { g ->
                            buildTargetState.value = null
                            launchGame(g)
                        }
                    )
                } else if (profileTarget != null) {
                    ProfileEditorScreen(
                        game = profileTarget!!,
                        shaderProfiles = profileRepo.getShaderProfiles(),
                        hasOverride = profileRepo.hasUserOverride(profileTarget!!.gameCode),
                        onSave = { updatedProfile ->
                            profileRepo.saveUserOverride(updatedProfile)
                            profileTargetState.value = null
                            rescanLibrary()
                            snackbarMessageState.value = "Saved per-game config for ${updatedProfile.cleanTitle}"
                        },
                        onReset = {
                            profileRepo.resetUserOverride(profileTarget!!.gameCode)
                            profileTargetState.value = null
                            rescanLibrary()
                            snackbarMessageState.value = "Reset to bundled profile"
                        },
                        onBack = { profileTargetState.value = null }
                    )
                } else {
                    var selectedTab by remember { mutableStateOf(MainTab.LIBRARY) }
                    Scaffold(
                        containerColor = FlipBg,
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        bottomBar = {
                            Column {
                                HorizontalDivider(color = FlipBorder, thickness = 1.dp)
                                NavigationBar(containerColor = FlipBg) {
                                    NavigationBarItem(
                                        selected = selectedTab == MainTab.LIBRARY,
                                        onClick = { selectedTab = MainTab.LIBRARY },
                                        icon = { Icon(Icons.Default.SportsEsports, contentDescription = null) },
                                        label = { Text("Library", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                                    )
                                    NavigationBarItem(
                                        selected = selectedTab == MainTab.SETTINGS,
                                        onClick = { selectedTab = MainTab.SETTINGS },
                                        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                                        label = { Text("Settings", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                                    )
                                    NavigationBarItem(
                                        selected = selectedTab == MainTab.LOGS,
                                        onClick = { selectedTab = MainTab.LOGS },
                                        icon = { Icon(Icons.Default.BugReport, contentDescription = null) },
                                        label = { Text("Logs", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                                    )
                                }
                            }
                        }
                    ) { innerPadding ->
                        Box(Modifier.fillMaxSize().padding(innerPadding)) {
                            when (selectedTab) {
                                MainTab.LIBRARY -> LibraryScreen(
                                    games = gamesState.value,
                                    isScanning = scanningState.value,
                                    bundledProfileCount = profileRepo.getBundledProfileCount(),
                                    romFolderLabel = settings.romFolderDisplayName,
                                    dualScreenDetected = dualDisplay != null,
                                    availableUpdate = availableUpdateState.value,
                                    onOpenUpdater = { showUpdaterSheetState.value = true },
                                    onPickRomFolder = { folderPicker.launch(null) },
                                    onRefresh = { rescanLibrary() },
                                    onPlayGame = { launchGame(it) },
                                    onOpenBuild = { buildTargetState.value = it },
                                    onOpenProfile = { profileTargetState.value = it },
                                    onShareLogs = { LogManager.shareLogs(this@MainActivity) }
                                )
                                MainTab.SETTINGS -> SettingsScreen(
                                    settings = settings,
                                    dualScreenDetected = dualDisplay != null,
                                    availableUpdate = availableUpdateState.value,
                                    onOpenUpdater = { showUpdaterSheetState.value = true },
                                    onUpdateSettings = { updated ->
                                        appSettingsState.value = updated
                                        settingsRepo.save(updated)
                                    },
                                    onPickRomFolder = { folderPicker.launch(null) }
                                )
                                MainTab.LOGS -> LogsScreen(
                                    onNotify = { snackbarMessageState.value = it }
                                )
                            }
                        }
                    }

                    if (showUpdaterSheetState.value) {
                        UpdateSheet(
                            initialRelease = availableUpdateState.value,
                            onDismiss = { showUpdaterSheetState.value = false }
                        )
                    }
                }
            }
        }
    }

    private fun rescanLibrary() {
        lifecycleScope.launch {
            scanningState.value = true
            gamesState.value = libraryRepo.scanLibrary(appSettingsState.value.romFolderUri)
            scanningState.value = false
        }
    }

    private fun launchGame(entry: GameEntry) {
        if (!entry.isSupported) {
            snackbarMessageState.value = "${entry.cleanTitle} is not supported yet"
            return
        }
        lifecycleScope.launch {
            // Refresh latest saved per-game profile before booting
            val freshProfile = profileRepo.getProfileForGame(entry.gameCode, entry.cleanTitle, entry.system.contains("DSi"))
            val freshEntry = entry.copy(profile = freshProfile)

            launchingGameState.value = freshEntry
            launchingStageState.value = "Applying per-game profile & pre-warming shaders..."
            profileRepo.loadActiveShaderSource(freshProfile)

            val romPath = libraryRepo.ensureDirectPlayPath(freshEntry)
            if (romPath == null) {
                launchingGameState.value = null
                snackbarMessageState.value = "Could not open ${freshEntry.cleanTitle}"
                return@launch
            }

            launchingStageState.value = "Booting ARM64 native core..."
            val savePath = libraryRepo.getSavePathForGame(freshEntry)
            val ok = sessionController.start(
                entry = freshEntry,
                romPath = romPath,
                savePath = savePath,
                dataDir = filesDir.absolutePath,
                playerName = appSettingsState.value.playerName
            )
            if (!ok) {
                launchingGameState.value = null
                snackbarMessageState.value = "Failed to boot ${freshEntry.cleanTitle} (check Logs)"
                return@launch
            }
            delay(180)
            screensSwappedState.value = freshProfile.screensSwapped
            layoutModeState.value = freshProfile.defaultLayout
            quickMenuOpenState.value = false
            launchingGameState.value = null
            activeGameState.value = freshEntry
            attachSecondaryPresentation(freshEntry)
        }
    }

    private fun stopActiveGame() {
        detachSecondaryPresentation()
        gamepadMapper.clearAll()
        sessionController.stop()
        activeGameState.value = null
        quickMenuOpenState.value = false
        rescanLibrary()
    }

    private fun toggleSwapScreens() {
        val next = !screensSwappedState.value
        screensSwappedState.value = next
        presentation?.setSwapped(next)
    }

    private fun cycleLayout() {
        val all = ScreenLayoutMode.entries
        val nextIdx = (all.indexOf(layoutModeState.value) + 1) % all.size
        layoutModeState.value = all[nextIdx]
    }

    private fun refreshSecondaryDisplay() {
        val dm = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val secondary = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull()
        dualScreenDisplayState.value = secondary
    }

    private fun attachSecondaryPresentation(entry: GameEntry) {
        detachSecondaryPresentation()
        val display = dualScreenDisplayState.value ?: return
        if (!appSettingsState.value.dualScreenAutoDetect) return
        val shader = profileRepo.loadActiveShaderSource(entry.profile)
        presentation = DualScreenPresentation(this, display, sessionController, shader).apply {
            setSwapped(entry.profile.screensSwapped)
            show()
        }
    }

    private fun detachSecondaryPresentation() {
        runCatching { presentation?.dismiss() }
        presentation = null
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (activeGameState.value != null) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_DOWN) {
                val next = !quickMenuOpenState.value
                quickMenuOpenState.value = next
                sessionController.setPaused(next)
                return true
            }
            if (!quickMenuOpenState.value && event.repeatCount == 0) {
                val isDown = event.action == KeyEvent.ACTION_DOWN
                val handled = gamepadMapper.handleKeyEvent(
                    keyCode = event.keyCode,
                    isDown = isDown,
                    settings = appSettingsState.value
                ) { action, pressed ->
                    when (action) {
                        HotkeyAction.SWAP_SCREENS -> if (pressed) toggleSwapScreens()
                        HotkeyAction.CYCLE_LAYOUT -> if (pressed) cycleLayout()
                        HotkeyAction.FAST_FORWARD -> if (pressed) sessionController.toggleFastForward()
                        HotkeyAction.MIC_BLOW -> FlipNativeBridge.nativeSetMicBlow(pressed)
                        HotkeyAction.QUICK_MENU -> if (pressed) {
                            quickMenuOpenState.value = true
                            sessionController.setPaused(true)
                        }
                    }
                }
                if (handled) return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (activeGameState.value != null && !quickMenuOpenState.value) {
            val hatX = ev.getAxisValue(MotionEvent.AXIS_HAT_X)
            val hatY = ev.getAxisValue(MotionEvent.AXIS_HAT_Y)
            val stickX = ev.getAxisValue(MotionEvent.AXIS_X)
            val stickY = ev.getAxisValue(MotionEvent.AXIS_Y)
            val x = if (kotlin.math.abs(hatX) > 0.2f) hatX else stickX
            val y = if (kotlin.math.abs(hatY) > 0.2f) hatY else stickY
            gamepadMapper.setGamepadAxisDpad(x, y)
            return true
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun onDestroy() {
        val dm = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        dm.unregisterDisplayListener(displayListener)
        stopActiveGame()
        super.onDestroy()
    }
}

@Composable
private fun GameLaunchOverlay(game: GameEntry, stage: String) {
    Box(
        modifier = Modifier.fillMaxSize().background(FlipBg),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.padding(32.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(FlipSurface)
                    .border(1.dp, FlipBorderStrong, RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (game.icon != null) {
                    Image(
                        bitmap = game.icon.asImageBitmap(),
                        contentDescription = null,
                        filterQuality = FilterQuality.None,
                        modifier = Modifier.fillMaxSize().padding(12.dp)
                    )
                } else {
                    Icon(Icons.Default.VideogameAsset, contentDescription = null, tint = FlipPrimary, modifier = Modifier.size(38.dp))
                }
            }
            Text(game.cleanTitle, color = FlipText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("${game.publisher} • ${game.genre} • ${game.releaseYear}", color = FlipTextMuted, fontSize = 12.sp)
            LinearProgressIndicator(
                color = FlipPrimary,
                trackColor = FlipSurfaceVariant,
                modifier = Modifier.width(180.dp).height(3.dp).clip(RoundedCornerShape(2.dp))
            )
            Text(stage, color = FlipTextDim, fontSize = 11.sp)
        }
    }
}
