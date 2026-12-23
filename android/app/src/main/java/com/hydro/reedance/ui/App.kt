package com.hydro.reedance.ui

import android.util.DisplayMetrics
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
            // Without a server (domain/ServerFeatures.kt) there is no account and no session to wait for: only the
            // first-launch welcome stands before the app.
            val needsSetup = !settings.onboardingComplete ||
                (com.hydro.reedance.domain.ServerFeatures.Account && session == null)
            var setupOpen by rememberSaveable { mutableStateOf(false) }
            // Held open only for someone signing in here (not when late-loading settings merely said "not set up yet").
            val signedOut = session == null
            LaunchedEffect(ready, needsSetup, signedOut) { if(ready && needsSetup && signedOut) setupOpen = true }
            val inSetup = needsSetup || setupOpen
            // Launches after signing in get the second splash layer once (BrandSplash: the mascot and the name over
            // the system splash's plain blue); a first launch goes straight to Setup, whose mascot is the first picture.
            // The session is read synchronously, so this is known on the first frame.
            // Only the main screen's launch: game activities reuse ReedanceApp with a [destination] and get no splash.
            var brandSplash by rememberSaveable {
                mutableStateOf(destination == null && (session != null || !com.hydro.reedance.domain.ServerFeatures.Account))
            }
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
                // The app's notices (NoticeBanner.kt): an iOS-style banner over everything, Setup included.
                AppNoticeHost()
            } }
        }
    }
}
@Composable internal fun MainShell(model: AppModel, shortcutSong: String? = null, onShortcutHandled: (String) -> Unit = {},
    reviewRequest: String? = null, onReviewHandled: (String) -> Unit = {}) {
    var page by rememberSaveable { mutableStateOf("home") }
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
    // Explore is the tab beside Home (ReeView's old slot; see ui/ReeViewVisibility.kt). An artist page inside it is a
    // page of its own whose back returns to the Explore list — or, for an artist opened straight from Home's cards and
    // «همه ›», all the way back to Home.
    var exploreArtistDirect by rememberSaveable { mutableStateOf(false) }
    val currentPage by rememberUpdatedState(page)
    val context = LocalContext.current
    val settings by model.settings.collectAsStateWithLifecycle()
    // Decode Home's large artwork (banners, Premium mascot) off the UI thread before Home first draws it.
    LaunchedEffect(Unit) {
        val app = context.applicationContext
        val width = app.resources.displayMetrics.widthPixels
        loadResourceBitmap(app, com.hydro.reedance.R.drawable.home_banner_community, width)
        loadResourceBitmap(app, com.hydro.reedance.R.drawable.reedance_setup_mascot, PremiumMascotDecodeWidth)
    }
    var exploreArtistKey by rememberSaveable(settings.targetLanguage) { mutableStateOf<String?>(null) }
    // ReeView is always dark: light status and navigation icons there, whatever the theme.
    val lightSystemBars = MaterialTheme.colorScheme.background.luminance() > .5f && page != ReeViewRoute
    // Release build: no screenshots or screen recording on the song playback page (ScreenshotLock.kt); every other
    // page can be captured.
    SecureWindow(ScreenshotLockEnabled && page == "song-playback")
    SideEffect {
        (context as? android.app.Activity)?.window?.let { window ->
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
    val mainPageTypes = remember { setOf("home", "explore", PlayerRoute, ReeViewRoute, StudyHubRoute, AccountRoute, CollectionRoute, DownloadedSongsRoute, "profile", EqualizerRoute, FloatingLyricsRoute, StorageRoute, "quiz") + studySectionRoutes }
    val songPageTypes = remember { setOf("song-download", "song-playback") }
    val mountedPages = remember {
        mutableStateListOf<String>().apply { if(page in mainPageTypes) add(page) }
    }
    val mountedSongPages = remember {
        mutableStateListOf<Pair<String, String>>().apply {
            if(page in songPageTypes && songId.isNotBlank()) add(page to songId)
            if(page == "quiz" && songId.isNotBlank()) add("song-playback" to songId)
        }
    }
    val settingsPages = remember { setOf(EqualizerRoute, FloatingLyricsRoute, StorageRoute) }
    fun navigate(to: String) {
        if(to in studySectionRoutes && page in setOf(StudyHubRoute, "home", "profile", "quiz", "song-playback")) studyReturnPage = page
        // Back from Settings returns where Settings was opened from, never to one of its own pages (equalizer, floating
        // lyrics, storage): their back leads to Settings, so recording them would trap back between the two.
        if(to == "profile" && page != to && page !in settingsPages) profileReturnPage = page
        if(to == "explore" && page != "explore") exploreArtistDirect = exploreArtistKey != null
        if(to == "quiz") model.pause()
        if(to in mainPageTypes) {
            // Most recent last. Only the last few pages away from the tabs stay composed: each one kept alive costs
            // memory and recomposes with shared state (settings, downloads, playback) while hidden, so a long visit
            // (every word book, Settings and its pages…) made the whole app heavier. An older page leaves composition;
            // its saved state (scroll position, tab) is kept by [pageStates] and comes back with it.
            if(mountedPages.lastOrNull() != to) { mountedPages.remove(to); mountedPages += to }
            while(mountedPages.count { it !in mainTabRoutes } > MaxHiddenPages + 1)
                mountedPages.remove(mountedPages.first { it !in mainTabRoutes && it != to })
        }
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
        if(page in setOf("song-playback", "quiz") && songId.isNotBlank() && model.songLocked(songId)) {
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
        } else model.showNotice(shortcutUnavailable)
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
    // The Library's search (the user's request): its magnifier sits in the app header and opens a field there, so the
    // page never carries a search bar of its own. Header and page share this one state (HeaderSearch.kt).
    val librarySearch = remember(settings.targetLanguage) { HeaderSearchState() }
    // Leaving the Library closes its search, so the next visit opens on the plain header.
    LaunchedEffect(page) { if(page != "library") librarySearch.close() }
    // ReeView is a main tab: its film list sits under the app header and above the bar; a film page, a scene or the
    // full film list is a page of its own (own header and back, no bar, no tab swiping).
    var reeViewDeep by rememberSaveable { mutableStateOf(false) }
    // A film (`movieId`) or scene (`movieId#cardId`) asked for from Home: ReeView opens it and back returns to Home.
    var reeViewRequest by rememberSaveable { mutableStateOf<String?>(null) }
    // The next main-tab change jumps instead of sliding (Home ⇄ a film page: no slide through Explore).
    val mainJump = remember { booleanArrayOf(false) }
    val reeViewPage = page == ReeViewRoute && reeViewDeep
    // Explore is a main tab now, so it takes the bar and the swiping like Home; only an artist page inside it is a page
    // of its own (with its own back and no bar).
    val independent = artistDetail || songPage || studySection || reeViewPage || page in listOf("quiz", "profile", EqualizerRoute, FloatingLyricsRoute, StorageRoute, CollectionRoute, DownloadedSongsRoute)
    fun goBack() {
        // Back from the Library with its search open closes the search first, never the page.
        if(page == "library" && librarySearch.open) librarySearch.close()
        else if(artistDetail && !exploreArtistDirect) exploreArtistKey = null
        // An artist opened straight from Home: back leaves Explore and lands on Home, where the tap came from.
        else if(artistDetail) { exploreArtistKey = null; exploreArtistDirect = false; navigate("home") }
        else navigate(when(page) {
            "explore" -> "home"
            "song-download", "song-playback" -> songReturnPage
            "quiz" -> "song-playback"
            "profile" -> profileReturnPage
            EqualizerRoute, FloatingLyricsRoute, StorageRoute -> "profile"
            CollectionRoute, DownloadedSongsRoute -> AccountRoute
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
        com.hydro.reedance.FrameMonitor.page = page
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
      val scaffoldInsets = if(artistDetail || reeViewPage || ownStudyHeader) WindowInsets(0, 0, 0, 0) else ScaffoldDefaults.contentWindowInsets
      val headerBackground = MaterialTheme.colorScheme.background
      // The main tabs (Player, ReeView, Home, Learn, Account) have no app header at all (the user's request): their pages
      // start under the status bar. Settings and the song language live in the Account tab.
      // **Every other page** (the user's request, one header everywhere): Settings and its own pages (equalizer, floating
      // lyrics, storage), the account's lists (My learning, downloaded songs), Explore and every Learn section (Library,
      // SpellPad, Gym, Leitner, the word books) share the one plain header: back at the start, the page name centred in
      // the page's colour. Only the song pages, ReeView and an artist keep their own edge-to-edge look (§ below).
      val plainTitle = when(page) {
          "profile" -> tr("تنظیمات", "Settings")
          EqualizerRoute -> tr("اکولایزر", "Equalizer")
          FloatingLyricsRoute -> tr("متن شناور آهنگ", "Floating lyrics")
          StorageRoute -> tr("حافظه و دانلودها", "Storage and downloads")
          CollectionRoute -> tr("یادگیری من", "My learning")
          DownloadedSongsRoute -> tr("آهنگ‌های دانلودشده", "Downloaded songs")
          "explore" -> tr("کشف", "Explore")
          in studySectionRoutes -> studySectionTitle(page)
          else -> null
      }
      Scaffold(Modifier.fillMaxSize(), contentWindowInsets = scaffoldInsets, containerColor = Color.Transparent, topBar = {
        if(!onMainTab && !artistDetail && !songPage && !reeViewPage && !ownStudyHeader) {
            // One plain header on every sub-page (the user's request: the Settings header everywhere): a flat bar in
            // the page's colour, under the status bar, back at the start and the page name centred; the page starts
            // below it (the pages of [behindHeaderRoutes] let their scroll content run behind it instead).
            if(plainTitle != null) Surface(color = headerBackground, contentColor = MaterialTheme.colorScheme.onSurface) {
                // The Library swaps the page name for its search field in this row (the magnifier at the end of the
                // name opens it); every other page keeps the plain bar as it is.
                if(page == "library") LibraryPageHeader(plainTitle, ::goBack, librarySearch)
                else Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    PlainPageHeader(plainTitle, ::goBack)
                }
            }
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
                // Every tab shows the same mini player, the Player tab too: a tab behind the bar (drawn first, the bar
                // over it) that slides up from behind it. A tap opens the Player with its full player: the queue plays
                // from the player, so a tap never opens the song's lesson page.
                val miniSong = activePlayback.takeIf { started }
                var lastMini by remember { mutableStateOf(miniSong) }
                if(miniSong != null) lastMini = miniSong
                // Clipped to its own bounds, so while sliding it never shows below the bar; gone (no height) when nothing plays.
                androidx.compose.animation.AnimatedVisibility(miniSong != null, Modifier.padding(bottom = MiniPlayerTabLift).clipToBounds(),
                    enter = androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn(),
                    exit = androidx.compose.animation.slideOutVertically { it } + androidx.compose.animation.fadeOut()) {
                    val active = miniSong ?: lastMini ?: return@AnimatedVisibility
                    MiniPlayer(active, playing, model::toggleActivePlayback, {
                        model.requestPlayerFull()
                        navigateAction(PlayerRoute)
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
                                // No header over the main tabs, and edge to edge: each page runs under the status bar
                                // ([topPadding] is only the status bar), but its scroll content starts below it
                                // (LocalOverlayTopInset), so nothing sits under the clock before scrolling. ReeView does
                                // the same with its film backdrop (reeViewTopInset).
                                Box(Modifier.fillMaxSize()) {
                                  CompositionLocalProvider(LocalOverlayTopInset provides if(route == ReeViewRoute) 0.dp else topPadding) {
                                    ShellPageContent(
                                        page = route,
                                        model = model,
                                        songId = "",
                                        songTab = 0,
                                        setSongTab = setSongTabAction,
                                        navigate = navigateAction,
                                        openSong = openSongAction,
                                        openPremium = openPremiumAction,
                                        songReturnPage = songReturnPage,
                                        explorePager = explorePager,
                                        exploreArtistKey = exploreArtistKey,
                                        setExploreArtist = { exploreArtistKey = it },
                                        targetLanguage = settings.targetLanguage,
                                        librarySearch = librarySearch,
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
                                val behind = mountedPage in behindHeaderRoutes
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
                                        openPremium = openPremiumAction,
                                        songReturnPage = songReturnPage,
                                        explorePager = explorePager,
                                        exploreArtistKey = exploreArtistKey,
                                        setExploreArtist = { exploreArtistKey = it },
                                        targetLanguage = settings.targetLanguage,
                                        librarySearch = librarySearch,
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
                                    ShellPageContent(
                                        page = route,
                                        model = model,
                                        songId = routeSongId,
                                        songTab = songTab,
                                        setSongTab = setSongTabAction,
                                        navigate = navigateAction,
                                        openSong = openSongAction,
                                        openPremium = openPremiumAction,
                                        songReturnPage = songReturnPage,
                                        explorePager = explorePager,
                                        exploreArtistKey = exploreArtistKey,
                                        setExploreArtist = { exploreArtistKey = it },
                                        targetLanguage = settings.targetLanguage,
                                        librarySearch = librarySearch,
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
      // Edge to edge on the main tabs: a soft wash of the page colour under the status bar keeps the clock readable over
      // content scrolled behind it; it fades out as the (always dark) ReeView tab slides in, following the finger.
      if(onMainTab) {
          // Full while no always-dark tab is in the pager: with ReeView hidden (ReeViewVisibility.kt) there is nothing
          // to fade the wash for; when it comes back, the wash fades out as its dark page slides in.
          val reeViewIndex = mainTabRoutes.indexOf(ReeViewRoute)
          StatusBarWash { if(reeViewIndex < 0) 1f else (1f - kotlin.math.abs(mainPager.currentPage + mainPager.currentPageOffsetFraction - reeViewIndex)).coerceIn(0f, 1f) }
      }
      // Sign-in (ورود با شمارهٔ موبایل) slides up over every page when a download needs an account.
      AccountSync()
      // Premium slides up over the page that asked for it (a locked song, film, topic or the account tab).
      if(premiumSheet) PremiumSheet { premiumSheet = false }
    }
    }
}

/** Pages away from the main tabs kept composed besides the one on screen (back to them is instant). */
internal const val MaxHiddenPages = 3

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
    openPremium: () -> Unit,
    songReturnPage: String,
    explorePager: PagerState,
    exploreArtistKey: String?,
    setExploreArtist: (String?) -> Unit,
    targetLanguage: String,
    // The Library's search, shared with the header above the pages (HeaderSearch.kt).
    librarySearch: HeaderSearchState,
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
            { navigate("review") }, openPremium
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
        "library" -> LibraryScreen(model, openSong, librarySearch.query, { librarySearch.query = "" })
        "profile" -> ProfileScreen(model, openPremium, openEqualizer = { navigate(EqualizerRoute) },
            openFloatingLyrics = { navigate(FloatingLyricsRoute) }, openStorage = { navigate(StorageRoute) })
        EqualizerRoute -> EqualizerScreen()
        StorageRoute -> StorageScreen(model)
        FloatingLyricsRoute -> FloatingLyricsScreen(model, openPremium)
        // The account tab (after Learn) and one kind's list from its chart.
        AccountRoute -> AccountTabScreen(model, targetLanguage, openCollection, openPremium, openSongs = { navigate(DownloadedSongsRoute) }) { navigate("profile") }
        DownloadedSongsRoute -> DownloadedSongsScreen(model, targetLanguage, openSong)
        CollectionRoute -> key(collectionVisit) {
            CollectionScreen(model, targetLanguage, com.hydro.reedance.domain.CollectionKind.of(collectionKind)
                ?: com.hydro.reedance.domain.CollectionKind.Words, openSong)
        }
    }
}

/**
 * The plain header of Settings and its kin: back at the start (48 dp) and the page name centred over the whole width
 * (kept clear of the back button on both sides so a long name never runs under it).
 */
@Composable private fun RowScope.PlainPageHeader(title: String, back: () -> Unit) {
    Box(Modifier.weight(1f).heightIn(min = 48.dp)) {
        PressIconButton(back, Modifier.size(48.dp).align(Alignment.CenterStart)) { AppIcon(UiIcons.Back, tr("بازگشت", "Back")) }
        Text(title, Modifier.align(Alignment.Center).padding(horizontal = 52.dp).semantics { heading() },
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The Library's header (the user's request): the same plain bar as [PlainPageHeader], with a magnifier at the end —
 * no search bar that is always there. Tapping the magnifier swaps the page name for [HeaderSearchField] inside the
 * header itself; the ✕ beside it closes the search (and drops the query) instead of leaving the page, and the system
 * back does the same ([goBack]). The bar keeps its 48 dp height in both states, so the page below never jumps.
 */
@Composable private fun LibraryPageHeader(title: String, back: () -> Unit, search: HeaderSearchState) {
    val open = search.open
    Box(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp).heightIn(min = 48.dp)) {
        AnimatedVisibility(!open, Modifier.align(Alignment.CenterStart), enter = fadeIn(tween(140)), exit = fadeOut(tween(90))) {
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                PressIconButton(back, Modifier.size(48.dp).align(Alignment.CenterStart)) { AppIcon(UiIcons.Back, tr("بازگشت", "Back")) }
                Text(title, Modifier.align(Alignment.Center).padding(horizontal = 52.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                PressIconButton({ search.show() }, Modifier.size(48.dp).align(Alignment.CenterEnd)) {
                    AppIcon(UiIcons.Search, tr("جست‌وجو در کتابخانه", "Search the library"))
                }
            }
        }
        AnimatedVisibility(open, Modifier.align(Alignment.CenterStart), enter = fadeIn(tween(160)), exit = fadeOut(tween(90))) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                PressIconButton({ search.close() }, Modifier.size(48.dp)) {
                    AppIcon(UiIcons.Cross, tr("بستن جست‌وجو", "Close search"))
                }
                HeaderSearchField(search.query, { search.query = it }, tr("جست‌وجو در این تب", "Search this tab"),
                    Modifier.weight(1f).padding(end = 8.dp))
            }
        }
    }
}
