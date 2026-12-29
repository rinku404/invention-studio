package com.inventionstudio.canvas

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SPenButtonRecognizerTest {

    @Test
    fun singleTapEmitsToggleEraserAfterDoubleTapWindow() {
        val recognizer = SPenButtonRecognizer()

        assertNull(recognizer.onButtonDown(1_000L))
        assertNull(recognizer.onButtonUp(1_120L))
        // Still inside 220ms double-tap window (1120 + 219 = 1339)
        assertNull(recognizer.onTick(1_339L))
        // Exact deadline (1120 + 220 = 1340)
        assertEquals(SPenButtonAction.TOGGLE_ERASER, recognizer.onTick(1_340L))
        assertNull(recognizer.nextDeadlineMs())
    }

    @Test
    fun doubleTapWithin220msEmitsUndo() {
        val recognizer = SPenButtonRecognizer()

        assertNull(recognizer.onButtonDown(1_000L))
        assertNull(recognizer.onButtonUp(1_090L))
        // Second press within 220ms window (1090 + 180 = 1270)
        assertNull(recognizer.onButtonDown(1_270L))
        assertEquals(SPenButtonAction.UNDO, recognizer.onButtonUp(1_340L))
        assertNull(recognizer.nextDeadlineMs())
    }

    @Test
    fun doubleTapAtBoundary219msEmitsUndo() {
        val recognizer = SPenButtonRecognizer()

        assertNull(recognizer.onButtonDown(0L))
        assertNull(recognizer.onButtonUp(100L))
        assertNull(recognizer.onButtonDown(319L))
        assertEquals(SPenButtonAction.UNDO, recognizer.onButtonUp(360L))
    }

    @Test
    fun longPressAt400msTickEmitsToggleAiOverlayWithoutTrailingTap() {
        val recognizer = SPenButtonRecognizer()

        assertNull(recognizer.onButtonDown(2_000L))
        assertNull(recognizer.onTick(2_399L))
        assertEquals(SPenButtonAction.TOGGLE_AI_OVERLAY, recognizer.onTick(2_400L))
        // Releasing after long press fired must not emit an extra tap action.
        assertNull(recognizer.onButtonUp(2_750L))
        assertNull(recognizer.onTick(3_500L))
    }

    @Test
    fun longPressReleasedAt400msWithoutTickEmitsToggleAiOverlay() {
        val recognizer = SPenButtonRecognizer()

        assertNull(recognizer.onButtonDown(500L))
        assertEquals(SPenButtonAction.TOGGLE_AI_OVERLAY, recognizer.onButtonUp(900L))
        assertNull(recognizer.nextDeadlineMs())
    }

    @Test
    fun pressFor399msIsSingleTapNotLongPress() {
        val recognizer = SPenButtonRecognizer()

        assertNull(recognizer.onButtonDown(1_000L))
        assertNull(recognizer.onButtonUp(1_399L))
        assertEquals(SPenButtonAction.TOGGLE_ERASER, recognizer.onTick(1_619L))
    }

    @Test
    fun lateSecondDownWithoutTickCommitsFirstTapAndStartsNewCycle() {
        val recognizer = SPenButtonRecognizer()

        assertNull(recognizer.onButtonDown(1_000L))
        assertNull(recognizer.onButtonUp(1_080L))
        // 1300 - 1080 = 220ms >= doubleTapWindowMs, commits first tap immediately
        assertEquals(SPenButtonAction.TOGGLE_ERASER, recognizer.onButtonDown(1_300L))
        assertNull(recognizer.onButtonUp(1_350L))
        assertEquals(SPenButtonAction.TOGGLE_ERASER, recognizer.onTick(1_570L))
    }
}
