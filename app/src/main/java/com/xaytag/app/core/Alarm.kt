package com.xaytag.app.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()

/** Was man lösen muss, bevor der Wecker ausgeht. */
enum class Task(val label: String, val count: Int) { NONE("None", 0), EASY("Easy math", 2), HARD("Hard math", 3) }

/** Eigene Klänge stecken in der App und gehen immer, auch vor dem ersten Entsperren. Alles andere ist eine Adresse von Android. */
const val SILENT = "none"

/** Uhrzeiten sind Ortszeit: 7 Uhr bleibt 7 Uhr, auch auf Reisen. */
data class Alarm(
    val id: String,
    val time: LocalTime,
    /** Leer heißt einmal, an [date]. */
    val days: Set<DayOfWeek> = emptySet(),
    val date: LocalDate? = null,
    val label: String = "",
    val color: String = "",
    val on: Boolean = true,
    val sound: String = "morning",
    val vibrate: Boolean = true,
    /** So viele Sekunden, bis er ganz laut ist. */
    val rise: Int = 60,
    /** Minuten, 0 heißt ohne Schlummern. */
    val snooze: Int = 10,
    val task: Task = Task.NONE,
    val skipFree: Boolean = false,
    /** Dieser eine Tag fällt aus. */
    val skip: LocalDate? = null,
    val modified: Long = 0,
) {
    val repeats get() = days.isNotEmpty()
}

/** Bis dahin wird gesucht. Länger als jede Ferienzeit. */
private const val FAR = 400L

/** Nächstes Klingeln nach [now], null wenn keins kommt. */
fun Alarm.next(now: LocalDateTime, free: (LocalDate) -> Boolean): LocalDateTime? {
    if (!on) return null
    if (!repeats) return (date ?: return null).atTime(time).takeIf { it > now }
    var day = now.toLocalDate()
    repeat(FAR.toInt()) {
        if (day.dayOfWeek in days && day.atTime(time) > now && !drops(day, free)) return day.atTime(time)
        day = day.plusDays(1)
    }
    return null
}

fun Alarm.drops(day: LocalDate, free: (LocalDate) -> Boolean) = repeats && (day == skip || skipFree && free(day))

/** Der nächste Tag, der ausfällt, wenn er vor dem nächsten Klingeln liegt. Damit niemand sich wundert. */
fun Alarm.dropped(now: LocalDateTime, free: (LocalDate) -> Boolean): LocalDate? {
    if (!on || !repeats) return null
    val until = next(now, free)?.toLocalDate() ?: return null
    return generateSequence(now.toLocalDate()) { it.plusDays(1) }.takeWhile { it < until }.firstOrNull { it.dayOfWeek in days && it.atTime(time) > now && drops(it, free) }
}

/** Ohne Wochentage gilt der nächste Tag, an dem die Uhrzeit noch kommt. Ein selbst gewählter Tag bleibt, solange er nicht vorbei ist. */
fun Alarm.ready(now: LocalDateTime): Alarm {
    if (repeats) return copy(date = null, skip = skip?.takeIf { it.atTime(time) > now })
    val keep = date?.takeIf { it.atTime(time) > now }
    return copy(date = keep ?: now.toLocalDate().let { if (it.atTime(time) > now) it else it.plusDays(1) }, skip = null, skipFree = false)
}

/** Lässt das nächste Klingeln aus. Einmalige gehen dabei aus. */
fun Alarm.skipNext(now: LocalDateTime, free: (LocalDate) -> Boolean): Alarm =
    if (!repeats) copy(on = false) else next(now, free)?.let { copy(skip = it.toLocalDate()) } ?: this

/** Klingelt etwas zwischen [from] (ausgenommen) und [now]? */
fun Alarm.due(from: LocalDateTime, now: LocalDateTime, free: (LocalDate) -> Boolean): LocalDateTime? {
    var at: LocalDateTime? = null
    var t = next(from, free)
    while (t != null && t <= now) { at = t; t = if (repeats) next(t, free) else null }
    return at
}

fun daysText(days: Set<DayOfWeek>, sundayFirst: Boolean = false): String {
    val week = if (sundayFirst) listOf(DayOfWeek.SUNDAY) + DayOfWeek.entries.dropLast(1) else DayOfWeek.entries
    fun short(d: DayOfWeek) = d.name.take(3).lowercase().replaceFirstChar { it.uppercase() }
    if (days.size == 7) return "Every day"
    if (days == DayOfWeek.entries.take(5).toSet()) return "Mon to Fri"
    if (days == DayOfWeek.entries.takeLast(2).toSet()) return "Weekend"
    return week.filter { it in days }.joinToString(", ", transform = ::short)
}

/** "7 h 20 min", aufgerundet, damit nie "0 min" dasteht. */
fun until(ms: Long): String {
    val m = (ms + 59_999) / 60_000
    val d = m / 1440; val h = m % 1440 / 60
    return listOfNotNull("$d d".takeIf { d > 0 }, "$h h".takeIf { h > 0 }, "${m % 60} min".takeIf { m % 60 > 0 && d == 0L || m == 0L }).joinToString(" ")
}

class Problem(val text: String, val answer: Int)

fun problem(task: Task, random: kotlin.random.Random = kotlin.random.Random): Problem = when (task) {
    Task.HARD -> { val a = random.nextInt(6, 20); val b = random.nextInt(6, 13); val c = random.nextInt(11, 90); Problem("$a × $b + $c", a * b + c) }
    else -> { val a = random.nextInt(12, 60); val b = random.nextInt(11, 40); if (random.nextBoolean() && a > b) Problem("$a − $b", a - b) else Problem("$a + $b", a + b) }
}

/** Was die Uhr von NFD Calendar erfährt: ob ein Tag frei ist und wann der erste Termin beginnt. Sonst nichts. */
data class DayInfo(val free: Boolean, val first: LocalTime?)

/** Ein früher Termin morgen, vor dem kein Wecker klingelt. */
fun early(first: LocalDateTime?, limit: LocalTime, rings: List<LocalDateTime>): LocalDateTime? =
    first?.takeIf { it.toLocalTime() < limit && rings.none { r -> r <= it && r.toLocalDate() == it.toLocalDate() } }
