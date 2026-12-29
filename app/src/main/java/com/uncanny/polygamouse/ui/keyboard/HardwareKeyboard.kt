package com.uncanny.polygamouse.ui.keyboard

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.BrightnessLow
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.uncanny.polygamouse.data.bluetooth.ConsumerUsages
import com.uncanny.polygamouse.data.bluetooth.HidKeys
import com.uncanny.polygamouse.domain.model.ActiveModifiers
import com.uncanny.polygamouse.domain.model.HostOs
import com.uncanny.polygamouse.domain.model.ModifierKey
import com.uncanny.polygamouse.domain.model.ModifierLatch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private data class KeySpec(
    val label: String,
    val shiftLabel: String? = null,
    val code: Int = 0,
    val consumerUsage: Int? = null,
    val icon: ImageVector? = null,
    val weight: Float = 1f,
    val isAccent: Boolean = false
)

/**
 * Full hardware-emulated desktop keyboard featuring:
 *  - Esc, F1-F12 row + Fn toggle switching F-keys to Media/Brightness/System Consumer usages
 *  - Full number row, QWERTY, symbols, Tab, Caps Lock, Backspace (hold-to-repeat), Enter
 *  - Navigation keys (Del, Home, End, PgUp, PgDn) and full Arrow cluster
 *  - OS-aware sticky/latched/locked modifiers (Ctrl / Option / Command vs. Ctrl / Win / Alt)
 *    with single-tap latch, double-tap lock, and standalone Cmd/Win tap support.
 */
@Composable
fun HardwareKeyboard(
    hostOs: HostOs,
    onSendKey: (modifiers: Int, keyCode: Int) -> Unit,
    onSendConsumer: (usageId: Int) -> Unit,
    onHapticKeyTap: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = true
) {
    var activeModifiers by remember { mutableStateOf(ActiveModifiers()) }
    var fnActive by remember { mutableStateOf(false) }
    var capsActive by remember { mutableStateOf(false) }
    var lastModifierTapMs by remember { mutableLongStateOf(0L) }
    var lastModifierTapped by remember { mutableStateOf<ModifierKey?>(null) }

    val shiftOn = activeModifiers.stateOf(ModifierKey.LEFT_SHIFT) != ModifierLatch.OFF ||
        activeModifiers.stateOf(ModifierKey.RIGHT_SHIFT) != ModifierLatch.OFF
    val upperLetters = shiftOn xor capsActive
    val isMac = hostOs.effectiveOs.isApple

    val rowHeight = if (compact) 33.dp else 46.dp
    val fnRowHeight = if (compact) 27.dp else 35.dp
    val gap = if (compact) 3.dp else 5.dp

    fun pressKey(code: Int) {
        onHapticKeyTap()
        onSendKey(activeModifiers.bitMask(), code)
        if (activeModifiers.hasAny()) {
            activeModifiers = activeModifiers.consumeLatched()
        }
        if (code == HidKeys.CAPS_LOCK) {
            capsActive = !capsActive
        }
    }

    fun pressConsumer(usage: Int) {
        onHapticKeyTap()
        onSendConsumer(usage)
    }

    fun toggleModifier(key: ModifierKey) {
        onHapticKeyTap()
        val now = System.currentTimeMillis()
        val state = activeModifiers.stateOf(key)
        // Double-tap on a modifier locks it; tapping Cmd/Win alone twice? No, single-tap latches,
        // tapping an already latched Cmd/Win can trigger OS launcher cleanly via a dedicated quick button
        // or long-press. Here: OFF -> LATCHED -> LOCKED -> OFF.
        val isQuickDoubleTap = lastModifierTapped == key && now - lastModifierTapMs <= 280L
        lastModifierTapped = key
        lastModifierTapMs = now

        activeModifiers = if (isQuickDoubleTap && state == ModifierLatch.LATCHED) {
            activeModifiers.toggle(key) // goes straight to LOCKED
        } else {
            activeModifiers.toggle(key)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(gap)
    ) {
        // Row 0: Esc + F1-F12 (or Consumer Media keys when Fn is toggled)
        val fnRow = remember(fnActive) {
            if (!fnActive) {
                listOf(
                    KeySpec("Esc", code = HidKeys.ESC, weight = 1.25f, isAccent = true),
                    KeySpec("F1", code = HidKeys.F1),
                    KeySpec("F2", code = HidKeys.F2),
                    KeySpec("F3", code = HidKeys.F3),
                    KeySpec("F4", code = HidKeys.F4),
                    KeySpec("F5", code = HidKeys.F5),
                    KeySpec("F6", code = HidKeys.F6),
                    KeySpec("F7", code = HidKeys.F7),
                    KeySpec("F8", code = HidKeys.F8),
                    KeySpec("F9", code = HidKeys.F9),
                    KeySpec("F10", code = HidKeys.F10),
                    KeySpec("F11", code = HidKeys.F11),
                    KeySpec("F12", code = HidKeys.F12)
                )
            } else {
                listOf(
                    KeySpec("Esc", code = HidKeys.ESC, weight = 1.25f, isAccent = true),
                    KeySpec("Brightness Down", consumerUsage = ConsumerUsages.BRIGHTNESS_DOWN, icon = Icons.Rounded.BrightnessLow),
                    KeySpec("Brightness Up", consumerUsage = ConsumerUsages.BRIGHTNESS_UP, icon = Icons.Rounded.BrightnessHigh),
                    KeySpec("Mission Control", consumerUsage = ConsumerUsages.MISSION_CONTROL, icon = Icons.Rounded.GridView),
                    KeySpec("Search", consumerUsage = ConsumerUsages.AC_SEARCH, icon = Icons.Rounded.Search),
                    KeySpec("Back", consumerUsage = ConsumerUsages.AC_BACK, icon = Icons.AutoMirrored.Rounded.ArrowBack),
                    KeySpec("Forward", consumerUsage = ConsumerUsages.AC_FORWARD, icon = Icons.AutoMirrored.Rounded.ArrowForward),
                    KeySpec("Previous", consumerUsage = ConsumerUsages.PREV_TRACK, icon = Icons.Rounded.SkipPrevious),
                    KeySpec("Play/Pause", consumerUsage = ConsumerUsages.PLAY_PAUSE, icon = Icons.Rounded.PlayArrow),
                    KeySpec("Next", consumerUsage = ConsumerUsages.NEXT_TRACK, icon = Icons.Rounded.SkipNext),
                    KeySpec("Mute", consumerUsage = ConsumerUsages.MUTE, icon = Icons.AutoMirrored.Rounded.VolumeOff),
                    KeySpec("Volume Down", consumerUsage = ConsumerUsages.VOLUME_DOWN, icon = Icons.AutoMirrored.Rounded.VolumeDown),
                    KeySpec("Volume Up", consumerUsage = ConsumerUsages.VOLUME_UP, icon = Icons.AutoMirrored.Rounded.VolumeUp)
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(fnRowHeight),
            horizontalArrangement = Arrangement.spacedBy(gap)
        ) {
            for (spec in fnRow) {
                KeyCap(
                    label = spec.label,
                    icon = spec.icon,
                    modifier = Modifier
                        .weight(spec.weight)
                        .fillMaxHeight(),
                    accent = spec.isAccent,
                    smallText = true,
                    onTap = {
                        if (spec.consumerUsage != null) {
                            pressConsumer(spec.consumerUsage)
                        } else {
                            pressKey(spec.code)
                        }
                    }
                )
            }
        }

        // Row 1: Number & symbol row + Backspace (hold-to-repeat)
        val numRow = remember {
            listOf(
                KeySpec("`", "~", HidKeys.GRAVE),
                KeySpec("1", "!", HidKeys.NUM_1),
                KeySpec("2", "@", HidKeys.NUM_2),
                KeySpec("3", "#", HidKeys.NUM_3),
                KeySpec("4", "$", HidKeys.NUM_4),
                KeySpec("5", "%", HidKeys.NUM_5),
                KeySpec("6", "^", HidKeys.NUM_6),
                KeySpec("7", "&", HidKeys.NUM_7),
                KeySpec("8", "*", HidKeys.NUM_8),
                KeySpec("9", "(", HidKeys.NUM_9),
                KeySpec("0", ")", HidKeys.NUM_0),
                KeySpec("-", "_", HidKeys.MINUS),
                KeySpec("=", "+", HidKeys.EQUAL)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(rowHeight),
            horizontalArrangement = Arrangement.spacedBy(gap)
        ) {
            for (spec in numRow) {
                KeyCap(
                    label = if (shiftOn) spec.shiftLabel ?: spec.label else spec.label,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    onTap = { pressKey(spec.code) }
                )
            }
            KeyCap(
                label = "⌫",
                modifier = Modifier
                    .weight(1.55f)
                    .fillMaxHeight(),
                accent = true,
                repeatOnHold = true,
                onTap = { pressKey(HidKeys.BACKSPACE) }
            )
        }

        // Row 2: Tab + QWERTY + brackets/slash
        val topRow = remember {
            listOf(
                KeySpec("q", code = HidKeys.Q),
                KeySpec("w", code = HidKeys.W),
                KeySpec("e", code = HidKeys.E),
                KeySpec("r", code = HidKeys.R),
                KeySpec("t", code = HidKeys.T),
                KeySpec("y", code = HidKeys.Y),
                KeySpec("u", code = HidKeys.U),
                KeySpec("i", code = HidKeys.I),
                KeySpec("o", code = HidKeys.O),
                KeySpec("p", code = HidKeys.P),
                KeySpec("[", "{", HidKeys.LEFT_BRACKET),
                KeySpec("]", "}", HidKeys.RIGHT_BRACKET),
                KeySpec("\\", "|", HidKeys.BACKSLASH)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(rowHeight),
            horizontalArrangement = Arrangement.spacedBy(gap)
        ) {
            KeyCap(
                label = "Tab",
                modifier = Modifier
                    .weight(1.4f)
                    .fillMaxHeight(),
                accent = true,
                smallText = true,
                onTap = { pressKey(HidKeys.TAB) }
            )
            for (spec in topRow) {
                val display = when {
                    spec.shiftLabel != null && shiftOn -> spec.shiftLabel
                    spec.shiftLabel == null && upperLetters -> spec.label.uppercase()
                    else -> spec.label
                }
                KeyCap(
                    label = display,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    onTap = { pressKey(spec.code) }
                )
            }
        }

        // Row 3: Caps + ASDF + Enter
        val homeRow = remember {
            listOf(
                KeySpec("a", code = HidKeys.A),
                KeySpec("s", code = HidKeys.S),
                KeySpec("d", code = HidKeys.D),
                KeySpec("f", code = HidKeys.F),
                KeySpec("g", code = HidKeys.G),
                KeySpec("h", code = HidKeys.H),
                KeySpec("j", code = HidKeys.J),
                KeySpec("k", code = HidKeys.K),
                KeySpec("l", code = HidKeys.L),
                KeySpec(";", ":", HidKeys.SEMICOLON),
                KeySpec("'", "\"", HidKeys.APOSTROPHE)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(rowHeight),
            horizontalArrangement = Arrangement.spacedBy(gap)
        ) {
            KeyCap(
                label = "Caps",
                modifier = Modifier
                    .weight(1.6f)
                    .fillMaxHeight(),
                accent = true,
                smallText = true,
                latchState = if (capsActive) ModifierLatch.LOCKED else ModifierLatch.OFF,
                onTap = { pressKey(HidKeys.CAPS_LOCK) }
            )
            for (spec in homeRow) {
                val display = when {
                    spec.shiftLabel != null && shiftOn -> spec.shiftLabel
                    spec.shiftLabel == null && upperLetters -> spec.label.uppercase()
                    else -> spec.label
                }
                KeyCap(
                    label = display,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    onTap = { pressKey(spec.code) }
                )
            }
            KeyCap(
                label = "↵",
                modifier = Modifier
                    .weight(1.8f)
                    .fillMaxHeight(),
                accent = true,
                onTap = { pressKey(HidKeys.ENTER) }
            )
        }

        // Row 4: Shift + ZXCV + Del + Up Arrow
        val bottomRow = remember {
            listOf(
                KeySpec("z", code = HidKeys.Z),
                KeySpec("x", code = HidKeys.X),
                KeySpec("c", code = HidKeys.C),
                KeySpec("v", code = HidKeys.V),
                KeySpec("b", code = HidKeys.B),
                KeySpec("n", code = HidKeys.N),
                KeySpec("m", code = HidKeys.M),
                KeySpec(",", "<", HidKeys.COMMA),
                KeySpec(".", ">", HidKeys.PERIOD),
                KeySpec("/", "?", HidKeys.SLASH)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(rowHeight),
            horizontalArrangement = Arrangement.spacedBy(gap)
        ) {
            KeyCap(
                label = if (isMac) "⇧" else "Shift",
                modifier = Modifier
                    .weight(1.65f)
                    .fillMaxHeight(),
                accent = true,
                smallText = true,
                latchState = activeModifiers.stateOf(ModifierKey.LEFT_SHIFT),
                onTap = { toggleModifier(ModifierKey.LEFT_SHIFT) }
            )
            for (spec in bottomRow) {
                val display = when {
                    spec.shiftLabel != null && shiftOn -> spec.shiftLabel
                    spec.shiftLabel == null && upperLetters -> spec.label.uppercase()
                    else -> spec.label
                }
                KeyCap(
                    label = display,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    onTap = { pressKey(spec.code) }
                )
            }
            KeyCap(
                label = "Del",
                modifier = Modifier
                    .weight(1.1f)
                    .fillMaxHeight(),
                accent = true,
                smallText = true,
                onTap = { pressKey(HidKeys.DELETE) }
            )
            KeyCap(
                label = "▲",
                modifier = Modifier
                    .weight(1.05f)
                    .fillMaxHeight(),
                accent = true,
                repeatOnHold = true,
                onTap = { pressKey(HidKeys.UP_ARROW) }
            )
            KeyCap(
                label = "Ins",
                modifier = Modifier
                    .weight(0.95f)
                    .fillMaxHeight(),
                accent = true,
                smallText = true,
                onTap = { pressKey(HidKeys.INSERT) }
            )
        }

        // Row 5: Navigation micro strip (Home / End / PgUp / PgDn) when fullscreen
        if (!compact) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(fnRowHeight),
                horizontalArrangement = Arrangement.spacedBy(gap)
            ) {
                KeyCap("Home", Modifier.weight(1f).fillMaxHeight(), accent = true, smallText = true) {
                    pressKey(HidKeys.HOME)
                }
                KeyCap("End", Modifier.weight(1f).fillMaxHeight(), accent = true, smallText = true) {
                    pressKey(HidKeys.END)
                }
                KeyCap("PgUp", Modifier.weight(1f).fillMaxHeight(), accent = true, smallText = true) {
                    pressKey(HidKeys.PAGE_UP)
                }
                KeyCap("PgDn", Modifier.weight(1f).fillMaxHeight(), accent = true, smallText = true) {
                    pressKey(HidKeys.PAGE_DOWN)
                }
                KeyCap(
                    label = if (isMac) "⌘ Space" else "Win",
                    modifier = Modifier.weight(1.3f).fillMaxHeight(),
                    accent = true,
                    smallText = true
                ) {
                    onHapticKeyTap()
                    if (isMac) {
                        onSendKey(ModifierKey.LEFT_GUI.bitMask, HidKeys.SPACE)
                    } else {
                        onSendKey(ModifierKey.LEFT_GUI.bitMask, 0)
                    }
                }
            }
        }

        // Row 6: Fn | OS-adaptive Modifiers | Space | Arrow cluster (◀ ▼ ▶)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(rowHeight),
            horizontalArrangement = Arrangement.spacedBy(gap)
        ) {
            KeyCap(
                label = "Fn",
                modifier = Modifier
                    .weight(1.0f)
                    .fillMaxHeight(),
                accent = true,
                smallText = true,
                latchState = if (fnActive) ModifierLatch.LOCKED else ModifierLatch.OFF,
                onTap = {
                    onHapticKeyTap()
                    fnActive = !fnActive
                }
            )
            if (isMac) {
                ModifierCap(ModifierKey.LEFT_CTRL, hostOs, activeModifiers.stateOf(ModifierKey.LEFT_CTRL), Modifier.weight(1.0f).fillMaxHeight()) {
                    toggleModifier(ModifierKey.LEFT_CTRL)
                }
                ModifierCap(ModifierKey.LEFT_ALT, hostOs, activeModifiers.stateOf(ModifierKey.LEFT_ALT), Modifier.weight(1.0f).fillMaxHeight()) {
                    toggleModifier(ModifierKey.LEFT_ALT)
                }
                ModifierCap(ModifierKey.LEFT_GUI, hostOs, activeModifiers.stateOf(ModifierKey.LEFT_GUI), Modifier.weight(1.15f).fillMaxHeight()) {
                    toggleModifier(ModifierKey.LEFT_GUI)
                }
            } else {
                ModifierCap(ModifierKey.LEFT_CTRL, hostOs, activeModifiers.stateOf(ModifierKey.LEFT_CTRL), Modifier.weight(1.05f).fillMaxHeight()) {
                    toggleModifier(ModifierKey.LEFT_CTRL)
                }
                ModifierCap(ModifierKey.LEFT_GUI, hostOs, activeModifiers.stateOf(ModifierKey.LEFT_GUI), Modifier.weight(1.0f).fillMaxHeight()) {
                    toggleModifier(ModifierKey.LEFT_GUI)
                }
                ModifierCap(ModifierKey.LEFT_ALT, hostOs, activeModifiers.stateOf(ModifierKey.LEFT_ALT), Modifier.weight(1.0f).fillMaxHeight()) {
                    toggleModifier(ModifierKey.LEFT_ALT)
                }
            }

            KeyCap(
                label = "Space",
                modifier = Modifier
                    .weight(3.8f)
                    .fillMaxHeight(),
                smallText = true,
                onTap = { pressKey(HidKeys.SPACE) }
            )

            KeyCap(
                label = "◀",
                modifier = Modifier
                    .weight(1.0f)
                    .fillMaxHeight(),
                accent = true,
                repeatOnHold = true,
                onTap = { pressKey(HidKeys.LEFT_ARROW) }
            )
            KeyCap(
                label = "▼",
                modifier = Modifier
                    .weight(1.0f)
                    .fillMaxHeight(),
                accent = true,
                repeatOnHold = true,
                onTap = { pressKey(HidKeys.DOWN_ARROW) }
            )
            KeyCap(
                label = "▶",
                modifier = Modifier
                    .weight(1.0f)
                    .fillMaxHeight(),
                accent = true,
                repeatOnHold = true,
                onTap = { pressKey(HidKeys.RIGHT_ARROW) }
            )
        }
    }
}

@Composable
private fun ModifierCap(
    key: ModifierKey,
    hostOs: HostOs,
    latchState: ModifierLatch,
    modifier: Modifier = Modifier,
    onTap: () -> Unit
) {
    KeyCap(
        label = key.labelFor(hostOs),
        modifier = modifier,
        accent = true,
        smallText = true,
        latchState = latchState,
        onTap = onTap
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun KeyCap(
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    accent: Boolean = false,
    smallText: Boolean = false,
    latchState: ModifierLatch = ModifierLatch.OFF,
    repeatOnHold: Boolean = false,
    onTap: () -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    val currentOnTap by rememberUpdatedState(onTap)
    val scope = rememberCoroutineScope()
    var repeatJob by remember { mutableStateOf<Job?>(null) }

    val scaleState = animateFloatAsState(
        targetValue = if (pressed) 0.93f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "keyScale"
    )
    val cornerState = animateDpAsState(
        targetValue = if (pressed) 5.dp else 10.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "keyCorner"
    )
    val bgColorState = animateColorAsState(
        when {
            pressed -> MaterialTheme.colorScheme.primary
            latchState == ModifierLatch.LOCKED -> MaterialTheme.colorScheme.primary
            latchState == ModifierLatch.LATCHED -> MaterialTheme.colorScheme.primaryContainer
            accent -> MaterialTheme.colorScheme.surfaceContainerHighest
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        label = "keyBg"
    )
    val contentColor = when {
        pressed || latchState == ModifierLatch.LOCKED -> MaterialTheme.colorScheme.onPrimary
        latchState == ModifierLatch.LATCHED -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }

    // Draw-phase rounded rect & color + layer-phase scale: avoids recomposing 60+ keys per animation frame
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .drawBehind {
                val r = cornerState.value.toPx()
                drawRoundRect(
                    color = bgColorState.value,
                    cornerRadius = CornerRadius(r, r)
                )
            }
            .pointerInput(repeatOnHold) {
                awaitEachGesture {
                    val down = awaitPointerEvent()
                    if (down.changes.any { it.pressed }) {
                        pressed = true
                        currentOnTap()
                        down.changes.forEach { it.consume() }
                        try {
                            if (repeatOnHold) {
                                repeatJob?.cancel()
                                repeatJob = scope.launch {
                                    delay(360L)
                                    while (isActive) {
                                        currentOnTap()
                                        delay(55L)
                                    }
                                }
                            }
                            do {
                                val next = awaitPointerEvent()
                                next.changes.forEach { it.consume() }
                            } while (next.changes.any { it.pressed })
                        } finally {
                            repeatJob?.cancel()
                            pressed = false
                        }
                    }
                }
            }
            .padding(horizontal = 2.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(16.dp)
            )
        } else {
            Text(
                text = label,
                fontSize = if (smallText) 10.5.sp else 13.5.sp,
                fontWeight = if (latchState != ModifierLatch.OFF || accent) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip
            )
        }
        if (latchState == ModifierLatch.LATCHED) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 3.dp)
                    .size(4.dp)
                    .background(contentColor, CircleShape)
            )
        } else if (latchState == ModifierLatch.LOCKED) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 3.dp)
                    .height(2.5.dp)
                    .width(12.dp)
                    .background(contentColor, CircleShape)
            )
        }
    }
}
