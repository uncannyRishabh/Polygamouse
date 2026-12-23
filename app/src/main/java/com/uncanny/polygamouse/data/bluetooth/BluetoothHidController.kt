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
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.uncanny.polygamouse.domain.model.ConnectionState
import com.uncanny.polygamouse.domain.model.HidAction
import com.uncanny.polygamouse.domain.model.HostDevice
import com.uncanny.polygamouse.domain.model.MouseButtons
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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

    @Volatile
    private var hidDevice: BluetoothHidDevice? = null

    @Volatile
    private var activeDevice: BluetoothDevice? = null

    @Volatile
    private var isRegistered: Boolean = false

    @Volatile
    private var isDiscoverableMode: Boolean = false

    // Coalesced pointer/scroll state (lock-free accumulators for 120Hz+ touch & sensor threads)
    private val pendingDeltaX = AtomicInteger(0)
    private val pendingDeltaY = AtomicInteger(0)
    private val pendingWheelY = AtomicInteger(0)
    private val pendingPanX = AtomicInteger(0)
    private val hasPendingMouseReport = AtomicBoolean(false)
    private val activeButtonMask = AtomicInteger(MouseButtons.NONE)
    private val lastReportTimestampMs = AtomicLong(0L)

    // Sub-pixel remainders stay confined to the sender/controller caller safely
    private var remainderX = 0f
    private var remainderY = 0f
    private val remainderLock = Any()

    init {
        startMouseCoalescingLoop()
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
        if (hidDevice != null) {
            if (!isRegistered) registerHidApp()
            refreshBondedDevices()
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
                hidDevice = null
                activeDevice = null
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
        scope.launch {
            val proxy = hidDevice ?: run {
                start()
                return@launch
            }
            if (!isRegistered) {
                registerHidApp()
            }
            try {
                val target = adapter.getRemoteDevice(address)
                val current = activeDevice
                if (current != null && current.address != address) {
                    @SuppressLint("MissingPermission")
                    proxy.disconnect(current)
                }
                val targetName = safeDeviceName(target)
                _connectionState.value = ConnectionState.Connecting(targetName, address)
                @SuppressLint("MissingPermission")
                val initiated = proxy.connect(target)
                if (!initiated) {
                    _connectionState.value = ConnectionState.Error("Could not connect to $targetName")
                }
            } catch (e: IllegalArgumentException) {
                _connectionState.value = ConnectionState.Error("Invalid Bluetooth address")
            } catch (e: SecurityException) {
                Log.e(TAG, "Permission revoked while connecting", e)
                _connectionState.value = ConnectionState.PermissionRequired
            }
        }
    }

    fun disconnect() {
        scope.launch { disconnectInternal() }
    }

    fun setDiscoverableState(discoverable: Boolean) {
        isDiscoverableMode = discoverable
        if (activeDevice == null && isRegistered) {
            _connectionState.value = if (discoverable) {
                ConnectionState.Discoverable
            } else {
                ConnectionState.Ready
            }
        }
    }

    /**
     * Queue sub-pixel mouse movement deltas from high-rate touch or sensor threads.
     * Zero allocations, lock-free atomic coalescing for the 125Hz sender loop.
     */
    fun queueMouseMove(dx: Float, dy: Float) {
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
        if (wheelY != 0 || panX != 0) {
            pendingWheelY.addAndGet(wheelY)
            pendingPanX.addAndGet(panX)
            hasPendingMouseReport.set(true)
        }
    }

    fun setMouseButton(buttonBit: Int, pressed: Boolean) {
        val updated = if (pressed) {
            activeButtonMask.updateAndGet { it or buttonBit }
        } else {
            activeButtonMask.updateAndGet { it and buttonBit.inv() }
        }
        sendMouseReportImmediate(updated, 0, 0, 0, 0)
    }

    fun clickMouseButton(buttonBit: Int) {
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
        scope.launch {
            wakeUpLinkIfIdle()
            sendReportBytes(
                HidDescriptors.REPORT_ID_KEYBOARD,
                HidReportEncoder.encodeKeyboardReport(modifiers, keyCodes)
            )
            delay(holdMs)
            sendReportBytes(
                HidDescriptors.REPORT_ID_KEYBOARD,
                HidReportEncoder.encodeKeyboardReport(0, emptyList())
            )
        }
    }

    fun sendKeyDown(modifiers: Int, keyCodes: List<Int>) {
        scope.launch {
            wakeUpLinkIfIdle()
            sendReportBytes(
                HidDescriptors.REPORT_ID_KEYBOARD,
                HidReportEncoder.encodeKeyboardReport(modifiers, keyCodes)
            )
        }
    }

    fun sendKeyUp() {
        scope.launch {
            sendReportBytes(
                HidDescriptors.REPORT_ID_KEYBOARD,
                HidReportEncoder.encodeKeyboardReport(0, emptyList())
            )
        }
    }

    fun sendConsumerUsage(usageId: Int, holdMs: Long = KEY_HOLD_MS) {
        scope.launch {
            wakeUpLinkIfIdle()
            sendReportBytes(
                HidDescriptors.REPORT_ID_CONSUMER,
                HidReportEncoder.encodeConsumerReport(usageId)
            )
            delay(holdMs)
            sendReportBytes(
                HidDescriptors.REPORT_ID_CONSUMER,
                HidReportEncoder.encodeConsumerReport(ConsumerUsages.NONE)
            )
        }
    }

    fun dispatchAction(action: HidAction) {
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

    private fun registerHidApp() {
        val proxy = hidDevice ?: return
        if (!hasBluetoothPermissions()) return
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
            @SuppressLint("MissingPermission")
            val started = proxy.registerApp(sdp, null, outQos, hidExecutor, hidCallback)
            if (!started) {
                _connectionState.value = ConnectionState.Error("Failed to register HID profile")
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Missing permission during registerApp", e)
            _connectionState.value = ConnectionState.PermissionRequired
        }
    }

    private fun disconnectInternal() {
        val proxy = hidDevice ?: return
        val device = activeDevice ?: return
        if (!hasBluetoothPermissions()) return
        try {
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
                hidDevice = null
                activeDevice = null
                isRegistered = false
                _connectionState.value = ConnectionState.Unregistered
            }
        }
    }

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            isRegistered = registered
            if (registered) {
                refreshBondedDevices()
                if (activeDevice == null) {
                    _connectionState.value = if (isDiscoverableMode) {
                        ConnectionState.Discoverable
                    } else {
                        ConnectionState.Ready
                    }
                }
            } else {
                activeDevice = null
                _connectionState.value = ConnectionState.Unregistered
            }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            val name = safeDeviceName(device)
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    activeDevice = device
                    isDiscoverableMode = false
                    lastReportTimestampMs.set(System.currentTimeMillis())
                    _connectionState.value = ConnectionState.Connected(name, device.address)
                    val host = HostOsDetector.toHostDevice(device)
                        .copy(lastConnectedEpochMs = System.currentTimeMillis())
                    onHostConnected(host)
                    refreshBondedDevices()
                }
                BluetoothProfile.STATE_CONNECTING -> {
                    _connectionState.value = ConnectionState.Connecting(name, device.address)
                }
                BluetoothProfile.STATE_DISCONNECTING -> {
                    _connectionState.value = ConnectionState.Disconnecting(name, device.address)
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (activeDevice?.address == device.address) {
                        activeDevice = null
                        activeButtonMask.set(MouseButtons.NONE)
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
            val emptyReport = when (id.toInt()) {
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
    }

    companion object {
        private const val TAG = "BluetoothHidController"
        private const val REPORT_INTERVAL_MS = 8L // ~125Hz coalescing cadence
        private const val IDLE_WAKEUP_THRESHOLD_MS = 2500L
        private const val CLICK_HOLD_MS = 18L
        private const val KEY_HOLD_MS = 16L
    }
}
