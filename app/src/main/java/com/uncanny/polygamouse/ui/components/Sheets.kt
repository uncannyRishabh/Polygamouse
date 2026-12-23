package com.uncanny.polygamouse.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DesktopMac
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.TabletMac
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.uncanny.polygamouse.domain.model.TrackpadGestureConfig
import kotlin.math.roundToInt

/**
 * Expressive Multi-Device Switcher Modal Sheet.
 * Displays saved/paired hosts as morphing cards with live status, OS badges,
 * 1-tap connect/switch, OS override, and Add/Pair New Device flow.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DeviceSwitcherSheet(
    devices: List<HostDevice>,
    connectionState: ConnectionState,
    onDismiss: () -> Unit,
    onSelectDevice: (HostDevice) -> Unit,
    onDisconnect: () -> Unit,
    onPairNewDevice: () -> Unit,
    onSetOsOverride: (address: String, os: HostOs?) -> Unit,
    onRenameDevice: (address: String, alias: String) -> Unit,
    onForgetDevice: (address: String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var editingDevice by remember { mutableStateOf<HostDevice?>(null) }
    var renameText by remember { mutableStateOf("") }

    val connectedAddress = (connectionState as? ConnectionState.Connected)?.address
    val connectingAddress = (connectionState as? ConnectionState.Connecting)?.address

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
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
                Column {
                    Text(
                        text = "Host Devices",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = when (connectionState) {
                            is ConnectionState.Connected -> "Connected to ${connectionState.deviceName}"
                            is ConnectionState.Connecting -> "Connecting to ${connectionState.deviceName}…"
                            ConnectionState.Discoverable -> "Discoverable for pairing…"
                            ConnectionState.PermissionRequired -> "Bluetooth permission required"
                            ConnectionState.BluetoothDisabled -> "Turn on Bluetooth to connect"
                            else -> "Tap a paired device to switch instantly"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (connectedAddress != null) {
                    OutlinedButton(onClick = onDisconnect) {
                        Text("Disconnect")
                    }
                }
            }

            if (connectionState is ConnectionState.Connecting || connectionState == ConnectionState.Discoverable) {
                LinearWavyProgressIndicator(
                    modifier = Modifier.fillMaxWidth()
                )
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
                            imageVector = Icons.Rounded.Bluetooth,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = "No paired computers yet",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Tap Pair New Device below, then select Polygamouse in your Mac, PC, or iPad Bluetooth settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((devices.size * 116).coerceAtMost(380).dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(devices, key = { it.address }) { device ->
                        val isConnected = device.address == connectedAddress
                        val isConnecting = device.address == connectingAddress
                        val cardBg by animateColorAsState(
                            when {
                                isConnected -> MaterialTheme.colorScheme.primaryContainer
                                isConnecting -> MaterialTheme.colorScheme.secondaryContainer
                                else -> MaterialTheme.colorScheme.surfaceContainer
                            },
                            label = "hostCardBg"
                        )

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectDevice(device) },
                            color = cardBg,
                            shape = RoundedCornerShape(if (isConnected) 26.dp else 20.dp),
                            border = BorderStroke(
                                width = if (isConnected) 1.5.dp else 1.dp,
                                color = if (isConnected) {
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
                                        color = if (isConnected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                        },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = if (isConnected) {
                                                    Icons.Rounded.BluetoothConnected
                                                } else {
                                                    deviceCategoryIcon(device.category)
                                                },
                                                contentDescription = null,
                                                tint = if (isConnected) {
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
                                                if (isConnected) append(" · Connected")
                                                else if (isConnecting) append(" · Connecting…")
                                                else append(" · ${device.address.takeLast(8)}")
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (isConnected) {
                                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    }

                                    IconButton(
                                        onClick = {
                                            renameText = device.alias ?: device.name
                                            editingDevice = device
                                        },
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

                                // 1-tap OS override selector
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    listOf(HostOs.MACOS, HostOs.WINDOWS, HostOs.LINUX).forEach { os ->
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
                            }
                        }
                    }
                }
            }

            Button(
                onClick = onPairNewDevice,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(18.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Pair New Device (Make Discoverable)")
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
    trackpadSpeed: Float,
    naturalScroll: Boolean,
    hapticIntensity: HapticIntensity,
    gestureConfig: TrackpadGestureConfig,
    onDismiss: () -> Unit,
    onMouseDpiChange: (Int) -> Unit,
    onMouseAccelerationChange: (Boolean) -> Unit,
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val activeOs = activeDevice?.activeOs ?: HostOs.MACOS
                    listOf(HostOs.MACOS, HostOs.WINDOWS, HostOs.LINUX).forEach { os ->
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
            SectionCard(title = "Physical / Air Mouse") {
                Text(
                    text = "DPI sensitivity: $mouseDpi",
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
                ToggleRow(
                    title = "Pointer acceleration",
                    subtitle = "Faster wrist sweeps cover more screen",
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
                    Text("Recalibrate & Re-Center Motion Sensors")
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
