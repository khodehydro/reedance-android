package com.hydro.reedance.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hydro.reedance.R
import com.hydro.reedance.domain.ServerFeatures

/**
 * Setup before the app. While the app has a server it is the account ([AccountSignIn]): the setup mascot rises onto
 * the sheet, the mobile number and the SMS code, then the account's short welcome. **Without a server** (the first
 * releases, [ServerFeatures.Account] off) the app asks nothing: the same blue with the mascot, one line about what the
 * app is, and «شروع» — nothing was deleted, the account stage simply is not offered.
 *
 * [onFinished] runs when the welcome is done; the app opens then.
 *
 * Always light (the brand blue over the white sheet), whatever the app's theme. The system bars' icons are set by
 * ReedanceApp with the rest of the bars.
 */
@Composable internal fun Setup(showWelcome: Boolean, onFinished: () -> Unit) {
    MaterialTheme(colorScheme = GroupedLightColors) {
        if(ServerFeatures.Account) AccountSignIn(onSignedIn = onFinished, intro = showWelcome)
        else GuestWelcome(onFinished)
    }
}

/**
 * The first launch without an account: the mascot on the brand blue, what the app is in one line, and one button that
 * opens the app. Deliberately one screen — there is nothing to fill in, so nothing to ask.
 */
@Composable private fun GuestWelcome(onFinished: () -> Unit) {
    val brand = colorResource(R.color.reedance_splash_background)
    Box(Modifier.fillMaxSize().background(brand).windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Image(painterResource(R.drawable.reedance_setup_mascot), null, Modifier.height(168.dp))
            Spacer(Modifier.height(26.dp))
            Text(tr("به ری‌دنس خوش آمدی", "Welcome to Reedance"), style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Black, color = Color.White, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            Text(tr("موسیقی گوش کن، واژه‌هاش رو نگه دار و هر وقت خواستی برگرد.",
                    "Play the music, keep the words, come back whenever you like."),
                style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = .88f),
                textAlign = TextAlign.Center)
            Spacer(Modifier.height(30.dp))
            PressButton(onFinished, Modifier.fillMaxWidth().heightIn(min = 54.dp), shape = InsetControlShape,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = brand)) {
                Text(tr("شروع", "Start"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}
