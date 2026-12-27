package com.xaytag.app.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import com.xaytag.app.R
import com.xaytag.app.core.SILENT
import com.xaytag.app.ring.OWN_SOUNDS
import com.xaytag.app.ring.Player

fun soundName(c: Context, s: String): String = when {
    s == SILENT -> "Silent, only vibration"
    else -> OWN_SOUNDS.firstOrNull { it.first == s }?.second ?: fileName(c, Uri.parse(s)) ?: "Sound from your phone"
}

private fun fileName(c: Context, uri: Uri): String? = runCatching {
    c.contentResolver.query(uri, arrayOf("_display_name"), null, null, null)?.use { if (it.moveToFirst()) it.getString(0)?.substringBeforeLast('.') else null } ?: RingtoneManager.getRingtone(c, uri)?.getTitle(c)
}.getOrNull()

/** Antippen spielt den Klang gleich vor. */
@Composable
fun SoundPicker(model: ClockModel, now: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val context = LocalContext.current
    val player = remember { Player(context.applicationContext) }
    var chosen by remember { mutableStateOf(now) }
    DisposableEffect(Unit) { onDispose { player.stop() } }
    fun choose(s: String) { chosen = s; if (s == SILENT) player.stop() else player.play(s, 0, false) }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }; choose("$uri") }
    }
    val phone = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) r.data?.let { IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java) }?.let { choose("$it") }
    }
    AlertDialog(
        onDismiss, { TextButton({ onDismiss(); onPick(chosen) }) { Text("OK") } }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } }, title = { Text("Sound") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                @Composable fun row(value: String, name: String) = Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { choose(value) }.semantics { selected = value == chosen }.padding(8.dp, 13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), color = if (value == chosen) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Unspecified)
                    if (value == chosen) Icon(painterResource(R.drawable.check), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                }
                OWN_SOUNDS.forEach { row(it.first, it.second) }
                row(SILENT, soundName(context, SILENT))
                if (chosen != SILENT && OWN_SOUNDS.none { it.first == chosen }) row(chosen, soundName(context, chosen))
                TextButton({
                    player.stop()
                    val i = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false)
                    runCatching { phone.launch(i) }.onFailure { model.message = Message("Your phone has no sound list") }
                }) { Text("Sounds of this phone") }
                TextButton({ player.stop(); runCatching { file.launch(arrayOf("audio/*")) }.onFailure { model.message = Message("Android's file picker is not available") } }) { Text("Your own audio file") }
            }
        },
    )
}
