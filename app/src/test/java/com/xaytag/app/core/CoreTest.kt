package com.xaytag.app.core

import java.time.DayOfWeek.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    private val never = { _: LocalDate -> false }
    private fun at(s: String) = LocalDateTime.parse(s)
    private fun day(s: String) = LocalDate.parse(s)
    private val work = Alarm("w", LocalTime.of(6, 30), setOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY))
    // Sonntag, 27. Dezember 2026
    private val now = at("2026-12-27T10:00")

    @Test fun nextRing() {
        assertEquals(at("2026-12-28T06:30"), work.next(now, never))
        assertEquals(at("2026-12-29T06:30"), work.next(at("2026-12-28T06:30"), never))
        assertEquals(at("2026-12-28T06:30"), work.next(at("2026-12-28T06:29:59"), never))
        assertNull(work.copy(on = false).next(now, never))
        assertEquals(at("2027-01-03T06:30"), work.copy(days = setOf(SUNDAY)).next(now, never))
    }

    @Test fun once() {
        val a = Alarm("a", LocalTime.of(9, 0)).ready(now)
        assertEquals(day("2026-12-28"), a.date)
        assertEquals(at("2026-12-28T09:00"), a.next(now, never))
        assertEquals(day("2026-12-27"), Alarm("a", LocalTime.of(11, 0)).ready(now).date)
        assertEquals(day("2027-02-01"), Alarm("a", LocalTime.of(9, 0), date = day("2027-02-01")).ready(now).date)
        // Wieder eingeschaltet, nachdem er geklingelt hat
        assertEquals(day("2026-12-28"), a.copy(date = day("2026-12-20")).ready(now).date)
        assertNull(a.next(at("2026-12-28T09:00"), never))
    }

    @Test fun freeDays() {
        val a = work.copy(skipFree = true)
        val free = { d: LocalDate -> d in day("2026-12-28")..day("2027-01-08") }
        assertEquals(at("2027-01-11T06:30"), a.next(now, free))
        assertEquals(day("2026-12-28"), a.dropped(now, free))
        assertEquals(at("2026-12-28T06:30"), work.next(now, free))
        assertNull(work.dropped(now, free))
        // Ein Jahr lang frei: kein Klingeln, aber auch keine Endlosschleife
        assertNull(a.next(now) { true })
        // Einmalige klingeln immer
        assertNotNull(Alarm("a", LocalTime.of(9, 0), skipFree = true).ready(now).next(now) { true })
    }

    @Test fun skipOne() {
        val a = work.skipNext(now, never)
        assertEquals(day("2026-12-28"), a.skip)
        assertEquals(at("2026-12-29T06:30"), a.next(now, never))
        assertEquals(day("2026-12-28"), a.dropped(now, never))
        assertNull(a.ready(at("2026-12-28T07:00")).skip)
        assertFalse(Alarm("a", LocalTime.of(9, 0)).ready(now).skipNext(now, never).on)
    }

    @Test fun dueAfterPause() {
        assertNull(work.due(now, at("2026-12-28T06:29"), never))
        assertEquals(at("2026-12-28T06:30"), work.due(now, at("2026-12-28T06:30"), never))
        // Handy war drei Tage aus: nur das letzte Mal zählt
        assertEquals(at("2026-12-30T06:30"), work.due(now, at("2026-12-30T12:00"), never))
        assertNull(work.copy(on = false).due(now, at("2026-12-30T12:00"), never))
    }

    @Test fun texts() {
        assertEquals("Mon to Fri", daysText(work.days)); assertEquals("Every day", daysText(entries.toSet())); assertEquals("Weekend", daysText(setOf(SATURDAY, SUNDAY)))
        assertEquals("Mon, Wed, Sun", daysText(setOf(SUNDAY, WEDNESDAY, MONDAY))); assertEquals("Sun, Mon", daysText(setOf(SUNDAY, MONDAY), true))
        assertEquals("1 min", until(1)); assertEquals("7 h 20 min", until(440 * 60_000L)); assertEquals("8 h", until(480 * 60_000L)); assertEquals("2 d 3 h", until((2 * 1440 + 185) * 60_000L)); assertEquals("0 min", until(0))
    }

    @Test fun math() {
        val r = Random(1)
        repeat(500) {
            for (t in listOf(Task.EASY, Task.HARD)) {
                val p = problem(t, r)
                val n = Regex("\\d+").findAll(p.text).map { it.value.toInt() }.toList()
                assertEquals(p.text, if (n.size == 3) n[0] * n[1] + n[2] else if ('−' in p.text) n[0] - n[1] else n[0] + n[1], p.answer)
                assertTrue(p.answer > 0)
            }
        }
    }

    @Test fun earlyMeeting() {
        val nine = LocalTime.of(9, 0); val first = at("2026-12-28T07:00")
        assertEquals(first, early(first, nine, emptyList()))
        assertNull(early(first, nine, listOf(at("2026-12-28T06:00"))))
        assertEquals(first, early(first, nine, listOf(at("2026-12-28T08:00"))))
        assertEquals(first, early(first, nine, listOf(at("2026-12-27T23:00"))))
        assertNull(early(at("2026-12-28T09:00"), nine, emptyList())); assertNull(early(null, nine, emptyList()))
    }

    @Test fun timers() {
        val t = Timer("t", "Pasta", 600_000).start(1000)
        assertEquals(600_000L, t.left(1000)); assertEquals("10:00", timerText(t.left(1000))); assertEquals("9:59", timerText(t.left(2001)))
        val p = t.pause(61_000); assertEquals(540_000L, p.left(999_999)); assertFalse(p.running)
        assertEquals(700_000L + 540_000, p.start(700_000).end)
        assertEquals(661_000L, t.more(2000).end)
        // Klingelt schon: ab jetzt eine Minute
        val rung = t.copy(rung = true); assertEquals(900_000L + 60_000, rung.more(900_000).end); assertTrue(rung.more(900_000).running)
        assertEquals("-0:05", timerText(-5200)); assertEquals("0:00", timerText(-200)); assertEquals("1:00:00", timerText(3_600_000))
        assertEquals(90_000L, digitsToMs("130")); assertEquals(5_400_000L, digitsToMs("13000")); assertEquals(0L, digitsToMs("")); assertEquals("1 h 30 min", lengthText(5_400_000)); assertEquals("45 s", lengthText(45_000))
        assertEquals(t.end!! + 5000, t.shift(5000).end); assertEquals(p, p.shift(5000))
    }

    @Test fun watch() {
        var w = Stopwatch().toggle(1000)
        assertEquals(2500L, w.time(3500))
        w = w.lap(3000).lap(6000)
        assertEquals(listOf(2000L, 3000L, 1000L), w.rounds(7000))
        w = w.toggle(8000); assertEquals(7000L, w.time(99_999)); assertEquals(w, w.lap(9000))
        assertEquals("0:07.00", watchText(7000)); assertEquals("1:01:01.25", watchText(3_661_250))
        assertEquals(12_000L, w.toggle(20_000).time(25_000)); assertEquals(12_000L, w.toggle(20_000).shift(1000).time(26_000))
    }

    @Test fun world() {
        val all = cities { z -> mapOf("Europe/Berlin" to "Germany", "America/Asuncion" to "Paraguay", "America/Sao_Paulo" to "Brazil", "Asia/Tokyo" to "Japan")[z].orEmpty() }
        assertEquals(4, all.size)
        assertEquals("Sao Paulo", search(all, "são").single().name); assertEquals("Berlin", search(all, "germ").single().name); assertEquals("Asuncion", search(all, "Asunción").first().name); assertTrue(search(all, "xyz").isEmpty())
        val t = Instant.parse("2026-12-27T21:30:00Z"); val here = ZoneId.of("America/Asuncion")
        assertEquals("4 h ahead", difference(t, here, ZoneId.of("Europe/Berlin"))); assertEquals("12 h ahead, tomorrow", difference(t, here, ZoneId.of("Asia/Tokyo")))
        assertEquals("Same time", difference(t, here, here)); assertEquals("5 h behind", difference(t, here, ZoneId.of("America/Los_Angeles")))
        assertEquals("8 h 30 min ahead, tomorrow", difference(Instant.parse("2026-12-27T19:30:00Z"), here, ZoneId.of("Asia/Kolkata")))
    }

    @Test fun saveAndRead() {
        val d = Data(
            listOf(work.copy(label = "Work \"early\"\n", color = "teal", task = Task.HARD, skipFree = true, skip = day("2026-12-28"), modified = 5), Alarm("a", LocalTime.of(0, 5), date = day("2027-01-01"), sound = "content://media/1")),
            listOf(Timer("t", "Pasta", 600_000, 5, 3), Timer("u", "", 5000)), Stopwatch(3, 4, listOf(1, 2)), listOf("Asia/Tokyo"), Settings(country = "PY", eveningAt = LocalTime.of(21, 15), start = "timers", task = Task.EASY),
        )
        assertEquals(d, readData(Json.read(Json.write(d.map()))))
        assertEquals(Data(), readData(Json.read("{}")))
        // Kaputte Einträge fallen weg, der Rest bleibt
        val r = readData(Json.read("""{"alarms":[{"time":"25:00"},7,null,{"time":"07:00","days":["mon","xx",3],"snooze":-5,"task":"dance","color":"pink"}],"timers":[{"total":0},{"total":5000,"left":"x"}],"cities":["Mars/Base",4],"settings":[]}"""))
        assertEquals(1, r.alarms.size); assertEquals(setOf(MONDAY), r.alarms[0].days); assertEquals(0, r.alarms[0].snooze); assertEquals("", r.alarms[0].color); assertEquals(1, r.timers.size); assertTrue(r.cities.isEmpty())
        for (bad in listOf("", "{", "[1,", "{\"a\":}", "nul", "\"abc", "{} x", "[".repeat(5000))) assertTrue(bad.take(9), runCatching { Json.read(bad) }.isFailure)
    }

    @Test fun merging() {
        val mine = Data(listOf(work.copy(label = "neu", modified = 9), Alarm("x", LocalTime.NOON, label = "alt", modified = 1)))
        val b = Data(listOf(work.copy(label = "alt", modified = 3), Alarm("x", LocalTime.NOON, label = "neu", modified = 4), Alarm("y", LocalTime.NOON)), listOf(Timer("t", "", 5000, end = 9)))
        val m = mine.merge(b)
        assertEquals(listOf("neu", "neu", ""), m.alarms.map { it.label }); assertFalse(m.timers.single().running)
    }
}
