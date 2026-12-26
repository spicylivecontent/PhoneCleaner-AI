package com.phonecleaner.ai

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import com.phonecleaner.ai.adb.RestJob

/** Owns the view model, so work goes on when the screens are closed. */
class App : Application(), ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
    override val viewModelStore = ViewModelStore()
    override val defaultViewModelProviderFactory: ViewModelProvider.Factory
        get() = ViewModelProvider.AndroidViewModelFactory.getInstance(this)

    override fun onCreate() {
        super.onCreate()
        instance = this
        com.phonecleaner.ai.adb.AdbManager.init(this)
        com.phonecleaner.ai.shizuku.ShizukuManager.init(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (started++ == 0) RestJob.cancel(this@App)
            }

            override fun onActivityStopped(activity: Activity) {
                if (--started == 0) RestJob.schedule(this@App)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    private var started = 0

    /** True while one of the app's screens is showing. */
    val visible get() = started > 0

    companion object {
        lateinit var instance: App
            private set
    }
}
