package com.xaytag.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.xaytag.app.data.Notices
import com.xaytag.app.data.Store
import com.xaytag.app.data.Widgets
import com.xaytag.app.ring.Engine
import com.xaytag.app.ring.Ringer

/** Läuft auch vor dem ersten Entsperren nach einem Neustart. Deshalb hier nichts benutzen, was dann noch verschlüsselt ist. */
class App : Application(), Application.ActivityLifecycleCallbacks {
    lateinit var store: Store private set
    lateinit var ringer: Ringer private set
    lateinit var engine: Engine private set
    private var visible = 0

    override fun onCreate() {
        super.onCreate()
        store = Store(this)
        Notices.channels(this)
        ringer = Ringer(this)
        engine = Engine(this, store, ringer)
        store.onChanged = { engine.plan(); Notices.running(this); Widgets.later(this) }
        engine.fire()
        registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) { if (visible++ == 0) engine.refresh() }
    override fun onActivityStopped(activity: Activity) {
        visible--
        if (visible <= 0 && !activity.isChangingConfigurations) store.backup()
    }

    override fun onActivityCreated(activity: Activity, state: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, out: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
