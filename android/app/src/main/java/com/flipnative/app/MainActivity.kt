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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import com.flipnative.app.data.*
import com.flipnative.app.engine.*
import com.flipnative.app.model.*
import com.flipnative.app.ui.screens.*
import com.flipnative.app.ui.theme.FlipBg
import com.flipnative.app.ui.theme.FlipNativeTheme
import com.flipnative.app.ui.theme.FlipSurface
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

    private var activeGameState = mutableStateOf<GameEntry?>(null)
    private var buildTargetState = mutableStateOf<GameEntry?>(null)
    private var profileTargetState = mutableStateOf<GameEntry?>(null)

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
        LogManager.i("App", "Flip Native v${BuildConfig.VERSION_NAME} initialized (${profileRepo.getBundledProfileCount()} bundled game profiles)")

        val dm = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        dm.registerDisplayListener(displayListener, null)
        refreshSecondaryDisplay()
        rescanLibrary()

        // Ensure Android Back button & Back gesture cleanly toggle the animated Floating Quick Menu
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

                val activeGame by activeGameState
                val buildTarget by buildTargetState
                val profileTarget by profileTargetState
                val settings by appSettingsState
                val dualDisplay by dualScreenDisplayState
                val dualActive = dualDisplay != null && settings.dualScreenAutoDetect

                if (activeGame != null) {
                    PlayScreen(
                        game = activeGame!!,
                        session = sessionController,
                        gamepadMapper = gamepadMapper,
                        settings = settings,
                        shaderProfiles = profileRepo.getShaderProfiles(),
                        initialShaderSource = profileRepo.loadShaderSource(activeGame!!.profile.shaderProfile),
                        dualScreenActive = dualActive,
                        screensSwapped = screensSwappedState.value,
                        layoutMode = layoutModeState.value,
                        menuOpen = quickMenuOpenState.value,
                        onSwapScreens = { toggleSwapScreens() },
                        onSelectLayout = { layoutModeState.value = it },
                        onSelectShader = { shaderId ->
                            val glsl = profileRepo.loadShaderSource(shaderId)
                            presentation?.updateShader(glsl)
                            glsl
                        },
                        onToggleMenu = { quickMenuOpenState.value = it },
                        onUpdateSettings = { updated ->
                            appSettingsState.value = updated
                            settingsRepo.save(updated)
                        },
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
                            snackbarMessageState.value = "Saved profile for ${updatedProfile.cleanTitle}"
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
                            NavigationBar(containerColor = FlipSurface) {
                                NavigationBarItem(
                                    selected = selectedTab == MainTab.LIBRARY,
                                    onClick = { selectedTab = MainTab.LIBRARY },
                                    icon = { Icon(Icons.Default.SportsEsports, contentDescription = null) },
                                    label = { Text("Library") }
                                )
                                NavigationBarItem(
                                    selected = selectedTab == MainTab.SETTINGS,
                                    onClick = { selectedTab = MainTab.SETTINGS },
                                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                                    label = { Text("Settings") }
                                )
                                NavigationBarItem(
                                    selected = selectedTab == MainTab.LOGS,
                                    onClick = { selectedTab = MainTab.LOGS },
                                    icon = { Icon(Icons.Default.BugReport, contentDescription = null) },
                                    label = { Text("Logs") }
                                )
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
            // Direct Play pre-warms profile + shader pipeline identically to Native Build (without creating a build folder)
            val modeLabel = if (entry.isBuilt) "Native Build" else "Direct Play"
            LogManager.i(
                "Launch",
                "$modeLabel pre-warm: ${entry.cleanTitle} [${entry.gameCode}] -> shader=${entry.profile.shaderProfile}, JIT=${entry.profile.jitEnabled} (block=${entry.profile.jitMaxBlockSize}), battery=${entry.profile.batteryMode.id}"
            )
            // Pre-load shader source into memory before GL surface init
            profileRepo.loadShaderSource(entry.profile.shaderProfile)

            val romPath = libraryRepo.ensureDirectPlayPath(entry)
            if (romPath == null) {
                snackbarMessageState.value = "Could not open ${entry.cleanTitle}"
                return@launch
            }
            val savePath = libraryRepo.getSavePathForGame(entry)
            val ok = sessionController.start(
                entry = entry,
                romPath = romPath,
                savePath = savePath,
                dataDir = filesDir.absolutePath,
                playerName = appSettingsState.value.playerName
            )
            if (!ok) {
                snackbarMessageState.value = "Failed to boot ${entry.cleanTitle} (check Logs)"
                return@launch
            }
            screensSwappedState.value = false
            layoutModeState.value = entry.profile.defaultLayout
            quickMenuOpenState.value = false
            activeGameState.value = entry
            attachSecondaryPresentation(entry)
        }
    }

    private fun stopActiveGame() {
        detachSecondaryPresentation()
        gamepadMapper.clearAll()
        sessionController.stop()
        activeGameState.value = null
        quickMenuOpenState.value = false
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
        val shader = profileRepo.loadShaderSource(entry.profile.shaderProfile)
        presentation = DualScreenPresentation(this, display, sessionController, shader).apply {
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
