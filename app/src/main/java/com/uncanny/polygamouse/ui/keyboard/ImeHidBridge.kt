package com.uncanny.polygamouse.ui.keyboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardReturn
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.uncanny.polygamouse.data.bluetooth.HidKeys
import com.uncanny.polygamouse.data.bluetooth.HidReportEncoder
import com.uncanny.polygamouse.domain.model.HostOs
import com.uncanny.polygamouse.domain.model.ModifierKey
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

internal const val IME_SENTINEL = "\u200B" // Hidden leading sentinel so IME backspace works when empty

internal data class ImeDiffResult(
    val arrowSteps: Int = 0, // negative = LEFT_ARROW, positive = RIGHT_ARROW
    val backspaces: Int = 0,
    val insertText: String = "",
    val pressedEnter: Boolean = false,
    val nextCursor: Int = 0
)

/**
 * Pure minimal diff helper between the last text/cursor sent over HID and the new IME buffer.
 * Uses LCP + LCS for single-region edits and keeps cursor tracking exact.
 */
internal fun computeImeDiff(
    previousVisible: String,
    previousCursor: Int,
    incomingRaw: String,
    incomingCursor: Int = incomingRaw.length
): ImeDiffResult {
    val hasNewline = incomingRaw.contains('\n') || incomingRaw.contains('\r')
    val cleanIncoming = incomingRaw.replace("\r\n", "").replace("\n", "").replace("\r", "")

    val prevLen = previousVisible.length
    val nextLen = cleanIncoming.length
    val safePrevCursor = previousCursor.coerceIn(0, prevLen)

    var lcp = 0
    val maxLcp = minOf(prevLen, nextLen)
    while (lcp < maxLcp && previousVisible[lcp] == cleanIncoming[lcp]) lcp++

    var lcs = 0
    val maxLcs = minOf(prevLen - lcp, nextLen - lcp)
    while (lcs < maxLcs && previousVisible[prevLen - 1 - lcs] == cleanIncoming[nextLen - 1 - lcs]) lcs++

    val targetEditEnd = prevLen - lcs
    val backspaces = targetEditEnd - lcp
    val insertText = cleanIncoming.substring(lcp, nextLen - lcs)
    val safeNextCursor = incomingCursor.coerceIn(0, nextLen)

    val arrowSteps = if (backspaces == 0 && insertText.isEmpty() && !hasNewline) {
        safeNextCursor - safePrevCursor
    } else {
        targetEditEnd - safePrevCursor
    }

    val nextCursor = when {
        hasNewline -> 0
        backspaces == 0 && insertText.isEmpty() -> safeNextCursor
        else -> lcp + insertText.length
    }

    return ImeDiffResult(
        arrowSteps = arrowSteps,
        backspaces = backspaces,
        insertText = insertText,
        pressedEnter = hasNewline,
        nextCursor = nextCursor
    )
}

/**
 * Multi-hunk word-anchored diff for large Gboard voice-typing autocorrects where an earlier
 * word is corrected AT THE SAME TIME as new words are appended at the end.
 *
 * Instead of backspacing 45 characters back through unchanged text and slowly re-typing them,
 * finds unchanged interior word spans and emits tiny surgical edits (arrows + word edit only).
 */
internal fun computeImeEditSequence(
    previousVisible: String,
    previousCursor: Int,
    incomingRaw: String,
    incomingCursor: Int = incomingRaw.length,
    hostOs: HostOs = HostOs.UNKNOWN
): Pair<List<Pair<Int, Int>>, Int> {
    val hasNewline = incomingRaw.contains('\n') || incomingRaw.contains('\r')
    val cleanIncoming = incomingRaw.replace("\r\n", "").replace("\n", "").replace("\r", "")

    val single = computeImeDiff(previousVisible, previousCursor, cleanIncoming, incomingCursor)
    // Fast path for normal single-char typing, short edits, or pure cursor moves
    if (single.backspaces < 6 || single.insertText.isEmpty()) {
        val safePrev = previousCursor.coerceIn(0, previousVisible.length)
        val target = (safePrev + single.arrowSteps).coerceIn(0, previousVisible.length)
        val seq = encodeDiffResult(
            diff = single.copy(pressedEnter = hasNewline),
            text = previousVisible,
            fromCursor = safePrev,
            toCursor = target,
            hostOs = hostOs
        )
        val endCursor = if (hasNewline) 0 else single.nextCursor
        return seq to endCursor
    }

    // Tokenize only the changed middle region into words/whitespace for surgical multi-hunk edits
    val prevLen = previousVisible.length
    val nextLen = cleanIncoming.length
    var lcp = 0
    while (lcp < minOf(prevLen, nextLen) && previousVisible[lcp] == cleanIncoming[lcp]) lcp++
    var lcs = 0
    val maxLcs = minOf(prevLen - lcp, nextLen - lcp)
    while (lcs < maxLcs && previousVisible[prevLen - 1 - lcs] == cleanIncoming[nextLen - 1 - lcs]) lcs++

    val oldMid = previousVisible.substring(lcp, prevLen - lcs)
    val newMid = cleanIncoming.substring(lcp, nextLen - lcs)
    val oldTokens = tokenizeKeepSpaces(oldMid)
    val newTokens = tokenizeKeepSpaces(newMid)

    // Compute token LCS DP (bounded to avoid excessive memory on huge pastes)
    val m = oldTokens.size
    val n = newTokens.size
    if (m == 0 || n == 0 || m * n > 2500) {
        val safePrev = previousCursor.coerceIn(0, prevLen)
        val target = (safePrev + single.arrowSteps).coerceIn(0, prevLen)
        val seq = encodeDiffResult(single.copy(pressedEnter = hasNewline), previousVisible, safePrev, target, hostOs)
        return seq to (if (hasNewline) 0 else single.nextCursor)
    }

    val dp = Array(m + 1) { IntArray(n + 1) }
    for (i in m - 1 downTo 0) {
        for (j in n - 1 downTo 0) {
            dp[i][j] = if (oldTokens[i] == newTokens[j]) {
                dp[i + 1][j + 1] + 1
            } else {
                maxOf(dp[i + 1][j], dp[i][j + 1])
            }
        }
    }

    // Collect matched unchanged anchor token ranges inside oldMid/newMid
    val anchors = ArrayList<IntArray>()
    var i = 0
    var j = 0
    var oldPos: Int
    var newPos: Int
    val oldOffsets = IntArray(m + 1)
    for (k in 0 until m) oldOffsets[k + 1] = oldOffsets[k] + oldTokens[k].length
    val newOffsets = IntArray(n + 1)
    for (k in 0 until n) newOffsets[k + 1] = newOffsets[k] + newTokens[k].length

    while (i < m && j < n) {
        when {
            oldTokens[i] == newTokens[j] -> {
                anchors.add(intArrayOf(oldOffsets[i], oldOffsets[i] + oldTokens[i].length, newOffsets[j], newOffsets[j] + newTokens[j].length))
                i++
                j++
            }
            dp[i + 1][j] >= dp[i][j + 1] -> i++
            else -> j++
        }
    }

    // No useful unchanged interior anchor -> fall back to single minimal diff
    if (anchors.isEmpty()) {
        val safePrev = previousCursor.coerceIn(0, prevLen)
        val target = (safePrev + single.arrowSteps).coerceIn(0, prevLen)
        val seq = encodeDiffResult(single.copy(pressedEnter = hasNewline), previousVisible, safePrev, target, hostOs)
        return seq to (if (hasNewline) 0 else single.nextCursor)
    }

    // Emit surgical hunks left-to-right relative to live simulated client cursor
    val seq = ArrayList<Pair<Int, Int>>()
    val live = StringBuilder(previousVisible)
    var simCursor = previousCursor.coerceIn(0, prevLen)
    var cumulativeDelta = 0
    oldPos = 0
    newPos = 0

    for (anchor in anchors) {
        val aOldStart = anchor[0]
        val aOldEnd = anchor[1]
        val aNewStart = anchor[2]
        val aNewEnd = anchor[3]
        if (aOldStart > oldPos || aNewStart > newPos) {
            val hOldRaw = oldMid.substring(oldPos, aOldStart)
            val hNewRaw = newMid.substring(newPos, aNewStart)
            var hLcp = 0
            val maxHLcp = minOf(hOldRaw.length, hNewRaw.length)
            while (hLcp < maxHLcp && hOldRaw[hLcp] == hNewRaw[hLcp]) hLcp++
            val hOldStart = lcp + oldPos + hLcp + cumulativeDelta
            val hOldEnd = lcp + aOldStart + cumulativeDelta
            val delCount = hOldEnd - hOldStart
            val ins = hNewRaw.substring(hLcp)
            if (delCount > 0 || ins.isNotEmpty()) {
                appendSmartMove(seq, live, simCursor, hOldEnd, hostOs)
                repeat(delCount) { seq.add(0 to HidKeys.BACKSPACE) }
                for (ch in ins) HidReportEncoder.charToHidKey(ch)?.let(seq::add)
                live.replace(hOldStart, hOldEnd, ins)
                simCursor = hOldStart + ins.length
                cumulativeDelta += (ins.length - delCount)
            }
        }
        oldPos = aOldEnd
        newPos = aNewEnd
    }

    // Trailing hunk after last matched anchor
    if (oldMid.length > oldPos || newMid.length > newPos) {
        val hOldRaw = oldMid.substring(oldPos)
        val hNewRaw = newMid.substring(newPos)
        var hLcp = 0
        val maxHLcp = minOf(hOldRaw.length, hNewRaw.length)
        while (hLcp < maxHLcp && hOldRaw[hLcp] == hNewRaw[hLcp]) hLcp++
        val hOldStart = lcp + oldPos + hLcp + cumulativeDelta
        val hOldEnd = lcp + oldMid.length + cumulativeDelta
        val delCount = hOldEnd - hOldStart
        val ins = hNewRaw.substring(hLcp)
        if (delCount > 0 || ins.isNotEmpty()) {
            appendSmartMove(seq, live, simCursor, hOldEnd, hostOs)
            repeat(delCount) { seq.add(0 to HidKeys.BACKSPACE) }
            for (ch in ins) HidReportEncoder.charToHidKey(ch)?.let(seq::add)
            live.replace(hOldStart, hOldEnd, ins)
            simCursor = hOldStart + ins.length
        }
    }

    val safeNextCursor = incomingCursor.coerceIn(0, nextLen)
    if (hasNewline) {
        seq.add(0 to HidKeys.ENTER)
        return seq to 0
    }
    var endCursor = simCursor.coerceIn(0, nextLen)
    if (safeNextCursor != endCursor && seq.isEmpty()) {
        appendSmartMove(seq, live, endCursor, safeNextCursor, hostOs)
        endCursor = safeNextCursor
    }
    return seq to endCursor
}

private const val WORD_JUMP_MIN_DISTANCE = 8

private fun isAsciiWordChar(ch: Char): Boolean =
    (ch in 'a'..'z') || (ch in 'A'..'Z') || (ch in '0'..'9')

private fun nextWordStopLeft(text: CharSequence, pos: Int): Int? {
    if (pos <= 0) return null
    var p = pos
    if (text[p - 1] == ' ') {
        if (p >= 2 && text[p - 2] == ' ') return null
        p--
    }
    if (p <= 0 || !isAsciiWordChar(text[p - 1])) return null
    while (p > 0 && isAsciiWordChar(text[p - 1])) p--
    if (p > 0 && text[p - 1] != ' ') return null
    if (p >= 2 && text[p - 1] == ' ' && text[p - 2] == ' ') return null
    return if (pos - p >= 3) p else null
}

private fun nextWordStopRight(text: CharSequence, pos: Int, hostOs: HostOs): Int? {
    val len = text.length
    if (pos >= len) return null
    var p = pos
    if (text[p] == ' ') {
        if (p + 1 < len && text[p + 1] == ' ') return null
        p++
    }
    if (p >= len || !isAsciiWordChar(text[p])) return null
    if (pos > 0 && text[pos - 1] != ' ' && !isAsciiWordChar(text[pos - 1])) return null
    while (p < len && isAsciiWordChar(text[p])) p++
    return when {
        hostOs.isApple -> {
            // macOS/iOS Option+Right lands at end of current/next word
            if (p < len && text[p] != ' ') return null
            if (p + 1 < len && text[p] == ' ' && text[p + 1] == ' ') return null
            if (p - pos >= 3) p else null
        }
        hostOs == HostOs.WINDOWS -> {
            // Windows Ctrl+Right lands at start of next word
            if (p == len) return if (p - pos >= 3) p else null
            if (text[p] != ' ') return null
            if (p + 1 < len && text[p + 1] == ' ') return null
            val afterSpace = p + 1
            if (afterSpace >= len || !isAsciiWordChar(text[afterSpace])) return null
            if (afterSpace - pos >= 3) afterSpace else null
        }
        else -> null
    }
}

/**
 * Emits fast OS-native word jumps (Option+Arrow on Apple, Ctrl+Arrow on Windows/Linux/Android)
 * strictly across clean alphanumeric words separated by single spaces, falling back to plain
 * arrows near punctuation or short distances so host cursor state stays 100% synchronized.
 */
internal fun appendSmartMove(
    seq: MutableList<Pair<Int, Int>>,
    text: CharSequence,
    fromCursor: Int,
    toCursor: Int,
    hostOs: HostOs
) {
    val len = text.length
    var cur = fromCursor.coerceIn(0, len)
    val target = toCursor.coerceIn(0, len)
    val canWordJump = hostOs != HostOs.UNKNOWN && abs(target - cur) >= WORD_JUMP_MIN_DISTANCE
    val wordMod = if (hostOs.isApple) ModifierKey.LEFT_ALT.bitMask else ModifierKey.LEFT_CTRL.bitMask

    if (canWordJump && target < cur) {
        while (cur > target) {
            val next = nextWordStopLeft(text, cur)
            if (next != null && next >= target) {
                seq.add(wordMod to HidKeys.LEFT_ARROW)
                cur = next
            } else {
                seq.add(0 to HidKeys.LEFT_ARROW)
                cur--
            }
        }
        return
    }

    if (canWordJump && target > cur && (hostOs.isApple || hostOs == HostOs.WINDOWS)) {
        while (cur < target) {
            val next = nextWordStopRight(text, cur, hostOs)
            if (next != null && next <= target) {
                seq.add(wordMod to HidKeys.RIGHT_ARROW)
                cur = next
            } else {
                seq.add(0 to HidKeys.RIGHT_ARROW)
                cur++
            }
        }
        return
    }

    val delta = target - cur
    if (delta < 0) repeat(-delta) { seq.add(0 to HidKeys.LEFT_ARROW) }
    else if (delta > 0) repeat(delta) { seq.add(0 to HidKeys.RIGHT_ARROW) }
}

private fun tokenizeKeepSpaces(text: String): List<String> {
    if (text.isEmpty()) return emptyList()
    val tokens = ArrayList<String>()
    var start = 0
    var inSpace = text[0].isWhitespace()
    for (idx in 1 until text.length) {
        val curSpace = text[idx].isWhitespace()
        if (curSpace != inSpace) {
            tokens.add(text.substring(start, idx))
            start = idx
            inSpace = curSpace
        }
    }
    tokens.add(text.substring(start))
    return tokens
}

private fun encodeDiffResult(
    diff: ImeDiffResult,
    text: CharSequence,
    fromCursor: Int,
    toCursor: Int,
    hostOs: HostOs
): List<Pair<Int, Int>> {
    val cap = abs(diff.arrowSteps) + diff.backspaces + diff.insertText.length + 1
    val seq = ArrayList<Pair<Int, Int>>(cap)
    appendSmartMove(seq, text, fromCursor, toCursor, hostOs)
    repeat(diff.backspaces) { seq.add(0 to HidKeys.BACKSPACE) }
    for (ch in diff.insertText) {
        HidReportEncoder.charToHidKey(ch)?.let(seq::add)
    }
    if (diff.pressedEnter) {
        seq.add(0 to HidKeys.ENTER)
    }
    return seq
}

/**
 * Hides the single leading [IME_SENTINEL] character from the rendered field so the blinking
 * cursor starts cleanly at visual index 0 and naturally tracks the edit position.
 */
private object SentinelHidingTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        if (!raw.startsWith(IME_SENTINEL)) {
            return TransformedText(text, OffsetMapping.Identity)
        }
        val visible = AnnotatedString(raw.substring(1))
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int =
                (offset - 1).coerceIn(0, visible.length)

            override fun transformedToOriginal(offset: Int): Int =
                (offset + 1).coerceIn(1, raw.length)
        }
        return TransformedText(visible, mapping)
    }
}

/**
 * Native Android IME-to-HID bridge overlay.
 * Wraps cleanly up to 3 lines so long voice-dictated sentences stay readable and cursor
 * dragging to start/end works naturally without fighting horizontal scroll clipping.
 */
@Composable
fun ImeHidBridgeStrip(
    visible: Boolean,
    onSendKey: (modifiers: Int, keyCode: Int) -> Unit,
    onSendKeySequence: (List<Pair<Int, Int>>) -> Unit = { seq ->
        for ((mods, code) in seq) onSendKey(mods, code)
    },
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    hostOs: HostOs = HostOs.UNKNOWN
) {
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val maxFieldHeightPx = remember(density) { with(density) { 80.dp.toPx() } }
    val edgePadPx = remember(density) { with(density) { 14.dp.toPx() } }
    var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
    var backspaceRepeatJob by remember { mutableStateOf<Job?>(null) }
    var backspacePressed by remember { mutableStateOf(false) }
    var fieldValue by remember {
        mutableStateOf(TextFieldValue(text = IME_SENTINEL, selection = TextRange(IME_SENTINEL.length)))
    }
    var lastSentVisible by remember { mutableStateOf("") }
    var lastClientCursor by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) {
        onDispose { backspaceRepeatJob?.cancel() }
    }

    fun resetBuffer() {
        lastSentVisible = ""
        lastClientCursor = 0
        fieldValue = TextFieldValue(
            text = IME_SENTINEL,
            selection = TextRange(IME_SENTINEL.length)
        )
    }

    fun emitEnter() {
        onSendKey(0, HidKeys.ENTER)
        resetBuffer()
    }

    fun emitSingleBackspace() {
        if (lastSentVisible.isNotEmpty() && lastClientCursor > 0) {
            val delIdx = lastClientCursor - 1
            val updated = lastSentVisible.removeRange(delIdx, lastClientCursor)
            val nextCursor = delIdx
            lastSentVisible = updated
            lastClientCursor = nextCursor
            fieldValue = TextFieldValue(
                text = IME_SENTINEL + updated,
                selection = TextRange(nextCursor + 1)
            )
        } else if (lastSentVisible.isEmpty()) {
            resetBuffer()
        }
        onSendKey(0, HidKeys.BACKSPACE)
    }

    fun processIncoming(incoming: TextFieldValue) {
        val rawText = incoming.text
        val sentinelDropped = !rawText.startsWith(IME_SENTINEL)
        val visibleIncoming = rawText.replace(IME_SENTINEL, "")

        if (sentinelDropped && lastSentVisible.isEmpty() && visibleIncoming.isEmpty()) {
            onSendKey(0, HidKeys.BACKSPACE)
            resetBuffer()
            return
        }

        val rawOffsetShift = if (sentinelDropped) 0 else -1
        val incomingCursor = (incoming.selection.end + rawOffsetShift).coerceIn(0, visibleIncoming.length)
        val hasNewline = visibleIncoming.contains('\n') || visibleIncoming.contains('\r')
        val isPureCursorMove = incoming.selection.collapsed &&
            visibleIncoming == lastSentVisible &&
            !hasNewline

        val shouldSyncCursor = !isPureCursorMove ||
            (incomingCursor != lastClientCursor && incoming.selection.collapsed)

        if (shouldSyncCursor) {
            val (sequence, nextCursor) = computeImeEditSequence(
                previousVisible = lastSentVisible,
                previousCursor = lastClientCursor,
                incomingRaw = visibleIncoming,
                incomingCursor = incomingCursor,
                hostOs = hostOs
            )
            if (sequence.isNotEmpty()) {
                onSendKeySequence(sequence)
            }
            if (hasNewline) {
                resetBuffer()
                return
            }
            lastSentVisible = visibleIncoming
            lastClientCursor = nextCursor
        }

        val anchoredText = if (sentinelDropped) IME_SENTINEL + visibleIncoming else rawText
        val shift = if (sentinelDropped) 1 else 0
        val safeStart = (incoming.selection.start + shift).coerceIn(1, anchoredText.length)
        val safeEnd = (incoming.selection.end + shift).coerceIn(1, anchoredText.length)
        fieldValue = if (sentinelDropped || safeStart != incoming.selection.start || safeEnd != incoming.selection.end) {
            incoming.copy(
                text = anchoredText,
                selection = TextRange(safeStart, safeEnd)
            )
        } else {
            incoming
        }
    }

    LaunchedEffect(visible) {
        if (visible) {
            resetBuffer()
            focusRequester.requestFocus()
            keyboardController?.show()
        } else {
            keyboardController?.hide()
        }
    }

    // Keep caret smoothly visible when dragging UP or DOWN across long wrapped sentences
    LaunchedEffect(fieldValue.selection, textLayoutResult, lastSentVisible) {
        val layout = textLayoutResult ?: return@LaunchedEffect
        val maxLen = layout.layoutInput.text.length
        val transformedOffset = (fieldValue.selection.end - 1).coerceIn(0, maxLen)
        val rect = layout.getCursorRect(transformedOffset)
        val viewport = scrollState.viewportSize.toFloat().takeIf { it > 0f } ?: maxFieldHeightPx
        val currentScroll = scrollState.value.toFloat()
        val targetScroll = when {
            rect.top - edgePadPx < currentScroll ->
                (rect.top - edgePadPx).coerceAtLeast(0f).toInt()
            rect.bottom + edgePadPx > currentScroll + viewport ->
                (rect.bottom + edgePadPx - viewport).coerceAtLeast(0f).toInt()
            else -> return@LaunchedEffect
        }
        scrollState.scrollTo(targetScroll)
    }

    AnimatedVisibility(
        visible = visible,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
        modifier = modifier
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(26.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            tonalElevation = 4.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Keyboard,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 24.dp, max = 80.dp)
                        .verticalScroll(scrollState),
                    contentAlignment = Alignment.CenterStart
                ) {
                    BasicTextField(
                        value = fieldValue,
                        onValueChange = ::processIncoming,
                        onTextLayout = { textLayoutResult = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown) {
                                    when (event.key) {
                                        Key.Backspace -> {
                                            emitSingleBackspace()
                                            true
                                        }
                                        Key.Enter -> {
                                            emitEnter()
                                            true
                                        }
                                        else -> false
                                    }
                                } else false
                            },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        singleLine = false,
                        minLines = 1,
                        maxLines = Int.MAX_VALUE,
                        visualTransformation = SentinelHidingTransformation,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Default
                        ),
                        keyboardActions = KeyboardActions(
                            onAny = { emitEnter() }
                        ),
                        decorationBox = { innerTextField ->
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (lastSentVisible.isEmpty()) {
                                    Text(
                                        text = "Type or dictate…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                        maxLines = 1
                                    )
                                }
                                innerTextField()
                            }
                        }
                    )
                }

                // Long-press repeating Backspace matching Android keyboard rapid delete
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(
                            if (backspacePressed) {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            } else {
                                Color.Transparent
                            }
                        )
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitPointerEvent()
                                if (down.changes.any { it.pressed }) {
                                    backspacePressed = true
                                    emitSingleBackspace()
                                    down.changes.forEach { it.consume() }
                                    backspaceRepeatJob?.cancel()
                                    backspaceRepeatJob = scope.launch {
                                        delay(380L)
                                        var elapsedMs = 0L
                                        while (isActive) {
                                            emitSingleBackspace()
                                            val stepMs = if (elapsedMs >= 1200L) 30L else 55L
                                            delay(stepMs)
                                            elapsedMs += stepMs
                                        }
                                    }
                                    do {
                                        val next = awaitPointerEvent()
                                        next.changes.forEach { it.consume() }
                                    } while (next.changes.any { it.pressed })
                                    backspaceRepeatJob?.cancel()
                                    backspacePressed = false
                                }
                            }
                        }
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Backspace,
                        contentDescription = "Backspace (hold to delete quickly)",
                        tint = if (backspacePressed) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.size(18.dp)
                    )
                }
                FilledTonalIconButton(
                    onClick = ::emitEnter,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardReturn,
                        contentDescription = "Enter",
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Hide keyboard bridge",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
