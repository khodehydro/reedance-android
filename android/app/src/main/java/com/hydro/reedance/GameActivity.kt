package com.hydro.reedance

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.ui.GameDestination
import com.hydro.reedance.ui.GameKind
import com.hydro.reedance.ui.ReedanceApp

/**
 * Every game runs full screen in its own activity, opened from the Game hub: no app header, no floating menu,
 * system bars hidden (a swipe from the edge shows them for a moment), the screen kept on while it is open.
 */
abstract class GameActivity(private val game: Int): ComponentActivity() {
    private lateinit var model: AppModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if(android.os.Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        if(android.os.Build.VERSION.SDK_INT >= 29) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        hideSystemBars()
        model = ViewModelProvider(this, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass == AppModel::class.java)
                return AppModel(application, gamesOnly = true) as T
            }
        })[AppModel::class.java]
        setContent {
            ReedanceApp(model) {
                GameDestination(model, game, back = ::finish, premium = { setResult(RESULT_PREMIUM); finish() })
            }
        }
    }

    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if(hasFocus) hideSystemBars()
    }

    override fun onResume() {
        super.onResume()
        model.foregroundActivity(true)
    }

    override fun onPause() {
        model.foregroundActivity(false)
        super.onPause()
    }

    companion object {
        /** The game asked for Premium (word game with premium-only songs): the main activity opens it. */
        const val RESULT_PREMIUM = android.app.Activity.RESULT_FIRST_USER + 1

        fun intent(context: Context, game: Int): Intent = Intent(context, when(game) {
            GameKind.BOAT -> BoatGameActivity::class.java
            GameKind.SLICE -> SliceGameActivity::class.java
            else -> WordGameActivity::class.java
        })
    }
}

/** «واژه‌سازی»: the honeycomb word game with words from the downloaded songs. */
class WordGameActivity: GameActivity(GameKind.WORDS)

/** «قایق‌ران»: the boat game. */
class BoatGameActivity: GameActivity(GameKind.BOAT)

/** «شکار حروف»: the fruit-slicing letter game. */
class SliceGameActivity: GameActivity(GameKind.SLICE)
