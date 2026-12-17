package com.flipnative.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.border
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material.icons.filled.Person
import androidx.compose.ui.unit.dp
import com.flipnative.app.ui.components.flipControllerClick
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import com.flipnative.app.data.*
import com.flipnative.app.engine.*
import com.flipnative.app.model.*
import com.flipnative.app.ui.components.DsCartridgeCover
import com.flipnative.app.ui.components.ErrorLogDialog
import com.flipnative.app.ui.components.ErrorPrompt
import com.flipnative.app.ui.components.SystemStatusReadout
import com.flipnative.app.ui.components.UpdateSheet
import com.flipnative.app.ui.components.flipControllerConfirm
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.screens.*
import com.flipnative.app.ui.theme.*
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class TopSection { LIBRARY, SETTINGS }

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

    private var activeSectionState = mutableStateOf(TopSection.LIBRARY)
    private var launchingGameState = mutableStateOf<GameEntry?>(null)
    private var launchingStageState = mutableStateOf("")
    private var activeGameState = mutableStateOf<GameEntry?>(null)
    private var profileTargetState = mutableStateOf<GameEntry?>(null)

    private var availableUpdateState = mutableStateOf<ReleaseInfo?>(null)
    private var showUpdaterSheetState = mutableStateOf(false)
    private var promptedUpdateTag: String? = null
    private var errorPromptState = mutableStateOf<ErrorPrompt?>(null)

    private var showBuildLibraryState = mutableStateOf(false)
    private var showUserProfileState = mutableStateOf(false)
    private var menuPageState = mutableStateOf("HOME")
    private var capturingGameButtonState = mutableStateOf<DsButton?>(null)
    private val micInputEngine = MicInputEngine()
    private var pendingStateExport = false
    private var pendingStateImport = false
    private var showButtonMappingState = mutableStateOf(false)
    private var mappingActionState = mutableStateOf<HotkeyAction?>(null)
    private var gamepadConnectedState = mutableStateOf(false)
    private var gamepadActiveState = mutableStateOf(false)
    // Creamy controller UI navigation engine (D-pad keys + analog hat/stick with controlled repeat)
    private val navHandler = Handler(Looper.getMainLooper())
    private var navKeyCode = 0
    private var navKeyHeld = false
    private var navAxisKey = 0
    private val NAV_INITIAL_DELAY_MS = 440L
    private val NAV_REPEAT_MS = 160L
    private val NAV_STICK_ARM_MS = 340L
    private val NAV_STICK_REPEAT_MS = 130L
    private val NAV_STICK_ARM_THRESHOLD = 0.55f
    private val NAV_STICK_RELEASE_THRESHOLD = 0.42f
    private val NAV_STICK_ARM_FRAMES = 2
    private var navStickArmFrames = 0
    private var navStickDirection = 0
    private var lastRawNavAt = 0L
    private var lastStickMotionAt = 0L
    private var profilePickerActiveState = mutableStateOf(false)
    private var popupOpenState = mutableStateOf(false)
    private val navRepeatTask = object : Runnable {
        override fun run() {
            if (navKeyCode == 0 || !isUiNavActive() || (!navKeyHeld && navAxisKey == 0)) { stopNav(); return }
            // Pulse UP+DOWN with repeatCount 0 so every repeat is one clean discrete step.
            sendNavKeyEvent(KeyEvent.ACTION_UP, navKeyCode, 0)
            sendNavKeyEvent(KeyEvent.ACTION_DOWN, navKeyCode, 0)
            val interval = when {
                navAxisKey != 0 -> if (activeGameState.value != null) 190L else NAV_STICK_REPEAT_MS
                activeGameState.value != null -> 190L
                else -> NAV_REPEAT_MS
            }
            navHandler.postDelayed(this, interval)
        }
    }

    private var screensSwappedState = mutableStateOf(false)
    private var layoutModeState = mutableStateOf(ScreenLayoutMode.STACKED)
    private var quickMenuOpenState = mutableStateOf(false)
    private var snackbarMessageState = mutableStateOf<String?>(null)
    private var showExitPromptState = mutableStateOf(false)
    private var lastBackPressMs = 0L

    private var presentation: DualScreenPresentation? = null
    private val autoBuildJobs = mutableMapOf<String, kotlinx.coroutines.Job>()

    private enum class FolderPickTarget { ROMS, BUILDS, SAVES, UNIFIED, DSI }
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
            val cur = appSettingsState.value
            val updated = when (pendingFolderTarget) {
                FolderPickTarget.ROMS -> cur.copy(
                    romFolderUri = uri.toString(),
                    romFolderDisplayName = displayName
                )
                FolderPickTarget.BUILDS -> cur.copy(
                    buildsFolderUri = uri.toString(),
                    buildsFolderDisplayName = displayName
                )
                FolderPickTarget.SAVES -> cur.copy(
                    savesFolderUri = uri.toString(),
                    savesFolderDisplayName = displayName
                )
                FolderPickTarget.UNIFIED -> cur.copy(
                    sameFolderForBuildsAndSaves = true,
                    buildsFolderUri = uri.toString(),
                    buildsFolderDisplayName = displayName,
                    savesFolderUri = uri.toString(),
                    savesFolderDisplayName = displayName
                )
                FolderPickTarget.DSI -> {
                    var bios9 = cur.dsiBios9Path
                    var bios7 = cur.dsiBios7Path
                    var firmware = cur.dsiFirmwarePath
                    var nand = cur.dsiNandPath
                    runCatching {
                        DocumentFile.fromTreeUri(this@MainActivity, uri)?.listFiles()?.forEach { f ->
                            val n = f.name?.lowercase() ?: return@forEach
                            if (!f.isFile) return@forEach
                            when {
                                n.contains("bios9") -> bios9 = f.uri.toString()
                                n.contains("bios7") -> bios7 = f.uri.toString()
                                n.contains("firmware") -> firmware = f.uri.toString()
                                n.contains("nand") -> nand = f.uri.toString()
                            }
                        }
                    }
                    cur.copy(
                        dsiFolderUri = uri.toString(),
                        dsiFolderDisplayName = displayName,
                        dsiBios9Path = bios9,
                        dsiBios7Path = bios7,
                        dsiFirmwarePath = firmware,
                        dsiNandPath = nand
                    )
                }
            }
            appSettingsState.value = updated
            settingsRepo.save(updated)
            LogManager.i("App", "Selected ${pendingFolderTarget.name} folder: $displayName")
            if (pendingFolderTarget == FolderPickTarget.ROMS) rescanLibrary()
        }
    }

    private val avatarPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                val saved = withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        val dest = java.io.File(filesDir, BackupManager.AVATAR_FILE)
                        contentResolver.openInputStream(uri)?.use { input ->
                            dest.outputStream().use { out -> input.copyTo(out) }
                        }
                        dest.absolutePath
                    }.getOrNull()
                }
                if (saved != null) {
                    val updated = appSettingsState.value.copy(userAvatarPath = saved)
                    appSettingsState.value = updated
                    settingsRepo.save(updated)
                    snackbarMessageState.value = "Profile picture updated"
                }
            }
        }
    }

    private val backupExportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                val ok = withContext(kotlinx.coroutines.Dispatchers.IO) {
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
                val result = withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        contentResolver.openInputStream(uri)?.use { input ->
                            BackupManager.importUser(this@MainActivity, input, profileRepo, libraryRepo)
                        } ?: error("Could not open backup")
                    }.getOrNull()
                }
                if (result != null) {
                    val cur = appSettingsState.value
                    val avatar = java.io.File(filesDir, BackupManager.AVATAR_FILE)
                    val updated = cur.copy(
                        playerName = result.playerName ?: cur.playerName,
                        userAvatarPath = if (result.hasAvatar) avatar.absolutePath else cur.userAvatarPath
                    )
                    appSettingsState.value = updated
                    settingsRepo.save(updated)
                    rescanLibrary()
                    snackbarMessageState.value = "Imported ${result.playerName ?: "user"} • ${result.savesRestored} saves, ${result.statesRestored} states, ${result.profilesRestored} game configs"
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
                val count = withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        contentResolver.openOutputStream(uri)?.use { out ->
                            BackupManager.exportGameStates(libraryRepo, game.buildFolderName, out)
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
                val count = withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        contentResolver.openInputStream(uri)?.use { input ->
                            BackupManager.importGameStates(libraryRepo, game.buildFolderName, input)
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
                val text = withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    }.getOrNull()
                }
                if (!text.isNullOrBlank()) {
                    val updated = game.profile.copy(cheatText = text, cheatsEnabled = true)
                    profileRepo.saveUserOverride(updated)
                    activeGameState.value = activeGameState.value?.copy(profile = updated)
                    sessionController.setCheats(text, true)
                    snackbarMessageState.value = "Imported cheat file for ${game.cleanTitle}"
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
        buildManager = BuildManager(this, libraryRepo) { appSettingsState.value }

        appSettingsState.value = settingsRepo.load()
        LogManager.i("App", "Flip Native v${BuildConfig.VERSION_NAME} initialized")

        val dm = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        dm.registerDisplayListener(displayListener, null)
        inputManager.registerInputDeviceListener(inputDeviceListener, Handler(Looper.getMainLooper()))
        refreshSecondaryDisplay()
        refreshGamepadState()
        rescanLibrary()

        lifecycleScope.launch {
            UpdateManager.checkForUpdate().onSuccess { rel ->
                availableUpdateState.value = rel
                // Auto-prompt the user once per detected release instead of showing an UPDATE badge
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
                    mappingActionState.value != null -> mappingActionState.value = null
                    showBuildLibraryState.value -> showBuildLibraryState.value = false
                    showUserProfileState.value -> showUserProfileState.value = false
                    showButtonMappingState.value -> {
                        mappingActionState.value = null
                        showButtonMappingState.value = false
                    }
                    activeGameState.value != null -> {
                        if (capturingGameButtonState.value != null) {
                            capturingGameButtonState.value = null
                        } else if (quickMenuOpenState.value && menuPageState.value != "HOME") {
                            menuPageState.value = "HOME"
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
                themePreset = com.flipnative.app.ui.theme.ThemePreset.fromId(settings.themePreset),
                highContrastBorders = settings.highContrastBorders,
                reduceMotion = settings.reduceMotion,
                oledBlack = settings.oledBlack
            ) {
                val c = FlipColors.current
                val snackbarHostState = remember { SnackbarHostState() }
                val pendingMsg by snackbarMessageState

                // Push the experimental static-core preference to the native layer on load and
                // on every change. FlipNativeBridge's init loads libflipnative before the call;
                // runCatching keeps older native builds (without the symbol) from crashing.
                LaunchedEffect(settings.staticCoreExperimental) {
                    runCatching {
                        FlipNativeBridge.nativeSetStaticAotEnabled(settings.staticCoreExperimental)
                    }.onFailure { t ->
                        LogManager.w("App", "Static core preference not applied: ${t.javaClass.simpleName}: ${t.message}")
                    }
                }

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
                val dualActive = dualDisplay != null && settings.dualScreenAutoDetect
                val libraryTabFocus = remember { FocusRequester() }
                val settingsTabFocus = remember { FocusRequester() }
                val currentSection = activeSectionState.value

                // Whenever the visible tab changes (or we return from a subpage), move focus to the
                // active tab pill so the swirl outline follows the tab the user switched to.
                LaunchedEffect(
                    currentSection,
                    settings.setupVersion >= SettingsRepository.CURRENT_SETUP_VERSION,
                    launchingGame?.id,
                    activeGame?.id,
                    profileTarget?.id,
                    showBuildLibraryState.value,
                    showButtonMappingState.value,
                    showUserProfileState.value
                ) {
                    val showMainTabs = settings.setupVersion >= SettingsRepository.CURRENT_SETUP_VERSION &&
                        launchingGame == null &&
                        activeGame == null &&
                        profileTarget == null &&
                        !showBuildLibraryState.value &&
                        !showButtonMappingState.value &&
                        !showUserProfileState.value
                    if (showMainTabs) {
                        delay(90)
                        runCatching {
                            if (currentSection == TopSection.LIBRARY) {
                                libraryTabFocus.requestFocus()
                            } else {
                                settingsTabFocus.requestFocus()
                            }
                        }
                    }
                }

                if (settings.setupVersion < SettingsRepository.CURRENT_SETUP_VERSION) {
                    SetupScreen(
                        settings = settings,
                        onUpdateSettings = { updated ->
                            appSettingsState.value = updated
                            settingsRepo.save(updated)
                        },
                        onPickRomFolder = { launchFolderPicker(FolderPickTarget.ROMS) },
                        onPickBuildsFolder = { launchFolderPicker(FolderPickTarget.BUILDS) },
                        onPickSavesFolder = { launchFolderPicker(FolderPickTarget.SAVES) },
                        onPickUnifiedFolder = { launchFolderPicker(FolderPickTarget.UNIFIED) },
                        onFinishSetup = {
                            val done = appSettingsState.value.copy(
                                setupVersion = SettingsRepository.CURRENT_SETUP_VERSION
                            )
                            appSettingsState.value = done
                            settingsRepo.save(done)
                        }
                    )
                } else if (launchingGame != null) {
                    GameLaunchOverlay(game = launchingGame!!, stage = launchingStageState.value)
                } else if (activeGame != null) {
                    PlayScreen(
                        game = activeGame!!,
                        session = sessionController,
                        gamepadMapper = gamepadMapper,
                        gamepadConnected = gamepadConnectedState.value || gamepadActiveState.value,
                        settings = settings,
                        onSetStaticCoreExperimental = { enabled ->
                            val updated = appSettingsState.value.copy(staticCoreExperimental = enabled)
                            appSettingsState.value = updated
                            settingsRepo.save(updated)
                            runCatching {
                                FlipNativeBridge.nativeSetStaticAotEnabled(enabled)
                            }.onFailure { t ->
                                LogManager.w("App", "Static core preference not applied: ${t.javaClass.simpleName}: ${t.message}")
                            }
                            LogManager.i("StaticAot", "Static Core (Experimental) set ${if (enabled) "ON" else "OFF"} by user")
                        },
                        shaderProfiles = profileRepo.getShaderProfiles(),
                        resolveShaderSource = { prof -> profileRepo.loadActiveShaderSource(prof) },
                        dualScreenActive = dualActive,
                        screensSwapped = screensSwappedState.value,
                        layoutMode = layoutModeState.value,
                        menuOpen = quickMenuOpenState.value,
                        menuPageId = menuPageState.value,
                        onMenuPageChange = { menuPageState.value = it },
                        onSwapScreens = { toggleSwapScreens() },
                        onSelectLayout = { layoutModeState.value = it },
                        onUpdateGameProfile = { updatedProf ->
                            profileRepo.saveUserOverride(updatedProf)
                            activeGameState.value = activeGameState.value?.copy(profile = updatedProf)
                            gamepadMapper.setProfileOverrides(updatedProf.buttonOverrides)
                            sessionController.setCheats(updatedProf.cheatText, updatedProf.cheatsEnabled)
                            applyMicRuntime(updatedProf.micSource)
                        },
                        onShaderUpdated = { glsl -> presentation?.updateShader(glsl) },
                        onToggleMenu = { quickMenuOpenState.value = it; if (!it) { menuPageState.value = "HOME"; capturingGameButtonState.value = null } },
                        onSaveState = { slot ->
                            val game = activeGameState.value ?: activeGame!!
                            val path = libraryRepo.getStatePathForGame(game, slot)
                            val ok = FlipNativeBridge.nativeSaveState(path)
                            if (ok) saveSlotThumbnail(game, slot)
                            ok
                        },
                        onLoadState = { slot ->
                            FlipNativeBridge.nativeLoadState(libraryRepo.getStatePathForGame(activeGame!!, slot))
                        },
                        hasSaveState = { slot -> libraryRepo.hasStateForGame(activeGame!!, slot) },
                        stateThumbPath = { slot -> libraryRepo.getStateThumbPathForGame(activeGame!!, slot) },
                        stateSavedAt = { slot -> libraryRepo.stateSavedAt(activeGame!!, slot) },
                        onScreenshot = { saveScreenshot() },
                        onExportStates = { stateExportLauncher.launch("${activeGame!!.buildFolderName}-States.zip") },
                        onImportStates = { stateImportLauncher.launch(arrayOf("application/zip", "*/*")) },
                        onImportCheatFile = { cheatFilePicker.launch(arrayOf("text/*", "*/*")) },
                        capturingButton = capturingGameButtonState.value,
                        onBeginButtonCapture = { btn -> capturingGameButtonState.value = btn },
                        onCancelButtonCapture = { capturingGameButtonState.value = null },
                        onShareLogs = { LogManager.shareLogs(this@MainActivity) },
                        onShareBenchmark = { text -> LogManager.shareText(this@MainActivity, "Flip Native Benchmark", text) },
                        onExitGame = { stopActiveGame() }
                    )
                } else if (showUserProfileState.value) {
                    UserProfileScreen(
                        settings = settings,
                        onUpdateSettings = { updated ->
                            appSettingsState.value = updated
                            settingsRepo.save(updated)
                        },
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
                            snackbarMessageState.value = "Saved config for ${updatedProfile.cleanTitle}"
                        },
                        onReset = {
                            profileRepo.resetUserOverride(profileTarget!!.gameCode)
                            profileTargetState.value = null
                            rescanLibrary()
                            snackbarMessageState.value = "Reset to default profile"
                        },
                        onBack = { profileTargetState.value = null }
                    )
                } else if (showBuildLibraryState.value) {
                    BuildLibraryScreen(
                        games = gamesState.value,
                        buildManager = buildManager,
                        onBack = { showBuildLibraryState.value = false },
                        onBuildChanged = { rescanLibrary() },
                        onReportError = { title, msg -> errorPromptState.value = ErrorPrompt(title, msg) }
                    )
                } else if (showButtonMappingState.value) {
                    ControllerMappingScreen(
                        settings = settings,
                        captureAction = mappingActionState.value,
                        gamepadConnected = gamepadConnectedState.value,
                        onUpdateSettings = { updated ->
                            appSettingsState.value = updated
                            settingsRepo.save(updated)
                        },
                        onBeginCapture = { mappingActionState.value = it },
                        onCancelCapture = { mappingActionState.value = null },
                        onBack = {
                            mappingActionState.value = null
                            showButtonMappingState.value = false
                        }
                    )
                } else {
                    val activeSection by activeSectionState
                    Scaffold(
                        containerColor = c.bg,
                        topBar = {
                            // Ultra-Compact Sleek Top Bar (Library & Settings on left; Clean Time, Battery %, Refresh on right)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(c.bg)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Left: Compact Library & Settings Nav Pills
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

                                // Right: built-in time & battery %, then the profile avatar square on the far right
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    SystemStatusReadout()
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
                                        buildManager = buildManager,
                                        onPickRomFolder = { launchFolderPicker(FolderPickTarget.ROMS) },
                                        onRescan = { rescanLibrary() },
                                        onBuildChanged = { rescanLibrary() },
                                        onPlayGame = { launchGame(it) },
                                        onOpenProfile = { profileTargetState.value = it },
                                        onReportError = { title, msg ->
                                            errorPromptState.value = ErrorPrompt(title, msg)
                                        },
                                        onDeleteSelected = { chosen, delBuilds, delNds, delSaves ->
                                            lifecycleScope.launch {
                                                val summary = withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                    var builds = 0; var nds = 0; var saves = 0
                                                    for (g in chosen) {
                                                        if (delBuilds && g.isBuilt) {
                                                            val copy = if (g.buildDirPath.isNullOrBlank() && g.buildDirUri.isNullOrBlank()) {
                                                                val internal = libraryRepo.findExistingBuild(g.gameCode, g.cleanTitle)
                                                                g.copy(buildDirPath = internal?.absolutePath)
                                                            } else g
                                                            if (buildManager.deleteBuild(copy)) builds++
                                                        }
                                                        if (delNds && !g.sourceUri.isNullOrBlank()) {
                                                            val ok = runCatching {
                                                                DocumentFile.fromSingleUri(this@MainActivity, Uri.parse(g.sourceUri))?.delete() == true
                                                            }.getOrDefault(false)
                                                            if (ok) nds++
                                                        }
                                                        if (delSaves) {
                                                            if (libraryRepo.deleteSavesForGame(g) || libraryRepo.hasStateForGame(g, 1)) saves++
                                                        }
                                                        libraryRepo.directCacheDir.listFiles()?.forEach { f ->
                                                            if (f.name.startsWith(g.gameCode)) f.delete()
                                                        }
                                                    }
                                                    Triple(builds, nds, saves)
                                                }
                                                snackbarMessageState.value = "Deleted ${summary.first} build(s), ${summary.second} .nds file(s)"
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
                                                libraryRepo.directCacheDir.listFiles()?.forEach { f -> if (f.name.startsWith(g.gameCode)) f.delete() }
                                                snackbarMessageState.value = if (ok) "Deleted original .nds for ${g.cleanTitle}" else "Could not delete original .nds"
                                                rescanLibrary()
                                            }
                                        },
                                        onUpdateGameProfile = { g, prof ->
                                            profileRepo.saveUserOverride(prof)
                                            // Update in place: a full rescan would flash the library grid behind the popup
                                            gamesState.value = gamesState.value.map { item ->
                                                if (item.id == g.id || item.gameCode.equals(g.gameCode, ignoreCase = true)) item.copy(profile = prof) else item
                                            }
                                        },
                                        onPopupActiveChanged = { popupOpenState.value = it },
                                        gameStorageInfo = { g -> libraryRepo.saveSizesForGame(g) }
                                    )
                                    TopSection.SETTINGS -> SettingsScreen(
                                        settings = settings,
                                        dualScreenDetected = dualDisplay != null,
                                        onUpdateSettings = { updated ->
                                            appSettingsState.value = updated
                                            settingsRepo.save(updated)
                                        },
                                        onPickRomFolder = { launchFolderPicker(FolderPickTarget.ROMS) },
                                        onPickBuildsFolder = { launchFolderPicker(FolderPickTarget.BUILDS) },
                                        onPickSavesFolder = { launchFolderPicker(FolderPickTarget.SAVES) },
                                        onPickUnifiedFolder = { launchFolderPicker(FolderPickTarget.UNIFIED) },
                                        onPickDsiFolder = { launchFolderPicker(FolderPickTarget.DSI) },
                                        onOpenSetupWizard = {
                                            val reset = appSettingsState.value.copy(setupVersion = 0)
                                            appSettingsState.value = reset
                                            settingsRepo.save(reset)
                                        },
                                        onOpenBuildLibrary = { showBuildLibraryState.value = true },
                                        onOpenButtonMapping = { showButtonMappingState.value = true },
                                        onOpenUserProfile = { showUserProfileState.value = true },
                                        onCheckForUpdates = { checkForUpdatesManual() }
                                    )
                                }
                            }
                        }
                    }

                }

                // Auto-prompting updater (appears whenever a newer release is detected)
                if (showUpdaterSheetState.value) {
                    UpdateSheet(
                        initialRelease = availableUpdateState.value,
                        onDismiss = { showUpdaterSheetState.value = false }
                    )
                }

                // App-wide themed snackbar (visible on every screen, including sub-screens)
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

                // Clean Floating Double-B Exit Toast Pill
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

                // Contextual Error / Crash Log Prompt — ONLY appears if something goes wrong!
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
            val s = appSettingsState.value
            val buildsUri = s.buildsFolderUri ?: if (s.sameFolderForBuildsAndSaves) s.savesFolderUri else null
            gamesState.value = libraryRepo.scanLibrary(s.romFolderUri, buildsUri)
            scanningState.value = false
        }
    }

    private fun launchGame(entry: GameEntry) {
        stopNav()
        if (!entry.isSupported) return
        lifecycleScope.launch {
            val freshProfile = profileRepo.getProfileForGame(entry.gameCode, entry.cleanTitle, entry.system.contains("DSi"))
            var freshEntry = entry.copy(profile = freshProfile)

            // Respect the game's launch preference: Direct ROM skips any native build when the
            // original .nds is still available; otherwise always boot the compiled build payload.
            val wantDirect = appSettingsState.value.alwaysDirectLaunch || freshProfile.directLaunchFromRom
            if (wantDirect && !freshEntry.sourceUri.isNullOrBlank()) {
                freshEntry = freshEntry.copy(
                    id = "direct:${freshEntry.gameCode}",
                    romPath = null,
                    buildDirPath = null,
                    buildDirUri = null,
                    buildPayloadUri = null,
                    isBuilt = false
                )
            } else {
                val existingBuildDir = if (freshEntry.isBuilt && !freshEntry.buildDirPath.isNullOrBlank()) {
                    File(freshEntry.buildDirPath!!)
                } else {
                    libraryRepo.findExistingBuild(freshEntry.gameCode, freshEntry.cleanTitle)
                }
                if (existingBuildDir != null && File(existingBuildDir, "game.fnrom").isFile) {
                    val bootPath = libraryRepo.ndsBootPathForBuild(existingBuildDir)
                        ?: File(existingBuildDir, "game.fnrom").absolutePath
                    freshEntry = freshEntry.copy(
                        romPath = bootPath,
                        buildDirPath = existingBuildDir.absolutePath,
                        buildFolderName = existingBuildDir.name,
                        isBuilt = true
                    )
                }
            }

            // Remember this game for the Library "Jump Back In" shelf
            run {
                val cur = appSettingsState.value
                val recent = (listOf(freshEntry.gameCode) + cur.recentGames.filterNot { it.equals(freshEntry.gameCode, ignoreCase = true) }).take(8)
                if (recent != cur.recentGames) {
                    val updated = cur.copy(recentGames = recent)
                    appSettingsState.value = updated
                    settingsRepo.save(updated)
                }
            }
            launchingGameState.value = freshEntry
            launchingStageState.value = "Applying profile & pre-warming shaders..."
            profileRepo.loadActiveShaderSource(freshProfile)

            val bootFromBuild = freshEntry.isBuilt && !wantDirect
            LogManager.i(
                "Session",
                "Boot source: " + (if (bootFromBuild) "Flip Native build package (game.fnrom)" else "Direct ROM (.nds)") +
                    " • ${freshEntry.cleanTitle} • buildFolder=${freshEntry.buildFolderName}" +
                    " • payload=" + (if (!freshEntry.buildPayloadUri.isNullOrBlank()) "SAF" else freshEntry.romPath ?: "none")
            )

            launchingStageState.value = "Booting ARM64 native core..."
            val savePath = libraryRepo.getSavePathForGame(freshEntry)
            var ok = false
            val safPayloadUri = freshEntry.buildPayloadUri
            if (!safPayloadUri.isNullOrBlank()) {
                // Native build lives in the user's chosen Builds folder: open game.fnrom there
                // and stream it straight to the core (no app-storage copy is created).
                var pfd: ParcelFileDescriptor? = null
                var aotPfd: ParcelFileDescriptor? = null
                var aotFd = -1
                var aotSize = 0L
                try {
                    pfd = contentResolver.openFileDescriptor(Uri.parse(safPayloadUri), "r")
                    if (pfd == null) {
                        launchingGameState.value = null
                        errorPromptState.value = ErrorPrompt(
                            "Launch Failed",
                            "Could not open ${freshEntry.cleanTitle} in your Builds folder. Check folder access in Settings."
                        )
                        return@launch
                    }
                    // Sibling aot_index.bin from the same Builds folder (optional — never fail launch if missing).
                    try {
                        val buildDirUriStr = freshEntry.buildDirUri
                        if (buildDirUriStr.isNullOrBlank()) {
                            LogManager.i("Session", "AOT index for ${freshEntry.cleanTitle}: missing (no build folder uri)")
                        } else {
                            val buildDirDoc = DocumentFile.fromTreeUri(this@MainActivity, Uri.parse(buildDirUriStr))
                            val aotDoc = buildDirDoc?.findFile("aot_index.bin")
                            if (aotDoc == null || !aotDoc.isFile) {
                                LogManager.i("Session", "AOT index for ${freshEntry.cleanTitle}: missing (no aot_index.bin in build folder)")
                            } else {
                                val opened = contentResolver.openFileDescriptor(aotDoc.uri, "r")
                                if (opened == null) {
                                    LogManager.i("Session", "AOT index for ${freshEntry.cleanTitle}: missing (could not open aot_index.bin)")
                                } else {
                                    val stat = runCatching { opened.statSize }.getOrDefault(0L)
                                    aotPfd = opened
                                    aotFd = opened.fd
                                    aotSize = if (stat > 0L) stat else 0L
                                    LogManager.i("Session", "AOT index for ${freshEntry.cleanTitle}: opened (fd=$aotFd, size=$aotSize)")
                                }
                            }
                        }
                    } catch (t: Throwable) {
                        aotFd = -1
                        aotSize = 0L
                        LogManager.i("Session", "AOT index for ${freshEntry.cleanTitle}: missing (${t.javaClass.simpleName}: ${t.message})")
                    }
                    val size = pfd.statSize.takeIf { it > 0L } ?: freshEntry.sizeBytes
                    launchingStageState.value = "Booting build from ${freshEntry.buildFolderName}/..."
                    ok = sessionController.start(
                        entry = freshEntry,
                        romPath = null,
                        romFd = pfd.fd,
                        romSize = size,
                        aotFd = aotFd,
                        aotSize = aotSize,
                        savePath = savePath,
                        dataDir = filesDir.absolutePath,
                        playerName = appSettingsState.value.playerName
                    )
                } catch (t: Throwable) {
                    LogManager.e("App", "Failed launching SAF build for ${freshEntry.cleanTitle}", t)
                } finally {
                    runCatching { aotPfd?.close() }
                    runCatching { pfd?.close() }
                }
            } else {
                val romPath = libraryRepo.ensureDirectPlayPath(freshEntry)
                if (romPath == null) {
                    launchingGameState.value = null
                    errorPromptState.value = ErrorPrompt(
                        "Launch Failed",
                        "Could not read ${freshEntry.cleanTitle}. Share logs if this persists."
                    )
                    return@launch
                }
                ok = sessionController.start(
                    entry = freshEntry,
                    romPath = romPath,
                    savePath = savePath,
                    dataDir = filesDir.absolutePath,
                    playerName = appSettingsState.value.playerName
                )
            }
            if (!ok) {
                launchingGameState.value = null
                errorPromptState.value = ErrorPrompt(
                    "Game Failed to Boot",
                    "${freshEntry.cleanTitle} failed to start on the native core. You can share the diagnostic logs to help fix it."
                )
                return@launch
            }
            LogManager.i("Session", "Boot confirmed: " + (if (bootFromBuild) "native build package" else "direct ROM") + " for ${freshEntry.cleanTitle}")
            gamepadMapper.setProfileOverrides(freshEntry.profile.buttonOverrides)
            sessionController.setCheats(freshEntry.profile.cheatText, freshEntry.profile.cheatsEnabled)
            applyMicRuntime(freshEntry.profile.micSource)
            delay(160)
            gamepadActiveState.value = false
            refreshGamepadState()
            screensSwappedState.value = freshProfile.screensSwapped
            layoutModeState.value = freshProfile.defaultLayout
            quickMenuOpenState.value = false
            menuPageState.value = "HOME"
            capturingGameButtonState.value = null
            launchingGameState.value = null
            activeGameState.value = freshEntry
            attachSecondaryPresentation(freshEntry)

            // Direct Play still builds a native package automatically (into the user's chosen
            // Builds folder when one is selected) so later launches boot from the compiled build.
            if (freshEntry.isSupported && !freshEntry.isBuilt && !wantDirect) {
                val key = freshEntry.id
                if (autoBuildJobs[key]?.isActive != true) {
                    autoBuildJobs[key] = lifecycleScope.launch {
                        delay(900)
                        val outcome = buildManager.compileNativeBuild(
                            entry = freshEntry,
                            removeOriginalAfterBuild = false
                        ) { }
                        if (outcome.success) {
                            LogManager.i("App", "Auto native build complete for ${freshEntry.cleanTitle} -> ${outcome.buildDirPath}")
                            rescanLibrary()
                        } else {
                            LogManager.w("App", "Auto native build failed for ${freshEntry.cleanTitle}: ${outcome.error}")
                        }
                    }
                }
            }
        }
    }

    private fun applyMicRuntime(source: String) {
        if (source == "device") {
            val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                this, android.Manifest.permission.RECORD_AUDIO
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (granted) micInputEngine.start() else micPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
        } else {
            micInputEngine.stop()
        }
    }

    private fun saveSlotThumbnail(game: GameEntry, slot: Int) {
        runCatching {
            val bmp = sessionController.captureSaveThumbnailBitmap() ?: return
            val path = libraryRepo.getStateThumbPathForGame(game, slot)
            java.io.File(path).outputStream().use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 90, out) }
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
            if (android.os.Build.VERSION.SDK_INT >= 29) {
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
                val dir = java.io.File(getExternalFilesDir(Environment.DIRECTORY_PICTURES), "Flip Native").apply { mkdirs() }
                java.io.File(dir, fileName).outputStream().use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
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
        val current = activeGameState.value
        if (current != null && current.profile.autoSaveOnExit && sessionController.isRunning()) {
            runCatching {
                val slot = 8
                val path = libraryRepo.getStatePathForGame(current, slot)
                if (FlipNativeBridge.nativeSaveState(path)) saveSlotThumbnail(current, slot)
            }
        }
        micInputEngine.stop()
        detachSecondaryPresentation()
        gamepadMapper.clearAll()
        sessionController.stop()
        activeGameState.value = null
        quickMenuOpenState.value = false
        menuPageState.value = "HOME"
        capturingGameButtonState.value = null
        gamepadActiveState.value = false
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
        // Button-mapping capture: consume the next controller key press and bind it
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
                    appSettingsState.value = updated
                    settingsRepo.save(updated)
                    mappingActionState.value = null
                }
            }
            return true
        }

        // UI navigation: one deliberate synthetic step per D-pad press (and one per arming
        // threshold on the analog stick), then a slow controlled repeat only while held.
        // All raw D-pad key events are consumed here so OS auto-repeat or stick-to-D-pad
        // translation can never machine-gun the focus across 3-4 tiles at once.
        if (isUiNavActive() && isNavDpadKey(event.keyCode)) {
            // Physical D-pad is delivered natively to Compose so the focused item receives
            // a genuine device key event (focus outline + click behavior stay standard).
            // Hardware/OS auto-repeat (repeatCount > 0) is swallowed so one press = one step;
            // the analog stick's controlled pulses remain synthetic and bypass this branch.
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0) return true
            return super.dispatchKeyEvent(event)
        }

        // Per-game button mapping capture intercepts the next key press
        val captureBtn = capturingGameButtonState.value
        if (captureBtn != null && activeGameState.value != null) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
                event.keyCode != KeyEvent.KEYCODE_BACK
            ) {
                val game = activeGameState.value ?: return true
                val updatedJson = GamepadMapper.withOverride(game.profile.buttonOverrides, captureBtn, event.keyCode)
                val updatedProfile = game.profile.copy(buttonOverrides = updatedJson)
                profileRepo.saveUserOverride(updatedProfile)
                activeGameState.value = game.copy(profile = updatedProfile)
                gamepadMapper.setProfileOverrides(updatedJson)
                capturingGameButtonState.value = null
                snackbarMessageState.value = "${captureBtn.label} mapped to ${KeyEvent.keyCodeToString(event.keyCode).removePrefix("KEYCODE_")}"
            }
            return true
        }

        // In-game gamepad + Back hotkey handling
        if (activeGameState.value != null) {
            val sourceMask = event.device?.sources ?: 0
            if ((sourceMask and InputDevice.SOURCE_GAMEPAD) != 0 ||
                (sourceMask and InputDevice.SOURCE_JOYSTICK) != 0
            ) {
                gamepadActiveState.value = true
            }
            if (quickMenuOpenState.value) {
                // Menu open: Back / controller B closes the menu and resumes the game.
                // Everything else falls through to Compose so the focused menu item handles D-pad/A.
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
                    (event.keyCode == KeyEvent.KEYCODE_BUTTON_B || event.keyCode == KeyEvent.KEYCODE_BACK)
                ) {
                    stopNav()
                    if (menuPageState.value != "HOME") {
                        menuPageState.value = "HOME"
                    } else {
                        quickMenuOpenState.value = false
                        capturingGameButtonState.value = null
                        sessionController.setPaused(false)
                    }
                    return true
                }
            } else {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_DOWN) {
                    sessionController.setFastForward(false)
                    menuPageState.value = "HOME"
                    quickMenuOpenState.value = true
                    sessionController.setPaused(true)
                    return true
                }
                if (event.repeatCount == 0) {
                    val isDown = event.action == KeyEvent.ACTION_DOWN
                    val handled = gamepadMapper.handleKeyEvent(
                        keyCode = event.keyCode,
                        isDown = isDown,
                        settings = appSettingsState.value
                    ) { action, pressed ->
                        when (action) {
                            HotkeyAction.SWAP_SCREENS -> if (pressed) toggleSwapScreens()
                            HotkeyAction.CYCLE_LAYOUT -> if (pressed) cycleLayout()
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
                        }
                    }
                    if (handled) {
                        if (isDown && (activeGameState.value?.profile?.vibrationEnabled ?: true)) {
                            runCatching {
                                window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                            }
                        }
                        return true
                    }
                }
            }
        } else if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            // Full Controller Navigation in UI: L1/R1 switch Library <-> Settings (main tabs only), B goes Back
            val onMainTabs = !showBuildLibraryState.value &&
                !showButtonMappingState.value &&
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

        // Gameplay: translate D-pad/stick into hardware keypad input
        if (activeGameState.value != null && !quickMenuOpenState.value) {
            gamepadMapper.setGamepadAxisDpad(x, y)
            return true
        }

        // UI / in-game quick menu: left stick / hat uses a deliberate, damped navigation
        // engine with a high arming threshold, neutral-release hysteresis and slow repeat
        // so a deflected stick never skips or machine-guns through the focus grid.
        if (isUiNavActive()) {
            val mag = kotlin.math.hypot(x.toDouble(), y.toDouble()).toFloat()
            // Only stamp the stick-suppression window when the stick is genuinely engaged;
            // resting drift must never block physical D-pad presses.
            if (mag >= NAV_STICK_ARM_THRESHOLD || navStickDirection != 0) {
                lastStickMotionAt = android.os.SystemClock.uptimeMillis()
            }
            val handled = handleUiStick(x, y)
            // Consume joystick motion completely while UI navigation is active so Android/
            // Compose can never translate the same stick deflection into extra D-pad steps.
            val fromJoystick = (ev.source and InputDevice.SOURCE_JOYSTICK) != 0 ||
                (ev.source and InputDevice.SOURCE_GAMEPAD) != 0
            if (handled || fromJoystick) return true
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
        if (capturingGameButtonState.value != null) return false
        return if (activeGameState.value != null) {
            quickMenuOpenState.value
        } else {
            launchingGameState.value == null
        }
    }

    private fun stickKeyFor(x: Float, y: Float): Int {
        val absX = kotlin.math.abs(x)
        val absY = kotlin.math.abs(y)
        if (absX >= absY) {
            return if (x > 0f) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        }
        return if (y > 0f) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP
    }

    /**
     * Deliberate stick navigation:
     *  - direction must be pushed past 0.66 for 2 consecutive frames before the first step
     *  - once moving, the direction stays locked until the stick returns near center (<0.28)
     *  - no diagonal axis flicker, no repeated first-steps, and slow repeat pacing
     */
    private fun handleUiStick(x: Float, y: Float): Boolean {
        val mag = kotlin.math.hypot(x.toDouble(), y.toDouble()).toFloat()
        // A physical D-pad press in progress owns navigation; ignore stick noise until it is released.
        if (navKeyHeld && navStickDirection == 0) return true
        if (navStickDirection == 0) {
            if (mag < NAV_STICK_ARM_THRESHOLD) {
                navStickArmFrames = 0
                return true
            }
            // Require NAV_STICK_ARM_FRAMES consecutive deflected frames (count includes this one).
            navStickArmFrames++
            if (navStickArmFrames < NAV_STICK_ARM_FRAMES) return true
            if (navKeyCode != 0) {
                // A key from another source is still held; wait for a neutral stick.
                return true
            }
            val key = stickKeyFor(x, y)
            navStickDirection = key
            navAxisKey = key
            beginNav(key)
            return true
        }
        // Direction is locked until the stick comes back near centre. Holding produces the
        // slow repeat from navRepeatTask; releasing immediately sends the matching key-up.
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

    private fun sendNavKeyEvent(action: Int, keyCode: Int, repeatCount: Int) {
        val now = android.os.SystemClock.uptimeMillis()
        super.dispatchKeyEvent(KeyEvent(now, now, action, keyCode, repeatCount))
    }

    private fun beginNav(keyCode: Int) {
        val previous = navKeyCode
        navHandler.removeCallbacks(navRepeatTask)
        if (previous != 0 && previous != keyCode) {
            sendNavKeyEvent(KeyEvent.ACTION_UP, previous, 0)
        }
        navKeyCode = keyCode
        sendNavKeyEvent(KeyEvent.ACTION_DOWN, keyCode, 0)
        val initialDelay = if (navAxisKey != 0) NAV_STICK_ARM_MS else NAV_INITIAL_DELAY_MS
        navHandler.postDelayed(navRepeatTask, initialDelay)
    }

    private fun onNavKeyDown(keyCode: Int) {
        if (navKeyHeld && navKeyCode == keyCode) return
        if (!navKeyHeld && navKeyCode == keyCode) {
            // Axis is already driving this direction; just latch the key without a duplicate step
            navKeyHeld = true
            return
        }
        navKeyHeld = true
        beginNav(keyCode)
    }

    private fun onNavKeyUp(keyCode: Int) {
        if (keyCode != navKeyCode && navAxisKey != keyCode) return
        navKeyHeld = false
        if (navAxisKey == 0) stopNav()
    }

    private fun stopNav() {
        navHandler.removeCallbacks(navRepeatTask)
        val previous = navKeyCode
        navKeyCode = 0
        navKeyHeld = false
        navAxisKey = 0
        navStickDirection = 0
        navStickArmFrames = 0
        if (previous != 0) sendNavKeyEvent(KeyEvent.ACTION_UP, previous, 0)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableImmersiveFullscreen()
        } else {
            stopNav()
        }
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
    val pressScale by animateFloatAsState(if (pressed) 0.96f else 1f, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium), label = "navPillScale")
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

@Composable
private fun GameLaunchOverlay(game: GameEntry, stage: String) {
    val c = FlipColors.current
    Box(
        modifier = Modifier.fillMaxSize().background(c.bg),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(32.dp)
        ) {
            DsCartridgeCover(
                game = game,
                modifier = Modifier.width(104.dp)
            )
            Text(game.cleanTitle, color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text("${game.publisher} • ${game.genre} • ${game.releaseYear}", color = c.textMuted, fontSize = 11.sp)
            LinearProgressIndicator(
                color = c.primary,
                trackColor = c.surfaceVariant,
                modifier = Modifier.width(160.dp).height(3.dp).clip(RoundedCornerShape(2.dp))
            )
            Text(stage, color = c.textDim, fontSize = 11.sp)
        }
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
