package com.xaytag.app.core

/** Läuft bis [end] (Uhrzeit in ms) oder steht still mit [left]. Fertig ist er, wenn [end] vorbei ist. */
data class Timer(val id: String, val name: String, val total: Long, val end: Long? = null, val left: Long = total, val rung: Boolean = false) {
    fun left(now: Long): Long = end?.let { it - now } ?: left
    val running get() = end != null && !rung
    val fresh get() = end == null && left == total

    fun start(now: Long) = copy(end = now + left.coerceAtLeast(0), rung = false)
    fun pause(now: Long) = copy(end = null, left = left(now).coerceAtLeast(0))
    fun reset() = copy(end = null, left = total, rung = false)
    /** Eine Minute mehr. Klingelt er schon, läuft er ab jetzt noch eine Minute. */
    fun more(now: Long, ms: Long = 60_000) = if (end == null) copy(left = left + ms) else copy(end = maxOf(end, now) + ms, rung = false)
}

data class Stopwatch(val since: Long? = null, val gathered: Long = 0, /** Gesamtzeit am Ende jeder Runde. */ val laps: List<Long> = emptyList()) {
    fun time(now: Long): Long = gathered + (since?.let { now - it } ?: 0).coerceAtLeast(0)
    val running get() = since != null
    val zero get() = since == null && gathered == 0L
    fun toggle(now: Long) = if (running) copy(since = null, gathered = time(now)) else copy(since = now)
    fun lap(now: Long) = if (running && laps.size < 999) copy(laps = laps + time(now)) else this
    /** Dauer jeder Runde, auch der laufenden. */
    fun rounds(now: Long): List<Long> = (laps + time(now)).let { l -> l.mapIndexed { i, t -> t - if (i == 0) 0 else l[i - 1] } }
}

/** Stellt jemand die Uhr um, laufen Timer und Stoppuhr trotzdem richtig weiter. */
fun Timer.shift(ms: Long) = if (end == null) this else copy(end = end + ms)
fun Stopwatch.shift(ms: Long) = if (since == null) this else copy(since = since + ms)

private fun two(n: Long) = n.toString().padStart(2, '0')

/** Restzeit, aufgerundet auf ganze Sekunden: 5:00 steht wirklich eine Sekunde lang da. */
fun timerText(ms: Long): String {
    val s = if (ms >= 0) (ms + 999) / 1000 else -ms / 1000
    val sign = if (ms < 0 && s > 0) "-" else ""
    return sign + if (s >= 3600) "${s / 3600}:${two(s / 60 % 60)}:${two(s % 60)}" else "${s / 60}:${two(s % 60)}"
}

fun watchText(ms: Long): String {
    val s = ms / 1000
    return (if (s >= 3600) "${s / 3600}:${two(s / 60 % 60)}" else "${s / 60}") + ":${two(s % 60)}.${two(ms / 10 % 100)}"
}

/** "5 min", "1 h 30 min", "45 s": Name eines Timers, der keinen hat. */
fun lengthText(ms: Long): String {
    val s = ms / 1000
    return listOfNotNull("${s / 3600} h".takeIf { s >= 3600 }, "${s / 60 % 60} min".takeIf { s / 60 % 60 > 0 }, "${s % 60} s".takeIf { s % 60 > 0 || s == 0L }).joinToString(" ")
}

/** Getippte Ziffern wie auf der Mikrowelle: 130 ist 1 min 30 s. */
fun digitsToMs(digits: String): Long {
    val d = digits.padStart(6, '0').takeLast(6)
    return (d.substring(0, 2).toLong() * 3600 + d.substring(2, 4).toLong() * 60 + d.substring(4).toLong()) * 1000
}
