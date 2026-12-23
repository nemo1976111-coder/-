package com.example.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.hardware.input.InputManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.nes.ConnectedGamepad
import com.example.nes.NesApu
import com.example.nes.NesCartridge
import com.example.nes.NesConsole
import com.example.nes.NesHardwareControllerHub
import com.example.nes.NesPpu
import com.example.nes.NesRomLibrary
import com.example.nes.SavedNesRom
import com.example.nes.sanitizeOpposingDirections
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private class NesAudioOutput {
    private var track: AudioTrack? = null

    fun start() {
        if (track != null) return
        runCatching {
            val minBuf = AudioTrack.getMinBufferSize(
                NesApu.SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(NesApu.SAMPLES_PER_FRAME * 2)

            val audioTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(NesApu.SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            audioTrack.play()
            track = audioTrack
        }
    }

    fun write(samples: ShortArray, count: Int) {
        if (count <= 0) return
        runCatching {
            track?.write(samples, 0, count, AudioTrack.WRITE_NON_BLOCKING)
        }
    }

    fun stopAndRelease() {
        runCatching {
            track?.pause()
            track?.flush()
            track?.release()
        }
        track = null
    }
}

private class NesInputState {
    val dpad = AtomicInteger(0)
    val action = AtomicInteger(0)
    val turbo = AtomicInteger(0)
    val meta = AtomicInteger(0)

    fun combinedMask(frameIndex: Long): Int {
        val turboOn = ((frameIndex ushr 1) and 1L) == 0L // ~15 Hz auto-fire
        val turboBits = if (turboOn) turbo.get() else 0
        return dpad.get() or action.get() or turboBits or meta.get()
    }

    fun clear() {
        dpad.set(0)
        action.set(0)
        turbo.set(0)
        meta.set(0)
    }
}

@Composable
fun NesEmulatorScreen(
    isFullscreen: Boolean = false,
    onFullscreenChanged: (Boolean) -> Unit = {},
    onStatusMessage: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val latestStatusCallback by rememberUpdatedState(onStatusMessage)
    val latestFullscreenCallback by rememberUpdatedState(onFullscreenChanged)

    var savedRoms by remember { mutableStateOf<List<SavedNesRom>>(emptyList()) }
    var activeRom by remember { mutableStateOf<SavedNesRom?>(null) }
    var activeConsole by remember { mutableStateOf<NesConsole?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var romPendingDelete by remember { mutableStateOf<SavedNesRom?>(null) }

    var isPaused by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var scanlinesEnabled by remember { mutableStateOf(false) }
    var fillStretch by remember { mutableStateOf(false) }
    var hasQuickState by remember { mutableStateOf(false) }
    var fpsDisplay by remember { mutableIntStateOf(60) }

    // Supports both parent-controlled fullscreen (MainActivity) and standalone hosting
    var localFullscreen by remember { mutableStateOf(isFullscreen) }
    LaunchedEffect(isFullscreen) { localFullscreen = isFullscreen }
    fun setFullscreen(enabled: Boolean) {
        if (localFullscreen != enabled) {
            localFullscreen = enabled
        }
        latestFullscreenCallback(enabled)
    }

    val connectedGamepads by NesHardwareControllerHub.connectedGamepads.collectAsStateWithLifecycle()
    var showFullscreenControls by remember { mutableStateOf(true) }
    var showTouchOverlay by remember { mutableStateOf(connectedGamepads.isEmpty()) }
    var previousGamepadCount by remember { mutableIntStateOf(connectedGamepads.size) }

    // Auto-hide touch overlay when a physical controller connects, restore when all disconnect
    LaunchedEffect(connectedGamepads.size) {
        val currentCount = connectedGamepads.size
        if (previousGamepadCount == 0 && currentCount > 0) {
            showTouchOverlay = false
        } else if (previousGamepadCount > 0 && currentCount == 0) {
            showTouchOverlay = true
        }
        previousGamepadCount = currentCount
    }

    // Listen for Bluetooth / USB gamepads connecting or disconnecting live
    DisposableEffect(context) {
        val inputManager = context.getSystemService(Context.INPUT_SERVICE) as? InputManager
        NesHardwareControllerHub.refreshConnectedGamepads(context)
        val listener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) {
                val updated = NesHardwareControllerHub.refreshConnectedGamepads(context)
                val added = updated.firstOrNull { it.deviceId == deviceId }
                if (added != null) {
                    latestStatusCallback("تم توصيل يد التحكم (P${added.slot}): ${added.name}")
                }
            }

            override fun onInputDeviceRemoved(deviceId: Int) {
                val previous = NesHardwareControllerHub.connectedGamepads.value
                val removed = previous.firstOrNull { it.deviceId == deviceId }
                NesHardwareControllerHub.refreshConnectedGamepads(context)
                if (removed != null) {
                    latestStatusCallback("تم فصل يد التحكم: ${removed.name}")
                }
            }

            override fun onInputDeviceChanged(deviceId: Int) {
                NesHardwareControllerHub.refreshConnectedGamepads(context)
            }
        }
        if (inputManager != null) {
            runCatching { inputManager.registerInputDeviceListener(listener, Handler(Looper.getMainLooper())) }
        }
        onDispose {
            if (inputManager != null) {
                runCatching { inputManager.unregisterInputDeviceListener(listener) }
            }
            latestFullscreenCallback(false)
        }
    }

    val consoleLock = remember { Any() }
    val pausedFlag = remember { AtomicBoolean(false) }
    val mutedFlag = remember { AtomicBoolean(false) }
    val inputState = remember { NesInputState() }

    LaunchedEffect(showTouchOverlay) {
        if (!showTouchOverlay) inputState.clear()
    }

    // Route hardware gamepad & keyboard events at Activity level whenever a game is running
    val shouldCaptureHardware = activeConsole != null && !isPaused && romPendingDelete == null
    DisposableEffect(shouldCaptureHardware) {
        NesHardwareControllerHub.isCapturing = shouldCaptureHardware
        if (!shouldCaptureHardware) {
            NesHardwareControllerHub.clearPressedStates()
        }
        onDispose {
            NesHardwareControllerHub.isCapturing = false
            NesHardwareControllerHub.clearPressedStates()
        }
    }

    val effectiveFullscreen = localFullscreen && activeConsole != null
    ImmersiveFullscreenEffect(enabled = effectiveFullscreen)

    val stagingPixels = remember { IntArray(NesPpu.WIDTH * NesPpu.HEIGHT) { 0xFF000000.toInt() } }
    val frameBitmap = remember { Bitmap.createBitmap(NesPpu.WIDTH, NesPpu.HEIGHT, Bitmap.Config.ARGB_8888) }
    val frameImageBitmap = remember(frameBitmap) { frameBitmap.asImageBitmap() }
    var frameTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(isPaused) { pausedFlag.set(isPaused) }
    LaunchedEffect(isMuted) { mutedFlag.set(isMuted) }

    fun persistBatteryRam(rom: SavedNesRom?, console: NesConsole?) {
        if (rom == null || console == null || !console.cartridge.hasBatteryRam) return
        val copy = synchronized(consoleLock) { console.cartridge.prgRam.copyOf() }
        runCatching { NesRomLibrary.sramFile(context, rom.id).writeBytes(copy) }
    }

    fun launchRom(rom: SavedNesRom) {
        scope.launch {
            errorMessage = null
            persistBatteryRam(activeRom, activeConsole)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = rom.file.readBytes()
                    val cart = NesCartridge.parse(bytes)
                    if (cart.hasBatteryRam) {
                        val sav = NesRomLibrary.sramFile(context, rom.id)
                        if (sav.exists()) cart.loadBatteryRam(sav.readBytes())
                    }
                    NesConsole(cart)
                }
            }
            result.onSuccess { console ->
                isPaused = false
                inputState.clear()
                NesHardwareControllerHub.clearPressedStates()
                activeConsole = console
                activeRom = rom
                showFullscreenControls = true
                hasQuickState = NesRomLibrary.hasQuickState(context, rom.id)
            }.onFailure { err ->
                errorMessage = err.message ?: "تعذر تشغيل ملف اللعبة"
            }
        }
    }

    fun closeActiveGame() {
        setFullscreen(false)
        inputState.clear()
        NesHardwareControllerHub.clearPressedStates()
        persistBatteryRam(activeRom, activeConsole)
        activeConsole = null
        activeRom = null
        isPaused = false
        fpsDisplay = 60
    }

    // Load user's saved ROM list on enter
    LaunchedEffect(Unit) {
        savedRoms = withContext(Dispatchers.IO) { NesRomLibrary.listSavedRoms(context) }
    }

    // Back button exits active game back to the ROM library cleanly
    BackHandler(enabled = activeRom != null) {
        closeActiveGame()
    }

    // Higher-priority BackHandler: exit fullscreen first before closing the game
    BackHandler(enabled = effectiveFullscreen) {
        setFullscreen(false)
    }

    // Auto-pause and flush battery SRAM when app goes to background
    DisposableEffect(lifecycleOwner, activeRom, activeConsole) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && activeConsole != null) {
                isPaused = true
                inputState.clear()
                NesHardwareControllerHub.clearPressedStates()
                persistBatteryRam(activeRom, activeConsole)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Dedicated NTSC 60.0988 FPS emulation thread when a game is active
    DisposableEffect(activeConsole) {
        val console = activeConsole
        if (console == null) {
            onDispose { }
        } else {
            val running = AtomicBoolean(true)
            val audio = NesAudioOutput()
            val thread = Thread({
                runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY) }
                if (!mutedFlag.get()) audio.start()
                val frameNs = 16_639_267L // Exact NTSC 60.0988 Hz
                var nextFrameTime = System.nanoTime()
                var framesInSecond = 0
                var fpsWindowStart = nextFrameTime
                var totalFrames = 0L
                val localSamples = ShortArray(NesApu.SAMPLES_PER_FRAME)

                while (running.get()) {
                    if (pausedFlag.get()) {
                        audio.stopAndRelease()
                        Thread.sleep(30)
                        nextFrameTime = System.nanoTime()
                        fpsWindowStart = nextFrameTime
                        framesInSecond = 0
                        continue
                    }

                    val muted = mutedFlag.get()
                    if (muted) audio.stopAndRelease() else audio.start()

                    console.controller1Mask = sanitizeOpposingDirections(
                        inputState.combinedMask(totalFrames) or NesHardwareControllerHub.player1Mask(totalFrames)
                    )
                    console.controller2Mask = NesHardwareControllerHub.player2Mask(totalFrames)
                    var sampleCount = 0
                    synchronized(consoleLock) {
                        console.stepFrame()
                        System.arraycopy(console.frameBuffer, 0, stagingPixels, 0, stagingPixels.size)
                        if (!muted) {
                            sampleCount = console.apu.sampleCount.coerceAtMost(localSamples.size)
                            System.arraycopy(console.apu.sampleBuffer, 0, localSamples, 0, sampleCount)
                        }
                    }

                    if (!muted && sampleCount > 0) {
                        audio.write(localSamples, sampleCount)
                    }

                    totalFrames++
                    framesInSecond++
                    frameTick = totalFrames

                    val now = System.nanoTime()
                    if (now - fpsWindowStart >= 1_000_000_000L) {
                        fpsDisplay = framesInSecond
                        framesInSecond = 0
                        fpsWindowStart = now
                    }

                    nextFrameTime += frameNs
                    val sleepNs = nextFrameTime - now
                    if (sleepNs > 1_000_000L) {
                        runCatching { Thread.sleep(sleepNs / 1_000_000L, (sleepNs % 1_000_000L).toInt()) }
                    } else if (sleepNs < -frameNs * 3L) {
                        // Avoid spiral of death if thread was stalled
                        nextFrameTime = System.nanoTime()
                    }
                }
                audio.stopAndRelease()
            }, "nes-emulator-loop")
            thread.isDaemon = true
            thread.start()

            onDispose {
                running.set(false)
                runCatching { thread.join(350) }
                audio.stopAndRelease()
                persistBatteryRam(activeRom, console)
            }
        }
    }

    // Zero-permission Android SAF picker for .nes ROM files
    val romPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            errorMessage = null
            val imported = withContext(Dispatchers.IO) {
                runCatching { NesRomLibrary.importFromUri(context, uri) }
            }
            imported.onSuccess { rom ->
                savedRoms = withContext(Dispatchers.IO) { NesRomLibrary.listSavedRoms(context) }
                onStatusMessage("تمت إضافة اللعبة: ${rom.displayName}")
                launchRom(rom)
            }.onFailure { err ->
                errorMessage = err.message ?: "تعذر استيراد الملف. تأكد أنه ملف NES صالح (.nes)"
            }
        }
    }

    val currentRom = activeRom
    val currentConsole = activeConsole

    if (currentRom == null || currentConsole == null) {
        NesRomLibraryView(
            roms = savedRoms,
            connectedGamepads = connectedGamepads,
            errorMessage = errorMessage,
            onDismissError = { errorMessage = null },
            onImportClick = { romPicker.launch(arrayOf("*/*")) },
            onPlayRom = ::launchRom,
            onDeleteRom = { romPendingDelete = it }
        )
    } else {
        val handleReset: () -> Unit = {
            synchronized(consoleLock) { currentConsole.reset() }
            isPaused = false
            onStatusMessage("تمت إعادة تشغيل اللعبة")
        }
        val handleQuickSave: () -> Unit = {
            scope.launch {
                val saved = withContext(Dispatchers.IO) {
                    runCatching {
                        val data = synchronized(consoleLock) { currentConsole.exportSaveState() }
                        NesRomLibrary.quickStateFile(context, currentRom.id).writeBytes(data)
                        true
                    }.getOrDefault(false)
                }
                if (saved) {
                    hasQuickState = true
                    onStatusMessage("تم حفظ التقدم السريع ✓")
                }
            }
        }
        val handleQuickLoad: () -> Unit = {
            scope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    runCatching {
                        val file = NesRomLibrary.quickStateFile(context, currentRom.id)
                        if (!file.exists()) return@runCatching false
                        val data = file.readBytes()
                        synchronized(consoleLock) { currentConsole.importSaveState(data) }
                    }.getOrDefault(false)
                }
                onStatusMessage(if (loaded) "تم استرجاع التقدم ✓" else "لا يوجد حفظ سريع متاح")
            }
        }

        val nesCanvas: @Composable (Modifier) -> Unit = { canvasMod ->
            Canvas(modifier = canvasMod.testTag("nes_screen_canvas")) {
                // Read frameTick inside draw phase ONLY to avoid recomposing controls at 60 FPS!
                @Suppress("UNUSED_VARIABLE")
                val tick = frameTick
                synchronized(consoleLock) {
                    frameBitmap.setPixels(
                        stagingPixels, 0, NesPpu.WIDTH,
                        0, 0, NesPpu.WIDTH, NesPpu.HEIGHT
                    )
                }
                frameBitmap.prepareToDraw()
                drawImage(
                    image = frameImageBitmap,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(NesPpu.WIDTH, NesPpu.HEIGHT),
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1)),
                    filterQuality = FilterQuality.None
                )
                if (scanlinesEnabled) {
                    val step = (size.height / NesPpu.HEIGHT.toFloat()).coerceAtLeast(2f)
                    var y = 0f
                    val lineColor = Color.Black.copy(alpha = 0.24f)
                    while (y < size.height) {
                        drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                        y += step * 2f
                    }
                }
            }
        }

        if (effectiveFullscreen) {
            // True immersive edge-to-edge fullscreen view
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .focusable()
                    .onPreviewKeyEvent { keyEvent ->
                        NesHardwareControllerHub.onKeyEvent(keyEvent.nativeKeyEvent)
                    }
                    .testTag("nes_fullscreen_container")
            ) {
                val viewportRatio = if (maxHeight > 0.dp) maxWidth / maxHeight else 1.33f
                val canvasSizeMod = when {
                    fillStretch -> Modifier.fillMaxSize()
                    viewportRatio > (4f / 3f) -> Modifier
                        .fillMaxHeight()
                        .aspectRatio(4f / 3f, matchHeightConstraintsFirst = true)
                    else -> Modifier
                        .fillMaxWidth()
                        .aspectRatio(4f / 3f, matchHeightConstraintsFirst = false)
                }
                val tapSource = remember { MutableInteractionSource() }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = tapSource,
                            indication = null
                        ) {
                            showFullscreenControls = !showFullscreenControls
                        }
                ) {
                    nesCanvas(canvasSizeMod)
                }

                if (isPaused) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.55f))
                            .clickable { isPaused = false }
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("متوقف مؤقتاً — اضغط للمتابعة", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                if (showTouchOverlay) {
                    NesControllerPad(
                        onDirectionsChanged = { inputState.dpad.set(it) },
                        onActionChanged = { inputState.action.set(it) },
                        onTurboChanged = { inputState.turbo.set(it) },
                        onMetaChanged = { inputState.meta.set(it) },
                        compact = true,
                        overlayMode = true,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .displayCutoutPadding()
                            .padding(bottom = 8.dp)
                            .alpha(0.68f)
                            .testTag("nes_touch_overlay_pad")
                    )
                }

                AnimatedVisibility(
                    visible = showFullscreenControls,
                    enter = fadeIn() + slideInVertically { -it / 2 },
                    exit = fadeOut() + slideOutVertically { -it / 2 },
                    modifier = Modifier.align(Alignment.TopCenter)
                ) {
                    NesFullscreenFloatingBar(
                        fps = fpsDisplay,
                        connectedGamepadCount = connectedGamepads.size,
                        isPaused = isPaused,
                        isMuted = isMuted,
                        fillStretch = fillStretch,
                        scanlinesEnabled = scanlinesEnabled,
                        showTouchOverlay = showTouchOverlay,
                        hasQuickState = hasQuickState,
                        onExitFullscreen = { setFullscreen(false) },
                        onTogglePause = { isPaused = !isPaused },
                        onReset = handleReset,
                        onToggleMute = { isMuted = !isMuted },
                        onQuickSave = handleQuickSave,
                        onQuickLoad = handleQuickLoad,
                        onToggleAspect = {
                            fillStretch = !fillStretch
                            onStatusMessage(if (fillStretch) "وضع ملء الشاشة بالكامل" else "نسبة العرض الأصلية 4:3")
                        },
                        onToggleScanlines = { scanlinesEnabled = !scanlinesEnabled },
                        onToggleTouchOverlay = {
                            showTouchOverlay = !showTouchOverlay
                        }
                    )
                }
            }
        } else {
            // Standard windowed emulator screen with toolbar + bezel + tactile controller
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface)
                    .focusable()
                    .onPreviewKeyEvent { keyEvent ->
                        NesHardwareControllerHub.onKeyEvent(keyEvent.nativeKeyEvent)
                    }
                    .testTag("nes_emulator_active")
            ) {
                val isLandscape = maxWidth > maxHeight
                val isCompactPortrait = maxHeight < 640.dp
                val toolbar: @Composable () -> Unit = {
                    NesTopToolbar(
                        title = currentRom.displayName,
                        fps = fpsDisplay,
                        connectedGamepadCount = connectedGamepads.size,
                        isPaused = isPaused,
                        isMuted = isMuted,
                        scanlinesEnabled = scanlinesEnabled,
                        hasQuickState = hasQuickState,
                        onBackToLibrary = ::closeActiveGame,
                        onTogglePause = { isPaused = !isPaused },
                        onReset = handleReset,
                        onToggleMute = { isMuted = !isMuted },
                        onToggleScanlines = { scanlinesEnabled = !scanlinesEnabled },
                        onEnterFullscreen = {
                            showFullscreenControls = true
                            setFullscreen(true)
                        },
                        onQuickSave = handleQuickSave,
                        onQuickLoad = handleQuickLoad
                    )
                }

                val screenBezel: @Composable (Modifier) -> Unit = { mod ->
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = mod
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0xFF0A0C10))
                            .border(2.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
                            .padding(6.dp)
                    ) {
                        nesCanvas(
                            Modifier
                                .aspectRatio(4f / 3f)
                                .fillMaxSize()
                                .clip(RoundedCornerShape(10.dp))
                        )

                        if (isPaused) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .matchParentSize()
                                    .background(Color.Black.copy(alpha = 0.55f))
                                    .clickable { isPaused = false }
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("متوقف مؤقتاً — اضغط للمتابعة", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }

                if (isLandscape) {
                    Column(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                        toolbar()
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            screenBezel(Modifier.weight(1.25f).fillMaxHeight())
                            NesControllerPad(
                                onDirectionsChanged = { inputState.dpad.set(it) },
                                onActionChanged = { inputState.action.set(it) },
                                onTurboChanged = { inputState.turbo.set(it) },
                                onMetaChanged = { inputState.meta.set(it) },
                                compact = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        toolbar()
                        Spacer(modifier = Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            screenBezel(Modifier.fillMaxWidth())
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        NesControllerPad(
                            onDirectionsChanged = { inputState.dpad.set(it) },
                            onActionChanged = { inputState.action.set(it) },
                            onTurboChanged = { inputState.turbo.set(it) },
                            onMetaChanged = { inputState.meta.set(it) },
                            compact = isCompactPortrait
                        )
                    }
                }
            }
        }
    }

    val pendingDelete = romPendingDelete
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { romPendingDelete = null },
            title = { Text("حذف اللعبة") },
            text = { Text("هل تريد حذف \"${pendingDelete.displayName}\" وملفات الحفظ الخاصة بها من التطبيق؟") },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { NesRomLibrary.deleteRom(context, pendingDelete) }
                            savedRoms = withContext(Dispatchers.IO) { NesRomLibrary.listSavedRoms(context) }
                            romPendingDelete = null
                            onStatusMessage("تم حذف اللعبة")
                        }
                    }
                ) {
                    Text("حذف", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { romPendingDelete = null }) { Text("إلغاء") }
            }
        )
    }
}

@Composable
private fun NesTopToolbar(
    title: String,
    fps: Int,
    connectedGamepadCount: Int,
    isPaused: Boolean,
    isMuted: Boolean,
    scanlinesEnabled: Boolean,
    hasQuickState: Boolean,
    onBackToLibrary: () -> Unit,
    onTogglePause: () -> Unit,
    onReset: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleScanlines: () -> Unit,
    onEnterFullscreen: () -> Unit,
    onQuickSave: () -> Unit,
    onQuickLoad: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBackToLibrary, modifier = Modifier.testTag("nes_library_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "مكتبة الألعاب")
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (connectedGamepadCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .testTag("nes_toolbar_controller_icon")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Icon(
                                Icons.Default.SportsEsports,
                                contentDescription = "يد تحكم متصلة",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "${connectedGamepadCount}P",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.testTag("nes_fps_badge")
                ) {
                    Text(
                        text = "$fps FPS",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
                IconButton(
                    onClick = onEnterFullscreen,
                    modifier = Modifier.testTag("nes_fullscreen_button")
                ) {
                    Icon(
                        Icons.Default.Fullscreen,
                        contentDescription = "ملء الشاشة",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onTogglePause, modifier = Modifier.testTag("nes_pause_button")) {
                    Icon(
                        if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                        contentDescription = if (isPaused) "استئناف" else "إيقاف مؤقت"
                    )
                }
                IconButton(onClick = onReset, modifier = Modifier.testTag("nes_reset_button")) {
                    Icon(Icons.Default.Refresh, contentDescription = "إعادة التشغيل")
                }
                IconButton(onClick = onToggleMute, modifier = Modifier.testTag("nes_mute_button")) {
                    Icon(
                        if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = if (isMuted) "تشغيل الصوت" else "كتم الصوت"
                    )
                }
                IconButton(onClick = onQuickSave, modifier = Modifier.testTag("nes_save_state_button")) {
                    Icon(Icons.Default.BookmarkAdd, contentDescription = "حفظ سريع")
                }
                IconButton(
                    onClick = onQuickLoad,
                    enabled = hasQuickState,
                    modifier = Modifier.testTag("nes_load_state_button")
                ) {
                    Icon(Icons.Default.Restore, contentDescription = "استرجاع الحفظ")
                }
                IconButton(onClick = onToggleScanlines, modifier = Modifier.testTag("nes_crt_button")) {
                    Icon(
                        Icons.Default.Tv,
                        contentDescription = "خطوط CRT",
                        tint = if (scanlinesEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun NesRomLibraryView(
    roms: List<SavedNesRom>,
    connectedGamepads: List<ConnectedGamepad>,
    errorMessage: String?,
    onDismissError: () -> Unit,
    onImportClick: () -> Unit,
    onPlayRom: (SavedNesRom) -> Unit,
    onDeleteRom: (SavedNesRom) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("nes_emulator_screen")
    ) {
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.10f)
                                )
                            )
                        )
                        .padding(18.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Default.Gamepad,
                                    contentDescription = "محاكي NES",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "محاكي NES الكلاسيكي",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "60 FPS • ملء الشاشة • دعم يد التحكم • حفظ سريع",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = onImportClick,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("nes_import_rom_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("إضافة وتشغيل ملف لعبة (.nes)", fontWeight = FontWeight.Bold)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "يدعم أشهر الألعاب والمابرات: NROM • MMC1 • UxROM • CNROM • MMC3 • AxROM • GxROM",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        item {
            NesControllerStatusCard(gamepads = connectedGamepads)
        }

        if (errorMessage != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("nes_error_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onDismissError) { Text("حسناً") }
                    }
                }
            }
        }

        item {
            Text(
                text = "ألعابي المحفوظة (${roms.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (roms.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("nes_empty_state")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Default.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "لا توجد ألعاب NES مضافة بعد",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "اضغط على زر «إضافة وتشغيل ملف لعبة (.nes)» لاختيار ملفات ألعابك من ذاكرة الهاتف وحفظها هنا للتشغيل السريع.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(roms, key = { it.id }) { rom ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlayRom(rom) }
                        .testTag("nes_rom_card_${rom.id}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalIconButton(onClick = { onPlayRom(rom) }) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "تشغيل ${rom.displayName}")
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = rom.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sizeKb = (rom.sizeBytes / 1024).coerceAtLeast(1)
                            Text(
                                text = "${rom.info.mapperName} • ${sizeKb} KB • PRG ${rom.info.prgSizeKb}K" +
                                    if (rom.info.chrSizeKb > 0) " / CHR ${rom.info.chrSizeKb}K" else " / CHR-RAM",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { onDeleteRom(rom) }) {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = "حذف ${rom.displayName}",
                                tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
                            )
                        }
                    }
                }
            }
        }
    }
}
