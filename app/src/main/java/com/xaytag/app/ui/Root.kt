package com.xaytag.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xaytag.app.R
import com.xaytag.app.RingActivity
import com.xaytag.app.core.Alarm

@Composable
fun Root(model: ClockModel) {
    val snack = remember { SnackbarHostState() }
    val message = model.message
    LaunchedEffect(message) {
        if (message == null) return@LaunchedEffect
        val result = snack.showSnackbar(message.text, message.action.takeIf { message.undo != null }, duration = SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) message.undo?.invoke()
        if (model.message === message) model.message = null
    }
    val context = LocalContext.current
    val ringing = model.app.ringer.rings.isNotEmpty()
    LaunchedEffect(ringing) { if (ringing) context.startActivity(Intent(context, RingActivity::class.java)) }
    // Erst fragen, wenn der erste Wecker oder Timer da ist.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { model.check() }
    val used = model.store.data.alarms.isNotEmpty() || model.store.data.timers.isNotEmpty()
    LaunchedEffect(used) { if (used && Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) ask.launch(Manifest.permission.POST_NOTIFICATIONS) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
            when (val s = model.screen) {
                is Screen.Edit -> EditScreen(model, s)
                is Screen.NewTimer -> NewTimerScreen(model, s)
                Screen.AddCity -> AddCityScreen(model)
                Screen.Settings -> SettingsScreen(model)
                null -> Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) { when (model.tab) { Tab.ALARMS -> AlarmsTab(model); Tab.TIMERS -> TimersTab(model); Tab.WATCH -> WatchTab(model); Tab.WORLD -> WorldTab(model) } }
                    // Beide Leisten sind gleich hoch, damit beim Auswählen nichts verrutscht.
                    if (model.selected.isEmpty()) Actions { Tab.entries.forEach { t -> Action(t.icon, t.label, if (t == model.tab) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, t == model.tab) { model.show(t) } } }
                    else Actions {
                        val ids = model.selected
                        val red = MaterialTheme.colorScheme.error
                        Action(R.drawable.close, "${ids.size} selected", MaterialTheme.colorScheme.primary) { model.selected = emptySet() }
                        when (model.tab) {
                            Tab.ALARMS -> {
                                val list: List<Alarm> = model.alarms.filter { it.id in ids }
                                Action(R.drawable.skip, "Skip next") { model.skip(list) }
                                val on = list.any { it.on }
                                Action(R.drawable.alarm, if (on) "Turn off" else "Turn on") { model.switch(list, !on) }
                                Action(R.drawable.copy, "Copy") { model.copy(list) }
                                Action(R.drawable.trash, "Delete", red) { model.deleteAlarms(ids) }
                            }
                            Tab.TIMERS -> Action(R.drawable.trash, "Delete", red) { model.deleteTimers(ids) }
                            else -> Action(R.drawable.trash, "Remove", red) { model.deleteCities(ids) }
                        }
                    }
                }
            }
        }
        BackHandler(model.screen != null || model.selected.isNotEmpty(), model::back)
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(bottom = 76.dp))
    }
}

@Composable
fun MainHeader(model: ClockModel, title: String, sub: String) = Header(title, sub) { IconButton({ model.open(Screen.Settings) }) { Icon(painterResource(R.drawable.settings), "Settings") } }

@Composable
fun Plus(name: String, modifier: Modifier, onClick: () -> Unit) = Box(
    modifier.padding(16.dp).size(60.dp).clip(RoundedCornerShape(21.dp)).background(MaterialTheme.colorScheme.primaryContainer).clickable(onClick = onClick).semantics { contentDescription = name }, Alignment.Center,
) { Icon(painterResource(R.drawable.plus), null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }

/** Fläche einer Zeile, gewählt mit etwas Blau. */
@Composable
fun rowColor(on: Boolean) = MaterialTheme.colorScheme.run { if (on) primary.copy(alpha = 0.18f).compositeOver(surfaceContainerLow) else surfaceContainerLow }

/** Leere Ansicht: ein ruhiger Satz statt eines leeren Bildschirms. */
@Composable
fun Empty(text: String) = Box(Modifier.fillMaxSize().padding(36.dp, 0.dp, 36.dp, 90.dp), Alignment.Center) { Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }

/** Knopf in einer Karte, grau. */
@Composable
fun Soft(icon: Int?, name: String, modifier: Modifier = Modifier, active: Boolean = false, side: Int = 14, onClick: () -> Unit) = Row(
    modifier.heightIn(min = 46.dp).clip(RoundedCornerShape(14.dp)).background(if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = onClick).padding(side.dp, 8.dp), Arrangement.Center, Alignment.CenterVertically,
) {
    val c = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    if (icon != null) Icon(painterResource(icon), null, Modifier.size(20.dp), tint = c)
    Text(name, Modifier.padding(start = if (icon != null) 8.dp else 0.dp), color = c, style = MaterialTheme.typography.labelLarge, maxLines = 1)
}

/** Öffnet die passende Stelle in den Einstellungen von Android. */
fun fix(context: android.content.Context, t: Trouble) {
    val own = Uri.fromParts("package", context.packageName, null)
    val i = when {
        t == Trouble.NOTIFY -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        t == Trouble.SCREEN && Build.VERSION.SDK_INT >= 34 -> Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, own)
        else -> Intent(Settings.ACTION_SOUND_SETTINGS)
    }
    runCatching { context.startActivity(i) }.onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) } }
}
