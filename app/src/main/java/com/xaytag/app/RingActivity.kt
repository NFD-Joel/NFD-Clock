package com.xaytag.app

import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import com.xaytag.app.ui.RingScreen

/** Weckbildschirm über dem Sperrbildschirm. Schließt sich, sobald nichts mehr klingelt. */
class RingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val app = application as App
        setContent {
            // Zurück beendet den Wecker nicht, er klingelt weiter.
            BackHandler { moveTaskToBack(true) }
            val ring = app.ringer.rings.firstOrNull()
            LaunchedEffect(ring == null) { if (ring == null) finish() }
            if (ring != null) AppTheme { RingScreen(app, ring) }
        }
    }

    override fun onStart() { super.onStart(); (application as App).ringer.visible(true) }
    override fun onStop() { super.onStop(); (application as App).ringer.visible(false) }

    /** Im Halbschlaf an der Taste gedrückt soll er nicht leise werden. */
    override fun onKeyDown(code: Int, event: KeyEvent?): Boolean = code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN || super.onKeyDown(code, event)
}
