package com.inventionstudio.canvas

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Semantic actions emitted by the passive EMR S-Pen side-button recognizer.
 */
enum class SPenButtonAction {
    TOGGLE_ERASER,
    UNDO,
    TOGGLE_AI_OVERLAY,
}

/**
 * Deterministic finite state machine for passive EMR S-Pen side-button input
 * (works uniformly across hover and touch `BUTTON_STYLUS_PRIMARY` transitions).
 *
 * Gesture timings:
 * - Single tap (< [longPressThresholdMs], no second tap within [doubleTapWindowMs]) -> [SPenButtonAction.TOGGLE_ERASER]
 * - Double tap (second press within [doubleTapWindowMs] of first release) -> [SPenButtonAction.UNDO]
 * - Long press (>= [longPressThresholdMs] held) -> [SPenButtonAction.TOGGLE_AI_OVERLAY]
 */
class SPenButtonRecognizer(
    val longPressThresholdMs: Long = DEFAULT_LONG_PRESS_THRESHOLD_MS,
    val doubleTapWindowMs: Long = DEFAULT_DOUBLE_TAP_WINDOW_MS,
) {
    private enum class State {
        IDLE,
        FIRST_DOWN,
        LONG_PRESS_FIRED,
        WAIT_SECOND_TAP,
        SECOND_DOWN,
    }

    private var state: State = State.IDLE
    private var anchorTimeMs: Long = 0L

    fun onButtonDown(nowMs: Long): SPenButtonAction? {
        return when (state) {
            State.IDLE, State.LONG_PRESS_FIRED -> {
                state = State.FIRST_DOWN
                anchorTimeMs = nowMs
                null
            }

            State.FIRST_DOWN -> {
                // Ignore duplicate down events while button is already pressed.
                null
            }

            State.WAIT_SECOND_TAP -> {
                if (nowMs - anchorTimeMs >= doubleTapWindowMs) {
                    // Previous single-tap window elapsed before this down; emit pending single tap and start fresh.
                    state = State.FIRST_DOWN
                    anchorTimeMs = nowMs
                    SPenButtonAction.TOGGLE_ERASER
                } else {
                    state = State.SECOND_DOWN
                    anchorTimeMs = nowMs
                    null
                }
            }

            State.SECOND_DOWN -> {
                null
            }
        }
    }

    fun onButtonUp(nowMs: Long): SPenButtonAction? {
        return when (state) {
            State.IDLE -> null

            State.FIRST_DOWN -> {
                if (nowMs - anchorTimeMs >= longPressThresholdMs) {
                    state = State.IDLE
                    SPenButtonAction.TOGGLE_AI_OVERLAY
                } else {
                    state = State.WAIT_SECOND_TAP
                    anchorTimeMs = nowMs
                    null
                }
            }

            State.LONG_PRESS_FIRED -> {
                state = State.IDLE
                null
            }

            State.WAIT_SECOND_TAP -> {
                // Stray up while waiting for second tap; leave state untouched.
                null
            }

            State.SECOND_DOWN -> {
                state = State.IDLE
                if (nowMs - anchorTimeMs >= longPressThresholdMs) {
                    SPenButtonAction.TOGGLE_AI_OVERLAY
                } else {
                    SPenButtonAction.UNDO
                }
            }
        }
    }

    fun onTick(nowMs: Long): SPenButtonAction? {
        return when (state) {
            State.FIRST_DOWN -> {
                if (nowMs - anchorTimeMs >= longPressThresholdMs) {
                    state = State.LONG_PRESS_FIRED
                    SPenButtonAction.TOGGLE_AI_OVERLAY
                } else {
                    null
                }
            }

            State.WAIT_SECOND_TAP -> {
                if (nowMs - anchorTimeMs >= doubleTapWindowMs) {
                    state = State.IDLE
                    SPenButtonAction.TOGGLE_ERASER
                } else {
                    null
                }
            }

            State.SECOND_DOWN -> {
                if (nowMs - anchorTimeMs >= longPressThresholdMs) {
                    state = State.LONG_PRESS_FIRED
                    SPenButtonAction.TOGGLE_AI_OVERLAY
                } else {
                    null
                }
            }

            State.IDLE, State.LONG_PRESS_FIRED -> null
        }
    }

    /**
     * Returns the next virtual timestamp at which [onTick] will trigger a timeout transition,
     * or `null` if no timer is currently armed.
     */
    fun nextDeadlineMs(): Long? = when (state) {
        State.FIRST_DOWN, State.SECOND_DOWN -> anchorTimeMs + longPressThresholdMs
        State.WAIT_SECOND_TAP -> anchorTimeMs + doubleTapWindowMs
        State.IDLE, State.LONG_PRESS_FIRED -> null
    }

    fun reset() {
        state = State.IDLE
        anchorTimeMs = 0L
    }

    companion object {
        const val DEFAULT_LONG_PRESS_THRESHOLD_MS: Long = 400L
        const val DEFAULT_DOUBLE_TAP_WINDOW_MS: Long = 220L
    }
}

/**
 * Optional Coroutine timer helper that schedules exact deadline ticks for [SPenButtonRecognizer]
 * without busy polling.
 */
class SPenButtonTimerDriver(
    val recognizer: SPenButtonRecognizer,
    private val scope: CoroutineScope,
    private val nowMsProvider: () -> Long,
    private val onAction: (SPenButtonAction) -> Unit,
) {
    private var timerJob: Job? = null

    fun onButtonDown(nowMs: Long = nowMsProvider()) {
        recognizer.onButtonDown(nowMs)?.let(onAction)
        reschedule(nowMs)
    }

    fun onButtonUp(nowMs: Long = nowMsProvider()) {
        recognizer.onButtonUp(nowMs)?.let(onAction)
        reschedule(nowMs)
    }

    fun cancel() {
        timerJob?.cancel()
        timerJob = null
        recognizer.reset()
    }

    private fun reschedule(nowMs: Long) {
        timerJob?.cancel()
        val deadline = recognizer.nextDeadlineMs() ?: return
        val waitMs = (deadline - nowMs).coerceAtLeast(0L)
        timerJob = scope.launch {
            delay(waitMs)
            val tickTime = maxOf(nowMsProvider(), deadline)
            recognizer.onTick(tickTime)?.let(onAction)
        }
    }
}
