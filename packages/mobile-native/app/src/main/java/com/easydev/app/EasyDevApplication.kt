package com.easydev.app

import android.app.Application
import com.easydev.app.work.Notifications

class EasyDevApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // First, so crashes anywhere below are recorded for the next launch.
        runCatching { CrashHandler.install(this) }
        runCatching { Notifications.ensureChannel(this) }
    }
}
