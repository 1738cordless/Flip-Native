package com.flipnative.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.MediaStore
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import com.flipnative.app.data.*
import com.flipnative.app.engine.*
import com.flipnative.app.model.*
import com.flipnative.app.ui.components.ErrorLogDialog
import com.flipnative.app.ui.components.ErrorPrompt
import com.flipnative.app.ui.components.GameLoadingOverlay
import com.flipnative.app.ui.components.SystemStatusReadout
import com.flipnative.app.ui.components.UpdateSheet
import com.flipnative.app.ui.components.flipControllerClick
import com.flipnative.app.ui.components.flipControllerConfirm
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.screens.*
import com.flipnative.app.ui.theme.*
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class TopSection { LIBRARY, SETTINGS }

class MainActivity : ComponentActivity() {
    private lateinit var settingsRepo: SettingsRepository
    private lateinit var profileRepo: ProfileRepository
    private lateinit var libraryRepo: LibraryRepository

    private val sessionController = FlipSessionController()
    private val gamepadMapper = GamepadMapper()
    private val micInputEngine = MicInputEngine()

    private var appSettingsState = mutableStateOf(AppSettings())
    private var gamesState = mutableStateOf<List<GameEntry>>(emptyList())
    private var scanningState = mutableStateOf(false)
    private var dualScreenDisplayState = mutableStateOf<Display?>(null)
    private var artworkRevisionState = mutableIntStateOf(0)

    private var activeSectionState = mutableStateOf(TopSection.LIBRARY)
    private var launchingGameState = mutableStateOf<GameEntry?>(null)
    private var launchingStageState = mutableStateOf("")
    private var activeGameState = mutableStateOf<GameEntry?>(null)
    private var profileTargetState = mutableStateOf<GameEntry?>(null)

    private var availableUpdateState = mutableStateOf<ReleaseInfo?>(null)
    private var showUpdaterSheetState = mutableStateOf(false)
    private var promptedUpdateTag: String? = null
    private var errorPromptState = mutableStateOf<ErrorPrompt?>(null)

    private var showUserProfileState = mutableStateOf(false)
    private var showButtonMappingState = mutableStateOf(false)
    private var mappingActionState = mutableStateOf<HotkeyAction?>(null)
    private var capturingGlobalButtonState = mutableStateOf<DsButton?>(null)
    private var capturingGameButtonState = mutableStateOf<DsButton?>(null)

    private var menuPageState = mutableStateOf("HOME")
    private var screensSwappedState = mutableStateOf(false)
    private var layoutModeState = mutableStateOf(ScreenLayoutMode.STACKED)
    private var lidClosedState = mutableStateOf(false)
    private var quickMenuOpenState = mutableStateOf(false)

    // Right-stick virtual stylus pointer state
    private var pointerVisibleState = mutableStateOf(false)
    private var pointerNormXState = mutableFloatStateOf(0.5f)
    private var pointerNormYState = mutableFloatStateOf(0.5f)
    private var pointerPressedState = mutableStateOf(false)
    private var pointerHideJob: Job? = null
    private var pointerTickJob: Job? = null
    @Volatile private var rightStickX = 0f
    @Volatile private var rightStickY = 0f

    private var gamepadConnectedState = mutableStateOf(false)
    private var gamepadActiveState = mutableStateOf(false)
    private var profilePickerActiveState = mutableStateOf(false)
    private var popupOpenState = mutableStateOf(false)
    private var snackbarMessageState = mutableStateOf<String?>(null)
    private var showExitPromptState = mutableStateOf(false)
    private var lastBackPressMs = 0L

    private var presentation: DualScreenPresentation? = null
    private var periodicAutosaveJob: Job? = null

    // Deliberate controller UI navigation engine (D-pad + damped analog stick)
    private val navHandler = Handler(Looper.getMainLooper())
    private var navKeyCode = 0
    @Volatile private var uiFocusMover: ((Int) -> Boolean)? = null
    private var navKeyHeld = false
    private var navAxisKey = 0
    private val NAV_INITIAL_DELAY_MS = 440L
    private val NAV_REPEAT_MS = 160L
    private val NAV_STICK_ARM_MS = 260L
    private val NAV_STICK_REPEAT_MS = 110L
    private val NAV_STICK_ARM_THRESHOLD = 0.50f
    private val NAV_STICK_RELEASE_THRESHOLD = 0.34f
    private val NAV_STICK_ARM_FRAMES = 1
    private var navStickArmFrames = 0
    private var navStickDirection = 0

    private val navRepeatTask = object : Runnable {
        override fun run() {
            if (navKeyCode == 0 || !isUiNavActive() || navAxisKey == 0) {
                stopNav()
                return
            }
            moveUiFocus(navKeyCode)
            val interval = when {
                navAxisKey != 0 -> if (activeGameState.value != null) 190L else NAV_STICK_REPEAT_MS
                activeGameState.value != null -> 190L
                else -> NAV_REPEAT_MS
            }
            navHandler.postDelayed(this, interval)
        }
    }

    private enum class FolderPickTarget { ROMS, SAVES, BIOS }
    private var pendingFolderTarget = FolderPickTarget.ROMS

    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val displayName = DocumentFile.fromTreeUri(this, uri)?.name ?: uri.lastPathSegment
            when (pendingFolderTarget) {
                FolderPickTarget.ROMS -> {
                    updateSettings(
                        appSettingsState.value.copy(
                            romFolderUri = uri.toString(),
                            romFolderDisplayName = displayName
                        )
                    )
                    rescanLibrary()
                }
                FolderPickTarget.SAVES -> {
                    updateSettings(
                        appSettingsState.value.copy(
                            savesFolderUri = uri.toString(),
                            savesFolderDisplayName = displayName
                        )
                    )
                    snackbarMessageState.value = "External saves folder set: ${displayName ?: "Selected"}"
                }
                FolderPickTarget.BIOS -> {
                    lifecycleScope.launch {
                        snackbarMessageState.value = "Importing BIOS & firmware files…"
                        val imported = libraryRepo.importBiosFolder(uri)
                        val cur = appSettingsState.value
                        val updated = cur.copy(
                            biosFolderUri = uri.toString(),
                            biosFolderDisplayName = displayName,
                            dsBios9Path = imported.dsBios9 ?: cur.dsBios9Path,
                            dsBios7Path = imported.dsBios7 ?: cur.dsBios7Path,
                            dsFirmwarePath = imported.dsFirmware ?: cur.dsFirmwarePath,
                            dsiBios9Path = imported.dsiBios9 ?: cur.dsiBios9Path,
                            dsiBios7Path = imported.dsiBios7 ?: cur.dsiBios7Path,
                            dsiFirmwarePath = imported.dsiFirmware ?: cur.dsiFirmwarePath,
                            dsiNandPath = imported.dsiNand ?: cur.dsiNandPath
                        )
                        updateSettings(updated)
                        val foundCount = listOfNotNull(
                            imported.dsBios9, imported.dsBios7, imported.dsFirmware,
                            imported.dsiBios9, imported.dsiBios7, imported.dsiFirmware, imported.dsiNand
                        ).size
                        snackbarMessageState.value = if (foundCount > 0) {
                            "Imported $foundCount BIOS/firmware file(s) from ${displayName ?: "folder"}"
                        } else {
                            "No BIOS/firmware files detected in ${displayName ?: "folder"}"
                        }
                    }
                }
            }
            LogManager.i("App", "Selected ${pendingFolderTarget.name} folder: $displayName")
        }
    }

    private val avatarPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                val saved = withContext(Dispatchers.IO) {
                    runCatching {
                        val dest = File(filesDir, BackupManager.AVATAR_FILE)
                        contentResolver.openInputStream(uri)?.use { input ->
                            dest.outputStream().use { out -> input.copyTo(out) }
                        }
                        dest.absolutePath
                    }.getOrNull()
                }
                if (saved != null) {
                    updateSettings(appSettingsState.value.copy(userAvatarPath = saved))
                    snackbarMessageState.value = "Profile picture updated"
                }
            }
        }
    }

    private val backupExportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        contentResolver.openOutputStream(uri)?.use { out ->
                            BackupManager.exportUser(this@MainActivity, appSettingsState.value, profileRepo, libraryRepo, out)
                        } ?: error("Could not open output file")
                        true
                    }.getOrElse { e ->
                        LogManager.e("Backup", "Export failed", e)
                        false
                    }
                }
                snackbarMessageState.value = if (ok) "User, saves, states & configs exported" else "Export failed"
            }
        }
    }

    private val backupImportLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        contentResolver.openInputStream(uri)?.use { input ->
                            BackupManager.importUser(this@MainActivity, input, profileRepo, libraryRepo)
                        } ?: error("Could not open backup")
                    }.getOrNull()
                }
                if (result != null) {
                    val cur = appSettingsState.value
                    val avatar = File(filesDir, BackupManager.AVATAR_FILE)
                    updateSettings(
                        cur.copy(
                            playerName = result.playerName ?: cur.playerName,
                            userAvatarPath = if (result.hasAvatar) avatar.absolutePath else cur.userAvatarPath
                        )
                    )
                    rescanLibrary()
                    snackbarMessageState.value = "Imported ${result.playerName ?: "user"} • ${result.savesRestored} saves, ${result.statesRestored} states, ${result.profilesRestored} configs"
                } else {
                    snackbarMessageState.value = "Could not import that user backup"
                }
            }
        }
    }

    private val stateExportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val game = activeGameState.value
        if (uri != null && game != null) {
            lifecycleScope.launch {
                val count = withContext(Dispatchers.IO) {
                    runCatching {
                        contentResolver.openOutputStream(uri)?.use { out ->
                            BackupManager.exportGameStates(libraryRepo, game.fileKey, out)
                        } ?: 0
                    }.getOrDefault(0)
                }
                snackbarMessageState.value = "Exported $count state file(s) for ${game.cleanTitle}"
            }
        }
    }

    private val stateImportLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val game = activeGameState.value
        if (uri != null && game != null) {
            lifecycleScope.launch {
                val count = withContext(Dispatchers.IO) {
                    runCatching {
                        contentResolver.openInputStream(uri)?.use { input ->
                            BackupManager.importGameStates(libraryRepo, game.fileKey, input)
                        } ?: 0
                    }.getOrDefault(0)
                }
                snackbarMessageState.value = "Imported $count state file(s) for ${game.cleanTitle}"
                menuPageState.value = "SAVES"
            }
        }
    }

    private val cheatFilePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val game = activeGameState.value
        if (uri != null && game != null) {
            lifecycleScope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    }.getOrNull()
                }
                if (!text.isNullOrBlank()) {
                    val imported = CheatEntry.importPlainText(text)
                    val merged = game.profile.parsedCheats() + imported
                    val compiled = CheatEntry.compileEnabledCodeText(merged)
                    val updated = game.profile.copy(
                        cheatsJson = CheatEntry.serializeList(merged),
                        cheatText = compiled,
                        cheatsEnabled = true
                    )
                    profileRepo.saveUserOverride(updated)
                    activeGameState.value = activeGameState.value?.copy(profile = updated)
                    sessionController.setCheats(compiled, appSettingsState.value.cheatsEnabledGlobally)
                    snackbarMessageState.value = "Imported ${imported.size} cheat(s) for ${game.cleanTitle}"
                } else {
                    snackbarMessageState.value = "Could not read cheat file"
                }
            }
        }
    }

    private val micPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            micInputEngine.start()
        } else {
            snackbarMessageState.value = "Microphone permission denied — using silent mic input"
        }
    }

    private fun launchFolderPicker(target: FolderPickTarget) {
        pendingFolderTarget = target
        folderPicker.launch(null)
    }

    private fun updateSettings(updated: AppSettings) {
        val prev = appSettingsState.value
        appSettingsState.value = updated
        settingsRepo.save(updated)
        gamepadMapper.setGlobalOverrides(updated.globalButtonOverrides)
        if (activeGameState.value != null) {
            sessionController.setRewindEnabled(updated.rewindEnabled)
            if (prev.autosaveInterval != updated.autosaveInterval) {
                restartPeriodicAutosave()
            }
        }
        if (prev.scanSubfolders != updated.scanSubfolders) {
            rescanLibrary()
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = refreshSecondaryDisplay()
        override fun onDisplayRemoved(displayId: Int) = refreshSecondaryDisplay()
        override fun onDisplayChanged(displayId: Int) = refreshSecondaryDisplay()
    }

    private val inputManager by lazy { getSystemService(Context.INPUT_SERVICE) as InputManager }

    private val inputDeviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = refreshGamepadState()
        override fun onInputDeviceRemoved(deviceId: Int) = refreshGamepadState()
        override fun onInputDeviceChanged(deviceId: Int) = refreshGamepadState()
    }

    private fun refreshGamepadState() {
        gamepadConnectedState.value = hasGamepadDevice(inputManager)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveFullscreen()

        settingsRepo = SettingsRepository(this)
        profileRepo = ProfileRepository(this)
        libraryRepo = LibraryRepository(this, profileRepo)

        val initial = settingsRepo.load()
        appSettingsState.value = initial
        gamepadMapper.setGlobalOverrides(initial.globalButtonOverrides)
        LogManager.i("App", "Flip Native v${BuildConfig.VERSION_NAME} initialized (pure DS/DSi emulator)")

        val dm = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        dm.registerDisplayListener(displayListener, null)
        inputManager.registerInputDeviceListener(inputDeviceListener, Handler(Looper.getMainLooper()))
        refreshSecondaryDisplay()
        refreshGamepadState()
        rescanLibrary()

        lifecycleScope.launch {
            UpdateManager.checkForUpdate().onSuccess { rel ->
                availableUpdateState.value = rel
                if (rel.isNewer && promptedUpdateTag != rel.tagName) {
                    promptedUpdateTag = rel.tagName
                    if (activeGameState.value == null && launchingGameState.value == null) {
                        showUpdaterSheetState.value = true
                    }
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    mappingActionState.value != null || capturingGlobalButtonState.value != null -> {
                        mappingActionState.value = null
                        capturingGlobalButtonState.value = null
                    }
                    showUserProfileState.value -> showUserProfileState.value = false
                    showButtonMappingState.value -> {
                        mappingActionState.value = null
                        capturingGlobalButtonState.value = null
                        showButtonMappingState.value = false
                    }
                    activeGameState.value != null -> {
                        if (capturingGameButtonState.value != null) {
                            capturingGameButtonState.value = null
                        } else if (quickMenuOpenState.value && menuPageState.value != "HOME") {
                            menuPageState.value = "HOME"
                        } else if (!quickMenuOpenState.value && appSettingsState.value.disableBackButton) {
                            // User chose to disable Back button from opening menu during gameplay
                        } else {
                            val next = !quickMenuOpenState.value
                            quickMenuOpenState.value = next
                            menuPageState.value = "HOME"
                            sessionController.setPaused(next)
                        }
                    }
                    profileTargetState.value != null -> profileTargetState.value = null
                    activeSectionState.value == TopSection.SETTINGS -> activeSectionState.value = TopSection.LIBRARY
                    else -> {
                        val now = System.currentTimeMillis()
                        if (now - lastBackPressMs <= 2200L) {
                            finish()
                        } else {
                            lastBackPressMs = now
                            showExitPromptState.value = true
                            lifecycleScope.launch {
                                delay(2200L)
                                if (System.currentTimeMillis() - lastBackPressMs >= 2100L) {
                                    showExitPromptState.value = false
                                }
                            }
                        }
                    }
                }
            }
        })

        setContent {
            val settings by appSettingsState
            FlipNativeTheme(
                darkTheme = settings.darkTheme,
                themePreset = ThemePreset.fromId(settings.themePreset),
                highContrastBorders = settings.highContrastBorders,
                reduceMotion = settings.reduceMotion,
                oledBlack = settings.oledBlack
            ) {
                val c = FlipColors.current
                val focusManager = LocalFocusManager.current
                DisposableEffect(focusManager) {
                    uiFocusMover = { keyCode ->
                        val dir = when (keyCode) {
                            KeyEvent.KEYCODE_DPAD_UP -> FocusDirection.Up
                            KeyEvent.KEYCODE_DPAD_DOWN -> FocusDirection.Down
                            KeyEvent.KEYCODE_DPAD_LEFT -> FocusDirection.Left
                            KeyEvent.KEYCODE_DPAD_RIGHT -> FocusDirection.Right
                            else -> null
                        }
                        if (dir == null) false else runCatching { focusManager.moveFocus(dir) }.getOrDefault(false)
                    }
                    onDispose { uiFocusMover = null }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onKeyEvent { ev ->
                            // Bubble-phase D-pad handling: custom controls (on-screen keyboard,
                            // popup pickers) consume preview events first; everything else moves
                            // Compose focus directly with one clean step per physical press.
                            val native = ev.nativeKeyEvent
                            if (!isUiNavActive() || !isNavDpadKey(native.keyCode)) return@onKeyEvent false
                            if (native.action == KeyEvent.ACTION_DOWN) {
                                if (native.repeatCount == 0) {
                                    if (navAxisKey != 0) stopNav()
                                    moveUiFocus(native.keyCode)
                                }
                                true
                            } else native.action == KeyEvent.ACTION_UP
                        }
                ) {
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
                val profileTarget by profileTargetState
                val dualDisplay by dualScreenDisplayState
                val dualActive = dualDisplay != null && settings.dualScreenAutoDetect &&
                    settings.externalDisplayMode != ExternalDisplayMode.OFF
                val libraryTabFocus = remember { FocusRequester() }
                val settingsTabFocus = remember { FocusRequester() }
                val currentSection = activeSectionState.value

                LaunchedEffect(
                    currentSection,
                    settings.setupVersion >= SettingsRepository.CURRENT_SETUP_VERSION,
                    launchingGame?.id,
                    activeGame?.id,
                    profileTarget?.id,
                    showButtonMappingState.value,
                    showUserProfileState.value
                ) {
                    val showMainTabs = settings.setupVersion >= SettingsRepository.CURRENT_SETUP_VERSION &&
                        launchingGame == null &&
                        activeGame == null &&
                        profileTarget == null &&
                        !showButtonMappingState.value &&
                        !showUserProfileState.value
                    if (showMainTabs) {
                        delay(90)
                        runCatching {
                            if (currentSection == TopSection.LIBRARY) libraryTabFocus.requestFocus()
                            else settingsTabFocus.requestFocus()
                        }
                    }
                }

                if (settings.setupVersion < SettingsRepository.CURRENT_SETUP_VERSION) {
                    SetupScreen(
                        settings = settings,
                        onUpdateSettings = { updateSettings(it) },
                        onPickRomFolder = { launchFolderPicker(FolderPickTarget.ROMS) },
                        onPickSavesFolder = { launchFolderPicker(FolderPickTarget.SAVES) },
                        onFinishSetup = {
                            updateSettings(appSettingsState.value.copy(setupVersion = SettingsRepository.CURRENT_SETUP_VERSION))
                        }
                    )
                } else if (launchingGame != null) {
                    val g = launchingGame!!
                    val shaderName = remember(g.profile.shaderProfile, g.profile.shadersEnabled) {
                        if (!g.profile.shadersEnabled) "Passthrough"
                        else profileRepo.getShaderProfiles().firstOrNull { it.id == g.profile.shaderProfile }?.name ?: "Native Sharp"
                    }
                    GameLoadingOverlay(
                        game = g,
                        stage = launchingStageState.value,
                        shaderLabel = shaderName,
                        dualScreenActive = dualActive,
                        useBlurredBackground = settings.blurredLoadingScreen,
                        autoScrapeArtwork = settings.autoScrapeArtwork
                    )
                } else if (activeGame != null) {
                    val running = activeGame!!
                    Box(modifier = Modifier.fillMaxSize()) {
                        PlayScreen(
                            game = running,
                            session = sessionController,
                            gamepadMapper = gamepadMapper,
                            gamepadConnected = gamepadConnectedState.value || gamepadActiveState.value,
                            settings = settings,
                            hasCustomProfile = profileRepo.hasUserOverride(running.gameCode),
                            shaderProfiles = profileRepo.getShaderProfiles(),
                            resolveShaderSource = { prof -> profileRepo.loadActiveShaderSource(prof) },
                            dualScreenActive = dualActive,
                            screensSwapped = screensSwappedState.value,
                            layoutMode = layoutModeState.value,
                            lidClosed = lidClosedState.value,
                            pointerVisible = pointerVisibleState.value,
                            pointerNormX = pointerNormXState.floatValue,
                            pointerNormY = pointerNormYState.floatValue,
                            pointerPressed = pointerPressedState.value,
                            menuOpen = quickMenuOpenState.value,
                            menuPageId = menuPageState.value,
                            onMenuPageChange = { menuPageState.value = it },
                            onSwapScreens = { toggleSwapScreens() },
                            onSelectLayout = { layoutModeState.value = it },
                            onToggleLid = { closed ->
                                lidClosedState.value = closed
                                FlipNativeBridge.nativeSetLidClosed(closed)
                            },
                            onUpdateGameProfile = { updatedProf ->
                                profileRepo.saveUserOverride(updatedProf)
                                activeGameState.value = activeGameState.value?.copy(profile = updatedProf)
                                gamepadMapper.setProfileOverrides(updatedProf.buttonOverrides)
                                sessionController.setCheats(
                                    updatedProf.activeCheatText(),
                                    updatedProf.cheatsEnabled && appSettingsState.value.cheatsEnabledGlobally
                                )
                                sessionController.setSoundEnabled(updatedProf.soundEnabled)
                                sessionController.setVolume(updatedProf.volume)
                                sessionController.setAudioCoreSettings(updatedProf.audioInterpolation, updatedProf.audioBitDepth)
                                sessionController.setThreaded3D(updatedProf.threaded3D)
                                sessionController.setFrameskip(updatedProf.frameskipMode, updatedProf.frameskipValue)
                                sessionController.setFastForwardCap(updatedProf.fastForwardSpeedCap)
                                applyGameOrientation(updatedProf.screenOrientation)
                                applyMicRuntime(updatedProf.micSource, updatedProf.micGain)
                            },
                            onResetGameProfile = {
                                profileRepo.resetUserOverride(running.gameCode)
                                val resetProf = profileRepo.getProfileForGame(
                                    running.gameCode,
                                    running.cleanTitle,
                                    running.system.contains("DSi"),
                                    appSettingsState.value
                                )
                                activeGameState.value = activeGameState.value?.copy(profile = resetProf)
                                gamepadMapper.setProfileOverrides("")
                                sessionController.setCheats("", false)
                                applyGameOrientation(resetProf.screenOrientation)
                            },
                            onUpdateGlobalSettings = { updateSettings(it) },
                            onShaderUpdated = { glsl -> presentation?.updateShader(glsl) },
                            onFilterUpdated = { filter -> presentation?.updateFilter(filter) },
                            onToggleMenu = { open ->
                                quickMenuOpenState.value = open
                                if (!open) {
                                    menuPageState.value = "HOME"
                                    capturingGameButtonState.value = null
                                }
                            },
                            onSaveState = { slot -> saveStateToSlot(activeGameState.value ?: running, slot) },
                            onLoadState = { slot -> loadStateFromSlot(activeGameState.value ?: running, slot) },
                            onDeleteState = { slot -> libraryRepo.deleteStateSlot(activeGameState.value ?: running, slot) },
                            hasSaveState = { slot -> libraryRepo.hasStateForGame(activeGameState.value ?: running, slot) },
                            stateThumbPath = { slot -> libraryRepo.getStateThumbPathForGame(activeGameState.value ?: running, slot) },
                            stateSavedAt = { slot -> libraryRepo.stateSavedAt(activeGameState.value ?: running, slot) },
                            onRewindStep = { sessionController.rewindStep() },
                            onResetGame = { sessionController.reset() },
                            onScreenshot = { saveScreenshot() },
                            onExportStates = { stateExportLauncher.launch("${running.fileKey}-States.zip") },
                            onImportStates = { stateImportLauncher.launch(arrayOf("application/zip", "*/*")) },
                            onImportCheatFile = { cheatFilePicker.launch(arrayOf("text/*", "*/*")) },
                            capturingButton = capturingGameButtonState.value,
                            onBeginButtonCapture = { btn -> capturingGameButtonState.value = btn },
                            onCancelButtonCapture = { capturingGameButtonState.value = null },
                            onPickRomFolder = { launchFolderPicker(FolderPickTarget.ROMS) },
                            onPickSavesFolder = { launchFolderPicker(FolderPickTarget.SAVES) },
                            onPickBiosFolder = { launchFolderPicker(FolderPickTarget.BIOS) },
                            onScrapeAllArtwork = { scrapeAllLibraryArtwork() },
                            onClearArtworkCache = {
                                ArtworkManager.clearCache(this@MainActivity)
                                artworkRevisionState.intValue++
                                snackbarMessageState.value = "Cleared scraped artwork cache"
                            },
                            onOpenButtonMapping = { showButtonMappingState.value = true },
                            onOpenUserProfile = { showUserProfileState.value = true },
                            onOpenSetupWizard = {
                                stopActiveGame()
                                updateSettings(appSettingsState.value.copy(setupVersion = 0))
                            },
                            onCheckForUpdates = { checkForUpdatesManual() },
                            onShareLogs = { LogManager.shareLogs(this@MainActivity) },
                            onExitGame = { stopActiveGame() }
                        )

                        // Full-screen overlays launched from In-Game Global Settings (keeps GL viewport mounted underneath)
                        if (showButtonMappingState.value) {
                            ControllerMappingScreen(
                                settings = settings,
                                captureAction = mappingActionState.value,
                                captureGlobalButton = capturingGlobalButtonState.value,
                                gamepadConnected = gamepadConnectedState.value,
                                onUpdateSettings = { updateSettings(it) },
                                onBeginCaptureHotkey = {
                                    capturingGlobalButtonState.value = null
                                    mappingActionState.value = it
                                },
                                onBeginCaptureGlobalButton = {
                                    mappingActionState.value = null
                                    capturingGlobalButtonState.value = it
                                },
                                onCancelCapture = {
                                    mappingActionState.value = null
                                    capturingGlobalButtonState.value = null
                                },
                                onBack = {
                                    mappingActionState.value = null
                                    capturingGlobalButtonState.value = null
                                    showButtonMappingState.value = false
                                }
                            )
                        } else if (showUserProfileState.value) {
                            UserProfileScreen(
                                settings = settings,
                                onUpdateSettings = { updateSettings(it) },
                                onPickAvatar = { avatarPicker.launch("image/*") },
                                onExportUser = { backupExportLauncher.launch("FlipNative-UserBackup.zip") },
                                onImportUser = { backupImportLauncher.launch(arrayOf("application/zip", "*/*")) },
                                onPickerActiveChanged = { profilePickerActiveState.value = it },
                                onBack = { showUserProfileState.value = false }
                            )
                        }
                    }
                } else if (showUserProfileState.value) {
                    UserProfileScreen(
                        settings = settings,
                        onUpdateSettings = { updateSettings(it) },
                        onPickAvatar = { avatarPicker.launch("image/*") },
                        onExportUser = { backupExportLauncher.launch("FlipNative-UserBackup.zip") },
                        onImportUser = { backupImportLauncher.launch(arrayOf("application/zip", "*/*")) },
                        onPickerActiveChanged = { profilePickerActiveState.value = it },
                        onBack = { showUserProfileState.value = false }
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
                            snackbarMessageState.value = "Saved settings for ${updatedProfile.cleanTitle}"
                        },
                        onReset = {
                            profileRepo.resetUserOverride(profileTarget!!.gameCode)
                            profileTargetState.value = null
                            rescanLibrary()
                            snackbarMessageState.value = "Reset to global defaults"
                        },
                        onBack = { profileTargetState.value = null }
                    )
                } else if (showButtonMappingState.value) {
                    ControllerMappingScreen(
                        settings = settings,
                        captureAction = mappingActionState.value,
                        captureGlobalButton = capturingGlobalButtonState.value,
                        gamepadConnected = gamepadConnectedState.value,
                        onUpdateSettings = { updateSettings(it) },
                        onBeginCaptureHotkey = {
                            capturingGlobalButtonState.value = null
                            mappingActionState.value = it
                        },
                        onBeginCaptureGlobalButton = {
                            mappingActionState.value = null
                            capturingGlobalButtonState.value = it
                        },
                        onCancelCapture = {
                            mappingActionState.value = null
                            capturingGlobalButtonState.value = null
                        },
                        onBack = {
                            mappingActionState.value = null
                            capturingGlobalButtonState.value = null
                            showButtonMappingState.value = false
                        }
                    )
                } else {
                    val activeSection by activeSectionState
                    Scaffold(
                        containerColor = c.bg,
                        topBar = {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(c.bg)
                                    .padding(horizontal = 20.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TopNavPill(
                                        icon = Icons.Default.Apps,
                                        label = "Library",
                                        selected = activeSection == TopSection.LIBRARY,
                                        modifier = Modifier.focusRequester(libraryTabFocus)
                                    ) { activeSectionState.value = TopSection.LIBRARY }

                                    TopNavPill(
                                        icon = Icons.Default.Settings,
                                        label = "Settings",
                                        selected = activeSection == TopSection.SETTINGS,
                                        modifier = Modifier.focusRequester(settingsTabFocus)
                                    ) { activeSectionState.value = TopSection.SETTINGS }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    val avatarPath = settings.userAvatarPath
                                    val avatarBitmap = remember(avatarPath) {
                                        avatarPath?.let { p -> runCatching { BitmapFactory.decodeFile(p)?.asImageBitmap() }.getOrNull() }
                                    }
                                    var avatarFocused by remember { mutableStateOf(false) }
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .flipFocusOutline(focused = avatarFocused, cornerRadius = 9.dp, unfocusedColor = Color.Transparent)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(c.surface)
                                            .border(1.dp, if (avatarFocused) c.primary else c.border, RoundedCornerShape(9.dp))
                                            .onFocusChanged { avatarFocused = it.isFocused }
                                            .flipControllerClick(onClickLabel = "Open user profile") { showUserProfileState.value = true },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (avatarBitmap != null) {
                                            Image(
                                                bitmap = avatarBitmap,
                                                contentDescription = "User profile",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(Icons.Default.Person, contentDescription = "User profile", tint = c.textMuted, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        Box(Modifier.fillMaxSize().padding(innerPadding)) {
                            AnimatedContent(
                                targetState = activeSection,
                                transitionSpec = { (fadeIn(tween(190)) + slideInHorizontally(tween(220)) { it / 18 }) togetherWith fadeOut(tween(130)) },
                                label = "topSectionTransition"
                            ) { section ->
                                when (section) {
                                    TopSection.LIBRARY -> LibraryScreen(
                                        games = gamesState.value,
                                        isScanning = scanningState.value,
                                        settings = settings,
                                        artworkRevision = artworkRevisionState.intValue,
                                        hasCustomProfile = { g -> profileRepo.hasUserOverride(g.gameCode) },
                                        hasLatestState = { g -> libraryRepo.findLatestSavedSlot(g) != null },
                                        onPickRomFolder = { launchFolderPicker(FolderPickTarget.ROMS) },
                                        onRescan = { rescanLibrary() },
                                        onCycleSort = {
                                            val all = LibrarySortMode.entries
                                            val next = all[(all.indexOf(settings.librarySort) + 1) % all.size]
                                            updateSettings(settings.copy(librarySort = next))
                                        },
                                        onPlayGame = { game, continueLatest -> launchGame(game, continueLatest) },
                                        onOpenProfile = { profileTargetState.value = it },
                                        onToggleFavorite = { toggleFavoriteGame(it) },
                                        onRefreshArtwork = { artworkRevisionState.intValue++ },
                                        onDeleteSelected = { chosen, delNds, delSaves ->
                                            lifecycleScope.launch {
                                                val summary = withContext(Dispatchers.IO) {
                                                    var nds = 0; var saves = 0
                                                    for (g in chosen) {
                                                        if (delNds && !g.sourceUri.isNullOrBlank()) {
                                                            val ok = runCatching {
                                                                DocumentFile.fromSingleUri(this@MainActivity, Uri.parse(g.sourceUri))?.delete() == true
                                                            }.getOrDefault(false)
                                                            if (ok) nds++
                                                        }
                                                        if (delSaves && libraryRepo.deleteSavesForGame(g)) saves++
                                                        libraryRepo.romCacheDir.listFiles()?.forEach { f ->
                                                            if (f.name.startsWith(g.gameCode)) f.delete()
                                                        }
                                                    }
                                                    nds to saves
                                                }
                                                snackbarMessageState.value = "Removed ${summary.second} save set(s), ${summary.first} ROM file(s)"
                                                rescanLibrary()
                                            }
                                        },
                                        onDeleteSavesFor = { g ->
                                            libraryRepo.deleteSavesForGame(g)
                                            snackbarMessageState.value = "Cleared saves & states for ${g.cleanTitle}"
                                            rescanLibrary()
                                        },
                                        onDeleteNdsFor = { g ->
                                            val uriStr = g.sourceUri
                                            if (!uriStr.isNullOrBlank()) {
                                                val ok = runCatching {
                                                    DocumentFile.fromSingleUri(this@MainActivity, Uri.parse(uriStr))?.delete() == true
                                                }.getOrDefault(false)
                                                libraryRepo.romCacheDir.listFiles()?.forEach { f -> if (f.name.startsWith(g.gameCode)) f.delete() }
                                                snackbarMessageState.value = if (ok) "Deleted ROM for ${g.cleanTitle}" else "Could not delete ROM"
                                                rescanLibrary()
                                            }
                                        },
                                        onUpdateGameProfile = { g, prof ->
                                            profileRepo.saveUserOverride(prof)
                                            gamesState.value = gamesState.value.map { item ->
                                                if (item.id == g.id || item.gameCode.equals(g.gameCode, ignoreCase = true)) item.copy(profile = prof) else item
                                            }
                                        },
                                        onPopupActiveChanged = { popupOpenState.value = it },
                                        gameStorageInfo = { g -> libraryRepo.saveSizesForGame(g) }
                                    )

                                    TopSection.SETTINGS -> SettingsScreen(
                                        settings = settings,
                                        shaderProfiles = profileRepo.getShaderProfiles(),
                                        dualScreenDetected = dualDisplay != null,
                                        onUpdateSettings = { updateSettings(it) },
                                        onPickRomFolder = { launchFolderPicker(FolderPickTarget.ROMS) },
                                        onPickSavesFolder = { launchFolderPicker(FolderPickTarget.SAVES) },
                                        onPickBiosFolder = { launchFolderPicker(FolderPickTarget.BIOS) },
                                        onScrapeAllArtwork = { scrapeAllLibraryArtwork() },
                                        onClearArtworkCache = {
                                            ArtworkManager.clearCache(this@MainActivity)
                                            artworkRevisionState.intValue++
                                            snackbarMessageState.value = "Cleared scraped artwork cache"
                                        },
                                        onShareLogs = { LogManager.shareLogs(this@MainActivity) },
                                        onOpenSetupWizard = {
                                            updateSettings(appSettingsState.value.copy(setupVersion = 0))
                                        },
                                        onOpenButtonMapping = { showButtonMappingState.value = true },
                                        onOpenUserProfile = { showUserProfileState.value = true },
                                        onCheckForUpdates = { checkForUpdatesManual() }
                                    )
                                }
                            }
                        }
                    }
                }

                // Auto-prompting updater
                if (showUpdaterSheetState.value) {
                    UpdateSheet(
                        initialRelease = availableUpdateState.value,
                        onDismiss = { showUpdaterSheetState.value = false }
                    )
                }

                // App-wide themed snackbar
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 18.dp)
                    ) { data ->
                        Box(
                            modifier = Modifier
                                .padding(bottom = 4.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(c.surfaceElevated)
                                .border(1.dp, c.borderStrong, RoundedCornerShape(14.dp))
                                .padding(horizontal = 16.dp, vertical = 11.dp)
                        ) {
                            Text(
                                data.visuals.message,
                                color = c.text,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.2.sp,
                                maxLines = 2
                            )
                        }
                    }
                }

                // Double-B Exit Toast Pill
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    AnimatedVisibility(
                        visible = showExitPromptState.value,
                        enter = fadeIn(tween(150)) + slideInVertically { it / 2 },
                        exit = fadeOut(tween(150)) + slideOutVertically { it / 2 }
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(bottom = 72.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(c.primary)
                                .padding(horizontal = 18.dp, vertical = 9.dp)
                        ) {
                            Text(
                                "Press B again to exit Flip Native",
                                color = c.onPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.3.sp
                            )
                        }
                    }
                }

                // Contextual Error / Crash Log Dialog
                errorPromptState.value?.let { err ->
                    ErrorLogDialog(
                        error = err,
                        onShareLogs = { LogManager.shareLogs(this@MainActivity) },
                        onDismiss = { errorPromptState.value = null }
                    )
                }
                }
            }
        }
    }

    private fun toggleFavoriteGame(game: GameEntry) {
        val cur = appSettingsState.value
        val code = game.gameCode.uppercase()
        val nextFavs = if (cur.favoriteGames.any { it.equals(code, true) }) {
            cur.favoriteGames.filterNot { it.equals(code, true) }.toSet()
        } else {
            cur.favoriteGames + code
        }
        updateSettings(cur.copy(favoriteGames = nextFavs))
        val isNowFav = nextFavs.contains(code)
        gamesState.value = gamesState.value.map {
            if (it.gameCode.equals(code, true)) it.copy(isFavorite = isNowFav) else it
        }
    }

    private fun scrapeAllLibraryArtwork() {
        val list = gamesState.value
        if (list.isEmpty()) {
            snackbarMessageState.value = "No games in library yet"
            return
        }
        snackbarMessageState.value = "Scraping DS covers for ${list.size} game(s)…"
        lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) {
                list.map { g ->
                    async {
                        ArtworkManager.fetchOrLoadBoxArt(
                            this@MainActivity,
                            g.gameCode,
                            allowNetwork = true,
                            forceRefresh = false
                        ) != null
                    }
                }.awaitAll().count { it }
            }
            artworkRevisionState.intValue++
            snackbarMessageState.value = "Artwork ready for $found / ${list.size} game(s)"
        }
    }

    private fun checkForUpdatesManual() {
        snackbarMessageState.value = "Checking for updates…"
        lifecycleScope.launch {
            UpdateManager.checkForUpdate()
                .onSuccess { rel ->
                    if (rel.isNewer) {
                        availableUpdateState.value = rel
                        showUpdaterSheetState.value = true
                        snackbarMessageState.value = "Update available: ${rel.tagName}"
                    } else {
                        snackbarMessageState.value = "Flip Native v${BuildConfig.VERSION_NAME} is up to date"
                    }
                }
                .onFailure {
                    snackbarMessageState.value = "Update check failed — check your connection"
                }
        }
    }

    private fun rescanLibrary() {
        lifecycleScope.launch {
            scanningState.value = true
            gamesState.value = libraryRepo.scanLibrary(appSettingsState.value)
            scanningState.value = false
        }
    }

    private fun launchGame(entry: GameEntry, continueFromLatest: Boolean = false) {
        stopNav()
        lifecycleScope.launch {
            val launchStartMs = SystemClock.elapsedRealtime()
            val settings = appSettingsState.value
            val freshProfile = profileRepo.getProfileForGame(
                entry.gameCode,
                entry.cleanTitle,
                entry.system.contains("DSi"),
                settings
            )
            val freshEntry = entry.copy(profile = freshProfile)

            // Update Jump Back In recent history
            val recent = (listOf(freshEntry.gameCode) + settings.recentGames.filterNot { it.equals(freshEntry.gameCode, true) }).take(12)
            if (recent != settings.recentGames) {
                updateSettings(settings.copy(recentGames = recent))
            }
            libraryRepo.markPlayedNow(freshEntry.gameCode)

            // Immediately show the cinematic blurred loading screen with bottom-right spinning 3D DS cartridge!
            launchingGameState.value = freshEntry
            launchingStageState.value = "Preparing cartridge & shaders…"

            withContext(Dispatchers.IO) {
                profileRepo.loadActiveShaderSource(freshProfile)
                libraryRepo.pullSaveFromUserFolderIfNewer(freshEntry, settings.savesFolderUri)
            }

            val savePath = libraryRepo.getSavePathForGame(freshEntry)
            var ok = false

            if (freshEntry.isZipArchive) {
                launchingStageState.value = "Extracting zipped cartridge…"
                val extractedPath = libraryRepo.extractZipRomToCache(freshEntry)
                if (extractedPath == null) {
                    launchingGameState.value = null
                    errorPromptState.value = ErrorPrompt(
                        "Launch Failed",
                        "Could not extract Nintendo DS ROM from ${freshEntry.cleanTitle}."
                    )
                    return@launch
                }
                launchingStageState.value = "Booting Nintendo DS core…"
                ok = withContext(Dispatchers.IO) {
                    sessionController.start(
                        entry = freshEntry,
                        settings = settings,
                        romPath = extractedPath,
                        savePath = savePath,
                        dataDir = filesDir.absolutePath
                    )
                }
            } else if (!freshEntry.sourceUri.isNullOrBlank()) {
                launchingStageState.value = "Booting Nintendo DS core…"
                ok = withContext(Dispatchers.IO) {
                    var pfd: ParcelFileDescriptor? = null
                    try {
                        pfd = contentResolver.openFileDescriptor(Uri.parse(freshEntry.sourceUri), "r")
                        if (pfd == null) {
                            false
                        } else {
                            val size = pfd.statSize.takeIf { it > 0L } ?: freshEntry.sizeBytes
                            sessionController.start(
                                entry = freshEntry,
                                settings = settings,
                                romPath = null,
                                romFd = pfd.fd,
                                romSize = size,
                                savePath = savePath,
                                dataDir = filesDir.absolutePath
                            )
                        }
                    } catch (t: Throwable) {
                        LogManager.e("Session", "Failed opening SAF ROM for ${freshEntry.cleanTitle}", t)
                        false
                    } finally {
                        runCatching { pfd?.close() }
                    }
                }
            } else if (!freshEntry.romPath.isNullOrBlank()) {
                launchingStageState.value = "Booting Nintendo DS core…"
                ok = withContext(Dispatchers.IO) {
                    sessionController.start(
                        entry = freshEntry,
                        settings = settings,
                        romPath = freshEntry.romPath,
                        savePath = savePath,
                        dataDir = filesDir.absolutePath
                    )
                }
            }

            if (!ok) {
                launchingGameState.value = null
                errorPromptState.value = ErrorPrompt(
                    "Game Failed to Boot",
                    "${freshEntry.cleanTitle} failed to start. Check that the ROM file is valid or share diagnostic logs."
                )
                return@launch
            }

            launchingStageState.value = "Syncing audio, controls & display…"
            gamepadMapper.setGlobalOverrides(settings.globalButtonOverrides)
            gamepadMapper.setProfileOverrides(freshProfile.buttonOverrides)
            applyMicRuntime(freshProfile.micSource, freshProfile.micGain)
            wireRumbleFeedback()

            // Optional Continue / Auto-load latest save state
            if (continueFromLatest || settings.autoloadLastState) {
                val latestSlot = libraryRepo.findLatestSavedSlot(freshEntry)
                if (latestSlot != null) {
                    launchingStageState.value = "Restoring latest save state…"
                    delay(120)
                    loadStateFromSlot(freshEntry, latestSlot)
                }
            }

            // Smooth cinematic loading showcase: let the blurred artwork + spinning 3D cartridge shine
            // while waiting for the first real DS video frame (minimum ~1050ms, capped at ~2200ms).
            val minShowcaseMs = if (settings.reduceMotion) 350L else 1050L
            while (true) {
                val elapsed = SystemClock.elapsedRealtime() - launchStartMs
                if (elapsed >= minShowcaseMs && (sessionController.hasReceivedVideoFrame() || elapsed >= 2200L)) {
                    break
                }
                delay(40)
            }

            gamepadActiveState.value = false
            refreshGamepadState()
            screensSwappedState.value = freshProfile.screensSwapped
            layoutModeState.value = freshProfile.defaultLayout
            lidClosedState.value = false
            quickMenuOpenState.value = false
            menuPageState.value = "HOME"
            capturingGameButtonState.value = null
            applyGameOrientation(freshProfile.screenOrientation)
            launchingGameState.value = null
            activeGameState.value = freshEntry
            attachSecondaryPresentation(freshEntry)
            restartPeriodicAutosave()
        }
    }

    private fun wireRumbleFeedback() {
        sessionController.setRumbleListener { durationMs ->
            val s = appSettingsState.value
            val p = activeGameState.value?.profile
            if (s.rumbleDevice == RumbleDeviceMode.OFF || p?.vibrationEnabled == false) return@setRumbleListener
            triggerDeviceVibration(durationMs.coerceIn(18, 220).toLong())
        }
    }

    private fun triggerDeviceVibration(durationMs: Long) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return
            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs)
            }
        }
    }

    private fun restartPeriodicAutosave() {
        periodicAutosaveJob?.cancel()
        val periodMs = appSettingsState.value.autosaveInterval.periodMs
        if (periodMs <= 0L) return
        periodicAutosaveJob = lifecycleScope.launch {
            while (activeGameState.value != null) {
                delay(periodMs)
                val g = activeGameState.value ?: break
                if (sessionController.isRunning() && !sessionController.isPaused()) {
                    withContext(Dispatchers.IO) {
                        saveStateToSlot(g, LibraryRepository.SLOT_AUTOSAVE)
                        libraryRepo.syncSaveToUserFolder(g, appSettingsState.value.savesFolderUri)
                    }
                }
            }
        }
    }

    private fun applyGameOrientation(mode: ScreenOrientationMode) {
        requestedOrientation = when (mode) {
            ScreenOrientationMode.AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            ScreenOrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            ScreenOrientationMode.LANDSCAPE_FLIPPED -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
            ScreenOrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            ScreenOrientationMode.PORTRAIT_FLIPPED -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
        }
    }

    private fun applyMicRuntime(source: String, gain: Float) {
        FlipNativeBridge.nativeSetMicSource(when (source) { "off" -> 0; "device" -> 2; else -> 1 })
        FlipNativeBridge.nativeSetMicGain(gain)
        if (source == "device") {
            val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                this, android.Manifest.permission.RECORD_AUDIO
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (granted) micInputEngine.start() else micPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
        } else {
            micInputEngine.stop()
        }
    }

    private fun saveStateToSlot(game: GameEntry, slot: Int): Boolean {
        val path = libraryRepo.getStatePathForGame(game, slot)
        val ok = FlipNativeBridge.nativeSaveState(path)
        if (ok) saveSlotThumbnail(game, slot)
        return ok
    }

    private fun loadStateFromSlot(game: GameEntry, slot: Int): Boolean {
        val path = libraryRepo.getStatePathForGame(game, slot)
        return FlipNativeBridge.nativeLoadState(path)
    }

    private fun saveSlotThumbnail(game: GameEntry, slot: Int) {
        runCatching {
            val bmp = sessionController.captureSaveThumbnailBitmap() ?: return
            val path = libraryRepo.getStateThumbPathForGame(game, slot)
            File(path).outputStream().use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 90, out) }
        }
    }

    private fun saveScreenshot(): Boolean {
        val bmp = sessionController.captureScreenshotBitmap(2)
        if (bmp == null) {
            snackbarMessageState.value = "No game frame available yet"
            return false
        }
        val fileName = "FlipNative_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + ".png"
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Flip Native")
                }
                val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("Could not create image")
                contentResolver.openOutputStream(uri)?.use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
                snackbarMessageState.value = "Screenshot saved to Pictures/Flip Native"
            } else {
                val dir = File(getExternalFilesDir(Environment.DIRECTORY_PICTURES), "Flip Native").apply { mkdirs() }
                File(dir, fileName).outputStream().use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
                snackbarMessageState.value = "Screenshot saved to ${dir.absolutePath}"
            }
            return true
        }.onFailure { e ->
            LogManager.e("Screenshot", "Failed saving screenshot", e)
            snackbarMessageState.value = "Screenshot failed"
        }
        return false
    }

    private fun stopActiveGame() {
        stopNav()
        periodicAutosaveJob?.cancel()
        periodicAutosaveJob = null
        pointerTickJob?.cancel()
        pointerTickJob = null
        pointerHideJob?.cancel()
        pointerHideJob = null
        pointerVisibleState.value = false
        pointerPressedState.value = false

        val current = activeGameState.value
        val elapsedSec = sessionController.sessionElapsedSeconds()
        if (current != null && sessionController.isRunning()) {
            if (current.profile.autoSaveOnExit && appSettingsState.value.autosaveInterval != AutosaveInterval.OFF) {
                runCatching { saveStateToSlot(current, LibraryRepository.SLOT_AUTOSAVE) }
            }
            if (elapsedSec > 0L) {
                libraryRepo.recordSessionPlayTime(current.gameCode, elapsedSec)
            }
        }
        sessionController.setRumbleListener(null)
        micInputEngine.stop()
        detachSecondaryPresentation()
        gamepadMapper.clearAll()
        sessionController.stop()
        if (current != null) {
            libraryRepo.syncSaveToUserFolder(current, appSettingsState.value.savesFolderUri)
        }
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activeGameState.value = null
        quickMenuOpenState.value = false
        lidClosedState.value = false
        menuPageState.value = "HOME"
        capturingGameButtonState.value = null
        gamepadActiveState.value = false
        rescanLibrary()
    }

    private fun toggleSwapScreens() {
        val next = !screensSwappedState.value
        screensSwappedState.value = next
        runCatching { presentation?.setSwapped(next) }
    }

    private fun cycleLayout() {
        val all = ScreenLayoutMode.entries
        if (all.isEmpty()) return
        val current = layoutModeState.value
        val idx = all.indexOf(current).let { if (it < 0) all.lastIndex else it }
        val next = all[(idx + 1) % all.size]
        if (next == current) return
        layoutModeState.value = next
        snackbarMessageState.value = "Layout: ${next.shortLabel}"
        syncLayoutToActiveProfile { it.copy(defaultLayout = next) }
    }

    /** Layout-changing hotkeys are only honoured during uninterrupted gameplay. */
    private fun isLayoutHotkeyAllowed(): Boolean {
        if (activeGameState.value == null) return false
        if (launchingGameState.value != null) return false
        if (quickMenuOpenState.value) return false
        if (mappingActionState.value != null) return false
        if (capturingGlobalButtonState.value != null) return false
        if (capturingGameButtonState.value != null) return false
        if (showButtonMappingState.value || showUserProfileState.value) return false
        return true
    }

    /** Keeps the active game's profile in step with in-game layout/swap hotkey changes. */
    private fun syncLayoutToActiveProfile(update: (GameProfile) -> GameProfile) {
        val game = activeGameState.value ?: return
        val updatedProfile = update(game.profile)
        if (updatedProfile == game.profile) return
        runCatching { profileRepo.saveUserOverride(updatedProfile) }
        activeGameState.value = game.copy(profile = updatedProfile)
    }

    private fun refreshSecondaryDisplay() {
        val dm = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val secondary = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull()
        dualScreenDisplayState.value = secondary
    }

    private fun attachSecondaryPresentation(entry: GameEntry) {
        detachSecondaryPresentation()
        val display = dualScreenDisplayState.value ?: return
        val s = appSettingsState.value
        if (!s.dualScreenAutoDetect || s.externalDisplayMode == ExternalDisplayMode.OFF) return
        val shader = profileRepo.loadActiveShaderSource(entry.profile)
        presentation = DualScreenPresentation(
            outerContext = this,
            display = display,
            session = sessionController,
            shaderSource = shader,
            mode = s.externalDisplayMode,
            integerScale = s.externalIntegerScale,
            textureFilter = entry.profile.textureFilter
        ).apply {
            setSwapped(entry.profile.screensSwapped)
            show()
        }
    }

    private fun detachSecondaryPresentation() {
        runCatching { presentation?.dismiss() }
        presentation = null
    }

    private fun startPointerLoopIfNeeded() {
        if (pointerTickJob?.isActive == true) return
        pointerTickJob = lifecycleScope.launch {
            while (activeGameState.value != null && !quickMenuOpenState.value) {
                val rx = rightStickX
                val ry = rightStickY
                val dz = appSettingsState.value.analogDeadzone.coerceIn(0.12f, 0.45f)
                if (kotlin.math.abs(rx) > dz || kotlin.math.abs(ry) > dz) {
                    val nx = (pointerNormXState.floatValue + rx * 0.028f).coerceIn(0f, 1f)
                    val ny = (pointerNormYState.floatValue + ry * 0.028f).coerceIn(0f, 1f)
                    pointerNormXState.floatValue = nx
                    pointerNormYState.floatValue = ny
                    pointerVisibleState.value = true
                    if (pointerPressedState.value) {
                        FlipNativeBridge.nativeTouchScreen((nx * 255f).toInt(), (ny * 191f).toInt())
                    }
                    schedulePointerHide()
                }
                delay(16)
            }
        }
    }

    private fun schedulePointerHide() {
        pointerHideJob?.cancel()
        pointerHideJob = lifecycleScope.launch {
            delay(3500)
            if (!pointerPressedState.value) {
                pointerVisibleState.value = false
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // 1. Hotkey capture
        val captureAction = mappingActionState.value
        if (captureAction != null) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    mappingActionState.value = null
                } else {
                    val cur = appSettingsState.value
                    val oldKey = cur.hotkeyFor(captureAction)
                    var updated = cur
                    HotkeyAction.entries.forEach { other ->
                        if (other != captureAction && cur.hotkeyFor(other) == event.keyCode) {
                            updated = updated.withHotkey(other, oldKey)
                        }
                    }
                    updated = updated.withHotkey(captureAction, event.keyCode)
                    updateSettings(updated)
                    mappingActionState.value = null
                }
            }
            return true
        }

        // 2. Global DS button capture (Settings → Button & Hotkey Mapping → Nintendo DS Buttons tab)
        val captureGlobal = capturingGlobalButtonState.value
        if (captureGlobal != null) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    capturingGlobalButtonState.value = null
                } else {
                    val cur = appSettingsState.value
                    val updatedJson = GamepadMapper.withOverride(cur.globalButtonOverrides, captureGlobal, event.keyCode)
                    updateSettings(cur.copy(globalButtonOverrides = updatedJson))
                    capturingGlobalButtonState.value = null
                    snackbarMessageState.value = "DS ${captureGlobal.label} mapped to ${keyCodeDisplayName(event.keyCode)}"
                }
            }
            return true
        }

        // 3. UI D-pad fallback: let Compose/keyboard preview handlers process the event
        // first; if nothing consumed it, move focus directly via the Compose FocusManager.
        if (isUiNavActive() && isNavDpadKey(event.keyCode)) {
            val consumed = super.dispatchKeyEvent(event)
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (event.repeatCount == 0 && !consumed) {
                    if (navAxisKey != 0) stopNav()
                    moveUiFocus(event.keyCode)
                    return true
                }
                return consumed || event.repeatCount > 0
            }
            return consumed || event.action == KeyEvent.ACTION_UP
        }

        // 4. Per-game DS button capture (In-Game Menu → Controls)
        val captureBtn = capturingGameButtonState.value
        if (captureBtn != null && activeGameState.value != null) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && event.keyCode != KeyEvent.KEYCODE_BACK) {
                val game = activeGameState.value ?: return true
                val updatedJson = GamepadMapper.withOverride(game.profile.buttonOverrides, captureBtn, event.keyCode)
                val updatedProfile = game.profile.copy(buttonOverrides = updatedJson)
                profileRepo.saveUserOverride(updatedProfile)
                activeGameState.value = game.copy(profile = updatedProfile)
                gamepadMapper.setProfileOverrides(updatedJson)
                capturingGameButtonState.value = null
                snackbarMessageState.value = "DS ${captureBtn.label} mapped to ${keyCodeDisplayName(event.keyCode)}"
            }
            return true
        }

        // 5. In-game gamepad & hotkeys
        if (activeGameState.value != null) {
            val sourceMask = event.device?.sources ?: 0
            if ((sourceMask and InputDevice.SOURCE_GAMEPAD) != 0 ||
                (sourceMask and InputDevice.SOURCE_JOYSTICK) != 0
            ) {
                gamepadActiveState.value = true
            }
            if (quickMenuOpenState.value) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
                    (event.keyCode == KeyEvent.KEYCODE_BUTTON_B || event.keyCode == KeyEvent.KEYCODE_BACK)
                ) {
                    stopNav()
                    if (showButtonMappingState.value || showUserProfileState.value ||
                        menuPageState.value == "GLOBAL_SETTINGS" || menuPageState.value == "GAME_SETTINGS"
                    ) {
                        onBackPressedDispatcher.onBackPressed()
                    } else if (menuPageState.value != "HOME") {
                        menuPageState.value = "HOME"
                    } else {
                        quickMenuOpenState.value = false
                        capturingGameButtonState.value = null
                        sessionController.setPaused(false)
                    }
                    return true
                }
            } else {
                // Virtual stylus tap via R3 when pointer is visible
                if (appSettingsState.value.rightStickMode == RightStickMode.TOUCH_POINTER &&
                    pointerVisibleState.value &&
                    event.keyCode == KeyEvent.KEYCODE_BUTTON_THUMBR &&
                    event.repeatCount == 0
                ) {
                    val down = event.action == KeyEvent.ACTION_DOWN
                    pointerPressedState.value = down
                    if (down) {
                        FlipNativeBridge.nativeTouchScreen(
                            (pointerNormXState.floatValue * 255f).toInt(),
                            (pointerNormYState.floatValue * 191f).toInt()
                        )
                    } else {
                        FlipNativeBridge.nativeReleaseScreen()
                        schedulePointerHide()
                    }
                    return true
                }

                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_DOWN) {
                    if (!appSettingsState.value.disableBackButton) {
                        sessionController.setFastForward(false)
                        menuPageState.value = "HOME"
                        quickMenuOpenState.value = true
                        sessionController.setPaused(true)
                    }
                    return true
                }

                if (event.repeatCount == 0) {
                    val isDown = event.action == KeyEvent.ACTION_DOWN
                    val running = activeGameState.value
                    val handled = gamepadMapper.handleKeyEvent(
                        keyCode = event.keyCode,
                        isDown = isDown,
                        settings = appSettingsState.value
                    ) { action, pressed ->
                        when (action) {
                            HotkeyAction.SWAP_SCREENS -> if (pressed && isLayoutHotkeyAllowed()) {
                                toggleSwapScreens()
                                syncLayoutToActiveProfile { it.copy(screensSwapped = screensSwappedState.value) }
                            }
                            HotkeyAction.CYCLE_LAYOUT -> if (pressed && isLayoutHotkeyAllowed()) cycleLayout()
                            HotkeyAction.FAST_FORWARD -> when (appSettingsState.value.fastForwardMode) {
                                FastForwardMode.HOLD -> sessionController.setFastForward(pressed)
                                FastForwardMode.TOGGLE -> if (pressed) sessionController.toggleFastForward()
                            }
                            HotkeyAction.MIC_BLOW -> FlipNativeBridge.nativeSetMicBlow(pressed)
                            HotkeyAction.QUICK_MENU -> if (pressed) {
                                sessionController.setFastForward(false)
                                menuPageState.value = "HOME"
                                quickMenuOpenState.value = true
                                sessionController.setPaused(true)
                            }
                            HotkeyAction.QUICK_SAVE -> if (pressed && running != null) {
                                val ok = saveStateToSlot(running, LibraryRepository.SLOT_QUICKSAVE)
                                snackbarMessageState.value = if (ok) "Quick Saved" else "Quick Save failed"
                            }
                            HotkeyAction.QUICK_LOAD -> if (pressed && running != null) {
                                val ok = loadStateFromSlot(running, LibraryRepository.SLOT_QUICKSAVE)
                                snackbarMessageState.value = if (ok) "Quick Loaded" else "No Quick Save found"
                            }
                            HotkeyAction.REWIND -> if (pressed) {
                                val ok = sessionController.rewindStep()
                                if (!ok) snackbarMessageState.value = "No rewind buffer available yet"
                            }
                            HotkeyAction.CLOSE_LID -> if (pressed) {
                                val next = !lidClosedState.value
                                lidClosedState.value = next
                                FlipNativeBridge.nativeSetLidClosed(next)
                            }
                            HotkeyAction.SCREENSHOT -> if (pressed) saveScreenshot()
                            HotkeyAction.TOGGLE_TOUCH -> if (pressed && running != null) {
                                val next = !running.profile.showTouchControls
                                val updatedProf = running.profile.copy(showTouchControls = next)
                                profileRepo.saveUserOverride(updatedProf)
                                activeGameState.value = running.copy(profile = updatedProf)
                            }
                        }
                    }
                    if (handled) {
                        if (isDown && (activeGameState.value?.profile?.vibrationEnabled ?: true) && appSettingsState.value.vibrationEnabled) {
                            runCatching {
                                window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                            }
                        }
                        return true
                    }
                }
            }
        } else if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            val onMainTabs = !showButtonMappingState.value &&
                profileTargetState.value == null &&
                launchingGameState.value == null &&
                !popupOpenState.value &&
                appSettingsState.value.setupVersion >= SettingsRepository.CURRENT_SETUP_VERSION
            when (event.keyCode) {
                KeyEvent.KEYCODE_BUTTON_L1 -> if (profilePickerActiveState.value && showUserProfileState.value) {
                    return super.dispatchKeyEvent(event)
                } else if (onMainTabs) {
                    stopNav()
                    if (showUserProfileState.value) {
                        showUserProfileState.value = false
                        activeSectionState.value = TopSection.SETTINGS
                    } else if (activeSectionState.value == TopSection.SETTINGS) {
                        activeSectionState.value = TopSection.LIBRARY
                    } else {
                        showUserProfileState.value = true
                    }
                    return true
                }
                KeyEvent.KEYCODE_BUTTON_R1 -> if (profilePickerActiveState.value && showUserProfileState.value) {
                    return super.dispatchKeyEvent(event)
                } else if (onMainTabs) {
                    stopNav()
                    if (showUserProfileState.value) {
                        showUserProfileState.value = false
                        activeSectionState.value = TopSection.LIBRARY
                    } else if (activeSectionState.value == TopSection.LIBRARY) {
                        activeSectionState.value = TopSection.SETTINGS
                    } else {
                        showUserProfileState.value = true
                    }
                    return true
                }
                KeyEvent.KEYCODE_BUTTON_B -> {
                    if (launchingGameState.value != null) return true
                    stopNav()
                    onBackPressedDispatcher.onBackPressed()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        val fromGamepad = (ev.source and (InputDevice.SOURCE_JOYSTICK or InputDevice.SOURCE_GAMEPAD)) != 0
        if (!fromGamepad) return super.dispatchGenericMotionEvent(ev)

        val hatX = ev.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = ev.getAxisValue(MotionEvent.AXIS_HAT_Y)
        val stickX = ev.getAxisValue(MotionEvent.AXIS_X)
        val stickY = ev.getAxisValue(MotionEvent.AXIS_Y)
        val x = if (kotlin.math.abs(hatX) > 0.2f) hatX else stickX
        val y = if (kotlin.math.abs(hatY) > 0.2f) hatY else stickY

        val rzX = ev.getAxisValue(MotionEvent.AXIS_Z)
        val rzY = ev.getAxisValue(MotionEvent.AXIS_RZ)
        val lTrig = maxOf(ev.getAxisValue(MotionEvent.AXIS_LTRIGGER), ev.getAxisValue(MotionEvent.AXIS_BRAKE))
        val rTrig = maxOf(ev.getAxisValue(MotionEvent.AXIS_RTRIGGER), ev.getAxisValue(MotionEvent.AXIS_GAS))

        if (activeGameState.value != null && !quickMenuOpenState.value) {
            val s = appSettingsState.value
            val dz = s.analogDeadzone
            when (s.rightStickMode) {
                RightStickMode.DPAD_MIRROR -> {
                    val useX = if (kotlin.math.abs(x) > dz) x else rzX
                    val useY = if (kotlin.math.abs(y) > dz) y else rzY
                    gamepadMapper.setGamepadAxisDpad(useX, useY, dz)
                }
                RightStickMode.TOUCH_POINTER -> {
                    gamepadMapper.setGamepadAxisDpad(x, y, dz)
                    rightStickX = rzX
                    rightStickY = rzY
                    if (kotlin.math.abs(rzX) > dz || kotlin.math.abs(rzY) > dz) {
                        startPointerLoopIfNeeded()
                    }
                }
                RightStickMode.OFF -> {
                    gamepadMapper.setGamepadAxisDpad(x, y, dz)
                }
            }
            gamepadMapper.setAnalogTriggers(lTrig, rTrig, s.analogTriggersAsLR)
            return true
        }

        if (isUiNavActive()) {
            val handled = handleUiStick(x, y)
            if (handled || fromGamepad) return true
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    private fun isNavDpadKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_DPAD_UP ||
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT

    private fun isUiNavActive(): Boolean {
        if (mappingActionState.value != null) return false
        if (capturingGlobalButtonState.value != null) return false
        if (capturingGameButtonState.value != null) return false
        return if (activeGameState.value != null) quickMenuOpenState.value else launchingGameState.value == null
    }

    private fun stickKeyFor(x: Float, y: Float): Int {
        val absX = kotlin.math.abs(x)
        val absY = kotlin.math.abs(y)
        return if (absX >= absY) {
            if (x > 0f) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        } else {
            if (y > 0f) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP
        }
    }

    private fun handleUiStick(x: Float, y: Float): Boolean {
        val mag = kotlin.math.hypot(x.toDouble(), y.toDouble()).toFloat()
        if (navKeyHeld && navStickDirection == 0) return true
        if (navStickDirection == 0) {
            if (mag < NAV_STICK_ARM_THRESHOLD) {
                navStickArmFrames = 0
                return true
            }
            navStickArmFrames++
            if (navStickArmFrames < NAV_STICK_ARM_FRAMES) return true
            if (navKeyCode != 0) return true
            val key = stickKeyFor(x, y)
            navStickDirection = key
            navAxisKey = key
            beginNav(key)
            return true
        }
        if (mag < NAV_STICK_RELEASE_THRESHOLD) {
            val prev = navStickDirection
            navStickDirection = 0
            navStickArmFrames = 0
            if (navAxisKey == prev) {
                navAxisKey = 0
                if (!navKeyHeld) stopNav()
            }
            return true
        }
        return true
    }

    private fun moveUiFocus(keyCode: Int): Boolean {
        val mover = uiFocusMover ?: return false
        return runCatching { mover(keyCode) }.getOrDefault(false)
    }

    private fun sendNavKeyEvent(action: Int, keyCode: Int, repeatCount: Int) {
        val now = SystemClock.uptimeMillis()
        super.dispatchKeyEvent(KeyEvent(now, now, action, keyCode, repeatCount))
    }

    private fun beginNav(keyCode: Int) {
        navHandler.removeCallbacks(navRepeatTask)
        navKeyCode = keyCode
        moveUiFocus(keyCode)
        val initialDelay = if (navAxisKey != 0) NAV_STICK_ARM_MS else NAV_INITIAL_DELAY_MS
        navHandler.postDelayed(navRepeatTask, initialDelay)
    }

    private fun stopNav() {
        navHandler.removeCallbacks(navRepeatTask)
        navKeyCode = 0
        navKeyHeld = false
        navAxisKey = 0
        navStickDirection = 0
        navStickArmFrames = 0
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveFullscreen() else stopNav()
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onPause() {
        stopNav()
        micInputEngine.stop()
        val running = activeGameState.value
        if (running != null && sessionController.isRunning()) {
            if (appSettingsState.value.autosaveInterval != AutosaveInterval.OFF && running.profile.autoSaveOnExit) {
                runCatching { saveStateToSlot(running, LibraryRepository.SLOT_AUTOSAVE) }
            }
            libraryRepo.syncSaveToUserFolder(running, appSettingsState.value.savesFolderUri)
        }
        super.onPause()
    }

    override fun onDestroy() {
        val dm = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        dm.unregisterDisplayListener(displayListener)
        runCatching { inputManager.unregisterInputDeviceListener(inputDeviceListener) }
        stopNav()
        stopActiveGame()
        super.onDestroy()
    }
}

@Composable
private fun TopNavPill(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bg by animateColorAsState(if (selected) c.primary else c.surface, tween(190), label = "navPillBg")
    val fg by animateColorAsState(if (selected) c.onPrimary else c.textMuted, tween(190), label = "navPillFg")
    val pressScale by animateFloatAsState(
        if (pressed) 0.96f else 1f,
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label = "navPillScale"
    )
    Row(
        modifier = modifier
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .flipFocusOutline(focused = focused, cornerRadius = 10.dp, unfocusedColor = if (selected) c.primary else c.border)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerConfirm { onClick() }
            .focusable(interactionSource = interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(15.dp))
        Text(label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

private fun hasGamepadDevice(inputManager: InputManager): Boolean {
    return inputManager.inputDeviceIds.any { id ->
        val device = inputManager.getInputDevice(id) ?: return@any false
        !device.isVirtual && (
            (device.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                (device.sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
            )
    }
}
