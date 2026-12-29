package com.inventionstudio.android

import android.os.Bundle
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.inventionstudio.compose.InventionStudioApp
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel

class MainActivity : ComponentActivity() {

    private val activityScope = MainScope()
    private lateinit var sPenBridge: SPenInputBridge
    private lateinit var apiKeyProvider: AndroidApiKeyProvider
    private lateinit var appUpdater: AndroidAppUpdater

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        enableImmersiveFullscreen()

        sPenBridge = SPenInputBridge(activityScope)
        apiKeyProvider = AndroidApiKeyProvider(applicationContext)
        appUpdater = AndroidAppUpdater(applicationContext)

        setContent {
            InventionStudioApp(
                storageRootPath = filesDir.absolutePath,
                apiKeyProvider = apiKeyProvider,
                defaultStylusOnly = true,
                externalSPenActions = sPenBridge.actions,
                appUpdater = appUpdater,
            )
        }
    }

    override fun onResume() {
        super.onResume()
        appUpdater.retryInstallIfPermitted()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableImmersiveFullscreen()
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (sPenBridge.isStylusEvent(ev)) {
            window.decorView.requestUnbufferedDispatch(ev)
        }
        sPenBridge.onMotionEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (sPenBridge.isStylusEvent(ev)) {
            window.decorView.requestUnbufferedDispatch(ev)
        }
        if (sPenBridge.onMotionEvent(ev)) {
            return true
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun onDestroy() {
        sPenBridge.release()
        activityScope.cancel()
        super.onDestroy()
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}
