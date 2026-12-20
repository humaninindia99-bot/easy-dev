package com.easydev.app

import android.app.Application
import com.easydev.app.work.Notifications

class EasyDevApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifications.ensureChannel(this)
    }
}
