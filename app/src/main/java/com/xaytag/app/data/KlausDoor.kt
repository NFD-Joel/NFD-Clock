package com.xaytag.app.data

import android.content.Intent
import android.provider.AlarmClock
import com.xaytag.app.core.*
import com.xaytag.app.ui.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Locale

/** Wecker aus dem Auftrag einer anderen App, oder null ohne Uhrzeit. */
fun alarmFrom(i: Intent, s: Settings): Alarm? {
    val h = i.getIntExtra(AlarmClock.EXTRA_HOUR, -1); val m = i.getIntExtra(AlarmClock.EXTRA_MINUTES, 0); if (h !in 0..23 || m !in 0..59) return null
    val days = i.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS).orEmpty().mapNotNull { d -> if (d == Calendar.SUNDAY) DayOfWeek.SUNDAY else if (d in 2..7) DayOfWeek.of(d - 1) else null }.toSet()
    val date = i.getLongExtra("com.xaytag.DATE", -1).takeIf { it in 0..100_000 }?.let(LocalDate::ofEpochDay)
    return Alarm(newId(), LocalTime.of(h, m), days, if (days.isEmpty()) date else null, i.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty().trim().take(100), sound = s.sound, rise = s.rise, snooze = s.snooze, task = s.task)
}

class KlausDoor : Door() {
    override suspend fun add(i: Intent): Done? {
        val store = app.store; val now = LocalDateTime.now()
        if (i.action == AlarmClock.ACTION_SET_TIMER) {
            val s = i.getIntExtra(AlarmClock.EXTRA_LENGTH, 0); if (s !in 1..99 * 3600) return null
            val t = Timer(newId(), i.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty().trim().take(100), s * 1000L).start(System.currentTimeMillis())
            store.time(t); store.flush()
            return Done("timer:${t.id}", "Timer ${lengthText(t.total)}", (if (t.name.isEmpty()) "" else t.name + ". ") + "Rings at ${clock(app, local(t.end!!).toLocalTime())}", "timer:${t.id}")
        }
        if (i.action != AlarmClock.ACTION_SET_ALARM) return null
        val a = (alarmFrom(i, store.settings) ?: return null).ready(now)
        store.put(listOf(a)); store.flush(); store.backup()
        val next = a.next(now, store::free)
        val day = if (a.repeats) "every " + (if (a.days.size == 7) "day" else a.days.sorted().joinToString { it.name.take(3).lowercase().replaceFirstChar(Char::uppercase) }) else when (val d = a.date!!) { now.toLocalDate() -> "today"; now.toLocalDate().plusDays(1) -> "tomorrow"; else -> d.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)) }
        return Done("alarm:${a.id}", "Alarm ${clock(app, a.time)}, $day", listOfNotNull(a.label.ifEmpty { null }, next?.let { "Rings in ${until(it.ms() - System.currentTimeMillis())}" }).joinToString(". "), "alarm:${a.id}")
    }
    override suspend fun undo(what: String) {
        val id = what.substringAfter(':')
        app.ringer.rings.filter { it.id == id }.forEach(app.ringer::stop)
        if (what.startsWith("timer:")) app.store.change { d -> d.copy(timers = d.timers.filter { it.id != id }) }
        else { app.store.snooze(id, null); app.store.change { d -> d.copy(alarms = d.alarms.filter { it.id != id }) } }
        app.store.flush()
    }
}
