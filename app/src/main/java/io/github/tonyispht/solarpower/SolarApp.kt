package io.github.tonyispht.solarpower

import android.app.Application

class SolarApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
    }
}
