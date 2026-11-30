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
    val ink = Color(0xFF18191C)
    val reducedMotion = LocalReducedMotion.current
    Column(Modifier.fillMaxSize().background(blue).statusBarsPadding().displayCutoutPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            repeat(pages.size) { index ->
                Box(Modifier.weight(1f).height(3.dp).background(
                    Color.White.copy(alpha = if(index <= pager.currentPage) 1f else .35f), CircleShape))
            }
        }
        HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth()) { index ->
            val page = pages[index]
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val artworkHeight = (maxHeight * .53f).coerceIn(100.dp, 480.dp)
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween) {
                    Box(Modifier.fillMaxWidth().height(artworkHeight).padding(horizontal = 20.dp),
                        contentAlignment = Alignment.Center) {
                        if(index == 0) {
                            Image(painterResource(R.drawable.onboarding_music), null,
                                Modifier.fillMaxHeight().widthIn(max = 400.dp).clip(RoundedCornerShape(32.dp)))
                        } else {
                            val badgeSize = (artworkHeight * .65f).coerceAtMost(206.dp)
                            Box(Modifier.size(badgeSize).background(Color(0xFFD7E8FF), CircleShape),
                                contentAlignment = Alignment.Center) {
                                Icon(painterResource(page.art), null, Modifier.size(badgeSize * .47f), tint = Color(0xFF243E6E))
                            }
                        }
                    }
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
                        color = Color.White, contentColor = ink) {
                        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            val step = index + 1
                            Text(tr("$step از ${pages.size}", "$step of ${pages.size}"),
                                style = MaterialTheme.typography.labelMedium, color = Color(0xFF3A5888))
                            Text(page.title, Modifier.widthIn(max = 440.dp), style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                            Text(page.detail, Modifier.widthIn(max = 440.dp), style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center, color = Color(0xFF535761))
                            val last = index == pages.lastIndex
                            PressButton(onClick = {
                                if(last) onComplete()
                                else scope.launch {
                                    if(reducedMotion) pager.scrollToPage(index + 1)
                                    else pager.animateScrollToPage(index + 1)
                                }
                            }, modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth().heightIn(min = 48.dp),
                                enabled = index == pager.settledPage && !pager.isScrollInProgress,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = ink, contentColor = Color.White)) {
                                Text(if(last) tr("شروع یادگیری", "Start learning") else tr("ادامه", "Continue"))
                            }
                        }
                    }
                }
            }
        }
    }
}
