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
import com.hydro.reedance.widget.ReviewWidgets
class MainActivity: ComponentActivity() {
    private lateinit var appModel: AppModel
    private val pendingSong = mutableStateOf<String?>(null)
    /** Song language whose Review the home-screen widget asked to open. */
    private val pendingReview = mutableStateOf<String?>(null)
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
        // Test builds: how smoothly each page draws, in logcat (`[frames]`, FrameMonitor.kt).
        FrameMonitor.attach(this)
        // The debuggable build runs several times slower than the real app (ART neither optimises it nor applies
        // Baseline Profiles), which feels like laggy taps and stuck scrolling: say so once, so speed is judged on fastDemo.
        if(savedInstanceState == null && FrameMonitor.debuggable(this)) com.hydro.reedance.data.Notices.show(
            "این نسخهٔ دیباگه و چند برابر کندتر از نسخهٔ واقعیه. برای سنجیدن سرعت، fastDemo رو بساز. / " +
                "This debug build is several times slower than the real app. Build fastDemo to judge speed.",
            com.hydro.reedance.data.NoticeKind.INFO)
        appModel = model
        // The system splash (plain blue) leaves with the first frame: the app draws the same blue under it (BrandSplash
        // after signing in, a blue page before Setup), so the second layer follows at once. No exit-animation listener:
        // with one, core-splashscreen re-applies the splash theme's window settings on Android 12+ when it hands the
        // splash over, which turned decorFitsSystemWindows back on and took the app out of edge-to-edge (the second
        // splash and Setup no longer reached behind the status and navigation bars).
        splash.setKeepOnScreenCondition { false }
        // Android 13+ remembers a splash theme an app once chose (an earlier test build chose a logo theme that no
        // longer exists, so its stale resource id could give the first layer another colour): always the manifest's
        // plain #0090FF one. Takes effect from the next launch.
        if(android.os.Build.VERSION.SDK_INT >= 33) runCatching { splashScreen.setSplashScreenTheme(android.content.res.Resources.ID_NULL) }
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
