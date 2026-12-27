package com.xaytag.app.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import com.xaytag.app.App
import com.xaytag.app.AppActivity
import com.xaytag.app.R
import com.xaytag.app.RingActivity
import com.xaytag.app.core.*
import com.xaytag.app.ring.Engine
import com.xaytag.app.ring.Ring
import com.xaytag.app.ui.clock
import java.time.LocalDateTime
import java.time.LocalTime

/** Alle Benachrichtigungen. */
object Notices {
    const val RING = 1
    private const val MISSED = 2
    private const val EVENING = 3
    private const val TIMER = 4
    private const val WATCH = 5
    private const val SNOOZE = 6
    private const val IMMUTABLE = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    private fun center(c: Context) = c.getSystemService(NotificationManager::class.java)

    fun channels(c: Context) = center(c).createNotificationChannels(listOf(
        // Ton und Vibration macht der Klingeldienst selbst.
        NotificationChannel("ring", "Alarms and finished timers", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(false); setBypassDnd(true); lockscreenVisibility = Notification.VISIBILITY_PUBLIC },
        // Solange der Weckbildschirm offen ist, soll keine Meldung ihn verdecken.
        NotificationChannel("shown", "Alarm screen is open", NotificationManager.IMPORTANCE_LOW),
        NotificationChannel("running", "Running timers and stopwatch", NotificationManager.IMPORTANCE_LOW),
        NotificationChannel("missed", "Missed alarms", NotificationManager.IMPORTANCE_DEFAULT),
        NotificationChannel("evening", "Early start tomorrow", NotificationManager.IMPORTANCE_DEFAULT),
    ))

    private fun open(c: Context, action: String) = PendingIntent.getActivity(c, 0, Intent(c, AppActivity::class.java).setAction(action), IMMUTABLE)
    private fun make(c: Context, channel: String, icon: Int, title: String, text: String, open: String) = Notification.Builder(c, channel).setSmallIcon(icon).setContentTitle(title).setContentText(text).setContentIntent(open(c, open))
    private fun Notification.Builder.button(c: Context, text: String, action: String, id: String) = addAction(Notification.Action.Builder(Icon.createWithResource(c, R.drawable.bell), text, Engine.action(c, action, id)).build())
    private fun post(c: Context, tag: String?, id: Int, n: Notification) { runCatching { center(c).notify(tag, id, n) }.onFailure { android.util.Log.w("NFD", "Meldung", it) } }

    fun ringing(app: App, r: Ring?): Notification {
        if (r == null) return make(app, "shown", R.drawable.bell, "NFD Clock", "", Engine.OPEN_ALARMS).build()
        val show = PendingIntent.getActivity(app, 0, Intent(app, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), IMMUTABLE)
        val a = app.store.alarm(r.id).takeIf { !r.timer }
        val t = app.store.timer(r.id).takeIf { r.timer }
        val b = Notification.Builder(app, if (app.ringer.visible) "shown" else "ring").setSmallIcon(if (r.timer) R.drawable.timer else R.drawable.alarm).setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true).setContentIntent(show).apply { if (!app.ringer.seen) setFullScreenIntent(show, true) }.setShowWhen(false).setContentTitle(a?.label?.ifBlank { "Alarm" } ?: t?.name?.ifBlank { null } ?: "Time's up")
            .setContentText(if (r.timer) "${lengthText(t?.total ?: 0)} timer" else clock(app, local(r.at).toLocalTime()))
        if (r.timer) b.button(app, "+1 min", Engine.MORE, r.id).button(app, "Stop", Engine.STOP, r.id)
        else {
            if ((a?.snooze ?: 0) > 0) b.button(app, "Snooze", Engine.SNOOZE, r.id)
            // Mit Aufgabe geht er nur im Weckbildschirm aus.
            if (a?.task == null || a.task == Task.NONE) b.button(app, "Stop", Engine.STOP, r.id)
        }
        return b.build()
    }
    fun ring(app: App, r: Ring) = post(app, null, RING, ringing(app, r))

    fun missed(c: Context, title: String, at: Long, id: String) =
        post(c, id, MISSED, make(c, "missed", R.drawable.alarm, title, "Missed at ${clock(c, local(at).toLocalTime())}", Engine.OPEN_ALARMS).setAutoCancel(true).setShowWhen(true).setWhen(at).build())

    fun evening(c: Context, first: LocalDateTime, wake: LocalTime) = post(
        c, null, EVENING, make(c, "evening", R.drawable.alarm, "Early start tomorrow", "Your first event is at ${clock(c, first.toLocalTime())}, and no alarm is set.", Engine.OPEN_ALARMS).setAutoCancel(true)
            .button(c, "Set alarm for ${clock(c, wake)}", Engine.WAKE_AT, "${first.toLocalDate().atTime(wake)}").build(),
    )
    fun eveningGone(c: Context) = center(c).cancel(EVENING)

    /** Laufende Timer, Stoppuhr und Schlummern. Android zählt selbst weiter, die App muss dafür nicht laufen. */
    fun running(app: App) {
        val d = app.store.data
        val now = System.currentTimeMillis()
        val shown = center(app).activeNotifications
        val timers = d.timers.filter { it.running && it.end!! > now }
        shown.filter { it.id == TIMER && timers.none { t -> t.id == it.tag } || it.id == SNOOZE && it.tag !in app.store.snoozed }.forEach { center(app).cancel(it.tag, it.id) }
        timers.forEach { t ->
            post(app, t.id, TIMER, make(app, "running", R.drawable.timer, t.name.ifBlank { "${lengthText(t.total)} timer" }, "Rings at ${clock(app, local(t.end!!).toLocalTime())}", Engine.OPEN_TIMERS)
                .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(true).setWhen(t.end).setUsesChronometer(true).setChronometerCountDown(true)
                .button(app, "Pause", Engine.PAUSE, t.id).button(app, "+1 min", Engine.MORE, t.id).button(app, "Cancel", Engine.RESET, t.id).build())
        }
        val w = d.watch
        if (!w.running) center(app).cancel(WATCH)
        else post(app, null, WATCH, make(app, "running", R.drawable.stopwatch, "Stopwatch", if (w.laps.isEmpty()) "Running" else "Lap ${w.laps.size + 1}", Engine.OPEN_WATCH).setOngoing(true).setOnlyAlertOnce(true)
            .setShowWhen(true).setWhen(now - w.time(now)).setUsesChronometer(true).button(app, "Pause", Engine.WATCH, "pause").button(app, "Lap", Engine.WATCH, "lap").build())
        app.store.snoozed.forEach { (id, t) ->
            post(app, id, SNOOZE, make(app, "running", R.drawable.alarm, app.store.alarm(id)?.label?.ifBlank { null } ?: "Alarm", "Snoozing until ${clock(app, local(t).toLocalTime())}", Engine.OPEN_ALARMS)
                .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false).button(app, "Turn off", Engine.END_SNOOZE, id).build())
        }
    }
}
