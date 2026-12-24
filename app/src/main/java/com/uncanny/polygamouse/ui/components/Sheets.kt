package com.uncanny.polygamouse.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DesktopMac
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.TabletMac
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.uncanny.polygamouse.domain.model.ConnectionState
import com.uncanny.polygamouse.domain.model.DeviceCategory
import com.uncanny.polygamouse.domain.model.HapticIntensity
import com.uncanny.polygamouse.domain.model.HostDevice
import com.uncanny.polygamouse.domain.model.HostOs
import com.uncanny.polygamouse.domain.model.SurfaceProfile
import com.uncanny.polygamouse.domain.model.TrackpadGestureConfig
import kotlin.math.roundToInt

/**
 * Expressive Host Devices Modal Sheet:
 *  - Main view shows ONLY saved hosts that have actually connected before (keeping it clean).
 *  - Tapping "Search Nearby Devices" slides into a dedicated discovery view listing paired-but-unsaved
 *    phones/PCs plus live Classic Bluetooth discovery results and "Make Discoverable".
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DeviceSwitcherSheet(
    savedDevices: List<HostDevice>,
    connectedAddresses: Set<String>,
    activeTargetAddress: String?,
    isSwitching: Boolean = false,
    bondedDevices: List<HostDevice>,
    nearbyDevices: List<HostDevice>,
    isScanning: Boolean,
    bondingAddress: String?,
    scanPermissionRequired: Boolean,
    discoverableRemainingSec: Int,
    discoverableDurationSec: Int,
    connectionState: ConnectionState,
    onDismiss: () -> Unit,
    onSelectDevice: (HostDevice) -> Unit,
    onConnectOrBond: (String) -> Unit,
    onStartNearbyScan: () -> Unit,
    onStopNearbyScan: () -> Unit,
    onDisconnect: () -> Unit,
    onPairNewDevice: () -> Unit,
    onRequestEnableBluetooth: () -> Unit,
    onRequestPermissions: () -> Unit,
    onSetOsOverride: (address: String, os: HostOs?) -> Unit,
    onRenameDevice: (address: String, alias: String) -> Unit,
    onForgetDevice: (address: String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var editingDevice by remember { mutableStateOf<HostDevice?>(null) }
    var renameText by remember { mutableStateOf("") }
    var showNearby by remember { mutableStateOf(false) }
    var showUnnamed by remember { mutableStateOf(false) }

    val connectingAddress = (connectionState as? ConnectionState.Connecting)?.address

    // Automatically start/stop Bluetooth discovery with the Nearby view lifecycle
    DisposableEffect(showNearby) {
        if (showNearby) {
            onStartNearbyScan()
        }
        onDispose {
            onStopNearbyScan()
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            onStopNearbyScan()
            onDismiss()
        },
        sheetState = sheetState,
        sheetMaxWidth = 580.dp,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        AnimatedContent(
            targetState = showNearby,
            transitionSpec = {
                if (targetState) {
                    (slideInHorizontally { it / 3 } + fadeIn()) togetherWith
                        (slideOutHorizontally { -it / 3 } + fadeOut())
                } else {
                    (slideInHorizontally { -it / 3 } + fadeIn()) togetherWith
                        (slideOutHorizontally { it / 3 } + fadeOut())
                }
            },
            label = "deviceSheetPane"
        ) { inNearbyView ->
            if (!inNearbyView) {
                SavedDevicesPane(
                    devices = savedDevices,
                    connectedAddresses = connectedAddresses,
                    activeTargetAddress = activeTargetAddress,
                    connectingAddress = connectingAddress,
                    isSwitching = isSwitching,
                    discoverableRemainingSec = discoverableRemainingSec,
                    discoverableDurationSec = discoverableDurationSec,
                    connectionState = connectionState,
                    onSelectDevice = onSelectDevice,
                    onDisconnect = onDisconnect,
                    onEditDevice = { device ->
                        renameText = device.alias ?: device.name
                        editingDevice = device
                    },
                    onSetOsOverride = onSetOsOverride,
                    onForgetDevice = onForgetDevice,
                    onSearchNearby = { showNearby = true },
                    onMakeDiscoverable = onPairNewDevice,
                    onRequestEnableBluetooth = onRequestEnableBluetooth,
                    onRequestPermissions = onRequestPermissions
                )
            } else {
                val savedAddrs = remember(savedDevices) { savedDevices.map { it.address }.toSet() }
                val unpairedOrUnsavedBonded = remember(bondedDevices, savedAddrs) {
                    bondedDevices.filterNot { it.address in savedAddrs }
                }
                val bondedAddrs = remember(bondedDevices) { bondedDevices.map { it.address }.toSet() }
                val discovered = remember(nearbyDevices, savedAddrs, bondedAddrs) {
                    nearbyDevices.filterNot { it.address in savedAddrs || it.address in bondedAddrs }
                }
                val unnamedCount = remember(discovered) { discovered.count { !it.isNamed } }
                val visibleDiscovered = remember(discovered, showUnnamed) {
                    if (showUnnamed) discovered else discovered.filter { it.isNamed }
                }

                NearbyDevicesPane(
                    pairedDevices = unpairedOrUnsavedBonded,
                    discoveredDevices = visibleDiscovered,
                    unnamedCount = unnamedCount,
                    showUnnamed = showUnnamed,
                    isScanning = isScanning,
                    bondingAddress = bondingAddress,
                    connectingAddress = connectingAddress,
                    isSwitching = isSwitching,
                    scanPermissionRequired = scanPermissionRequired,
                    connectionState = connectionState,
                    onBack = { showNearby = false },
                    onToggleScan = {
                        if (isScanning) onStopNearbyScan() else onStartNearbyScan()
                    },
                    onToggleShowUnnamed = { showUnnamed = !showUnnamed },
                    onConnectDevice = onConnectOrBond
                )
            }
        }
    }

    val target = editingDevice
    if (target != null) {
        AlertDialog(
            onDismissRequest = { editingDevice = null },
            title = { Text("Rename Device") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text("Alias") }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameDevice(target.address, renameText)
                        editingDevice = null
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingDevice = null }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SavedDevicesPane(
    devices: List<HostDevice>,
    connectedAddresses: Set<String>,
    activeTargetAddress: String?,
    connectingAddress: String?,
    isSwitching: Boolean,
    discoverableRemainingSec: Int,
    discoverableDurationSec: Int,
    connectionState: ConnectionState,
    onSelectDevice: (HostDevice) -> Unit,
    onDisconnect: () -> Unit,
    onEditDevice: (HostDevice) -> Unit,
    onSetOsOverride: (address: String, os: HostOs?) -> Unit,
    onForgetDevice: (address: String) -> Unit,
    onSearchNearby: () -> Unit,
    onMakeDiscoverable: () -> Unit,
    onRequestEnableBluetooth: () -> Unit,
    onRequestPermissions: () -> Unit
) {
    val isDiscoverable = discoverableRemainingSec > 0 || connectionState == ConnectionState.Discoverable
    val isBtOff = connectionState == ConnectionState.BluetoothDisabled
    val needsPerm = connectionState == ConnectionState.PermissionRequired
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Host Devices",
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = when {
                        isDiscoverable -> "Visible as Polygamouse in host Bluetooth settings"
                        connectionState is ConnectionState.Connected -> "Controlling ${connectionState.deviceName}"
                        connectionState is ConnectionState.Connecting -> "Connecting to ${connectionState.deviceName}…"
                        needsPerm -> "Bluetooth permission required"
                        isBtOff -> "Turn on Bluetooth to connect"
                        else -> if (devices.isEmpty()) "No saved devices yet" else "Tap a saved device to connect"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (activeTargetAddress != null) {
                OutlinedButton(onClick = onDisconnect) {
                    Text("Disconnect")
                }
            }
        }

        if (connectionState is ConnectionState.Connecting) {
            LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
        } else if (isDiscoverable) {
            if (discoverableRemainingSec > 0 && discoverableDurationSec > 0) {
                LinearProgressIndicator(
                    progress = { (discoverableRemainingSec.toFloat() / discoverableDurationSec.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        if (devices.isEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.BluetoothSearching,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = "No saved devices yet",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Search nearby devices to connect your Mac, PC, or tablet. Connected hosts appear here automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(devices, key = { it.address }) { device ->
                    val isActive = device.address == activeTargetAddress
                    val isStandby = !isActive && device.address in connectedAddresses
                    val isConnecting = device.address == connectingAddress
                    val cardBg by animateColorAsState(
                        when {
                            isActive -> MaterialTheme.colorScheme.primaryContainer
                            isStandby || isConnecting -> MaterialTheme.colorScheme.secondaryContainer
                            else -> MaterialTheme.colorScheme.surfaceContainer
                        },
                        label = "hostCardBg"
                    )

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isSwitching) { onSelectDevice(device) },
                        color = cardBg,
                        shape = RoundedCornerShape(if (isActive) 26.dp else 20.dp),
                        border = BorderStroke(
                            width = if (isActive) 1.5.dp else 1.dp,
                            color = if (isActive) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            }
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = if (isActive) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHighest
                                    },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (isActive) {
                                                Icons.Rounded.BluetoothConnected
                                            } else {
                                                deviceCategoryIcon(device.category)
                                            },
                                            contentDescription = null,
                                            tint = if (isActive) {
                                                MaterialTheme.colorScheme.onPrimary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = device.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = buildString {
                                            append(device.activeOs.label)
                                            when {
                                                isActive -> append(" · Active")
                                                isStandby -> append(" · Standby")
                                                isConnecting -> append(" · Connecting…")
                                                else -> append(" · ${device.address.takeLast(8)}")
                                            }
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isActive) {
                                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }

                                IconButton(
                                    onClick = { onEditDevice(device) },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = "Rename device",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { onForgetDevice(device.address) },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Remove device",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            val osOptions = remember(device.activeOs) {
                                buildList {
                                    add(HostOs.MACOS)
                                    add(HostOs.WINDOWS)
                                    add(HostOs.LINUX)
                                    add(HostOs.ANDROID)
                                    add(HostOs.IOS)
                                    if (device.activeOs == HostOs.IPADOS) add(HostOs.IPADOS)
                                }
                            }
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                osOptions.forEach { os ->
                                    val selected = device.activeOs == os
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onSetOsOverride(device.address, os) },
                                        label = { Text(os.label) },
                                        leadingIcon = if (selected) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        } else null
                                    )
                                }
                            }
                            if (device.activeOs == HostOs.IOS) {
                                Text(
                                    text = "On iPhone, turn on Settings → Accessibility → Touch → AssistiveTouch to show the cursor.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isActive) {
                                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onSearchNearby,
                enabled = !isBtOff && !needsPerm,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(18.dp)
            ) {
                Icon(Icons.AutoMirrored.Rounded.BluetoothSearching, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Search Nearby Devices")
            }

            when {
                isBtOff -> {
                    OutlinedButton(
                        onClick = onRequestEnableBluetooth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Rounded.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Turn On Bluetooth")
                    }
                }
                needsPerm -> {
                    OutlinedButton(
                        onClick = onRequestPermissions,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Rounded.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Allow Bluetooth Access")
                    }
                }
                isDiscoverable -> {
                    val label = if (discoverableRemainingSec > 0) {
                        val m = discoverableRemainingSec / 60
                        val s = discoverableRemainingSec % 60
                        "Visible · $m:${s.toString().padStart(2, '0')}"
                    } else {
                        "Visible to Nearby Hosts"
                    }
                    FilledTonalButton(
                        onClick = onMakeDiscoverable,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.BluetoothSearching,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(label)
                    }
                }
                else -> {
                    OutlinedButton(
                        onClick = onMakeDiscoverable,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Rounded.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Make Discoverable")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NearbyDevicesPane(
    pairedDevices: List<HostDevice>,
    discoveredDevices: List<HostDevice>,
    unnamedCount: Int,
    showUnnamed: Boolean,
    isScanning: Boolean,
    bondingAddress: String?,
    connectingAddress: String?,
    isSwitching: Boolean,
    scanPermissionRequired: Boolean,
    connectionState: ConnectionState,
    onBack: () -> Unit,
    onToggleScan: () -> Unit,
    onToggleShowUnnamed: () -> Unit,
    onConnectDevice: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to saved devices")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Nearby Devices", style = MaterialTheme.typography.headlineSmall)
                Text(
                    text = when {
                        connectionState == ConnectionState.Discoverable -> "Visible in host Bluetooth settings…"
                        isScanning -> "Scanning for Bluetooth devices…"
                        scanPermissionRequired -> "Scan permission needed for live discovery"
                        else -> "Select any device to pair or connect"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onToggleScan) {
                Icon(
                    imageVector = if (isScanning) Icons.Rounded.Close else Icons.Rounded.Refresh,
                    contentDescription = if (isScanning) "Stop scan" else "Rescan nearby devices"
                )
            }
        }

        if (isScanning || connectionState == ConnectionState.Discoverable) {
            LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp, max = 380.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (pairedDevices.isNotEmpty()) {
                item(key = "header_paired") {
                    Text(
                        text = "Paired on this phone",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                    )
                }
                items(pairedDevices, key = { "paired_${it.address}" }) { device ->
                    NearbyDeviceRow(
                        device = device,
                        statusLabel = when (device.address) {
                            connectingAddress -> "Connecting…"
                            else -> "${device.activeOs.label} · Paired"
                        },
                        isBusy = isSwitching || device.address == connectingAddress,
                        onClick = { onConnectDevice(device.address) }
                    )
                }
            }

            item(key = "header_nearby") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Discovered nearby",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (unnamedCount > 0) {
                        FilterChip(
                            selected = showUnnamed,
                            onClick = onToggleShowUnnamed,
                            label = { Text(if (showUnnamed) "Hide unnamed" else "Show unnamed ($unnamedCount)") }
                        )
                    }
                }
            }

            if (discoveredDevices.isEmpty()) {
                item(key = "nearby_empty") {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (isScanning) {
                                "Looking for nearby Bluetooth devices…"
                            } else {
                                "No new devices found. Tap refresh to scan again or go back and tap Make Discoverable."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(discoveredDevices, key = { "disc_${it.address}" }) { device ->
                    val isBonding = device.address == bondingAddress
                    val isConnecting = device.address == connectingAddress
                    NearbyDeviceRow(
                        device = device,
                        statusLabel = when {
                            isBonding -> "Pairing…"
                            isConnecting -> "Connecting…"
                            else -> "${device.activeOs.label} · Tap to pair"
                        },
                        isBusy = isSwitching || isBonding || isConnecting,
                        onClick = { onConnectDevice(device.address) }
                    )
                }
            }
        }
    }
}

@Composable
private fun NearbyDeviceRow(
    device: HostDevice,
    statusLabel: String,
    isBusy: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isBusy, onClick = onClick),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = deviceCategoryIcon(device.category),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * In-session Settings & Calibration Modal Sheet covering Mouse DPI/Accel, Trackpad speed,
 * Natural Scroll, 3-finger drag, Haptics intensity + test tap, and Active Host OS override.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickSettingsSheet(
    activeDevice: HostDevice?,
    mouseDpi: Int,
    mouseAcceleration: Boolean,
    surfaceProfile: SurfaceProfile,
    mouseSmoothing: Float,
    trackpadSpeed: Float,
    naturalScroll: Boolean,
    hapticIntensity: HapticIntensity,
    gestureConfig: TrackpadGestureConfig,
    onDismiss: () -> Unit,
    onMouseDpiChange: (Int) -> Unit,
    onMouseAccelerationChange: (Boolean) -> Unit,
    onSurfaceProfileChange: (SurfaceProfile) -> Unit,
    onMouseSmoothingChange: (Float) -> Unit,
    onRecalibrateSensors: () -> Unit,
    onTrackpadSpeedChange: (Float) -> Unit,
    onNaturalScrollChange: (Boolean) -> Unit,
    onThreeFingerDragChange: (Boolean) -> Unit,
    onHapticIntensityChange: (HapticIntensity) -> Unit,
    onTestHaptic: () -> Unit,
    onOsOverrideChange: (HostOs) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = 580.dp,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Controls & Calibration", style = MaterialTheme.typography.headlineSmall)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close settings")
                }
            }

            // Host OS Profile section
            SectionCard(title = "Host OS Profile") {
                Text(
                    text = activeDevice?.displayName ?: "Default profile (no device connected)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val activeOs = activeDevice?.activeOs ?: HostOs.MACOS
                val osOptions = remember(activeOs) {
                    buildList {
                        add(HostOs.MACOS)
                        add(HostOs.WINDOWS)
                        add(HostOs.LINUX)
                        add(HostOs.ANDROID)
                        add(HostOs.IOS)
                        if (activeOs == HostOs.IPADOS) add(HostOs.IPADOS)
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    osOptions.forEach { os ->
                        FilterChip(
                            selected = activeOs == os,
                            onClick = { onOsOverrideChange(os) },
                            label = { Text(os.label) }
                        )
                    }
                }
            }

            // Trackpad tuning
            SectionCard(title = "Trackpad") {
                Text(
                    text = "Pointer speed: ${"%.2f".format(trackpadSpeed)}×",
                    style = MaterialTheme.typography.labelLarge
                )
                Slider(
                    value = trackpadSpeed,
                    onValueChange = { onTrackpadSpeedChange((it * 20).roundToInt() / 20f) },
                    valueRange = 0.4f..2.5f
                )
                ToggleRow(
                    title = "Natural scrolling",
                    subtitle = "Content follows finger movement",
                    checked = naturalScroll,
                    onCheckedChange = onNaturalScrollChange
                )
                ToggleRow(
                    title = "Three-finger drag",
                    subtitle = "Replaces 3F swipes with macOS-style drag",
                    checked = gestureConfig.threeFingerDrag,
                    onCheckedChange = onThreeFingerDragChange
                )
            }

            // Mouse Mode tuning
            SectionCard(title = "Mouse") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SurfaceProfile.entries.forEach { profile ->
                        FilterChip(
                            selected = surfaceProfile == profile,
                            onClick = { onSurfaceProfileChange(profile) },
                            label = { Text(profile.label) }
                        )
                    }
                }
                Text(
                    text = "Sensitivity: $mouseDpi DPI",
                    style = MaterialTheme.typography.labelLarge
                )
                Slider(
                    value = mouseDpi.toFloat(),
                    onValueChange = {
                        val snapped = (it / 50f).roundToInt() * 50
                        onMouseDpiChange(snapped)
                    },
                    valueRange = 400f..3200f
                )
                Text(
                    text = "Smoothing: ${(mouseSmoothing * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelLarge
                )
                Slider(
                    value = mouseSmoothing,
                    onValueChange = { onMouseSmoothingChange((it * 20f).roundToInt() / 20f) },
                    valueRange = 0f..1f
                )
                ToggleRow(
                    title = "Pointer acceleration",
                    subtitle = "Faster sweeps cover more screen",
                    checked = mouseAcceleration,
                    onCheckedChange = onMouseAccelerationChange
                )
                FilledTonalButton(
                    onClick = onRecalibrateSensors,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        Icons.Rounded.CenterFocusStrong,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Recalibrate")
                }
            }

            // Haptics section
            SectionCard(title = "Taptic Haptics") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HapticIntensity.entries.forEach { level ->
                        FilterChip(
                            selected = hapticIntensity == level,
                            onClick = { onHapticIntensityChange(level) },
                            label = { Text(level.label) }
                        )
                    }
                }
                FilledTonalButton(
                    onClick = onTestHaptic,
                    colors = ButtonDefaults.filledTonalButtonColors(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        Icons.Rounded.Vibration,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Test Tactile Click")
                }
            }

            HorizontalDivider()
            Text(
                text = "3–5 Finger Defaults: 3F/4F Up Mission Control / Task View · Down App Exposé · Left/Right Switch Desktops · Pinch Launchpad · Spread Show Desktop.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun deviceCategoryIcon(category: DeviceCategory) = when (category) {
    DeviceCategory.LAPTOP -> Icons.Rounded.Laptop
    DeviceCategory.DESKTOP -> Icons.Rounded.DesktopMac
    DeviceCategory.TABLET -> Icons.Rounded.TabletMac
    DeviceCategory.TV -> Icons.Rounded.Tv
    DeviceCategory.PHONE -> Icons.Rounded.Smartphone
}
