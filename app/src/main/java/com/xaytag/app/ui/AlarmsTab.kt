package com.xaytag.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xaytag.app.LocalAccents
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.local
import java.time.DayOfWeek
import java.time.LocalDateTime

@Composable
fun AlarmsTab(model: ClockModel) {
    val store = model.store
    val context = LocalContext.current
    val now = rememberNow(60_000)
    val state = rememberLazyListState()
    val list = model.alarms
    val next = remember(store.data, store.days, store.snoozed, now) { model.app.engine.next(now)?.second }
    val top = model.troubles.isNotEmpty() && list.isNotEmpty()
    Box(Modifier.fillMaxSize()) {
        Column {
            MainHeader(model, "Alarms", if (next == null) "No alarm set" else "Rings in ${until(next - now)}")
            LazyColumn(
                Modifier.weight(1f).dragSelect(state, list.map { it.id }, model.selected, { at -> state.indexAt(at)?.let { list.getOrNull(it - if (top) 1 else 0)?.id } }) { model.selected = it },
                state, PaddingValues(12.dp, 0.dp, 12.dp, 92.dp),
            ) {
                if (top) item("trouble") {
                    Card(Modifier.padding(bottom = 10.dp)) { model.troubles.forEach { t -> Line(R.drawable.bell, t.title, "${t.text} Tap to change it.", onClick = { fix(context, t) }) } }
                }
                items(list, { it.id }) { AlarmRow(model, it, now) }
            }
        }
        if (list.isEmpty()) Empty("Tap the plus to set your first alarm.")
        if (model.selected.isEmpty()) Plus("New alarm", Modifier.align(Alignment.BottomEnd), model::newAlarm)
    }
}

@Composable
private fun AlarmRow(model: ClockModel, a: Alarm, now: Long) {
    val colors = MaterialTheme.colorScheme
    val store = model.store
    val context = LocalContext.current
    val on = a.id in model.selected
    val at = local(now)
    val next = a.next(at, store::free)
    val dropped = a.dropped(at, store::free)
    val snoozed = store.snoozed[a.id]
    val days = if (a.repeats) daysText(a.days, store.settings.sundayFirst) else if (a.on) a.date?.let { dayName(it, at.toLocalDate()) } ?: "Once" else "Once"
    Row(
        Modifier.padding(bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(rowColor(on))
            .selectable({ if (model.selected.isEmpty()) model.open(Screen.Edit(a, false)) else model.selected = if (on) model.selected - a.id else model.selected + a.id }) { model.selected += a.id }.semantics { selected = on }.padding(16.dp, 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(clock(context, a.time), color = if (a.on || snoozed != null) colors.onSurface else colors.onSurfaceVariant, fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                LocalAccents.current.line(a.color)?.takeIf { store.settings.accents }?.let { Stroke(it, Modifier.padding(end = 0.dp)); Spacer(Modifier.width(10.dp)) }
                Text(listOf(a.label, days).filter { it.isNotBlank() }.joinToString(" · "), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (snoozed != null) Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Snoozing until ${clock(context, local(snoozed).toLocalTime())}", color = colors.primary, style = MaterialTheme.typography.bodyMedium)
                TextButton({ store.snooze(a.id, null) }, Modifier.padding(start = 4.dp)) { Text("Turn off") }
            } else if (a.on && next == null) Text("Every day is free, so it never rings", color = colors.error, style = MaterialTheme.typography.bodyMedium)
            else if (dropped != null) Row(verticalAlignment = Alignment.CenterVertically) {
                val why = if (dropped == a.skip) null else if (store.settings.calendar && store.days != null) "free day" else store.holiday(dropped)
                Text("Skips ${dayName(dropped, at.toLocalDate()).replace("Today", "today").replace("Tomorrow", "tomorrow")}${why?.let { ", $it" } ?: ""}", Modifier.weight(1f, false), color = colors.primary, style = MaterialTheme.typography.bodyMedium)
                if (dropped == a.skip) TextButton({ model.unskip(a) }, Modifier.padding(start = 4.dp)) { Text("Don't skip") }
            }
        }
        Switch(a.on, { model.switch(listOf(a), it) }, Modifier.padding(start = 12.dp).semantics { contentDescription = "${clock(context, a.time)} ${a.label}".trim() })
    }
}

fun riseName(s: Int) = when { s == 0 -> "Loud from the start"; s < 60 -> "Over $s seconds"; s == 60 -> "Over 1 minute"; else -> "Over ${s / 60} minutes" }
fun snoozeName(m: Int) = if (m == 0) "Off" else "$m minutes"
fun taskName(t: Task) = when (t) { Task.NONE -> "None, just swipe"; Task.EASY -> "Easy math, 2 problems"; Task.HARD -> "Hard math, 3 problems" }
val RISES = listOf(0, 15, 30, 60, 120, 300).map { it to riseName(it) }
val SNOOZES = listOf(0, 5, 10, 15, 20, 30).map { it to snoozeName(it) }
val TASKS = Task.entries.map { it to taskName(it) }

private enum class Ask { DATE, SOUND, RISE, SNOOZE, TASK }

@Composable
fun EditScreen(model: ClockModel, s: Screen.Edit) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val store = model.store
    val d = s.draft
    val now = local(rememberNow(60_000))
    var ask by remember { mutableStateOf<Ask?>(null) }
    val ready = d.copy(on = true).ready(now)
    val next = ready.next(now, store::free)
    Column(Modifier.fillMaxSize().imePadding()) {
        BackHeader(if (s.new) "New alarm" else "Edit alarm", next?.let { "Rings ${dayName(it.toLocalDate(), now.toLocalDate()).let { n -> if (n == "Today" || n == "Tomorrow") n.lowercase() else n }}, in ${until(java.time.Duration.between(now, it).toMillis())}" } ?: "No day to ring", model::back)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp, 0.dp, 12.dp, 16.dp), Arrangement.spacedBy(10.dp)) {
            Card {
                Text(
                    clock(context, d.time), Modifier.fillMaxWidth().clickable(onClickLabel = "Change time") { s.pick = true }.padding(16.dp, 18.dp, 16.dp, 10.dp), fontSize = 60.sp, lineHeight = 66.sp, fontWeight = FontWeight.Bold,
                    letterSpacing = (-1.5).sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                val week = if (store.settings.sundayFirst) listOf(DayOfWeek.SUNDAY) + DayOfWeek.entries.dropLast(1) else DayOfWeek.entries
                Row(Modifier.fillMaxWidth().padding(10.dp, 4.dp, 10.dp, 12.dp), Arrangement.spacedBy(6.dp)) {
                    week.forEach { w ->
                        val on = w in d.days
                        val name = w.name.lowercase().replaceFirstChar { it.uppercase() }
                        Box(
                            Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(14.dp)).background(if (on) colors.primaryContainer else colors.surfaceVariant)
                                .toggleable(on, role = Role.Checkbox) { s.draft = d.copy(days = if (on) d.days - w else d.days + w) }.semantics { contentDescription = name }, Alignment.Center,
                        ) { Text(name.take(2), color = if (on) colors.onPrimaryContainer else colors.onSurface, style = MaterialTheme.typography.labelLarge) }
                    }
                }
                if (!d.repeats) Line(R.drawable.month, "Once, ${dayName(ready.date!!, now.toLocalDate()).let { if (it == "Today" || it == "Tomorrow") it.lowercase() else it }}", "Tap for another date, or choose days above", onClick = { ask = Ask.DATE })
                else Line(R.drawable.flag, "Skip on free days", if (store.settings.calendar) "Holidays and breaks from NFD Calendar" else COUNTRIES.firstOrNull { it.first == store.settings.country }?.let { "Holidays in ${it.second}" } ?: "Choose a country in the settings first", Modifier.toggleable(d.skipFree, role = Role.Switch) { s.draft = d.copy(skipFree = it) }) { Switch(d.skipFree, null, Modifier.padding(start = 12.dp)) }
            }
            Card {
                TextField(
                    d.label, { s.draft = d.copy(label = it.take(100)) }, Modifier.fillMaxWidth(), placeholder = { Text("Name, for example Work") }, singleLine = true, textStyle = MaterialTheme.typography.titleMedium,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(KeyboardCapitalization.Sentences),
                    colors = androidx.compose.ui.graphics.Color.Transparent.let { TextFieldDefaults.colors(focusedContainerColor = it, unfocusedContainerColor = it, focusedIndicatorColor = it, unfocusedIndicatorColor = it) },
                )
                if (store.settings.accents) Box(Modifier.padding(12.dp, 0.dp, 12.dp, 10.dp)) { Swatches(d.color) { s.draft = d.copy(color = if (it == d.color) "" else it) } }
            }
            Card {
                Line(R.drawable.sound, "Sound", soundName(context, d.sound), onClick = { ask = Ask.SOUND })
                if (d.sound != SILENT) Line(null, "Gets louder", riseName(d.rise), onClick = { ask = Ask.RISE })
                Line(null, "Vibrate", null, Modifier.toggleable(d.vibrate, role = Role.Switch) { s.draft = d.copy(vibrate = it) }) { Switch(d.vibrate, null) }
                Line(R.drawable.moon, "Snooze", snoozeName(d.snooze), onClick = { ask = Ask.SNOOZE })
                Line(R.drawable.check, "Task to turn it off", taskName(d.task), onClick = { ask = Ask.TASK })
            }
        }
        Actions {
            if (!s.new) Action(R.drawable.trash, "Delete", colors.error) { model.deleteAlarms(setOf(d.id)) }
            Action(R.drawable.check, "Save", colors.primary) { model.save(s) }
        }
    }
    if (s.pick) PickTime(d.time, { s.pick = false }) { s.draft = s.draft.copy(time = it) }
    val done = { ask = null }
    when (ask) {
        Ask.DATE -> PickDate(ready.date ?: now.toLocalDate(), onDismiss = done) { date ->
            if (date.atTime(d.time) <= LocalDateTime.now()) model.message = Message("That time is already over") else s.draft = s.draft.copy(date = date)
        }
        Ask.SOUND -> SoundPicker(model, d.sound, done) { s.draft = s.draft.copy(sound = it) }
        Ask.RISE -> Choice("Gets louder", RISES, d.rise, done) { s.draft = s.draft.copy(rise = it) }
        Ask.SNOOZE -> Choice("Snooze", SNOOZES, d.snooze, done) { s.draft = s.draft.copy(snooze = it) }
        Ask.TASK -> Choice("Task to turn it off", TASKS, d.task, done) { s.draft = s.draft.copy(task = it) }
        null -> {}
    }
}
