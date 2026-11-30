package com.hydro.reedance.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.launch
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hydro.reedance.R
import com.hydro.reedance.data.AppModel

private data class IntroPage(val art: Int, val title: String, val detail: String)

@Composable internal fun Setup(model: AppModel) {
    OnboardingScreen(model::completeOnboarding)
}

@Composable internal fun OnboardingScreen(onComplete: () -> Unit) {
    val pages = listOf(
        IntroPage(R.drawable.uicon_lyrics,
            tr("با آهنگ زبان یاد بگیر", "Learn with music"),
            tr("هم‌زمان با پخش آهنگ، متن و ترجمه را دنبال کن.", "Follow the lyrics and translation as the song plays.")),
        IntroPage(R.drawable.uicon_review,
            tr("واژه‌ها را تمرین کن", "Make new words stick"),
            tr("واژه‌های تازه را ذخیره کن، مرور کن و خودت را بسنج.", "Save new words, review them, and test yourself.")),
        IntroPage(R.drawable.uicon_globe,
            tr("فرهنگ پشت واژه‌ها", "Discover the culture behind the words"),
            tr("شناخت فرهنگ و زندگی مردم کمک می‌کند اصطلاح‌ها را بهتر بفهمی.", "Knowing how people live and speak helps you understand their expressions.")),
        IntroPage(R.drawable.uicon_original,
            tr("معنیِ واقعیِ ترانه", "Understand what the lyrics really say"),
            tr("بعضی ترانه‌ها عبارت‌های رکیک دارند. معنی و لحن اصلی را یاد بگیر تا بدانی کجا نباید از آن‌ها استفاده کنی.", "Some songs use crude language. Learn what it means and how it sounds so you know when not to use it."))
    )
    val pager = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    val blue = Color(0xFF4C73B3)
    val panel = Color(0xFF181A20)
    val ink = Color(0xFFF4F5F8)
    val reducedMotion = LocalReducedMotion.current
    Column(Modifier.fillMaxSize().background(blue).statusBarsPadding().displayCutoutPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            repeat(pages.size) { index ->
                Box(Modifier.weight(1f).height(3.dp).background(
                    Color.White.copy(alpha = if(index <= pager.currentPage) 1f else .35f), CircleShape))
            }
        }
        HorizontalPager(state = pager, modifier = Modifier.weight(.54f).fillMaxWidth()) { index ->
            BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center) {
                if(index == 0) {
                    Image(painterResource(R.drawable.onboarding_music), null,
                        Modifier.heightIn(max = 480.dp).fillMaxHeight().widthIn(max = 400.dp)
                            .clip(RoundedCornerShape(32.dp)))
                } else {
                    val badgeSize = (minOf(maxHeight, maxWidth) * .65f).coerceAtMost(206.dp)
                    Box(Modifier.size(badgeSize).background(Color(0xFFD7E8FF), CircleShape),
                        contentAlignment = Alignment.Center) {
                        Icon(painterResource(pages[index].art), null, Modifier.size(badgeSize * .47f), tint = Color(0xFF243E6E))
                    }
                }
            }
        }

        // Keep the panel and its CTA outside the pager and out of the text scroll area.
        val stepIndex = pager.settledPage
        val page = pages[stepIndex]
        val last = stepIndex == pages.lastIndex
        Surface(Modifier.fillMaxWidth().weight(.46f), shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
            color = panel, contentColor = ink) {
            Column(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                key(stepIndex) {
                    Column(Modifier.weight(1f).widthIn(max = 440.dp).fillMaxWidth().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                        val step = stepIndex + 1
                        Text(tr("$step از ${pages.size}", "$step of ${pages.size}"),
                            style = MaterialTheme.typography.labelMedium, color = Color(0xFFBCD5FF))
                        Text(page.title, style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        Text(page.detail, style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center, color = Color(0xFFC5CAD6))
                    }
                }
                PressButton(onClick = {
                    if(!pager.isScrollInProgress) {
                        if(last) onComplete()
                        else scope.launch {
                            if(reducedMotion) pager.scrollToPage(stepIndex + 1)
                            else pager.animateScrollToPage(stepIndex + 1)
                        }
                    }
                }, modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth().heightIn(min = 48.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = ink, contentColor = panel)) {
                    Text(if(last) tr("شروع یادگیری", "Start learning") else tr("ادامه", "Continue"))
                }
            }
        }
    }
}
