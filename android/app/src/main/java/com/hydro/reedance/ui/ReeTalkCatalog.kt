package com.hydro.reedance.ui

import com.hydro.reedance.account.AccountServices
import com.hydro.reedance.install.Update
import com.hydro.reedance.install.reeTalkUpdate
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.hydro.reedance.comments.ContentLikes
import com.hydro.reedance.comments.JalaliText
import com.hydro.reedance.comments.compactCount
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import com.hydro.reedance.comments.CommentServices
import com.hydro.reedance.comments.CommentThread
import com.hydro.reedance.comments.CommentThreadKind
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.gson.JsonParser
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.PremiumEntitlement
import com.hydro.reedance.domain.targetLanguageOf
import com.hydro.reedance.install.InstalledReeTalk
import com.hydro.reedance.install.ReeTalkInstaller
import com.hydro.reedance.install.ReeTalkPackSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ReeTalkTopic(val id: String, val fa: String, val en: String,
    val coverUrl: String, val premium: Boolean, val scenarios: List<ReeTalkScenario>)
internal data class ReeTalkScenario(val id: String, val fa: String, val en: String, val level: String,
    val coverUrl: String, val pack: ReeTalkPackSpec?, val premium: Boolean, val downloadListed: Boolean,
    val language: String, val stats: ReeTalkLearningStats,
    /** The total likes the catalog publishes (likes by others), when it has one. */
    val likeCount: Int? = null)

internal data class ReeTalkLearningStats(val words: Long, val grammar: Long, val phrases: Long, val turns: Long, val questions: Long)

internal suspend fun loadReeTalkTopics(context: Context, language: String): List<ReeTalkTopic> = withContext(Dispatchers.IO) {
    val catalog = context.assets.open("reetalk_catalog.json").bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
    if(catalog.getAsJsonArray("languages").none { it.asString == language }) return@withContext emptyList()
    val metadata = catalog.obj("scenarioMetadata")
    // Only the first `releasedTopicCount` seasons (t01…tNN) are published; later seasons stay in the catalog,
    // hidden everywhere (home chips, ReeTalk list, cover prefetch) until an update raises the number.
    val released = catalog.n("releasedTopicCount", Long.MAX_VALUE)
    catalog.a("topics").filter { (it.s("code").removePrefix("t").toLongOrNull() ?: Long.MAX_VALUE) <= released }.map { topic ->
        val topicEntry = catalog.obj("topicMetadata").obj("$language-${topic.s("code")}")
        ReeTalkTopic(topic.s("id"), topic.s("titleFa"), topic.s("titleEn"),
            topicEntry.s("coverUrl").ifBlank { topic.s("coverUrl") }, topic.s("access") == "paid",
            topic.a("scenarios").map { scenario ->
                val id = "$language-${topic.s("code")}-${scenario.s("code")}"
                val entry = metadata.obj(id)
                val stats = entry.obj("learningStats")
                val titleFa = entry.s("titleFa").ifBlank { scenario.s("titleFa") }
                // A URL alone is not a verified pack. Require its pinned size, hash and version.
                ReeTalkScenario(id, titleFa, entry.s("titleEn").ifBlank { titleFa },
                    entry.s("level"), entry.s("coverUrl"), entry.s("downloadUrl").takeIf { it.isNotBlank() }?.let { url ->
                        // Panel catalog names (packageVersion/packageSizeBytes/packageSha256) or the bundled ones.
                        val version = if(entry.has("packageVersion")) entry.n("packageVersion") else entry.n("contentVersionCode")
                        val bytes = if(entry.has("packageSizeBytes")) entry.n("packageSizeBytes") else entry.n("downloadBytes")
                        val sha = if(entry.has("packageSha256")) entry.s("packageSha256") else entry.s("downloadSha256")
                        if(version in 1..Int.MAX_VALUE.toLong() && bytes > 0 && sha.matches(Regex("[a-f0-9]{64}")))
                            ReeTalkPackSpec(id, topic.s("id"), language, url, bytes, sha, version.toInt()) else null
                    }, entry.s("access") == "paid", entry.s("downloadUrl").isNotBlank(), language,
                    ReeTalkLearningStats(stats.n("words", -1), stats.n("grammar", -1), stats.n("phrases", -1),
                        stats.n("turns", -1), stats.n("questions", -1)),
                    entry.get("likeCount")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt)
            })
    }
}

@Composable internal fun ReeTalkCatalogScreen(topics: List<ReeTalkTopic>, initialCategory: Int, exit: () -> Unit,
    openPremium: () -> Unit, pauseSong: () -> Unit, showDemoEntry: Boolean) {
    var categoryIndex by rememberSaveable { mutableIntStateOf(initialCategory) }
    var scenarioIndex by rememberSaveable { mutableIntStateOf(-1) }
    var showDemo by rememberSaveable { mutableStateOf(false) }
    // A lesson page has two sections: the dialogue reader and its comments (assets/comments_config.json).
    var section by rememberSaveable(categoryIndex, scenarioIndex) { mutableIntStateOf(0) }
    val subscribed by PremiumEntitlement.active.collectAsStateWithLifecycle()
    val category = topics.getOrNull(categoryIndex)
    val scenario = category?.scenarios?.getOrNull(scenarioIndex)
    val lockedCategory = category?.premium == true && !subscribed
    val lockedScenario = scenario?.premium == true && !subscribed
    if(lockedCategory || lockedScenario) {
        LaunchedEffect(lockedCategory, lockedScenario) {
            scenarioIndex = -1
            if(lockedCategory) categoryIndex = -1
            openPremium()
        }
        return
    }
    if(showDemo) {
        DialoguesScreen(pauseSong, -1, { showDemo = false }, openPremium)
        return
    }
    fun back() {
        when {
            section == 1 -> section = 0
            scenarioIndex >= 0 -> scenarioIndex = -1
            categoryIndex >= 0 -> categoryIndex = -1
            else -> exit()
        }
    }
    BackHandler { back() }
    val context = LocalContext.current.applicationContext
    val installer = remember(context) { ReeTalkInstaller(context) }
    val pack = scenario?.pack
    var installed by remember(pack) { mutableStateOf<InstalledReeTalk?>(null) }
    var checking by remember(pack) { mutableStateOf(pack != null) }
    LaunchedEffect(pack) {
        installed = if(pack == null) null else {
            try {
                installer.installed(pack)
            } catch(cancelled: CancellationException) {
                throw cancelled
            } catch(ignored: Exception) {
                null
            }
        }
        checking = false
    }
    val demo = remember(installed, scenario?.coverUrl) { installed?.toReader(scenario?.coverUrl.orEmpty()) }
    LaunchedEffect(demo?.id) { if(demo != null) pauseSong() }
    var paperIndex by rememberDialoguePreference("paper", 0, DialoguePaper.entries.indices)
    var dim by rememberDialogueToggle("dim", false)
    val commentsOn = remember(context) { CommentServices.config(context).enabledFor(CommentThreadKind.REETALK) }
    val commentThread = remember(scenario?.id, demo?.id) { (scenario?.id ?: demo?.id)?.let { CommentThread(CommentThreadKind.REETALK, it) } }
    val showSections = commentsOn && demo != null && commentThread != null
    val sections = rememberSaveableStateHolder()
    // The download page (App Store style, like a song's): its comments open over it as the second section.
    var writeComment by rememberSaveable(categoryIndex, scenarioIndex) { mutableStateOf(false) }
    val storePage = scenario != null && demo == null && !checking
    val storeDiscussion = storePage && commentsOn && commentThread != null && section == 1
    val storeList = remember(scenario?.id) { LazyListState() }
    val titleInBar by remember(storeList) { derivedStateOf { storeList.firstVisibleItemIndex > 0 || storeList.firstVisibleItemScrollOffset > 320 } }
    val titleAlpha by animateFloatAsState(if(!storePage || storeDiscussion || titleInBar) 1f else 0f,
        tween(if(LocalReducedMotion.current) 0 else 180), label = "reetalk-bar-title")
    DialoguePalette(enabled = demo != null, paperIndex = paperIndex, dim = dim) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(
            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
            HeaderSurface { Column {
                Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                    .padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    PressIconButton(::back) { AppIcon(UiIcons.Back, tr("بازگشت", "Back")) }
                    Text(when {
                        demo != null -> tr(demo.titleFa, demo.titleEn)
                        storeDiscussion -> tr("نظرها و بحث", "Comments")
                        scenario != null -> tr(scenario.fa, scenario.en)
                        category != null -> tr(category.fa, category.en)
                        else -> ReeTalkName
                    }, Modifier.weight(1f, fill = demo != null && scenario != null).alpha(titleAlpha), style = MaterialTheme.typography.titleLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // While reading a downloaded lesson: like it here too (same likes as its download page).
                    if(demo != null && scenario != null) {
                        Spacer(Modifier.width(8.dp))
                        LikePill(rememberContentLikes(CommentThread(CommentThreadKind.REETALK, scenario.id), scenario.likeCount))
                    }
                }
                if(showSections && commentThread != null) LessonSectionSwitch(section, rememberCommentCount(commentThread), { section = it },
                    tr("گفت‌وگو", "Dialogue"), Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp))
            } }
            if(demo != null) key(demo.id) {
                // The reader keeps its tab and page while the comments are open.
                if(showSections && section == 1 && commentThread != null) CommentsPane(commentThread, Modifier.weight(1f))
                else sections.SaveableStateProvider("reader:${demo.id}") {
                    Column(Modifier.weight(1f)) {
                        // A higher reviewed version in the catalog: the installed one stays readable until it is replaced.
                        if(pack != null) ReeTalkUpdate(pack, installed, scenario?.premium == true || category?.premium == true, installer, openPremium) {
                            installed = it
                        }
                        Box(Modifier.weight(1f)) {
                            DialogueReader(demo, paperIndex, dim, onPaperChange = { paperIndex = (paperIndex + 1) % DialoguePaper.entries.size },
                                onDimChange = { dim = !dim })
                        }
                    }
                }
            } else if(checking) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if(scenario != null && category != null) key(scenario.id) {
                if(storeDiscussion && commentThread != null) CommentsPane(commentThread, Modifier.weight(1f), focusComposer = writeComment)
                else ReeTalkStorePage(scenario, category, topics, category.premium || scenario.premium, subscribed, installer, storeList,
                    commentThread, commentsOn, openPremium, onInstalled = { installed = it },
                    seeAll = { writeComment = false; section = 1 }, write = { writeComment = true; section = 1 },
                    openScenario = { topic, index -> categoryIndex = topic; scenarioIndex = index })
            } else key(category?.id, scenario?.id) {
                // Lessons use the song grid: two columns, square covers and the same gaps. Topics and the
                // download page still span the full width.
                val lessonGrid = scenario == null && category != null
                LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(if(lessonGrid) 20.dp else 12.dp)) {
                    when {
                        category != null -> itemsIndexed(category.scenarios, key = { _, entry -> entry.id }, contentType = { _, _ -> "lesson" }) { index, entry ->
                            ReeTalkLessonTile(index + 1, entry, entry.premium || category.premium) {
                                if((entry.premium || category.premium) && !PremiumEntitlement.active.value) openPremium() else scenarioIndex = index
                            }
                        }
                        else -> {
                            if(topics.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Text(tr("هنوز موضوعی برای این زبان منتشر نشده است.", "No topics have been published for this language yet.")) }
                            itemsIndexed(topics, key = { _, topic -> topic.id }, span = { _, _ -> GridItemSpan(maxLineSpan) }) { index, topic ->
                                ReeTalkTopicCard(tr(topic.fa, topic.en), topic.coverUrl, topic.premium,
                                    tr("${topic.scenarios.size} سناریو", "${topic.scenarios.size} scenarios")) {
                                    if(topic.premium && !PremiumEntitlement.active.value) openPremium() else categoryIndex = index
                                }
                            }
                            if(showDemoEntry) item(key = "local-demo", span = { GridItemSpan(maxLineSpan) }) {
                                PressTextButton({ showDemo = true }, Modifier.fillMaxWidth()) { Text(tr("دموهای محلی", "Local demos")) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun ReeTalkUpdate(pack: ReeTalkPackSpec, installed: InstalledReeTalk?, premium: Boolean, installer: ReeTalkInstaller,
    openPremium: () -> Unit, onInstalled: (InstalledReeTalk) -> Unit) {
    val state = reeTalkUpdate(pack, installed)
    if(state != Update.AVAILABLE && state != Update.CONFLICT) return
    val scope = rememberCoroutineScope()
    var job by remember(pack) { mutableStateOf<Job?>(null) }
    var fraction by remember(pack) { mutableStateOf<Float?>(null) }
    var failed by remember(pack) { mutableStateOf(false) }
    Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        PackUpdateCard(state, pack.version, job != null, fraction, failed, reetalk = true) {
            if(premium && !PremiumEntitlement.active.value) openPremium() else if(job == null) {
                failed = false; fraction = null
                job = scope.launch {
                    try {
                        onInstalled(installer.install(pack, allowed = { !premium || PremiumEntitlement.active.value }) { step, bytes, total ->
                            fraction = if(step == "download" && total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else null
                        })
                    } catch(cancelled: CancellationException) {
                        throw cancelled
                    } catch(ignored: Exception) {
                        failed = true
                    } finally {
                        job = null
                    }
                }
            }
        }
    }
}

@Composable private fun ReeTalkTopicCard(title: String, coverUrl: String, premium: Boolean, detail: String, open: () -> Unit) {
    Surface(onClick = open, modifier = Modifier.fillMaxWidth(), shape = GroupedCardShape) {
        Column {
            ReeTalkCatalogCover(coverUrl, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SongTitle(title, premium)
                Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Same layout as the song tile in the song grid: square cover, title, a secondary line and a coloured detail line. */
@Composable private fun ReeTalkLessonTile(number: Int, lesson: ReeTalkScenario, premium: Boolean, open: () -> Unit) {
    val title = tr(lesson.fa, lesson.en)
    Column(Modifier.fillMaxWidth().clickable(onClick = open), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ReeTalkCatalogCover(lesson.coverUrl, Modifier.fillMaxWidth().aspectRatio(1f).clip(GroupedCardShape))
        SongTitle(title, premium)
        Text(tr("درس ${number.toString().map { "۰۱۲۳۴۵۶۷۸۹"[it - '0'] }.joinToString("")}", "Lesson $number"),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val detail = if(lesson.pack == null) tr("به‌زودی", "Coming soon")
            else listOf(targetLanguageOf(lesson.language)?.emoji.orEmpty(), lesson.level).filter { it.isNotBlank() }.joinToString("  ")
        if(detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
    }
}

/**
 * A ReeTalk lesson before it is installed, laid out like a song's download page (App Store style): cover and Get
 * pill, the facts row, likes and comments, what the lesson includes, and similar lessons.
 */
@Composable private fun ColumnScope.ReeTalkStorePage(scenario: ReeTalkScenario, topic: ReeTalkTopic, topics: List<ReeTalkTopic>,
    premium: Boolean, subscribed: Boolean, installer: ReeTalkInstaller, list: LazyListState, thread: CommentThread?, commentsOn: Boolean,
    openPremium: () -> Unit, onInstalled: (InstalledReeTalk) -> Unit, seeAll: () -> Unit, write: () -> Unit,
    openScenario: (topic: Int, scenario: Int) -> Unit) {
    val context = LocalContext.current
    val commentsConfig = remember(context) { CommentServices.config(context) }
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var phase by remember { mutableStateOf("") }
    var fraction by remember { mutableStateOf<Float?>(null) }
    var failed by remember { mutableStateOf(false) }
    val busy = job != null
    val fa = LocalFa.current
    val social = rememberStoreSocial(thread ?: CommentThread(CommentThreadKind.REETALK, scenario.id), scenario.likeCount, commentsOn && thread != null)
    val similar = remember(scenario.id, topics) { similarReeTalkLessons(topics, scenario) }
    fun startGet() {
        val spec = scenario.pack ?: return
        if(premium && !PremiumEntitlement.active.value) { openPremium(); return }
        if(job != null) return
        // Like songs, lessons are downloaded with an account: sign in first, then the download starts.
        if(AccountServices.repository(context).session.value == null) { AccountServices.requireSignIn(context) { startGet() }; return }
        failed = false
        fraction = null
        phase = "download"
        job = scope.launch {
            try {
                onInstalled(installer.install(spec, allowed = { !premium || PremiumEntitlement.active.value }) { step, bytes, total ->
                    phase = step
                    fraction = if(step == "download" && total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else null
                })
            } catch(cancelled: CancellationException) {
                throw cancelled
            } catch(ignored: Exception) {
                failed = true
            } finally {
                job = null
            }
        }
    }
    val status = when(phase) {
        "decrypt" -> tr("در حال آماده‌سازی گفت‌وگو", "Preparing dialogue")
        "validate" -> tr("در حال بررسی پکیج", "Checking package")
        else -> tr("در حال دانلود گفت‌وگو", "Downloading dialogue")
    }
    val stats = scenario.stats
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)) {
        item(key = "store-hero") {
            val colors = MaterialTheme.colorScheme
            StoreHeroLayout(
                cover = { modifier -> ReeTalkCatalogCover(scenario.coverUrl, modifier.clip(RoundedCornerShape(26.dp))) },
                title = tr(scenario.fa, scenario.en), premium = premium, subtitle = tr(topic.fa, topic.en),
                button = {
                    when {
                        busy -> CancelRing(fraction) { job?.cancel() }
                        scenario.pack != null -> if(failed) GetPill({ startGet() }, tr("تلاش دوباره", "Try again"), UiIcons.Repeat) else GetPill({ startGet() })
                        else -> ComingSoonPill()
                    }
                },
                caption = when {
                    busy -> fraction?.let { "${JalaliText.digits((it * 100f).roundToInt(), fa)}٪ · $status" } ?: status
                    failed -> tr("دریافت ناموفق بود", "Couldn't get it")
                    !premium -> tr("رایگان", "Free")
                    subscribed -> tr("پریمیوم · باز برای تو", "Premium · Unlocked")
                    else -> tr("پریمیوم", "Premium")
                },
                captionColor = when { busy -> colors.primary; failed -> colors.error; premium -> PremiumGold; else -> FreeGreen }
            )
        }
        item(key = "store-facts") {
            StoreSectionDivider()
            ReeTalkFacts(scenario, premium, subscribed, social.likes, social.comments?.size.takeIf { commentsOn && thread != null })
            StoreSectionDivider()
        }
        if(failed || scenario.pack == null) item(key = "store-availability") {
            Text(when {
                failed -> tr("دانلود یا بررسی پکیج ناموفق بود. اتصال اینترنت و نسخهٔ برنامه را بررسی کنید.",
                    "Could not download or verify the package. Check your connection and app version.")
                scenario.downloadListed -> tr("لینک پکیج ثبت شده، اما دانلود هنوز تأیید نشده است.",
                    "The package link is listed, but the download has not been verified yet.")
                else -> tr("پکیج دانلود هنوز منتشر نشده است.", "The downloadable package has not been published yet.")
            }, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), style = MaterialTheme.typography.bodySmall,
                color = if(failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if(premium && !subscribed) item(key = "store-premium") {
            PremiumNote(openPremium, tr("گفت‌وگوی پریمیوم", "Premium dialogue"),
                tr("این گفت‌وگو با اشتراک پریمیوم باز می‌شود.", "This dialogue unlocks with Premium."))
        }
        item(key = "store-likes") {
            LikesAndComments(social.likes, social.comments, commentsOn && thread != null, commentsConfig, social.toggleLike,
                seeAll = seeAll, write = write, subjectFa = "این گفت‌وگو", subjectEn = "this dialogue")
        }
        item(key = "store-content") {
            StoreSectionDivider()
            Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StoreSectionTitle(tr("محتوای آموزشی", "What's Included"))
                val countItems = listOf(
                    Triple(UiIcons.WordsFilled, tr("لغت‌ها", "Words"), stats.words),
                    Triple(UiIcons.NotesFilled, tr("نکات گرامری", "Grammar notes"), stats.grammar),
                    Triple(UiIcons.PhrasesFilled, tr("عبارت‌ها و اصطلاحات", "Expressions and phrases"), stats.phrases),
                    Triple(UiIcons.Lines, tr("خطوط گفت‌وگو", "Dialogue lines"), stats.turns),
                    Triple(UiIcons.QuizFilled, tr("سؤال‌ها", "Questions"), stats.questions)
                )
                Surface(Modifier.fillMaxWidth().padding(horizontal = 20.dp), shape = GroupedCardShape, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column {
                        countItems.forEachIndexed { index, (icon, label, count) ->
                            if(index > 0) DownloadContentDivider()
                            DownloadContentRow(icon, label) {
                                Text(if(count >= 0) JalaliText.digits(count.toString(), fa) else "—", style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                if(scenario.pack != null && !busy) Text(tr("برای دانلود بهتر، VPN را خاموش کنید.", "For a smoother download, turn off your VPN."),
                    Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if(similar.isNotEmpty()) item(key = "store-similar") {
            StoreSectionDivider()
            Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                StoreSectionTitle(tr("محتوای مشابه", "You Might Also Like"))
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(similar, key = { it.lesson.id }) { entry ->
                        val locked = entry.premium && !subscribed
                        ReeTalkSimilarTile(entry) { if(locked) openPremium() else openScenario(entry.topicIndex, entry.lessonIndex) }
                    }
                }
            }
        }
    }
}

/** The facts strip of a ReeTalk lesson: likes, comments, free / premium, level, language, lines, words. */
@Composable private fun ReeTalkFacts(scenario: ReeTalkScenario, premium: Boolean, subscribed: Boolean, likes: ContentLikes?, commentCount: Int?) {
    val fa = LocalFa.current
    val colors = MaterialTheme.colorScheme
    val accessName = if(premium) tr("پریمیوم", "Premium") else tr("رایگان", "Free")
    val accessSub = when { !premium -> tr("همهٔ محتوا", "Full lesson"); subscribed -> tr("باز برای تو", "Unlocked"); else -> tr("با اشتراک", "With Premium") }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp).height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically) {
        likes?.let { liked ->
            val count = compactCount(liked.count, fa)
            FactCell(false, tr("پسندها", "Likes"), tr("از کاربران", "from users"), tr("$count پسند", "$count likes")) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FactValue(count)
                    AppIcon(UiIcons.HeartFilled, null, Modifier.size(16.dp), LikeRed)
                }
            }
        }
        commentCount?.let { comments ->
            val count = compactCount(comments, fa)
            FactCell(likes != null, tr("نظرها", "Comments"), tr("نظر و پاسخ", "and replies"), tr("$count نظر", "$count comments")) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FactValue(count)
                    AppIcon(UiIcons.CommentFilled, null, Modifier.size(16.dp), colors.primary)
                }
            }
        }
        FactCell(likes != null || commentCount != null, tr("دسترسی", "Access"), accessSub, "$accessName، $accessSub") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if(premium) AppIcon(UiIcons.CrownFilled, null, Modifier.size(18.dp), PremiumGold)
                Text(accessName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = if(premium) PremiumGold else FreeGreen)
            }
        }
        if(scenario.level.isNotBlank()) FactCell(true, tr("سطح", "Level"), "CEFR", tr("سطح ${scenario.level}", "Level ${scenario.level}")) { FactValue(scenario.level) }
        if(scenario.language.isNotBlank()) {
            val name = languageDisplayName(scenario.language)
            val emoji = targetLanguageOf(scenario.language)?.emoji.orEmpty()
            FactCell(true, tr("زبان", "Language"), name, name) { Text(emoji.ifBlank { scenario.language.uppercase() }, style = MaterialTheme.typography.titleLarge) }
        }
        if(scenario.stats.turns >= 0) {
            val lines = JalaliText.digits(scenario.stats.turns.toString(), fa)
            FactCell(true, tr("گفت‌وگو", "Dialogue"), tr("خط", "lines"), tr("$lines خط گفت‌وگو", "$lines dialogue lines")) { FactValue(lines) }
        }
        if(scenario.stats.words >= 0) {
            val words = JalaliText.digits(scenario.stats.words.toString(), fa)
            FactCell(true, tr("لغت", "Words"), tr("واژهٔ آموزشی", "to learn"), tr("$words لغت", "$words words")) { FactValue(words) }
        }
    }
}

/** A lesson in the similar row, with where it opens: its topic and its place in that topic. */
internal data class SimilarReeTalkLesson(val lesson: ReeTalkScenario, val topic: ReeTalkTopic, val topicIndex: Int, val lessonIndex: Int) {
    val premium: Boolean get() = lesson.premium || topic.premium
}

/**
 * Similar ReeTalk lessons: the other lessons of the same topic in order, then lessons at the same level in other
 * topics. Lessons without a published pack come last.
 */
internal fun similarReeTalkLessons(topics: List<ReeTalkTopic>, current: ReeTalkScenario, limit: Int = 10): List<SimilarReeTalkLesson> {
    val all = topics.flatMapIndexed { topicIndex, topic ->
        topic.scenarios.mapIndexed { index, lesson -> SimilarReeTalkLesson(lesson, topic, topicIndex, index) }
    }.filter { it.lesson.id != current.id }
    val home = topics.indexOfFirst { topic -> topic.scenarios.any { it.id == current.id } }
    val sameTopic = all.filter { it.topicIndex == home }
    val sameLevel = all.filter { it.topicIndex != home && current.level.isNotBlank() && it.lesson.level == current.level }
    return (sameTopic + sameLevel).sortedBy { if(it.lesson.pack == null) 1 else 0 }.take(limit)
}

@Composable private fun ReeTalkSimilarTile(entry: SimilarReeTalkLesson, onClick: () -> Unit) {
    val premium = entry.premium
    Column(Modifier.width(124.dp).clip(InsetControlShape).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ReeTalkCatalogCover(entry.lesson.coverUrl, Modifier.size(124.dp).clip(RoundedCornerShape(24.dp)))
        Spacer(Modifier.height(2.dp))
        SongTitle(tr(entry.lesson.fa, entry.lesson.en), premium, MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
        Text(tr(entry.topic.fa, entry.topic.en), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(when {
            entry.lesson.pack == null -> tr("به‌زودی", "Coming soon")
            premium -> tr("پریمیوم", "Premium")
            else -> tr("رایگان", "Free")
        }, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
            color = when { entry.lesson.pack == null -> MaterialTheme.colorScheme.onSurfaceVariant; premium -> PremiumGold; else -> FreeGreen })
    }
}

@Composable internal fun ReeTalkCatalogCover(url: String, modifier: Modifier, fallback: Int? = null) {
    val context = LocalContext.current.applicationContext
    // Starts from the memory copy; a failed load (offline, timeout) is retried while the cover is on screen,
    // and an image already shown is never replaced by "nothing".
    val image by produceState(cachedRemoteCover(url)?.let { url to it }, url) {
        if(url.isBlank()) return@produceState
        for(wait in listOf(0L, 3_000L, 10_000L, 30_000L)) {
            delay(wait)
            remoteCover(context, url)?.let { value = url to it; return@produceState }
        }
    }
    Surface(modifier, color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
        Box(contentAlignment = Alignment.Center) {
            val bitmap = image?.takeIf { it.first == url }?.second
            if(bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            else if(fallback != null) DialogueCover(fallback, Modifier.matchParentSize())
            else AppIcon(UiIcons.Phrases, null, Modifier.size(24.dp))
        }
    }
}
