package com.hydro.reedance.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydro.reedance.R
import com.hydro.reedance.domain.PremiumEntitlement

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

/** One Premium benefit: its badge colour and glyph and its Persian line. */
private data class PremiumBenefit(val icon: Int, val color: Color, val text: String)

private val premiumBenefits = listOf(
    PremiumBenefit(UiIcons.HeadphonesFilled, UiTint.Blue, "دسترسی به همهٔ آهنگ‌های پریمیوم"),
    PremiumBenefit(UiIcons.ChalkboardFilled, UiTint.Purple, "آموزش کامل همهٔ آهنگ‌ها"),
    PremiumBenefit(UiIcons.FilmFilled, UiTint.Indigo, "دسترسی کامل به فیلم‌ها و انیمیشن‌های ری‌ویو"),
    PremiumBenefit(UiIcons.BookmarkFilled, UiTint.Pink, "نشان‌گذاری نامحدود"),
    PremiumBenefit(UiIcons.VolumeFilled, UiTint.Teal, "پخش در پس‌زمینه"),
)

/**
 * Premium, as a bottom sheet over the page that asked for it (a locked song, film or topic, Settings' floating lyrics,
 * the account tab), in the account tab's grouped look: the crown badge and state, the benefits as badge rows, the two
 * plans, the purchase button and SnappPay. Always Persian and right to left, whatever the app language, so every user
 * can follow the plans and the payment. Local builds have no verified store: nothing here implies a purchase succeeded.
 */
@Composable internal fun PremiumSheet(onDismiss: () -> Unit) {
    CompositionLocalProvider(LocalFa provides true, LocalLayoutDirection provides LayoutDirection.Rtl) {
        ReedanceBottomSheet(onDismissRequest = onDismiss) {
            // Again inside: the sheet is its own window.
            CompositionLocalProvider(LocalFa provides true, LocalLayoutDirection provides LayoutDirection.Rtl) { PremiumSheetContent() }
        }
    }
}

@Composable private fun PremiumSheetContent() {
    val colors = MaterialTheme.colorScheme
    val active by PremiumEntitlement.active.collectAsStateWithLifecycle()
    var quarterly by rememberSaveable { mutableStateOf(true) }
    var confirm by remember { mutableStateOf(false) }
    val period = if(quarterly) "سه‌ماهه" else "ماهیانه"
    val price = if(quarterly) "۵۶۰٬۰۰۰" else "۲۸۰٬۰۰۰"
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        // The crown, the name and the state.
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            IconBadge(UiIcons.CrownFilled, UiTint.Amber, 64.dp)
            Text("ری‌دنس پریمیوم", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(if(active) "اشتراکت فعال است؛ همهٔ امکانات برایت باز است." else "با موسیقی، بی‌مرز یاد بگیر",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
            Text(if(active) "فعال" else "غیرفعال", Modifier.clip(CircleShape)
                .background((if(active) UiTint.Green else UiTint.Gray).copy(alpha = .16f)).padding(horizontal = 10.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelMedium, color = if(active) UiTint.Green else colors.onSurfaceVariant)
        }
        // What Premium opens.
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GroupedSectionTitle("امکانات پریمیوم")
            GroupedCard {
                premiumBenefits.forEachIndexed { index, benefit ->
                    if(index > 0) GroupedDivider()
                    GroupedRow(benefit.icon, benefit.color, benefit.text, chevron = false, trailing = {
                        AppIcon(UiIcons.CheckFilled, null, Modifier.size(18.dp), tint = if(active) UiTint.Green else colors.primary)
                    })
                }
            }
        }
        if(!active) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GroupedSectionTitle("انتخاب طرح")
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PremiumPlan("ماهیانه", "۲۸۰٬۰۰۰", "اشتراک یک‌ماهه", !quarterly, Modifier.weight(1f)) { quarterly = false }
                    PremiumPlan("سه‌ماهه", "۵۶۰٬۰۰۰", "یک ماه رایگان", quarterly, Modifier.weight(1f),
                        savings = "۲۸۰٬۰۰۰ تومان صرفه‌جویی") { quarterly = true }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PressButton({ confirm = true }, Modifier.fillMaxWidth().heightIn(min = 54.dp), shape = InsetControlShape,
                    colors = ButtonDefaults.buttonColors(containerColor = UiTint.Amber, contentColor = Color.Black)) {
                    AppIcon(UiIcons.CrownFilled, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("خرید اشتراک $period · $price تومان", style = MaterialTheme.typography.titleMedium)
                }
                Text("پرداخت در این نسخه فعال نیست.", Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            SnappPayCard()
        }
    }
    if(confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("خرید اشتراک پریمیوم") },
        text = { Text("طرح $period · $price تومان\nپرداخت هنوز فعال نیست و مبلغی دریافت نمی‌شود.") },
        confirmButton = { PressTextButton({ confirm = false }) { Text("متوجه شدم") } }
    )
}

/** A plan card: its name, the price in toman, a line under it and (for three months) the saving; amber when chosen. */
@Composable private fun PremiumPlan(title: String, price: String, detail: String, selected: Boolean, modifier: Modifier,
    savings: String? = null, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = GroupedCardShape
    Surface(modifier.fillMaxHeight().heightIn(min = 132.dp).clip(shape).selectable(selected, role = Role.RadioButton, onClick = onSelect),
        shape = shape, color = if(selected) UiTint.Amber.copy(alpha = .12f) else colors.surface,
        border = BorderStroke(if(selected) 2.dp else 1.dp, if(selected) UiTint.Amber else colors.outlineVariant)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                if(selected) AppIcon(UiIcons.CheckFilled, null, Modifier.size(18.dp), tint = UiTint.Amber)
            }
            Text(price, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Black))
            Text("تومان", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            if(savings != null) Text(savings, Modifier.clip(CircleShape).background(UiTint.Green.copy(alpha = .14f))
                .padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall, color = UiTint.Green)
            Spacer(Modifier.weight(1f))
            Text(detail, style = MaterialTheme.typography.labelMedium, color = if(selected) colors.onSurface else colors.onSurfaceVariant)
        }
    }
}

/** Informational only: SnappPay installments as a grouped card; it does not start a checkout. */
@Composable private fun SnappPayCard() {
    val colors = MaterialTheme.colorScheme
    GroupedCard {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(shape = NestedTileShape, color = Color.White, border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .5f))) {
                Image(painterResource(R.drawable.snapppay_wordmark), contentDescription = null, modifier = Modifier.size(52.dp).padding(8.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("خرید قسطی با اسنپ‌پی", style = MaterialTheme.typography.titleMedium)
                Text("هزینهٔ اشتراک را به‌جای پرداخت یکجا، در چند قسط بپرداز.", style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            }
        }
    }
}
