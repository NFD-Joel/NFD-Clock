package com.xaytag.app.ring

import android.content.Context
import android.content.Intent
import android.content.res.AssetFileDescriptor
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.xaytag.app.App
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.Notices

/** Etwas, das gerade klingelt. */
data class Ring(val id: String, val timer: Boolean, val at: Long)

/** Alles, was gerade klingelt. Der Reihe nach, Wecker vor Timern. */
class Ringer(private val app: App) {
    var rings by mutableStateOf<List<Ring>>(emptyList()); private set
    private val hand = Handler(Looper.getMainLooper())
    private val player = Player(app)
    private var playing: Ring? = null
    private val wake = app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nfd:ring").apply { setReferenceCounted(false) }

    /** Ist der Weckbildschirm gerade zu sehen? */
    var visible = false; private set
    /** War er für dieses Klingeln schon da? Dann holt ihn die Einschalttaste nicht immer wieder hervor. */
    var seen = false; private set
    fun visible(on: Boolean) {
        if (visible == on) return
        visible = on
        if (on) seen = true
        rings.firstOrNull()?.let { Notices.ring(app, it) }
    }

    fun add(new: List<Ring>) {
        app.store.state.edit { new.forEach { putLong("ringing:${it.id}", it.at) } }
        rings = (rings.filter { r -> new.none { it.id == r.id } } + new).sortedWith(compareBy({ it.timer }, { it.at }))
        update()
    }

    private fun drop(r: Ring) {
        app.store.state.edit { remove("ringing:${r.id}") }
        rings = rings.filter { it.id != r.id }
        update()
    }

    fun stop(r: Ring) {
        app.store.state.edit { remove("tries:${r.id}") }
        if (r.timer) app.store.timer(r.id)?.let { app.store.time(it.reset()) }
        drop(r)
    }

    fun snooze(r: Ring) {
        val a = app.store.alarm(r.id) ?: return stop(r)
        if (a.snooze == 0) return
        app.store.snooze(r.id, System.currentTimeMillis() + a.snooze * 60_000L)
        drop(r)
    }

    fun more(r: Ring) {
        app.store.timer(r.id)?.let { app.store.time(it.more(System.currentTimeMillis())) }
        drop(r)
    }

    /** Leiser, solange jemand rechnet. */
    fun quiet(on: Boolean) { player.low = on }

    private fun update() {
        val r = rings.firstOrNull()
        if (r?.id != playing?.id) {
            playing = r
            seen = visible
            hand.removeCallbacksAndMessages(null)
            player.stop()
            if (r != null) {
                wake.acquire(70 * 60_000L)
                val a = app.store.alarm(r.id).takeIf { !r.timer }
                if (a != null) player.play(a.sound, a.rise, a.vibrate) else player.play(app.store.settings.timerSound, 5, true)
                Log.i("NFD", "klingelt ${if (r.timer) "Timer" else "Wecker"}")
                hand.postDelayed({ unheard(r) }, app.store.settings.quietAfter * 60_000L)
            } else if (wake.isHeld) wake.release()
        }
        val service = Intent(app, RingService::class.java)
        // Startet der Dienst gerade erst, beendet er sich gleich selbst. Sonst stürzt Android die App ab.
        if (r == null) { if (RingService.up) app.stopService(service) }
        // Auch ohne Dienst klingelt es weiter, dann nur mit der Meldung.
        else runCatching { app.startForegroundService(service) }.onFailure { Log.e("NFD", "Dienst", it); Notices.ring(app, r) }
    }

    /** Niemand hat reagiert: noch dreimal schlummern, danach eine Nachricht. */
    private fun unheard(r: Ring) {
        val a = app.store.alarm(r.id).takeIf { !r.timer }
        val tries = app.store.state.getInt("tries:${r.id}", 0)
        if (a != null && a.snooze > 0 && tries < 3) {
            app.store.state.edit { putInt("tries:${r.id}", tries + 1) }
            snooze(r)
        } else {
            Notices.missed(app, a?.label?.ifBlank { "Alarm" } ?: "Timer finished", r.at, r.id)
            stop(r)
        }
    }
}

/** Spielt den Klang über die Weckerlautstärke, langsam lauter. */
class Player(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val vibrator = context.getSystemService(Vibrator::class.java)
    private val hand = Handler(Looper.getMainLooper())
    private val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(sound).build()
    private var media: MediaPlayer? = null
    private var since = 0L
    private var rise = 0
    var low = false
    val playing get() = media?.isPlaying == true

    fun play(name: String, rise: Int, vibrate: Boolean) {
        stop()
        this.rise = rise; low = false; since = SystemClock.elapsedRealtime()
        if (name != SILENT) {
            audio.requestAudioFocus(focus)
            open(name)
            step()
        }
        // Ohne Ton muss er sich wenigstens bemerkbar machen.
        if (vibrate || name == SILENT) {
            val effect = VibrationEffect.createWaveform(longArrayOf(0, 500, 700, 500, 1300), 0)
            if (Build.VERSION.SDK_INT >= 33) vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM)) else @Suppress("DEPRECATION") vibrator.vibrate(effect, sound)
        }
    }

    /** Fremde Klänge fehlen vielleicht oder sind vor dem Entsperren nicht lesbar. Dann der eigene, der ist immer da. */
    private fun open(name: String) {
        val own = OWN_SOUNDS.firstOrNull { it.first == name }?.third
        val made = runCatching { start(own, name) }.recoverCatching { Log.w("NFD", "Klang geht nicht, nehme den eigenen", it); start(R.raw.morning, "") }
        media = made.onFailure { Log.e("NFD", "Kein Ton", it) }.getOrNull()
    }

    private fun start(raw: Int?, uri: String): MediaPlayer {
        val m = MediaPlayer()
        try {
            m.setAudioAttributes(sound)
            if (raw != null) context.resources.openRawResourceFd(raw).use { f: AssetFileDescriptor -> m.setDataSource(f.fileDescriptor, f.startOffset, f.length) } else m.setDataSource(context, Uri.parse(uri))
            m.isLooping = true
            m.setVolume(0f, 0f)
            m.setOnErrorListener { _, _, _ -> if (media === m) { m.release(); media = null; if (raw == null) open(OWN_SOUNDS[0].first) }; true }
            m.prepare()
            m.start()
            return m
        } catch (e: Exception) { m.release(); throw e }
    }

    private fun step() {
        val m = media ?: return
        val part = if (rise == 0) 1f else ((SystemClock.elapsedRealtime() - since) / (rise * 1000f)).coerceAtMost(1f)
        // Im Gespräch nur leise, damit niemand taub wird.
        val call = audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION
        val v = (0.03f + 0.97f * part * part) * (if (call) 0.12f else if (low) 0.3f else 1f)
        runCatching { m.setVolume(v, v) }
        hand.postDelayed(::step, 250)
    }

    fun stop() {
        hand.removeCallbacksAndMessages(null)
        media?.let { runCatching { it.stop() }; it.release() }
        media = null
        vibrator.cancel()
        audio.abandonAudioFocusRequest(focus)
    }
}

/** Eigene Klänge aus scripts/tones.py. */
val OWN_SOUNDS = listOf(Triple("morning", "Morning", R.raw.morning), Triple("marimba", "Marimba", R.raw.marimba), Triple("bell", "Bell", R.raw.bell), Triple("classic", "Classic beep", R.raw.classic))
