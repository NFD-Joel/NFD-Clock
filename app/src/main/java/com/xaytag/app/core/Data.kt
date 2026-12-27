package com.xaytag.app.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

data class Settings(
    val accents: Boolean = true,
    val start: String = "alarms",
    /** Vorgaben für neue Wecker. */
    val sound: String = "morning",
    val rise: Int = 60,
    val snooze: Int = 10,
    val task: Task = Task.NONE,
    /** Nach so vielen Minuten hört er von selbst auf. */
    val quietAfter: Int = 10,
    val timerSound: String = "bell",
    val country: String = "",
    val calendar: Boolean = false,
    val evening: Boolean = true,
    val eveningAt: LocalTime = LocalTime.of(20, 0),
    /** Als früh gilt ein Termin vor dieser Zeit. */
    val early: LocalTime = LocalTime.of(9, 0),
    /** So viele Minuten vor dem Termin klingelt der vorgeschlagene Wecker. */
    val lead: Int = 60,
    val sundayFirst: Boolean = false,
)

data class Data(
    val alarms: List<Alarm> = emptyList(), val timers: List<Timer> = emptyList(), val watch: Stopwatch = Stopwatch(),
    val cities: List<String> = emptyList(), val settings: Settings = Settings(),
)

private fun Alarm.map() = linkedMapOf<String, Any?>(
    "id" to id, "time" to "$time", "days" to days.sorted().map { it.name.take(3).lowercase() }, "date" to date?.toString(), "label" to label, "color" to color, "on" to on, "sound" to sound,
    "vibrate" to vibrate, "rise" to rise, "snooze" to snooze, "task" to task.name.lowercase(), "skipFree" to skipFree, "skip" to skip?.toString(), "modified" to modified,
)

fun Settings.map() = linkedMapOf<String, Any?>(
    "accents" to accents, "start" to start, "sound" to sound, "rise" to rise, "snooze" to snooze, "task" to task.name.lowercase(), "quietAfter" to quietAfter, "timerSound" to timerSound, "country" to country,
    "calendar" to calendar, "evening" to evening, "eveningAt" to "$eveningAt", "early" to "$early", "lead" to lead, "sundayFirst" to sundayFirst,
)

fun Data.map() = linkedMapOf<String, Any?>(
    "app" to "NFD Clock", "format" to 1, "alarms" to alarms.map { it.map() },
    "timers" to timers.map { linkedMapOf("id" to it.id, "name" to it.name, "total" to it.total, "end" to it.end, "left" to it.left, "rung" to it.rung) },
    "stopwatch" to linkedMapOf("since" to watch.since, "gathered" to watch.gathered, "laps" to watch.laps), "cities" to cities, "settings" to settings.map(),
)

/** Liest auch Dateien, in denen etwas fehlt oder Unsinn steht. Ein kaputter Eintrag kostet nie die anderen. */
private class Part(any: Any?) {
    private val m = any as? Map<*, *> ?: emptyMap<Any, Any>()
    operator fun get(k: String) = m[k]
    fun text(k: String, or: String = "", max: Int = 500) = (m[k] as? String)?.take(max) ?: or
    fun flag(k: String, or: Boolean) = m[k] as? Boolean ?: or
    fun long(k: String) = (m[k] as? Number)?.toLong()
    fun int(k: String, or: Int, range: IntRange) = (m[k] as? Number)?.toInt()?.coerceIn(range) ?: or
    fun list(k: String) = m[k] as? List<*> ?: emptyList<Any>()
    fun time(k: String): LocalTime? = runCatching { LocalTime.parse(text(k)).withSecond(0).withNano(0) }.getOrNull()
    fun date(k: String): LocalDate? = runCatching { LocalDate.parse(text(k)) }.getOrNull()
    fun task(k: String) = Task.entries.firstOrNull { it.name.equals(text(k), true) } ?: Task.NONE
}

const val MAX_TIMER = 100 * 3_600_000L

fun readData(any: Any?): Data {
    val p = Part(any)
    val alarms = p.list("alarms").map(::Part).mapNotNull { a ->
        val days = a.list("days").mapNotNull { d -> DayOfWeek.entries.firstOrNull { it.name.startsWith("$d", true) && "$d".length >= 3 } }.toSet()
        Alarm(
            a.text("id").ifEmpty { newId() }, a.time("time") ?: return@mapNotNull null, days, a.date("date"), a.text("label", max = 100), a.text("color").takeIf { it in COLORS }.orEmpty(), a.flag("on", true),
            a.text("sound", "morning", 2000), a.flag("vibrate", true), a.int("rise", 60, 0..600), a.int("snooze", 10, 0..60), a.task("task"), a.flag("skipFree", false), a.date("skip"), a.long("modified") ?: 0,
        )
    }.distinctBy { it.id }
    val timers = p.list("timers").map(::Part).mapNotNull { t ->
        val total = t.long("total")?.takeIf { it in 1000..MAX_TIMER } ?: return@mapNotNull null
        Timer(t.text("id").ifEmpty { newId() }, t.text("name", max = 100), total, t.long("end"), t.long("left")?.coerceIn(0, 2 * MAX_TIMER) ?: total, t.flag("rung", false))
    }.distinctBy { it.id }
    val w = Part(p["stopwatch"])
    val s = Part(p["settings"]); val d = Settings()
    return Data(
        alarms, timers, Stopwatch(w.long("since"), w.long("gathered")?.coerceAtLeast(0) ?: 0, w.list("laps").mapNotNull { (it as? Number)?.toLong() }),
        p.list("cities").filterIsInstance<String>().filter { runCatching { java.time.ZoneId.of(it) }.isSuccess }.distinct(),
        Settings(
            s.flag("accents", d.accents), s.text("start", d.start), s.text("sound", d.sound, 2000), s.int("rise", d.rise, 0..600), s.int("snooze", d.snooze, 0..60), s.task("task"), s.int("quietAfter", d.quietAfter, 1..60),
            s.text("timerSound", d.timerSound, 2000), s.text("country"), s.flag("calendar", d.calendar), s.flag("evening", d.evening), s.time("eveningAt") ?: d.eveningAt, s.time("early") ?: d.early, s.int("lead", d.lead, 0..600), s.flag("sundayFirst", d.sundayFirst),
        ),
    )
}

/** Aus der Sicherung kommt nur dazu, was fehlt. Nichts Neueres wird überschrieben, und nichts fängt von selbst an zu laufen. */
fun Data.merge(b: Data): Data {
    val mine = alarms.associateBy { it.id }
    val newer = b.alarms.filter { a -> mine[a.id]?.let { it.modified < a.modified } == true }.associateBy { it.id }
    return copy(
        alarms = alarms.map { newer[it.id] ?: it } + b.alarms.filter { it.id !in mine },
        timers = timers + b.timers.filter { t -> timers.none { it.id == t.id } }.map { it.reset() },
        cities = (cities + b.cities).distinct(),
    )
}
