package com.xaytag.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.local
import com.xaytag.app.data.plural

/** Ziffern gleich breit, damit laufende Zahlen nicht zittern. */
val DIGITS = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun TimersTab(model: ClockModel) {
    val list = model.store.data.timers.reversed()
    val now = rememberNow(250, list.any { it.end != null })
    val state = rememberLazyListState()
    val running = list.count { it.running }
    Box(Modifier.fillMaxSize()) {
        Column {
            MainHeader(model, "Timers", if (running > 0) "$running running" else if (list.isEmpty()) "No timer yet" else "None running")
            LazyColumn(Modifier.weight(1f).dragSelect(state, list.map { it.id }, model.selected, { at -> state.indexAt(at)?.let { list.getOrNull(it)?.id } }) { model.selected = it }, state, PaddingValues(12.dp, 0.dp, 12.dp, 92.dp)) {
                items(list, { it.id }) { TimerRow(model, it, now) }
            }
        }
        LaunchedEffect(list.firstOrNull()?.id) { if (list.isNotEmpty()) state.scrollToItem(0) }
        if (list.isEmpty()) Empty("Tap the plus to start a timer. You can run several at once and give them names.")
        if (model.selected.isEmpty()) Plus("New timer", Modifier.align(Alignment.BottomEnd)) { model.open(Screen.NewTimer()) }
    }
}

@Composable
private fun TimerRow(model: ClockModel, t: Timer, now: Long) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val on = t.id in model.selected
    val left = t.left(maxOf(now, 0))
    Column(
        Modifier.padding(bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(rowColor(on))
            .selectable({ if (model.selected.isNotEmpty()) model.selected = if (on) model.selected - t.id else model.selected + t.id }) { model.selected += t.id }.semantics { selected = on }.padding(16.dp, 12.dp),
    ) {
        Text(
            t.name.ifBlank { lengthText(t.total) } + if (t.running) ", rings at ${clock(context, local(t.end!!).toLocalTime())}" else if (t.name.isNotBlank()) ", ${lengthText(t.total)}" else "",
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(timerText(left), color = if (t.rung) colors.error else colors.onSurface, fontSize = 44.sp, lineHeight = 52.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp, style = DIGITS)
        Box(Modifier.padding(vertical = 8.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(colors.surfaceVariant)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth((left.toFloat() / maxOf(t.total, left, 1)).coerceIn(0f, 1f)).background(if (t.running) colors.primary else colors.outline))
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            val ring = model.app.ringer.rings.firstOrNull { it.id == t.id }
            if (t.rung) {
                Soft(R.drawable.close, "Stop", Modifier.weight(1f), true) { if (ring != null) model.app.ringer.stop(ring) else model.store.time(t.reset()) }
                Soft(R.drawable.plus, "1 min", Modifier.weight(1f)) { if (ring != null) model.app.ringer.more(ring) else model.store.time(t.more(System.currentTimeMillis())) }
            } else {
                Soft(if (t.running) R.drawable.pause else R.drawable.play, if (t.running) "Pause" else if (t.fresh) "Start" else "Resume", Modifier.weight(1.2f), !t.running) { model.toggle(t) }
                Soft(R.drawable.plus, "1 min", Modifier.weight(1f)) { model.store.time(t.more(System.currentTimeMillis())) }
                if (!t.fresh) Soft(R.drawable.restore, "Reset", Modifier.weight(1f)) { model.store.time(t.reset()) }
            }
        }
    }
}

@Composable
fun NewTimerScreen(model: ClockModel, s: Screen.NewTimer) {
    val colors = MaterialTheme.colorScheme
    val d = s.digits.padStart(6, '0')
    Column(Modifier.fillMaxSize()) {
        BackHeader("New timer", null, model::back)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Card {
                TextField(
                    s.name, { s.name = it.take(100) }, Modifier.fillMaxWidth(), placeholder = { Text("Name, for example Pasta") }, singleLine = true, textStyle = MaterialTheme.typography.titleMedium, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
                    colors = Color.Transparent.let { TextFieldDefaults.colors(focusedContainerColor = it, unfocusedContainerColor = it, focusedIndicatorColor = it, unfocusedIndicatorColor = it) },
                )
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp).semantics(true) { contentDescription = lengthText(digitsToMs(s.digits)) }, Arrangement.Center, Alignment.Bottom) {
                listOf("h", "m", "s").forEachIndexed { i, unit ->
                    val set = s.digits.length > 4 - i * 2
                    Text(d.substring(i * 2, i * 2 + 2), color = if (set) colors.onSurface else colors.outline, fontSize = 56.sp, lineHeight = 60.sp, fontWeight = FontWeight.Bold, style = DIGITS)
                    Text(unit, Modifier.padding(3.dp, 0.dp, if (i < 2) 14.dp else 0.dp, 9.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.titleMedium)
                }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) { listOf(1, 3, 5, 10, 15, 30).forEach { m -> Soft(null, "$m min", Modifier.weight(1f), side = 2) { model.start(m * 60_000L, s.name.trim()) } } }
            Column(Modifier.weight(1f).padding(top = 10.dp, bottom = 10.dp), Arrangement.spacedBy(6.dp)) {
                fun type(k: String) { if (s.digits.length + k.length <= 6 && (s.digits.isNotEmpty() || k.any { it != '0' })) s.digits += k }
                listOf("123", "456", "789").forEach { row -> Row(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(6.dp)) { row.forEach { k -> Key("$k", Modifier.weight(1f)) { type("$k") } } } }
                Row(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                    Key("00", Modifier.weight(1f)) { type("00") }
                    Key("0", Modifier.weight(1f)) { type("0") }
                    Key("", Modifier.weight(1f), R.drawable.erase) { s.digits = s.digits.dropLast(1) }
                }
            }
        }
        Actions { Action(R.drawable.play, "Start", if (digitsToMs(s.digits) > 0) colors.primary else colors.outline) { model.start(s) } }
    }
}

@Composable
fun Key(text: String, modifier: Modifier, icon: Int? = null, onClick: () -> Unit) = Box(
    modifier.fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).clickable(onClick = onClick), Alignment.Center,
) { if (icon != null) Icon(painterResource(icon), "Erase") else Text(text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold) }

@Composable
fun WatchTab(model: ClockModel) {
    val colors = MaterialTheme.colorScheme
    val w = model.store.data.watch
    val now = rememberFrames(w.running)
    Column(Modifier.fillMaxSize()) {
        MainHeader(model, "Stopwatch", if (w.running) "Running" else if (w.zero) "Ready" else "Stopped")
        Card(Modifier.padding(horizontal = 12.dp)) {
            // Nur dieser Text ändert sich bei jedem Bild.
            Text(watchText(w.time(now.value)), Modifier.fillMaxWidth().padding(8.dp, 26.dp), fontSize = 58.sp, lineHeight = 64.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp, textAlign = TextAlign.Center, style = DIGITS, maxLines = 1)
            Row(Modifier.fillMaxWidth().padding(12.dp, 0.dp, 12.dp, 12.dp), Arrangement.spacedBy(8.dp)) {
                if (w.running) Soft(R.drawable.flag, "Lap", Modifier.weight(1f)) { model.watch { it.lap(System.currentTimeMillis()) } }
                else if (!w.zero) Soft(R.drawable.restore, "Reset", Modifier.weight(1f), onClick = model::resetWatch)
                Soft(if (w.running) R.drawable.pause else R.drawable.play, if (w.running) "Stop" else if (w.zero) "Start" else "Continue", Modifier.weight(1f), true) { model.watch { it.toggle(System.currentTimeMillis()) } }
            }
        }
        val rounds = remember(w.laps) { w.rounds(w.laps.lastOrNull() ?: 0).dropLast(1) }
        val best = rounds.minOrNull().takeIf { rounds.size > 2 }; val worst = rounds.maxOrNull().takeIf { rounds.size > 2 }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 16.dp)) {
            if (rounds.isNotEmpty()) item { SectionTitle(plural(rounds.size, "lap")) }
            itemsIndexed(rounds.reversed(), { i, _ -> rounds.size - i }) { i, r ->
                val n = rounds.size - i
                Row(Modifier.padding(bottom = 6.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainerLow).padding(16.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Lap $n", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (r == best || r == worst) Text(if (r == best) "Fastest" else "Slowest", Modifier.padding(end = 14.dp), color = if (r == best) colors.primary else colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    Column(horizontalAlignment = Alignment.End) {
                        Text(watchText(r), style = MaterialTheme.typography.titleMedium.merge(DIGITS))
                        Text(watchText(w.laps[n - 1]), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium.merge(DIGITS))
                    }
                }
            }
        }
    }
}
