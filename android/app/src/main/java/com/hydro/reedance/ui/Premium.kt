package com.hydro.reedance.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import com.hydro.reedance.R
import com.hydro.reedance.account.AccountServices
import com.hydro.reedance.account.InviteStats
import com.hydro.reedance.account.refreshInvites
import com.hydro.reedance.domain.InviteRewardDays
import com.hydro.reedance.domain.PremiumEntitlement
import com.hydro.reedance.domain.inviteRewardDaysLeft
import kotlinx.coroutines.CancellationException

/** Never compose hidden text/actions: blur is presentation, not access control.
 * Placeholder bars also work below API 31, where Compose's blur is unsupported. */
@Composable internal fun PremiumPreview() {
    Panel {
        Column(Modifier.fillMaxWidth().then(if(android.os.Build.VERSION.SDK_INT >= 31) Modifier.blur(7.dp) else Modifier), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(.8f, 1f, .65f).forEach { width ->
                Box(Modifier.fillMaxWidth(width).height(16.dp).clip(DetailShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .15f)))
            }
        }
        Text(tr("ادامهٔ آموزش با اشتراک", "More learning with a subscription"), style = MaterialTheme.typography.labelMedium)
    }
}

/**
 * The lyrics' Premium invitation: after every sixth line, at most three times in one song, and never for a learner who
 * already has a subscription. Small on purpose — a nudge between the lines, not an ad that takes the page over.
 */
internal const val LyricPromoEvery = 6
internal const val LyricPromoLimit = 3

/** True for the line after which the invitation goes: lines 6, 12 and 18 of the list (0-based: 5, 11, 17). */
internal fun lyricPromoAfterLine(index: Int): Boolean =
    (index + 1) % LyricPromoEvery == 0 && (index + 1) / LyricPromoEvery <= LyricPromoLimit

/** One compact Premium card between two lyric lines; tapping it opens the subscription sheet. */
@Composable internal fun LyricPremiumPromo(openPremium: () -> Unit) {
    val label = tr("پریمیوم ری‌دنس", "Reedance Premium")
    Surface(onClick = openPremium, modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        shape = GroupedCardShape, color = PremiumGold.copy(alpha = .14f)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(PremiumGold), contentAlignment = Alignment.Center) {
                AppIcon(UiIcons.CrownFilled, null, Modifier.size(20.dp), tint = Color.White)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(tr("همهٔ آهنگ‌ها و تمرین‌ها باز می‌شن", "Every song and practice, unlocked"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(tr("دیدن", "See"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = PremiumGold)
        }
    }
}

/**
 * Premium, as a bottom sheet over the page that asked for it (a locked song, film or topic, Settings' floating lyrics,
 * the account tab), in the setup's look like the share dialog: the brand blue card with the setup mascot and its
 * floating sky, the name and one line, two plain plan rows, the blue purchase button (SnappPay as a small note) and the
 * invite reward. No feature list. Always Persian and right to left, whatever the app language, so every user can follow
 * the plans and the payment. Local builds have no verified store: nothing here implies a purchase succeeded.
 */
@Composable internal fun PremiumSheet(onDismiss: () -> Unit) {
    CompositionLocalProvider(LocalFa provides true, LocalLayoutDirection provides LayoutDirection.Rtl) {
        ReedanceBottomSheet(onDismissRequest = onDismiss) {
            // Again inside: the sheet is its own window.
            CompositionLocalProvider(LocalFa provides true, LocalLayoutDirection provides LayoutDirection.Rtl) { PremiumSheetContent() }
        }
    }
}

/** The setup mascot's proportions (`logo3_setup`): flat at the bottom, so it stands on the card's lower edge. */
private const val PremiumMascotAspect = 480f / 465f

@Composable private fun PremiumSheetContent() {
    val colors = MaterialTheme.colorScheme
    val brand = colorResource(R.color.reedance_splash_background)
    val active by PremiumEntitlement.active.collectAsStateWithLifecycle()
    var quarterly by rememberSaveable { mutableStateOf(true) }
    var confirm by remember { mutableStateOf(false) }
    val period = if(quarterly) "سه‌ماهه" else "ماهیانه"
    val price = if(quarterly) "۵۶۰٬۰۰۰" else "۲۸۰٬۰۰۰"
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // The brand card: the floating sky and the setup mascot standing on its lower edge.
        Box(Modifier.fillMaxWidth().clip(GroupedCardShape).background(brand), contentAlignment = Alignment.BottomCenter) {
            FloatingSky(Modifier.matchParentSize())
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(26.dp))
                Image(painterResource(R.drawable.reedance_setup_mascot), null, Modifier.width(96.dp).aspectRatio(PremiumMascotAspect))
            }
        }
        // The name (with the crown) and one line, or the active state.
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppIcon(UiIcons.CrownFilled, null, Modifier.size(22.dp), tint = UiTint.Amber)
                Text("ری‌دنس پریمیوم", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black)
            }
            if(active) Text("اشتراکت فعاله", Modifier.clip(CircleShape).background(UiTint.Green.copy(alpha = .14f))
                .padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge, color = UiTint.Green)
            else Text("با موسیقی، بی‌مرز یاد بگیر", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center)
        }
        if(!active) {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PremiumPlan("سه‌ماهه", "۵۶۰٬۰۰۰", "یه ماه رایگان", quarterly, brand) { quarterly = true }
                PremiumPlan("ماهیانه", "۲۸۰٬۰۰۰", null, !quarterly, brand) { quarterly = false }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PressButton({ confirm = true }, Modifier.fillMaxWidth().heightIn(min = 54.dp), shape = InsetControlShape,
                    colors = ButtonDefaults.buttonColors(containerColor = brand, contentColor = Color.White)) {
                    // No server yet: the price stays in the plan rows above, the button says the truth.
                    Text(if(com.hydro.reedance.domain.ServerFeatures.PremiumPurchase) "خرید اشتراک $period · $price تومان"
                        else "خرید اشتراک $period · به‌زودی",
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                // Payment isn't live; SnappPay installments are only mentioned, and only the three-month plan has them.
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    if(quarterly) {
                        Image(painterResource(R.drawable.snapppay_wordmark), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(if(quarterly) "امکان خرید قسطی با اسنپ‌پی · پرداخت در این نسخه فعال نیست."
                        else "خرید قسطی فقط برای طرح سه‌ماهه‌ست · پرداخت در این نسخه فعال نیست.", style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                }
            }
        }
        // Invitations need the account server (domain/ServerFeatures.kt): hidden, not removed.
        if(com.hydro.reedance.domain.ServerFeatures.Invites) InviteRewardSection()
    }
    if(confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("خرید اشتراک پریمیوم") },
        text = { Text("طرح $period · $price تومان\nپرداخت هنوز فعال نیست و مبلغی دریافت نمی‌شه.") },
        confirmButton = { PressTextButton({ confirm = false }) { Text("متوجه شدم") } }
    )
}

/** A plan as one plain row: a radio dot, its name (and an optional note), the price; a blue edge and wash when chosen. */
@Composable private fun PremiumPlan(title: String, price: String, note: String?, selected: Boolean, accent: Color, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = InsetControlShape
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(shape)
        .background(if(selected) accent.copy(alpha = .08f) else colors.surface)
        .border(if(selected) 2.dp else 1.dp, if(selected) accent else colors.outlineVariant.copy(alpha = .7f), shape)
        .selectable(selected, role = Role.RadioButton, onClick = onSelect).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(22.dp).clip(CircleShape).border(2.dp, if(selected) accent else colors.outline, CircleShape),
            contentAlignment = Alignment.Center) {
            if(selected) Box(Modifier.size(12.dp).clip(CircleShape).background(accent))
        }
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if(note != null) Text(note, Modifier.clip(CircleShape).background(UiTint.Green.copy(alpha = .14f))
            .padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall, color = UiTint.Green)
        Spacer(Modifier.weight(1f))
        Text("$price تومان", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    }
}

/**
 * Free Premium with invites: three days for every friend who installs Reedance and signs in with the user's code (the
 * server grants them; see [extendInviteReward]). Shows the days still running and the code with Copy / Share.
 */
@Composable private fun InviteRewardSection() {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val repository = remember(context) { AccountServices.repository(context) }
    val session by repository.session.collectAsStateWithLifecycle()
    val stats by produceState<InviteStats?>(null, session) {
        value = session?.let {
            try { repository.refreshInvites(it) } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { null }
        }
    }
    val until by PremiumEntitlement.inviteRewardUntil.collectAsStateWithLifecycle()
    val left = inviteRewardDaysLeft(until, System.currentTimeMillis())
    val days = appNumber(InviteRewardDays)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GroupedSectionTitle("پریمیوم رایگان با دعوت")
        GroupedCard {
            // One row: the reward, the gift days still running (or how it works) and the successful invites.
            GroupedRow(UiIcons.Gift, UiTint.Orange, "$days روز پریمیوم برای هر دعوت موفق",
                subtitle = if(left > 0) "پریمیوم هدیه: ${appNumber(left)} روز دیگه" else "دوستت با کد تو وارد بشه، پریمیوم می‌گیری.",
                value = stats?.let { "${appNumber(it.confirmed)} دعوت" } ?: if(session == null) null else "…", chevron = false)
            // Always signed in here (the app is entered through Setup's account step); the code with Copy / Share.
            if(session != null) {
                GroupedDivider()
                val code = stats?.code
                val copied = "کد دعوت کپی شد."
                val shareText = inviteShareText(code, fa = true)
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(InsetControlShape).background(colors.surfaceContainerHigh)
                        .clickable(enabled = code != null, role = Role.Button, onClickLabel = copied) {
                            if(code != null) { clipboard.setText(AnnotatedString(code)); com.hydro.reedance.data.Notices.show(copied, com.hydro.reedance.data.NoticeKind.SUCCESS, UiIcons.Copy) }
                        }, contentAlignment = Alignment.Center) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(code ?: "········", style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold, letterSpacing = 3.sp))
                        }
                    }
                    PressButton({
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, shareText), "Reedance"))
                    }, Modifier.heightIn(min = 48.dp), enabled = code != null, shape = InsetControlShape) {
                        AppIcon(UiIcons.ShareFilled, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("دعوت")
                    }
                }
            }
        }
        if(repository.isTest) Text("آزمایشی: تا وصل شدن سرور، دعوتی شمرده نمی‌شه و روز هدیه‌ای فعال نمی‌شه.",
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}
