package com.xaytag.app.ui

import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.xaytag.app.App
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.*
import com.xaytag.app.ring.Engine
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Calendar
import kotlinx.coroutines.launch

class Message(val text: String, val action: String = "Undo", val undo: (() -> Unit)? = null)

enum class Tab(val id: String, val label: String, val icon: Int) {
    ALARMS("alarms", "Alarms", R.drawable.alarm), TIMERS("timers", "Timers", R.drawable.timer), WATCH("stopwatch", "Stopwatch", R.drawable.stopwatch), WORLD("world", "World", R.drawable.world)
}

sealed interface Screen {
    class Edit(first: Alarm, val new: Boolean) : Screen { val first = first; var draft by mutableStateOf(first); var pick by mutableStateOf(new) }
    class NewTimer(digits: String = "", name: String = "") : Screen { var digits by mutableStateOf(digits); var name by mutableStateOf(name) }
    data object AddCity : Screen
    data object Settings : Screen
}

/** Was den Wecker stumm oder unsichtbar machen würde. */
enum class Trouble(val title: String, val text: String) {
    NOTIFY("Notifications are off", "Without them, alarms can't show up on the screen."),
    SCREEN("Full screen is not allowed", "The alarm rings, but the screen stays dark."),
    VOLUME("Alarm volume is at zero", "You would not hear anything."),
}

class ClockModel(application: Application) : AndroidViewModel(application) {
    val app = application as App
    val store = app.store
    var tab by mutableStateOf(Tab.entries.firstOrNull { it.id == store.settings.start } ?: Tab.ALARMS); private set
    var screen by mutableStateOf<Screen?>(null); private set
    var message by mutableStateOf<Message?>(null)
    var selected by mutableStateOf<Set<String>>(emptySet())
    var troubles by mutableStateOf<List<Trouble>>(emptyList()); private set

    fun show(t: Tab) { tab = t; selected = emptySet() }
    fun open(s: Screen) { screen = s; selected = emptySet() }
    fun back() {
        when (val s = screen) {
            null -> selected = emptySet()
            is Screen.Edit -> { screen = null; if (s.draft != s.first) message = Message("Changes discarded", "Continue") { screen = s } }
            is Screen.NewTimer -> { screen = null; if (s.digits.isNotEmpty() || s.name.isNotEmpty()) message = Message("Timer discarded", "Continue") { screen = s } }
            else -> screen = null
        }
    }

    fun check() {
        val center = app.getSystemService(NotificationManager::class.java)
        troubles = listOfNotNull(
            Trouble.NOTIFY.takeIf { !center.areNotificationsEnabled() || center.getNotificationChannel("ring")?.importance == NotificationManager.IMPORTANCE_NONE },
            Trouble.SCREEN.takeIf { Build.VERSION.SDK_INT >= 34 && !center.canUseFullScreenIntent() },
            Trouble.VOLUME.takeIf { app.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM) == 0 },
        )
    }

    /** Von Widget, Benachrichtigungen und anderen Apps. Ausgefüllt wird nur, gestellt nie von selbst. */
    fun follow(i: Intent) {
        if (i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        when (i.action) {
            Engine.OPEN_ALARMS, AlarmClock.ACTION_SHOW_ALARMS -> { screen = null; show(Tab.ALARMS) }
            Engine.OPEN_TIMERS, AlarmClock.ACTION_SHOW_TIMERS -> { screen = null; show(Tab.TIMERS) }
            Engine.OPEN_WATCH -> { screen = null; show(Tab.WATCH) }
            Door.SHOW -> {
                val what = i.data?.schemeSpecificPart.orEmpty(); screen = null
                if (what.startsWith("timer:")) show(Tab.TIMERS) else { show(Tab.ALARMS); store.alarm(what.substringAfter(':'))?.let { open(Screen.Edit(it, false)) } }
            }
            AlarmClock.ACTION_SET_TIMER -> {
                show(Tab.TIMERS)
                val s = i.getIntExtra(AlarmClock.EXTRA_LENGTH, 0).coerceIn(0, 99 * 3600)
                open(Screen.NewTimer(if (s > 0) "%d%02d%02d".format(s / 3600, s / 60 % 60, s % 60).trimStart('0') else "", i.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty().take(100)))
            }
            AlarmClock.ACTION_SET_ALARM -> {
                show(Tab.ALARMS)
                val h = i.getIntExtra(AlarmClock.EXTRA_HOUR, -1); val m = i.getIntExtra(AlarmClock.EXTRA_MINUTES, 0)
                val days = i.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS).orEmpty().mapNotNull { d -> mapOf(Calendar.MONDAY to 1, Calendar.TUESDAY to 2, Calendar.WEDNESDAY to 3, Calendar.THURSDAY to 4, Calendar.FRIDAY to 5, Calendar.SATURDAY to 6, Calendar.SUNDAY to 7)[d]?.let(DayOfWeek::of) }.toSet()
                val a = fresh().copy(days = days, label = i.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty().take(100))
                open(Screen.Edit(if (h in 0..23 && m in 0..59) a.copy(time = LocalTime.of(h, m)) else a, true).also { if (h in 0..23) it.pick = false })
            }
        }
    }

    // Wecker

    /** Nächstes Klingeln oben, Ausgeschaltetes unten, sonst nach Uhrzeit. */
    val alarms get() = store.data.alarms.sortedWith(compareBy({ it.time }, { it.id }))
    private fun fresh() = store.settings.let { Alarm(newId(), LocalTime.of(7, 0), sound = it.sound, rise = it.rise, snooze = it.snooze, task = it.task) }
    fun newAlarm() = open(Screen.Edit(fresh(), true))

    private fun undoable(text: String, work: () -> Unit) {
        val before = store.data
        work()
        selected = emptySet()
        // Nur die Listen zurück, Einstellungen bleiben.
        message = Message(text) { store.change { it.copy(alarms = before.alarms, timers = before.timers, watch = before.watch, cities = before.cities) } }
    }

    private fun rings(a: Alarm): String = a.next(LocalDateTime.now(), store::free)?.let { "Rings in ${until(it.ms() - System.currentTimeMillis())}" } ?: "Saved, but there is no day to ring"
    fun save(s: Screen.Edit) {
        // Beim Speichern ist er immer an, sonst wundert man sich am Morgen.
        val a = s.draft.copy(label = s.draft.label.trim(), on = true).ready(LocalDateTime.now())
        screen = null
        store.snooze(a.id, null)
        undoable(rings(a)) { store.put(listOf(a)) }
    }
    fun switch(list: List<Alarm>, on: Boolean) {
        val new = list.map { if (on) it.copy(on = true).ready(LocalDateTime.now()) else it.copy(on = false, skip = null) }
        if (!on) list.forEach { store.snooze(it.id, null) }
        undoable(if (!on) (if (new.size == 1) "Alarm off" else "${new.size} alarms off") else if (new.size == 1) rings(new[0]) else "${new.size} alarms on") { store.put(new) }
    }
    fun skip(list: List<Alarm>) {
        val now = LocalDateTime.now()
        val on = list.filter { it.on }
        if (on.isEmpty()) { selected = emptySet(); message = Message("These alarms are off"); return }
        undoable(if (on.size == 1) "Skipped once" else "${on.size} alarms skipped once") { store.put(on.map { it.skipNext(now, store::free) }) }
    }
    fun unskip(a: Alarm) = undoable("Rings again") { store.put(listOf(a.copy(skip = null))) }
    fun copy(list: List<Alarm>) = undoable("Copied") { store.put(list.map { it.copy(id = newId()) }) }
    fun deleteAlarms(ids: Set<String>) { screen = null; undoable(if (ids.size == 1) "Alarm deleted" else "${ids.size} alarms deleted") { store.change { d -> d.copy(alarms = d.alarms.filter { it.id !in ids }) } } }

    // Timer

    fun start(s: Screen.NewTimer) { start(digitsToMs(s.digits), s.name.trim()) }
    fun start(ms: Long, name: String = "") {
        if (ms < 1000) return
        screen = null
        store.time(Timer(newId(), name, ms).start(System.currentTimeMillis()))
    }
    fun toggle(t: Timer) = System.currentTimeMillis().let { now -> store.time(if (t.running) t.pause(now) else t.start(now)) }
    fun deleteTimers(ids: Set<String>) {
        app.ringer.rings.filter { it.timer && it.id in ids }.forEach(app.ringer::stop)
        undoable(if (ids.size == 1) "Timer deleted" else "${ids.size} timers deleted") { store.change { d -> d.copy(timers = d.timers.filter { it.id !in ids }) } }
    }

    // Stoppuhr

    fun watch(work: (Stopwatch) -> Stopwatch) = store.change { it.copy(watch = work(it.watch)) }
    fun resetWatch() = undoable("Stopwatch reset") { watch { Stopwatch() } }

    // Weltuhr

    /** Orte mit Land aus den Daten von Android, ohne Internet. */
    val places: List<City> by lazy {
        cities { z -> runCatching { android.icu.util.TimeZone.getRegion(z) }.getOrNull()?.takeIf { it.length == 2 && it[0].isLetter() && android.icu.util.TimeZone.getCanonicalID(z) == z }?.let { java.util.Locale("", it).getDisplayCountry(java.util.Locale.ENGLISH) }.orEmpty() }
    }
    val cities get() = store.data.cities.sortedWith(compareBy({ ZoneId.of(it).rules.getOffset(java.time.Instant.now()).totalSeconds }, ::cityName))
    fun addCity(c: City) {
        screen = null
        if (c.zone in store.data.cities) message = Message("${c.name} is already there") else undoable("${c.name} added") { store.change { it.copy(cities = it.cities + c.zone) } }
    }
    fun deleteCities(ids: Set<String>) = undoable(if (ids.size == 1) "Removed" else "${ids.size} cities removed") { store.change { d -> d.copy(cities = d.cities.filter { it !in ids }) } }

    fun connect(on: Boolean) {
        store.set { it.copy(calendar = on) }
        if (on) viewModelScope.launch { message = Message(if (app.engine.load()) "Connected to NFD Calendar" else "NFD Calendar does not answer. Open it once and try again.") }
    }
    fun restore(uri: Uri) { viewModelScope.launch { val before = store.data; message = runCatching { store.restore(uri) }.fold({ Message(it) { store.change { before } } }, { Message(it.message ?: "This file can't be read") }) } }
}
