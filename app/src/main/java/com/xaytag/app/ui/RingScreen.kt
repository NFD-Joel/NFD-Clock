package com.xaytag.app.ui

import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xaytag.app.App
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.local
import com.xaytag.app.ring.Ring
import kotlinx.coroutines.delay

/** Große Flächen, wenig Text: Das bedient man im Halbschlaf. */
@Composable
fun RingScreen(app: App, r: Ring) = key(r.id) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val now = rememberNow()
    val alarm = app.store.alarm(r.id).takeIf { !r.timer }
    val timer = app.store.timer(r.id).takeIf { r.timer }
    val task = alarm?.task ?: Task.NONE
    var solving by remember { mutableStateOf(false) }
    CompositionLocalProvider(LocalContentColor provides colors.onBackground) {
        Column(Modifier.fillMaxSize().background(colors.background).systemBarsPadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (solving) Solve(app, r, task) { solving = false }
            else {
                Spacer(Modifier.weight(0.7f))
                Text(if (r.timer) timerText(timer?.left(now) ?: 0) else clock(context, local(now).toLocalTime()), fontSize = 84.sp, lineHeight = 90.sp, fontWeight = FontWeight.Bold, letterSpacing = (-3).sp, style = DIGITS, maxLines = 1)
                Text(alarm?.label?.ifBlank { null } ?: if (r.timer) timer?.name?.ifBlank { null } ?: "Time's up" else dayName(local(now).toLocalDate(), local(now).toLocalDate().minusDays(30)), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, maxLines = 3)
                val sub = if (r.timer) "${lengthText(timer?.total ?: 0)} timer" else if (local(now).toLocalTime().withSecond(0).withNano(0) != local(r.at).toLocalTime().withSecond(0).withNano(0)) "Ringing since ${clock(context, local(r.at).toLocalTime())}" else null
                if (sub != null) Text(sub, Modifier.padding(top = 6.dp), color = colors.onSurfaceVariant)
                if (app.ringer.rings.size > 1) Text("${app.ringer.rings.size - 1} more waiting", Modifier.padding(top = 6.dp), color = colors.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                if (r.timer) Big("+1 min") { app.ringer.more(r) } else if ((alarm?.snooze ?: 0) > 0) Big("Snooze ${alarm!!.snooze} min") { app.ringer.snooze(r) }
                Spacer(Modifier.height(14.dp))
                Slide(if (task == Task.NONE) "Swipe to stop" else "Swipe, then solve") { if (task == Task.NONE) app.ringer.stop(r) else solving = true }
            }
        }
    }
}

@Composable
private fun Big(text: String, onClick: () -> Unit) = Surface(onClick, Modifier.fillMaxWidth().height(96.dp), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
    Box(contentAlignment = Alignment.Center) { Text(text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold) }
}

/** Knopf, den man nach rechts zieht. Aus Versehen geht der Wecker so nicht aus. Für die Vorlesefunktion genügt Antippen. */
@Composable
fun Slide(text: String, onDone: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var width by remember { mutableIntStateOf(0) }
    var x by remember { mutableFloatStateOf(0f) }
    val knob = with(LocalDensity.current) { 72.dp.toPx() }
    val far = (width - knob - with(LocalDensity.current) { 16.dp.toPx() }).coerceAtLeast(1f)
    Box(
        Modifier.fillMaxWidth().height(88.dp).clip(RoundedCornerShape(28.dp)).background(colors.surfaceVariant).onSizeChanged { width = it.width }
            .semantics { contentDescription = text; onClick("Stop") { onDone(); true } }
            .draggable(rememberDraggableState { x = (x + it).coerceIn(0f, far) }, Orientation.Horizontal, onDragStopped = { speed ->
                if (x > far * 0.75f || x > far * 0.3f && speed > 1500) { x = far; onDone() }
                animate(x, 0f) { v, _ -> x = v }
            }), Alignment.CenterStart,
    ) {
        Text(text, Modifier.fillMaxWidth().padding(start = 84.dp, end = 16.dp), color = colors.onSurfaceVariant.copy(alpha = 1 - (x / far).coerceIn(0f, 1f)), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Box(Modifier.offset { IntOffset(x.toInt() + 8.dp.roundToPx(), 0) }.size(72.dp).clip(RoundedCornerShape(22.dp)).background(colors.primaryContainer), Alignment.Center) { Icon(painterResource(R.drawable.close), null, Modifier.size(30.dp), tint = colors.onPrimaryContainer) }
    }
}

@Composable
private fun ColumnScope.Solve(app: App, r: Ring, task: Task, onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var solved by remember { mutableIntStateOf(0) }
    var p by remember { mutableStateOf(problem(task)) }
    var typed by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var touched by remember { mutableIntStateOf(0) }
    // Leiser zum Rechnen. Schläft man dabei ein, wird es wieder laut.
    LaunchedEffect(touched) { app.ringer.quiet(true); delay(20_000); app.ringer.quiet(false); delay(20_000); onBack() }
    DisposableEffect(Unit) { onDispose { app.ringer.quiet(false) } }
    fun type(k: Char) { touched++; wrong = false; if (typed.length < 4) typed += k }
    fun ok() {
        touched++
        if (typed.toIntOrNull() != p.answer) { wrong = typed.isNotEmpty(); typed = ""; return }
        typed = ""
        if (++solved >= task.count) app.ringer.stop(r) else p = problem(task)
    }
    Text("${solved + 1} of ${task.count}", Modifier.padding(top = 10.dp), color = colors.onSurfaceVariant)
    Spacer(Modifier.weight(0.4f))
    Text(p.text, fontSize = 46.sp, lineHeight = 52.sp, fontWeight = FontWeight.Bold)
    Text(typed.ifEmpty { if (wrong) "Not right, try again" else "?" }, Modifier.padding(top = 8.dp).semantics { contentDescription = "Answer $typed" }, color = if (wrong) colors.error else if (typed.isEmpty()) colors.outline else colors.primary, fontSize = if (wrong) 22.sp else 46.sp, lineHeight = 54.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.weight(0.4f))
    Column(Modifier.fillMaxWidth().height(320.dp), Arrangement.spacedBy(8.dp)) {
        listOf("123", "456", "789").forEach { row -> Row(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(8.dp)) { row.forEach { k -> Key("$k", Modifier.weight(1f)) { type(k) } } } }
        Row(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Key("", Modifier.weight(1f), R.drawable.erase) { touched++; typed = typed.dropLast(1) }
            Key("0", Modifier.weight(1f)) { type('0') }
            Key("OK", Modifier.weight(1f), onClick = ::ok)
        }
    }
}
