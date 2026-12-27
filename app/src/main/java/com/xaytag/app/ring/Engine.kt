package com.xaytag.app.ring

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.edit
import com.xaytag.app.App
import com.xaytag.app.AppActivity
import com.xaytag.app.core.*
import com.xaytag.app.data.*
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** So lange klingelt etwas Verpasstes noch nach, zum Beispiel nach einem Neustart. Danach gibt es nur eine Nachricht. */
private const val LATE = 15 * 60_000L

/** Stellt Androids Wecker und entscheidet, was klingelt. Nur vom Hauptthread benutzen. */
class Engine(private val app: App, private val store: Store, private val ringer: Ringer) {
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val state = store.state

    private fun intent(action: String) = PendingIntent.getBroadcast(app, 0, Intent(app, AlarmReceiver::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Nächstes Klingeln, mit Schlummern. */
    fun next(now: Long = System.currentTimeMillis()): Pair<Alarm, Long>? =
        store.data.alarms.flatMap { a -> listOfNotNull(a.next(local(now), store::free)?.let { a to it.ms() }, store.snoozed[a.id]?.let { a to it }) }.minByOrNull { it.second }

    fun plan() {
        val now = System.currentTimeMillis()
        state.edit { putLong("offset", now - SystemClock.elapsedRealtime()); putInt("boot", boots()) }
        store.snoozed.keys.filter { store.alarm(it) == null }.forEach { store.snooze(it, null) }
        val ring = intent(RING)
        val at = next(now)?.second
        val exact = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()
        if (at == null) alarms.cancel(ring)
        else if (exact) alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, PendingIntent.getActivity(app, 0, Intent(app, AppActivity::class.java).setAction(OPEN_ALARMS), PendingIntent.FLAG_IMMUTABLE)), ring)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, ring)
        fun set(action: String, time: Long?) = if (time == null) alarms.cancel(intent(action)) else if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent(action)) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent(action))
        set(TIMER, store.data.timers.filter { it.running }.minOfOrNull { it.end!! })
        val evening = local(now).toLocalDate().atTime(store.settings.eveningAt).let { if (it.ms() > now) it else it.plusDays(1) }
        set(EVENING, evening.ms().takeIf { store.settings.calendar })
    }

    private fun boots() = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, 0)

    /** Lässt klingeln, was fällig ist, auch was ein ausgeschaltetes Handy gerade erst verpasst hat. */
    fun fire() {
        val now = System.currentTimeMillis()
        val last = state.getLong("last", now).coerceIn(now - 7 * DAY_MS, now)
        val rings = ArrayList<Ring>()
        val off = ArrayList<String>()
        for (a in store.data.alarms) {
            val t = a.due(local(last), local(now), store::free)?.ms()?.takeIf { it > a.modified } ?: continue
            if (!a.repeats) off += a.id
            state.edit { remove("tries:${a.id}") }
            if (now - t <= LATE) rings += Ring(a.id, false, t) else Notices.missed(app, a.label.ifBlank { "Alarm" }, t, a.id)
        }
        store.snoozed.filterValues { it <= now }.forEach { (id, t) ->
            if (store.alarm(id) != null) { if (now - t <= LATE) rings += Ring(id, false, t) else Notices.missed(app, store.alarm(id)!!.label.ifBlank { "Alarm" }, t, id) }
            store.snooze(id, null)
        }
        val over = store.data.timers.filter { it.running && it.end!! <= now }
        over.forEach { t -> if (now - t.end!! <= LATE) rings += Ring(t.id, true, t.end) else Notices.missed(app, "Timer: " + t.name.ifBlank { lengthText(t.total) }, t.end, t.id) }
        // Mitten im Klingeln beendet oder neu gestartet
        state.all.filterKeys { it.startsWith("ringing:") }.forEach { (k, v) ->
            val id = k.substringAfter(':')
            if (ringer.rings.none { it.id == id } && rings.none { it.id == id }) {
                state.edit { remove(k) }
                val timer = store.timer(id)
                if ((v as? Long ?: 0) > now - LATE && (timer != null || store.alarm(id) != null)) rings += Ring(id, timer != null, v as Long)
            }
        }
        state.edit { putLong("last", now) }
        if (off.isNotEmpty() || over.isNotEmpty() || store.data.alarms.any { it.skip != null && it.skip.atTime(it.time).ms() <= now }) store.change { d ->
            d.copy(
                alarms = d.alarms.map { a -> if (a.id in off) a.copy(on = false) else if (a.skip != null && a.skip.atTime(a.time).ms() <= now) a.copy(skip = null) else a },
                timers = d.timers.map { t -> if (over.any { it.id == t.id }) (if (now - t.end!! <= LATE) t.copy(rung = true) else t.reset()) else t },
            )
        }
        if (rings.isNotEmpty()) ringer.add(rings)
        plan()
        if (store.settings.calendar && store.settings.evening && local(now).toLocalTime() >= store.settings.eveningAt && state.getString("evening", null) != "${local(now).toLocalDate()}") scope.launch { evening() }
    }

    /** Die Uhr wurde umgestellt: Timer laufen richtig weiter, und nichts klingelt nachträglich. */
    fun clockChanged() {
        val now = System.currentTimeMillis()
        val moved = now - SystemClock.elapsedRealtime() - state.getLong("offset", now - SystemClock.elapsedRealtime())
        if (abs(moved) > 500 && state.getInt("boot", -1) == boots()) {
            store.snoozed.toMap().forEach { (id, t) -> store.snooze(id, t + moved) }
            state.edit { putLong("offset", now - SystemClock.elapsedRealtime()) }
            store.change { d -> d.copy(timers = d.timers.map { if (it.running) it.shift(moved) else it }, watch = d.watch.shift(moved)) }
        }
        state.edit { putLong("last", state.getLong("last", now).coerceIn(now - 120_000, now)) }
        fire()
        Notices.running(app)
        Widgets.later(app)
    }

    fun refresh() { if (store.settings.calendar) scope.launch { load() } }
    /** Ist der Kalender gerade nicht zu erreichen, etwa vor dem Entsperren, gilt weiter, was zuletzt gelesen wurde. */
    suspend fun load(): Boolean {
        if (!Days.allowed(app)) { store.keepDays(null); return false }
        val new = withTimeoutOrNull(5000) { Days.read(app) } ?: return false
        store.keepDays(new)
        return true
    }

    /** Am Abend: Gibt es morgen einen frühen Termin ohne Wecker davor? */
    suspend fun evening() {
        val now = LocalDateTime.now()
        val s = store.settings
        state.edit { putString("evening", "${now.toLocalDate()}") }
        if (!s.calendar) return
        load()
        val day = now.toLocalDate().plusDays(1)
        val info = store.days?.get(day)
        val first = info?.first?.takeIf { s.evening }?.let { early(day.atTime(it), s.early, ringsOn(day)) }
        if (first != null) Notices.evening(app, first, suggested(first)) else Notices.eveningGone(app)
        plan()
    }
    private fun ringsOn(day: LocalDate) = store.data.alarms.mapNotNull { a -> a.next(day.atStartOfDay().minusNanos(1), store::free)?.takeIf { it.toLocalDate() == day } }
    fun suggested(first: LocalDateTime): LocalTime = first.minusMinutes(store.settings.lead.toLong()).let { if (it.toLocalDate() < first.toLocalDate()) LocalTime.MIDNIGHT else it.toLocalTime() }

    fun setFor(at: LocalDateTime) {
        val s = store.settings
        if (store.data.alarms.none { it.on && !it.repeats && it.date == at.toLocalDate() && it.time == at.toLocalTime() }) store.put(listOf(Alarm(newId(), at.toLocalTime(), date = at.toLocalDate(), label = "Early start", sound = s.sound, rise = s.rise, snooze = s.snooze, task = s.task)))
        Notices.eveningGone(app)
    }

    companion object {
        const val RING = "com.xaytag.app.RING"
        const val TIMER = "com.xaytag.app.TIMER"
        const val EVENING = "com.xaytag.app.EVENING"
        const val SNOOZE = "com.xaytag.app.SNOOZE"
        const val STOP = "com.xaytag.app.STOP"
        const val WAKE_AT = "com.xaytag.app.WAKE_AT"
        const val END_SNOOZE = "com.xaytag.app.END_SNOOZE"
        const val PAUSE = "com.xaytag.app.PAUSE"
        const val MORE = "com.xaytag.app.MORE"
        const val RESET = "com.xaytag.app.RESET"
        const val WATCH = "com.xaytag.app.WATCH"
        const val OPEN_ALARMS = "com.xaytag.app.ALARMS"
        const val OPEN_TIMERS = "com.xaytag.app.TIMERS"
        const val OPEN_WATCH = "com.xaytag.app.STOPWATCH"

        /** Für die Knöpfe in Benachrichtigungen. Das Ziel steht in der Adresse, damit jeder Knopf seinen eigenen Auftrag hat. */
        fun action(c: Context, action: String, id: String): PendingIntent = PendingIntent.getBroadcast(
            c, 0, Intent(c, AlarmReceiver::class.java).setAction(action).setData(Uri.fromParts("clock", id, null)), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/** Von Androids Wecker, nach einem Neustart (auch vor dem Entsperren), nach Updates, bei Uhr- und Zonenwechsel und von den Knöpfen in Benachrichtigungen. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as App
        val id = intent.data?.schemeSpecificPart.orEmpty()
        val now = System.currentTimeMillis()
        // Gleich hier, denn nur jetzt erlaubt Android den Start des Klingeldienstes.
        when (intent.action) {
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> app.engine.clockChanged()
            Engine.SNOOZE -> app.ringer.rings.firstOrNull { it.id == id }?.let(app.ringer::snooze)
            Engine.STOP -> app.ringer.rings.firstOrNull { it.id == id }?.let(app.ringer::stop)
            Engine.END_SNOOZE -> app.store.snooze(id, null)
            Engine.WAKE_AT -> runCatching { LocalDateTime.parse(id) }.getOrNull()?.let(app.engine::setFor)
            Engine.PAUSE -> app.store.timer(id)?.let { app.store.time(if (it.running) it.pause(now) else it.start(now)) }
            Engine.MORE -> app.store.timer(id)?.let { app.store.time(it.more(now)) }
            Engine.RESET -> app.store.timer(id)?.let { app.store.time(it.reset()) }
            Engine.WATCH -> app.store.change { it.copy(watch = if (id == "reset") Stopwatch() else if (id == "lap") it.watch.lap(now) else it.watch.toggle(now)) }
            else -> app.engine.fire()
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                withTimeoutOrNull(9000) {
                    if (intent.action == Engine.EVENING) app.engine.evening()
                    if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) { Notices.running(app); Widgets.draw(app); if (app.store.settings.calendar) app.engine.load() }
                    app.store.flush()
                }
            } finally { pending.finish() }
        }
    }
}

/** NFD Calendar sagt nur Bescheid, dass sich etwas geändert hat. Gelesen wird dann über die erlaubte Schnittstelle. */
class CalendarReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as App
        if (!app.store.settings.calendar) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main).launch { try { app.engine.load() } finally { pending.finish() } }
    }
}
