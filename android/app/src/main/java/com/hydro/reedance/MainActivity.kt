package com.hydro.reedance

import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import com.hydro.reedance.account.AccountServices
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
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
import com.hydro.reedance.widget.ReviewWidgets
class MainActivity: ComponentActivity() {
    private lateinit var appModel: AppModel
    private val pendingSong = mutableStateOf<String?>(null)
    /** Song language whose Review the home-screen widget asked to open. */
    private val pendingReview = mutableStateOf<String?>(null)
    override fun onCreate(savedInstanceState: Bundle?) {
        // The splash is plain blue before the first sign-in (Setup's mascot is then the first picture) and shows the
        // mascot (logo3_splash) on every launch after it. The account is read synchronously from private preferences.
        val account = AccountServices.repository(this)
        // Below Android 12 the library draws the splash from the activity's theme here.
        if(Build.VERSION.SDK_INT < 31 && account.session.value != null) setTheme(R.style.Theme_Reedance_Starting_Logo)
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Android 13+ draws it before the app starts: the system keeps the chosen theme for the next launches.
        if(Build.VERSION.SDK_INT >= 33) lifecycleScope.launch {
            account.session.map { it != null }.distinctUntilChanged().collect { signedIn ->
                runCatching { splashScreen.setSplashScreenTheme(if(signedIn) R.style.Theme_Reedance_Starting_Logo else Resources.ID_NULL) }
            }
        }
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
        pendingReview.value = if(savedInstanceState == null) ReviewWidgets.reviewLanguage(intent)
            else savedInstanceState.getString("pendingWidgetReview")
        setContent {
            ReedanceApp(model, shortcutSong = pendingSong.value, onShortcutHandled = { id ->
                if(pendingSong.value == id) pendingSong.value = null
            }, reviewRequest = pendingReview.value, onReviewHandled = { language ->
                if(pendingReview.value == language) pendingReview.value = null
            })
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        SongShortcut.songId(intent)?.let { pendingSong.value = it }
        ReviewWidgets.reviewLanguage(intent)?.let { pendingReview.value = it }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pendingShortcutSong", pendingSong.value)
        outState.putString("pendingWidgetReview", pendingReview.value)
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
    override fun onStop() {
        if(::appModel.isInitialized) appModel.onBackground()
        super.onStop()
    }

}
