package com.xaytag.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.xaytag.app.ui.ClockModel
import com.xaytag.app.ui.Root

/** Im Manifest starten die Icons über activity-alias. Der erste heißt .MainActivity und darf nie umbenannt werden. */
class AppActivity : ComponentActivity() {
    private val model: ClockModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Sonst legt Android einen weißen Streifen hinter die drei Knöpfe.
        window.isNavigationBarContrastEnforced = false
        if (savedInstanceState == null) model.follow(intent)
        setContent { AppTheme { Root(model) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        model.follow(intent)
    }

    override fun onStart() {
        super.onStart()
        model.check()
        // Klingelt es schon, zeigt Android den Weckbildschirm nicht von selbst über der offenen App.
        if (model.app.ringer.rings.isNotEmpty()) startActivity(Intent(this, RingActivity::class.java))
    }
}
