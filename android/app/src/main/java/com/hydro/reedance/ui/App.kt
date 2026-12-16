package com.hydro.reedance.ui

import kotlin.math.roundToInt
import android.util.DisplayMetrics
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.layout
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.core.view.WindowCompat
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydro.reedance.account.AccountServices
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.PremiumEntitlement
import com.hydro.reedance.domain.VocabBook

// [destination] must stay the last parameter: GameActivity passes it as a trailing lambda.
@Composable fun ReedanceApp(model: AppModel, shortcutSong: String? = null, onShortcutHandled: (String) -> Unit = {},
    reviewRequest: String? = null, onReviewHandled: (String) -> Unit = {}, destination: (@Composable () -> Unit)? = null) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val ready by model.ready.collectAsStateWithLifecycle()
    // Keep app sizing independent of Android's font and display-size overrides.
    // The device's baseline density still maps dp to the appropriate pixel size.
    val appDensity = (DisplayMetrics.DENSITY_DEVICE_STABLE / DisplayMetrics.DENSITY_DEFAULT.toFloat()) * .75f
    val context = LocalContext.current
    val fa = settings.language != "en"
    CompositionLocalProvider(LocalFa provides fa, LocalReducedMotion provides false, LocalLayoutDirection provides if(fa) LayoutDirection.Rtl else LayoutDirection.Ltr,
        LocalDensity provides Density(appDensity, listOf(.9f, 1f, 1.15f)[settings.textSize.coerceIn(0,2)])) {
        ReedanceTheme(settings) {
            // Setup (the welcome, then the account) comes before the app: the app is not entered without an account, and
            // signing out comes back here. Kept open after signing in until the account's short welcome has played.
            val accounts = remember(context) { AccountServices.repository(context) }
            val session by accounts.session.collectAsStateWithLifecycle()
            val needsSetup = !settings.onboardingComplete || session == null
            var setupOpen by rememberSaveable { mutableStateOf(false) }
            // Held open only for someone signing in here (not when late-loading settings merely said "not set up yet").
            val signedOut = session == null
            LaunchedEffect(ready, needsSetup, signedOut) { if(ready && needsSetup && signedOut) setupOpen = true }
            val inSetup = needsSetup || setupOpen
            // Launches after signing in get the second splash layer once (BrandSplash: the mascot and the name over
            // the system splash's plain blue); a first launch goes straight to Setup, whose mascot is the first picture.
            // The session is read synchronously, so this is known on the first frame.
            // Only the main screen's launch: game activities reuse ReedanceApp with a [destination] and get no splash.
            var brandSplash by rememberSaveable { mutableStateOf(destination == null && session != null) }
            val showBrandSplash = brandSplash && (!ready || !inSetup)
            // The heavy app is composed only once the splash's entrance has played, so the motion stays smooth.
            var brandSplashEntered by remember { mutableStateOf(false) }
            val holdApp = showBrandSplash && !brandSplashEntered
            // White icons on the blue (splash, Setup's band); Setup's white sheet takes dark navigation icons.
            val lightBars = !inSetup && !showBrandSplash && MaterialTheme.colorScheme.background.luminance() > .5f
            val lightNavigation = if(inSetup && !showBrandSplash) true else lightBars
            SideEffect {
                (context as? android.app.Activity)?.window?.let { window ->
                    @Suppress("DEPRECATION")
                    window.statusBarColor = android.graphics.Color.TRANSPARENT
                    @Suppress("DEPRECATION")
                    window.navigationBarColor = android.graphics.Color.TRANSPARENT
                    if(android.os.Build.VERSION.SDK_INT >= 29) {
                        window.isStatusBarContrastEnforced = false
                        window.isNavigationBarContrastEnforced = false
                    }
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = lightBars
                        isAppearanceLightNavigationBars = lightNavigation
                    }
                }
            }
            HeartOverlay { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                when {
                    // The system splash's blue, while the local data loads (BrandSplash covers it after signing in).
                    !ready || holdApp -> Box(Modifier.fillMaxSize().background(androidx.compose.ui.res.colorResource(com.hydro.reedance.R.color.reedance_splash_background)))
                    inSetup -> Setup(showWelcome = !settings.onboardingComplete) {
                        if(!settings.onboardingComplete) model.completeOnboarding()
                        setupOpen = false
                    }
                    destination != null -> destination()
                    else -> MainShell(model, shortcutSong, onShortcutHandled, reviewRequest, onReviewHandled)
                }
                if(showBrandSplash) BrandSplash(ready = ready, onEntered = { brandSplashEntered = true }) { brandSplash = false }
                // The last crash (CrashLog), offered once the app is on screen; main screen only.
                if(destination == null && ready && !showBrandSplash) CrashReportPrompt()
            } }
        }
    }
}
@Composable internal fun MainShell(model: AppModel, shortcutSong: String? = null, onShortcutHandled: (String) -> Unit = {},
    reviewRequest: String? = null, onReviewHandled: (String) -> Unit = {}) {
    var page by rememberSaveable { mutableStateOf("home") }
    var storyReturnPage by rememberSaveable { mutableStateOf("song-playback") }
    var songReturnPage by rememberSaveable { mutableStateOf("home") }
    var songId by rememberSaveable { mutableStateOf("") }
    var songTab by rememberSaveable { mutableIntStateOf(0) }
    // Premium is a bottom sheet over the current page (PremiumSheet), not a page of its own.
    var premiumSheet by rememberSaveable { mutableStateOf(false) }
    var profileReturnPage by rememberSaveable { mutableStateOf("home") }
    // The account tab's chart opens one kind's list (CollectionRoute); each opening starts on the tapped kind.
    var collectionKind by rememberSaveable { mutableStateOf(com.hydro.reedance.domain.CollectionKind.Words.key) }
    var collectionVisit by rememberSaveable { mutableIntStateOf(0) }
    var studyReturnPage by rememberSaveable { mutableStateOf(StudyHubRoute) }
    // Explore is a page of its own (not a tab): back returns where it was opened from (Home's «همه ›», an artist card,
    // Gym or SpellPad). An artist opened straight from Home goes back to Home, not to Explore's list.
    var exploreReturnPage by rememberSaveable { mutableStateOf("home") }
    var exploreArtistDirect by rememberSaveable { mutableStateOf(false) }
    val currentPage by rememberUpdatedState(page)
    val snackbar = remember { SnackbarHostState() }
    val message by model.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val settings by model.settings.collectAsStateWithLifecycle()
    // Decode Home's large artwork (banners, Premium mascot) off the UI thread before Home first draws it.
    LaunchedEffect(Unit) {
        val app = context.applicationContext
        val width = app.resources.displayMetrics.widthPixels
        loadResourceBitmap(app, com.hydro.reedance.R.drawable.home_banner_songs, width)
        loadResourceBitmap(app, com.hydro.reedance.R.drawable.reedance_setup_mascot, PremiumMascotDecodeWidth)
    }
    var exploreArtistKey by rememberSaveable(settings.targetLanguage) { mutableStateOf<String?>(null) }
    // ReeView is always dark: light status and navigation icons there, whatever the theme.
    val lightSystemBars = MaterialTheme.colorScheme.background.luminance() > .5f && page != ReeViewRoute
    // Release build: no screenshots or screen recording on the song playback page (ScreenshotLock.kt); every other
    // page can be captured.
    SecureWindow(ScreenshotLockEnabled && page == "song-playback")
    SideEffect {
        if(page != "song-story") (context as? android.app.Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = lightSystemBars
                isAppearanceLightNavigationBars = lightSystemBars
            }
        }
    }
    val installedIds by model.installedIds.collectAsStateWithLifecycle()
    val explorePager = rememberPagerState { 2 }
    val shellScope = rememberCoroutineScope()
    val pageStates = rememberSaveableStateHolder()
    val mainPageTypes = remember { setOf("home", "explore", PlayerRoute, ReeViewRoute, StudyHubRoute, AccountRoute, CollectionRoute, "profile", EqualizerRoute, FloatingLyricsRoute, StorageRoute, "quiz") + studySectionRoutes }
    val songPageTypes = remember { setOf("song-download", "song-playback", "song-story", "song-class") }
    val mountedPages = remember {
        mutableStateListOf<String>().apply { if(page in mainPageTypes) add(page) }
    }
    val mountedSongPages = remember {
        mutableStateListOf<Pair<String, String>>().apply {
            if(page in songPageTypes && songId.isNotBlank()) add(page to songId)
            if((page == "quiz" || page == "song-class" || page == "song-story" && storyReturnPage == "song-playback") && songId.isNotBlank()) add("song-playback" to songId)
        }
    }
    LaunchedEffect(message) { if(message.isNotEmpty()) { snackbar.showSnackbar(message); model.message.value = "" } }
    fun navigate(to: String) {
        if(to in studySectionRoutes && page in setOf(StudyHubRoute, "home", "profile", "quiz", "song-class", "song-playback")) studyReturnPage = page
        if(to == "song-story" && page != to) storyReturnPage = page
        if(to == "explore" && page != "explore") { exploreReturnPage = page; exploreArtistDirect = exploreArtistKey != null }
        if(to == "quiz" || to == "song-story" || to == "song-class") model.pause()
        if(to in mainPageTypes && to !in mountedPages) mountedPages += to
        if(to in songPageTypes) {
            val route = to to songId
            mountedSongPages.removeAll { it.first == to && it.second != songId }
            if(route !in mountedSongPages) mountedSongPages += route
        }
        page = to
    }
    LaunchedEffect(model) {
        model.premiumRequired.collect { premiumSheet = true }
    }
    // A Premium song is Premium as a whole: without a subscription it opens on its store page (Get → Premium sheet),
    // never on its lesson, even when it was downloaded before the subscription ended.
    val subscribed by PremiumEntitlement.active.collectAsStateWithLifecycle()
    fun openSong(id: String) {
        if(page !in songPageTypes) songReturnPage = page
        songId = id
        navigate(if(id in installedIds && !model.songLocked(id)) "song-playback" else "song-download")
    }
    LaunchedEffect(page, songId, subscribed) {
        if(page in setOf("song-playback", "song-class", "song-story", "quiz") && songId.isNotBlank() && model.songLocked(songId)) {
            model.pause()
            navigate("song-download")
        }
    }
    val shortcutUnavailable = tr("این آهنگ دیگه در دسترس نیست.", "This song is no longer available.")
    LaunchedEffect(shortcutSong) {
        val id = shortcutSong ?: return@LaunchedEffect
        // Query Room directly: the collected installed IDs may still be empty on a cold start.
        val installed = try { model.dao.installed(id) != null }
        catch(cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch(_: Exception) { false }
        if(installed || model.catalog.value.any { it.s("id") == id }) {
            songReturnPage = "home"
            if(songId != id || page != "song-playback") songTab = 0
            songId = id
            navigate(if(installed && !model.songLocked(id)) "song-playback" else "song-download")
        } else model.message.value = shortcutUnavailable
        onShortcutHandled(id)
    }
    // The home-screen widget opens Review in the language it shows (Review lists the current song language only).
    LaunchedEffect(reviewRequest) {
        val language = reviewRequest ?: return@LaunchedEffect
        if(language != settings.targetLanguage) model.targetLanguage(language)
        navigate("review")
        onReviewHandled(language)
    }
    val navigateLatest = rememberUpdatedState<(String) -> Unit>({ destination -> navigate(destination) })
    val navigateAction = remember { { destination: String -> navigateLatest.value(destination) } }
    val openSongLatest = rememberUpdatedState<(String) -> Unit>({ id -> openSong(id) })
    val openSongAction = remember { { id: String -> openSongLatest.value(id) } }
    val openStoryLatest = rememberUpdatedState<(String) -> Unit>({ id ->
        songId = id
        navigate("song-story")
    })
    val openStoryAction = remember { { id: String -> openStoryLatest.value(id) } }
    val openCollectionAction = remember { { kind: com.hydro.reedance.domain.CollectionKind ->
        collectionKind = kind.key
        collectionVisit++
        navigateLatest.value(CollectionRoute)
    } }
    val setSongTabLatest = rememberUpdatedState<(Int) -> Unit>({ songTab = it })
    val setSongTabAction = remember { { tab: Int -> setSongTabLatest.value(tab) } }
    val openPremiumAction = remember { { premiumSheet = true } }
    val songPage = page in songPageTypes
    val artistDetail = page == "explore" && exploreArtistKey != null
    val studySection = page in studySectionRoutes
    // ReeView is a main tab: its film list sits under the app header and above the bar; a film page, a scene or the
    // full film list is a page of its own (own header and back, no bar, no tab swiping).
    var reeViewDeep by rememberSaveable { mutableStateOf(false) }
    // A film (`movieId`) or scene (`movieId#cardId`) asked for from Home: ReeView opens it and back returns to Home.
    var reeViewRequest by rememberSaveable { mutableStateOf<String?>(null) }
    // The next main-tab change jumps instead of sliding (Home ⇄ a film page: no slide through Explore).
    val mainJump = remember { booleanArrayOf(false) }
    val reeViewPage = page == ReeViewRoute && reeViewDeep
    val independent = artistDetail || songPage || studySection || reeViewPage || page in listOf("explore", "quiz", "profile", EqualizerRoute, FloatingLyricsRoute, StorageRoute, CollectionRoute)
    fun goBack() {
        if(artistDetail && !exploreArtistDirect) exploreArtistKey = null
        else if(artistDetail) { exploreArtistKey = null; exploreArtistDirect = false; navigate(exploreReturnPage) }
        else navigate(when(page) {
            "explore" -> exploreReturnPage
            "song-story" -> storyReturnPage
            "song-class" -> "song-playback" // the class opens only from its song page
            "song-download", "song-playback" -> songReturnPage
            "quiz" -> "song-playback"
            "profile" -> profileReturnPage
            EqualizerRoute, FloatingLyricsRoute, StorageRoute -> "profile"
            CollectionRoute -> AccountRoute
            Words4000Book1Route, Words4000Book2Route, Words4000Book3Route, Words4000Book4Route, Words4000Book5Route,
            Words4000Book6Route -> Words4000Route // a 4000 book goes back to the six-book shelf
            in studySectionRoutes -> studyReturnPage
            else -> "home"
        })
    }
    BackHandler(page != "home") { goBack() }
    // Player ⇄ ReeView ⇄ Home ⇄ Learn ⇄ Account (the bar's order): one pager that follows the finger (like Playback ⇄ Discussion). The bar or a link
    // slides it; a swipe that settles navigates.
    val onMainTab = page in mainTabRoutes
    val mainPager = rememberPagerState(initialPage = mainTabRoutes.indexOf(page).coerceAtLeast(0)) { mainTabRoutes.size }
    var lastShellPage by remember { mutableStateOf(page) }
    // RTL-correct hand-off with the scrollers inside the tabs (PagerHandoff.kt).
    val mainHandoff = rememberPagerHandoff(mainPager)
    // All three tabs stay composed once the app is idle, so no tab is built in the middle of a swipe
    // (with one neighbour only, Study was composed while the finger moved from Home to Explore).
    var mainBeyond by remember { mutableIntStateOf(1) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(1_200); mainBeyond = mainTabRoutes.size - 1
        com.hydro.reedance.AppLog.i("page", "all main tabs composed: ${mainTabRoutes.joinToString()}")
    }
    LaunchedEffect(page) {
        com.hydro.reedance.AppLog.i("page", page)
        val index = mainTabRoutes.indexOf(page)
        val slide = lastShellPage in mainTabRoutes
        lastShellPage = page
        if(index >= 0 && (mainPager.currentPage != index || mainPager.currentPageOffsetFraction != 0f)) {
            // Coming back from a song or a section: jump; between main tabs: slide.
            val jump = mainJump[0]
            mainJump[0] = false
            if(slide && !jump) mainPager.animateScrollToPage(index) else mainPager.scrollToPage(index)
        }
    }
    LaunchedEffect(mainPager) {
        snapshotFlow { mainPager.settledPage }.collect { index ->
            val route = mainTabRoutes[index]
            if(currentPage in mainTabRoutes && route != currentPage) navigateAction(route)
        }
    }
    SearchDismissHost {
     Box(Modifier.fillMaxSize()) {
      // Leitner, Gym and the song quiz draw their own edge-to-edge header (wash under the status bar, big title, back):
      // StudySectionStyle.kt.
      val ownStudyHeader = page in studyStyledRoutes || page == "quiz"
      val scaffoldInsets = if(artistDetail || page == "song-story" || page == "song-class" || reeViewPage || ownStudyHeader) WindowInsets(0, 0, 0, 0) else ScaffoldDefaults.contentWindowInsets
      // ReeView's film list runs under the app header (the current film's cover behind both): the header's
      // background fades out as the ReeView tab slides in, following the finger.
      val headerBackground = MaterialTheme.colorScheme.background
      val reeViewIndex = mainTabRoutes.indexOf(ReeViewRoute)
      // Over ReeView (always dark) the header's flag, name and gear turn light once the tab is more than half in.
      val headerOverReeView by remember(onMainTab) { derivedStateOf {
          onMainTab && kotlin.math.abs(mainPager.currentPage + mainPager.currentPageOffsetFraction - reeViewIndex) < .5f } }
      // The tab whose name the header shows: the one mostly on screen while swiping, so the title changes at the halfway point.
      val headerRoute by remember(onMainTab, page) { derivedStateOf {
          if(!onMainTab) page else mainTabRoutes[(mainPager.currentPage + mainPager.currentPageOffsetFraction).roundToInt().coerceIn(0, mainTabRoutes.lastIndex)] } }
      // How far the ReeView tab is in (0…1, following the finger): the header's background fades out over its films.
      val reeViewShown = { if(!onMainTab) 0f else (1f - kotlin.math.abs(mainPager.currentPage + mainPager.currentPageOffsetFraction - reeViewIndex)).coerceIn(0f, 1f) }
      // The header's row: back + title on Settings and sub-pages, the flag, brand or tab name and the gear on main tabs.
      val headerContent: @Composable RowScope.() -> Unit = {
            if(page == "profile") {
                // Settings: back at the start, its name in the middle of the header (balanced by an empty slot at the end).
                PressIconButton(::goBack, Modifier.size(48.dp)) { AppIcon(UiIcons.Back, tr("بازگشت", "Back")) }
                Box(Modifier.weight(1f).height(48.dp).semantics { heading() }, contentAlignment = Alignment.Center) {
                    Text(tr("تنظیمات", "Settings"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.size(48.dp))
            } else if(studySection || page == CollectionRoute || page == EqualizerRoute || page == FloatingLyricsRoute || page == StorageRoute || page == "explore") {
                PressIconButton(::goBack) { AppIcon(UiIcons.Back, tr("بازگشت", "Back")) }
                if(page == "explore") Text(tr("کشف", "Explore"), style = MaterialTheme.typography.titleLarge)
                if(page == EqualizerRoute) Text(tr("اکولایزر", "Equalizer"), style = MaterialTheme.typography.titleLarge)
                if(page == FloatingLyricsRoute) Text(tr("متن شناور آهنگ", "Floating lyrics"), style = MaterialTheme.typography.titleLarge)
                if(page == StorageRoute) Text(tr("حافظه و دانلودها", "Storage and downloads"), style = MaterialTheme.typography.titleLarge)
                if(studySection) Text(studySectionTitle(page), style = MaterialTheme.typography.titleLarge)
                if(page == CollectionRoute) Text(tr("یادگیری من", "My learning"), style = MaterialTheme.typography.titleLarge)
            } else {
                MainHeader(settings.targetLanguage, model::targetLanguage, {
                    profileReturnPage = page
                    navigate("profile")
                }, route = headerRoute)
            }
      }
      Scaffold(Modifier.fillMaxSize(), contentWindowInsets = scaffoldInsets, containerColor = Color.Transparent, snackbarHost = { SnackbarHost(snackbar) }, topBar = {
        if(!artistDetail && !songPage && !reeViewPage && !ownStudyHeader) {
            // Test (FloatingHeader.kt): a floating card like the bottom bar; content runs behind it on some pages.
            if(FloatingHeaderTest) FloatingHeaderBar(reeViewShown) {
                FloatingHeaderContent(headerOverReeView) {
                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, content = headerContent)
                }
            }
            else ReeViewDarkThemeIf(headerOverReeView) { Surface(color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.drawBehind { drawRect(headerBackground.copy(alpha = headerBackground.alpha * (1f - reeViewShown()))) }) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, content = headerContent)
            } }
        }
    }, bottomBar = {
        if(!independent) {
            val started by model.started.collectAsStateWithLifecycle()
            val playing by model.playing.collectAsStateWithLifecycle()
            val activePlayback by model.activePlayback.collectAsStateWithLifecycle()
            val musicQueue by model.musicQueue.collectAsStateWithLifecycle()
            Box(
                Modifier.fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(top = 6.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                // While swiping, the bar's highlight follows the page under the finger.
                // On ReeView (always dark) the bar fades to dark as well, following the tab under the finger.
                val barPage = if(onMainTab) mainTabRoutes[mainPager.targetPage] else page
                // The Player tab has its own, fuller player card; a phone song opens the Player tab, not a song page.
                // The mini player is a tab behind the bar (drawn first, the bar over it): it slides up from behind the bar.
                val miniSong = activePlayback.takeIf { started && barPage != PlayerRoute }
                var lastMini by remember { mutableStateOf(miniSong) }
                if(miniSong != null) lastMini = miniSong
                // Clipped to its own bounds, so while sliding it never shows below the bar; gone (no height) when nothing plays.
                androidx.compose.animation.AnimatedVisibility(miniSong != null, Modifier.padding(bottom = MiniPlayerTabLift).clipToBounds(),
                    enter = androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn(),
                    exit = androidx.compose.animation.slideOutVertically { it } + androidx.compose.animation.fadeOut()) {
                    val active = miniSong ?: lastMini ?: return@AnimatedVisibility
                    MiniPlayer(active, playing, model::toggleActivePlayback, {
                        if(isLocalTrackId(active.songId)) navigateAction(PlayerRoute) else openSongAction(active.songId)
                    }, track = musicQueue.firstOrNull { it.id == active.songId })
                }
                FloatingNavigation(barPage, compact = false, onNavigate = navigateAction, overReeView = barPage == ReeViewRoute)
            }
        }
    }) { padding ->
        // Keep visited tabs composed for return-state, but do not measure or place hidden pages.
        // The bottom bar floats over the scroll viewport; its height is trailing content space.
        // The header's height is padded per page (not around them all), so ReeView's film list can run under it.
        val topPadding = padding.calculateTopPadding()
        Box(
            Modifier
                .padding(
                    start = padding.calculateStartPadding(LocalLayoutDirection.current),
                    end = padding.calculateEndPadding(LocalLayoutDirection.current),
                    top = 0.dp,
                    bottom = 0.dp
                )
                .clipToBounds()
        ) {
            CompositionLocalProvider(LocalOverlayBottomInset provides padding.calculateBottomPadding()) {
                if(mountedPages.any { it in mainTabRoutes }) Box(Modifier.visiblePageLayout(onMainTab)) {
                    HorizontalPager(mainPager, Modifier.fillMaxSize(), userScrollEnabled = onMainTab && !artistDetail && !reeViewPage,
                        beyondViewportPageCount = mainBeyond, key = { mainTabRoutes[it] },
                        pageNestedScrollConnection = mainHandoff) { index ->
                        val route = mainTabRoutes[index]
                        pageStates.SaveableStateProvider(route) {
                            CompositionLocalProvider(LocalPageActive provides (page == route)) {
                                // Behind the floating header (test): no top padding, the page's scroll content starts at the
                                // header's height instead and then runs behind it.
                                val behind = FloatingHeaderTest && route in behindHeaderRoutes
                                Box(Modifier.fillMaxSize().padding(top = if(route == ReeViewRoute || behind) 0.dp else topPadding)) {
                                  CompositionLocalProvider(LocalOverlayTopInset provides if(behind) topPadding else 0.dp) {
                                    ShellPageContent(
                                        page = route,
                                        model = model,
                                        songId = "",
                                        songTab = 0,
                                        setSongTab = setSongTabAction,
                                        navigate = navigateAction,
                                        openSong = openSongAction,
                                        openStory = openStoryAction,
                                        openPremium = openPremiumAction,
                                        songReturnPage = songReturnPage,
                                        explorePager = explorePager,
                                        exploreArtistKey = exploreArtistKey,
                                        setExploreArtist = { exploreArtistKey = it },
                                        targetLanguage = settings.targetLanguage,
                                        closeStudySection = { navigateAction(studyReturnPage) },
                                        openCollection = openCollectionAction,
                                        reeViewTopInset = topPadding,
                                        onReeViewDepth = { reeViewDeep = it },
                                        reeViewRequest = reeViewRequest,
                                        openReeView = { request ->
                                            reeViewRequest = request
                                            if(request != null) { reeViewDeep = true; mainJump[0] = true }
                                            navigateAction(ReeViewRoute)
                                        },
                                        closeReeView = { consumed ->
                                            if(consumed) reeViewRequest = null
                                            else { mainJump[0] = true; navigateAction("home") }
                                        }
                                    )
                                  }
                                }
                            }
                        }
                    }
                }
                mountedPages.filter { it !in mainTabRoutes }.forEach { mountedPage ->
                    val active = page == mountedPage
                    key(mountedPage) {
                        pageStates.SaveableStateProvider(mountedPage) {
                            CompositionLocalProvider(LocalPageActive provides active) {
                                val behind = FloatingHeaderTest && mountedPage in behindHeaderRoutes
                                Box(Modifier.visiblePageLayout(active).padding(top = if(behind) 0.dp else topPadding)) {
                                  CompositionLocalProvider(LocalOverlayTopInset provides if(behind) topPadding else 0.dp) {
                                    ShellPageContent(
                                        page = mountedPage,
                                        model = model,
                                        songId = if(mountedPage == "song-playback" || mountedPage == "song-download") songId else "",
                                        songTab = if(mountedPage == "song-playback") songTab else 0,
                                        setSongTab = setSongTabAction,
                                        navigate = navigateAction,
                                        openSong = openSongAction,
                                        openStory = openStoryAction,
                                        openPremium = openPremiumAction,
                                        songReturnPage = songReturnPage,
                                        explorePager = explorePager,
                                        exploreArtistKey = exploreArtistKey,
                                        setExploreArtist = { exploreArtistKey = it },
                                        targetLanguage = settings.targetLanguage,
                                        closeStudySection = { navigateAction(studyReturnPage) },
                                        collectionKind = collectionKind,
                                        collectionVisit = collectionVisit
                                    )
                                  }
                                }
                            }
                        }
                    }
                }
                mountedSongPages.forEach { (route, routeSongId) ->
                    val active = page == route && songId == routeSongId
                    key(route, routeSongId) {
                        pageStates.SaveableStateProvider(route) {
                            CompositionLocalProvider(LocalPageActive provides active) {
                                Box(Modifier.visiblePageLayout(active).padding(top = topPadding)) {
                                    if(route == "song-story") {
                                        if(active) SongStoryScreen(model, routeSongId) { navigateAction(storyReturnPage) }
                                    } else if(route == "song-class") {
                                        // Song class (SONG_CLASS_FA.md §6): composed only while open, so it never plays in the background.
                                        if(active) SongClassScreen(model, routeSongId, back = { navigateAction("song-playback") },
                                            review = { navigateAction("review") })
                                    } else {
                                        ShellPageContent(
                                            page = route,
                                            model = model,
                                            songId = routeSongId,
                                            songTab = songTab,
                                            setSongTab = setSongTabAction,
                                            navigate = navigateAction,
                                            openSong = openSongAction,
                                            openStory = openStoryAction,
                                            openPremium = openPremiumAction,
                                            songReturnPage = songReturnPage,
                                            explorePager = explorePager,
                                            exploreArtistKey = exploreArtistKey,
                                            setExploreArtist = { exploreArtistKey = it },
                                            targetLanguage = settings.targetLanguage,
                                            closeStudySection = { navigateAction(studyReturnPage) },
                                            collectionKind = collectionKind,
                                            collectionVisit = collectionVisit
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
      }
      // Sign-in (ورود با شمارهٔ موبایل) slides up over every page when a download needs an account.
      AccountSync()
      // Premium slides up over the page that asked for it (a locked song, film, topic or the account tab).
      if(premiumSheet) PremiumSheet { premiumSheet = false }
    }
    }
}

// Retain visited compositions and remember state, without sending Scaffold constraint
// changes through every hidden lazy list or placing it outside the viewport.
internal fun Modifier.visiblePageLayout(active: Boolean): Modifier = if(active) fillMaxSize() else
    clearAndSetSemantics {}.layout { _, constraints ->
        layout(constraints.minWidth, constraints.minHeight) {}
    }

@Composable private fun ShellPageContent(
    page: String,
    model: AppModel,
    songId: String,
    songTab: Int,
    setSongTab: (Int) -> Unit,
    navigate: (String) -> Unit,
    openSong: (String) -> Unit,
    openStory: (String) -> Unit,
    openPremium: () -> Unit,
    songReturnPage: String,
    explorePager: PagerState,
    exploreArtistKey: String?,
    setExploreArtist: (String?) -> Unit,
    targetLanguage: String,
    // Back from a Learn section (Leitner, Gym) to where it was opened from.
    closeStudySection: () -> Unit,
    reeViewTopInset: androidx.compose.ui.unit.Dp = 0.dp,
    onReeViewDepth: (Boolean) -> Unit = {},
    reeViewRequest: String? = null,
    openReeView: (String?) -> Unit = {},
    // true: the request was taken; false: back left a film opened from Home (return there).
    closeReeView: (Boolean) -> Unit = {},
    openCollection: (com.hydro.reedance.domain.CollectionKind) -> Unit = {},
    collectionKind: String = "",
    collectionVisit: Int = 0
) {
    when(page) {
        "home", "explore" -> CatalogScreen(model, page == "home", openSong, { navigate("library") }, exploreArtistKey, setExploreArtist, explorePager,
            openPremium, openReeView) { navigate("explore") }
        "song-download" -> SongDownloadScreen(model, songId, { navigate(songReturnPage) }, openSong,
            openPremium) { navigate("song-playback") }
        "song-playback" -> SongPlaybackScreen(
            model, songId, songTab, setSongTab, { navigate(songReturnPage) }, { navigate("song-download") },
            { navigate("review") }, { navigate("song-story") }, { navigate("song-class") }, openPremium
        )
        StudyHubRoute -> StudyHubScreen(targetLanguage, navigate)
        // The Player tab (where Explore was): downloaded Reedance songs and the phone's songs, with a player.
        PlayerRoute -> MusicPlayerScreen(model, targetLanguage, openSong, openPremium) { navigate("explore") }
        // ReeView (REEVIEW_ANDROID_FA.md §10.1), a main tab: its home (films), the full list, a film's page and a scene in
        // one screen with its own back handling. A scene's player pauses whenever the tab is not on screen.
        // Always dark (ReeViewDarkTheme), on its own dark page, even in the light theme.
        ReeViewRoute -> key(targetLanguage) { ReeViewDarkTheme {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                ReeViewScreen(model, targetLanguage, reeViewTopInset, onReeViewDepth, reeViewRequest, closeReeView, openPremium)
            }
        } }
        "game" -> GameScreen(model, openPremium)
        "quiz" -> QuizScreen(model, { navigate("song-playback") }, { navigate("review") })
        "review" -> ReviewScreen(model, onBack = closeStudySection) // back to where Leitner was opened from
        "gym" -> GymScreen(model, onBack = closeStudySection) { navigate("explore") }
        SpellingRoute -> SpellingScreen(model) { navigate("explore") }
        EssentialWordsRoute -> EssentialWordsScreen(model, VocabBook.E504)
        Words1100Route -> EssentialWordsScreen(model, VocabBook.E1100)
        Words4000Route -> Words4000Screen(model, navigate)
        Words4000Book1Route -> EssentialWordsScreen(model, VocabBook.E4000B1)
        Words4000Book2Route -> EssentialWordsScreen(model, VocabBook.E4000B2)
        Words4000Book3Route -> EssentialWordsScreen(model, VocabBook.E4000B3)
        Words4000Book4Route -> EssentialWordsScreen(model, VocabBook.E4000B4)
        Words4000Book5Route -> EssentialWordsScreen(model, VocabBook.E4000B5)
        Words4000Book6Route -> EssentialWordsScreen(model, VocabBook.E4000B6)
        "library" -> LibraryScreen(model, openSong)
        "profile" -> ProfileScreen(model, openPremium, openEqualizer = { navigate(EqualizerRoute) },
            openFloatingLyrics = { navigate(FloatingLyricsRoute) }, openStorage = { navigate(StorageRoute) })
        EqualizerRoute -> EqualizerScreen()
        StorageRoute -> StorageScreen(model)
        FloatingLyricsRoute -> FloatingLyricsScreen(model, openPremium)
        // The account tab (after Learn) and one kind's list from its chart.
        AccountRoute -> AccountTabScreen(model, targetLanguage, openCollection, openPremium)
        CollectionRoute -> key(collectionVisit) {
            CollectionScreen(model, targetLanguage, com.hydro.reedance.domain.CollectionKind.of(collectionKind)
                ?: com.hydro.reedance.domain.CollectionKind.Words, openSong, openStory)
        }
    }
}
