package com.uncanny.polygamouse

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardAlt
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uncanny.polygamouse.data.bluetooth.HidForegroundService
import com.uncanny.polygamouse.data.sensors.AirMouseSensorEngine
import com.uncanny.polygamouse.domain.gesture.OsShortcutMapper
import com.uncanny.polygamouse.domain.model.AppPreferences
import com.uncanny.polygamouse.domain.model.ConnectionState
import com.uncanny.polygamouse.domain.model.HostDevice
import com.uncanny.polygamouse.domain.model.HostOs
import com.uncanny.polygamouse.domain.model.InputMode
import com.uncanny.polygamouse.domain.model.cycleDeviceIndex
import com.uncanny.polygamouse.ui.combo.ComboScreen
import com.uncanny.polygamouse.ui.components.DeviceSwitcherSheet
import com.uncanny.polygamouse.ui.components.QuickSettingsSheet
import com.uncanny.polygamouse.ui.keyboard.ImeHidBridgeStrip
import com.uncanny.polygamouse.ui.mouse.MouseScreen
import com.uncanny.polygamouse.ui.theme.PolygamouseTheme
import com.uncanny.polygamouse.ui.trackpad.TrackpadSurface
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        val app = application as PolygamouseApp
        setContent {
            PolygamouseTheme {
                PolygamouseRoot(app = app)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PolygamouseRoot(app: PolygamouseApp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val prefs by app.preferencesRepo.preferencesFlow.collectAsStateWithLifecycle(
        initialValue = AppPreferences()
    )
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

    // Only show hosts that have actually connected before in Saved Hosts & prefer saved aliases/OS
    val savedHosts = remember(prefs.savedDevices) {
        prefs.savedDevices.filter { it.lastConnectedEpochMs > 0L }
    }
    val connectedHostsForPill = remember(connectedDevices, savedHosts) {
        val savedByAddr = savedHosts.associateBy { it.address }
        connectedDevices.map { live -> savedByAddr[live.address] ?: live }
    }
    val connectedAddresses = remember(connectedDevices) {
        connectedDevices.map { it.address }.toSet()
    }

    // Active device resolution (active target > lastActive in saved > first saved)
    val connectedAddress = activeTargetAddress ?: (connectionState as? ConnectionState.Connected)?.address
    val activeDevice = remember(savedHosts, connectedHostsForPill, connectedAddress, prefs.lastActiveAddress) {
        connectedHostsForPill.find { it.address == connectedAddress }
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

    LaunchedEffect(mouseDpi, mouseAccel, prefs.surfaceProfile, prefs.mouseSmoothing) {
        sensorEngine.updateTuning(
            dpi = mouseDpi,
            acceleration = mouseAccel,
            profile = prefs.surfaceProfile,
            smoothing = prefs.mouseSmoothing
        )
    }

    LaunchedEffect(prefs.mouseTrackingMode) {
        sensorEngine.setTrackingMode(prefs.mouseTrackingMode)
    }

    DisposableEffect(currentMode) {
        if (currentMode == InputMode.MOUSE) {
            sensorEngine.start()
        } else {
            sensorEngine.stop()
        }
        onDispose {
            sensorEngine.stop()
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // ── Top Utility Strip ────────────────────────────────────────────────
            TopUtilityStrip(
                connectedDevices = connectedHostsForPill,
                activeTargetAddress = connectedAddress,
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

            // Transient connecting/discoverable wavy indicator
            if (connectionState is ConnectionState.Connecting ||
                connectionState == ConnectionState.Registering ||
                connectionState == ConnectionState.Discoverable
            ) {
                LinearWavyProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                )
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
                                    app.hidController.dispatchAction(OsShortcutMapper.map(action, activeOs))
                                },
                                onHapticClickDown = app.hapticEngine::playClickDown,
                                onHapticClickRelease = app.hapticEngine::playClickRelease,
                                onHapticSecondaryClick = app.hapticEngine::playSecondaryClick,
                                onHapticScrollTick = app.hapticEngine::playScrollTick,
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
                                onOpenIme = { showImeBridge = true },
                                onMove = { dx, dy -> app.hidController.queueMouseMove(dx, dy) },
                                onScroll = { wy, px -> app.hidController.queueMouseScroll(wy, px) },
                                onButtonState = { mask, down -> app.hidController.setMouseButton(mask, down) },
                                onClick = { mask -> app.hidController.clickMouseButton(mask) },
                                onGestureAction = { action ->
                                    app.hidController.dispatchAction(OsShortcutMapper.map(action, activeOs))
                                },
                                onSendKey = { mods, key -> app.hidController.sendKeyPress(mods, key) },
                                onSendConsumer = { usage -> app.hidController.sendConsumerUsage(usage) },
                                onHapticClickDown = app.hapticEngine::playClickDown,
                                onHapticClickRelease = app.hapticEngine::playClickRelease,
                                onHapticSecondaryClick = app.hapticEngine::playSecondaryClick,
                                onHapticScrollTick = app.hapticEngine::playScrollTick,
                                onHapticGestureCommit = app.hapticEngine::playGestureCommit,
                                onHapticDragToggle = app.hapticEngine::playDragToggle,
                                onHapticKeyTap = app.hapticEngine::playKeyTap
                            )
                        }
                    }
                }
            }

            // ── Native Android IME Bridge (accessible from any mode) ─────────────
            ImeHidBridgeStrip(
                visible = showImeBridge,
                onSendKey = { mods, key -> app.hidController.sendKeyPress(mods, key) },
                onDismiss = { showImeBridge = false }
            )

            // ── Bottom Expressive Control Dock ───────────────────────────────────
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

    if (showDeviceSheet) {
        DeviceSwitcherSheet(
            savedDevices = savedHosts,
            connectedAddresses = connectedAddresses,
            activeTargetAddress = connectedAddress,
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
            mouseDpi = mouseDpi,
            mouseAcceleration = mouseAccel,
            surfaceProfile = prefs.surfaceProfile,
            mouseSmoothing = prefs.mouseSmoothing,
            trackpadSpeed = trackpadSpeed,
            naturalScroll = naturalScroll,
            hapticIntensity = prefs.hapticIntensity,
            gestureConfig = prefs.gestureConfig,
            onDismiss = { showSettingsSheet = false },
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
            onOsOverrideChange = { os ->
                app.hapticEngine.playKeyTap()
                activeDevice?.let {
                    scope.launch { app.preferencesRepo.updateDeviceOs(it.address, os) }
                }
            }
        )
    }
}

@Composable
private fun TopUtilityStrip(
    connectedDevices: List<HostDevice>,
    activeTargetAddress: String?,
    fallbackLabel: String,
    fallbackOs: HostOs,
    connectionState: ConnectionState,
    onDeviceClick: () -> Unit,
    onHapticStep: () -> Unit,
    onSwitchDevice: (HostDevice) -> Unit,
    onSettingsClick: () -> Unit
) {
    val isConnected = connectionState is ConnectionState.Connected
    val isConnecting = connectionState is ConnectionState.Connecting
    val canSwipe = connectedDevices.size > 1
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val stepThresholdPx = with(density) { 38.dp.toPx() }

    val activeIndex = remember(connectedDevices, activeTargetAddress) {
        connectedDevices.indexOfFirst { it.address == activeTargetAddress }.coerceAtLeast(0)
    }

    var isDragging by remember { mutableStateOf(false) }
    var previewIndex by remember { mutableIntStateOf(activeIndex) }
    var slideDirection by remember { mutableIntStateOf(1) }
    var accumDragPx by remember { mutableFloatStateOf(0f) }
    val dragOffsetX = remember { Animatable(0f) }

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
    val pillScale by animateFloatAsState(
        targetValue = if (isDragging && canSwipe) 0.93f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "pillScale"
    )
    val pillBg by animateColorAsState(
        targetValue = when {
            isDragging && canSwipe -> MaterialTheme.colorScheme.secondaryContainer
            isConnected -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        label = "pillBg"
    )
    val pillHorizontalPadding by animateDpAsState(
        targetValue = if (isDragging && canSwipe) 12.dp else 14.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "pillPad"
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            onClick = onDeviceClick,
            shape = CircleShape,
            color = pillBg,
            border = BorderStroke(
                width = 1.dp,
                color = if (isConnected || (isDragging && canSwipe)) {
                    MaterialTheme.colorScheme.primary.copy(alpha = if (isDragging) 0.85f else 0.6f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                }
            ),
            modifier = Modifier
                .weight(1f, fill = false)
                .graphicsLayer {
                    scaleX = pillScale
                    scaleY = pillScale
                    translationX = dragOffsetX.value
                }
                .semantics {
                    if (canSwipe) {
                        customActions = listOf(
                            CustomAccessibilityAction("Switch to next connected device") {
                                val nextIdx = cycleDeviceIndex(activeIndex, connectedDevices.size, 1)
                                connectedDevices.getOrNull(nextIdx)?.let(onSwitchDevice)
                                true
                            },
                            CustomAccessibilityAction("Switch to previous connected device") {
                                val prevIdx = cycleDeviceIndex(activeIndex, connectedDevices.size, -1)
                                connectedDevices.getOrNull(prevIdx)?.let(onSwitchDevice)
                                true
                            }
                        )
                    }
                }
                .pointerInput(canSwipe, connectedDevices) {
                    if (!canSwipe) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = {
                            isDragging = true
                            previewIndex = activeIndex
                            accumDragPx = 0f
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            accumDragPx += dragAmount
                            // Step through connected hosts while finger stays down; NO connect yet!
                            if (accumDragPx <= -stepThresholdPx) {
                                accumDragPx += stepThresholdPx
                                slideDirection = 1
                                previewIndex = cycleDeviceIndex(previewIndex, connectedDevices.size, 1)
                                onHapticStep()
                            } else if (accumDragPx >= stepThresholdPx) {
                                accumDragPx -= stepThresholdPx
                                slideDirection = -1
                                previewIndex = cycleDeviceIndex(previewIndex, connectedDevices.size, -1)
                                onHapticStep()
                            }
                            val rubberBand = (accumDragPx * 0.24f).coerceIn(-18f, 18f)
                            scope.launch { dragOffsetX.snapTo(rubberBand) }
                        },
                        onDragEnd = {
                            val target = connectedDevices.getOrNull(previewIndex)
                            isDragging = false
                            accumDragPx = 0f
                            scope.launch {
                                dragOffsetX.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                )
                            }
                            // Only switch once the finger lifts and the pill expands back!
                            if (target != null && target.address != activeTargetAddress) {
                                onSwitchDevice(target)
                            }
                        },
                        onDragCancel = {
                            isDragging = false
                            accumDragPx = 0f
                            previewIndex = activeIndex
                            scope.launch {
                                dragOffsetX.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(stiffness = Spring.StiffnessMedium)
                                )
                            }
                        }
                    )
                }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = pillHorizontalPadding, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isConnecting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Icon(
                        imageVector = if (isConnected) {
                            Icons.Rounded.BluetoothConnected
                        } else {
                            Icons.Rounded.Bluetooth
                        },
                        contentDescription = null,
                        tint = if (isConnected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(18.dp)
                    )
                }

                AnimatedContent(
                    targetState = displayedName to displayedOs,
                    transitionSpec = {
                        (slideInHorizontally { width -> slideDirection * (width / 3) } + fadeIn()) togetherWith
                            (slideOutHorizontally { width -> -slideDirection * (width / 3) } + fadeOut())
                    },
                    label = "pillDeviceLabel"
                ) { label ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = label.first,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest
                        ) {
                            Text(
                                text = label.second.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                if (canSwipe) {
                    if (connectedDevices.size <= 5) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            connectedDevices.indices.forEach { idx ->
                                val selected = idx == safePreviewIndex
                                val dotWidth by animateDpAsState(
                                    targetValue = if (selected) 10.dp else 4.dp,
                                    animationSpec = spring(stiffness = Spring.StiffnessMedium),
                                    label = "pillDotWidth"
                                )
                                Box(
                                    modifier = Modifier
                                        .size(width = dotWidth, height = 4.dp)
                                        .background(
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                            },
                                            shape = CircleShape
                                        )
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "${safePreviewIndex + 1}/${connectedDevices.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Spacer(Modifier.width(8.dp))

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
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = CircleShape,
            modifier = Modifier
                .weight(1f)
                .height(54.dp)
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
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = when (mode) {
                                InputMode.MOUSE -> Icons.Rounded.Mouse
                                InputMode.TRACKPAD -> Icons.Rounded.TouchApp
                                InputMode.COMBO -> Icons.Rounded.KeyboardAlt
                            },
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Clip
                        )
                    }
                }
            }
        }

        FilledIconToggleButton(
            checked = imeOpen,
            onCheckedChange = { onToggleIme() },
            modifier = Modifier.size(54.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Keyboard,
                contentDescription = "Toggle native Android keyboard"
            )
        }
    }
}
