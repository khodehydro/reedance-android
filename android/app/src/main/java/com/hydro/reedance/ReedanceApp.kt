package com.hydro.reedance

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.Looper
import com.hydro.reedance.install.EntitlementRuntime

/**
 * The process: the subscription is judged here, synchronously, before any screen, widget or the player asks for it
 * (PREMIUM_ACCESS_ANDROID_FA.md §7.4), so Premium content never shows for a moment and then locks.
 *
 * It also writes the app's diagnostic lines to logcat (AppLog, tag `Reedance`): start, every activity's lifecycle,
 * memory warnings from the system and, in the demo builds, a heartbeat every 10 s from the main thread with the memory
 * in use. The last heartbeat before a crash shows how long the app ran and whether memory was running out; a gap in
 * the heartbeats means the main thread was stuck.
 */
class ReedanceApp : Application() {
    private val main = Handler(Looper.getMainLooper())
    private var started = 0
    private var beats = 0L
    private val heartbeat = object : Runnable {
        override fun run() {
            beats++
            AppLog.i("alive", "${beats * HEARTBEAT_MS / 1000}s ${memory()}")
            main.postDelayed(this, HEARTBEAT_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        // First: a crash anywhere after this (a screen, a timer, a background job) is kept and offered on the next launch.
        CrashLog.install(this)
        AppLog.i("app", "start ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) ${BuildConfig.BUILD_TYPE} @${BuildConfig.GIT_COMMIT}, " +
            "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${memory()}")
        // The crash kept from the last run, in full, so it can be read from logcat too.
        CrashLog.pending(this)?.let { AppLog.long("crash", "last crash (kept from the previous run)", it) }
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private fun log(activity: Activity, event: String) = AppLog.i("activity", "${activity.javaClass.simpleName} $event")
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) =
                log(activity, if(savedInstanceState == null) "created" else "re-created (restored state)")
            override fun onActivityStarted(activity: Activity) {
                log(activity, "started")
                if(started++ == 0 && BuildConfig.DEMO_BUILD) { beats = 0; main.postDelayed(heartbeat, HEARTBEAT_MS) }
            }
            override fun onActivityResumed(activity: Activity) = log(activity, "resumed")
            override fun onActivityPaused(activity: Activity) = log(activity, "paused")
            override fun onActivityStopped(activity: Activity) {
                log(activity, "stopped")
                if(--started <= 0) { started = 0; main.removeCallbacks(heartbeat) }
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) =
                log(activity, if(activity.isChangingConfigurations) "destroyed (configuration change)" else "destroyed")
        })
        EntitlementRuntime.start(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        AppLog.w("app", "trim memory, level $level, ${memory()}")
    }

    private fun memory(): String {
        val runtime = Runtime.getRuntime()
        val used = (runtime.totalMemory() - runtime.freeMemory()) / MB
        return "heap ${used}/${runtime.maxMemory() / MB} MB, native ${Debug.getNativeHeapAllocatedSize() / MB} MB, " +
            "threads ${Thread.activeCount()}"
    }

    private companion object {
        const val HEARTBEAT_MS = 10_000L
        const val MB = 1024 * 1024
    }
}
