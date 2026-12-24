package com.uncanny.polygamouse.ui.combo

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.uncanny.polygamouse.domain.model.GestureAction
import com.uncanny.polygamouse.domain.model.HostOs
import com.uncanny.polygamouse.domain.model.TrackpadGestureConfig
import com.uncanny.polygamouse.ui.keyboard.HardwareKeyboard
import com.uncanny.polygamouse.ui.trackpad.TrackpadSurface

/**
 * GhostBoard-inspired Trackpad + Full Hardware Keyboard Combo Mode.
 * Supports one-tap expansion to fullscreen keyboard or quick switch to the user's native Android IME.
 */
@Composable
fun ComboScreen(
    sensitivity: Float,
    naturalScroll: Boolean,
    hostOs: HostOs,
    gestureConfig: TrackpadGestureConfig,
    isConnected: Boolean,
    fullscreenKeyboard: Boolean,
    onToggleFullscreenKeyboard: () -> Unit,
    onOpenIme: () -> Unit,
    onMove: (Float, Float) -> Unit,
    onScroll: (Int, Int) -> Unit,
    onButtonState: (Int, Boolean) -> Unit,
    onClick: (Int) -> Unit,
    onGestureAction: (GestureAction) -> Unit,
    onSendKey: (modifiers: Int, keyCode: Int) -> Unit,
    onSendConsumer: (usageId: Int) -> Unit,
    onHapticClickDown: () -> Unit,
    onHapticClickRelease: () -> Unit,
    onHapticSecondaryClick: () -> Unit,
    onHapticScrollTick: () -> Unit,
    onHapticGestureCommit: () -> Unit,
    onHapticDragToggle: (Boolean) -> Unit,
    onHapticKeyTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AnimatedVisibility(
            visible = !fullscreenKeyboard,
            modifier = if (!fullscreenKeyboard) Modifier.weight(1f) else Modifier
        ) {
            TrackpadSurface(
                sensitivity = sensitivity,
                naturalScroll = naturalScroll,
                hostOs = hostOs,
                gestureConfig = gestureConfig,
                isConnected = isConnected,
                showClickBar = false,
                onMove = onMove,
                onScroll = onScroll,
                onButtonState = onButtonState,
                onClick = onClick,
                onGestureAction = onGestureAction,
                onHapticClickDown = onHapticClickDown,
                onHapticClickRelease = onHapticClickRelease,
                onHapticSecondaryClick = onHapticSecondaryClick,
                onHapticScrollTick = onHapticScrollTick,
                onHapticGestureCommit = onHapticGestureCommit,
                onHapticDragToggle = onHapticDragToggle,
                compact = true
            )
        }

        // Expressive floating toolbar strip
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(22.dp),
            tonalElevation = 2.dp,
            modifier = Modifier
                .widthIn(max = 980.dp)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = {
                            onHapticClickDown()
                            onGestureAction(GestureAction.SPOTLIGHT)
                        },
                        contentPadding = ButtonDefaults.ButtonWithIconContentPadding
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (hostOs.effectiveOs.isApple) "Spotlight" else "Search")
                    }
                    FilledTonalButton(
                        onClick = {
                            onHapticClickDown()
                            onOpenIme()
                        },
                        contentPadding = ButtonDefaults.ButtonWithIconContentPadding
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Keyboard,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("My KB")
                    }
                }

                FilledTonalButton(
                    onClick = {
                        onHapticClickDown()
                        onToggleFullscreenKeyboard()
                    },
                    colors = if (fullscreenKeyboard) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    },
                    contentPadding = ButtonDefaults.ButtonWithIconContentPadding
                ) {
                    Icon(
                        imageVector = if (fullscreenKeyboard) {
                            Icons.Rounded.FullscreenExit
                        } else {
                            Icons.Rounded.Fullscreen
                        },
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (fullscreenKeyboard) "Split" else "Expand")
                }
            }
        }

        // Full Hardware-Emulated Keyboard
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(22.dp),
            modifier = if (fullscreenKeyboard) {
                Modifier
                    .weight(1f)
                    .widthIn(max = 980.dp)
                    .fillMaxWidth()
            } else {
                Modifier
                    .widthIn(max = 980.dp)
                    .fillMaxWidth()
            }
        ) {
            Column(
                modifier = Modifier.padding(vertical = 8.dp),
                verticalArrangement = if (fullscreenKeyboard) Arrangement.Center else Arrangement.Bottom
            ) {
                HardwareKeyboard(
                    hostOs = hostOs,
                    onSendKey = onSendKey,
                    onSendConsumer = onSendConsumer,
                    onHapticKeyTap = onHapticKeyTap,
                    compact = !fullscreenKeyboard
                )
                Spacer(Modifier.width(0.dp))
            }
        }
    }
}
