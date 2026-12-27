package com.xaytag.app.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.runtime.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.delay

private val H24 = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
private val H12 = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private val NEAR = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
private val FAR = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH)

/** Wie im Handy eingestellt, 24 oder 12 Stunden. */
fun clock(c: Context, t: LocalTime): String = t.format(if (DateFormat.is24HourFormat(c)) H24 else H12)

fun dayName(d: LocalDate, today: LocalDate): String = when (ChronoUnit.DAYS.between(today, d)) {
    0L -> "Today"; 1L -> "Tomorrow"; in 2L..6L -> d.format(NEAR); else -> d.format(FAR)
}

/** Jetzt, neu zu jeder vollen [step]. Läuft nur, solange es jemand sieht. */
@Composable
fun rememberNow(step: Long = 1000, on: Boolean = true): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(on, step) { while (on) { now = System.currentTimeMillis(); delay(step - now % step + 1) } }
    return now
}

/** Jetzt bei jedem Bild, für die laufende Stoppuhr. */
@Composable
fun rememberFrames(on: Boolean): State<Long> {
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(on) { now.longValue = System.currentTimeMillis(); while (on) withFrameNanos { now.longValue = System.currentTimeMillis() } }
    return now
}
