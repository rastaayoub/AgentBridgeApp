package com.agent.bridge

import android.app.Application
import timber.log.Timber

class AgentBridgeApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
    }
}
