package com.xaytag.app.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.UserManager
import android.util.SizeF
import android.widget.RemoteViews
import com.xaytag.app.App
import com.xaytag.app.AppActivity
import com.xaytag.app.R
import com.xaytag.app.core.next
import com.xaytag.app.ring.AlarmReceiver
import com.xaytag.app.ring.Engine
import com.xaytag.app.ui.clock
import com.xaytag.app.ui.dayName
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Uhrzeit und die nächsten Wecker. Die Uhr läuft in Android selbst weiter. */
class ClockWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.draw(context.applicationContext as App)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = Widgets.draw(context.applicationContext as App)
}

object Widgets {
    class Row(val at: LocalDateTime, val label: String, val color: String, val snoozed: Boolean)
    private var waiting: Job? = null

    /** Nach Änderungen. Kurz warten, damit viele auf einmal nur einmal zeichnen. */
    fun later(app: App) {
        waiting?.cancel()
        waiting = CoroutineScope(Dispatchers.Main).launch { delay(300); draw(app) }
    }

    fun rows(store: Store, now: LocalDateTime): List<Row> = store.data.alarms.flatMap { a ->
        listOfNotNull(store.snoozed[a.id]?.let { Row(local(it), a.label, a.color, true) }, a.next(now, store::free)?.let { Row(it, a.label, a.color, false) })
    }.sortedBy { it.at }

    fun draw(app: App) {
        if (!app.getSystemService(UserManager::class.java).isUserUnlocked) return
        val manager = AppWidgetManager.getInstance(app)
        val ids = manager.getAppWidgetIds(ComponentName(app, ClockWidget::class.java))
        if (ids.isEmpty()) return
        val now = LocalDateTime.now()
        val rows = rows(app.store, now)
        ids.forEach { id -> runCatching { manager.updateAppWidget(id, sized(manager, id) { view(app, rows, it, now.toLocalDate()) }) }.onFailure { android.util.Log.e("NFD", "Widget", it) } }
        // "Tomorrow" stimmt um Mitternacht nicht mehr. Schläft das Handy, erst beim Aufwachen.
        app.getSystemService(AlarmManager::class.java).set(
            AlarmManager.RTC, now.toLocalDate().plusDays(1).atStartOfDay().plusSeconds(2).ms(),
            PendingIntent.getBroadcast(app, 0, Intent(app, ClockWidget::class.java).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE).putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
    }

    private fun sized(manager: AppWidgetManager, id: Int, make: (SizeF) -> RemoteViews): RemoteViews {
        val o = manager.getAppWidgetOptions(id)
        fun n(key: String) = o.getInt(key).toFloat()
        val tall = SizeF(n(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), n(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)).takeIf { it.width > 0 && it.height > 0 } ?: SizeF(340f, 210f)
        if (Build.VERSION.SDK_INT < 31) return make(tall)
        @Suppress("DEPRECATION") val sizes = o.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).orEmpty().filter { it.width > 0 && it.height > 0 }.distinct().take(4)
        return if (sizes.isEmpty()) make(tall) else RemoteViews(sizes.associateWith(make))
    }

    private fun text(r: Row, today: LocalDate) = listOf(if (r.snoozed) "Snoozing" else dayName(r.at.toLocalDate(), today), r.label).filter { it.isNotBlank() }.joinToString(" · ")

    fun view(app: App, all: List<Row>, size: SizeF, today: LocalDate): RemoteViews {
        val wide = size.width >= 260
        val v = RemoteViews(app.packageName, if (wide) R.layout.widget_wide else R.layout.widget_narrow)
        val room = ((size.height - 20 - (if (wide) 58 else 70)) / 41).toInt().coerceIn(0, 8)
        val rows = all.take(room)
        v.removeAllViews(R.id.rows)
        rows.forEach { r ->
            val row = RemoteViews(app.packageName, if (rows.size == room) R.layout.widget_row_fill else R.layout.widget_row)
            val color = when (if (app.store.settings.accents) r.color else "") {
                "yellow" -> R.drawable.stroke_yellow; "orange" -> R.drawable.stroke_orange; "red" -> R.drawable.stroke_red; "green" -> R.drawable.stroke_green
                "teal" -> R.drawable.stroke_teal; "violet" -> R.drawable.stroke_violet; else -> R.drawable.stroke_grey
            }
            row.setInt(R.id.stroke, "setBackgroundResource", color)
            if (!wide) {
                // Schmal zählt jeder Millimeter für den Tag.
                val d = app.resources.displayMetrics.density
                row.setViewVisibility(R.id.stroke, android.view.View.GONE)
                row.setViewPadding(R.id.row, 0, (2 * d).toInt(), (6 * d).toInt(), (2 * d).toInt())
            }
            row.setTextViewText(R.id.time, clock(app, r.at.toLocalTime()))
            row.setTextViewText(R.id.name, text(r, today))
            v.addView(R.id.rows, row)
        }
        // Ganz niedrig ist nur Platz für eine Textzeile.
        if (rows.isEmpty()) v.addView(R.id.rows, RemoteViews(app.packageName, R.layout.widget_flat).apply { setTextViewText(R.id.name, all.firstOrNull()?.let { "${clock(app, it.at.toLocalTime())}  ${text(it, today)}" } ?: "No alarm set") })
        v.setOnClickPendingIntent(android.R.id.background, PendingIntent.getActivity(app, 0, Intent(app, AppActivity::class.java).setAction(Engine.OPEN_ALARMS), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        return v
    }
}
