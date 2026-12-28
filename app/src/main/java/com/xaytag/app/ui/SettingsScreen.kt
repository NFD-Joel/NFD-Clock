package com.xaytag.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.xaytag.app.BuildConfig
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.Days
import com.xaytag.app.data.plural

private enum class Pref { START, WEEK, SOUND, RISE, SNOOZE, TASK, QUIET, COUNTRY, AT, EARLY, LEAD, TIMER }

private fun ago(time: Long): String {
    val m = ((System.currentTimeMillis() - time) / 60_000).toInt()
    return when { m < 1 -> "just now"; m < 60 -> "${plural(m, "minute")} ago"; m < 1440 -> "${plural(m / 60, "hour")} ago"; else -> "${plural(m / 1440, "day")} ago" }
}

@Composable
private fun Toggle(icon: Int?, title: String, sub: String?, on: Boolean, change: (Boolean) -> Unit) = Line(icon, title, sub, Modifier.toggleable(on, role = Role.Switch, onValueChange = change)) { Switch(on, null, Modifier.padding(start = 12.dp)) }

@Composable
fun SettingsScreen(model: ClockModel) {
    val store = model.store
    val s = store.settings
    val context = LocalContext.current
    var pick by remember { mutableStateOf<Pref?>(null) }
    var stop by remember { mutableStateOf(false) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) store.chooseBackup(it) }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) model.restore(it) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) model.connect(true) else model.message = Message("Not connected. You can allow it in Android's app settings.") }
    fun open(launch: () -> Unit) { runCatching(launch).onFailure { model.message = Message("Android's file picker is not available") } }
    val leads = listOf(30, 45, 60, 90, 120).map { it to until(it * 60_000L) + " before" }
    Column(Modifier.fillMaxSize()) {
        BackHeader("Settings", null, model::back)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 80.dp)) {
            if (model.troubles.isNotEmpty()) item { Card { model.troubles.forEach { t -> Line(R.drawable.bell, t.title, "${t.text} Tap to change it.", onClick = { fix(context, t) }) } } }
            item { SectionTitle("Appearance") }
            item {
                Card {
                    Line(R.drawable.alarm, "Start view", Tab.entries.firstOrNull { it.id == s.start }?.label, onClick = { pick = Pref.START })
                    Line(null, "Week starts on", if (s.sundayFirst) "Sunday" else "Monday", onClick = { pick = Pref.WEEK })
                    Toggle(null, "Color accents", "Colored strokes for alarms. Turn off to keep everything grey.", s.accents) { on -> store.set { it.copy(accents = on) } }
                    val icon = rememberAppIcon("com.xaytag.app.MainActivity", "com.xaytag.app.Icon")
                    var now by remember { mutableStateOf(icon.current) }
                    IconPicker("App icon", R.drawable.ic_fg, icon, now) { now = it }
                }
            }
            item { SectionTitle("New alarms") }
            item {
                Card {
                    Line(R.drawable.sound, "Sound", soundName(context, s.sound), onClick = { pick = Pref.SOUND })
                    Line(null, "Gets louder", riseName(s.rise), onClick = { pick = Pref.RISE })
                    Line(R.drawable.moon, "Snooze", snoozeName(s.snooze), onClick = { pick = Pref.SNOOZE })
                    Line(R.drawable.check, "Task to turn it off", taskName(s.task), onClick = { pick = Pref.TASK })
                }
            }
            item { SectionTitle("Ringing") }
            item {
                Card {
                    Line(R.drawable.bell, "Pause when nobody reacts", "After ${plural(s.quietAfter, "minute")}. With snooze on, it tries three more times.", onClick = { pick = Pref.QUIET })
                    Line(R.drawable.timer, "Timer sound", soundName(context, s.timerSound), onClick = { pick = Pref.TIMER })
                }
            }
            item { SectionTitle("Free days and calendar") }
            item {
                Card {
                    val there = Days.installed(context)
                    val allowed = Days.allowed(context)
                    Toggle(R.drawable.month, "Use NFD Calendar", when {
                        s.calendar && (!allowed || !there) -> "Not allowed or not installed anymore"
                        s.calendar -> "Reads only free days and when your first event starts, no titles"
                        there -> "For breaks, holidays and early events. Reads no titles."
                        else -> "Needs NFD Calendar 0.3 or newer on this phone"
                    }, s.calendar) { on -> if (!on) model.connect(false) else if (!there) model.message = Message("Install or update NFD Calendar first") else if (allowed) model.connect(true) else ask.launch(Days.PERMISSION) }
                    if (!s.calendar) Line(R.drawable.flag, "Holidays", COUNTRIES.firstOrNull { it.first == s.country }?.second ?: "Off", onClick = { pick = Pref.COUNTRY })
                    else {
                        Toggle(R.drawable.moon, "Warn about early events", "In the evening, if tomorrow starts early and no alarm is set", s.evening) { on -> store.set { it.copy(evening = on) } }
                        if (s.evening) {
                            Line(null, "Warn at", clock(context, s.eveningAt), onClick = { pick = Pref.AT })
                            Line(null, "Early means before", clock(context, s.early), onClick = { pick = Pref.EARLY })
                            Line(null, "Suggested alarm", leads.firstOrNull { it.first == s.lead }?.second ?: "${s.lead} min before", onClick = { pick = Pref.LEAD })
                        }
                    }
                }
            }
            item { SectionTitle("Quick settings tiles") }
            item { TileList { model.message = Message(it) } }
            item { SectionTitle("Backup") }
            item {
                Card {
                    val status = when {
                        store.backupFolder == null -> "Off. Your alarms are only on this phone."
                        store.backupError != null -> "Problem: ${store.backupError}"
                        store.backingUp -> "Saving…"
                        else -> "${store.backupFolder!!.lastPathSegment?.substringAfter(':').orEmpty().ifEmpty { "Chosen folder" }}. " + if (store.lastBackup > 0) "Last backup ${ago(store.lastBackup)}" else "Not saved yet"
                    }
                    Line(R.drawable.copy, if (store.backupFolder == null) "Choose backup folder" else "Backup folder", status, onClick = { open { folder.launch(null) } })
                    if (store.backupFolder != null) {
                        Line(null, "Back up now", "Also happens every time you leave the app after a change", onClick = { store.backup(true) })
                        Line(null, "Turn off backup", onClick = { stop = true })
                    }
                    Line(R.drawable.restore, "Restore", "Adds what is missing. Nothing here gets lost.", onClick = { open { file.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) } })
                }
            }
            item { SectionTitle("About") }
            item { Card { Line(null, "NFD Clock ${BuildConfig.VERSION_NAME}", "No internet, no Google services. Alarms also ring after a restart, before you unlock the phone.") } }
        }
    }
    val done = { pick = null }
    when (pick) {
        Pref.START -> Choice("Start view", Tab.entries.map { it.id to it.label }, s.start, done) { v -> store.set { it.copy(start = v) } }
        Pref.WEEK -> Choice("Week starts on", listOf(false to "Monday", true to "Sunday"), s.sundayFirst, done) { v -> store.set { it.copy(sundayFirst = v) } }
        Pref.SOUND -> SoundPicker(model, s.sound, done) { v -> store.set { it.copy(sound = v) } }
        Pref.TIMER -> SoundPicker(model, s.timerSound, done) { v -> store.set { it.copy(timerSound = v) } }
        Pref.RISE -> Choice("Gets louder", RISES, s.rise, done) { v -> store.set { it.copy(rise = v) } }
        Pref.SNOOZE -> Choice("Snooze", SNOOZES, s.snooze, done) { v -> store.set { it.copy(snooze = v) } }
        Pref.TASK -> Choice("Task to turn it off", TASKS, s.task, done) { v -> store.set { it.copy(task = v) } }
        Pref.QUIET -> Choice("Pause after", listOf(1, 3, 5, 10, 20, 30).map { it to plural(it, "minute") }, s.quietAfter, done) { v -> store.set { it.copy(quietAfter = v) } }
        Pref.COUNTRY -> Choice("Holidays", listOf("" to "Off") + COUNTRIES, s.country, done) { v -> store.set { it.copy(country = v) } }
        Pref.AT -> PickTime(s.eveningAt, done) { v -> store.set { it.copy(eveningAt = v) } }
        Pref.EARLY -> PickTime(s.early, done) { v -> store.set { it.copy(early = v) } }
        Pref.LEAD -> Choice("Suggested alarm", leads, s.lead, done) { v -> store.set { it.copy(lead = v) } }
        null -> {}
    }
    if (stop) ConfirmDialog("Turn off backup?", "The files already in the folder stay there.", "Turn off", onDismiss = { stop = false }) { store.chooseBackup(null) }
}
