package com.inventionstudio.android

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import com.inventionstudio.canvas.SPenButtonAction
import com.inventionstudio.canvas.SPenButtonRecognizer
import com.inventionstudio.canvas.SPenButtonTimerDriver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Bridges Android passive Wacom EMR S-Pen hover & touch `MotionEvent` side-button transitions
 * (`BUTTON_STYLUS_PRIMARY`) into [SPenButtonAction] events for Compose.
 */
class SPenInputBridge(scope: CoroutineScope) {

    private val _actions = MutableSharedFlow<SPenButtonAction>(extraBufferCapacity = 16)
    val actions: SharedFlow<SPenButtonAction> = _actions.asSharedFlow()

    private val driver = SPenButtonTimerDriver(
        recognizer = SPenButtonRecognizer(),
        scope = scope,
        nowMsProvider = { SystemClock.uptimeMillis() },
        onAction = { action -> _actions.tryEmit(action) },
    )

    private var wasStylusButtonDown = false

    fun onMotionEvent(event: MotionEvent): Boolean {
        if (!isStylusEvent(event)) return false

        val action = event.actionMasked
        val hasPrimaryButtonBit = (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
        val explicitPress = action == MotionEvent.ACTION_BUTTON_PRESS &&
            event.actionButton == MotionEvent.BUTTON_STYLUS_PRIMARY
        val explicitRelease = action == MotionEvent.ACTION_BUTTON_RELEASE &&
            event.actionButton == MotionEvent.BUTTON_STYLUS_PRIMARY

        val isButtonDownNow = when {
            explicitPress -> true
            explicitRelease -> false
            else -> hasPrimaryButtonBit
        }

        if (isButtonDownNow && !wasStylusButtonDown) {
            wasStylusButtonDown = true
            driver.onButtonDown(event.eventTime)
        } else if (!isButtonDownNow && wasStylusButtonDown) {
            wasStylusButtonDown = false
            driver.onButtonUp(event.eventTime)
        }

        if (action == MotionEvent.ACTION_CANCEL && wasStylusButtonDown) {
            wasStylusButtonDown = false
            driver.onButtonUp(event.eventTime)
        }

        return explicitPress || explicitRelease
    }

    fun isStylusEvent(event: MotionEvent): Boolean {
        if (event.isFromSource(InputDevice.SOURCE_STYLUS)) return true
        for (i in 0 until event.pointerCount) {
            val tool = event.getToolType(i)
            if (tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER) {
                return true
            }
        }
        return false
    }

    fun release() {
        wasStylusButtonDown = false
        driver.cancel()
    }
}
