package com.example.remindercenter

import android.app.Application
import com.example.remindercenter.reminder.Reminders

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Reminders.install(this)
    }
}
