package com.hydro.reedance

import android.app.Application
import com.hydro.reedance.install.EntitlementRuntime

/**
 * The process: the subscription is judged here, synchronously, before any screen, widget or the player asks for it
 * (PREMIUM_ACCESS_ANDROID_FA.md §7.4), so Premium content never shows for a moment and then locks.
 */
class ReedanceApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // First: a crash anywhere after this (a screen, a timer, a background job) is kept and offered on the next launch.
        CrashLog.install(this)
        EntitlementRuntime.start(this)
    }
}
