package com.xaytag.app.ring

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.xaytag.app.App
import com.xaytag.app.data.Notices

/** Hält die App am Leben, solange es klingelt, und zeigt die Meldung mit dem Weckbildschirm. */
class RingService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as App
        val r = app.ringer.rings.firstOrNull()
        // Android verlangt nach dem Start immer erst die Meldung, auch wenn inzwischen Ruhe ist.
        runCatching {
            ServiceCompat.startForeground(this, Notices.RING, Notices.ringing(app, r), if (android.os.Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED else 0)
        }.onFailure { android.util.Log.e("NFD", "Vordergrund", it) }
        up = r != null
        if (r == null) { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf(startId) }
        return START_STICKY
    }

    override fun onDestroy() { up = false; super.onDestroy() }

    companion object { var up = false; private set }
}
