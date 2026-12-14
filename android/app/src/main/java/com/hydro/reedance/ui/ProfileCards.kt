package com.hydro.reedance.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Local builds have no verified entitlement provider; never imply that a purchase succeeded. */
@Composable internal fun ProfileMembershipCard(onUpgrade: () -> Unit, clickableCard: Boolean = false) {
    Surface(Modifier.fillMaxWidth().then(if(clickableCard) Modifier.clickable(onClick = onUpgrade) else Modifier),
        shape = GroupedCardShape, color = Blue, contentColor = Color.White) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppIcon(UiIcons.CrownFilled, null, Modifier.size(32.dp), tint = Color.White)
                Text(tr("عضویت پریمیوم", "Premium membership"), style = MaterialTheme.typography.titleLarge)
            }
            Text(tr("با پریمیوم، فراتر یاد بگیر.", "Take your learning further with Premium."))
            PressButton(onUpgrade, Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = InsetControlShape,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Deep)) {
                Text(tr("تهیهٔ پریمیوم", "Get Premium"))
            }
            Text(tr("خرید اشتراک هنوز فعال نیست.", "Membership checkout is not available yet."), style = MaterialTheme.typography.bodySmall)
        }
    }
}
