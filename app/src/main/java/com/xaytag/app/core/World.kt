package com.xaytag.app.core

import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class City(val zone: String, val name: String, val country: String)

private val REGIONS = setOf("Africa", "America", "Antarctica", "Arctic", "Asia", "Atlantic", "Australia", "Europe", "Indian", "Pacific")

fun cityName(zone: String) = zone.substringAfterLast('/').replace('_', ' ')

/** Alle Orte, die Android kennt. [country] nennt das Land zu einer Zone, leer bei doppelten und alten Namen. */
fun cities(country: (String) -> String): List<City> =
    ZoneId.getAvailableZoneIds().filter { it.substringBefore('/') in REGIONS && '/' in it }.mapNotNull { z -> country(z).takeIf { it.isNotEmpty() }?.let { City(z, cityName(z), it) } }.sortedBy { it.name }

private fun plain(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()

/** Sucht in Ort und Land, ohne Akzente. Anfang des Ortes zuerst. */
fun search(all: List<City>, query: String): List<City> {
    val q = plain(query.trim())
    if (q.isEmpty()) return all
    return all.mapNotNull { c ->
        val n = plain(c.name); val l = plain(c.country)
        when { n.startsWith(q) -> 0; l.startsWith(q) -> 1; " $n $l".contains(" $q") -> 2; q in n || q in l -> 3; else -> null }?.let { it to c }
    }.sortedBy { it.first }.map { it.second }
}

/** "Same time", "4 h ahead", "3 h 30 min behind, yesterday". */
fun difference(at: Instant, here: ZoneId, there: ZoneId): String {
    val m = (there.rules.getOffset(at).totalSeconds - here.rules.getOffset(at).totalSeconds) / 60
    val a = kotlin.math.abs(m)
    val size = listOfNotNull("${a / 60} h".takeIf { a >= 60 }, "${a % 60} min".takeIf { a % 60 > 0 }).joinToString(" ")
    val day = when (ChronoUnit.DAYS.between(at.atZone(here).toLocalDate(), at.atZone(there).toLocalDate())) { 1L -> ", tomorrow"; -1L -> ", yesterday"; else -> "" }
    return (if (m == 0) "Same time" else "$size ${if (m > 0) "ahead" else "behind"}") + day
}
