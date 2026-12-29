package com.uncanny.polygamouse

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardAlt
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uncanny.polygamouse.data.bluetooth.ConsumerUsages
import com.uncanny.polygamouse.data.bluetooth.HidForegroundService
import com.uncanny.polygamouse.data.sensors.AirMouseSensorEngine
import com.uncanny.polygamouse.domain.gesture.OsShortcutMapper
import com.uncanny.polygamouse.domain.model.AppPreferences
import com.uncanny.polygamouse.domain.model.ConnectionState
import com.uncanny.polygamouse.domain.model.HostDevice
import com.uncanny.polygamouse.domain.model.HostOs
import com.uncanny.polygamouse.domain.model.InputMode
import com.uncanny.polygamouse.domain.model.MouseTrackingMode
import com.uncanny.polygamouse.domain.model.SurfaceCalibrationState
import com.uncanny.polygamouse.domain.model.cycleDeviceIndex
import com.uncanny.polygamouse.domain.model.recentHostsForPill
import com.uncanny.polygamouse.domain.model.truncateDeviceName
import com.uncanny.polygamouse.ui.combo.ComboScreen
import com.uncanny.polygamouse.ui.components.DeviceSwitcherSheet
import com.uncanny.polygamouse.ui.components.QuickSettingsSheet
import com.uncanny.polygamouse.ui.keyboard.ImeHidBridgeStrip
import com.uncanny.polygamouse.ui.mouse.MouseScreen
import com.uncanny.polygamouse.ui.theme.PolygamouseTheme
import com.uncanny.polygamouse.ui.trackpad.TrackpadSurface
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val interceptedVolumeKeys = mutableSetOf<Int>()
    private var lastVolumeRepeatUptimeMs = 0L
    private val _volumeEvents = MutableSharedFlow<Boolean>(extraBufferCapacity = 4)
    private val volumeEvents: SharedFlow<Boolean> = _volumeEvents.asSharedFlow()

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            interceptedVolumeKeys.clear()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val isVolUp = keyCode == KeyEvent.KEYCODE_VOLUME_UP
        val isVolDown = keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if (!isVolUp && !isVolDown) return super.onKeyDown(keyCode, event)

        val app = application as PolygamouseApp
        val isActivelyFocused = hasWindowFocus() &&
            !isFinishing &&
            !isDestroyed &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        val isConnected = app.hidController.connectionState.value is ConnectionState.Connected

        if (!isActivelyFocused || !isConnected) {
            return super.onKeyDown(keyCode, event)
        }
        interceptedVolumeKeys.add(keyCode)
        val now = SystemClock.uptimeMillis()
        if (event.repeatCount == 0 || now - lastVolumeRepeatUptimeMs >= VOLUME_REPEAT_INTERVAL_MS) {
            lastVolumeRepeatUptimeMs = now
            app.hidController.sendConsumerUsage(
                if (isVolUp) ConsumerUsages.VOLUME_UP else ConsumerUsages.VOLUME_DOWN
            )
            app.hapticEngine.playScrollTick()
            _volumeEvents.tryEmit(isVolUp)
        }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (interceptedVolumeKeys.remove(keyCode)) {
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        val app = application as PolygamouseApp
        setContent {
            val prefs by app.preferencesRepo.preferencesFlow.collectAsStateWithLifecycle(
                initialValue = AppPreferences()
            )
            PolygamouseTheme(
                themeMode = prefs.themeMode,
                dynamicColor = prefs.dynamicColor
            ) {
                PolygamouseRoot(
                    app = app,
                    prefs = prefs,
                    volumeEvents = volumeEvents
                )
            }
        }
    }

    companion object {
        private const val VOLUME_REPEAT_INTERVAL_MS = 85L
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PolygamouseRoot(
    app: PolygamouseApp,
    prefs: AppPreferences,
    volumeEvents: SharedFlow<Boolean>
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val connectionState by app.hidController.connectionState.collectAsStateWithLifecycle()
    val bondedDevices by app.hidController.bondedDevices.collectAsStateWithLifecycle()
    val connectedDevices by app.hidController.connectedDevices.collectAsStateWithLifecycle()
    val activeTargetAddress by app.hidController.activeTargetAddress.collectAsStateWithLifecycle()
    val nearbyDevices by app.hidController.nearbyDevices.collectAsStateWithLifecycle()
    val isScanning by app.hidController.isScanning.collectAsStateWithLifecycle()
    val bondingAddress by app.hidController.bondingAddress.collectAsStateWithLifecycle()
    val scanPermissionRequired by app.hidController.scanPermissionRequired.collectAsStateWithLifecycle()
    val discoverableRemainingSec by app.hidController.discoverableRemainingSec.collectAsStateWithLifecycle()
    val discoverableDurationSec by app.hidController.discoverableDurationSec.collectAsStateWithLifecycle()

    var currentMode by rememberSaveable { mutableStateOf(prefs.lastInputMode) }
    var showDeviceSheet by rememberSaveable { mutableStateOf(false) }
    var showSettingsSheet by rememberSaveable { mutableStateOf(false) }
    var showImeBridge by rememberSaveable { mutableStateOf(false) }
    var comboFullscreen by rememberSaveable { mutableStateOf(prefs.comboFullscreenKeyboard) }

    // Keep haptic intensity synced
    LaunchedEffect(prefs.hapticIntensity) {
        app.hapticEngine.intensity = prefs.hapticIntensity
    }

    // Sync bonded Bluetooth devices into DataStore list
    LaunchedEffect(bondedDevices) {
        if (bondedDevices.isNotEmpty()) {
            app.preferencesRepo.syncBondedDevices(bondedDevices)
        }
    }

    // Play tactile beat and manage foreground service when host connects/disconnects
    LaunchedEffect(connectionState) {
        when (val state = connectionState) {
            is ConnectionState.Connected -> {
                app.hapticEngine.playConnectedConfirmation()
                HidForegroundService.start(context, state.deviceName)
            }
            ConnectionState.Unregistered -> {
                HidForegroundService.stop(context)
            }
            else -> Unit
        }
    }

    // Runtime Bluetooth permissions launcher
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val allGranted = grants.values.all { it }
        if (allGranted) {
            app.hidController.start()
        }
    }

    val discoverableLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        app.hidController.onDiscoverableResult(result.resultCode)
        if (result.resultCode > 0) {
            app.hapticEngine.playClickDown()
            app.hidController.refreshBondedDevices()
        }
    }

    val enableBluetoothLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        app.hidController.start()
    }

    fun requestPermissionsIfNeeded() {
        val needed = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    add(Manifest.permission.BLUETOOTH_CONNECT)
                }
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADVERTISE)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    add(Manifest.permission.BLUETOOTH_ADVERTISE)
                }
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    add(Manifest.permission.BLUETOOTH_SCAN)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        } else {
            app.hidController.start()
        }
    }

    LaunchedEffect(Unit) {
        requestPermissionsIfNeeded()
    }

    // Re-attempt HID registration whenever returning to foreground (e.g. after system dialogs/unlock),
    // because Android's HidDeviceService.registerApp() rejects calls when the app isn't foreground.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && app.hidController.hasBluetoothPermissions()) {
                app.hidController.start()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        app.hidController.hostNotice.collect { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = message,
                duration = SnackbarDuration.Short
            )
        }
    }

    // Transient cross-mode overlay pill feedback whenever hardware volume buttons control the client
    var volumeBadgeUp by remember { mutableStateOf<Boolean?>(null) }
    var volumeBadgeSeq by remember { mutableIntStateOf(0) }
    LaunchedEffect(volumeEvents) {
        volumeEvents.collect { isUp ->
            volumeBadgeUp = isUp
            volumeBadgeSeq++
        }
    }
    LaunchedEffect(volumeBadgeSeq) {
        if (volumeBadgeSeq > 0) {
            delay(750L)
            volumeBadgeUp = null
        }
    }

    // Only show hosts that have actually connected before in Saved Hosts & prefer saved aliases/OS
    val savedHosts = remember(prefs.savedDevices) {
        prefs.savedDevices.filter { it.lastConnectedEpochMs > 0L }
    }
    val connectedAddresses = remember(connectedDevices) {
        connectedDevices.map { it.address }.toSet()
    }
    // Active device resolution (active target > lastActive in saved > first saved)
    val connectedAddress = activeTargetAddress ?: (connectionState as? ConnectionState.Connected)?.address

    // Tick clock every 30s so hosts expire after 15 minutes, AND refresh immediately whenever
    // a new device connects or savedHosts updates so the switcher appears instantly.
    var nowEpochMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(savedHosts, connectedAddress) {
        nowEpochMs = System.currentTimeMillis()
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowEpochMs = System.currentTimeMillis()
        }
    }

    val pillHosts = remember(savedHosts, connectedDevices, connectedAddress, nowEpochMs) {
        recentHostsForPill(
            savedHosts = savedHosts,
            connectedDevices = connectedDevices,
            activeTargetAddress = connectedAddress,
            nowEpochMs = nowEpochMs
        )
    }
    val activeDevice = remember(savedHosts, pillHosts, connectedAddress, prefs.lastActiveAddress) {
        pillHosts.find { it.address == connectedAddress }
            ?: savedHosts.find { it.address == connectedAddress }
            ?: savedHosts.find { it.address == prefs.lastActiveAddress }
            ?: savedHosts.firstOrNull()
    }
    val activeOs = activeDevice?.activeOs ?: HostOs.MACOS
    val isConnected = connectionState is ConnectionState.Connected
    val mouseDpi = activeDevice?.mouseDpi ?: prefs.defaultMouseDpi
    val mouseAccel = activeDevice?.mouseAcceleration ?: prefs.defaultMouseAcceleration
    val trackpadSpeed = activeDevice?.trackpadSpeed ?: prefs.defaultTrackpadSpeed
    val naturalScroll = activeDevice?.isNaturalScroll ?: activeOs.defaultNaturalScroll

    // Adaptive surface-calibrated mouse & optional air mouse engine (active only in Mouse mode)
    val sensorEngine = remember {
        AirMouseSensorEngine(
            context = context,
            onDelta = { dx, dy -> app.hidController.queueMouseMove(dx, dy) },
            onStoppedOrLifted = { app.hidController.resetRemainders() }
        )
    }
    val trackingMode by sensorEngine.trackingMode.collectAsStateWithLifecycle()
    val surfaceDiagnostics by sensorEngine.surfaceDiagnostics.collectAsStateWithLifecycle()
    val isCalibrating by sensorEngine.isCalibrating.collectAsStateWithLifecycle()
    val motionActive by sensorEngine.motionActive.collectAsStateWithLifecycle()
    val isRecordingTrace by sensorEngine.isRecordingTrace.collectAsStateWithLifecycle()

    SideEffect {
        sensorEngine.updateTuning(
            dpi = mouseDpi,
            acceleration = mouseAccel,
            profile = prefs.surfaceProfile,
            smoothing = prefs.mouseSmoothing
        )
        sensorEngine.setTrackingMode(prefs.mouseTrackingMode)
    }

    // Short tactile cues when lifting off or setting back down (recalibration done) in Surface mode
    var prevSurfaceState by remember { mutableStateOf<SurfaceCalibrationState?>(null) }
    var prevInSurfaceMode by remember { mutableStateOf(false) }
    LaunchedEffect(currentMode, trackingMode, surfaceDiagnostics.state) {
        val inSurfaceMode = currentMode == InputMode.MOUSE && trackingMode == MouseTrackingMode.SURFACE
        val next = surfaceDiagnostics.state
        val prev = prevSurfaceState
        if (inSurfaceMode && prevInSurfaceMode && prev != null && prev != next) {
            when {
                prev == SurfaceCalibrationState.CALIBRATED &&
                    (next == SurfaceCalibrationState.LIFTED || next == SurfaceCalibrationState.TILT_DRIFTED) -> {
                    app.hapticEngine.playSurfaceLifted()
                }
                next == SurfaceCalibrationState.CALIBRATED &&
                    (prev == SurfaceCalibrationState.LIFTED ||
                        prev == SurfaceCalibrationState.TILT_DRIFTED ||
                        prev == SurfaceCalibrationState.CALIBRATING ||
                        prev == SurfaceCalibrationState.HOLD_STILL) -> {
                    app.hapticEngine.playSurfaceCalibrated()
                }
            }
        }
        prevSurfaceState = next
        prevInSurfaceMode = inSurfaceMode
    }

    DisposableEffect(currentMode, isConnected, isRecordingTrace) {
        if (currentMode == InputMode.MOUSE && (isConnected || isRecordingTrace)) {
            sensorEngine.updateTuning(
                dpi = mouseDpi,
                acceleration = mouseAccel,
                profile = prefs.surfaceProfile,
                smoothing = prefs.mouseSmoothing
            )
            sensorEngine.setTrackingMode(prefs.mouseTrackingMode)
            sensorEngine.start()
        } else {
            sensorEngine.stop()
        }
        onDispose {
            sensorEngine.stop()
        }
    }

    // Optimistic target & lock state: immediately show the swiped/tapped host while switching
    val connectingAddress = (connectionState as? ConnectionState.Connecting)?.address
    val isSwitchLocked = connectingAddress != null || connectionState is ConnectionState.Disconnecting
    val pillTargetAddress = connectingAddress ?: connectedAddress

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        // Exclude WindowInsets.ime so opening the keyboard NEVER shrinks TopUtilityStrip or input surfaces;
        // ONLY the floating bottom overlay (ImeHidBridgeStrip + BottomModeDock) applies .imePadding().
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            val useNavRail = maxWidth >= 600.dp

            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(if (useNavRail) 12.dp else 0.dp)
            ) {
                if (useNavRail) {
                    SideModeRail(
                        selectedMode = currentMode,
                        imeOpen = showImeBridge,
                        onSelectMode = { mode ->
                            if (mode != currentMode) {
                                app.hapticEngine.playClickDown()
                                currentMode = mode
                                scope.launch { app.preferencesRepo.setLastInputMode(mode) }
                            }
                        },
                        onToggleIme = {
                            app.hapticEngine.playClickDown()
                            showImeBridge = !showImeBridge
                        }
                    )
                }

                // Box keeps the top pill & active input surface completely stationary when the IME opens;
                // ONLY the floating IME strip + bottom navbar glide upward via .imePadding().
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(bottom = if (!useNavRail) 64.dp else 0.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                    // ── Top Utility Strip ────────────────────────────────────────────────
                    TopUtilityStrip(
                        connectedDevices = pillHosts,
                        activeTargetAddress = pillTargetAddress,
                        isSwitchLocked = isSwitchLocked,
                        fallbackLabel = when (connectionState) {
                            is ConnectionState.Connecting -> (connectionState as ConnectionState.Connecting).deviceName
                            ConnectionState.PermissionRequired -> "Allow Bluetooth"
                            ConnectionState.BluetoothDisabled -> "Bluetooth Off"
                            else -> activeDevice?.displayName ?: "Connect Device"
                        },
                        fallbackOs = activeOs,
                        connectionState = connectionState,
                        onDeviceClick = {
                    app.hapticEngine.playClickDown()
                    if (connectionState == ConnectionState.PermissionRequired) {
                        requestPermissionsIfNeeded()
                    } else {
                        app.hidController.refreshBondedDevices()
                        showDeviceSheet = true
                    }
                },
                onHapticStep = app.hapticEngine::playScrollTick,
                onSwitchDevice = { host ->
                    app.hapticEngine.playClickDown()
                    app.hidController.switchOrConnect(host.address)
                    scope.launch { app.preferencesRepo.setLastActiveAddress(host.address) }
                },
                onSettingsClick = {
                    app.hapticEngine.playClickDown()
                    showSettingsSheet = true
                }
            )

            // Zero-shift reserved rail for transient connecting/registering/discoverable wavy indicator
            val showTopWave = connectionState is ConnectionState.Connecting ||
                connectionState == ConnectionState.Registering ||
                connectionState == ConnectionState.Discoverable
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = showTopWave,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    LinearWavyProgressIndicator(
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // ── Primary Input Canvas ──────────────────────────────────────────────
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                AnimatedContent(
                    targetState = currentMode,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "inputModeContent"
                ) { mode ->
                    when (mode) {
                        InputMode.TRACKPAD -> {
                            TrackpadSurface(
                                sensitivity = trackpadSpeed,
                                naturalScroll = naturalScroll,
                                hostOs = activeOs,
                                gestureConfig = prefs.gestureConfig,
                                isConnected = isConnected,
                                showClickBar = true,
                                onMove = { dx, dy -> app.hidController.queueMouseMove(dx, dy) },
                                onScroll = { wy, px -> app.hidController.queueMouseScroll(wy, px) },
                                onButtonState = { mask, down -> app.hidController.setMouseButton(mask, down) },
                                onClick = { mask -> app.hidController.clickMouseButton(mask) },
                                onGestureAction = { action ->
                                    if (isConnected) {
                                        app.hidController.dispatchAction(OsShortcutMapper.map(action, activeOs))
                                    }
                                },
                                onHapticClickDown = app.hapticEngine::playClickDown,
                                onHapticClickRelease = app.hapticEngine::playClickRelease,
                                onHapticSecondaryClick = app.hapticEngine::playSecondaryClick,
                                onHapticGestureCommit = app.hapticEngine::playGestureCommit,
                                onHapticDragToggle = app.hapticEngine::playDragToggle
                            )
                        }

                        InputMode.MOUSE -> {
                            MouseScreen(
                                trackingMode = trackingMode,
                                surfaceDiagnostics = surfaceDiagnostics,
                                dpi = mouseDpi,
                                accelerationEnabled = mouseAccel,
                                naturalScroll = naturalScroll,
                                hasGyroscope = sensorEngine.hasGyroscope,
                                hasMotionSensor = sensorEngine.hasAnyMotionSensor,
                                isCalibrating = isCalibrating,
                                motionActive = motionActive,
                                isRecordingTrace = isRecordingTrace,
                                showImuTraceButton = prefs.showImuTraceButton,
                                onToggleTraceRecording = {
                                    val saved = sensorEngine.toggleTraceRecording()
                                    if (saved != null) {
                                        Toast.makeText(
                                            context,
                                            "Saved ${saved.name}",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                onTrackingModeChange = { newMode ->
                                    sensorEngine.setTrackingMode(newMode)
                                    scope.launch {
                                        app.preferencesRepo.setMouseTrackingMode(newMode)
                                    }
                                },
                                onClutchChanged = { engaged -> sensorEngine.setClutchEngaged(engaged) },
                                onRecalibrate = { sensorEngine.recalibrate() },
                                onDpiChange = { newDpi ->
                                    scope.launch {
                                        app.preferencesRepo.setDeviceMouseDpi(activeDevice?.address, newDpi)
                                    }
                                },
                                onAccelerationToggle = { enabled ->
                                    scope.launch {
                                        app.preferencesRepo.setDeviceMouseAcceleration(
                                            activeDevice?.address,
                                            enabled
                                        )
                                    }
                                },
                                onButtonState = { mask, down ->
                                    sensorEngine.notifyButtonInteraction()
                                    app.hidController.setMouseButton(mask, down)
                                },
                                onScroll = { notches ->
                                    sensorEngine.notifyButtonInteraction()
                                    app.hidController.queueMouseScroll(notches, 0)
                                },
                                onHapticClickDown = app.hapticEngine::playClickDown,
                                onHapticClickRelease = app.hapticEngine::playClickRelease,
                                onHapticSecondaryClick = app.hapticEngine::playSecondaryClick,
                                onHapticScrollTick = app.hapticEngine::playScrollTick
                            )
                        }

                        InputMode.COMBO -> {
                            ComboScreen(
                                sensitivity = trackpadSpeed,
                                naturalScroll = naturalScroll,
                                hostOs = activeOs,
                                gestureConfig = prefs.gestureConfig,
                                isConnected = isConnected,
                                fullscreenKeyboard = comboFullscreen,
                                onToggleFullscreenKeyboard = {
                                    val next = !comboFullscreen
                                    comboFullscreen = next
                                    scope.launch { app.preferencesRepo.setComboFullscreen(next) }
                                },
                                onMove = { dx, dy -> app.hidController.queueMouseMove(dx, dy) },
                                onScroll = { wy, px -> app.hidController.queueMouseScroll(wy, px) },
                                onButtonState = { mask, down -> app.hidController.setMouseButton(mask, down) },
                                onClick = { mask -> app.hidController.clickMouseButton(mask) },
                                onGestureAction = { action ->
                                    if (isConnected) {
                                        app.hidController.dispatchAction(OsShortcutMapper.map(action, activeOs))
                                    }
                                },
                                onSendKey = { mods, key -> app.hidController.sendKeyPress(mods, key) },
                                onSendConsumer = { usage -> app.hidController.sendConsumerUsage(usage) },
                                onHapticClickDown = app.hapticEngine::playClickDown,
                                onHapticClickRelease = app.hapticEngine::playClickRelease,
                                onHapticSecondaryClick = app.hapticEngine::playSecondaryClick,
                                onHapticGestureCommit = app.hapticEngine::playGestureCommit,
                                onHapticDragToggle = app.hapticEngine::playDragToggle,
                                onHapticKeyTap = app.hapticEngine::playKeyTap
                            )
                        }
                    }
                }

                // Cross-mode Volume Up/Down confirmation pill (Mouse, Trackpad & Combo)
                VolumeOverlayPill(
                    volumeUp = volumeBadgeUp,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
                    }

                    // ── Floating IME Bridge + Bottom Navbar (ONLY this moves with keyboard!) ──
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .imePadding(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ImeHidBridgeStrip(
                            visible = showImeBridge,
                            onSendKey = { mods, key -> app.hidController.sendKeyPress(mods, key) },
                            onSendKeySequence = { seq -> app.hidController.sendKeySequence(seq) },
                            onDismiss = { showImeBridge = false },
                            hostOs = activeOs
                        )

                        if (!useNavRail) {
                            BottomModeDock(
                                selectedMode = currentMode,
                                imeOpen = showImeBridge,
                                onSelectMode = { mode ->
                                    if (mode != currentMode) {
                                        app.hapticEngine.playClickDown()
                                        currentMode = mode
                                        scope.launch { app.preferencesRepo.setLastInputMode(mode) }
                                    }
                                },
                                onToggleIme = {
                                    app.hapticEngine.playClickDown()
                                    showImeBridge = !showImeBridge
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showDeviceSheet) {
        DeviceSwitcherSheet(
            savedDevices = savedHosts,
            connectedAddresses = connectedAddresses,
            activeTargetAddress = pillTargetAddress,
            isSwitching = isSwitchLocked,
            bondedDevices = bondedDevices,
            nearbyDevices = nearbyDevices,
            isScanning = isScanning,
            bondingAddress = bondingAddress,
            scanPermissionRequired = scanPermissionRequired,
            discoverableRemainingSec = discoverableRemainingSec,
            discoverableDurationSec = discoverableDurationSec,
            connectionState = connectionState,
            onDismiss = { showDeviceSheet = false },
            onSelectDevice = { host ->
                app.hapticEngine.playClickDown()
                app.hidController.switchOrConnect(host.address)
                scope.launch { app.preferencesRepo.setLastActiveAddress(host.address) }
            },
            onConnectOrBond = { address ->
                app.hapticEngine.playClickDown()
                app.hidController.connectOrBond(address)
            },
            onStartNearbyScan = {
                app.hidController.refreshBondedDevices()
                app.hidController.startNearbyScan()
            },
            onStopNearbyScan = {
                app.hidController.stopNearbyScan()
            },
            onDisconnect = {
                app.hapticEngine.playClickRelease()
                app.hidController.disconnect()
            },
            onPairNewDevice = {
                app.hapticEngine.playClickDown()
                val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
                    putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180)
                }
                discoverableLauncher.launch(intent)
            },
            onRequestEnableBluetooth = {
                app.hapticEngine.playClickDown()
                enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            },
            onRequestPermissions = {
                app.hapticEngine.playClickDown()
                requestPermissionsIfNeeded()
            },
            onSetOsOverride = { addr, os ->
                app.hapticEngine.playKeyTap()
                scope.launch { app.preferencesRepo.updateDeviceOs(addr, os) }
            },
            onRenameDevice = { addr, alias ->
                scope.launch { app.preferencesRepo.renameDevice(addr, alias) }
            },
            onForgetDevice = { addr ->
                app.hapticEngine.playClickRelease()
                scope.launch { app.preferencesRepo.removeDevice(addr) }
            }
        )
    }

    if (showSettingsSheet) {
        QuickSettingsSheet(
            activeDevice = activeDevice,
            themeMode = prefs.themeMode,
            dynamicColor = prefs.dynamicColor,
            mouseDpi = mouseDpi,
            mouseAcceleration = mouseAccel,
            surfaceProfile = prefs.surfaceProfile,
            mouseSmoothing = prefs.mouseSmoothing,
            trackpadSpeed = trackpadSpeed,
            naturalScroll = naturalScroll,
            hapticIntensity = prefs.hapticIntensity,
            gestureConfig = prefs.gestureConfig,
            showImuTraceButton = prefs.showImuTraceButton,
            onDismiss = { showSettingsSheet = false },
            onThemeModeChange = { mode ->
                app.hapticEngine.playClickDown()
                scope.launch { app.preferencesRepo.setThemeMode(mode) }
            },
            onDynamicColorChange = { enabled ->
                app.hapticEngine.playClickDown()
                scope.launch { app.preferencesRepo.setDynamicColor(enabled) }
            },
            onMouseDpiChange = { dpi ->
                scope.launch { app.preferencesRepo.setDeviceMouseDpi(activeDevice?.address, dpi) }
            },
            onMouseAccelerationChange = { accel ->
                scope.launch { app.preferencesRepo.setDeviceMouseAcceleration(activeDevice?.address, accel) }
            },
            onSurfaceProfileChange = { profile ->
                app.hapticEngine.playClickDown()
                scope.launch { app.preferencesRepo.setSurfaceProfile(profile) }
            },
            onMouseSmoothingChange = { smoothing ->
                scope.launch { app.preferencesRepo.setMouseSmoothing(smoothing) }
            },
            onRecalibrateSensors = {
                app.hapticEngine.playGestureCommit()
                sensorEngine.recalibrate()
            },
            onTrackpadSpeedChange = { speed ->
                scope.launch { app.preferencesRepo.setDeviceTrackpadSpeed(activeDevice?.address, speed) }
            },
            onNaturalScrollChange = { natural ->
                activeDevice?.let {
                    scope.launch { app.preferencesRepo.setDeviceNaturalScroll(it.address, natural) }
                }
            },
            onThreeFingerDragChange = { enabled ->
                scope.launch {
                    app.preferencesRepo.setGestureConfig(prefs.gestureConfig.copy(threeFingerDrag = enabled))
                }
            },
            onHapticIntensityChange = { level ->
                app.hapticEngine.intensity = level
                app.hapticEngine.playClickDown()
                scope.launch { app.preferencesRepo.setHapticIntensity(level) }
            },
            onTestHaptic = { app.hapticEngine.playGestureCommit() },
            onShowImuTraceButtonChange = { enabled ->
                app.hapticEngine.playClickDown()
                scope.launch { app.preferencesRepo.setShowImuTraceButton(enabled) }
            },
            onOsOverrideChange = { os ->
                app.hapticEngine.playKeyTap()
                activeDevice?.let {
                    scope.launch { app.preferencesRepo.updateDeviceOs(it.address, os) }
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TopUtilityStrip(
    connectedDevices: List<HostDevice>,
    activeTargetAddress: String?,
    isSwitchLocked: Boolean,
    fallbackLabel: String,
    fallbackOs: HostOs,
    connectionState: ConnectionState,
    onDeviceClick: () -> Unit,
    onHapticStep: () -> Unit,
    onSwitchDevice: (HostDevice) -> Unit,
    onSettingsClick: () -> Unit
) {
    val isConnected = connectionState is ConnectionState.Connected
    val isConnecting = isSwitchLocked || connectionState is ConnectionState.Connecting
    val canSwipe = connectedDevices.size > 1
    val swipeEnabled = canSwipe && !isSwitchLocked
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val stepThresholdPx = with(density) { 38.dp.toPx() }

    // Hold optimistic target across Disconnecting -> Connecting -> Connected/Fallback
    var optimisticTargetAddress by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(isSwitchLocked, activeTargetAddress) {
        if (!isSwitchLocked && optimisticTargetAddress != null) {
            optimisticTargetAddress = null
        } else if (activeTargetAddress != null && optimisticTargetAddress == activeTargetAddress) {
            // ConnectionState caught up to the optimistic target
            optimisticTargetAddress = null
        }
    }
    val effectiveTargetAddress = optimisticTargetAddress ?: activeTargetAddress

    val activeIndex = remember(connectedDevices, effectiveTargetAddress) {
        connectedDevices.indexOfFirst { it.address == effectiveTargetAddress }.coerceAtLeast(0)
    }

    var isDragging by remember { mutableStateOf(false) }
    var previewIndex by remember { mutableIntStateOf(activeIndex) }
    var slideDirection by remember { mutableIntStateOf(1) }
    var rawDragOffsetPx by remember { mutableFloatStateOf(0f) }
    var settleJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val dragOffsetX = remember { Animatable(0f) }
    val currentHosts by rememberUpdatedState(connectedDevices)
    val currentActiveIndex by rememberUpdatedState(activeIndex)
    val currentEffectiveTarget by rememberUpdatedState(effectiveTargetAddress)
    val currentOnHapticStep by rememberUpdatedState(onHapticStep)
    val currentOnSwitchDevice by rememberUpdatedState(onSwitchDevice)

    LaunchedEffect(activeIndex, isDragging) {
        if (!isDragging) {
            previewIndex = activeIndex
        }
    }

    val safePreviewIndex = if (connectedDevices.isNotEmpty()) {
        previewIndex.coerceIn(0, connectedDevices.lastIndex)
    } else {
        -1
    }
    val displayedDevice = connectedDevices.getOrNull(safePreviewIndex)
    val displayedName = displayedDevice?.displayName ?: fallbackLabel
    val displayedOs = displayedDevice?.activeOs ?: fallbackOs

    // Compact while the finger is down & dragging; expand with spring physics on lift (commit!)
    val pillScaleState = animateFloatAsState(
        targetValue = if (isDragging && swipeEnabled) 0.93f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "pillScale"
    )
    val pillBgState = animateColorAsState(
        targetValue = when {
            isDragging && swipeEnabled -> MaterialTheme.colorScheme.secondaryContainer
            isConnecting -> MaterialTheme.colorScheme.secondaryContainer
            isConnected -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        label = "pillBg"
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Unified swipeable area wrapping the rock-steady pill AND the M3 expressive indicator strip
        Row(
            modifier = Modifier
                .weight(1f)
                .semantics {
                    if (swipeEnabled) {
                        customActions = listOf(
                            CustomAccessibilityAction("Switch to next recent device") {
                                val nextIdx = cycleDeviceIndex(activeIndex, connectedDevices.size, 1)
                                connectedDevices.getOrNull(nextIdx)?.let { target ->
                                    optimisticTargetAddress = target.address
                                    previewIndex = nextIdx
                                    onSwitchDevice(target)
                                }
                                true
                            },
                            CustomAccessibilityAction("Switch to previous recent device") {
                                val prevIdx = cycleDeviceIndex(activeIndex, connectedDevices.size, -1)
                                connectedDevices.getOrNull(prevIdx)?.let { target ->
                                    optimisticTargetAddress = target.address
                                    previewIndex = prevIdx
                                    onSwitchDevice(target)
                                }
                                true
                            }
                        )
                    }
                }
                .pointerInput(swipeEnabled) {
                    if (!swipeEnabled) return@pointerInput
                    var accumDragPx = 0f
                    detectHorizontalDragGestures(
                        onDragStart = {
                            settleJob?.cancel()
                            isDragging = true
                            previewIndex = currentActiveIndex
                            accumDragPx = 0f
                            rawDragOffsetPx = 0f
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            accumDragPx += dragAmount
                            val hosts = currentHosts
                            // Step through recent hosts while finger stays down; NO connect yet!
                            if (accumDragPx <= -stepThresholdPx) {
                                accumDragPx += stepThresholdPx
                                slideDirection = 1
                                previewIndex = cycleDeviceIndex(previewIndex, hosts.size, 1)
                                currentOnHapticStep()
                            } else if (accumDragPx >= stepThresholdPx) {
                                accumDragPx -= stepThresholdPx
                                slideDirection = -1
                                previewIndex = cycleDeviceIndex(previewIndex, hosts.size, -1)
                                currentOnHapticStep()
                            }
                            // Zero-allocation direct state update read strictly in graphicsLayer
                            rawDragOffsetPx = (accumDragPx * 0.24f).coerceIn(-16f, 16f)
                        },
                        onDragEnd = {
                            val target = currentHosts.getOrNull(previewIndex)
                            val releaseOffset = rawDragOffsetPx
                            accumDragPx = 0f
                            settleJob?.cancel()
                            settleJob = scope.launch {
                                dragOffsetX.snapTo(releaseOffset)
                                isDragging = false
                                rawDragOffsetPx = 0f
                                dragOffsetX.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                )
                            }
                            // Immediately lock pill UI onto target & begin serialized handoff
                            if (target != null && target.address != currentEffectiveTarget) {
                                optimisticTargetAddress = target.address
                                currentOnSwitchDevice(target)
                            }
                        },
                        onDragCancel = {
                            val releaseOffset = rawDragOffsetPx
                            accumDragPx = 0f
                            previewIndex = currentActiveIndex
                            settleJob?.cancel()
                            settleJob = scope.launch {
                                dragOffsetX.snapTo(releaseOffset)
                                isDragging = false
                                rawDragOffsetPx = 0f
                                dragOffsetX.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(stiffness = Spring.StiffnessMedium)
                                )
                            }
                        }
                    )
                },
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Fixed-weight morphing pill: draw-phase corner/color/border + layer-phase scale/translation
            // avoids recomposing AnimatedContent & reallocating RoundedCornerShape on every animation frame.
            val pillCornerState = animateDpAsState(
                targetValue = when {
                    isDragging && swipeEnabled -> 16.dp
                    isConnecting -> 18.dp
                    else -> 24.dp
                },
                animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                label = "pillCorner"
            )
            val pillShape = remember(pillCornerState) {
                object : Shape {
                    override fun createOutline(
                        size: Size,
                        layoutDirection: LayoutDirection,
                        density: Density
                    ): Outline {
                        val maxRadius = (minOf(size.width, size.height) * 0.5f).coerceAtLeast(0f)
                        val r = with(density) { pillCornerState.value.toPx() }
                            .coerceIn(0f, maxRadius)
                        return Outline.Rounded(
                            RoundRect(
                                left = 0f,
                                top = 0f,
                                right = size.width,
                                bottom = size.height,
                                cornerRadius = CornerRadius(r, r)
                            )
                        )
                    }
                }
            }
            val pillBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
            val pillBorderWidthPx = with(density) { 1.5.dp.toPx() }
            val pillBorderStroke = remember(pillBorderWidthPx) { Stroke(width = pillBorderWidthPx) }
            val pillContentColor = when {
                isDragging && swipeEnabled -> MaterialTheme.colorScheme.onSecondaryContainer
                isConnecting -> MaterialTheme.colorScheme.onSecondaryContainer
                isConnected -> MaterialTheme.colorScheme.onPrimaryContainer
                else -> MaterialTheme.colorScheme.onSurface
            }
            val showingLiveHost = isConnected && displayedDevice?.address == activeTargetAddress
            val badgeBg = when {
                isConnected && !isConnecting && !(isDragging && swipeEnabled) ->
                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.14f)
                isConnecting || (isDragging && swipeEnabled) ->
                    MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.12f)
                else -> MaterialTheme.colorScheme.surfaceContainerHighest
            }
            val badgeFg = when {
                isConnected && !isConnecting && !(isDragging && swipeEnabled) ->
                    MaterialTheme.colorScheme.onPrimaryContainer
                isConnecting || (isDragging && swipeEnabled) ->
                    MaterialTheme.colorScheme.onSecondaryContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }

            CompositionLocalProvider(LocalContentColor provides pillContentColor) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .graphicsLayer {
                            val s = pillScaleState.value
                            scaleX = s
                            scaleY = s
                            translationX = if (isDragging) rawDragOffsetPx else dragOffsetX.value
                            shape = pillShape
                            clip = true
                        }
                        .drawBehind {
                            drawRect(color = pillBgState.value)
                            if (isDragging && swipeEnabled) {
                                val borderW = size.width - pillBorderWidthPx
                                val borderH = size.height - pillBorderWidthPx
                                if (borderW > 0f && borderH > 0f) {
                                    val maxRadius = (minOf(size.width, size.height) * 0.5f).coerceAtLeast(0f)
                                    val r = pillCornerState.value.toPx().coerceIn(0f, maxRadius)
                                    val half = pillBorderWidthPx * 0.5f
                                    drawRoundRect(
                                        color = pillBorderColor,
                                        topLeft = Offset(half, half),
                                        size = Size(borderW, borderH),
                                        cornerRadius = CornerRadius((r - half).coerceAtLeast(0f)),
                                        style = pillBorderStroke
                                    )
                                }
                            }
                        }
                        .clickable(role = Role.Button, onClick = onDeviceClick)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (isConnecting) {
                            LoadingIndicator(
                                modifier = Modifier.size(22.dp),
                                color = pillContentColor
                            )
                        } else {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(20.dp)
                            ) {
                                Icon(
                                    imageVector = if (showingLiveHost) {
                                        Icons.Rounded.BluetoothConnected
                                    } else {
                                        Icons.Rounded.Bluetooth
                                    },
                                    contentDescription = null,
                                    tint = pillContentColor,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        AnimatedContent(
                            targetState = displayedName to displayedOs,
                            transitionSpec = {
                                (slideInHorizontally { width -> slideDirection * (width / 4) } + fadeIn()) togetherWith
                                    (slideOutHorizontally { width -> -slideDirection * (width / 4) } + fadeOut())
                            },
                            modifier = Modifier.weight(1f),
                            label = "pillDeviceLabel"
                        ) { label ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f, fill = false)
                                ) {
                                    if (showingLiveHost && !isConnecting) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .background(
                                                    color = MaterialTheme.colorScheme.tertiary,
                                                    shape = CircleShape
                                                )
                                        )
                                    }
                                    Text(
                                        text = truncateDeviceName(label.first),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = pillContentColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = badgeBg
                                ) {
                                    Text(
                                        text = label.second.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = badgeFg,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // M3 Expressive minimal capsule indicators beside the right of the pill with balanced padding
            AnimatedVisibility(
                visible = canSwipe,
                enter = expandHorizontally(expandFrom = Alignment.Start) + fadeIn(),
                exit = shrinkHorizontally(shrinkTowards = Alignment.Start) + fadeOut()
            ) {
                if (connectedDevices.size <= 4) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier
                            .padding(horizontal = 8.dp)
                            .height(44.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            connectedDevices.forEachIndexed { idx, host ->
                                val selected = idx == safePreviewIndex
                                val segmentWidthState = animateDpAsState(
                                    targetValue = if (selected) 24.dp else 10.dp,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMedium
                                    ),
                                    label = "expressiveSegmentWidth"
                                )
                                val segmentColorState = animateColorAsState(
                                    targetValue = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
                                    },
                                    label = "expressiveSegmentColor"
                                )
                                val segmentRadiusState = animateDpAsState(
                                    targetValue = if (selected) 5.dp else 3.dp,
                                    animationSpec = spring(stiffness = Spring.StiffnessMedium),
                                    label = "expressiveSegmentRadius"
                                )
                                // Layout-phase width + draw-phase radius/color: zero recomposition per tick
                                Box(
                                    modifier = Modifier
                                        .layout { measurable, constraints ->
                                            val wPx = segmentWidthState.value.roundToPx()
                                            val hPx = 9.dp.roundToPx()
                                            val placeable = measurable.measure(
                                                constraints.copy(
                                                    minWidth = wPx,
                                                    maxWidth = wPx,
                                                    minHeight = hPx,
                                                    maxHeight = hPx
                                                )
                                            )
                                            layout(wPx, hPx) { placeable.placeRelative(0, 0) }
                                        }
                                        .graphicsLayer {
                                            alpha = if (isSwitchLocked && !selected) 0.45f else 1f
                                        }
                                        .drawBehind {
                                            val r = segmentRadiusState.value.toPx()
                                            drawRoundRect(
                                                color = segmentColorState.value,
                                                cornerRadius = CornerRadius(r, r)
                                            )
                                        }
                                        .clickable(enabled = !isSwitchLocked) {
                                            if (host.address != effectiveTargetAddress) {
                                                slideDirection = if (idx > activeIndex) 1 else -1
                                                previewIndex = idx
                                                optimisticTargetAddress = host.address
                                                onHapticStep()
                                                onSwitchDevice(host)
                                            }
                                        }
                                )
                            }
                        }
                    }
                } else {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier
                            .padding(horizontal = 8.dp)
                            .height(44.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            Text(
                                text = "${safePreviewIndex + 1}/${connectedDevices.size}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        if (!canSwipe) {
            Spacer(Modifier.width(8.dp))
        }

        FilledTonalIconButton(
            onClick = onSettingsClick,
            modifier = Modifier.size(44.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = "Settings and calibration"
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BottomModeDock(
    selectedMode: InputMode,
    imeOpen: Boolean,
    onSelectMode: (InputMode) -> Unit,
    onToggleIme: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = CircleShape,
            tonalElevation = 3.dp,
            modifier = Modifier
                .weight(1f)
                .height(56.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val modes = InputMode.entries
                modes.forEachIndexed { index, mode ->
                    val shapes = when (index) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        modes.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    }
                    ToggleButton(
                        checked = selectedMode == mode,
                        onCheckedChange = { onSelectMode(mode) },
                        shapes = shapes,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        modifier = Modifier.weight(if (mode == InputMode.TRACKPAD) 1.2f else 1f)
                    ) {
                        Icon(
                            imageVector = when (mode) {
                                InputMode.MOUSE -> Icons.Rounded.Mouse
                                InputMode.TRACKPAD -> Icons.Rounded.TouchApp
                                InputMode.COMBO -> Icons.Rounded.KeyboardAlt
                            },
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Clip
                        )
                    }
                }
            }
        }

        FilledIconToggleButton(
            checked = imeOpen,
            onCheckedChange = { onToggleIme() },
            modifier = Modifier.size(56.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Keyboard,
                contentDescription = "Toggle native Android keyboard"
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SideModeRail(
    selectedMode: InputMode,
    imeOpen: Boolean,
    onSelectMode: (InputMode) -> Unit,
    onToggleIme: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(30.dp),
        tonalElevation = 3.dp,
        modifier = Modifier
            .width(80.dp)
            .fillMaxHeight()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            InputMode.entries.forEach { mode ->
                val selected = selectedMode == mode
                val pillColor by animateColorAsState(
                    targetValue = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    label = "railPillColor"
                )
                val iconTint by animateColorAsState(
                    targetValue = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    label = "railIconTint"
                )
                val pillCorner by animateDpAsState(
                    targetValue = if (selected) 20.dp else 14.dp,
                    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                    label = "railPillCorner"
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.clickable { onSelectMode(mode) }
                ) {
                    Surface(
                        color = pillColor,
                        shape = RoundedCornerShape(pillCorner),
                        modifier = Modifier.size(width = 60.dp, height = 42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = when (mode) {
                                    InputMode.MOUSE -> Icons.Rounded.Mouse
                                    InputMode.TRACKPAD -> Icons.Rounded.TouchApp
                                    InputMode.COMBO -> Icons.Rounded.KeyboardAlt
                                },
                                contentDescription = mode.label,
                                tint = iconTint,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                    Text(
                        text = mode.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Clip
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FilledIconToggleButton(
                    checked = imeOpen,
                    onCheckedChange = { onToggleIme() },
                    modifier = Modifier.size(50.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Keyboard,
                        contentDescription = "Toggle native Android keyboard",
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = "IME",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = if (imeOpen) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun VolumeOverlayPill(
    volumeUp: Boolean?,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = volumeUp != null,
        enter = fadeIn() + scaleIn(initialScale = 0.86f),
        exit = fadeOut() + scaleOut(targetScale = 0.92f),
        modifier = modifier
    ) {
        val isUp = volumeUp == true
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(50),
            tonalElevation = 6.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (isUp) {
                        Icons.AutoMirrored.Rounded.VolumeUp
                    } else {
                        Icons.AutoMirrored.Rounded.VolumeDown
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = if (isUp) "Volume Up" else "Volume Down",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }
}
