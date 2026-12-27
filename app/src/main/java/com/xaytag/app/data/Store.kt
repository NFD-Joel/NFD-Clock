package com.xaytag.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.UserManager
import android.telephony.TelephonyManager
import android.util.AtomicFile
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.xaytag.app.core.*
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val DAY_MS = 86_400_000L
private const val READ_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
private val BACKUP = Regex("NFD Clock \\d{4}-\\d\\d-\\d\\d\\.json")
private const val KEEP = 14

fun local(ms: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())
fun LocalDateTime.ms(): Long = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

/**
 * Alles liegt in einer kleinen Datei im Bereich, den Android schon vor dem ersten Entsperren freigibt.
 * Startet das Handy nachts neu, klingelt der Wecker deshalb trotzdem. Nur vom Hauptthread benutzen.
 */
class Store(private val context: Context) {
    private val safe = context.createDeviceProtectedStorageContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val file = AtomicFile(File(safe.filesDir, "clock.json"))
    /** Was gerade läuft und nicht in die Sicherung gehört: Schlummern, Klingeln, gelesene Kalendertage. */
    val state = safe.getSharedPreferences("state", Context.MODE_PRIVATE)
    var onChanged: () -> Unit = {}

    var data by mutableStateOf(load()); private set
    val settings get() = data.settings
    /** Von NFD Calendar, null wenn nicht verbunden. */
    var days by mutableStateOf(readDays(state.getString("days", null))); private set
    var snoozed by mutableStateOf(readSnoozed()); private set
    var backupFolder by mutableStateOf(state.getString("backup", null)?.let(Uri::parse)); private set
    var lastBackup by mutableStateOf(state.getLong("lastBackup", 0)); private set
    var backupError by mutableStateOf<String?>(null); private set
    var backingUp by mutableStateOf(false); private set

    private fun load(): Data {
        val text = try { String(file.readFully(), Charsets.UTF_8) } catch (_: IOException) { return Data(settings = Settings(country = here())) }
        return try { readData(Json.read(text)) } catch (e: Exception) {
            // Lieber neu anfangen als abstürzen, aber die kaputte Datei aufheben.
            Log.e("NFD", "Datei unlesbar", e)
            runCatching { File(safe.filesDir, "clock.broken.json").writeText(text) }
            Data(settings = Settings(country = here()))
        }
    }

    /** Land aus dem Mobilfunknetz, der SIM oder der Sprache. Dafür braucht es keine Berechtigung. */
    private fun here(): String {
        val phone = context.getSystemService(TelephonyManager::class.java)
        return listOf(runCatching { phone?.networkCountryIso }.getOrNull(), runCatching { phone?.simCountryIso }.getOrNull(), Locale.getDefault().country)
            .firstNotNullOfOrNull { c -> c?.uppercase(Locale.ROOT)?.takeIf { x -> COUNTRIES.any { it.first == x } } } ?: ""
    }

    fun change(work: (Data) -> Data) {
        val new = work(data)
        if (new == data) return
        data = new
        state.edit { putLong("changed", System.currentTimeMillis()) }
        val text = Json.write(new.map())
        scope.launch(disk) {
            val out = file.startWrite()
            try { out.write(text.toByteArray()); file.finishWrite(out) } catch (e: IOException) { file.failWrite(out); Log.e("NFD", "Speichern", e) }
        }
        onChanged()
    }
    fun set(work: (Settings) -> Settings) = change { it.copy(settings = work(it.settings)) }

    /** Wartet, bis alles auf dem Speicher ist. */
    suspend fun flush() = withContext(disk) {}

    fun alarm(id: String) = data.alarms.firstOrNull { it.id == id }
    fun put(list: List<Alarm>) = change { d ->
        val now = System.currentTimeMillis()
        val new = list.associate { it.id to it.copy(modified = now) }
        d.copy(alarms = d.alarms.map { new[it.id] ?: it } + new.values.filter { n -> d.alarms.none { it.id == n.id } })
    }
    fun timer(id: String) = data.timers.firstOrNull { it.id == id }
    fun time(t: Timer) = change { d -> d.copy(timers = if (d.timers.any { it.id == t.id }) d.timers.map { if (it.id == t.id) t else it } else d.timers + t) }

    // Freie Tage

    private var holidayCache: Pair<String, Map<Int, Map<LocalDate, String>>> = "" to emptyMap()
    fun holiday(day: LocalDate): String? {
        val c = settings.country.ifEmpty { return null }
        if (holidayCache.first != c) holidayCache = c to emptyMap()
        val year = holidayCache.second[day.year] ?: holidays(c, day.year).groupBy({ it.day }, { it.name }).mapValues { it.value.first() }.also { holidayCache = c to holidayCache.second + (day.year to it) }
        return year[day]
    }
    /** Ist der Kalender verbunden, gilt er allein: Dort sind verschobene Feiertage und Ferien schon richtig. */
    fun free(day: LocalDate): Boolean = days?.takeIf { settings.calendar }?.get(day)?.free ?: (holiday(day) != null)

    fun keepDays(new: Map<LocalDate, DayInfo>?) {
        if (new == days) return
        days = new
        state.edit { putString("days", new?.let { m -> Json.write(m.entries.associate { (d, i) -> "$d" to listOf(i.free, i.first?.toString()) }) }) }
        onChanged()
    }
    private fun readDays(text: String?): Map<LocalDate, DayInfo>? = text?.let { t ->
        runCatching { (Json.read(t) as Map<*, *>).entries.associate { (d, l) -> LocalDate.parse("$d") to (l as List<*>).let { DayInfo(it[0] == true, (it[1] as? String)?.let(LocalTime::parse)) } } }.getOrNull()
    }

    // Schlummern

    private fun readSnoozed() = state.all.filterKeys { it.startsWith("snooze:") }.mapNotNull { (k, v) -> (v as? Long)?.let { k.substringAfter(':') to it } }.toMap()
    fun snooze(id: String, until: Long?) {
        if (until == null && id !in snoozed) return
        state.edit { if (until == null) remove("snooze:$id") else putLong("snooze:$id", until) }
        snoozed = readSnoozed()
        onChanged()
    }

    // Sicherung

    fun chooseBackup(uri: Uri?) {
        val resolver = context.contentResolver
        backupFolder?.takeIf { it != uri }?.let { runCatching { resolver.releasePersistableUriPermission(it, READ_WRITE) } }
        if (uri != null) runCatching { resolver.takePersistableUriPermission(uri, READ_WRITE) }
        backupFolder = uri; backupError = null; lastBackup = 0
        state.edit { putString("backup", uri?.toString()); remove("lastBackup") }
        if (uri != null) backup(true)
    }

    fun backup(force: Boolean = false) {
        val folder = backupFolder ?: return
        if (!context.getSystemService(UserManager::class.java).isUserUnlocked) return
        if (backingUp || !force && backupError == null && lastBackup >= state.getLong("changed", 0)) return
        backingUp = true
        val time = System.currentTimeMillis()
        val text = Json.write(data.map())
        scope.launch {
            backupError = withContext(disk) {
                try {
                    val tree = SafTree(context, folder)
                    tree.write(listOf("NFD Clock ${LocalDate.now()}.json"), text.toByteArray())
                    tree.list(emptyList()).filter { !it.dir && BACKUP.matches(it.name) }.map { it.name }.sortedDescending().drop(KEEP).forEach { tree.delete(listOf(it)) }
                    null
                } catch (e: Exception) { e.message ?: "The backup folder can't be written" }
            }
            backingUp = false
            if (backupError == null) { lastBackup = time; state.edit { putLong("lastBackup", time) } }
        }
    }

    /** Fügt hinzu, was fehlt. Eigene Einstellungen bleiben. */
    suspend fun restore(uri: Uri): String {
        val text = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { String(it.readNBytes(5_000_000), Charsets.UTF_8) } } ?: throw IOException("This file can't be read")
        val map = runCatching { Json.read(text) as Map<*, *> }.getOrNull()?.takeIf { it["app"] == "NFD Clock" } ?: throw IOException("This is not a backup of NFD Clock")
        val old = data
        change { it.merge(readData(map)) }
        val n = data.alarms.count { a -> old.alarms.none { it == a } }
        return if (data == old) "Everything was already here" else "Restored ${plural(n, "alarm")}, ${plural(data.timers.size - old.timers.size, "timer")}"
    }
}

fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"
