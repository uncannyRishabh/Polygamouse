package com.uncanny.polygamouse

import com.uncanny.polygamouse.data.bluetooth.HidKeys
import com.uncanny.polygamouse.data.bluetooth.HidReportEncoder
import com.uncanny.polygamouse.domain.model.HostOs
import com.uncanny.polygamouse.domain.model.ModifierKey
import com.uncanny.polygamouse.ui.keyboard.ImeDiffResult
import com.uncanny.polygamouse.ui.keyboard.appendSmartMove
import com.uncanny.polygamouse.ui.keyboard.computeImeDiff
import com.uncanny.polygamouse.ui.keyboard.computeImeEditSequence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImeTextDiffTest {

    @Test
    fun incrementalTyping_appendsOnlyNewChar() {
        assertEquals(
            ImeDiffResult(arrowSteps = 0, backspaces = 0, insertText = "h", nextCursor = 1),
            computeImeDiff("", 0, "h", 1)
        )
        assertEquals(
            ImeDiffResult(arrowSteps = 0, backspaces = 0, insertText = "e", nextCursor = 2),
            computeImeDiff("h", 1, "he", 2)
        )
        assertEquals(
            ImeDiffResult(arrowSteps = 0, backspaces = 0, insertText = "llo", nextCursor = 5),
            computeImeDiff("he", 2, "hello", 5)
        )
    }

    @Test
    fun voiceDictation_fullSentenceCommitsInOneUpdate() {
        val sentence = "hello world how are you"
        assertEquals(
            ImeDiffResult(arrowSteps = 0, backspaces = 0, insertText = sentence, nextCursor = sentence.length),
            computeImeDiff("", 0, sentence, sentence.length)
        )
    }

    @Test
    fun midSentenceInsert_doesNotDeleteOrRetypeTrailingSuffix() {
        // Cursor already repositioned to index 5 between "hello" and " world"
        assertEquals(
            ImeDiffResult(arrowSteps = 0, backspaces = 0, insertText = "X", nextCursor = 6),
            computeImeDiff("hello world", 5, "helloX world", 6)
        )
        // Even if cursor was still at the end (11), emits LEFT arrows instead of deleting " world"
        assertEquals(
            ImeDiffResult(arrowSteps = -6, backspaces = 0, insertText = "X", nextCursor = 6),
            computeImeDiff("hello world", 11, "helloX world", 6)
        )
    }

    @Test
    fun midSentenceDelete_removesOnlyTargetChar() {
        assertEquals(
            ImeDiffResult(arrowSteps = 0, backspaces = 1, insertText = "", nextCursor = 5),
            computeImeDiff("helloX world", 6, "hello world", 5)
        )
    }

    @Test
    fun midSentenceReplacement_replacesOnlyChangedWord() {
        // "hel world" -> "hello world" leaves " world" completely untouched!
        assertEquals(
            ImeDiffResult(arrowSteps = 0, backspaces = 0, insertText = "lo", nextCursor = 5),
            computeImeDiff("hel world", 3, "hello world", 5)
        )
    }

    @Test
    fun pureCursorReposition_emitsOnlyArrowSteps() {
        assertEquals(
            ImeDiffResult(arrowSteps = -6, backspaces = 0, insertText = "", nextCursor = 5),
            computeImeDiff("hello world", 11, "hello world", 5)
        )
        assertEquals(
            ImeDiffResult(arrowSteps = 4, backspaces = 0, insertText = "", nextCursor = 9),
            computeImeDiff("hello world", 5, "hello world", 9)
        )
    }

    @Test
    fun backspaceAtEnd_deletesSingleAndMultipleChars() {
        assertEquals(
            ImeDiffResult(arrowSteps = 0, backspaces = 1, insertText = "", nextCursor = 4),
            computeImeDiff("hello", 5, "hell", 4)
        )
        assertEquals(
            ImeDiffResult(arrowSteps = 0, backspaces = 5, insertText = "", nextCursor = 6),
            computeImeDiff("hello world", 11, "hello ", 6)
        )
    }

    @Test
    fun enterNewline_setsPressedEnterAndResetsCursor() {
        assertEquals(
            ImeDiffResult(arrowSteps = 0, backspaces = 0, insertText = "", pressedEnter = true, nextCursor = 0),
            computeImeDiff("hello", 5, "hello\n", 6)
        )
        assertEquals(
            ImeDiffResult(arrowSteps = 0, backspaces = 0, insertText = "hi", pressedEnter = true, nextCursor = 0),
            computeImeDiff("", 0, "hi\r\n", 4)
        )
    }

    @Test
    fun identicalTextAndCursor_emitsNoOp() {
        assertEquals(
            ImeDiffResult(arrowSteps = 0, backspaces = 0, insertText = "", nextCursor = 4),
            computeImeDiff("same", 4, "same", 4)
        )
    }

    @Test
    fun voiceAutocorrectMidSentenceWithEndAppend_usesSurgicalHunks() {
        val prev = "it clears the old sentence one by one who like one character by one charac"
        val next = "it clear the old sentence one by one like one character by one character"
        val (seq, nextCursor) = computeImeEditSequence(prev, prev.length, next, next.length)

        val (replayed, endCursor) = replayHidSequence(prev, prev.length, seq)
        assertEquals(next, replayed)
        assertEquals(endCursor, nextCursor)

        val backspaces = seq.count { it.second == HidKeys.BACKSPACE }
        assertTrue(
            "Expected surgical edits with far fewer backspaces than naive wipe (got $backspaces)",
            backspaces <= 6
        )
    }

    @Test
    fun voiceAutocorrectMultipleWords_replaysExactly() {
        val prev = "still when there is some auto correct on a large sentence like when a boys typing"
        val next = "still when there is some autocorrect on a large sentence like when voice typing and it"
        val (seq, nextCursor) = computeImeEditSequence(prev, prev.length, next, next.length)

        val (replayed, endCursor) = replayHidSequence(prev, prev.length, seq)
        assertEquals(next, replayed)
        assertEquals(endCursor, nextCursor)
        val backspaces = seq.count { it.second == HidKeys.BACKSPACE }
        assertTrue("Expected surgical edits (got $backspaces backspaces)", backspaces < 20)
    }

    @Test
    fun macOsCursorJump_usesOptionWordJumpsAndMatchesExactTarget() {
        val text = "when I click at any point in the middle of the sentence it navigates fast"
        val start = text.length
        val target = text.indexOf("point")
        val seq = mutableListOf<Pair<Int, Int>>()
        appendSmartMove(seq, text, start, target, HostOs.MACOS)

        val endCursor = replayCursorMove(text, start, seq, HostOs.MACOS)
        assertEquals(target, endCursor)
        assertTrue("Expected Option+Left word jumps to cut report count (got ${seq.size})", seq.size < 18)
        assertTrue(seq.any { it.first == ModifierKey.LEFT_ALT.bitMask && it.second == HidKeys.LEFT_ARROW })

        // Right jump back to end on macOS
        val rightSeq = mutableListOf<Pair<Int, Int>>()
        appendSmartMove(rightSeq, text, target, start, HostOs.MACOS)
        assertEquals(start, replayCursorMove(text, target, rightSeq, HostOs.MACOS))
        assertTrue(rightSeq.size < 18)
    }

    @Test
    fun windowsCursorJump_usesCtrlWordJumpsAndMatchesExactTarget() {
        val text = "when I click at any point in the middle of the sentence it navigates fast"
        val start = text.length
        val target = text.indexOf("middle")
        val leftSeq = mutableListOf<Pair<Int, Int>>()
        appendSmartMove(leftSeq, text, start, target, HostOs.WINDOWS)
        assertEquals(target, replayCursorMove(text, start, leftSeq, HostOs.WINDOWS))
        assertTrue(leftSeq.any { it.first == ModifierKey.LEFT_CTRL.bitMask && it.second == HidKeys.LEFT_ARROW })
        assertTrue(leftSeq.size < 15)

        val rightSeq = mutableListOf<Pair<Int, Int>>()
        appendSmartMove(rightSeq, text, target, start, HostOs.WINDOWS)
        assertEquals(start, replayCursorMove(text, target, rightSeq, HostOs.WINDOWS))
        assertTrue(rightSeq.any { it.first == ModifierKey.LEFT_CTRL.bitMask && it.second == HidKeys.RIGHT_ARROW })
        assertTrue(rightSeq.size < 15)
    }

    @Test
    fun punctuationAndUnknownOs_stayConservativeAndExact() {
        val text = "don't jump, over foo-bar! thanks everyone"
        val seq = mutableListOf<Pair<Int, Int>>()
        appendSmartMove(seq, text, text.length, 0, HostOs.MACOS)
        assertEquals(0, replayCursorMove(text, text.length, seq, HostOs.MACOS))

        val unknownSeq = mutableListOf<Pair<Int, Int>>()
        appendSmartMove(unknownSeq, text, text.length, 10, HostOs.UNKNOWN)
        assertTrue(unknownSeq.all { it.first == 0 && it.second == HidKeys.LEFT_ARROW })
        assertEquals(text.length - 10, unknownSeq.size)
    }

    private fun replayCursorMove(
        text: String,
        startCursor: Int,
        seq: List<Pair<Int, Int>>,
        hostOs: HostOs
    ): Int {
        var c = startCursor
        val len = text.length
        val isWordChar: (Char) -> Boolean = { it.isLetterOrDigit() }
        for ((mods, code) in seq) {
            when {
                mods == 0 && code == HidKeys.LEFT_ARROW -> c = (c - 1).coerceAtLeast(0)
                mods == 0 && code == HidKeys.RIGHT_ARROW -> c = (c + 1).coerceAtMost(len)
                code == HidKeys.LEFT_ARROW && (
                    (hostOs.isApple && mods == ModifierKey.LEFT_ALT.bitMask) ||
                        (!hostOs.isApple && mods == ModifierKey.LEFT_CTRL.bitMask)
                    ) -> {
                    while (c > 0 && !isWordChar(text[c - 1])) c--
                    while (c > 0 && isWordChar(text[c - 1])) c--
                }
                code == HidKeys.RIGHT_ARROW && hostOs.isApple && mods == ModifierKey.LEFT_ALT.bitMask -> {
                    while (c < len && !isWordChar(text[c])) c++
                    while (c < len && isWordChar(text[c])) c++
                }
                code == HidKeys.RIGHT_ARROW && hostOs == HostOs.WINDOWS && mods == ModifierKey.LEFT_CTRL.bitMask -> {
                    while (c < len && isWordChar(text[c])) c++
                    while (c < len && !isWordChar(text[c])) c++
                }
                else -> error("Unexpected key ($mods, $code)")
            }
        }
        return c
    }

    private fun replayHidSequence(
        start: String,
        startCursor: Int,
        seq: List<Pair<Int, Int>>
    ): Pair<String, Int> {
        val sb = StringBuilder(start)
        var cursor = startCursor
        val reverseMap = mutableMapOf<Pair<Int, Int>, Char>()
        for (ch in 32..126) {
            HidReportEncoder.charToHidKey(ch.toChar())?.let { reverseMap[it] = ch.toChar() }
        }
        for ((mods, code) in seq) {
            when {
                mods == 0 && code == HidKeys.LEFT_ARROW -> cursor = (cursor - 1).coerceAtLeast(0)
                mods == 0 && code == HidKeys.RIGHT_ARROW -> cursor = (cursor + 1).coerceAtMost(sb.length)
                mods == 0 && code == HidKeys.BACKSPACE -> {
                    if (cursor > 0) {
                        sb.deleteCharAt(cursor - 1)
                        cursor--
                    }
                }
                else -> {
                    val ch = reverseMap[mods to code]
                        ?: error("Unmapped HID key ($mods, $code)")
                    sb.insert(cursor, ch)
                    cursor++
                }
            }
        }
        return sb.toString() to cursor
    }
}
