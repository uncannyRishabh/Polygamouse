package com.uncanny.polygamouse.data.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppQosSettings
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.uncanny.polygamouse.domain.model.ConnectionState
import com.uncanny.polygamouse.domain.model.HidAction
import com.uncanny.polygamouse.domain.model.HostDevice
import com.uncanny.polygamouse.domain.model.MouseButtons
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/**
 * Low-latency clientless Bluetooth HID Device engine inspired by GhostBoard:
 *  - Dedicated single-threaded HID executor so sendReport() never blocks the main thread.
 *  - ~125Hz (8ms) coalescing loop accumulating relative mouse X/Y/scroll deltas to prevent buffer bloat.
 *  - Idle wake-up pulse after 2.5s of inactivity to exit Bluetooth sniff mode promptly.
 *  - Preserves active mouse button bitmask across all subsequent move/scroll reports (click-and-drag).
 */
class BluetoothHidController(
    context: Context,
    private val onHostConnected: (HostDevice) -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val bluetoothManager: BluetoothManager? =
        appContext.getSystemService(BluetoothManager::class.java)
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager?.adapter

    private val hidExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "PolygamouseHidSender").apply { isDaemon = true }
    }
    private val hidDispatcher = hidExecutor.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + hidDispatcher)

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Unregistered)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _bondedDevices = MutableStateFlow<List<HostDevice>>(emptyList())
    val bondedDevices: StateFlow<List<HostDevice>> = _bondedDevices.asStateFlow()

    private val _connectedDevices = MutableStateFlow<List<HostDevice>>(emptyList())
    val connectedDevices: StateFlow<List<HostDevice>> = _connectedDevices.asStateFlow()

    private val _activeTargetAddress = MutableStateFlow<String?>(null)
    val activeTargetAddress: StateFlow<String?> = _activeTargetAddress.asStateFlow()

    private val _nearbyDevices = MutableStateFlow<List<HostDevice>>(emptyList())
    val nearbyDevices: StateFlow<List<HostDevice>> = _nearbyDevices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _bondingAddress = MutableStateFlow<String?>(null)
    val bondingAddress: StateFlow<String?> = _bondingAddress.asStateFlow()

    private val _scanPermissionRequired = MutableStateFlow(false)
    val scanPermissionRequired: StateFlow<Boolean> = _scanPermissionRequired.asStateFlow()

    private val _discoverableRemainingSec = MutableStateFlow(0)
    val discoverableRemainingSec: StateFlow<Int> = _discoverableRemainingSec.asStateFlow()

    private val _discoverableDurationSec = MutableStateFlow(180)
    val discoverableDurationSec: StateFlow<Int> = _discoverableDurationSec.asStateFlow()

    private val _hostNotice = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val hostNotice: SharedFlow<String> = _hostNotice.asSharedFlow()

    private val connectedLock = Any()
    private val connectedDeviceMap = LinkedHashMap<String, BluetoothDevice>()
    private val discoveredLock = Any()
    private val discoveredByAddr = LinkedHashMap<String, HostDevice>()

    @Volatile
    private var hidDevice: BluetoothHidDevice? = null

    @Volatile
    private var activeDevice: BluetoothDevice? = null

    @Volatile
    private var pendingSwitchTarget: Pair<String, String>? = null

    @Volatile
    private var previousConnectedHost: Pair<String, String>? = null

    @Volatile
    private var isAttemptingFallbackReconnect: Boolean = false

    @Volatile
    private var pendingBondConnectAddress: String? = null

    @Volatile
    private var pendingConnectAfterRegisterAddress: String? = null

    @Volatile
    private var pendingConnectAfterDisconnectAddress: String? = null

    @Volatile
    private var isDiscoveryReceiverRegistered: Boolean = false

    @Volatile
    private var isScanModeReceiverRegistered: Boolean = false

    @Volatile
    private var isRegistered: Boolean = false

    @Volatile
    private var isRegistering: Boolean = false

    @Volatile
    private var isDiscoverableMode: Boolean = false

    private var discoverableTimerJob: Job? = null
    private var connectTimeoutJob: Job? = null
    private var disconnectFallbackJob: Job? = null

    // Coalesced pointer/scroll state (lock-free accumulators for 120Hz+ touch & sensor threads)
    private val pendingDeltaX = AtomicInteger(0)
    private val pendingDeltaY = AtomicInteger(0)
    private val pendingWheelY = AtomicInteger(0)
    private val pendingPanX = AtomicInteger(0)
    private val hasPendingMouseReport = AtomicBoolean(false)
    private val activeButtonMask = AtomicInteger(MouseButtons.NONE)
    private val lastReportTimestampMs = AtomicLong(0L)

    private sealed interface HidReportCommand {
        data class KeyChord(
            val modifiers: Int,
            val keyCodes: List<Int>,
            val holdMs: Long,
            val gapMs: Long = KEY_GAP_MS
        ) : HidReportCommand
        data class KeyDown(val modifiers: Int, val keyCodes: List<Int>) : HidReportCommand
        data object KeyUp : HidReportCommand
        data class ConsumerPulse(val usageId: Int, val holdMs: Long) : HidReportCommand
    }

    private val commandChannel = Channel<HidReportCommand>(capacity = Channel.UNLIMITED)

    // Sub-pixel remainders stay confined to the sender/controller caller safely
    private var remainderX = 0f
    private var remainderY = 0f
    private val remainderLock = Any()

    init {
        startMouseCoalescingLoop()
        startCommandQueueLoop()
    }

    fun hasBluetoothPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.BLUETOOTH_ADVERTISE
                ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun isBluetoothEnabled(): Boolean = bluetoothAdapter?.isEnabled == true

    fun start() {
        val adapter = bluetoothAdapter ?: run {
            _connectionState.value = ConnectionState.Error("Bluetooth unavailable on this device")
            return
        }
        if (!hasBluetoothPermissions()) {
            _connectionState.value = ConnectionState.PermissionRequired
            return
        }
        if (!adapter.isEnabled) {
            _connectionState.value = ConnectionState.BluetoothDisabled
            return
        }
        registerScanModeReceiverIfNeeded()
        if (hidDevice != null) {
            if (!isRegistered) registerHidApp()
            refreshBondedDevices()
            syncConnectedDevicesFromProxy()
            return
        }

        _connectionState.value = ConnectionState.Registering
        try {
            adapter.getProfileProxy(appContext, profileListener, BluetoothProfile.HID_DEVICE)
        } catch (e: SecurityException) {
            Log.e(TAG, "Missing Bluetooth permission while acquiring HID proxy", e)
            _connectionState.value = ConnectionState.PermissionRequired
        }
    }

    fun stop() {
        stopNearbyScan()
        unregisterDiscoveryReceiver()
        unregisterScanModeReceiver()
        clearDiscoverableState()
        scope.launch {
            try {
                disconnectInternal()
                val proxy = hidDevice
                if (proxy != null && isRegistered && hasBluetoothPermissions()) {
                    @SuppressLint("MissingPermission")
                    proxy.unregisterApp()
                }
                if (proxy != null) {
                    bluetoothAdapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, proxy)
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "SecurityException during stop()", e)
            } finally {
                synchronized(connectedLock) {
                    connectedDeviceMap.clear()
                    _connectedDevices.value = emptyList()
                }
                hidDevice = null
                activeDevice = null
                _activeTargetAddress.value = null
                pendingSwitchTarget = null
                isRegistered = false
                _connectionState.value = ConnectionState.Unregistered
            }
        }
    }

    fun release() {
        stop()
        scope.cancel()
        hidExecutor.shutdownNow()
    }

    fun refreshBondedDevices() {
        if (!hasBluetoothPermissions()) return
        val adapter = bluetoothAdapter ?: return
        try {
            @SuppressLint("MissingPermission")
            val bonded = adapter.bondedDevices.orEmpty()
            _bondedDevices.value = bonded
                .map { HostOsDetector.toHostDevice(it) }
                .sortedBy { it.displayName.lowercase() }
        } catch (e: SecurityException) {
            Log.e(TAG, "Unable to read bonded devices", e)
        }
    }

    /**
     * Starts Classic Bluetooth discovery for the Nearby Devices view.
     * Results stream into [nearbyDevices]; automatically stops on [stopNearbyScan] or connect/bond.
     */
    fun startNearbyScan() {
        val adapter = bluetoothAdapter ?: return
        if (!adapter.isEnabled || !hasBluetoothPermissions()) {
            _isScanning.value = false
            return
        }
        if (!hasScanPermission()) {
            _scanPermissionRequired.value = true
            _isScanning.value = false
            return
        }
        _scanPermissionRequired.value = false
        registerDiscoveryReceiverIfNeeded()
        synchronized(discoveredLock) {
            discoveredByAddr.clear()
            _nearbyDevices.value = emptyList()
        }
        try {
            @SuppressLint("MissingPermission")
            if (adapter.isDiscovering) {
                adapter.cancelDiscovery()
            }
            @SuppressLint("MissingPermission")
            val started = adapter.startDiscovery()
            _isScanning.value = started
        } catch (e: SecurityException) {
            Log.w(TAG, "Missing scan permission for discovery", e)
            _scanPermissionRequired.value = true
            _isScanning.value = false
        }
    }

    fun stopNearbyScan() {
        val adapter = bluetoothAdapter
        try {
            if (adapter != null && hasScanPermission()) {
                @SuppressLint("MissingPermission")
                if (adapter.isDiscovering) {
                    adapter.cancelDiscovery()
                }
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Unable to cancel discovery", e)
        } finally {
            _isScanning.value = false
            if (pendingBondConnectAddress == null) {
                unregisterDiscoveryReceiver()
            }
        }
    }

    /**
     * Connects immediately if [address] is already bonded/connected; otherwise initiates Bluetooth
     * bonding first and auto-connects once `BOND_BONDED` completes.
     */
    fun connectOrBond(address: String) {
        if (!hasBluetoothPermissions()) {
            _connectionState.value = ConnectionState.PermissionRequired
            return
        }
        val adapter = bluetoothAdapter ?: return
        if (!adapter.isEnabled) {
            _connectionState.value = ConnectionState.BluetoothDisabled
            return
        }
        stopNearbyScan()
        try {
            val target = adapter.getRemoteDevice(address)
            @SuppressLint("MissingPermission")
            val bondState = target.bondState
            if (bondState == BluetoothDevice.BOND_BONDED) {
                switchOrConnect(address)
            } else {
                registerDiscoveryReceiverIfNeeded()
                pendingBondConnectAddress = address
                _bondingAddress.value = address
                @SuppressLint("MissingPermission")
                val started = target.createBond()
                if (!started) {
                    pendingBondConnectAddress = null
                    _bondingAddress.value = null
                    _connectionState.value = ConnectionState.Error("Could not start pairing with ${safeDeviceName(target)}")
                }
            }
        } catch (e: IllegalArgumentException) {
            _connectionState.value = ConnectionState.Error("Invalid Bluetooth address")
        } catch (e: SecurityException) {
            pendingBondConnectAddress = null
            _bondingAddress.value = null
            _connectionState.value = ConnectionState.PermissionRequired
        }
    }

    /**
     * Single-target handoff: if [address] is already connected at the HID profile level,
     * switches report routing immediately without tearing down its link. Otherwise connects.
     */
    fun switchOrConnect(address: String) {
        val existingConnected = synchronized(connectedLock) { connectedDeviceMap[address] }
        if (existingConnected != null) {
            scope.launch {
                val prev = activeDevice
                if (prev != null && prev.address != address) {
                    clearInputsForHandoff()
                }
                activeDevice = existingConnected
                pendingSwitchTarget = null
                _activeTargetAddress.value = address
                lastReportTimestampMs.set(System.currentTimeMillis())
                _connectionState.value = ConnectionState.Connected(safeDeviceName(existingConnected), address)
            }
        } else {
            connect(address)
        }
    }

    fun connect(address: String) {
        if (!hasBluetoothPermissions()) {
            _connectionState.value = ConnectionState.PermissionRequired
            return
        }
        val adapter = bluetoothAdapter ?: return
        if (!adapter.isEnabled) {
            _connectionState.value = ConnectionState.BluetoothDisabled
            return
        }
        stopNearbyScan()
        scope.launch {
            val proxy = hidDevice ?: run {
                pendingConnectAfterRegisterAddress = address
                start()
                return@launch
            }
            val target = try {
                adapter.getRemoteDevice(address)
            } catch (e: IllegalArgumentException) {
                pendingSwitchTarget = null
                pendingConnectAfterRegisterAddress = null
                _connectionState.value = ConnectionState.Error("Invalid Bluetooth address")
                return@launch
            }
            val targetName = safeDeviceName(target)
            if (!isRegistered) {
                Log.i(TAG, "HID app not registered yet; queueing connect to $targetName ($address)")
                pendingConnectAfterRegisterAddress = address
                pendingSwitchTarget = address to targetName
                _connectionState.value = ConnectionState.Connecting(targetName, address)
                registerHidApp()
                return@launch
            }
            connectWithRegisteredProxy(proxy, target, targetName, address)
        }
    }

    private fun connectWithRegisteredProxy(
        proxy: BluetoothHidDevice,
        target: BluetoothDevice,
        targetName: String,
        address: String
    ) {
        try {
            val alreadyConnected = synchronized(connectedLock) { connectedDeviceMap[address] }
            if (alreadyConnected != null) {
                clearInputsForHandoff()
                activeDevice = alreadyConnected
                pendingSwitchTarget = null
                _activeTargetAddress.value = address
                _connectionState.value = ConnectionState.Connected(safeDeviceName(alreadyConnected), address)
                return
            }
            val current = activeDevice
            pendingSwitchTarget = address to targetName
            if (current != null && current.address != address) {
                // Remember previous live host so we can seamlessly reconnect if target is unavailable.
                previousConnectedHost = current.address to safeDeviceName(current)
                isAttemptingFallbackReconnect = false
                // Android's bta_hd state machine drops connect() called in the same tick as disconnect().
                // Serialize: disconnect current host, wait for STATE_DISCONNECTED + brief settle, then connect.
                Log.i(TAG, "Switching host: disconnecting ${current.address} before connecting $targetName ($address)")
                pendingConnectAfterDisconnectAddress = address
                clearInputsForHandoff()
                _connectionState.value = ConnectionState.Connecting(targetName, address)
                startDisconnectFallbackTimer(address, targetName)
                @SuppressLint("MissingPermission")
                proxy.disconnect(current)
                return
            }
            pendingConnectAfterDisconnectAddress = null
            disconnectFallbackJob?.cancel()
            disconnectFallbackJob = null
            _connectionState.value = ConnectionState.Connecting(targetName, address)
            startConnectTimeoutTimer(address, targetName)
            Log.i(TAG, "Initiating HID connect() to $targetName ($address)")
            @SuppressLint("MissingPermission")
            val initiated = proxy.connect(target)
            Log.i(TAG, "proxy.connect($address) returned $initiated")
            if (!initiated) {
                connectTimeoutJob?.cancel()
                pendingSwitchTarget = null
                handleConnectUnavailable(address, targetName)
            }
        } catch (e: SecurityException) {
            connectTimeoutJob?.cancel()
            disconnectFallbackJob?.cancel()
            pendingConnectAfterDisconnectAddress = null
            pendingSwitchTarget = null
            previousConnectedHost = null
            Log.e(TAG, "Permission revoked while connecting", e)
            _connectionState.value = ConnectionState.PermissionRequired
        }
    }

    private fun handleConnectUnavailable(failedAddress: String, failedName: String) {
        val prev = previousConnectedHost
        if (!isAttemptingFallbackReconnect && prev != null && prev.first != failedAddress) {
            isAttemptingFallbackReconnect = true
            previousConnectedHost = null
            Log.w(TAG, "$failedName unavailable; reconnecting to previous host ${prev.second} (${prev.first})")
            _hostNotice.tryEmit("$failedName wasn't available — reconnecting to ${prev.second}")
            launchConnectAfterSettle(prev.first, settleMs = HANDOFF_SETTLE_DELAY_MS)
        } else {
            val wasFallback = isAttemptingFallbackReconnect
            isAttemptingFallbackReconnect = false
            previousConnectedHost = null
            val message = if (wasFallback) {
                "Couldn't reconnect to $failedName either"
            } else {
                "$failedName isn't available right now"
            }
            _hostNotice.tryEmit(message)
            _connectionState.value = if (isRegistered) {
                if (isDiscoverableMode) ConnectionState.Discoverable else ConnectionState.Ready
            } else {
                ConnectionState.Error(message)
            }
        }
    }

    private fun startDisconnectFallbackTimer(targetAddress: String, targetName: String) {
        disconnectFallbackJob?.cancel()
        disconnectFallbackJob = scope.launch {
            delay(DISCONNECT_SETTLE_TIMEOUT_MS)
            if (pendingConnectAfterDisconnectAddress == targetAddress) {
                Log.w(TAG, "STATE_DISCONNECTED timeout; proceeding to connect $targetName ($targetAddress)")
                pendingConnectAfterDisconnectAddress = null
                launchConnectAfterSettle(targetAddress, settleMs = 0L)
            }
        }
    }

    private fun startConnectTimeoutTimer(targetAddress: String, targetName: String) {
        connectTimeoutJob?.cancel()
        connectTimeoutJob = scope.launch {
            delay(CONNECT_TIMEOUT_MS)
            val state = _connectionState.value
            if (state is ConnectionState.Connecting && state.address == targetAddress) {
                Log.w(TAG, "Connect timeout for $targetName ($targetAddress)")
                pendingSwitchTarget = null
                handleConnectUnavailable(targetAddress, targetName)
            }
        }
    }

    private fun launchConnectAfterSettle(targetAddress: String, settleMs: Long = HANDOFF_SETTLE_DELAY_MS) {
        disconnectFallbackJob?.cancel()
        disconnectFallbackJob = null
        scope.launch {
            if (settleMs > 0L) delay(settleMs)
            val proxy = hidDevice ?: return@launch
            val adapter = bluetoothAdapter ?: return@launch
            if (!isRegistered || !hasBluetoothPermissions()) return@launch
            try {
                val target = adapter.getRemoteDevice(targetAddress)
                val targetName = safeDeviceName(target)
                pendingSwitchTarget = targetAddress to targetName
                _connectionState.value = ConnectionState.Connecting(targetName, targetAddress)
                startConnectTimeoutTimer(targetAddress, targetName)
                Log.i(TAG, "Initiating serialized HID connect() to $targetName ($targetAddress)")
                @SuppressLint("MissingPermission")
                val initiated = proxy.connect(target)
                Log.i(TAG, "proxy.connect($targetAddress) returned $initiated")
                if (!initiated) {
                    connectTimeoutJob?.cancel()
                    pendingSwitchTarget = null
                    handleConnectUnavailable(targetAddress, targetName)
                }
            } catch (e: Exception) {
                connectTimeoutJob?.cancel()
                pendingSwitchTarget = null
                Log.w(TAG, "Failed serialized connect to $targetAddress", e)
            }
        }
    }

    fun disconnect() {
        scope.launch { disconnectInternal() }
    }

    fun setDiscoverableState(discoverable: Boolean) {
        if (!discoverable) {
            clearDiscoverableState()
        } else {
            isDiscoverableMode = true
            if (activeDevice == null && isRegistered) {
                _connectionState.value = ConnectionState.Discoverable
            }
        }
    }

    /**
     * Handles the exact Android `ACTION_REQUEST_DISCOVERABLE` result code:
     * positive = approved duration in seconds; 0 or negative = cancelled/denied.
     */
    fun onDiscoverableResult(durationSeconds: Int) {
        if (durationSeconds <= 0) {
            clearDiscoverableState()
            return
        }
        registerScanModeReceiverIfNeeded()
        isDiscoverableMode = true
        _discoverableDurationSec.value = durationSeconds
        _discoverableRemainingSec.value = durationSeconds
        if (activeDevice == null && isRegistered) {
            _connectionState.value = ConnectionState.Discoverable
        }
        discoverableTimerJob?.cancel()
        discoverableTimerJob = scope.launch {
            var remaining = durationSeconds
            while (isActive && remaining > 0) {
                delay(1_000L)
                remaining--
                _discoverableRemainingSec.value = remaining
            }
            if (remaining <= 0) {
                clearDiscoverableState()
            }
        }
    }

    private fun clearDiscoverableState() {
        discoverableTimerJob?.cancel()
        discoverableTimerJob = null
        isDiscoverableMode = false
        _discoverableRemainingSec.value = 0
        if (activeDevice == null && isRegistered && _connectionState.value == ConnectionState.Discoverable) {
            _connectionState.value = ConnectionState.Ready
        }
    }

    private fun registerScanModeReceiverIfNeeded() {
        if (isScanModeReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_SCAN_MODE_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(
            appContext,
            scanModeReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
        isScanModeReceiverRegistered = true
    }

    private fun unregisterScanModeReceiver() {
        if (!isScanModeReceiverRegistered) return
        try {
            appContext.unregisterReceiver(scanModeReceiver)
        } catch (_: IllegalArgumentException) {
        } finally {
            isScanModeReceiverRegistered = false
        }
    }

    private val scanModeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothAdapter.ACTION_SCAN_MODE_CHANGED -> {
                    val mode = intent.getIntExtra(
                        BluetoothAdapter.EXTRA_SCAN_MODE,
                        BluetoothAdapter.SCAN_MODE_NONE
                    )
                    if (mode == BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE) {
                        isDiscoverableMode = true
                        if (activeDevice == null && isRegistered) {
                            _connectionState.value = ConnectionState.Discoverable
                        }
                    } else {
                        clearDiscoverableState()
                    }
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val btState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (btState == BluetoothAdapter.STATE_OFF || btState == BluetoothAdapter.STATE_TURNING_OFF) {
                        clearDiscoverableState()
                        _connectionState.value = ConnectionState.BluetoothDisabled
                    } else if (btState == BluetoothAdapter.STATE_ON && hasBluetoothPermissions()) {
                        start()
                    }
                }
            }
        }
    }

    /**
     * Queue sub-pixel mouse movement deltas from high-rate touch or sensor threads.
     * Zero allocations, lock-free atomic coalescing for the 125Hz sender loop.
     */
    fun queueMouseMove(dx: Float, dy: Float) {
        if (activeDevice == null) return
        val emitX: Int
        val emitY: Int
        synchronized(remainderLock) {
            val totalX = dx + remainderX
            val totalY = dy + remainderY
            emitX = totalX.roundToInt()
            emitY = totalY.roundToInt()
            remainderX = totalX - emitX
            remainderY = totalY - emitY
        }
        if (emitX != 0 || emitY != 0) {
            pendingDeltaX.addAndGet(emitX)
            pendingDeltaY.addAndGet(emitY)
            hasPendingMouseReport.set(true)
        }
    }

    fun queueMouseScroll(wheelY: Int, panX: Int = 0) {
        if (activeDevice == null) return
        if (wheelY != 0 || panX != 0) {
            pendingWheelY.addAndGet(wheelY)
            pendingPanX.addAndGet(panX)
            hasPendingMouseReport.set(true)
        }
    }

    fun setMouseButton(buttonBit: Int, pressed: Boolean) {
        if (activeDevice == null) return
        val updated = if (pressed) {
            activeButtonMask.updateAndGet { it or buttonBit }
        } else {
            activeButtonMask.updateAndGet { it and buttonBit.inv() }
        }
        sendMouseReportImmediate(updated, 0, 0, 0, 0)
    }

    fun clickMouseButton(buttonBit: Int) {
        if (activeDevice == null) return
        scope.launch {
            val pressedMask = activeButtonMask.updateAndGet { it or buttonBit }
            sendMouseBytes(HidReportEncoder.encodeMouseReport(pressedMask, 0, 0))
            delay(CLICK_HOLD_MS)
            val releasedMask = activeButtonMask.updateAndGet { it and buttonBit.inv() }
            sendMouseBytes(HidReportEncoder.encodeMouseReport(releasedMask, 0, 0))
        }
    }

    fun sendKeyPress(modifiers: Int, keyCode: Int, holdMs: Long = KEY_HOLD_MS) {
        sendKeyChord(modifiers, if (keyCode == 0) emptyList() else listOf(keyCode), holdMs)
    }

    fun sendKeyChord(modifiers: Int, keyCodes: List<Int>, holdMs: Long = KEY_HOLD_MS) {
        if (activeDevice == null) return
        commandChannel.trySend(HidReportCommand.KeyChord(modifiers, keyCodes, holdMs))
    }

    /** Enqueues a sequence of (modifierMask, keyCode) taps strictly in FIFO order. */
    fun sendKeySequence(keys: List<Pair<Int, Int>>, holdMs: Long = KEY_HOLD_MS) {
        if (activeDevice == null || keys.isEmpty()) return
        // Use tighter burst cadence for multi-char voice commits & autocorrect edits so updates feel instant
        val effectiveHoldMs = if (keys.size >= BULK_KEY_THRESHOLD) minOf(holdMs, BULK_KEY_HOLD_MS) else holdMs
        for ((mods, code) in keys) {
            commandChannel.trySend(
                HidReportCommand.KeyChord(
                    modifiers = mods,
                    keyCodes = if (code == 0) emptyList() else listOf(code),
                    holdMs = effectiveHoldMs,
                    gapMs = if (keys.size >= BULK_KEY_THRESHOLD) BULK_KEY_GAP_MS else KEY_GAP_MS
                )
            )
        }
    }

    fun sendKeyDown(modifiers: Int, keyCodes: List<Int>) {
        if (activeDevice == null) return
        commandChannel.trySend(HidReportCommand.KeyDown(modifiers, keyCodes))
    }

    fun sendKeyUp() {
        if (activeDevice == null) return
        commandChannel.trySend(HidReportCommand.KeyUp)
    }

    fun sendConsumerUsage(usageId: Int, holdMs: Long = KEY_HOLD_MS) {
        if (activeDevice == null) return
        commandChannel.trySend(HidReportCommand.ConsumerPulse(usageId, holdMs))
    }

    private fun drainQueuedCommands() {
        while (commandChannel.tryReceive().isSuccess) {
            // Discard stale queued keys/consumer pulses on disconnect
        }
    }

    private fun startCommandQueueLoop() {
        scope.launch {
            for (cmd in commandChannel) {
                if (activeDevice == null) continue
                when (cmd) {
                    is HidReportCommand.KeyChord -> {
                        wakeUpLinkIfIdle()
                        sendReportBytes(
                            HidDescriptors.REPORT_ID_KEYBOARD,
                            HidReportEncoder.encodeKeyboardReport(cmd.modifiers, cmd.keyCodes)
                        )
                        delay(cmd.holdMs)
                        sendReportBytes(
                            HidDescriptors.REPORT_ID_KEYBOARD,
                            HidReportEncoder.encodeKeyboardReport(0, emptyList())
                        )
                        delay(cmd.gapMs)
                    }
                    is HidReportCommand.KeyDown -> {
                        wakeUpLinkIfIdle()
                        sendReportBytes(
                            HidDescriptors.REPORT_ID_KEYBOARD,
                            HidReportEncoder.encodeKeyboardReport(cmd.modifiers, cmd.keyCodes)
                        )
                    }
                    HidReportCommand.KeyUp -> {
                        sendReportBytes(
                            HidDescriptors.REPORT_ID_KEYBOARD,
                            HidReportEncoder.encodeKeyboardReport(0, emptyList())
                        )
                    }
                    is HidReportCommand.ConsumerPulse -> {
                        wakeUpLinkIfIdle()
                        sendReportBytes(
                            HidDescriptors.REPORT_ID_CONSUMER,
                            HidReportEncoder.encodeConsumerReport(cmd.usageId)
                        )
                        delay(cmd.holdMs)
                        sendReportBytes(
                            HidDescriptors.REPORT_ID_CONSUMER,
                            HidReportEncoder.encodeConsumerReport(ConsumerUsages.NONE)
                        )
                        delay(KEY_GAP_MS)
                    }
                }
            }
        }
    }

    fun dispatchAction(action: HidAction) {
        if (activeDevice == null) return
        when (action) {
            is HidAction.KeyChord -> sendKeyChord(action.modifiers, action.keys)
            is HidAction.ConsumerUsage -> sendConsumerUsage(action.usageId)
            is HidAction.MouseButtonClick -> clickMouseButton(action.buttonMask)
            is HidAction.MouseScroll -> queueMouseScroll(action.wheelY, action.panX)
            HidAction.None -> Unit
        }
    }

    fun resetRemainders() {
        synchronized(remainderLock) {
            remainderX = 0f
            remainderY = 0f
        }
    }

    private fun startMouseCoalescingLoop() {
        scope.launch {
            while (isActive) {
                if (hasPendingMouseReport.compareAndSet(true, false) && activeDevice != null) {
                    val dx = pendingDeltaX.getAndSet(0)
                    val dy = pendingDeltaY.getAndSet(0)
                    val wheel = pendingWheelY.getAndSet(0)
                    val pan = pendingPanX.getAndSet(0)
                    if (dx != 0 || dy != 0 || wheel != 0 || pan != 0) {
                        wakeUpLinkIfIdle()
                        val buttons = activeButtonMask.get()
                        sendMouseBytes(HidReportEncoder.encodeMouseReport(buttons, dx, dy, wheel, pan))
                    }
                }
                delay(REPORT_INTERVAL_MS)
            }
        }
    }

    private fun sendMouseReportImmediate(
        buttons: Int,
        dx: Int,
        dy: Int,
        wheel: Int,
        pan: Int
    ) {
        scope.launch {
            wakeUpLinkIfIdle()
            sendMouseBytes(HidReportEncoder.encodeMouseReport(buttons, dx, dy, wheel, pan))
        }
    }

    private fun sendMouseBytes(payload: ByteArray) {
        sendReportBytes(HidDescriptors.REPORT_ID_MOUSE, payload)
    }

    private fun wakeUpLinkIfIdle() {
        val last = lastReportTimestampMs.get()
        val now = System.currentTimeMillis()
        if (last > 0L && now - last >= IDLE_WAKEUP_THRESHOLD_MS) {
            val buttons = activeButtonMask.get()
            sendReportBytes(
                HidDescriptors.REPORT_ID_MOUSE,
                HidReportEncoder.encodeMouseReport(buttons, 0, 0)
            )
        }
    }

    private fun sendReportBytes(reportId: Int, payload: ByteArray) {
        val proxy = hidDevice ?: return
        val device = activeDevice ?: return
        if (!hasBluetoothPermissions()) return
        try {
            @SuppressLint("MissingPermission")
            val ok = proxy.sendReport(device, reportId, payload)
            if (ok) {
                lastReportTimestampMs.set(System.currentTimeMillis())
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Permission revoked during sendReport", e)
            _connectionState.value = ConnectionState.PermissionRequired
        } catch (e: Exception) {
            Log.w(TAG, "Failed to send HID report $reportId", e)
        }
    }

    private fun registerHidApp(allowRetry: Boolean = true) {
        val proxy = hidDevice ?: return
        if (!hasBluetoothPermissions() || isRegistered || isRegistering) return
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "Polygamouse",
            "Clientless Mouse, Trackpad & Keyboard",
            "Polygamouse",
            BluetoothHidDevice.SUBCLASS1_COMBO,
            HidDescriptors.COMPOSITE_DESCRIPTOR
        )
        val outQos = BluetoothHidDeviceAppQosSettings(
            BluetoothHidDeviceAppQosSettings.SERVICE_BEST_EFFORT,
            800,
            9,
            0,
            11250,
            BluetoothHidDeviceAppQosSettings.MAX
        )
        try {
            isRegistering = true
            @SuppressLint("MissingPermission")
            val started = proxy.registerApp(sdp, null, outQos, hidExecutor, hidCallback)
            Log.i(TAG, "proxy.registerApp() returned $started (allowRetry=$allowRetry)")
            if (!started) {
                isRegistering = false
                if (allowRetry) {
                    scope.launch {
                        delay(450L)
                        if (!isRegistered && !isRegistering && hidDevice != null) {
                            registerHidApp(allowRetry = false)
                        }
                    }
                } else if (pendingConnectAfterRegisterAddress == null) {
                    _connectionState.value = ConnectionState.Error("Open Polygamouse in foreground to enable HID")
                }
            }
        } catch (e: SecurityException) {
            isRegistering = false
            Log.e(TAG, "Missing permission during registerApp", e)
            _connectionState.value = ConnectionState.PermissionRequired
        }
    }

    private fun clearInputsForHandoff() {
        activeButtonMask.set(MouseButtons.NONE)
        pendingDeltaX.set(0)
        pendingDeltaY.set(0)
        pendingWheelY.set(0)
        pendingPanX.set(0)
        hasPendingMouseReport.set(false)
        resetRemainders()
        sendReportBytes(
            HidDescriptors.REPORT_ID_MOUSE,
            HidReportEncoder.encodeMouseReport(MouseButtons.NONE, 0, 0)
        )
        sendReportBytes(
            HidDescriptors.REPORT_ID_KEYBOARD,
            HidReportEncoder.encodeKeyboardReport(0, emptyList())
        )
    }

    private fun syncConnectedDevicesFromProxy() {
        val proxy = hidDevice ?: return
        if (!hasBluetoothPermissions()) return
        try {
            @SuppressLint("MissingPermission")
            val currentList = proxy.connectedDevices.orEmpty()
            synchronized(connectedLock) {
                connectedDeviceMap.clear()
                for (dev in currentList) {
                    connectedDeviceMap[dev.address] = dev
                }
                publishConnectedLocked()
            }
            val active = activeDevice
            if (active == null && currentList.isNotEmpty()) {
                val first = currentList.first()
                activeDevice = first
                _activeTargetAddress.value = first.address
                _connectionState.value = ConnectionState.Connected(safeDeviceName(first), first.address)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Unable to read connected HID devices", e)
        }
    }

    private fun publishConnectedLocked() {
        _connectedDevices.value = connectedDeviceMap.values.map { HostOsDetector.toHostDevice(it) }
    }

    private fun registerDiscoveryReceiverIfNeeded() {
        if (isDiscoveryReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(
            appContext,
            discoveryReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
        isDiscoveryReceiverRegistered = true
    }

    private fun unregisterDiscoveryReceiver() {
        if (!isDiscoveryReceiverRegistered) return
        try {
            appContext.unregisterReceiver(discoveryReceiver)
        } catch (_: IllegalArgumentException) {
        } finally {
            isDiscoveryReceiverRegistered = false
        }
    }

    private val discoveryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothAdapter.ACTION_DISCOVERY_STARTED -> {
                    _isScanning.value = true
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    _isScanning.value = false
                    if (pendingBondConnectAddress == null) {
                        unregisterDiscoveryReceiver()
                    }
                }
                BluetoothDevice.ACTION_FOUND -> {
                    val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    if (device != null && hasBluetoothPermissions()) {
                        val host = HostOsDetector.toHostDevice(device)
                        synchronized(discoveredLock) {
                            val existing = discoveredByAddr[host.address]
                            if (existing == null || (!existing.isNamed && host.isNamed)) {
                                discoveredByAddr[host.address] = host
                                _nearbyDevices.value = discoveredByAddr.values
                                    .sortedWith(compareByDescending<HostDevice> { it.isNamed }.thenBy { it.displayName.lowercase() })
                            }
                        }
                    }
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    val bondState = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                    if (device != null && device.address == pendingBondConnectAddress) {
                        when (bondState) {
                            BluetoothDevice.BOND_BONDED -> {
                                pendingBondConnectAddress = null
                                _bondingAddress.value = null
                                refreshBondedDevices()
                                connect(device.address)
                                if (!_isScanning.value) unregisterDiscoveryReceiver()
                            }
                            BluetoothDevice.BOND_NONE -> {
                                pendingBondConnectAddress = null
                                _bondingAddress.value = null
                                _connectionState.value = ConnectionState.Error(
                                    "Pairing with ${safeDeviceName(device)} was cancelled"
                                )
                                if (!_isScanning.value) unregisterDiscoveryReceiver()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun disconnectInternal() {
        val proxy = hidDevice ?: return
        val device = activeDevice ?: return
        if (!hasBluetoothPermissions()) return
        try {
            pendingSwitchTarget = null
            pendingConnectAfterDisconnectAddress = null
            disconnectFallbackJob?.cancel()
            disconnectFallbackJob = null
            connectTimeoutJob?.cancel()
            connectTimeoutJob = null
            activeButtonMask.set(MouseButtons.NONE)
            _connectionState.value = ConnectionState.Disconnecting(safeDeviceName(device), device.address)
            @SuppressLint("MissingPermission")
            proxy.disconnect(device)
        } catch (e: SecurityException) {
            Log.w(TAG, "Permission revoked during disconnect", e)
        }
    }

    private fun safeDeviceName(device: BluetoothDevice): String {
        if (!hasBluetoothPermissions()) return device.address
        return try {
            @SuppressLint("MissingPermission")
            device.name?.takeIf { it.isNotBlank() } ?: device.address
        } catch (e: SecurityException) {
            device.address
        }
    }

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile == BluetoothProfile.HID_DEVICE) {
                hidDevice = proxy as BluetoothHidDevice
                refreshBondedDevices()
                registerHidApp()
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.HID_DEVICE) {
                synchronized(connectedLock) {
                    connectedDeviceMap.clear()
                    _connectedDevices.value = emptyList()
                }
                hidDevice = null
                activeDevice = null
                _activeTargetAddress.value = null
                pendingSwitchTarget = null
                isRegistered = false
                _connectionState.value = ConnectionState.Unregistered
            }
        }
    }

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            isRegistering = false
            isRegistered = registered
            Log.i(TAG, "onAppStatusChanged: registered=$registered, plugged=${pluggedDevice?.address}")
            if (registered) {
                refreshBondedDevices()
                syncConnectedDevicesFromProxy()
                val pendingAddr = pendingConnectAfterRegisterAddress
                if (pendingAddr != null) {
                    pendingConnectAfterRegisterAddress = null
                    val proxy = hidDevice
                    val adapter = bluetoothAdapter
                    if (proxy != null && adapter != null) {
                        try {
                            val target = adapter.getRemoteDevice(pendingAddr)
                            connectWithRegisteredProxy(proxy, target, safeDeviceName(target), pendingAddr)
                            return
                        } catch (e: IllegalArgumentException) {
                            Log.w(TAG, "Invalid queued address $pendingAddr", e)
                        }
                    }
                }
                if (activeDevice == null) {
                    _connectionState.value = if (isDiscoverableMode) {
                        ConnectionState.Discoverable
                    } else {
                        ConnectionState.Ready
                    }
                }
            } else {
                synchronized(connectedLock) {
                    connectedDeviceMap.clear()
                    _connectedDevices.value = emptyList()
                }
                activeDevice = null
                _activeTargetAddress.value = null
                pendingSwitchTarget = null
                _connectionState.value = ConnectionState.Unregistered
            }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            val name = safeDeviceName(device)
            Log.i(TAG, "onConnectionStateChanged: $name (${device.address}) -> state=$state")
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    synchronized(connectedLock) {
                        connectedDeviceMap[device.address] = device
                        publishConnectedLocked()
                    }
                    val prev = activeDevice
                    if (prev != null && prev.address != device.address) {
                        clearInputsForHandoff()
                    }
                    activeDevice = device
                    _activeTargetAddress.value = device.address
                    pendingSwitchTarget = null
                    previousConnectedHost = null
                    isAttemptingFallbackReconnect = false
                    pendingConnectAfterDisconnectAddress = null
                    disconnectFallbackJob?.cancel()
                    disconnectFallbackJob = null
                    connectTimeoutJob?.cancel()
                    connectTimeoutJob = null
                    clearDiscoverableState()
                    lastReportTimestampMs.set(System.currentTimeMillis())
                    _connectionState.value = ConnectionState.Connected(name, device.address)
                    val host = HostOsDetector.toHostDevice(device)
                        .copy(lastConnectedEpochMs = System.currentTimeMillis())
                    onHostConnected(host)
                    refreshBondedDevices()
                }
                BluetoothProfile.STATE_CONNECTING -> {
                    pendingSwitchTarget = device.address to name
                    _connectionState.value = ConnectionState.Connecting(name, device.address)
                }
                BluetoothProfile.STATE_DISCONNECTING -> {
                    val switchTarget = pendingSwitchTarget
                    if (switchTarget == null || switchTarget.first == device.address) {
                        _connectionState.value = ConnectionState.Disconnecting(name, device.address)
                    }
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    val fallback = synchronized(connectedLock) {
                        connectedDeviceMap.remove(device.address)
                        publishConnectedLocked()
                        connectedDeviceMap.values.firstOrNull()
                    }
                    val nextAddr = pendingConnectAfterDisconnectAddress
                    if (nextAddr != null && nextAddr != device.address) {
                        // Previous host finished disconnecting; settle bta_hd briefly, then connect target.
                        pendingConnectAfterDisconnectAddress = null
                        if (activeDevice?.address == device.address) {
                            activeDevice = null
                            activeButtonMask.set(MouseButtons.NONE)
                            resetRemainders()
                            drainQueuedCommands()
                        }
                        launchConnectAfterSettle(nextAddr)
                        return
                    }
                    val switchTarget = pendingSwitchTarget
                    if (switchTarget != null && switchTarget.first != device.address) {
                        // Mid-handoff disconnect of the previous host — keep showing target Connecting…
                        if (activeDevice?.address == device.address) {
                            activeDevice = null
                            activeButtonMask.set(MouseButtons.NONE)
                            resetRemainders()
                            drainQueuedCommands()
                        }
                        _connectionState.value = ConnectionState.Connecting(switchTarget.second, switchTarget.first)
                        return
                    }
                    if (switchTarget?.first == device.address) {
                        // Target itself failed to connect — notify and fall back to previous host.
                        pendingSwitchTarget = null
                        connectTimeoutJob?.cancel()
                        connectTimeoutJob = null
                        handleConnectUnavailable(device.address, name)
                        return
                    }
                    if (activeDevice?.address == device.address) {
                        activeButtonMask.set(MouseButtons.NONE)
                        resetRemainders()
                        drainQueuedCommands()
                        if (fallback != null) {
                            activeDevice = fallback
                            _activeTargetAddress.value = fallback.address
                            _connectionState.value = ConnectionState.Connected(safeDeviceName(fallback), fallback.address)
                            return
                        }
                        activeDevice = null
                        _activeTargetAddress.value = null
                    }
                    _connectionState.value = if (isRegistered) {
                        if (isDiscoverableMode) ConnectionState.Discoverable else ConnectionState.Ready
                    } else {
                        ConnectionState.Unregistered
                    }
                }
            }
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            val proxy = hidDevice ?: return
            if (!hasBluetoothPermissions()) return
            val emptyReport = when (id.toInt() and 0xFF) {
                HidDescriptors.REPORT_ID_MOUSE -> HidReportEncoder.encodeMouseReport(0, 0, 0)
                HidDescriptors.REPORT_ID_KEYBOARD -> HidReportEncoder.encodeKeyboardReport(0, emptyList())
                HidDescriptors.REPORT_ID_CONSUMER -> HidReportEncoder.encodeConsumerReport(0)
                else -> byteArrayOf()
            }
            try {
                @SuppressLint("MissingPermission")
                proxy.replyReport(device, type, id, emptyReport)
            } catch (_: SecurityException) {
            }
        }

        // Required for clean handshakes with iOS/iPhone and OEM Android hosts (e.g. keyboard LEDs).
        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray?) {
            val proxy = hidDevice ?: return
            if (!hasBluetoothPermissions()) return
            try {
                @SuppressLint("MissingPermission")
                proxy.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
            } catch (_: SecurityException) {
            }
        }

        // Acknowledge SET_PROTOCOL requests cleanly so iOS & Android hosts never stall on connect.
        override fun onSetProtocol(device: BluetoothDevice, protocol: Byte) {
            val proxy = hidDevice ?: return
            if (!hasBluetoothPermissions()) return
            try {
                @SuppressLint("MissingPermission")
                proxy.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
            } catch (_: SecurityException) {
            }
        }

        override fun onVirtualCableUnplug(device: BluetoothDevice) {
            onConnectionStateChanged(device, BluetoothProfile.STATE_DISCONNECTED)
        }
    }

    companion object {
        private const val TAG = "BluetoothHidController"
        private const val REPORT_INTERVAL_MS = 8L // ~125Hz coalescing cadence
        private const val IDLE_WAKEUP_THRESHOLD_MS = 2500L
        private const val CLICK_HOLD_MS = 18L
        private const val KEY_HOLD_MS = 14L
        private const val KEY_GAP_MS = 8L
        private const val BULK_KEY_THRESHOLD = 6
        private const val BULK_KEY_HOLD_MS = 7L
        private const val BULK_KEY_GAP_MS = 5L
        private const val HANDOFF_SETTLE_DELAY_MS = 180L
        private const val DISCONNECT_SETTLE_TIMEOUT_MS = 2500L
        private const val CONNECT_TIMEOUT_MS = 6_500L
    }
}
