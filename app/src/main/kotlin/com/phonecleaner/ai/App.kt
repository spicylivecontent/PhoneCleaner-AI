package com.phonecleaner.ai

import android.app.Application
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner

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
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
