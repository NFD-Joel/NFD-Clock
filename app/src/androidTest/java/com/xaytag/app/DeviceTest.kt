package com.xaytag.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.AudioManager
import android.os.PowerManager
import android.provider.AlarmClock
import android.util.SizeF
import android.view.View
import android.widget.FrameLayout
import androidx.core.content.edit
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import com.xaytag.app.core.*
import com.xaytag.app.data.Widgets
import com.xaytag.app.data.local
import com.xaytag.app.data.ms
import com.xaytag.app.ring.Engine
import com.xaytag.app.ring.Ring
import com.xaytag.app.ui.clock
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context: Context = inst.targetContext
    private val app = context.applicationContext as App
    private val store = app.store
    private val device = UiDevice.getInstance(inst)
    private val shots = File(context.filesDir, "shots").apply { mkdirs() }
    private val center = context.getSystemService(NotificationManager::class.java)
    private val work = DayOfWeek.entries.take(5).toSet()

    @get:Rule val onFailure = object : TestWatcher() {
        override fun failed(e: Throwable?, d: Description) { device.takeScreenshot(File(shots, "FAIL-${d.methodName}.png")) }
    }

    private fun <T> main(work: () -> T): T {
        var out: Result<T>? = null
        inst.runOnMainSync { out = runCatching(work) }
        return out!!.getOrThrow()
    }
    private fun sh(c: String) = device.executeShellCommand(c)

    @Before fun setUp() {
        device.wakeUp(); sh("wm dismiss-keyguard"); device.pressHome()
        sh("cmd uimode night no"); sh("settings put system time_12_24 24")
        sh("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
        main { wipe() }
    }
    @After fun tidy() { main { wipe() }; sh("cmd uimode night no") }
    private fun wipe() {
        app.ringer.rings.toList().forEach(app.ringer::stop)
        store.snoozed.keys.toList().forEach { store.snooze(it, null) }
        store.change { Data(settings = Settings(country = "PY")) }
        store.keepDays(null)
        store.state.edit { remove("evening"); putLong("last", System.currentTimeMillis()) }
        center.cancelAll()
    }

    private fun waitFor(what: String, tries: Int = 60, ok: () -> Boolean) {
        repeat(tries) { if (ok()) return else Thread.sleep(250) }
        throw broken(what)
    }
    private fun launch(action: String? = null) {
        context.startActivity(Intent(context, AppActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        obj("Settings"); device.waitForIdle()
    }
    private fun shot(name: String) { device.waitForIdle(1500); Thread.sleep(700); device.takeScreenshot(File(shots, "$name.png")) }
    private fun find(text: String): UiObject2? = device.findObject(By.text(text).pkg(context.packageName)) ?: device.findObject(By.desc(text).pkg(context.packageName))
    private fun obj(text: String): UiObject2 { repeat(40) { find(text)?.let { return it }; Thread.sleep(200) }; throw broken("'$text' nicht gefunden") }
    private fun field(): UiObject2 { repeat(40) { device.findObject(By.clazz("android.widget.EditText").pkg(context.packageName))?.let { return it }; Thread.sleep(200) }; throw broken("Textfeld") }
    /** Bild gleich hier, denn nach dem Test ist schon aufgeräumt. */
    private fun broken(what: String): AssertionError { device.takeScreenshot(File(shots, "FAIL-at-${what.filter { it.isLetterOrDigit() }.take(30)}.png")); return AssertionError(what) }
    private fun slide(text: String) { val b = device.wait(androidx.test.uiautomator.Until.findObject(By.desc(text).pkg(context.packageName)), 10_000)?.visibleBounds ?: throw broken(text); device.swipe(b.left + 80, b.centerY(), b.right - 30, b.centerY(), 25); Thread.sleep(500) }
    private fun gone(text: String) = waitFor("'$text' noch da") { find(text) == null }
    private fun tap(text: String) { repeat(4) { try { obj(text).click(); device.waitForIdle(1500); return } catch (_: StaleObjectException) {} } }
    private fun starts(text: String): UiObject2 { repeat(40) { device.findObject(By.textStartsWith(text).pkg(context.packageName))?.let { return it }; Thread.sleep(200) }; throw broken("'$text…' nicht gefunden") }
    private fun note(tag: String? = null, title: String): Notification? = center.activeNotifications.firstOrNull { (tag == null || it.tag == tag) && it.notification.extras.getString("android.title") == title }?.notification
    private fun press(n: Notification, text: String) = n.actions.first { it.title.contains(text) }.actionIntent.send()

    private fun seed() = main {
        val old = 1000L
        store.change {
            it.copy(
                alarms = listOf(
                    Alarm("work", LocalTime.of(6, 0), work, label = "Work", color = "teal", skipFree = true, modified = old), Alarm("sat", LocalTime.of(8, 30), setOf(DayOfWeek.SATURDAY), label = "Soccer", color = "orange", modified = old),
                    Alarm("nap", LocalTime.of(14, 15), label = "Nap", on = false, modified = old), Alarm("bus", LocalTime.of(5, 45), work, label = "Bus", color = "violet", modified = old, on = false),
                ),
                timers = listOf(Timer("bread", "Bread", 2_700_000).start(System.currentTimeMillis() - 900_000), Timer("tea", "Tea", 240_000), Timer("eggs", "", 420_000).start(System.currentTimeMillis()).pause(System.currentTimeMillis() + 100_000)),
                cities = listOf("Europe/Berlin", "Asia/Tokyo", "America/New_York", "Asia/Kolkata"),
            )
        }
    }

    private fun door(action: String?, extras: android.os.Bundle, method: String = "add") = context.contentResolver.call(android.net.Uri.parse("content://${context.packageName}.klaus"), method, action, extras)!!
    private fun undoKlaus(r: android.os.Bundle) = door(null, android.os.Bundle().apply { putString("undo", r.getString("undo")) }, "undo")
    private fun showKlaus(r: android.os.Bundle) = context.startActivity(Intent("com.xaytag.app.SHOW", android.net.Uri.fromParts("klaus", r.getString("id"), null)).setClassName(context.packageName, "com.xaytag.app.AppActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    /** Jede andere App wird abgewiesen, hier die Shell. */
    private fun stranger(action: String): String = inst.uiAutomation.executeShellCommandRwe("content call --uri content://${context.packageName}.klaus --method add --arg $action --extra title:s:Fremd").let { p -> p[1].close(); android.os.ParcelFileDescriptor.AutoCloseInputStream(p[0]).use { it.readBytes() }; android.os.ParcelFileDescriptor.AutoCloseInputStream(p[2]).use { String(it.readBytes()) } }
    @Test fun klausEntersDirectly() {
        assertTrue("SecurityException" in stranger("android.intent.action.SET_ALARM")); val a0 = main { app.store.data.alarms.size }
        fun b(vararg p: Pair<String, Any>) = android.os.Bundle().apply { p.forEach { (k, v) -> if (v is Int) putInt(k, v) else if (v is Long) putLong(k, v) else putString(k, v as String) } }
        val t = door(android.provider.AlarmClock.ACTION_SET_TIMER, b("android.intent.extra.alarm.LENGTH" to 600)); assertTrue(main { app.store.data.timers.any { it.running && it.total == 600_000L } }); assertTrue(t.getString("title")!!.startsWith("Timer 10")); showKlaus(t); shot("60-klaus-timer"); undoKlaus(t); assertTrue(main { app.store.data.timers.none { "timer:${it.id}" == t.getString("id") } })
        val day = java.time.LocalDate.now().plusDays(3)
        val a = door(android.provider.AlarmClock.ACTION_SET_ALARM, b("android.intent.extra.alarm.HOUR" to 6, "android.intent.extra.alarm.MINUTES" to 30, "com.xaytag.DATE" to day.toEpochDay())); val n = main { app.store.data.alarms.first { "alarm:${it.id}" == a.getString("id") } }
        assertEquals(java.time.LocalTime.of(6, 30), n.time); assertEquals(day, n.date); assertTrue(n.on && !n.repeats); assertTrue(a.getString("text")!!.startsWith("Rings in")); showKlaus(a); shot("61-klaus-wecker"); undoKlaus(a); assertEquals(a0, main { app.store.data.alarms.size })
        assertNull(door(android.provider.AlarmClock.ACTION_SET_ALARM, b()).getString("id"))
    }

    @Test fun look() {
        seed()
        for (mode in listOf("light", "dark")) {
            sh("cmd uimode night ${if (mode == "dark") "yes" else "no"}"); Thread.sleep(800)
            launch(); obj("06:00"); shot("01-alarms-$mode")
            tap("06:00"); obj("Save"); shot("02-edit-$mode"); tap("Back")
            tap("Timers"); obj("Pause"); shot("03-timers-$mode")
            tap("New timer"); tap("1"); tap("2"); tap("0"); tap("0"); shot("04-new-timer-$mode"); device.pressBack(); obj("Timers")
            tap("World"); obj("Berlin"); shot("05-world-$mode")
            tap("Settings"); obj("Appearance"); shot("06-settings-$mode")
            device.swipe(500, 1900, 500, 500, 30); Thread.sleep(600); shot("07-settings-more-$mode")
        }
    }

    @Test fun createEditSkipDelete() {
        launch(); obj("No alarm set"); tap("New alarm")
        obj("OK"); shot("10-time"); tap("OK")
        obj("07:00"); starts("Rings t")
        field().text = "Work"
        DayOfWeek.entries.take(5).forEach { tap(it.name.lowercase().replaceFirstChar { c -> c.uppercase() }) }
        obj("Holidays in Paraguay"); tap("teal"); tap("Task to turn it off"); tap("Easy math, 2 problems"); shot("11-edit-new"); tap("Save")
        val a = main { store.data.alarms.single() }
        assertEquals(work, a.days); assertEquals("Work", a.label); assertEquals(Task.EASY, a.task); assertEquals("teal", a.color); assertTrue(a.on)
        starts("Rings in"); obj("Work · Mon to Fri")
        // Android weiß vom nächsten Klingeln
        assertEquals(a.next(LocalDateTime.now(), store::free)!!.ms(), context.getSystemService(AlarmManager::class.java).nextAlarmClock.triggerTime)
        obj("07:00").click(700); obj("1 selected"); shot("12-selected"); tap("Skip next"); starts("Skips"); shot("13-skipped"); tap("Don't skip"); gone("Don't skip")
        tap("07:00 Work"); waitFor("nicht aus") { !main { store.data.alarms.single().on } }; tap("Undo"); waitFor("nicht zurück") { main { store.data.alarms.single().on } }
        // Halb Geändertes geht nicht still verloren
        tap("07:00"); field().text = "Job"; tap("Back"); tap("Continue"); obj("Job"); tap("Save"); obj("Job · Mon to Fri")
        tap("07:00"); tap("Delete"); gone("07:00"); tap("Undo"); obj("07:00")
    }

    /** Echter Wecker bei ausgeschaltetem Bildschirm: Vollbild, Ton, Schlummern, Stopp. */
    @Test fun ringsWithScreenOff() {
        val at = LocalDateTime.now().plusSeconds(70).withSecond(0).withNano(0)
        main { store.put(listOf(Alarm("w", at.toLocalTime(), at.toLocalDate().let { setOf(it.dayOfWeek) }, label = "Wake up", rise = 0, snooze = 5))) }
        sh("locksettings set-disabled false"); device.sleep(); Thread.sleep(1500)
        assertFalse(context.getSystemService(PowerManager::class.java).isInteractive)
        waitFor("klingelt nicht", 400) { main { app.ringer.rings.isNotEmpty() } }
        assertTrue("zu spät", System.currentTimeMillis() - at.ms() < 5000)
        waitFor("Bildschirm bleibt dunkel") { context.getSystemService(PowerManager::class.java).isInteractive }
        obj("Wake up"); obj("Snooze 5 min"); shot("20-ring-light")
        val audio = context.getSystemService(AudioManager::class.java)
        waitFor("kein Weckerton") { audio.activePlaybackConfigurations.any { it.audioAttributes.usage == android.media.AudioAttributes.USAGE_ALARM } }
        tap("Snooze 5 min")
        waitFor("nicht still") { audio.activePlaybackConfigurations.none { it.audioAttributes.usage == android.media.AudioAttributes.USAGE_ALARM } }
        val until = main { store.snoozed["w"] }!!; assertTrue(until - System.currentTimeMillis() in 290_000..300_000)
        assertNotNull(note("w", "Wake up"))
        // Der Wecker kommt nach dem Schlummern wieder, hier mit vorgezogener Zeit
        main { store.snooze("w", System.currentTimeMillis() + 3000) }
        waitFor("kommt nicht wieder") { main { app.ringer.rings.isNotEmpty() } }
        device.wakeUp(); starts("Wake up"); slide("Swipe to stop")
        waitFor("nicht aus") { main { app.ringer.rings.isEmpty() } }
        assertTrue(main { store.snoozed.isEmpty() && store.data.alarms.single().on })
        waitFor("Meldung bleibt") { note(null, "Wake up") == null }
    }

    @Test fun mathTask() {
        main { store.put(listOf(Alarm("m", LocalTime.of(6, 0), work, label = "Monday", task = Task.HARD, rise = 0))); app.ringer.add(listOf(Ring("m", false, System.currentTimeMillis()))) }
        // In der Meldung gibt es keinen Stopp, sonst wäre die Aufgabe umsonst
        waitFor("keine Meldung") { note(null, "Monday") != null }; assertEquals(listOf("Snooze"), note(null, "Monday")!!.actions.map { "${it.title}" })
        context.startActivity(Intent(context, AppActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        slide("Swipe, then solve")
        obj("1 of 3"); assertEquals("shown", note(null, "Monday")!!.channelId); tap("1"); tap("OK"); obj("Not right, try again")
        repeat(3) { n ->
            obj("${n + 1} of 3")
            val text = device.findObject(By.text(java.util.regex.Pattern.compile("\\d+ × \\d+ \\+ \\d+"))).text
            val (x, y, z) = Regex("\\d+").findAll(text).map { it.value.toInt() }.toList()
            "${x * y + z}".forEach { k ->
                // Die getippte Zahl steht oben noch einmal, gemeint ist die Taste unten.
                device.findObjects(By.text("$k").pkg(context.packageName)).maxBy { it.visibleBounds.top }.click(); Thread.sleep(250)
            }
            if (n == 1) shot("21-math")
            assertTrue(main { app.ringer.rings.isNotEmpty() })
            tap("OK")
        }
        waitFor("nicht aus") { main { app.ringer.rings.isEmpty() } }
    }

    @Test fun timers() {
        launch(); tap("Timers"); tap("New timer"); field().text = "Pasta"
        tap("4"); tap("Start")
        obj("Pause"); waitFor("keine Meldung") { note(null, "Pasta") != null }
        assertTrue(note(null, "Pasta")!!.extras.getBoolean("android.chronometerCountDown"))
        waitFor("klingelt nicht") { main { app.ringer.rings.any { it.timer } } }
        obj("+1 min"); obj("4 s timer"); shot("22-timer-ring"); tap("+1 min")
        waitFor("nicht still") { main { app.ringer.rings.isEmpty() } }
        val t = main { store.data.timers.single() }; assertTrue(t.running); assertTrue(t.left(System.currentTimeMillis()) in 50_000..60_000)
        press(note(null, "Pasta")!!, "Pause"); waitFor("läuft weiter") { !main { store.data.timers.single().running } }
        obj("Resume"); tap("Reset"); obj("0:04")
        // Mehrere zugleich, das Klingeln eines Timers trifft nur ihn
        tap("New timer"); tap("5 min"); tap("New timer"); tap("10 min"); obj("2 running"); shot("23-timers")
    }

    @Test fun stopwatch() {
        launch(); tap("Stopwatch"); tap("Start"); repeat(3) { Thread.sleep(500L + it * 300); tap("Lap") }
        obj("Lap 3"); obj("Fastest"); waitFor("keine Meldung") { note(null, "Stopwatch") != null }
        tap("Stop"); obj("Continue"); shot("24-stopwatch"); waitFor("Meldung bleibt") { note(null, "Stopwatch") == null }
        tap("Reset"); obj("Ready"); tap("Undo"); obj("Lap 3")
    }

    @Test fun worldClock() {
        launch(); tap("World"); tap("Add city"); field().text = "germ"; tap("Berlin"); starts("Berlin")
        obj("Berlin added"); tap("Add city"); field().text = "tok"; tap("Tokyo"); obj("Tokyo"); assertEquals(2, main { store.data.cities.size })
        obj("Berlin").click(700); tap("Remove"); gone("Berlin"); tap("Undo"); obj("Berlin")
    }

    /** Freie Tage und die Warnung am Abend, mit einem gespielten Kalender. */
    @Test fun calendar() {
        sh("pm grant ${context.packageName} com.xaytag.calendar.permission.FREE_DAYS")
        val today = LocalDate.now()
        main { store.set { it.copy(calendar = true) } }
        runBlocking { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { app.engine.evening() } }
        assertEquals(LocalTime.of(6, 15), main { store.days!![today.plusDays(1)]!!.first })
        val n = note(null, "Early start tomorrow")!!; assertTrue("06:15" in n.extras.getString("android.text")!!)
        press(n, "05:15"); waitFor("kein Wecker") { main { store.data.alarms.isNotEmpty() } }
        main { store.data.alarms.single() }.let { assertEquals(today.plusDays(1).atTime(5, 15), it.next(LocalDateTime.now()) { false }) }
        waitFor("Meldung bleibt") { note(null, "Early start tomorrow") == null }
        // Jetzt klingelt vorher etwas, also keine Warnung mehr
        runBlocking { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { app.engine.evening() } }; assertNull(note(null, "Early start tomorrow"))
        // Übermorgen bis in fünf Tagen ist frei
        main { store.put(listOf(Alarm("daily", LocalTime.of(0, 1), DayOfWeek.entries.toSet(), skipFree = true, label = "Daily"))) }
        val next = main { store.alarm("daily")!!.next(today.plusDays(1).atTime(12, 0), store::free) }; assertEquals(today.plusDays(6), next!!.toLocalDate())
        launch(); tap("Settings"); device.swipe(500, 1900, 500, 700, 30); obj("Warn about early events"); shot("25-calendar")
    }

    @Test fun fromOtherApps() {
        fun send(i: Intent) = context.startActivity(i.setPackage(context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        send(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, 5).putExtra(AlarmClock.EXTRA_MINUTES, 20).putExtra(AlarmClock.EXTRA_MESSAGE, "Flight").putExtra(AlarmClock.EXTRA_SKIP_UI, true))
        obj("05:20"); obj("Flight"); obj("Save"); assertTrue("von selbst gestellt", main { store.data.alarms.isEmpty() })
        send(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, 90)); obj("1 min 30 s"); assertTrue(main { store.data.timers.isEmpty() })
        send(Intent(AlarmClock.ACTION_SHOW_ALARMS)); obj("New alarm")
    }

    /** Verpasst, mitten im Klingeln beendet, Uhr umgestellt, Sicherung zurückgeholt. */
    @Test fun hardCases() {
        val now = System.currentTimeMillis()
        val hour = local(now - 3_600_000)
        assumeTrue(hour.toLocalDate() == LocalDate.now())
        main {
            store.change { it.copy(alarms = listOf(Alarm("old", hour.toLocalTime().withSecond(0).withNano(0), date = hour.toLocalDate(), label = "Too late", modified = 1000), Alarm("live", LocalTime.of(3, 0), work, label = "Still ringing", modified = 1000))) }
            store.state.edit { putLong("last", now - 2 * 3_600_000); putLong("ringing:live", now - 60_000) }
            app.engine.fire()
        }
        assertNotNull(note("old", "Too late")); assertFalse(main { store.alarm("old")!!.on })
        assertEquals(listOf("live"), main { app.ringer.rings.map { it.id } })
        main { app.ringer.stop(app.ringer.rings.single()); app.engine.fire() }; assertTrue(main { app.ringer.rings.isEmpty() })
        // Uhr eine Stunde vor: der Timer behält seine Restzeit
        main {
            store.change { it.copy(timers = listOf(Timer("t", "", 600_000).start(System.currentTimeMillis()))) }
            store.state.edit { putLong("offset", store.state.getLong("offset", 0) - 3_600_000) }
            app.engine.clockChanged()
            assertTrue("${store.timer("t")!!.left(System.currentTimeMillis())}", store.timer("t")!!.left(System.currentTimeMillis()) in 4_190_000..4_200_000)
        }
        val file = File(context.filesDir, "b.json").apply { writeText(Json.write(main { store.data }.map())) }
        main { store.change { Data() } }
        assertEquals("Restored 2 alarms, 1 timer", runBlocking { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { store.restore(android.net.Uri.fromFile(file)) } })
        runBlocking { store.flush() }
        assertEquals(2, readData(Json.read(File(context.createDeviceProtectedStorageContext().filesDir, "clock.json").readText())).alarms.size)
        file.writeText("{\"app\":\"x\"}"); assertTrue(runCatching { runBlocking { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { store.restore(android.net.Uri.fromFile(file)) } } }.isFailure)
    }

    @Test fun widget() {
        seed(); main { store.snooze("nap", System.currentTimeMillis() + 300_000) }
        val d = context.resources.displayMetrics.density
        for (mode in listOf("light", "dark")) for ((w, h) in listOf(374 to 225, 374 to 100, 180 to 225)) {
            val c = context.createConfigurationContext(android.content.res.Configuration(context.resources.configuration).apply { uiMode = if (mode == "dark") 0x21 else 0x11 })
            val rows = main { Widgets.rows(store, LocalDateTime.now()) }
            val bmp = main {
                val v = Widgets.view(app, rows, SizeF(w.toFloat(), h.toFloat()), LocalDate.now()).apply(c, FrameLayout(c))
                // Ohne Startbildschirm läuft die Uhr nicht von selbst
                listOf(R.id.clock, R.id.date).forEach { v.findViewById<android.widget.TextClock>(it).refreshTime() }
                val pw = (w * d).toInt(); val ph = (h * d).toInt()
                v.measure(View.MeasureSpec.makeMeasureSpec(pw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(ph, View.MeasureSpec.EXACTLY)); v.layout(0, 0, pw, ph)
                Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
            }
            File(shots, "30-widget-$mode-${w}x$h.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}

/** Von scripts/device-test.sh vor dem Neustart: ein Wecker in wenigen Minuten. */
@RunWith(AndroidJUnit4::class)
class RebootSeed {
    @Test fun seed() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("reboot") != null)
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext.applicationContext as App
        val at = LocalDateTime.now().plusSeconds(270).withSecond(0).withNano(0)
        inst.runOnMainSync { app.store.change { Data(listOf(Alarm("boot", at.toLocalTime(), date = at.toLocalDate(), label = "After restart", rise = 0, modified = 1000))) } }
        runBlocking { app.store.flush() }
        println("Wecker ${clock(app, at.toLocalTime())}")
    }
}
