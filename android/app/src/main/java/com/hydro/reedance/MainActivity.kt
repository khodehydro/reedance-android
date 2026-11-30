package com.hydro.reedance

import android.os.Bundle
import android.content.Intent
import androidx.compose.runtime.mutableStateOf
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.core.view.WindowCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.ViewModelProvider
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.ui.ReedanceApp
class MainActivity: ComponentActivity() {
    private lateinit var appModel: AppModel
    private val pendingSong = mutableStateOf<String?>(null)
    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if(android.os.Build.VERSION.SDK_INT >= 29) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        val model = ViewModelProvider(this)[AppModel::class.java]
        appModel = model
        splash.setKeepOnScreenCondition { !model.ready.value }
        pendingSong.value = if(savedInstanceState == null) SongShortcut.songId(intent)
            else savedInstanceState.getString("pendingShortcutSong")
        setContent {
            ReedanceApp(model, shortcutSong = pendingSong.value, onShortcutHandled = { id ->
                if(pendingSong.value == id) pendingSong.value = null
            })
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        SongShortcut.songId(intent)?.let { pendingSong.value = it }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pendingShortcutSong", pendingSong.value)
        super.onSaveInstanceState(outState)
    }
    override fun onResume() {
        super.onResume()
        if(::appModel.isInitialized) appModel.foregroundActivity(true)
    }
    override fun onPause() {
        if(::appModel.isInitialized) appModel.foregroundActivity(false)
        super.onPause()
    }
    override fun onStart() {
        super.onStart()
        if(::appModel.isInitialized) {
            appModel.recordVisit()
            androidx.core.app.NotificationManagerCompat.from(this).cancel(com.hydro.reedance.notifications.LearningReminders.NOTIFICATION)
        }
    }
    override fun onStop() {
        if(::appModel.isInitialized) { appModel.onBackground(); appModel.recordVisit() }
        super.onStop()
    }

}
