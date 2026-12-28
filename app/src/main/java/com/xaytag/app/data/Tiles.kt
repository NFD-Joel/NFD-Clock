package com.xaytag.app.data

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.provider.AlarmClock
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.xaytag.app.AppActivity
import com.xaytag.app.R
import com.xaytag.app.ring.Engine

/** Eine Kachel in Androids Schnelleinstellungen. Sie öffnet nur die App an der richtigen Stelle, ist das Handy gesperrt, erst nach dem Entsperren. */
abstract class AppTile(private val action: String) : TileService() {
    override fun onStartListening() { qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() } }
    @Suppress("DEPRECATION") @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() = unlockAndRun {
        val i = Intent(this, AppActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE)) else startActivityAndCollapse(i)
    }
}
class TimerTile : AppTile(AlarmClock.ACTION_SET_TIMER)
class AlarmTile : AppTile(AlarmClock.ACTION_SET_ALARM)
class WatchTile : AppTile(Engine.OPEN_WATCH)

/** Für die Einstellungen. Namen und Icons stehen genauso im Manifest. */
class TileInfo(val type: Class<out AppTile>, val name: String, val text: String, val icon: Int)
val TILES = listOf(
    TileInfo(TimerTile::class.java, "New timer", "Type a time and start", R.drawable.timer),
    TileInfo(AlarmTile::class.java, "New alarm", "Pick a time", R.drawable.alarm),
    TileInfo(WatchTile::class.java, "Stopwatch", "Opens the stopwatch", R.drawable.stopwatch),
)
