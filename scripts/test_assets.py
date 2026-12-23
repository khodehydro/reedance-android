"""Host-side asset/schema checks; NOT a substitute for compiling or running Kotlin."""
import hashlib
import json
import pathlib
import re
import unittest
try:
    import PIL  # noqa: F401  (Pillow: only the two splash picture tests need it)
    HAS_PIL = True
except ImportError:
    HAS_PIL = False
import wave
import zipfile
import io
import base64
import struct
from jsonschema import Draft202012Validator
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

ROOT = pathlib.Path(__file__).resolve().parents[1]
FIX = ROOT / 'contracts/v1/fixtures'
ASSETS = ROOT / 'android/app/src'
def load(p): return json.loads(p.read_text())
def b64(s): return base64.urlsafe_b64decode(s + '=' * (-len(s) % 4))

def studio_key_hex(name):
    # Reedance Studio's fixed keys, embedded in every Android build (install/StudioEmbeddedKeys.kt).
    source = (ASSETS / 'main/java/com/hydro/reedance/install/StudioEmbeddedKeys.kt').read_text()
    return re.search(r'private const val %s = "([0-9a-f]{64})"' % name, source).group(1)

# Ed Sheeran lessons that share one cover, and which picture they share: the first song of each group.
ED_SHARED_COVERS = {
    'https://dl.reedance.ir/songs/en/02/01/01.png': {"A Little More", "Azizam", "Camera", "Don’t Look Down", "Freedom",
                                                     "Heaven", "In Other Words", "Old Phone", "Sapphire", "Satellite",
                                                     "Skeletons", "Symmetry"},
    'https://dl.reedance.ir/songs/en/02/09/09.png': {"Castle on the Hill", "Galway Girl", "Happier", "Perfect",
                                                     "Shape of You", "Supermarket Flowers"},
}


def ed_shared_cover(title):
    return next((url for url, titles in ED_SHARED_COVERS.items() if title in titles), None)

# The bar's tabs, in pager order (MainTabSwipe.kt): the ReeView slot is Explore's while ReeView is hidden
# (ui/ReeViewVisibility.kt), and the same switch gives ReeView the slot back.
TAB_ROUTES = 'listOf(PlayerRoute, if(ReeViewVisible) ReeViewRoute else "explore", "home", StudyHubRoute, AccountRoute)'

class AssetTests(unittest.TestCase):

    def test_directory_sync_uses_public_android_sdk_and_checks_descriptor(self):
        # Source regression guard only; native compilation/device fsync need Android CI.
        source = (ASSETS / 'main/java/com/hydro/reedance/install/PackInstaller.kt').read_text()
        self.assertNotIn('OsConstants.O_DIRECTORY', source)
        self.assertIn('Os.open(directory.path, android.system.OsConstants.O_RDONLY, 0)', source)
        self.assertIn('OsConstants.S_ISDIR(android.system.Os.fstat(fd).st_mode)', source)
        self.assertIn('android.system.Os.fsync(fd)', source)
        self.assertIn('finally { android.system.Os.close(fd) }', source)

    def test_mini_player_tracks_active_media_and_uses_solid_white_controls(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        shell = (ui / 'App.kt').read_text()
        mini = (ui / 'MiniPlayer.kt').read_text()
        model = (ASSETS / 'main/java/com/hydro/reedance/data/AppModel.kt').read_text()
        self.assertIn('model.activePlayback.collectAsStateWithLifecycle()', shell)
        # Every tab, the Player tab too: a tap opens the player with its full player (the queue plays from the player,
        # never from the song's lesson page).
        self.assertIn('model.requestPlayerFull()', shell)
        self.assertIn('navigateAction(PlayerRoute)', shell)
        self.assertIn('model::toggleActivePlayback', shell)
        mini_toggle = model.split('fun toggleActivePlayback()')[1].split('fun preparePlayback()')[0]
        self.assertNotIn('prepareMedia()', mini_toggle)
        self.assertNotIn('lesson.value', mini_toggle)
        # A solid blue tab (the Home blue) tucked behind the bar, with white controls.
        self.assertIn('.clip(MiniPlayerTabShape).background(MiniPlayerTabColor)', mini)
        self.assertIn('private val MiniPlayerTabColor = UiTint.Blue', mini)
        self.assertNotIn('BannerGradient(', mini)
        # The animated banner gradient and its shaders are gone with the old Home banner.
        self.assertFalse((ui / 'BannerGradient.kt').exists())
        self.assertFalse((ui / 'BannerMessages.kt').exists())
        self.assertIn('if(playing) tr("مکث", "Pause") else tr("پخش", "Play"), Modifier.size(17.dp), tint = Color.White)', mini)
        self.assertIn('UiIcons.PauseFilled else UiIcons.PlayFilled', mini)
        self.assertIn('Modifier.size(18.dp)', mini)
        self.assertIn('Modifier.size(30.dp).clip(CircleShape)', mini)
        self.assertIn('song.title', mini)
        self.assertIn('UiIcons.CoffeeFilled', mini)
        self.assertIn('if(shareDialog) ShareAppDialog', mini)
        self.assertIn('Intent.ACTION_SEND', mini)
        # The cover is decoded off the main thread by the shared artwork loaders.
        self.assertIn('installedArtwork(song.coverPath.takeIf { song.coverUrl.isBlank() }, size)', mini)
        self.assertIn('withContext(Dispatchers.IO)', (ui / 'InstalledArtwork.kt').read_text())
        icons = load(ASSETS / 'main/assets/uicons-provenance.json')['icons']
        for name in ['PlayFilled', 'PauseFilled', 'CoffeeFilled']:
            self.assertEqual(icons[name]['style'], 'Solid Rounded')
            self.assertTrue((ASSETS / ('main/res/drawable/' + icons[name]['drawable'] + '.xml')).exists())

    def test_player_metadata_navigation_palette_and_square_share_card(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        song = (ui / 'Song.kt').read_text()
        player = song.split('@Composable private fun PlayerPanel')[1]
        self.assertNotIn('Midnight Avenue', player)
        self.assertNotIn('Reedance Originals', player)
        self.assertIn('Foreign(data.s("title"), large = true)', player)
        self.assertIn('Text(data.s("artist")', player)
        self.assertIn('PlayerPanel(model, data, coverPath, song.s("coverUrl"), songLikes)', song)
        nav = (ui / 'FloatingNavigation.kt').read_text()
        # The open tab: a raised circle in the tab's colour with a white icon.
        self.assertIn('.background(circleColor, CircleShape)', nav)
        self.assertIn('AppIcon(shown.filled, null, Modifier.size(if(compact) 20.dp else 22.dp), Color.White)', nav)
        dialog = (ui / 'ShareAppDialog.kt').read_text()
        self.assertIn('Dialog(onDismissRequest = onDismiss)', dialog)
        self.assertIn('R.drawable.reedance_setup_mascot', dialog)
        self.assertNotIn('FluidPalette.Aurora', dialog)
        self.assertIn('UiIcons.ShareFilled', dialog)
        self.assertIn('verticalScroll(rememberScrollState())', dialog)
        self.assertIn('backgroundMotion.overlays++', dialog)
        self.assertIn('backgroundMotion.overlays--', dialog)
        icons = load(ASSETS / 'main/assets/uicons-provenance.json')['icons']
        self.assertEqual(icons['ShareFilled']['style'], 'Solid Rounded')

    def test_installed_song_entry_and_wave_controller(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        song = (ui / 'Song.kt').read_text()
        self.assertIn('model.cachedLesson(songId)', song)
        self.assertIn('var loading by remember(songId) { mutableStateOf(true) }', song)
        self.assertIn('SongEntryState.NOT_INSTALLED', song)
        self.assertIn('SongEntryState.LOADING', song)
        self.assertIn('try { model.openInstalled(songId) }', song)
        self.assertIn('SongArtwork(songId', song)
        self.assertIn('Modifier.size(40.dp).clip(CircleShape)', song)
        controller = song.split('@Composable private fun PlayerPanel')[1].split('/** Pinned compact')[0]
        self.assertNotIn('BannerGradient(', controller)
        self.assertIn('color = colors.surface, contentColor = colors.onSurface', controller)
        self.assertIn('ink = colors.primary, capsule = true', controller)
        self.assertIn('fontSize = 11.sp', controller)
        self.assertNotIn('Modifier.size(64.dp)', controller)
        self.assertIn('WaveSeekBar(', controller)
        wave = (ui / 'WaveSeekBar.kt').read_text()
        self.assertIn('Slider(value = value.coerceIn', wave)
        self.assertIn('Offset(end, center), Offset(size.width, center)', wave)
        self.assertIn('drawPath(path, ink', wave)
        self.assertIn('if(playing && !reduced && !paused && pageActive)', wave)
        self.assertIn('contentDescription = description', wave)
        self.assertIn('repeatOnLifecycle(Lifecycle.State.STARTED)', wave)

    def test_thumb_free_seek_compact_controller_and_entry_motion(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        wave = (ui / 'WaveSeekBar.kt').read_text()
        self.assertIn('} else Spacer(Modifier.size(0.dp))', wave)
        self.assertNotIn('background(Color.White, CircleShape)', wave)
        self.assertIn('Slider(value = value.coerceIn', wave)
        song = (ui / 'Song.kt').read_text()
        self.assertIn('scroll.firstVisibleItemIndex > 0', song)
        self.assertIn('AnimatedVisibility(available && (compactController || quizOpen)', song)
        self.assertIn('CompactSongController(model, data', song)
        self.assertIn('scroll.animateScrollToItem(0)', song)
        self.assertIn('BookmarkButton(', song)
        self.assertIn('model.toggleBookmark("song", songId, songId)', song)
        bookmark = (ui / 'BookmarkMotion.kt').read_text()
        self.assertIn('UiIcons.BookmarkFilled else UiIcons.Bookmark', bookmark)
        self.assertIn('AnimatedContent(saved', bookmark)
        self.assertIn('PressIconButton(onClick', bookmark)
        self.assertIn('selected = saved; stateDescription = state', bookmark)
        for name in ['App.kt', 'Song.kt', 'Components.kt', 'Catalog.kt']:
            code = (ui / name).read_text()
            self.assertNotIn('PageEntrance(', code)
            self.assertNotIn('.itemEntrance()', code)
        icons = load(ASSETS / 'main/assets/uicons-provenance.json')['icons']
        self.assertEqual('Solid Rounded', icons['BookmarkFilled']['style'])

    def test_dark_theme_uses_neutral_charcoal_surfaces_and_readable_text(self):
        import re
        source = (ASSETS / 'main/java/com/hydro/reedance/ui/Theme.kt').read_text()
        palette = source.split('internal val CharcoalDarkColors = darkColorScheme(')[1].split('internal val GroupedLightColors')[0]
        colors = {key: tuple(int(value[i:i+2], 16) / 255 for i in (2,4,6))
                  for key, value in re.findall(r'(\w+) = Color\(0x([A-F0-9]{8})\)', palette)}
        for role in ['background', 'surface', 'surfaceVariant', 'surfaceDim', 'surfaceBright',
                     'surfaceContainerLowest', 'surfaceContainerLow', 'surfaceContainer',
                     'surfaceContainerHigh', 'surfaceContainerHighest', 'primaryContainer',
                     'secondaryContainer', 'tertiaryContainer', 'outline', 'outlineVariant']:
            r, g, b = colors[role]
            self.assertEqual(r, g, role)
            self.assertEqual(g, b, role)
        def luminance(rgb):
            linear = [x / 12.92 if x <= .04045 else ((x + .055) / 1.055) ** 2.4 for x in rgb]
            return sum(x * w for x, w in zip(linear, [.2126, .7152, .0722]))
        for text, background in [('onBackground', 'background'), ('onSurface', 'surface'),
                                 ('onSurfaceVariant', 'surfaceContainerHighest'),
                                 ('onPrimaryContainer', 'primaryContainer'),
                                 ('onSecondaryContainer', 'secondaryContainer'), ('onPrimary', 'primary')]:
            a, b = sorted([luminance(colors[text]), luminance(colors[background])])
            self.assertGreaterEqual((b + .05) / (a + .05), 4.5, text)
        self.assertIn('surfaceTint = Color.Transparent', palette)
        self.assertIn('if(dark) CharcoalDarkColors', source)
        self.assertIn('else GroupedLightColors', source)
        light = source.split('internal val GroupedLightColors = lightColorScheme(')[1].split('@Composable fun tr')[0]
        for token in ['background = Paper', 'surface = Color.White', 'surfaceTint = Color.Transparent']:
            self.assertIn(token, light)

    def test_header_wordmark_uses_real_estedad_black_and_navigation_avoids_fullscreen_alpha(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        theme = (ui / 'Theme.kt').read_text()
        self.assertIn('BrandFont = FontFamily(Font(R.font.estedad_black, FontWeight.Black))', theme)
        # The main tabs have no header any more (test_main_tabs_have_no_header), so no wordmark or logo there.
        self.assertFalse((ui / 'MainHeader.kt').exists())
        font = (ASSETS / 'main/res/font/estedad_black.ttf').read_bytes()
        tables = struct.unpack_from('>H', font, 4)[0]
        weights = []
        for i in range(tables):
            tag, _, offset, _ = struct.unpack_from('>4sIII', font, 12 + 16 * i)
            if tag == b'OS/2': weights.append(struct.unpack_from('>H', font, offset + 4)[0])
        self.assertEqual([900], weights)
        provenance = load(ASSETS / 'main/assets/fonts-provenance.json')['headerWordmark']
        self.assertEqual(hashlib.sha256(font).hexdigest(), provenance['sha256'])
        app = (ui / 'App.kt').read_text()
        self.assertIn('Modifier.visiblePageLayout(active)', app)
        self.assertIn('pageStates.SaveableStateProvider(mountedPage)', app)

    def test_solid_minimized_players_icon_tabs_and_line_play_action(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        song = (ui / 'Song.kt').read_text()
        compact = song.split('@Composable private fun CompactSongController')[1]
        self.assertIn('color = MaterialTheme.colorScheme.surfaceContainerLowest', compact)
        self.assertNotIn('BannerGradient(', compact)
        full = song.split('@Composable private fun PlayerPanel')[1].split('@Composable private fun CompactSongController')[0]
        # The full player is a plain surface card now (the animated banner gradient is gone from it).
        self.assertIn('Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = colors.surface, contentColor = colors.onSurface)', full)
        self.assertNotIn('BannerGradient(', full)
        self.assertIn('model.playFromLine(songId, line.n("startMs"))', song)
        self.assertNotIn('Text(clock(line.n("startMs")))', song)
        self.assertNotIn('Tap a timestamp', song)
        lyric = (ui / 'LyricLine.kt').read_text()
        self.assertIn('PressIconButton(onPlay', lyric)
        self.assertIn('UiIcons.PauseFilled else UiIcons.PlayFilled', lyric)
        self.assertIn('if(mode == 1)', lyric)
        self.assertIn('interfaceDirection', lyric)
        self.assertIn('if(active) option.filledIcon ?: option.icon else option.icon', (ui / 'Components.kt').read_text())
        icons = load(ASSETS / 'main/assets/uicons-provenance.json')['icons']
        for name in ['Lyrics', 'Notes', 'Words', 'Phrases', 'Original', 'Lines', 'WordMode']:
            self.assertEqual('Regular Rounded', icons[name]['style'])
            self.assertEqual('Solid Rounded', icons[name + 'Filled']['style'])
            self.assertIn('filledIcon = UiIcons.' + name + 'Filled', (ui / 'LessonTabs.kt').read_text())
        model = (ASSETS / 'main/java/com/hydro/reedance/data/AppModel.kt').read_text()
        command = model.split('fun playFromLine(')[1].split('fun pause()')[0]
        self.assertLess(command.index('player.seekTo('), command.index('player.play()'))
        self.assertIn('player.currentMediaItem?.mediaId == songId', command)

    def test_no_demo_or_mock_catalog_ships_in_any_app_variant(self):
        catalog = load(ASSETS / 'main/assets/catalog_preview.json')
        distribution = load(ASSETS / 'main/assets/pack_distribution_default.json')['songs']
        self.assertTrue({'selena-gomez-a-year-without-rain', 'selena-gomez-come-get-it', 'selena-gomez-it-ain-t-me-with-selena-gomez', 'selena-gomez-kill-em-with-kindness', 'selena-gomez-let-me-get-me', 'selena-gomez-look-at-her-now'} <= {song['id'] for song in catalog})
        # Nothing ships that has no pack link, and every link belongs to a catalog entry.
        self.assertEqual(set(distribution), {song['id'] for song in catalog})
        self.assertTrue(all(not song.get('demo') and not song.get('bundledPack') for song in catalog))
        for song in catalog:
            source = distribution[song['id']]
            self.assertNotIn('manifestAsset', source)
            if 'manifestUrl' in source:
                self.assertTrue(source['manifestUrl'].startswith('https://'))
            else:
                self.assertTrue(source['packageUrl'].startswith('https://'))
        for variant in ['main', 'debug', 'release']:
            assets = ASSETS / variant / 'assets'
            self.assertFalse((assets / 'demo_lesson.json').exists())
            self.assertFalse((assets / 'midnight-avenue-demo.wav').exists())
        for file in (ASSETS / 'main/java').rglob('*.kt'):
            text = file.read_text()
            self.assertNotIn('installDemo', text)
            self.assertNotIn('restoreDemo', text)
            self.assertNotIn('midnight-avenue', text)

    def test_the_song_header_cover_is_centred_on_the_bar_itself(self):
        # The header's circular cover is centred on the whole bar, in its own layer, so the unequal buttons at the two
        # ends (one back button here, shortcut / bookmark / ⋯ there) cannot push it off-centre.
        song = (ASSETS / 'main/java/com/hydro/reedance/ui/Song.kt').read_text()
        header = song.split('// The cover sits in the middle of the bar itself')[1].split('if(commentsOn) LessonSectionSwitch')[0]
        self.assertIn('Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {', header)
        self.assertIn('Modifier.size(40.dp).clip(CircleShape).align(Alignment.Center)', header)
        # The buttons live in their own full-width row with one weighted gap, so the cover is not a sibling that they size.
        self.assertIn('Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {\n'
                      '                        PressIconButton(back)', header)
        self.assertIn('Spacer(Modifier.weight(1f))', header)
        self.assertNotIn('Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {', header)
        # Everything that was on the bar is still there.
        for token in ['PressIconButton(back)', 'AppIcon(UiIcons.AddToHome, shortcutLabel)', 'BookmarkButton(', 'SongMediaMenu(model, songId']:
            self.assertIn(token, header)

    def test_the_minimized_song_player_puts_the_text_left_and_the_buttons_right(self):
        # Minimized, the player keeps the expanded player's order: title and time on the left, replay and play/pause on
        # the right — also in Persian, where the row would otherwise mirror (text right, buttons left).
        song = (ASSETS / 'main/java/com/hydro/reedance/ui/Song.kt').read_text()
        compact = song.split('@Composable private fun CompactSongController')[1].split('@Composable private fun SentenceKindChips')[0]
        self.assertIn('CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {\n'
                      '                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)', compact)
        text = compact.index('Column(Modifier.weight(1f).clickable(onClick = expand)')
        replay = compact.index('PressIconButton({ model.seek(position - 10000) })')
        play = compact.index('PressIconButton(model::togglePlay)')
        self.assertLess(text, replay)
        self.assertLess(replay, play)
        # The expanded player does the same, so the two states read alike.
        full = song.split('@Composable private fun PlayerPanel')[1].split('@Composable private fun CompactSongController')[0]
        self.assertIn('CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr)', full)

    def test_the_lyrics_carry_a_premium_invitation_for_non_subscribers(self):
        # A small Premium card between the lyric lines, for learners without a subscription: every sixth line, at most
        # three times in a song, so it nudges without taking the page over.
        java = ASSETS / 'main/java/com/hydro/reedance'
        premium = (java / 'ui/Premium.kt').read_text()
        self.assertIn('internal const val LyricPromoEvery = 6', premium)
        self.assertIn('internal const val LyricPromoLimit = 3', premium)
        self.assertIn('internal fun lyricPromoAfterLine(index: Int): Boolean =\n'
                      '    (index + 1) % LyricPromoEvery == 0 && (index + 1) / LyricPromoEvery <= LyricPromoLimit', premium)
        # The rhythm itself: a sixty-line song gets three invitations, five or more lines apart, none in the first lines.
        every = int(re.search(r'LyricPromoEvery = (\d+)', premium).group(1))
        limit = int(re.search(r'LyricPromoLimit = (\d+)', premium).group(1))
        after = [i for i in range(60) if (i + 1) % every == 0 and (i + 1) // every <= limit]
        self.assertEqual(3, len(after))
        self.assertEqual([5, 11, 17], after)
        self.assertTrue(all(b - a > 5 for a, b in zip(after, after[1:])))
        # The card: crown, two lines, and a tap that opens the subscription sheet.
        promo = premium.split('@Composable internal fun LyricPremiumPromo(')[1].split('@Composable internal fun PremiumSheet(')[0]
        for token in ['AppIcon(UiIcons.CrownFilled', 'tr("پریمیوم ری‌دنس", "Reedance Premium")',
                      'tr("همهٔ آهنگ‌ها و تمرین‌ها باز می‌شن", "Every song and practice, unlocked")',
                      'Surface(onClick = openPremium']:
            self.assertIn(token, promo)
        # Only for readers without a subscription, and only inside the lyrics list (not the focused single line).
        song = (java / 'ui/Song.kt').read_text()
        self.assertIn('if(!subscribed && lyricPromoAfterLine(index)) Column(Modifier.fillMaxWidth(),', song)
        self.assertIn('LyricPremiumPromo { subscriptionInfo = true }', song)
        self.assertEqual(1, song.count('LyricPremiumPromo {'))

    def test_a_lyric_word_and_its_meaning_share_one_centre(self):
        # Word-by-word lyrics: the meaning sits exactly in the middle of its word (and the word in the middle of the
        # meaning), in the list too — the pair reads as one stack instead of drifting to one edge.
        line = (ASSETS / 'main/java/com/hydro/reedance/ui/LyricLine.kt').read_text()
        tokens = line.split('line.a("tokens").forEach { token ->')[1]
        self.assertIn('Column(action.then(mark).padding(horizontal = 3.dp, vertical = 8.dp),\n                                horizontalAlignment = Alignment.CenterHorizontally) {', tokens)
        self.assertNotIn('if(single) Alignment.CenterHorizontally else Alignment.Start', tokens)
        self.assertIn('Text(token.s("surface"), style = if(important) keyStyle else baseStyle, textAlign = TextAlign.Center)', tokens)
        self.assertIn('if(mode == 2) Text(token.tr("translation", fa), textAlign = TextAlign.Center,', tokens)
        # The film page's word-by-word lines already did this; the lyrics follow the same rule now.
        film = (ASSETS / 'main/java/com/hydro/reedance/ui/ReeViewCard.kt').read_text()
        self.assertIn('horizontalAlignment = if(mode == LinesWordByWord) Alignment.CenterHorizontally else Alignment.Start', film)

    def test_the_store_facts_row_fills_the_width_and_shows_the_grammar(self):
        # The store's facts strip lost its sideways scroll: every cell takes an equal share of the width, and the
        # grammar points sit next to the words (that slot used to be the empty one at the end of the row).
        page = (ASSETS / 'main/java/com/hydro/reedance/ui/SongDownloadScreen.kt').read_text()
        facts = page.split('@Composable private fun StoreFacts(')[1].split('\n}\n')[0]
        self.assertNotIn('horizontalScroll', facts)
        self.assertIn('Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).height(IntrinsicSize.Min),', facts)
        self.assertIn('FactCell(true, tr("گرامر", "Grammar"), tr("نکته", "points")', facts)
        self.assertIn('song.has("grammarCount")', facts)
        # Eight cells in code — likes and comments drop out on their own while the app has no server.
        self.assertEqual(8, facts.count('Modifier.weight(1f), compact = true)'))
        # The compact cell is a share of the row and ellipsises rather than pushing the row wider.
        self.assertIn('modifier: Modifier = Modifier, compact: Boolean = false, value: @Composable () -> Unit) {',
                      page)
        self.assertIn('val column = if(compact) Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 10.dp)', page)
        self.assertIn('Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,\n                maxLines = 1, overflow = TextOverflow.Ellipsis)', page)
        # The film page keeps the wide, at-least-92dp cells it had.
        film = (ASSETS / 'main/java/com/hydro/reedance/ui/ReeViewCatalog.kt').read_text()
        self.assertIn('if(size != null) FactCell(true, tr("حجم", "Size")', film)

    def test_demo_builds_open_premium_and_release_never_does(self):
        # The user tests on a demo install with no server to buy a subscription from: `debug` and `fastDemo` open every
        # Premium lesson, `release` never does. One choke point: PremiumEntitlement.active, which the whole app reads.
        subscription = (ASSETS / 'main/java/com/hydro/reedance/domain/Subscription.kt').read_text()
        self.assertIn('internal val DemoOpensPremium: Boolean = BuildConfig.DEMO_BUILD', subscription)
        self.assertIn('mutableActive.value = DemoOpensPremium || mutableState.value?.active == true || reward != null',
                      subscription)
        # BuildConfig.DEBUG would be wrong: fastDemo is the build that gets installed and it is not debuggable.
        self.assertNotIn('= BuildConfig.DEBUG', subscription)
        gradle = (ROOT / 'android/app/build.gradle.kts').read_text()
        debug = gradle.split('debug {')[1].split('}')[0]
        fast = gradle.split('create("fastDemo") {')[1].split('buildConfigField("boolean", "DEMO_BUILD", "true")')[0]
        release = gradle.split('release {')[1].split('}')[0]
        self.assertIn('buildConfigField("boolean", "DEMO_BUILD", "true")', debug)
        self.assertIn('isDebuggable = false', fast)
        self.assertIn('buildConfigField("boolean", "DEMO_BUILD", "false")', release)
        # Nothing else grants Premium: the flag is the only addition to the judgement, and the envelope still wins.
        self.assertIn('val active: StateFlow<Boolean> = mutableActive.asStateFlow()', subscription)
        self.assertIn('fun publish(nowMs: Long) {', subscription)

    def test_likes_and_comments_are_hidden_without_the_server(self):
        # Likes, comments and their count need the backend the app does not ship yet (domain/ServerFeatures.kt):
        # both store pages keep the section in the code but never compose it while Comments is off.
        page = (ASSETS / 'main/java/com/hydro/reedance/ui/SongDownloadScreen.kt').read_text()
        film = (ASSETS / 'main/java/com/hydro/reedance/ui/ReeViewCatalog.kt').read_text()
        flag = 'com.hydro.reedance.domain.ServerFeatures.Comments'
        self.assertIn('if(%s) item(key = "store-likes") {' % flag, page)
        self.assertIn('if(%s) item(key = "likes") {' % flag, film)
        # The facts strip drops likes and comments too (no dead "—" cell with no number behind it).
        self.assertIn('val social = %s' % flag, page)
        self.assertIn('StoreFacts(song, premium, subscribed, if(social) likes else null, comments?.size.takeIf { commentsOn && social })', page)
        features = (ASSETS / 'main/java/com/hydro/reedance/domain/ServerFeatures.kt').read_text()
        self.assertIn('val Comments: Boolean get() = Online', features)
        self.assertIn('const val Online = false', features)
        # Nothing was deleted: the section, its likes and the discussion pane are all still in the file.
        for token in ['@Composable internal fun LikesAndComments(', 'store.toggleLike', 'CommentsPane(']:
            self.assertIn(token, page)

    def test_the_artist_badge_takes_its_colour_from_the_cover(self):
        # Colour detection: an artist card's colour is read from the artist's own cover (the player's own saturated
        # tone) once the picture has loaded, so the count badge, the ring and the card's wash match the photo.
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        tone = (ui / 'ArtistTone.kt').read_text()
        for token in ['internal fun artistPhotoUrl(artist: ExploreArtist): String = artist.imageUrl.ifBlank {',
                      'internal fun rememberArtistTone(url: String, fallback: Color): Color',
                      'cachedRemoteCover(url) ?: remoteCover(context, url)',
                      'withContext(Dispatchers.Default) { coverTone(it) }',
                      'private val artistTones = java.util.concurrent.ConcurrentHashMap<String, Int>()',
                      'if(tone == null) noArtistTone += url else {',
                      'animateColorAsState(found ?: fallback, tween(500), label = "artist-tone")']:
            self.assertIn(token, tone)
        catalog = (ui / 'Catalog.kt').read_text()
        # The fixed palette is only the fallback until the photo is read; the badge, ring and wash all use the tone.
        self.assertIn('val tint = rememberArtistTone(artistPhotoUrl(artist), fallback)', catalog)
        self.assertNotIn('val tint = homeArtistColors[Math.floorMod', catalog)
        self.assertIn('val fallback = homeArtistColors[Math.floorMod(artist.key.hashCode(), homeArtistColors.size)]', catalog)
        for token in ['background(tint.copy(alpha = if(dark) .2f else .16f))',
                      'Box(Modifier.fillMaxSize().clip(CircleShape).background(tint).padding(3.dp))',
                      '.clip(CircleShape).background(tint), contentAlignment = Alignment.Center) {']:
            self.assertIn(token, catalog)
        # The photo the colour comes from is the photo the card draws.
        self.assertIn('val url = artistPhotoUrl(artist)', catalog)

    def test_ed_sheeran_is_artist_02_with_numbered_songs(self):
        # Artist 02 (Ed Sheeran): 43 lessons from the content repo's en/02 folder. The numbers follow that folder's
        # list order (alphabetical), and the link, the folder and the image of a song carry the same number:
        # https://dl.reedance.ir/songs/en/02/NN/NN.rdpack and .../NN/NN.png.
        artists = load(ASSETS / 'main/assets/artists.json')['artists']
        ed = next(a for a in artists if a['id'] == 'ed-sheeran')
        self.assertEqual(('Ed Sheeran', 'اد شیران', 'en'), (ed['name'], ed['nameFa'], ed['language']))
        # The artist photo follows the same layout: /songs/<lang>/<artist NN>/<artist NN>.<image>.
        self.assertEqual('https://dl.reedance.ir/songs/en/02/02.jpg', ed['imageUrl'])
        catalog = load(ASSETS / 'main/assets/catalog_preview.json')
        distribution = load(ASSETS / 'main/assets/pack_distribution_default.json')['songs']
        songs = [song for song in catalog if song['artist'] == 'Ed Sheeran']
        self.assertEqual(43, len(songs))
        # The list order of the content folder, pinned at both ends and in the middle.
        expected = {1: 'A Little More', 29: 'Perfect', 41: 'Thinking out Loud', 43: "You Need Me, I Don't Need You"}
        numbers = {}
        for song in songs:
            match = re.fullmatch(r'https://dl[.]reedance[.]ir/songs/en/02/(\d{2})/(\d{2})[.]rdpack',
                                 distribution[song['id']]['packageUrl'])
            self.assertIsNotNone(match, distribution[song['id']])
            self.assertEqual(match.group(1), match.group(2))
            numbers[int(match.group(1))] = song['title']
            self.assertEqual('en', distribution[song['id']]['language'])
            # The cover is normally the song's own number… (a song may share another's picture, see below).
            shared_cover = ed_shared_cover(song['title'])
            self.assertEqual(shared_cover or 'https://dl.reedance.ir/songs/en/02/%s/%s.png' % (match.group(1), match.group(2)),
                             song['coverUrl'], song['title'])
            # The song page's info block reads these from the catalog: all of it comes from the song's own draft.
            self.assertEqual('en', song['language'])
            self.assertIn(song['level'], ['A1', 'A2', 'B1', 'B2', 'C1', 'C2'])
            for key in ['vocabularyCount', 'grammarCount', 'questionCount']:
                self.assertGreater(song[key], 0, key)
            self.assertGreater(song['counts']['sentences']['total'], 0)
            self.assertGreater(song['counts']['notes']['total'], 0)
            # Studio 1.0.76 dropped the story, and these packs have no voice yet: nothing may claim either.
            self.assertIs(False, song['hasStory'])
            self.assertNotIn('has', song)
            # Three famous lessons are free; the catalog's word for Premium is `paid` (domain/PackAccess.kt).
            self.assertIn(song['access'], ('free', 'paid'))
            free = {s['title'] for s in songs if s['access'] == 'free'}
            self.assertEqual({'Perfect', 'Shape of You', 'Thinking out Loud'}, free)
            self.assertEqual(40, sum(1 for s in songs if s['access'] == 'paid'))
            self.assertNotIn('voiceBoxes', song)
            self.assertEqual(song['id'], song['distributionRef'])
            self.assertFalse(song['demo'])
        self.assertEqual(sorted(numbers), list(range(1, 44)))
        self.assertEqual(len(set(numbers.values())), 43)
        for number, title in expected.items():
            self.assertEqual(title, numbers[number], number)
        # Two groups share one picture each — the first song's of their group — instead of one link per lesson: the file
        # is fetched once (RemoteCover caches by URL) and every row of a group shows the same artwork.
        self.assertEqual(18, sum(len(titles) for titles in ED_SHARED_COVERS.values()))
        for url, titles in ED_SHARED_COVERS.items():
            shared = [song for song in songs if song['title'] in titles]
            self.assertEqual(len(titles), len(shared), url)
            for song in shared:
                self.assertEqual(url, song['coverUrl'], song['title'])
        self.assertIn('A Little More', ED_SHARED_COVERS['https://dl.reedance.ir/songs/en/02/01/01.png'])
        self.assertIn('Perfect', ED_SHARED_COVERS['https://dl.reedance.ir/songs/en/02/09/09.png'])

    def test_selena_gomez_songs_install_straight_from_their_pack_without_manifests(self):
        # Selena Gomez is artist 01: song NN lives at songs/en/01/NN/NN.<image ext> and NN.rdpack. Since Studio
        # 1.0.28 a song release is the .rdpack alone, so no latest.json/manifests ship in the app any more.
        self.assertFalse((ASSETS / 'main/assets/packs').exists())
        distribution = load(ASSETS / 'main/assets/pack_distribution_default.json')
        self.assertIn('dl.reedance.ir', distribution['allowedHosts'])
        for number, song in [(1, 'selena-gomez-a-year-without-rain'), (2, 'selena-gomez-come-get-it'), (3, 'selena-gomez-it-ain-t-me-with-selena-gomez'), (4, 'selena-gomez-kill-em-with-kindness'), (5, 'selena-gomez-let-me-get-me'), (6, 'selena-gomez-look-at-her-now')]:
            with self.subTest(song=song):
                entry = next(s for s in load(ASSETS / 'main/assets/catalog_preview.json') if s['id'] == song)
                self.assertEqual(('Selena Gomez', 'en'), (entry['artist'], entry['language']))
                # The download screen's content counts come from the catalog entry (taken from the song's draft).
                for key in ['vocabularyCount', 'grammarCount', 'questionCount']:
                    self.assertIsInstance(entry[key], int)
                    self.assertGreater(entry[key], 0)
                # Studio 1.0.74 (CATALOG_JSON_FA.md): sentences & expressions are counted under `counts` (no idiomCount).
                self.assertNotIn('idiomCount', entry)
                self.assertGreater(entry['counts']['sentences']['total'], 0)
                self.assertIs(True, entry['hasStory'])
                artists = load(ASSETS / 'main/assets/artists.json')['artists']
                self.assertIn(entry['artist'], [artist['name'] for artist in artists])
                base = 'https://dl.reedance.ir/songs/en/01/%02d/%02d' % (number, number)
                # The cover may be any image format; only the path (without extension) is fixed.
                self.assertRegex(entry['coverUrl'], '^' + re.escape(base) + r'[.](?i:png|jpe?g|webp|gif|bmp|hei[cf]|avif)$')
                # A simple name replaced in place on every release; no version is written in the app (#40).
                self.assertEqual({'language': 'en', 'packageUrl': base + '.rdpack'}, distribution['songs'][song])
        direct = (ASSETS / 'main/java/com/hydro/reedance/install/DirectSongPack.kt').read_text()
        for token in ['private val simple = Regex("^[a-z0-9][a-z0-9_-]{0,63}\\\\.rdpack$")', 'private val versioned = Regex("^v([0-9]{6,10})\\\\.rdpack$")',
                      'fun version(lesson: JsonObject): Int', 'fun check(packVersion: Int, name: PackName)']:
            self.assertIn(token, direct)
        installer = (ASSETS / 'main/java/com/hydro/reedance/install/PackInstaller.kt').read_text()
        self.assertIn('val version = DirectSongPack.version(lesson)\n            DirectSongPack.check(version, name)', installer)
        self.assertIn('header("Cache-Control", "no-cache")', installer)
        # Every download/validation failure explains itself (no bare "Failed requirement.").
        for token in ['Download is larger than expected', 'Host not allowed', 'Pack songId does not match the catalog',
                      'Pack language does not match the catalog', 'Audio duration does not match the lesson']:
            self.assertIn(token, installer)

    def test_item_bookmarks_are_icon_only_at_trailing_edge_and_lyric_pause_is_scoped(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        song = (ui / 'Song.kt').read_text()
        action = song.split('@Composable fun SaveAction')[1].split('@Composable private fun PlayerPanel')[0]
        self.assertIn('horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)', action)
        self.assertIn('ItemBookmarkButton(saved', action)
        self.assertNotIn('Text(', action)
        self.assertIn('playing && active && activePlayback?.songId == songId', song)
        self.assertIn(') model.pause()', song)
        self.assertIn('else model.playFromLine(', song)
        self.assertIn('if(playing) UiIcons.PauseFilled else UiIcons.PlayFilled', (ui / 'LyricLine.kt').read_text())

    def test_single_lyric_view_tracks_media_clock_and_preserves_list_mode(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        song = (ui / 'Song.kt').read_text()
        self.assertIn('singleLyric by rememberSaveable(songId)', song)
        self.assertIn('LessonTabs(tab, setTab, mode', song)
        self.assertIn('val visibleLines = lines.take(access.limit("lyrics"))', song)
        self.assertIn('item(key = "single-lyric"', song)
        self.assertIn('TimedLyricBox(model, songId, lines, visibleLines, renderLine)', song)
        helper = (ui / 'LyricLayout.kt').read_text()
        self.assertIn('lines.lastOrNull { it.n("startMs") <= positionMs } ?: lines.firstOrNull()', helper)
        self.assertNotIn('delay(', helper)

    def test_single_lyrics_centered_without_play_and_song_tabs_fill_width(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        lyric = (ui / 'LyricLine.kt').read_text()
        self.assertIn('if(!single) PressIconButton', lyric)
        self.assertIn('if(single) TextAlign.Center', lyric)
        self.assertIn('Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally)', lyric)
        song = (ui / 'Song.kt').read_text()
        self.assertIn('single = singleLyric', song)
        self.assertIn('LessonTabs(tab, setTab, mode', song)
        tabs = (ui / 'Components.kt').read_text()
        # Plain: one scrolling row of chips; expanded: equal cells filling the width.
        self.assertIn('if(!expanded) {', tabs)
        self.assertIn('Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())', tabs)
        self.assertIn('modifier = Modifier.weight(1f).selectable(active, role = Role.Tab', tabs)

    def test_connected_lesson_tabs_include_quiz_without_separate_button(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        song = (ui / 'Song.kt').read_text()
        self.assertNotIn('item(key = "quiz")', song)
        self.assertNotIn('item(key = "lyric-mode")', song)
        tabs = (ui / 'LessonTabs.kt').read_text()
        # The quiz is one tile of the same row (by its tab id, wherever the optional voices tile puts it).
        self.assertIn('if(id == QUIZ_TAB) onQuiz() else onTab(id)', tabs)
        self.assertIn('LessonTab(option, tabColor(option, index), tab == id, Modifier.weight(1f)', tabs)
        self.assertIn('val ids = listOfNotNull(0, GRAMMAR_TAB, if(notes) NOTES_TAB else null, WORDS_TAB, SENTENCES_TAB, if(voices) VOICES_TAB else null, QUIZ_TAB)', tabs)

    def test_database_v6_is_rebuilt_without_a_migration(self):
        # Deterministic packs (Studio 1.0.72): the pack tables lost their hash columns and, by the handoff rule, there is
        # no Room migration and no compatibility code: an older database is rebuilt from scratch.
        source = (ASSETS / 'main/java/com/hydro/reedance/data/Database.kt').read_text()
        self.assertIn('GameWordProgress::class], version = 6, exportSchema = false)', source)
        self.assertIn('.fallbackToDestructiveMigration(dropAllTables = true).build()', source)
        for gone in ['addMigrations', 'migration.Migration(', 'fallbackToDestructiveMigrationFrom', 'override fun migrate(']:
            self.assertNotIn(gone, source)
        tables = source.split('@Entity')
        installed = next(t for t in tables if 'class InstalledPackage(' in t)
        self.assertNotIn('sha', installed.split('@Dao')[0].lower())
        self.assertIn('activeVersionCode', installed)

    def test_language_scoped_learning_and_written_pronunciations(self):
        model = (ASSETS / 'main/java/com/hydro/reedance/data/AppModel.kt').read_text()
        self.assertIn('it.s("language") == prefs.targetLanguage', model)
        for token in ['combine(dao.bookmarks(), languageSongIds, settings)', 'combine(dao.reviews(), languageSongIds, settings)',
                      'combine(dao.results(), languageSongIds)', 'database.gradeReview(card.lexemeId, card.songId,']:
            self.assertIn(token, model)
        self.assertIn('dao.review(lexemeId, songId)', (ASSETS / 'main/java/com/hydro/reedance/data/ReviewGrading.kt').read_text())
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        library = (ui / 'Library.kt').read_text()
        self.assertIn('model.lessonForReview(songId)', (ui / 'ReviewScreen.kt').read_text())
        self.assertIn('model.libraryItem(mark)', (ui / 'LibraryBookmarkCard.kt').read_text())
        self.assertIn('model.removeBookmark(mark)', (ui / 'LibraryBookmarkCard.kt').read_text())
        for name in ['Song.kt', 'Quiz.kt', 'Components.kt']:
            self.assertNotIn('model.speak', (ui / name).read_text())
        extra = (ui / 'SongLearningExtras.kt').read_text()
        self.assertIn('.filter { it.isNotBlank() }.distinct()', extra)
        # The song quiz is a tile of the lesson tabs (the separate invitation card is gone).
        self.assertIn('singleLyric = !singleLyric }, openQuiz', (ui / 'Song.kt').read_text())

    def test_practice_choices_submit_on_tap_and_only_errors_wait_for_continue(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        quiz = (ui / 'Quiz.kt').read_text()
        self.assertIn('"choice" -> PracticeChoices(q, optionOrder, answer.singleOrNull(), checked, busy, persian = wording) { submit(listOf(it)) }', quiz)
        self.assertIn('if(index == questionIndex && !busy && checked == null && complete(q, submitted))', quiz)
        self.assertIn('if(q.s("type") != "choice" && q.s("type") != "speak") Action', quiz)
        self.assertIn('if(!checked!!.correct) Action', quiz)
        effect = quiz.split('val result = checked ?: return@LaunchedEffect')[1].split('val finished')[0]
        self.assertIn('if(result.correct && index < questionCount)', effect)
        self.assertIn('delay(850)', effect)
        self.assertIn('index++', effect)
        choices = (ui / 'PracticeChoices.kt').read_text()
        for token in ['id == question.s("correctId")', 'id == selected && !correct', 'UiTint.Green.copy(alpha = .16f)', 'UiTint.Red.copy(alpha = .14f)', 'disabledContainerColor = background', 'disabledContentColor = foreground', 'enabled = result == null && !busy', 'stateDescription = state']:
            self.assertIn(token, choices)

    def test_match_practice_uses_two_columns_measured_connections_and_solution(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        quiz = (ui / 'Quiz.kt').read_text()
        self.assertIn('"match" -> MatchBoard(', quiz)
        self.assertIn('if(q.s("type") == "match" && !checked!!.correct)', quiz)
        self.assertNotIn('if(!checked!!.correct ||', quiz)
        self.assertIn('MatchBoard(q, correctAnswer(q), true, false, onAnswer = {}, solution = true)', quiz)
        board = (ui / 'MatchBoard.kt').read_text()
        for token in ['Column(Modifier.weight(1f)', 'boundsInParent()', 'cubicTo(mid, y1, mid, y2, x2, y2)', 'if(pending != null) commit(', 'enabled && !checked && !solution', 'MatchGreen', 'MatchRed', 'stateDescription = state', 'answer.getOrNull(index) == meaning -> ""']:
            self.assertIn(token, board)
        self.assertNotIn('PressFilterChip', board)

    def test_match_grading_and_feedback_share_visible_meaning_equivalence(self):
        source = (ASSETS / 'main/java/com/hydro/reedance/domain/Learning.kt').read_text()
        self.assertIn('fun matchCorrectness(', source)
        self.assertIn('expected.s(meaningLanguage)', source)
        self.assertIn('chosen.s(meaningLanguage)', source)
        self.assertIn('expectedText.isNotBlank()', source)
        self.assertIn('counts[chosenId] == 1', source)
        self.assertIn('complete(q, answer) && matches.all { it }', source)
        self.assertIn('!matches[i]', source)
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        self.assertIn('matchCorrectness(question, values, if(fa) "fa" else "en")', (ui / 'MatchBoard.kt').read_text())
        self.assertIn('grade(q, submitted, data.s("locale"), if(fa) "fa" else "en")', (ui / 'Quiz.kt').read_text())

    def test_sentence_parts_return_individually_and_typing_has_translated_context(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        quiz = (ui / 'Quiz.kt').read_text()
        self.assertIn('"order" -> SentenceOrder(q, optionOrder, answer, checked, busy,', quiz)
        self.assertNotIn('Reset order', quiz)
        self.assertIn('typingSentenceMeaning(q, data, fa)', quiz)
        self.assertIn('shape = InsetControlShape, singleLine = true', (ui / 'LearningText.kt').read_text())
        self.assertIn('q.s("type") in listOf("order", "typing")', quiz)
        sentence = (ui / 'SentencePractice.kt').read_text()
        self.assertIn('answer.filterIndexed { i, _ -> i != index }', sentence)
        self.assertIn('order.filter { it !in answer }', sentence)
        self.assertIn('Color(0xFF176B3A)', sentence)
        self.assertIn('Color(0xFFA82232)', sentence)
        self.assertIn('disabledContentColor = foreground', sentence)
        self.assertIn('val editable = result == null && !busy', sentence)
        self.assertIn('question.tr("translation", fa)', sentence)
        self.assertNotIn('tr("explanation"', sentence)
        schema = load(ROOT / 'contracts/v1/lesson.schema.json')
        # These are optional so older signed/exported packages remain compatible.
        question = schema['$defs']['questionBase']
        self.assertIn('translationFa', question['properties'])
        self.assertNotIn('translationFa', question['required'])

    def test_teaching_language_is_persian_independent_of_ui_language(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        policy = (ASSETS / 'main/java/com/hydro/reedance/data/LearningLanguage.kt').read_text()
        self.assertIn('const val persian = true', policy)
        self.assertIn('const val meaningKey = "fa"', policy)
        # The lesson cards moved out of Song.kt into LearningCards.kt; the starter screen is gone.
        for name in ['Quiz', 'Components', 'LyricLine', 'MatchBoard', 'SongLearningExtras', 'LearningCards', 'ReviewScreen']:
            source = (ui / (name + '.kt')).read_text()
            self.assertIn('val fa = LearningLanguage.persian', source)
            # Song question wording follows the app language (with a Fa/En switch); meanings stay Persian.
            if name not in ('Quiz', 'ReviewScreen'):
                self.assertNotIn('LocalFa.current', source)
        self.assertIn('persian: Boolean = LearningLanguage.persian', (ui / 'PracticeChoices.kt').read_text())
        for name in ['Song', 'LibraryBookmarkCard']:
            self.assertNotIn('LocalFa.current', (ui / (name + '.kt')).read_text())
        self.assertIn('if(LocalFa.current) fa else en', (ui / 'Theme.kt').read_text())
        learning = (ASSETS / 'main/java/com/hydro/reedance/domain/Learning.kt').read_text()
        self.assertIn('meaningLanguage: String = LearningLanguage.meaningKey', learning)
        self.assertIn('val interfaceDirection = LayoutDirection.Rtl', (ui / 'LyricLine.kt').read_text())

    def test_learning_paragraph_direction_does_not_follow_interface_locale(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        helper = (ui / 'LearningText.kt').read_text()
        for token in ['fun PersianText(', 'modifier.fillMaxWidth()', 'textDirection = TextDirection.Rtl, textAlign = TextAlign.Right', '"rtl" -> true', '"ltr" -> false', 'textDirection = TextDirection.Ltr, textAlign = TextAlign.Left']:
            self.assertIn(token, helper)
        components = (ui / 'Components.kt').read_text()
        self.assertIn('LearningSection("توضیح") { PersianText(body) }', components)
        self.assertIn('LearningCell(cell?.cell(fa).orEmpty()', components)
        self.assertIn('textDirection = TextDirection.Ltr, textAlign =', components)
        quiz = (ui / 'Quiz.kt').read_text()
        self.assertIn('PersianText(q.questionText("prompt", wording)', quiz)
        self.assertIn('val explanationPersian = if(q.s("type") == "match") fa else wording', quiz)
        self.assertIn('q.questionText("explanation", explanationPersian)', quiz)
        self.assertIn('"typing" -> PracticeTypingField(', quiz)
        self.assertIn('PersianText(text, Modifier.weight(1f), color = foreground, persian = persianText)', (ui / 'PracticeChoices.kt').read_text())

    def test_song_question_cards_follow_app_language_without_a_switch(self):
        # The user's call: no Persian/English switch on any question card; the wording follows the app language and
        # each piece reads in the direction of the language it's shown in.
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        quiz = (ui / 'Quiz.kt').read_text()
        self.assertFalse((ui / 'QuestionLanguageSwitch.kt').exists())
        for gone in ['QuestionLanguageSwitch', 'languageOverride', 'bilingual', 'onLanguage']:
            self.assertNotIn(gone, quiz)
        for token in ['val appPersian = LocalFa.current',
                      'val wording = questionPersian(q, appPersian)',
                      'q.questionText("skill", wording)',
                      'val skillPersian = q.wordingPersian("skill", wording)', 'val promptPersian = q.wordingPersian("prompt", wording)',
                      'prompt = q.questionText("prompt", wording)', 'PersianText(prompt, style = (if(prompt.length <= 60) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge)',
                      '.copy(fontWeight = FontWeight.Bold), persian = promptPersian)',
                      'PersianText(prompt, style = promptStyle, color = palette.word, persian = promptPersian)',
                      'PracticeChoices(q, optionOrder, answer.singleOrNull(), checked, busy, persian = wording)',
                      'CompositionLocalProvider(LocalOwnTextAlignment provides true)']:
            self.assertIn(token, quiz)
        # Grading and match/order meanings keep the Persian teaching language.
        self.assertIn('grade(q, submitted, data.s("locale"), if(fa) "fa" else "en")', quiz)
        choices = (ui / 'PracticeChoices.kt').read_text()
        self.assertIn('persian: Boolean = LearningLanguage.persian', choices)
        self.assertIn('val (text, persianText) = choiceOptionText(option, fa)', choices)
        self.assertIn("learningCellRtl(text.substringBefore('\\n'), persian = persianText)", choices)
        # Match boxes read in their own text's direction; the order hint sits centred over a left-to-right sentence.
        match = (ui / 'MatchBoard.kt').read_text()
        self.assertIn('val ownRtl = learningCellRtl(text, persian = rtl)', match)
        self.assertIn('BidiText.anchorLatin(text)', match)
        self.assertIn('Modifier.fillMaxWidth().padding(12.dp),', (ui / 'SentencePractice.kt').read_text())

    def test_learning_cards_have_theme_aware_sections_and_shared_word_sheet(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        cards = (ui / 'LearningCards.kt').read_text()
        for token in ['fun WordLearningContent(', 'fun PhraseLearningContent(', 'LearningSection("معنی", accent = true)', 'LearningSection("تلفظ نوشتاری")', 'LearningSection("مثال در جمله")', 'LearningSection("کاربرد")', 'colors.secondaryContainer', 'colors.surfaceContainerLow', 'HorizontalDivider(', 'it.isNotBlank()']:
            self.assertIn(token, cards)
        self.assertNotIn('Color(0x', cards)
        song = (ui / 'Song.kt').read_text()
        self.assertIn('WordLearningContent(word, showTables = !access.locked', song)
        self.assertIn('SongWordLearningSheet(model, lesson, word', song)
        self.assertIn('WordLearningContent(word, showTables = !access.locked', cards)
        self.assertIn('PhraseLearningContent(item)', song)
        self.assertIn('ShareableSaveAction(model, data, word, "vocabulary", word.s("lexemeId"), !access.locked)', song)

    def test_home_banner_is_the_community_banner(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        res = ASSETS / 'main/res/drawable-nodpi'
        data = (res / 'home_banner_community.webp').read_bytes()[:30]
        # Lossy WebP (VP8): 14-bit width and height follow the frame tag and start code.
        self.assertEqual(b'VP8 ', data[12:16])
        width = int.from_bytes(data[26:28], 'little') & 0x3FFF
        height = int.from_bytes(data[28:30], 'little') & 0x3FFF
        self.assertAlmostEqual(width / height, 0.8, places=2)
        self.assertFalse((res / 'home_banner_reetalk.webp').exists())  # ReeTalk is out until a later update
        pager = (ui / 'HomePager.kt').read_text()
        self.assertNotIn('Color.Black.copy(alpha', pager.split('Box(Modifier.fillMaxSize().background(Brush.verticalGradient')[1].split('Column(')[0])
        self.assertIn('internal val ReviewBlue = Color(0xFF3557F5)', (ui / 'ReviewScreen.kt').read_text())
        for token in ['fun HomePager(openCommunity: () -> Unit)',
                      'HomeBanner("community", R.drawable.home_banner_community',
                      'kotlin.math.ceil(width * bannerHeightPerWidth)', 'Surface(onClick = banner.open']:
            self.assertIn(token, pager)
        # The old artwork is gone from the project, not just unused.
        self.assertFalse((res / 'home_banner_songs.webp').exists())
        self.assertFalse('home_banner_songs' in pager)
        # 1122×1402: the banner follows its own ratio, so nothing of the picture is cut off.
        self.assertIn('private const val bannerHeightPerWidth = 1402f / 1122f', pager)
        catalog = (ui / 'Catalog.kt').read_text()
        self.assertIn('val openSongs = { onArtist(null); explorePager.requestScrollToPage(0); explore() }', catalog)
        # The banner opens the channel (one helper, shared with the song page's Telegram card).
        self.assertIn('Box(Modifier.padding(top = 6.dp)) { HomePager { openTelegramChannel(context, telegramFailed) } }', catalog)
        card = (ui / 'SongTelegramCard.kt').read_text()
        self.assertIn('internal fun openTelegramChannel(context: android.content.Context, unavailable: String) {', card)
        self.assertIn('Surface(onClick = { openTelegramChannel(context, unavailable) }', card)


    def test_the_home_banner_carries_a_title_a_line_and_a_button(self):
        # The main Home banner is more than artwork: a title, a line about it and a call to action sit in its footer,
        # over a soft gradient shade rising from the bottom, so the words stay readable whatever the picture is.
        pager = (ASSETS / 'main/java/com/hydro/reedance/ui/HomePager.kt').read_text()
        for token in ['val titleFa: String, val titleEn: String, val subtitleFa: String, val subtitleEn: String,',
                      'val actionFa: String, val actionEn: String,',
                      # The shade is the app's blue (brand), not black, and it is nearly solid at the bottom edge.
                      'Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.54f to Color.Transparent,',
                      '0.70f to ReviewBlue.copy(alpha = .22f), 0.84f to ReviewBlue.copy(alpha = .50f),',
                      '0.92f to ReviewBlue.copy(alpha = .72f), 1f to ReviewBlue.copy(alpha = .86f)',
                      'Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()',
                      '.padding(start = 28.dp, end = 28.dp, bottom = 30.dp)',
                      'Text(title, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = Color.White)',
                      'Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = .88f))',
                      'PressButton(banner.open, shape = CircleShape,',
                      'colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF171719))',
                      'Text(action, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))',
                      'AppIcon(UiIcons.ChevronForward, null, Modifier.size(16.dp))']:
            self.assertIn(token, pager)
        # The words are the banner's own (app language), not the song list's: title, line and button come from the data.
        self.assertIn('val title = tr(banner.titleFa, banner.titleEn)', pager)
        self.assertIn('val action = tr(banner.actionFa, banner.actionEn)', pager)

    def test_the_song_story_is_gone_from_the_app(self):
        """Studio 1.0.76 deleted the song story (STORY_AUDIO_SYNC_FA.md is void): no reader, no page, no shelf."""
        source = ASSETS / 'main/java/com/hydro/reedance'
        for gone in ['ui/SongStory.kt', 'ui/StorySync.kt', 'ui/StoryReaderPrefs.kt']:
            self.assertFalse((source / gone).exists(), gone)
        for path in source.rglob('*.kt'):
            text = path.read_text(encoding='utf-8')
            self.assertNotIn('MediaGroup.STORY', text, str(path))
            self.assertNotIn('storyNarration', text, str(path))
            self.assertNotIn('CollectionKind.Stories', text, str(path))
            self.assertNotIn('story_reader', text, str(path))
        tabs = (source / 'ui/LessonTabs.kt').read_text(encoding='utf-8')
        self.assertNotIn('story', tabs.lower())
        self.assertIn('internal const val VOICES_TAB = 4', tabs)
        # The story audio and the per-box takes are never read; one `voice.mp3|m4a|wav` serves every box.
        voices = (source / 'install/VoiceValidation.kt').read_text(encoding='utf-8')
        self.assertIn('Regex("^voice\\\\.(mp3|m4a|wav)$")', voices)
        self.assertIn('voice-v-', voices)

    def test_the_voice_take_is_one_file_for_every_box(self):
        """Studio 1.0.76: `voices.audio` is the only narration, one `voice.<ext>` for every box (no `boxes[].audio`)."""
        schema = load(ASSETS / 'main/assets/lesson.schema.json')
        validator = Draft202012Validator(schema)
        audio = schema['$defs']['voiceAudio']
        self.assertEqual('^voice\\.(mp3|m4a|wav)$', audio['properties']['path']['pattern'])
        self.assertEqual(['audio/mpeg', 'audio/mp4', 'audio/wav'], audio['properties']['mimeType']['enum'])
        self.assertIn('audio', schema['$defs']['voices']['required'])
        self.assertNotIn('audio', schema['$defs']['voiceBox']['properties'])
        self.assertNotIn('durations', schema['$defs']['voiceBox']['properties'])
        self.assertFalse(schema['$defs']['voiceBox']['additionalProperties'])
        self.assertNotIn('audio', schema['$defs']['voicesDraft']['properties'])
        fixture = load(ROOT / 'contracts/v1/fixtures/voices.lesson.json')
        self.assertEqual([], [e.message for e in validator.iter_errors(fixture)])
        take = fixture['voices']['audio']
        self.assertEqual('voice.mp3', take['path'])
        self.assertEqual(231_700, take['durationMs'])
        self.assertEqual(['audio', 'boxes', 'teacher', 'version'], sorted(fixture['voices']))
        self.assertEqual(['durationMs', 'mimeType', 'path', 'sha256'], sorted(take))
        self.assertEqual(['v-1', 'v-2', 'v-3'], [box['id'] for box in fixture['voices']['boxes']])
        for box in fixture['voices']['boxes']:
            self.assertNotIn('audio', box)
            self.assertNotIn('durations', box)
            self.assertTrue(1 <= len(box['checks']) <= 3, box['id'])
            for check in box['checks']:
                if 'replayFromMs' in check:
                    self.assertTrue(0 <= check['replayFromMs'] < take['durationMs'])
        def errors(change):
            lesson = json.loads(json.dumps(fixture))
            change(lesson)
            return bool(list(validator.iter_errors(lesson)))
        self.assertTrue(errors(lambda l: l['voices'].pop('audio')), 'the take is required')
        self.assertTrue(errors(lambda l: l['voices']['boxes'][0].update(audio={'path': 'voice-v-1.mp3'})), 'no per-box audio')
        self.assertTrue(errors(lambda l: l['voices']['boxes'][0].update(durations=[1000])), 'no timings')
        for name in ['voice-v-1.mp3', 'voice-1.mp3', 'voice.ogg', 'story.mp3']:
            self.assertTrue(errors(lambda l, n=name: l['voices']['audio'].update(path=n)), name)
        for name, mime in [('voice.m4a', 'audio/mp4'), ('voice.wav', 'audio/wav')]:
            self.assertFalse(errors(lambda l, n=name, m=mime: l['voices']['audio'].update(path=n, mimeType=m)), name)
        source = ASSETS / 'main/java/com/hydro/reedance'
        voices = (source / 'install/VoiceValidation.kt').read_text(encoding='utf-8')
        for token in ['private val audioPath = Regex("^voice\\\\.(mp3|m4a|wav)$")', 'rule("V11"', 'rule("V12"']:
            self.assertIn(token, voices)
        model = (source / 'domain/SongVoices.kt').read_text(encoding='utf-8')
        self.assertIn('val audio = root.obj("audio")', model)
        # One player above the boxes: the tab builds it once and never a player per box.
        screen = (source / 'ui/VoicesScreen.kt').read_text(encoding='utf-8')
        self.assertIn('private fun TakePlayer(state: VoicesTabState)', screen)
        self.assertEqual(1, screen.count('VoicePlayer(context)'))
        self.assertIn('state.player.load(file, voices.audio.durationMs)', screen)
        self.assertNotIn('playToEnd', screen)
        self.assertNotIn('boxId, source, duration', screen)

    def test_splash_ends_when_stored_settings_equal_the_defaults(self):
        # A fresh install stores the default settings; the StateFlow does not emit an equal value, so the start-up must
        # wait on a flag of its own (waiting on `settings` kept the splash on screen forever).
        model = (ASSETS / 'main/java/com/hydro/reedance/data/AppModel.kt').read_text()
        self.assertIn('private val settingsLoaded = MutableStateFlow(false)', model)
        self.assertIn('preferences.flow.onEach { settingsLoaded.value = true }', model)
        self.assertEqual(2, model.count('withTimeoutOrNull(StartupWaitMs) { settingsLoaded.first { it } }'))
        # Pack clean-up waits for the global install lock (a download still running in the process holds it): never
        # before the splash ends; the catalog and artists get a bounded wait.
        self.assertIn('.catch { settingsLoaded.value = true }', model)
        self.assertIn('withTimeoutOrNull(StartupWaitMs) { catalogTask.join(); artistsTask.join() }', model)
        start = model[model.index('Nothing slow may hold the splash'):model.index('ready.value = true')]
        self.assertNotIn('.await()', start)
        app = (ASSETS / 'main/java/com/hydro/reedance/ui/App.kt').read_text()
        self.assertIn('LaunchedEffect(ready, needsSetup, signedOut) { if(ready && needsSetup && signedOut) setupOpen = true }', app)
        self.assertNotIn('settings.first { settingsLoaded }', model)

    def test_setup_is_light_and_uncluttered(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        setup = (ui / 'Setup.kt').read_text()
        self.assertIn('MaterialTheme(colorScheme = GroupedLightColors)', setup)
        app = (ui / 'App.kt').read_text()
        self.assertIn('val lightNavigation = if(inSetup && !showBrandSplash) true else lightBars', app)
        account = (ui / 'Account.kt').read_text()
        self.assertIn('shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), color = Color.White)', account)
        for gone in ('Your account stays safe', 'Songs and films to download', 'Learn a language with the songs and films you love',
                'For example 0912 345 6789'):
            self.assertNotIn(gone, account)

    def test_home_artists_have_a_section_title_and_cards(self):
        catalog = (ASSETS / 'main/java/com/hydro/reedance/ui/Catalog.kt').read_text()
        # Like «یادگیری با فیلم» and «آهنگ‌های تازه»: a title over the artists; «همه ›» opens Explore's Artists tab.
        for token in ['HomeSectionHeader(tr("آرتیست‌ها", "Artists")', 'UiIcons.UserFilled, TabTint.Artists, tr("همه", "All"), openArtists)',
                      'val openArtists = { onArtist(null); explorePager.requestScrollToPage(1); explore() }',
                      # The cards: tinted card, ringed photo with a count badge, name and "N songs"; edge-to-edge row.
                      '.background(tint.copy(alpha = if(dark) .2f else .16f))', 'homeArtistCountBadge(count, LocalFa.current)',
                      'contentPadding = PaddingValues(horizontal = 20.dp)', 'private val HomeArtistCardWidth = 112.dp']:
            self.assertIn(token, catalog)

    def test_app_defaults_to_light_mode(self):
        # Light unless the user picks dark (or "system") in Settings; a stored choice is kept.
        settings = (ASSETS / 'main/java/com/hydro/reedance/data/Settings.kt').read_text()
        self.assertIn('val theme: String = "light"', settings)
        self.assertIn('mode in listOf("system", "light", "dark") } ?: "light",', settings)
        self.assertNotIn('?: "dark"', settings)

    def test_tabs_use_my_learning_colour_chips_everywhere(self):
        ui = ROOT / 'android/app/src/main/java/com/hydro/reedance/ui'
        tabs = (ui / 'ColorTabs.kt').read_text(encoding='utf-8')
        for token in ['internal val TabPalette = listOf(UiTint.Blue', 'internal object TabTint', 'val Songs = UiTint.Blue', 'val Words = UiTint.Purple',
                      'val Grammar = UiTint.Teal', 'val Notes = UiTint.Sky', 'val Expressions = UiTint.Amber', 'val Voices = UiTint.Orange', 'fun tabColor(option: PillOption, index: Int)',
                      'if(active) tint else idle', 'if(active) Color.White else idle', 'tween(220)', 'snap()',
                      '@Composable internal fun ColorChip(', 'clip(CircleShape).background(fill)', 'tint = if(active) Color.White else tint']:
            self.assertIn(token, tabs)
        components = (ui / 'Components.kt').read_text(encoding='utf-8')
        self.assertIn('val color: Color? = null)', components)
        row = components[components.index('@Composable private fun PillTabRow('):components.index('internal val LocalDeckInteractive')]
        self.assertIn('ColorChip(option, tint, active', row)
        self.assertNotIn('surfaceBright', row)
        self.assertIn('animatedTabFill(active, tint, Color.Transparent)', row)  # the open cell fills with its colour
        collapsing = (ui / 'CollapsingPillTabs.kt').read_text(encoding='utf-8')
        strip = collapsing[collapsing.index('private fun LibraryTabStrip('):]
        self.assertIn('ColorChip(item, tabColor(item, index), active', strip)
        self.assertNotIn('surfaceBright', strip)
        lesson = (ui / 'LessonTabs.kt').read_text(encoding='utf-8')
        tile = lesson[lesson.index('@Composable private fun LessonTab('):]
        self.assertIn('animatedTabFill(selected, tint, Color.Transparent)', tile)
        self.assertNotIn('surfaceBright', tile)
        for token in ['color = TabTint.Words)', 'color = TabTint.Notes)', 'color = TabTint.Voices) else null']:
            self.assertIn(token, lesson)
        segmented = (ui / 'SegmentedControl.kt').read_text(encoding='utf-8')
        self.assertIn('color = thumb', segmented)
        self.assertNotIn('surfaceBright', segmented)
        self.assertIn('ColorChip(option, option.color!!, active', (ui / 'ReeViewHome.kt').read_text(encoding='utf-8'))
        self.assertIn('color = TabTint.Voices)', (ui / 'Library.kt').read_text(encoding='utf-8'))
        self.assertIn('color = TabTint.Sentences)', (ui / 'ReeViewCard.kt').read_text(encoding='utf-8'))
        self.assertIn('color = TabTint.Artists)', (ui / 'Catalog.kt').read_text(encoding='utf-8'))
        # Each tab's page in its chip's colour: buttons, seek bars and highlights (TabTinted / TintedLazyListScope).
        for token in ['@Composable internal fun TabTinted(tint: Color?, content: @Composable () -> Unit)', 'primary = tint, onPrimary = Color.White',
                      'surfaceContainerHigh = wash(.11f, .18f)', 'tint.copy(alpha = if(dark) night else light).compositeOver(base.surface)',
                      'internal class TintedLazyListScope(private val scope: LazyListScope, private val tint: Color) : LazyListScope by scope']:
            self.assertIn(token, tabs)
        self.assertIn('with(TintedLazyListScope(this, songTabTint(tab))) {', (ui / 'Song.kt').read_text(encoding='utf-8'))
        self.assertIn('VOICES_TAB -> TabTint.Voices', lesson)
        self.assertIn('TabTinted(libraryTabTint(page)) {', (ui / 'Library.kt').read_text(encoding='utf-8'))
        account = (ui / 'AccountTab.kt').read_text(encoding='utf-8')
        self.assertIn('TabTinted(kinds[page].color) { CollectionGrid(', account)
        self.assertIn('TabTinted(item.kind.color) {', account)
        self.assertIn('CollectionKind.Voices -> TabTint.Voices', account)
        card = (ui / 'ReeViewCard.kt').read_text(encoding='utf-8')
        self.assertIn('with(TintedLazyListScope(this, reeViewTabTint(shownTab))) {', card)
        self.assertIn('TabTinted(reeViewTabTint(TabPractice)) {', card)

    def test_song_quiz_is_an_in_page_tab(self):
        ui = ROOT / 'android/app/src/main/java/com/hydro/reedance/ui'
        tabs = (ui / 'LessonTabs.kt').read_text(encoding='utf-8')
        self.assertIn('internal const val QUIZ_TAB = 5', tabs)
        self.assertIn('val ids = listOfNotNull(0, GRAMMAR_TAB, if(notes) NOTES_TAB else null, WORDS_TAB, SENTENCES_TAB, if(voices) VOICES_TAB else null, QUIZ_TAB)', tabs)
        self.assertIn('LessonTab(option, tabColor(option, index), tab == id, Modifier.weight(1f), compact = compact)', tabs)
        self.assertIn('QUIZ_TAB -> TabTint.Questions', tabs)
        song = (ui / 'Song.kt').read_text(encoding='utf-8')
        self.assertIn('else { if(tab != QUIZ_TAB) model.pause(); setTab(QUIZ_TAB) }', song)
        self.assertIn('val quizOpen = tab == QUIZ_TAB && available && !access.locked', song)
        self.assertIn('if(quizOpen) TabTinted(songTabTint(QUIZ_TAB)) { SongQuizTab(model, lesson!!, modifier.fillMaxWidth(), openReview) }', song)
        self.assertIn('if(tab == QUIZ_TAB && access.locked) setTab(0)', song)
        quiz = (ui / 'Quiz.kt').read_text(encoding='utf-8')
        self.assertIn('@Composable internal fun SongQuizTab(model: AppModel, data: JsonObject, modifier: Modifier, openReview: () -> Unit)', quiz)
        app = (ui / 'App.kt').read_text(encoding='utf-8')
        self.assertIn('{ navigate("review") }, openPremium', app)
        self.assertNotIn('song-story', app)
        self.assertNotIn('{ navigate("quiz") }', app)

    def test_question_cards_and_progress_in_the_app_look(self):
        ui = ROOT / 'android/app/src/main/java/com/hydro/reedance/ui'
        quiz = (ui / 'Quiz.kt').read_text(encoding='utf-8')
        # One card: the road-line progress on top (a dash per question) and the question sliding beneath it.
        self.assertIn('else GroupedCard {', quiz)
        self.assertIn('QuestionSegments(grades.map { it.second.correct }, questionIndex, questionCount, restart?.takeIf { !busy },', quiz)
        segments = quiz[quiz.index('@Composable private fun QuestionSegments('):quiz.index('@Composable private fun PlainQuestionCard(')]
        for token in ['repeat(count) { i ->', 'Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(fill))',
                      'i < answers.size -> if(answers[i]) colors.primary else UiTint.Red.copy(alpha = .7f)', 'i == index -> colors.primary.copy(alpha = .32f)',
                      'JalaliText.digits("$shown/$count", fa)', 'AppIcon(UiIcons.Repeat']:
            self.assertIn(token, segments)
        self.assertNotIn('QuestionProgress(', quiz)
        card = quiz[quiz.index('@Composable private fun PlainQuestionCard('):]
        self.assertNotIn('GroupedCard', card.split('\n}\n')[0])
        self.assertIn('.clip(InsetControlShape).background(colors.surfaceContainer).padding(12.dp)', card)
        self.assertIn('val tint = if(correct) UiTint.Green else UiTint.Red', quiz)
        self.assertIn('else PlainRoundSummary(title, correctCount, questionCount)', quiz)
        self.assertIn('AnswerStatePill(g.correct)', quiz)
        # No sheets fanned out behind the card.
        components = (ui / 'Components.kt').read_text(encoding='utf-8')
        self.assertIn('val fanned = sheetColor.alpha > 0f', components)
        self.assertIn('padding(top = if(fanned) 21.dp else 0.dp)', components)
        choices = (ui / 'PracticeChoices.kt').read_text(encoding='utf-8')
        self.assertIn('correct -> UiTint.Green.copy(alpha = .16f).compositeOver(surface)', choices)
        self.assertIn('else if(selected == id) "●" else null', choices)

    def test_essentials_sheet_lists_take_their_chip_colours(self):
        ui = (ROOT / 'android/app/src/main/java/com/hydro/reedance/ui/SongHighlights.kt').read_text(encoding='utf-8')
        sheet = ui[ui.index('@Composable internal fun SongHighlightsSheet('):]
        for token in ['HighlightSection(tr("لغت‌ها", "Words"), highlights.vocabulary, TabTint.Words, UiIcons.WordsFilled)',
                      'HighlightSection(tr("گرامر", "Grammar"), highlights.grammar, TabTint.Grammar, UiIcons.NotesFilled)',
                      'HighlightSection(tr("جمله‌ها و اصطلاحات", "Sentences & expressions"), highlights.sentences, TabTint.Expressions, UiIcons.PhrasesFilled)',
                      'AppIcon(section.icon, null, Modifier.size(18.dp), tint = tint)', 'TabTinted(tint) {']:
            self.assertIn(token, sheet)
        self.assertIn('color = if(summary) colors.surfaceContainer else', ui)

    def test_sentences_and_notes_follow_studio_1_0_74(self):
        # ANDROID_SENTENCES_NOTES_PROMPT_FA.md: one `sentences` list with a kind, separate `notes`, no idioms shape.
        java = ROOT / 'android/app/src/main/java/com/hydro/reedance'
        kinds = (java / 'domain/LessonKinds.kt').read_text(encoding='utf-8')
        for kind, fa, en in [('sentence', 'جملهٔ کاربردی', 'Useful sentence'), ('idiom', 'اصطلاح', 'Idiom'),
                             ('expression', 'عبارت ثابت', 'Expression'), ('phrasalVerb', 'فعل عبارتی', 'Phrasal verb'),
                             ('slang', 'عامیانه', 'Slang'), ('culture', 'نکتهٔ فرهنگی', 'Culture'),
                             ('background', 'پیش‌زمینه', 'Background'), ('colloquial', 'محاوره و شکسته', 'Colloquial'),
                             ('pronunciation', 'تلفظ', 'Pronunciation'), ('usage', 'کاربرد واقعی', 'Usage'),
                             ('mistake', 'اشتباه رایج فارسی‌زبان‌ها', 'Common mistake'), ('humor', 'شوخی و طعنه', 'Humor'),
                             ('listening', 'شنیدن (وصل‌گویی، حذف)', 'Listening')]:
            self.assertIn(f'"{kind}" to ("{fa}" to "{en}")', kinds)
        schema = load(ROOT / 'contracts/v1/lesson.schema.json')
        self.assertEqual(['sentence', 'idiom', 'expression', 'phrasalVerb', 'slang'], schema['$defs']['sentenceKind']['enum'])
        self.assertEqual(['culture', 'background', 'colloquial', 'pronunciation', 'usage', 'mistake', 'humor', 'listening'],
                         schema['$defs']['noteKind']['enum'])
        self.assertNotIn('idioms', schema['properties'])
        for path in (ROOT / 'android/app/src/main').rglob('*.kt'):
            text = path.read_text(encoding='utf-8')
            for old in ['"idioms"', 'idiomId', '"phrases"', 'TabTint.Phrases', 'CollectionKind.Phrases']:
                self.assertNotIn(old, text, path)
        sheet = (java / 'ui/LineLearningSheet.kt').read_text(encoding='utf-8')
        self.assertIn('listOf(tr("گرامر", "Grammar"), tr("نکته‌ها", "Notes"), tr("جمله‌ها و اصطلاحات", "Sentences & expressions"), tr("لغات", "Words"))', sheet)
        self.assertIn('listOf(TabTint.Grammar, TabTint.Notes, TabTint.Expressions, TabTint.Words)', sheet)
        self.assertIn('rememberPagerState(initialPage = learning.firstTab)', sheet)
        reeview = (java / 'ui/ReeViewCard.kt').read_text(encoding='utf-8')
        self.assertIn('listOf(TabTint.Grammar, TabTint.Notes, TabTint.Expressions, TabTint.Words)', reeview)
        song = (java / 'ui/Song.kt').read_text(encoding='utf-8')
        for token in ['LessonKinds.sentenceKindsIn(all)', 'SentenceKindChips(kinds, all.size, kind)', 'ColorChip(PillOption(tr("همه", "All"))',
                      'LessonNoteContent(note)', 'notes = hasNotes)']:
            self.assertIn(token, song)
        download = (java / 'ui/SongDownloadScreen.kt').read_text(encoding='utf-8')
        for token in ['tr("گرامر", "Grammar"), count("grammarCount")', 'tr("جمله‌ها و اصطلاحات", "Sentences & expressions"), total("sentences")',
                      'tr("نکته‌ها", "Notes"), total("notes")']:
            self.assertIn(token, download)
        highlights = (java / 'ui/SongHighlights.kt').read_text(encoding='utf-8')
        self.assertIn('جمله و اصطلاح', highlights)

    def test_book_lesson_parts_and_discussion_take_their_chip_colours(self):
        ui = ROOT / 'android/app/src/main/java/com/hydro/reedance/ui'
        words = (ui / 'EssentialWords.kt').read_text(encoding='utf-8')
        self.assertIn('TabTinted(partTint(parts[page])) { Box(Modifier.fillMaxSize()) {', words)
        tints = words[words.index('private fun partTint(part: LessonPart): Color'):]
        for token in ['LessonPart.WORDS -> UiTint.Blue', 'LessonPart.SENTENCES -> UiTint.Orange', 'LessonPart.STORY -> UiTint.Purple',
                      'LessonPart.PRACTICE -> UiTint.Pink', 'LessonPart.SPELLING -> UiTint.Green']:
            self.assertIn(token, tints)
        self.assertIn('val key = base.copy(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)', words)
        self.assertNotIn('پررنگ و آبی‌اند', words)
        comments = (ui / 'Comments.kt').read_text(encoding='utf-8')
        self.assertIn('TabTinted(TabTint.Comments) { CommentsPaneContent(thread, modifier, lineQuote, onLineQuote, onOpenQuote, focusComposer) }', comments)

    def test_main_navigation_has_a_colour_per_tab(self):
        nav = (ROOT / 'android/app/src/main/java/com/hydro/reedance/ui/FloatingNavigation.kt').read_text(encoding='utf-8')
        tints = nav[nav.index('internal fun navigationTint(id: String): Color'):]
        # Explore is the tab beside Home now (ReeView is hidden), with a colour of its own: the Player's orange would
        # have put two orange circles next to each other.
        for token in ['"home" -> UiTint.Blue', 'PlayerRoute -> UiTint.Orange', '"explore" -> UiTint.Pink',
                      'ReeViewRoute -> UiTint.Red', 'StudyHubRoute -> UiTint.Green', 'AccountRoute -> UiTint.Purple']:
            self.assertIn(token, tints)
        bar = nav[nav.index('@Composable fun FloatingNavigation('):]
        # Floating and detached: a white card with big rounded corners and a bump in its top edge, on a soft shadow,
        # no border on white. The open tab is a raised circle in its colour sitting in the bump; the user's call: when
        # another tab opens, the circle and the bump slide over to it (not a static Home circle).
        for token in ['NavigationBarShape(rise, corner = 28.dp, bumpHalfWidth = 54.dp, position = position)',
                      '.shadow(8.dp, shape, clip = false).background(surface, shape)',
                      'if(dark) Modifier.border(', 'start.forEachIndexed { i, destination -> Slot(destination, i) }', 'Slot(home, start.size)',
                      'end.forEachIndexed { i, destination -> Slot(destination, start.size + 1 + i) }',
                      'val positionState = animateFloatAsState(target.toFloat(),', 'if(reduced) snap() else spring(dampingRatio = .78f, stiffness = 380f)',
                      'placeable.placeRelative((pad + slot * positionState.value).roundToInt(), 0)',
                      # the circle in the tab's full colour (a white lift made ReeView's red look washed out)
                      'val circleColor by animateColorAsState(navigationTint(open.id),', '.background(circleColor, CircleShape)',
                      'lerp(color, Color.White, if(theme.surface.luminance() < .5f) .12f else .12f * night)',
                      'AppIcon(shown.filled, null',
                      # five equal slots, each with its icon and name (no width jump)
                      'Modifier.weight(1f).fillMaxHeight()', 'style = MaterialTheme.typography.labelSmall',
                      # the open tab: filled icon and name in its colour
                      'if(active) destination.filled else destination.outline',
                      'animateColorAsState(if(active) lifted(navigationTint(destination.id)) else theme.onSurfaceVariant']:
            self.assertIn(token, bar)
        self.assertNotIn('homeBlue', bar)
        # The bump follows the slot in the reading direction (Persian: the first slot is on the right).
        self.assertIn('val cx = if(layoutDirection == LayoutDirection.Rtl) w - fromStart else fromStart', nav)
        self.assertNotIn('capsule', bar)
        # Player and the slot beside Home (Explore now, ReeView when its switch is on) on one side, Learn and Account
        # on the other; the pager has the same order.
        self.assertLess(bar.index('Destination(PlayerRoute'), bar.index('if(ReeViewVisible) Destination(ReeViewRoute'))
        self.assertLess(bar.index('if(ReeViewVisible) Destination(ReeViewRoute'), bar.index('else Destination("explore"'))
        self.assertLess(bar.index('val end = listOf('), bar.index('Destination(StudyHubRoute'))
        self.assertLess(bar.index('Destination(StudyHubRoute'), bar.index('Destination(AccountRoute'))
        swipe = (ROOT / 'android/app/src/main/java/com/hydro/reedance/ui/MainTabSwipe.kt').read_text(encoding='utf-8')
        self.assertIn(TAB_ROUTES, swipe)

    def test_song_player_seek_bar_in_the_app_look(self):
        ui = ROOT / 'android/app/src/main/java/com/hydro/reedance/ui'
        song = (ui / 'Song.kt').read_text(encoding='utf-8')
        panel = song[song.index('@Composable private fun PlayerPanel('):song.index('/** Pinned compact')]
        self.assertIn('ink = colors.primary, capsule = true', panel)
        self.assertIn('fontSize = 11.sp, color = colors.onSurfaceVariant', panel)
        wave = (ui / 'WaveSeekBar.kt').read_text(encoding='utf-8')
        for token in ['interpolate: Boolean = false, capsule: Boolean = false', 'interactionSource = interaction',
                      'animateDpAsState(if(dragged || pressed) 20.dp else 14.dp', 'val thick = 6.dp.toPx()',
                      'drawRoundRect(ink.copy(alpha = if(enabled) .16f else .08f)', 'return@Canvas']:
            self.assertIn(token, wave)
        # The song story is gone with Studio 1.0.76: no reader, no story wave, no story prefs.
        for gone in ['SongStory.kt', 'StorySync.kt', 'StoryReaderPrefs.kt']:
            self.assertFalse((ui / gone).exists(), gone)

    def test_share_app_dialog_in_the_setup_look(self):
        dialog = (ROOT / 'android/app/src/main/java/com/hydro/reedance/ui/ShareAppDialog.kt').read_text(encoding='utf-8')
        for token in ['val brand = colorResource(R.color.reedance_splash_background)', '.clip(LargePanelShape).background(brand)',
                      'Image(painterResource(R.drawable.reedance_setup_mascot), null, Modifier.width(104.dp).aspectRatio(ShareMascotAspect))',
                      'RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(colors.surface)',
                      'containerColor = brand', 'backgroundMotion.overlays++', 'verticalScroll(rememberScrollState())']:
            self.assertIn(token, dialog)
        for gone in ['BannerGradient', 'FluidPalette', '0xFF180923', '0xFFFFD4C6']:
            self.assertNotIn(gone, dialog)
        # See-through glyphs from the app's own icon pack drift restlessly behind the mascot (draw-only, still when reduced).
        self.assertIn('FloatingSky(Modifier.matchParentSize())', dialog)
        sky = dialog[dialog.index('@Composable internal fun FloatingSky('):]
        for token in ['if(reduced) return@LaunchedEffect', 'withFrameNanos { clock.floatValue =', '.graphicsLayer {',
                      'translationX = (sin(t * .9f + s) * .6f + sin(t * 1.7f + s * 2.3f) * .4f)', 'rotationZ =', 'tint = Color.White']:
            self.assertIn(token, sky)
        for glyph in ['UiIcons.StarFilled', 'UiIcons.DarkFilled', 'UiIcons.SparklesFilled', 'UiIcons.PlanetFilled', 'UiIcons.MusicNoteFilled']:
            self.assertIn(glyph, dialog)
        icons = load(ASSETS / 'main/assets/uicons-provenance.json')['icons']
        for name, glyph in [('StarFilled', 'star'), ('SparklesFilled', 'sparkles'), ('PlanetFilled', 'planet-ringed'), ('MusicNoteFilled', 'music-note')]:
            self.assertEqual((icons[name]['glyph'], icons[name]['style']), (glyph, 'Solid Rounded'))
            self.assertTrue((ASSETS / 'main/res/drawable' / (icons[name]['drawable'] + '.xml')).exists(), name)

    def test_premium_sheet_is_simple_in_the_setup_look(self):
        ui = ROOT / 'android/app/src/main/java/com/hydro/reedance/ui'
        premium = (ui / 'Premium.kt').read_text(encoding='utf-8')
        sheet = premium[premium.index('@Composable private fun PremiumSheetContent('):]
        # The brand card with the setup mascot and the share dialog's floating sky; the brand blue action.
        for token in ['val brand = colorResource(R.color.reedance_splash_background)', '.clip(GroupedCardShape).background(brand)',
                      'FloatingSky(Modifier.matchParentSize())', 'Image(painterResource(R.drawable.reedance_setup_mascot)',
                      'containerColor = brand, contentColor = Color.White', 'PremiumPlan("سه‌ماهه", "۵۶۰٬۰۰۰", "یه ماه رایگان", quarterly, brand)',
                      'role = Role.RadioButton', 'InviteRewardSection()']:
            self.assertIn(token, sheet)
        # No feature list, no big plan cards, no SnappPay card.
        for gone in ['premiumBenefits', 'PremiumBenefit', 'GroupedSectionTitle("امکانات پریمیوم")', 'GroupedSectionTitle("انتخاب طرح")',
                     'fun SnappPayCard', 'containerColor = UiTint.Amber']:
            self.assertNotIn(gone, premium)
        self.assertIn('@Composable internal fun FloatingSky(modifier: Modifier)', (ui / 'ShareAppDialog.kt').read_text(encoding='utf-8'))

    def test_persian_by_default_and_song_tiles_start_left(self):
        main = ROOT / 'android/app/src/main/java/com/hydro/reedance'
        settings = (main / 'data/Settings.kt').read_text(encoding='utf-8')
        # Persian until the user picks English; a stored English choice is kept.
        self.assertIn('data class Settings(val language: String = "fa",', settings)
        self.assertIn('Settings(it[language]?.takeIf { code -> code in listOf("en", "fa") } ?: "fa",', settings)
        catalog = (main / 'ui/Catalog.kt').read_text(encoding='utf-8')
        tile = catalog[catalog.index('@Composable internal fun SongTile('):]
        tile = tile[:tile.index('\n}\n')]
        self.assertIn('CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr)', tile)
        self.assertIn('Text(song.s("artist"), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall,', tile)
        self.assertGreaterEqual(tile.count('textAlign = TextAlign.Left'), 2)
        download = (main / 'ui/SongDownloadScreen.kt').read_text(encoding='utf-8')
        similar = download[download.index('@Composable private fun SimilarTile('):]
        self.assertIn('textDirection = TextDirection.Ltr', similar)
        self.assertIn('textAlign = TextAlign.Left', similar)
        similar = similar[:similar.index('\n}\n')]
        # Two title lines are always reserved so the status lines align; no rounded clip cuts the status text.
        self.assertIn('Box(Modifier.fillMaxWidth().height(twoLines)', similar)
        self.assertIn('measurer.measure("Ag\\nAg", titleStyle)', similar)
        self.assertNotIn('.clip(', similar)

    def test_informal_persian_uses_ro_not_ra(self):
        # The user's rule: a sentence that talks to the user informally (تو: «بنویس»، «دادی»، «نظرت») is written fully
        # informal, so the object marker is «رو», never «را» («نظرت رو بنویس یا سؤالت رو بپرس»). Formal lines (…کنید) keep «را».
        imperative = re.compile(r'(?<![\w\u200c])(کن|بده|بنویس|بساز|بزن|ببین|بگیر|بکش|بشنو|بگذار|بذار|بفرست|بپرس|نکن|نگه دار|ببُر|نبُر|یاد بگیر)(?![\w\u200c])')
        second = re.compile(r'(دادی|کردی|نوشتی|می‌بینی|می‌پذیری|می‌کنی|داری|پسندیده‌ای|پسندیده‌اید)(?![\w\u200c])')
        ra = re.compile(r'(?<![\w\u200c])را(?![\w\u200c])')
        bad = []
        files = list((ASSETS / 'main/java').rglob('*.kt')) + list((ASSETS / 'main/res').rglob('*.xml'))
        for path in files:
            for number, line in enumerate(path.read_text(encoding='utf-8').splitlines(), 1):
                for text in re.findall(r'"((?:[^"\\]|\\.)*)"|>([^<]*)<', line):
                    text = text[0] or text[1]
                    if ra.search(text) and (imperative.search(text) or second.search(text)):
                        bad.append(f'{path.name}:{number}: {text}')
        self.assertEqual([], bad)
        self.assertIn('نظرت رو بنویس یا سؤالت رو بپرس…', (ASSETS / 'main/java/com/hydro/reedance/ui/Comments.kt').read_text(encoding='utf-8'))
        # Only the app's own strings: pack content (book exercises, songs, films) keeps the pack's wording.

    def test_main_tabs_have_no_header(self):
        # The user's request: the main screen's header (flag, brand or tab name, gear) is gone completely; the main tabs
        # start under the status bar. Settings and the song language moved to the Account tab; sub-pages keep back + title.
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        self.assertFalse((ui / 'MainHeader.kt').exists())
        app = (ui / 'App.kt').read_text(encoding='utf-8')
        for gone in ['MainHeader(', 'mainHeaderTitle', 'CyclingBrand', 'headerRoute', 'headerOverReeView', 'reeViewShown']:
            self.assertNotIn(gone, app)
        self.assertIn('if(!onMainTab && !artistDetail && !songPage && !reeViewPage && !ownStudyHeader) {', app)
        self.assertIn('if(to == "profile" && page != to && page !in settingsPages) profileReturnPage = page', app)
        self.assertIn('AccountRoute -> AccountTabScreen(model, targetLanguage, openCollection, openPremium, openSongs = { navigate(DownloadedSongsRoute) }) { navigate("profile") }', app)
        self.assertIn('"profile" -> profileReturnPage', app)
        account = (ui / 'AccountTab.kt').read_text(encoding='utf-8')
        for token in ['SettingsCard(targetLanguage, model::targetLanguage, openSettings)', 'GroupedRow(UiIcons.Gear, UiTint.Gray, tr("تنظیمات اپ", "App settings"), onClick = openSettings)',
                      'tr("زبان آهنگ‌ها", "Song language"), value = languageName', 'SongLanguageSheet(targetLanguage, onLanguage) { choosingLanguage = false }']:
            self.assertIn(token, account)
        # Order on the Account tab (the user's call): My learning, then settings, then the account.
        self.assertLess(account.index('LearningChartCard(collection'), account.index('SettingsCard(targetLanguage'))
        self.assertLess(account.index('SettingsCard(targetLanguage'), account.index('AccountCard(session, repository)'))
        # Edge to edge: the main tabs run under the status bar (no top padding) and start their scroll content below it.
        self.assertIn('Box(Modifier.fillMaxSize()) {\n                                  CompositionLocalProvider(LocalOverlayTopInset provides if(route == ReeViewRoute) 0.dp else topPadding) {', app)
        self.assertIn('if(onMainTab) {', app)
        self.assertIn('StatusBarWash {', app)
        self.assertIn('windowInsetsTopHeight(WindowInsets.statusBars)', (ui / 'PageHeader.kt').read_text(encoding='utf-8'))
        for name in ['GroupedUi.kt', 'Catalog.kt', 'MusicPlayer.kt']:
            self.assertIn('LocalOverlayTopInset.current', (ui / name).read_text(encoding='utf-8'), name)
        # The tab's own big title is gone (it repeated the header's).
        self.assertNotIn('PageTitle(', (ui / 'StudyHub.kt').read_text(encoding='utf-8'))
        self.assertNotIn('PageTitle(', (ui / 'AccountTab.kt').read_text(encoding='utf-8'))

    def test_film_download_page_matches_the_song_page(self):
        # A film's page: the title follows the page's direction (right in Persian, not always left), a portrait 2:3
        # poster, no free/premium caption beside Get (the facts row has it, and the size moved there), the VPN tip
        # right under the button.
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        catalog = (ui / 'ReeViewCatalog.kt').read_text(encoding='utf-8')
        page = catalog[catalog.index('@Composable private fun ColumnScope.ReeViewFilmPage('):catalog.index('/** «۲۰۷ کیلوبایت» / «12.4 MB». */')]
        for token in ['coverSize = FilmPosterSize, titleFollowsDirection = true,', 'failed -> tr("دریافت ناموفق بود", "Couldn\'t get it")\n                    else -> null',
                      'if(spec != null && !busy && button == ReeViewButton.DOWNLOAD) VpnTip()', 'ReeViewFacts(film, installed, subscribed, sizeText.takeIf { installed == null })']:
            self.assertIn(token, page)
        for gone in ['tr("پریمیوم · باز برای تو"', 'tr("پریمیوم · صحنهٔ اول رایگان"', 'item(key = "vpn")', 'LayoutDirection.Ltr']:
            self.assertNotIn(gone, page)
        self.assertIn('internal val FilmPosterSize = DpSize(100.dp, 150.dp)', catalog)
        self.assertIn('if(size != null) FactCell(true, tr("حجم", "Size")', catalog)
        store = (ui / 'SongDownloadScreen.kt').read_text(encoding='utf-8')
        for token in ['coverSize: DpSize = DpSize(118.dp, 118.dp), titleFollowsDirection: Boolean = false', 'cover(Modifier.size(coverSize))',
                      'else SongTitle(title, premium, titleStyle)', '@Composable internal fun VpnTip()']:
            self.assertIn(token, store)

    def test_reeview_is_always_dark(self):
        # The user's rule: every ReeView part (the tab, all films, a film's page, a scene, its discussion and sheets) is
        # dark in both themes; the app header over the tab turns light-on-dark, the status/navigation icons go light,
        # and the floating bar fades to dark with it (a soft 420 ms cross-fade, FloatingNavigation's overReeView).
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        theme = (ui / 'Theme.kt').read_text(encoding='utf-8')
        self.assertIn('@Composable internal fun ReeViewDarkTheme(content: @Composable () -> Unit) {\n'
                      '    MaterialTheme(colorScheme = CharcoalDarkColors, ', theme)
        self.assertIn('@Composable internal fun ReeViewDarkThemeIf(dark: Boolean, content: @Composable () -> Unit)', theme)
        app = (ui / 'App.kt').read_text(encoding='utf-8')
        self.assertIn('ReeViewRoute -> key(targetLanguage) { ReeViewDarkTheme {\n'
                      '            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {\n'
                      '                ReeViewScreen(', app)
        self.assertIn('val lightSystemBars = MaterialTheme.colorScheme.background.luminance() > .5f && page != ReeViewRoute', app)
        self.assertNotIn('headerOverReeView', app)  # no header over the ReeView tab any more
        bar = app[app.index('bottomBar = {'):app.index('}) { padding ->')]
        self.assertIn('FloatingNavigation(barPage, compact = false, onNavigate = navigateAction, overReeView = barPage == ReeViewRoute)', bar)
        nav = (ui / 'FloatingNavigation.kt').read_text(encoding='utf-8')
        for token in ['overReeView: Boolean = false', 'animateFloatAsState(if(overReeView) 1f else 0f, if(reduced) snap() else tween(420, easing = FastOutSlowInEasing)',
                      'val surface = lerp(theme.surface, CharcoalDarkColors.surface, night)', '.background(surface, shape)']:
            self.assertIn(token, nav)

    def test_whole_app_speaks_colloquial_persian(self):
        # The user's rule: the whole app, every section, is خودمونی. No formal verb endings or «است»/«را»/«کدام»… in
        # the app's own strings. Pack content (songs, films, books) is never touched: it shows as the pack has it.
        formal = re.compile(r'(?<![\w\u200c])(است|را|کدام|چیست|چگونه|می‌شود|می‌کند|می‌دهد|می‌آید|می‌خواهی|دارد|ندارد|هستند'
                            r'|باشد|باشند|کنید|نکنید|بزنید|ببینید|بنویسید|بدانید|برایت|آن‌ها|دیگر|یک)(?![\w\u200c])')
        persian = re.compile('[\u0600-\u06FF]')
        skip = {'LocalCommentStore.kt', 'JalaliDate.kt', 'PersianDigits.kt'}
        bad = []
        files = list((ASSETS / 'main/java').rglob('*.kt')) + list((ASSETS / 'main/res').rglob('*.xml'))
        for path in files:
            if path.name in skip: continue
            for number, line in enumerate(path.read_text(encoding='utf-8').splitlines(), 1):
                if line.strip().startswith(('//', '*', '/*')): continue
                for text in re.findall(r'"((?:[^"\\]|\\.)*)"|>([^<]*)<', line):
                    text = text[0] or text[1]
                    if persian.search(text) and formal.search(text):
                        bad.append(f'{path.name}:{number}: {text}')
        self.assertEqual([], bad)
        # Song, film and book content is read from the packs exactly as published (the user's rule): its style is the
        # pack's own, never rewritten to colloquial here. The bundled books and the film catalog keep their text.
        book = (ASSETS / 'main/assets/vocab4000/book1/en-4000-book1-u01.json').read_text(encoding='utf-8')
        self.assertIn('کدام است؟', book)
        self.assertNotIn('کدومه؟', book)
        importer = (ROOT / 'scripts/import_4000_words.py').read_text(encoding='utf-8')
        self.assertIn('f\'معنی «{card["lemma"]}» کدام است؟\'', importer)
        catalog = (ASSETS / 'main/assets/reeview_catalog.json').read_text(encoding='utf-8')
        self.assertIn('دفترچهٔ خاطرات بوجو را باز می‌کند', catalog)

    def test_persian_interface_shows_persian_digits_everywhere(self):
        main = ROOT / 'android/app/src/main/java/com/hydro/reedance'
        digits = (main / 'domain/PersianDigits.kt').read_text(encoding='utf-8')
        self.assertIn('fun localize(text: String): String', digits)
        self.assertIn('val attached = ', digits)  # "B1", codes keep their digits
        text = (main / 'ui/DirectionalText.kt').read_text(encoding='utf-8')
        # Both app-wide Text overloads localise the digits in the Persian interface.
        self.assertIn('StringText(localDigits(text), ', text)
        self.assertIn('    val text = localDigits(text)\n', text)
        self.assertIn('if(fa) PersianDigits.localize(text) else text', text)
        catalog = (main / 'ui/Catalog.kt').read_text(encoding='utf-8')
        self.assertIn('${localDigits(song.s("duration"))}', catalog)
        self.assertIn('PersianDigits.all(text)', (main / 'ui/BoatGame.kt').read_text(encoding='utf-8'))
        widget = (main / 'widget/ReviewWidget.kt').read_text(encoding='utf-8')
        self.assertIn('if(fa) com.hydro.reedance.domain.PersianDigits.localize(persian) else english', widget)
        self.assertIn('persian = fa, name = t(', widget)
        self.assertTrue((ROOT / 'android/app/src/test/java/com/hydro/reedance/PersianDigitsTest.kt').exists())

    @unittest.skipUnless(HAS_PIL, 'Pillow is not installed (pip install pillow): this test measures the splash and mascot pictures')
    def test_two_layer_splash_after_signing_in(self):
        # Layer 1: the system splash, plain blue. Layer 2 (launches after signing in): the same blue in Compose, the
        # logo3_splash mascot springs in and "Reedance" rises at the bottom, then it fades over the app.
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        splash = (ui / 'BrandSplash.kt').read_text()
        for token in ['Image(painterResource(R.drawable.reedance_splash_mascot), null', 'tween(BrandSplashInMs, easing = BrandSplashEase)', 'CubicBezierEasing(.22f, 1f, .36f, 1f)', 'snapshotFlow { isReady }.first { it }',
                      'awaitEvenFrames(1, BrandSplashStartWaitMs)', 'BrandSplashStartWaitMs = 100L', 'awaitEvenFrames(3, BrandSplashSettleWaitMs)', 'fillMaxWidth(BrandSplashMascotWidthFraction)',
                      'Text("Reedance"', 'fontFamily = BrandFont', 'alpha = 1f - exit.value',
                      'colorResource(R.color.reedance_splash_background)', 'WindowInsets.navigationBars']:
            self.assertIn(token, splash)
        app = (ui / 'App.kt').read_text()
        # Main screen only (games reuse ReedanceApp); the app composes underneath after the entrance has played.
        for token in ['var brandSplash by rememberSaveable { mutableStateOf(destination == null && session != null) }',
                      'val showBrandSplash = brandSplash && (!ready || !inSetup)', 'val holdApp = showBrandSplash && !brandSplashEntered',
                      '!ready || holdApp -> Box(',
                      'if(showBrandSplash) BrandSplash(ready = ready, onEntered = { brandSplashEntered = true }) { brandSplash = false }']:
            self.assertIn(token, app)
        from PIL import Image
        with Image.open(ASSETS / 'main/res/drawable-nodpi/reedance_splash_mascot.png') as mascot:
            self.assertEqual((512, 669), mascot.size)
            self.assertEqual('RGBA', mascot.mode)
        # The system splash itself stays plain for everyone (no second theme).
        styles = (ASSETS / 'main/res/values-v31/styles.xml').read_text() + (ASSETS / 'main/res/values/styles.xml').read_text()
        self.assertNotIn('Theme.Reedance.Starting.Logo', styles)
        activity = (ASSETS / 'main/java/com/hydro/reedance/MainActivity.kt').read_text()
        # No logo theme for the system splash; only the reset of a stale one (below).
        self.assertNotIn('Theme_Reedance_Starting_Logo', activity)
        # The first layer leaves with the first frame; the app draws the same blue under it. No exit-animation listener:
        # core-splashscreen then re-applies the splash theme's window settings and breaks edge-to-edge on Android 12+.
        self.assertIn('splash.setKeepOnScreenCondition { false }', activity)
        self.assertNotIn('setOnExitAnimationListener', activity)
        # Both layers are exactly #0090FF: no stale persisted splash theme, the system attributes set directly.
        self.assertIn('splashScreen.setSplashScreenTheme(android.content.res.Resources.ID_NULL)', activity)
        self.assertIn('<item name="android:windowSplashScreenBackground">@color/reedance_splash_background</item>',
            (ASSETS / 'main/res/values-v31/styles.xml').read_text())
        self.assertIn('<color name="reedance_splash_background">#0090FF</color>', (ASSETS / 'main/res/values/colors.xml').read_text())
        self.assertIn('colorResource(R.color.reedance_splash_background)', splash)
        self.assertIn('WindowCompat.setDecorFitsSystemWindows(window, false)', activity)
        self.assertIn('!ready || holdApp -> Box(Modifier.fillMaxSize().background(androidx.compose.ui.res.colorResource(com.hydro.reedance.R.color.reedance_splash_background)))', app)

    @unittest.skipUnless(HAS_PIL, 'Pillow is not installed (pip install pillow): this test measures the splash and mascot pictures')
    def test_setup_logo_rises_from_the_splash_into_the_header(self):
        # No separate welcome page or slide-to-start: the splash's logo (same picture, size and place) rises into the
        # header, then the sheet with the mobile number and the optional invite code slides up.
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        self.assertFalse((ui / 'SwipeToStart.kt').exists())
        from PIL import Image
        with Image.open(ASSETS / 'main/res/drawable-nodpi/reedance_setup_mascot.png') as mascot:
            self.assertEqual((480, 465), mascot.size)
            self.assertEqual('RGBA', mascot.mode)
            # Cut flat: the bottom row is opaque (it meets the sheet), the corners are see-through.
            self.assertEqual(255, mascot.getpixel((240, 464))[3])
            self.assertEqual(0, mascot.getpixel((0, 464))[3])
        account = (ui / 'Account.kt').read_text()
        for token in ['var stage by rememberSaveable { mutableIntStateOf(if(intro && !reduced) 0 else 3) }',
                      'if(stage < 3) { delay(60); stage = 1; delay(560); stage = 2; delay(820); stage = 3 }',
                      'translationY = (screenCenterY - logoCenterY) * (1f - rise)',
                      # logo3_setup (khodehydro/Drop) is the first picture: it appears at the centre, rises and sits on the sheet.
                      'Image(painterResource(R.drawable.reedance_setup_mascot), null', 'alpha = if(measured) appear else 0f',
                      'translationY = (1f - reveal) * size.height', 'if(stage >= 3) AnimatedContent(step']:
            self.assertIn(token, account)
        # No earlier logo flashes before it.
        self.assertNotIn('reedance_splash_icon', account)

    def test_home_premium_banner_follows_first_two_song_rows(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        catalog = (ui / 'Catalog.kt').read_text()
        for token in ['private const val HomeSongsBeforePremium = 4',
                      'val premiumBanner = if(home && !subscribed && filtered.isNotEmpty()) openPremium else null',
                      'songItems(filtered.take(HomeSongsBeforePremium))', 'item(key = "premium-banner", span = { GridItemSpan(maxLineSpan) }',
                      'songItems(filtered.drop(HomeSongsBeforePremium))', 'PremiumEntitlement.active.collectAsStateWithLifecycle()']:
            self.assertIn(token, catalog)
        banner = (ui / 'HomePremiumBanner.kt').read_text()
        self.assertIn('Surface(onClick = openPremium', banner)
        # The whole card in the Premium sheet's brand blue with the floating sky, white texts, the setup mascot and a
        # white pill; it says subscription (اشتراک), not Premium. No more gold card or crowned character.
        self.assertNotIn('پریمیوم', banner)
        for token in ['shape = GroupedCardShape, color = brand, contentColor = Color.White', 'val brand = colorResource(R.color.reedance_splash_background)',
                      'FloatingSky(Modifier.matchParentSize())', 'rememberResourceBitmap(R.drawable.reedance_setup_mascot, PremiumMascotDecodeWidth)',
                      'AppIcon(UiIcons.CrownFilled', 'tr("خرید اشتراک ری‌دنس"', 'tr("با موسیقی، بی‌مرز یاد بگیر"', '.background(Color.White)']:
            self.assertIn(token, banner)
        for old in ['Gold', 'premium_char', 'Brush']:
            self.assertNotIn(old, banner)
        self.assertFalse((ASSETS / 'main/res/drawable-nodpi/premium_char.png').exists())
        app = (ui / 'App.kt').read_text()
        self.assertIn('openPremium, openReeView) { navigate("explore") }', app)

    def test_lyrics_follow_the_media_clock_at_line_boundaries(self):
        src = ASSETS / 'main/java/com/hydro/reedance'
        clock = (src / 'domain/LyricClock.kt').read_text()
        for token in ['const val LeadMs = 90L', 'const val MaxWaitMs = 250L', 'fun waitMs(boundaries: LongArray, positionMs: Long): Long']:
            self.assertIn(token, clock)
        model = (src / 'data/AppModel.kt').read_text()
        for token in ['activeLine.subscriptionCount.map { it > 0 }', 'val ahead = clock + LyricClock.LeadMs',
                      'delay(LyricClock.waitMs(boundaries, ahead))', 'else -> position.collect { ms -> activeLine.value = lineAt(ms) }']:
            self.assertIn(token, model)
        self.assertNotIn('.combine(position) { lines, ms ->', model)
        layout = (src / 'ui/LyricLayout.kt').read_text()
        self.assertIn('model.activeLineId.collectAsStateWithLifecycle()', layout)
        self.assertNotIn('model.position.collectAsStateWithLifecycle()', layout)
        overlay = (src / 'media/PlaybackLyricsOverlay.kt').read_text()
        self.assertIn('LyricClock.waitMs(boundaries, clock)', overlay)
        self.assertNotIn('delay(if(shown) 240L else 1_200L)', overlay)
        seek = (src / 'ui/WaveSeekBar.kt').read_text()
        self.assertIn('((frameNanos - sampleNanos) / 1_000_000f).coerceAtMost(550f)', seek)
        self.assertIn('interpolate = dragging == null', (src / 'ui/Song.kt').read_text())

    def test_lyric_auto_scroll_glides_one_step_per_line(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        song = (ui / 'Song.kt').read_text()
        for token in ['lyricScrollDelta(item.offset, layout.viewportStartOffset, layout.viewportEndOffset)',
                      'scroll.animateScrollBy(delta, tween(lyricScrollDurationMs(lineDuration), easing = FastOutSlowInEasing))',
                      'LaunchedEffect(songId, currentListIndex, reducedMotion)', 'if(userDragging) return@LaunchedEffect']:
            self.assertIn(token, song)
        self.assertNotIn('else scroll.animateScrollToItem(index)', song)
        self.assertIn('internal const val LyricAnchorFraction = .32f', (ui / 'LyricAutoScroll.kt').read_text())

    def test_card_share_and_bookmark_use_the_round_play_button_style(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        components = (ui / 'Components.kt').read_text()
        for token in ['fun RoundCardButton(', 'modifier.size(44.dp)', 'colors.secondaryContainer', 'colors.onSecondaryContainer', 'colors.errorContainer']:
            self.assertIn(token, components)
        action = (ui / 'Song.kt').read_text().split('@Composable fun SaveAction')[1].split('@Composable private fun PlayerPanel')[0]
        self.assertIn('if(share != null) RoundCardButton(share)', action)
        bookmark = (ui / 'BookmarkMotion.kt').read_text().split('fun ItemBookmarkButton')[1]
        self.assertIn('RoundCardButton(onClick, Modifier.semantics', bookmark)
        self.assertIn('tint = MaterialTheme.colorScheme.onSecondaryContainer', bookmark)

    def test_song_practice_progress_is_saved_and_resumed(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        domain = (ASSETS / 'main/java/com/hydro/reedance/domain/PracticeProgress.kt').read_text()
        for token in ['data class PracticeProgress(val order: List<String>, val index: Int, val grades: List<SavedGrade>',
                      'fun PracticeProgress.toJson()', 'fun practiceProgressFrom(', 'fun restorePracticeOrder(',
                      'saved.order.toSet() == byId.keys', 'saved.grades.size == saved.index']:
            self.assertIn(token, domain)
        store = (ui / 'PracticeProgressStore.kt').read_text()
        self.assertIn('getSharedPreferences("practice_progress", Context.MODE_PRIVATE)', store)
        self.assertIn('prefs.edit().remove(key).apply()', store)
        quiz = (ui / 'Quiz.kt').read_text()
        for token in ['restorePracticeOrder(mixPracticeQuestions(others, listening), store.load(key))',
                      'initial = prepared.progress, onProgress = { store.save(prepared.progressKey, it) }',
                      'var index by remember { mutableIntStateOf(initial?.index ?: 0) }',
                      'save(if(index >= questionCount) null else PracticeProgress(order, index,',
                      'tr("شروع دوباره از سؤال اول", "Start over from the first question")']:
            self.assertIn(token, quiz)
        # Gym rounds are random and are not resumed.
        gym = quiz.split('@Composable fun GymScreen')[1].split('@Composable private fun PracticeSession')[0]
        self.assertNotIn('onProgress', gym)

    def test_song_practice_listening_questions_come_from_the_pack_only(self):
        # ANDROID_PACKS_HANDOFF_FA.md §B6/§B7: the app makes no listening question, gap or echo line of its own.
        main = ASSETS / 'main'
        found = [str(f.relative_to(main)) for f in main.rglob('*.kt')
                 if re.search(r'prepareListeningQuestions|autoGaps|fun reviewQuestion|MaxListeningQuestions|orderSentenceMeaningFa|hasPracticeV2', f.read_text())]
        self.assertEqual([], found)
        java = main / 'java/com/hydro/reedance'
        domain = (java / 'domain/ListeningPractice.kt').read_text()
        for token in ['internal fun listeningClipOf(question: JsonObject, lesson: JsonObject): ListeningClip?',
                      'internal fun mixPracticeQuestions(', 'internal fun orderPieces(q: JsonObject): List<String>',
                      'java.util.Random(q.s("id").hashCode().toLong())', 'internal fun gradeOrderWithExtras(']:
            self.assertIn(token, domain)
        gym = (java / 'domain/GymQuestions.kt').read_text()
        self.assertIn('orderMeaningFa = meaning.takeIf { clip == null }, listening = clip, meaningAfter = meaning', gym)
        # Without the song's audio the quiz leaves the listening questions out and says so.
        quiz = (java / 'ui/Quiz.kt').read_text()
        for token in ['val playable = if(model.hasSongAudio(data)) all else all.filter { it.listening == null }',
                      'سؤال شنیداری صوت آهنگ رو لازم داره', 'tr("آنچه شنیدی", "What you heard")', 'replay = true',
                      'if(q.s("type") == "order") orderPieces(q) else practiceOptionOrder(q)']:
            self.assertIn(token, quiz)
        self.assertIn('preparePracticeQuestions(source).filter { audio || it.listening == null }', (java / 'data/AppModel.kt').read_text())
        # The clip is exactly the pack's listen times; a locked Premium pack plays nothing.
        listening = (java / 'ui/ListeningAudio.kt').read_text()
        for token in ['val clips = if(access.locked) emptyList() else listOf(CardClip(clip.startMs, clip.endMs))', 'tr("پخش دوباره", "Play again")']:
            self.assertIn(token, listening)
        # §B4 rules 1–13 at install, with the field path in the message.
        validation = (java / 'install/LessonValidation.kt').read_text()
        for token in ['private fun practice(lesson: JsonObject, foreignIds: Set<String>)', 'expectedClip(lesson, ids)',
                      'end - start <= 30_000', '"$path.translationFa: an order question needs its Persian meaning"',
                      'if(level != "hard") require(distractors.size >= 3)', 'echoRealWords(lyrics[lineAt].s("text"), locale).isNotEmpty()']:
            self.assertIn(token, validation)
        fixture = load(FIX / 'practice-v2.lesson.json')
        Draft202012Validator(load(main / 'assets/lesson.schema.json')).validate(fixture)
        self.assertEqual(3, sum(1 for q in fixture['questions'] if 'listen' in q))

    def test_cover_links_accept_any_image_format_and_fall_back_on_the_cdn(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        urls = (ui / 'CoverUrls.kt').read_text()
        self.assertIn('private const val ext = "[.](?i:png|jpe?g|webp|gif|bmp|hei[cf]|avif)"', urls)
        self.assertIn('internal fun coverUrlCandidates(link: String): List<String>', urls)
        self.assertNotIn('[.](png|jpe?g|webp)', urls)
        remote = (ui / 'RemoteCover.kt').read_text()
        for token in ['for(candidate in coverUrlCandidates(key))', 'val bitmap = decodeRemoteCover(bytes) ?: continue',
                      'missingCovers[key] = System.currentTimeMillis()']:
            self.assertIn(token, remote)

    def test_song_highlights_contract_validation_and_ui(self):
        # Studio 1.0.26 `highlights`: optional, never required; both schema copies stay identical (checked above).
        schema = load(ROOT / 'contracts/v1/lesson.schema.json')
        self.assertIn('highlights', schema['properties'])
        self.assertNotIn('highlights', schema['required'])
        defs = schema['$defs']
        # Studio 1.0.74: three lists; idioms are highlighted as sentences (up to 8).
        self.assertEqual({'vocabulary': 12, 'grammar': 5, 'sentences': 8},
                         {k: v['maxItems'] for k, v in defs['highlights']['properties'].items()})
        self.assertNotIn('highlightIdiom', defs)
        for name, key in [('highlightWord', 'lexemeId'), ('highlightGrammar', 'grammarId'), ('highlightSentence', 'sentenceId')]:
            self.assertEqual([key], defs[name]['required'])
            self.assertEqual({key, 'reasonFa', 'reasonEn'}, set(defs[name]['properties']))
            self.assertFalse(defs[name]['additionalProperties'])
        validator = Draft202012Validator(schema)
        lesson = load(FIX / 'lesson.json')
        lesson['highlights'] = {
            'vocabulary': [{'lexemeId': 'en:hope', 'reasonFa': 'پرکاربرد', 'reasonEn': 'Common'}, {'lexemeId': 'en:quiet'}],
            'grammar': [{'grammarId': 'keep-object'}],
            'sentences': [{'sentenceId': 'one-step'}, {'sentenceId': 'hope-sentence'}]}
        validator.validate(lesson)
        for bad in [{'vocabulary': [{'lexemeId': 'en:hope', 'weight': 1}]}, {'vocabulary': []},
                    {'vocabulary': [{'lexemeId': 'en:hope'}], 'extra': []},
                    {'grammar': [{'grammarId': 'keep-object'}] * 6}, {'sentences': [{'sentenceId': 'one-step'}] * 9},
                    {'idioms': [{'idiomId': 'one-step'}]}]:
            self.assertFalse(validator.is_valid(dict(lesson, highlights=bad)), bad)
        source = ASSETS / 'main/java/com/hydro/reedance'
        validation = (source / 'install/LessonValidation.kt').read_text()
        for token in ['if(lesson.has("highlights"))', '"Empty highlights"', '"Repeated $list highlight"', '"Unknown $list highlight"']:
            self.assertIn(token, validation)
        model = (source / 'domain/LessonHighlights.kt').read_text()
        for token in ['resolve("vocabulary", "lexemeId", teachingVocabulary(), "lexemeId")',
                      'filterNot { it.s("lineId") in foreignIds }', 'fun unlocked(access: LessonAccess): Boolean = !access.locked']:
            self.assertIn(token, model)
        song = (source / 'ui/Song.kt').read_text()
        for token in ['lesson?.lessonHighlights()', 'SongHighlightsEntry(it) { showHighlights = true }',
                      'HighlightsOnlyChip(onlyHighlights, setOnlyHighlights)', 'highlighted = highlightedLexemes',
                      'SongHighlightsSheet(model, lesson, picks, access']:
            self.assertIn(token, song)
        ui = (source / 'ui/SongHighlights.kt').read_text()
        for token in ['WordLearningContent(card', 'LearningNote(card', 'PhraseLearningContent(card', 'SongCardAudio(model, data, card',
                      'ShareableSaveAction(model, data, card', 'LockedLessonItem(onUnlock = onUnlock)', 'getSharedPreferences("song_highlights"']:
            self.assertIn(token, ui)
        lyric = (source / 'ui/LyricLine.kt').read_text()
        # Studio 1.0.29: key words are bold (the 0.1.6 dotted underline is gone); foreign lines never are.
        for token in ['stateDescription = importantLabel', 'isBoldLyricToken(token, highlighted, foreign)',
                      'baseStyle.copy(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)',
                      'style = if(important) keyStyle else baseStyle', 'tr("واژهٔ مهم", "Key word")']:
            self.assertIn(token, lyric)
        self.assertNotIn('dashPathEffect', lyric)
        self.assertIn('internal fun isBoldLyricToken(', model)

    def test_song_update_017_release_story_words_and_direct_packs(self):
        """Studio 1.0.31 songs (Android 0.1.7): release block, story-word lexemeIds, bare .rdpack installs."""
        schema = load(ASSETS / 'main/assets/lesson.schema.json')
        self.assertEqual(schema, load(ROOT / 'contracts/v1/lesson.schema.json'))
        fragments = ROOT / 'contracts/v1/fragments'
        release = load(fragments / 'lesson-release.fragment.json')
        self.assertEqual(release['$defs']['release'], schema['$defs']['release'])
        self.assertEqual(release['properties']['release'], schema['properties']['release'])
        self.assertFalse(schema['$defs']['release']['additionalProperties'])
        # Studio 1.0.76 deleted the song story and its story-word fragment outright (STORY_AUDIO_SYNC_FA.md is void).
        self.assertFalse((fragments / 'lesson-story-words.fragment.json').exists())
        for key in ['story', 'storyGloss', 'storyLine']:
            self.assertNotIn(key, schema['$defs'])
        self.assertNotIn('story', schema['properties'])
        self.assertEqual(['audio', 'cover'], sorted(schema['$defs']['media']['properties']))
        validator = Draft202012Validator(schema)
        sample = load(FIX / 'android-0.1.7-sample.lesson.json')
        validator.validate(sample)
        self.assertEqual(8, sample['release']['contentVersionCode'])
        validator.validate(load(FIX / 'lesson.json'))
        # Studio 1.0.72: release is exactly {contentVersionCode, displayVersion}; a release date is refused.
        self.assertEqual(['contentVersionCode', 'displayVersion'], sorted(schema['$defs']['release']['required']))
        for change in [{'contentVersionCode': 0}, {'displayVersion': '1.2'}, {'released' + 'At': '2026-11-25T10:00:00.250Z'}, {'channel': 'beta'}]:
            self.assertFalse(validator.is_valid(dict(sample, release=dict(sample['release'], **change))), change)
        # The direct-install test uses the desktop's real song packs (contracts/v1/fixtures/android-packs/song), named by
        # version only (deterministic packs: no hash in the name).
        self.assertEqual([], list((ASSETS / 'test/resources').glob('v*.rdpack')))
        packs = sorted(p.name for p in (FIX / 'android-packs/song').glob('*.rdpack'))
        self.assertEqual(['v000001.rdpack', 'v000002.rdpack'], packs)
        self.assertIn('bytes("android-packs/song/$packName")', (ASSETS / 'test/java/com/hydro/reedance/DirectSongPackTest.kt').read_text())
        source = ASSETS / 'main/java/com/hydro/reedance'
        direct = (source / 'install/DirectSongPack.kt').read_text()
        for token in ['Regex("^v([0-9]{6,10})\\\\.rdpack$")', 'const val MAX_BYTES = 268_435_456L', 'uri.scheme == "https"',
                      'fun installable(source: JsonObject): Boolean']:
            self.assertIn(token, direct)
        for gone in ['a-f0-9]{64}', 'manifestUrl', 'isDirect', 'payload', 'catalogVersion']:
            self.assertNotIn(gone, direct)
        installer = (source / 'install/PackInstaller.kt').read_text()
        for token in ['validateAndActivate(stage, zip, song, language, name, "DIRECT", catalogAccess, progress, restore)',
                      'release(lesson, version.toLong())', 'dao.saveSeen(SeenManifest(song, maxOf(version,', 'it.state in InstalledStates.USABLE']:
            self.assertIn(token, installer)
        for gone in ['manifest', 'installDirect', 'VERIFIED']:
            self.assertNotIn(gone, installer)
        # Only states some path writes (PackInstaller: DIRECT / BUNDLED); the signed-manifest and local-password paths are gone.
        self.assertIn('object InstalledStates { val USABLE = setOf("BUNDLED", "DIRECT") }',
                      (source / 'data/Database.kt').read_text())
        for path in source.rglob('*.kt'):
            self.assertNotIn('LOCAL_PASSWORD', path.read_text(), str(path))
        validation = (source / 'install/LessonValidation.kt').read_text()
        self.assertIn('fun release(lesson: JsonObject, contentVersionCode: Long)', validation)
        for gone in ['Unknown story word', 'Story word not in the song', 'storyGloss', 'storyLine']:
            self.assertNotIn(gone, validation)
        # A legacy pack that still carries `story` installs: the reader strips it instead of refusing the lesson.
        self.assertIn('dropLegacyStory(value.asJsonObject)', validation)
        self.assertIn('private fun dropLegacyStory(lesson: JsonObject)', validation)
        self.assertIn('lesson.remove("story")', validation)
        self.assertIn('remove("storyAudio")', validation)
        for name in ['data/AppModel.kt', 'data/LibraryContentLoader.kt', 'data/LocalContentRepository.kt']:
            self.assertIn('InstalledStates.USABLE', (source / name).read_text(), name)
        for gone in ['ui/StorySync.kt', 'ui/SongStory.kt', 'ui/StoryReaderPrefs.kt']:
            self.assertFalse((source / gone).exists(), gone)

    def test_target_languages_have_one_source_matching_the_studio_schema(self):
        lesson_bytes = (ASSETS / 'main/assets/lesson.schema.json').read_bytes()
        # Studio's vendored contracts/lesson.schema.json (19f7705b…) plus the highlights (1.0.26), release (1.0.28) and
        # story-words (1.0.30) fragments, copied in contracts/v1/fragments; the studio should vendor this file next.
        # Teacher voices (Studio 1.0.48, desktop a1d5403): lesson-voices.fragment.json merged the same way (one-line $defs).
        # Practice games (speak questions and gapFill): lesson-practice.fragment.json by scripts/merge_practice_fragment.py.
        # Pack architecture (Studio 1.0.62, ANDROID_PACKS_HANDOFF_FA.md §B5): practice fragment v2 (listen, extraChunks,
        # chunksLanguage, echo) and lesson-access.fragment.json (required root access.tier, scripts/merge_access_fragment.py);
        # since v2 both copies are re-serialised as indent-2 JSON. Studio 1.0.67 removed the song class (handoff §D): its
        # root `class`, the two class voices in media and every class $def are gone, so the copies are again exactly the
        # desktop's lesson.schema.json plus its lesson-*.fragment.json files. Studio 1.0.72 (deterministic packs): the release
        # block is exactly {contentVersionCode, displayVersion}, both required (no release date).
        # Studio 1.0.74: one `sentences` list with a kind (no `idioms`), a `notes` list, highlights.sentences up to 8 and
        # voice links to notes (scripts/merge_lesson_fragments.py rebuilds both copies).
        self.assertEqual('97a3608d87ac55e6305873b3293009e1e22477e3083899a764205bc6bcd2d2e1', hashlib.sha256(lesson_bytes).hexdigest())
        self.assertEqual(lesson_bytes, (ROOT / 'contracts/v1/lesson.schema.json').read_bytes())
        for name, digest in [('manifest-payload.schema.json', 'b3327a60d2e10376aaecdc9799b91651564b9e06e91b67d617ee3c000a4aef6b'),
                             ('bootstrap-catalog.schema.json', '15dd88c0c64c4e57d50543aa18730074d89c1f29d1d51ac64901fa6a2c44e886')]:
            self.assertEqual(digest, hashlib.sha256((ROOT / 'contracts/v1' / name).read_bytes()).hexdigest())
        enum = load(ASSETS / 'main/assets/lesson.schema.json')['$defs']['language']['enum']
        languages = (ASSETS / 'main/java/com/hydro/reedance/domain/TargetLanguages.kt').read_text()
        codes = re.findall(r'TargetLanguage\("([a-z]{2})"', languages)
        self.assertEqual(['en', 'tr', 'es', 'ko', 'de', 'fr', 'ru'], codes)
        self.assertEqual(set(enum), set(codes))
        self.assertEqual(['en'], re.findall(r'TargetLanguage\("([a-z]{2})"[^\n]*\n[^\n]*launched = true', languages))
        for path in (ASSETS / 'main/java').rglob('*.kt'):
            text = path.read_text()
            self.assertNotIn('listOf("en", "es", "ko", "tr")', text, path)
            self.assertNotIn('else -> "🇬🇧"', text, path)
        for code in ['de', 'fr', 'ru']:
            png = (ASSETS / ('main/res/drawable-nodpi/flag_' + code + '_circle.png')).read_bytes()
            self.assertEqual(b'\x89PNG\r\n\x1a\n', png[:8])
            self.assertEqual((192, 192), struct.unpack('>II', png[16:24]))
            self.assertEqual(6, png[25])
        self.assertIn('TARGET_LANGUAGE_CODES', (ASSETS / 'main/java/com/hydro/reedance/install/PackInstaller.kt').read_text())
        # The saved song language: only the launched ones (derived from the same list).
        self.assertIn('LAUNCHED_LANGUAGE_CODES', (ASSETS / 'main/java/com/hydro/reedance/data/Settings.kt').read_text())
        self.assertIn('TARGET_LANGUAGES.filter { it.launched }', languages)
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        self.assertIn('LocalTargetFont provides targetFontFor(settings.targetLanguage)', (ui / 'Theme.kt').read_text())
        self.assertIn('Typeface.CustomFallbackBuilder(main).addCustomFallback(extra)', (ui / 'CardSharing.kt').read_text())
        # de/fr/ru shipped in 0.1.4; 0.1.5 accepts ReeTalk packs without a cover (Studio 1.0.24);
        # 0.1.6 accepts song lessons with `highlights` (Studio 1.0.26); 0.1.7 adds comments (local test store);
        # 0.1.8 added the song class (Studio 1.0.46; removed again with Studio 1.0.67); 0.1.9 adds the teacher voices (Studio 1.0.48): older builds reject
        # packs with `voices` (schema additionalProperties, voice-v-N files), so packs with voices need 0.1.9 (code 10).
        # 0.1.10 (code 11) adds ReeView, language learning with film scenes (Studio 1.0.51, REEVIEW_ANDROID_FA.md).
        # 0.1.11 (code 12) adds speak questions and gapFill (PRACTICE_GAMES_FA.md) and the adaptive Leitner (Room v5).
        self.assertIn('versionName = "0.1.11"', (ASSETS.parent / 'build.gradle.kts').read_text())
        self.assertIn('versionCode = 12', (ASSETS.parent / 'build.gradle.kts').read_text())

    def test_comments_config_store_and_ios_sections(self):
        main = ASSETS / 'main'
        ui = main / 'java/com/hydro/reedance/ui'
        comments = main / 'java/com/hydro/reedance/comments'
        config = json.loads((main / 'assets/comments_config.json').read_text())
        source = (comments / 'CommentsConfig.kt').read_text()
        # Every switch in the asset is read by the app (the server will send the same JSON later).
        for key in ['enabled', 'showDates', 'dateStyle', 'allowLikes', 'showLikeCounts', 'allowReplies', 'allowReports',
                    'allowDelete', 'showAvatars', 'visibleReplies', 'maxLength', 'minLength', 'maxNameLength',
                    'showLocalNotice', 'demoSamples']:
            self.assertIn(key, config)
            self.assertIn('"%s"' % key, source)
        self.assertEqual({'songs': True, 'reeview': True}, config['sections'])
        self.assertIn(config['dateStyle'], ['relative', 'date', 'datetime'])
        self.assertIn('fun fromGregorian', (comments / 'JalaliDate.kt').read_text())
        repo = (comments / 'LocalCommentRepository.kt').read_text()
        self.assertIn('withContext(Dispatchers.IO)', repo)
        self.assertIn('BuildConfig.DEMO_BUILD && config(context).demoSamples', repo)
        self.assertIn('interface CommentRepository', (comments / 'Comments.kt').read_text())
        # Store JSON is written by hand: release shrinking renames classes, so no Gson reflection.
        self.assertNotIn('Gson()', (comments / 'LocalCommentStore.kt').read_text())
        pane = (ui / 'Comments.kt').read_text()
        for token in ['config.showDates', 'config.showLikeCounts', 'config.allowReplies', 'config.allowReports',
                      'commentDateLabel(', 'CommentReportReason.entries', 'WindowInsets.ime', 'ReedanceBottomSheet(']:
            self.assertIn(token, pane)
        song = (ui / 'Song.kt').read_text()
        self.assertIn('LessonSectionSwitch(sectionPager.targetPage, rememberCommentCount(commentThread)', song)
        self.assertIn('CommentsPane(commentThread, Modifier.fillMaxSize(), lineQuote = replyLine', song)
        # Playback ⇄ Discussion is swipeable (HorizontalPager) and stays in sync with the switch.
        for token in ['val sectionPager = rememberPagerState(initialPage = if(commentsOn) section else 0) { if(commentsOn) 2 else 1 }',
                      'if(commentsOn) HorizontalPager(sectionPager,', 'snapshotFlow { sectionPager.settledPage }',
                      'sectionPager.animateScrollToPage(target)', 'LessonSectionSwitch(sectionPager.targetPage,',
                      '} else playbackPage(Modifier.weight(1f))']:
            self.assertIn(token, song)
        self.assertIn('val followLyrics = available && !showComments', song)
        self.assertIn('android:windowSoftInputMode="adjustResize"', (main / 'AndroidManifest.xml').read_text())
        icons = json.loads((main / 'assets/uicons-provenance.json').read_text())['icons']
        for name in ['Comment', 'CommentFilled', 'Heart', 'HeartFilled', 'MoreDots', 'Flag', 'SendFilled', 'Trash', 'Copy']:
            self.assertIn('val %s = R.drawable.%s' % (name, icons[name]['drawable']), (ui / 'Icons.kt').read_text())
            self.assertIn('android:pathData="M', (main / 'res/drawable' / (icons[name]['drawable'] + '.xml')).read_text())
        import re
        for name in ['Comments.kt', 'SegmentedControl.kt']:
            self.assertIsNone(re.search(r'\b(?:Button|TextButton|OutlinedButton|IconButton|FilledIconButton|RadioButton|Switch|FilterChip)\(',
                (ui / name).read_text()), name)

    def test_app_text_uses_the_website_estedad_font_and_each_language_has_a_complete_font(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        theme = (ui / 'Theme.kt').read_text()
        self.assertIn('internal val EstedadFamily = FontFamily(Font(R.font.estedad, FontWeight.Normal), Font(R.font.estedad_bold, FontWeight.Bold),', theme)
        self.assertIn('    val typography = remember { appTypography(EstedadFamily) }\n', theme)
        for token in ['usesCyrillic(code) -> ManropeFamily', 'code == "ko" -> FontFamily.Default',
                      'internal fun TextStyle.forIpa(text: String)']:
            self.assertIn(token, theme)
        self.assertIn('.target().forIpa(text)', (ui / 'Components.kt').read_text())
        self.assertIn('style = style.forIpa(text)', (ui / 'LearningText.kt').read_text())
        self.assertIn('typography.titleMedium.forIpa(reading)', (ui / 'ReviewScreen.kt').read_text())
        sharing = (ui / 'CardSharing.kt').read_text()
        self.assertIn('withCyrillicFallback(context, R.font.estedad, R.font.manrope)', sharing)
        self.assertNotIn('vazirmatn', sharing)
        fonts = ASSETS / 'main/res/font'
        self.assertEqual(sorted(p.name for p in fonts.iterdir()),
                         ['estedad.ttf', 'estedad_black.ttf', 'estedad_bold.ttf', 'manrope.ttf', 'manrope_bold.ttf', 'rubik_black.ttf'])
        self.assertTrue((ASSETS / 'main/assets/Estedad-OFL.txt').is_file())
        self.assertFalse((ASSETS / 'main/assets/Vazirmatn-OFL.txt').exists())
        provenance = load(ASSETS / 'main/assets/fonts-provenance.json')
        for entry in [provenance['headerWordmark']] + provenance['appText']:
            self.assertEqual(entry['family'], 'Estedad')
            self.assertEqual(hashlib.sha256((fonts / entry['resource']).read_bytes()).hexdigest(), entry['sha256'])
        # Estedad must draw every letter of Persian and of the Latin-script song languages it is used for.
        from fontTools.ttLib import TTFont
        cmap = set(TTFont(fonts / 'estedad.ttf').getBestCmap())
        letters = ('abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789’‘“”…–—'
                   'çğıöşüÇĞİÖŞÜâîû' 'äöüßÄÖÜ„' 'àâæçéèêëîïôœùûüÿÀÂÆÇÉÈÊËÎÏÔŒÙÛÜŸ«»' 'áéíóúñüÁÉÍÓÚÑÜ¿¡'
                   'ابپتثجچحخدذرزژسشصضطظعغفقکگلمنوهیءآأؤئۀ۰۱۲۳۴۵۶۷۸۹،؛؟\u200c')
        self.assertEqual('', ''.join(ch for ch in letters if ord(ch) not in cmap))
        self.assertFalse((ASSETS / 'main/res/drawable/reedance_splash_brand.xml').exists())

    def test_home_screen_review_widget_shares_the_leitner_database_with_the_app(self):
        # The widget answers cards with the same Room rule as the Review screen, also while the app is closed,
        # and redraws on every committed change (app or widget), so the boxes stay in step both ways.
        main = ASSETS / 'main'
        source = main / 'java/com/hydro/reedance'
        manifest = (main / 'AndroidManifest.xml').read_text()
        self.assertIn('<receiver android:name=".widget.ReviewWidgetProvider" android:exported="true" android:label="@string/widget_review_label">', manifest)
        self.assertIn('<meta-data android:name="android.appwidget.provider" android:resource="@xml/widget_review_info" />', manifest)
        self.assertIn('<receiver android:name=".widget.ReviewWidgetActionReceiver" android:exported="false" />', manifest)
        grading = (source / 'data/ReviewGrading.kt').read_text()
        self.assertIn('if(current.stage != expectedStage || current.dueAt != expectedDueAt) return@withTransaction false', grading)
        self.assertIn('database.gradeReview(card.lexemeId, card.songId, card.stage, card.dueAt, grade)', (source / 'data/AppModel.kt').read_text())
        self.assertIn('ReviewWidgets.watchIfPlaced(context, database)', (source / 'data/Database.kt').read_text())
        widget = (source / 'widget/ReviewWidget.kt').read_text()
        for token in ['LearningDatabase.get(app).gradeReview(lexeme, song,', 'combine(dao.reviews(), dao.installedIds(), look, com.hydro.reedance.domain.PremiumEntitlement.active',
                      'alarms.set(AlarmManager.RTC, at + 1_000, wakeIntent(context))', 'PendingIntent.FLAG_IMMUTABLE',
                      'setInt(id, "setImageAlpha"', 'ActivityRepository(app).complete()']:
            self.assertIn(token, widget)
        self.assertNotIn('setExact', widget)
        self.assertNotIn('"setAlpha"', widget)  # View.setAlpha is not a @RemotableViewMethod
        # Only views RemoteViews can inflate; every id the code sets exists in the layout.
        layout = (main / 'res/layout/widget_review.xml').read_text()
        tags = set(re.findall(r'<([A-Za-z.]+)[\s>]', layout)) - {'?xml'}
        self.assertLessEqual(tags, {'LinearLayout', 'FrameLayout', 'TextView', 'ImageView'})
        self.assertNotIn('@font/', layout)  # launchers inflate widgets with a restricted context that ignores app fonts
        # So the texts are drawn in the app font (Estedad) into bitmaps (WidgetText.kt) shown by ImageViews; only the
        # emoji line is a TextView. Day/night bitmaps on Android 12+ when the app follows the system theme.
        self.assertEqual(1, layout.count('<TextView'))
        self.assertIn('android:id="@+id/widget_empty_emoji"', layout)
        text = (source / 'widget/WidgetText.kt').read_text()
        for token in ['resources.getFont(id)', 'R.font.estedad_bold', 'R.font.estedad_black', 'StaticLayout.Builder.obtain(']:
            self.assertIn(token, text)
        self.assertIn('setIcon(id, "setImageIcon", Icon.createWithBitmap(bitmaps[0]), Icon.createWithBitmap(bitmaps[1]))', widget)
        self.assertNotIn('setTextColor(', widget)
        self.assertEqual(['R.id.widget_empty_emoji'], re.findall(r'setTextViewText\((R\.id\.\w+)', widget))
        self.assertIn('android:previewLayout="@layout/widget_review_preview"', (main / 'res/xml/widget_review_info.xml').read_text())
        layout_ids = set(re.findall(r'@\+id/(\w+)', layout))
        used_ids = set(re.findall(r'(?<!android\.)R\.id\.(\w+)', widget))
        self.assertIn('android:id="@android:id/background"', layout)  # the root, set as android.R.id.background
        self.assertTrue(used_ids, 'widget ids')
        self.assertLessEqual(used_ids, layout_ids)
        self.assertEqual(len([i for i in layout_ids if i.startswith('widget_flag_')]), 7)  # one slot per song language
        info = (main / 'res/xml/widget_review_info.xml').read_text()
        for token in ['android:initialLayout="@layout/widget_review"', 'android:resizeMode="horizontal|vertical"', 'android:widgetCategory="home_screen"']:
            self.assertIn(token, info)
        for name in ['widget_review_bg', 'widget_review_sidebar', 'widget_review_chip']:
            for variant in ['', '_light', '_dark']:
                self.assertIn('<corners android:radius=', (main / f'res/drawable/{name}{variant}.xml').read_text())
        self.assertIn('widget_review_surface', (main / 'res/values-night/colors.xml').read_text())
        self.assertIn('<string name="widget_review_label">مرور لغت‌ها</string>', (main / 'res/values-fa/strings.xml').read_text())
        app = (source / 'ui/App.kt').read_text()
        self.assertIn('if(language != settings.targetLanguage) model.targetLanguage(language)', app)
        # GameActivity passes the destination as a trailing lambda, so it must stay ReedanceApp's last parameter.
        signature = re.search(r'@Composable fun ReedanceApp\((.*?)\) \{', app, re.S).group(1)
        self.assertTrue(signature.rstrip().endswith('destination: (@Composable () -> Unit)? = null'), signature)
        self.assertIn('ReedanceApp(model) {', (source / 'GameActivity.kt').read_text())
        self.assertIn('ReviewWidgets.reviewLanguage(intent)', (source / 'MainActivity.kt').read_text())

    def test_practice_games_contract_validation_and_screens(self):
        # docs/interop/PRACTICE_GAMES_FA.md: speak questions (§2) and "listen and fill in" gapFill (§3).
        schema = load(ASSETS / 'main/assets/lesson.schema.json')
        validator = Draft202012Validator(schema)
        fragment = load(ROOT / 'contracts/v1/fragments/lesson-practice.fragment.json')
        for name in ['gapFill', 'gapFillLevel', 'gapFillLine', 'speakQuestion', 'echo', 'questionListen']:
            self.assertEqual(fragment['$defs'][name], schema['$defs'][name])
        fixture = load(ROOT / 'contracts/v1/fixtures/voices.lesson.json')
        def errors(change):
            lesson = json.loads(json.dumps(fixture))
            change(lesson)
            return [e.message for e in validator.iter_errors(lesson)]
        speak = {'id': 'say-quiet', 'type': 'speak', 'skillFa': 'تلفظ', 'skillEn': 'Speaking', 'promptFa': 'این خط رو بلند بگو.',
                 'promptEn': 'Say this line.', 'explanationFa': 'آروم و شمرده بگو.', 'explanationEn': 'Say it slowly.',
                 'lineId': 'line-1', 'text': 'So quiet', 'accepted': ['So quiet tonight'], 'minScore': 70}
        gap = {'version': 1, 'levels': {'easy': [{'lineId': 'line-1', 'tokens': [1], 'distractors': ['loud']}],
                                        'hard': [{'lineId': 'line-1', 'tokens': [0, 1]}, {'lineId': 'line-2', 'tokens': [2]}]}}
        self.assertEqual([], errors(lambda l: (l['questions'].append(speak), l.update(gapFill=gap))))
        self.assertTrue(errors(lambda l: l['questions'].append({k: v for k, v in speak.items() if k != 'text'})), 'speak needs text')
        self.assertTrue(errors(lambda l: l['questions'].append(dict(speak, options=[]))), 'no choice fields on speak')
        self.assertTrue(errors(lambda l: l['questions'].append(dict(speak, minScore=10))), 'minScore 30-100')
        self.assertTrue(errors(lambda l: l.update(gapFill={'version': 1, 'levels': {'medium': [{'lineId': 'line-1', 'tokens': [1, 1]}]}})), 'unique tokens')
        self.assertTrue(errors(lambda l: l.update(gapFill={'version': 1, 'levels': {'expert': []}})), 'three levels only')
        self.assertTrue(errors(lambda l: l.update(gapFill={'version': 2, 'levels': {}})))
        java = ASSETS / 'main/java/com/hydro/reedance'
        validation = (java / 'install/LessonValidation.kt').read_text()
        for token in ['"speak" ->', 'practiceKey(', 'gapFill', 'echo']:
            self.assertIn(token, validation)
        # Films have no speaking question: Studio's ReeView schema has none, so neither does the app's copy or validation.
        self.assertNotIn('"speak"', (java / 'install/ReeViewValidation.kt').read_text())
        self.assertNotIn('speakQuestion', (ASSETS / 'main/assets/reeview.schema.json').read_text())
        # Offline only: on-device recogniser on Android 12+, else the system one with EXTRA_PREFER_OFFLINE.
        speech = (java / 'speech/OfflineSpeech.kt').read_text()
        for token in ['SpeechRecognizer.createOnDeviceSpeechRecognizer(context)', 'SpeechRecognizer.isOnDeviceRecognitionAvailable(context)',
                      'putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)', 'recognizer.destroy()']:
            self.assertIn(token, speech)
        manifest = (ASSETS / 'main/AndroidManifest.xml').read_text()
        self.assertIn('android.permission.RECORD_AUDIO', manifest)
        self.assertIn('<action android:name="android.speech.RecognitionService" />', manifest)
        ui = java / 'ui'
        self.assertIn('permission.launch(Manifest.permission.RECORD_AUDIO)', (ui / 'SpeakPractice.kt').read_text())
        quiz = (ui / 'Quiz.kt').read_text()
        self.assertIn('"speak" -> if(checked == null) PracticeSpeakField(q, data.s("locale"), !busy, onListen = model::pause) { submit(it) }', quiz)
        self.assertIn('"speak" -> speakScore(q, answer, locale).passed', (java / 'domain/Learning.kt').read_text())
        song = (ui / 'Song.kt').read_text()
        self.assertIn('LyricGapGameSheet(model, lesson) { showGapGame = false }', song)
        # The full-screen game keeps clear of the status bar (and the navigation bar / keyboard), with a close button.
        gap = (ui / 'LyricGapGameSheet.kt').read_text(encoding='utf-8')
        self.assertIn('ReedanceBottomSheet(onDismiss, fullScreen = true)', gap)
        # The user's wording: «گوش بده و کامل کن» (listen first), on the entry and the sheet's title.
        self.assertEqual(gap.count('tr("گوش بده و کامل کن", "Listen and fill in")'), 2)
        self.assertNotIn('کامل کن و گوش بده', gap)
        # Accurate descriptions: the song pauses at the END of a line with gaps, never at the gap itself.
        self.assertNotIn('سر جاهای خالی', gap)
        self.assertIn('آخر هر خطی که جای خالی داره صبر می‌کنه تا کاملش کنی', gap)
        self.assertNotIn('waits at each gap', gap)
        self.assertIn('Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing))', gap)
        self.assertIn('AppIcon(UiIcons.ChevronDown, tr("بستن", "Close")', gap)
        # Inside a level, back (top button or system) goes one step back to the levels instead of closing the sheet.
        self.assertIn('BackHandler(enabled = level != null, onBack = toLevels)', gap)
        self.assertIn('AppIcon(UiIcons.Back, tr("بازگشت به انتخاب سطح", "Back to levels")', gap)
        self.assertIn('val toLevels: () -> Unit = { model.pause(); model.gapStop.value = null; level = null }', gap)
        game = (java / 'domain/LyricGapGame.kt').read_text()
        self.assertIn('lesson.obj("gapFill").obj("levels")', game)
        self.assertIn('val gapStop = MutableStateFlow<Long?>(null)', (java / 'data/AppModel.kt').read_text())
        self.assertTrue((ROOT / 'docs/interop/PRACTICE_GAMES_FA.md').exists())

    def test_the_class_feature_is_removed_completely(self):
        # Studio 1.0.67 (ANDROID_PACKS_HANDOFF_FA.md §D): the song class is gone; teacher voices use their own Voice* types.
        schema = load(ASSETS / 'main/assets/lesson.schema.json')
        validator = Draft202012Validator(schema)
        self.assertNotIn('class', schema['properties'])
        self.assertFalse(schema.get('additionalProperties', True))
        self.assertEqual([], [name for name in schema['$defs'] if name.startswith('class')])
        self.assertEqual([], [name for name in schema['$defs']['media']['properties'] if name.startswith('class')])
        fixture = load(ROOT / 'contracts/v1/fixtures/voices.lesson.json')
        self.assertEqual([], [e.message for e in validator.iter_errors(fixture)])
        with_class = dict(fixture, **{'class': {'titleFa': 'کلاس'}})
        self.assertTrue(list(validator.iter_errors(with_class)), 'D-1: a lesson with `class` is refused')
        for gone in ['contracts/v1/fragments/lesson-class.fragment.json', 'contracts/v1/fixtures/class.lesson.json',
                     'contracts/v1/fixtures/class-quiet-step.rddraft.json', 'scripts/merge_class_fragment.py',
                     'docs/interop/SONG_' + 'CLASS_FA.md']:
            self.assertFalse((ROOT / gone).exists(), gone)
        self.assertFalse((ASSETS / 'main/res/font' / ('patrick' + '_hand.ttf')).exists())
        self.assertFalse((ASSETS / 'main/assets/PatrickHand-OFL.txt').exists())
        self.assertNotIn('class' + 'Board', load(ASSETS / 'main/assets/fonts-provenance.json'))
        main = ASSETS / 'main/java/com/hydro/reedance'
        for name in ['domain/Song%s.kt', 'domain/%sEngine.kt', 'domain/%sCardText.kt', 'install/%sValidation.kt',
                     'data/%sProgressStore.kt', 'ui/%sScreen.kt', 'ui/%sBoard.kt', 'ui/%sAudioPlayer.kt', 'ui/%sQuestionCard.kt']:
            self.assertFalse((main / (name % 'Class')).exists(), name)
        # The acceptance grep of the handoff (§D3 and the prompt), on the code, the contracts and the scripts. The names
        # are joined at run time so this file does not match its own search.
        names = ['Song' + 'Class', 'Class' + 'Engine', 'Class' + 'Check', 'Class' + 'Answer', 'Class' + 'Grade', 'Class' + 'Step',
                 'Class' + 'Lyric', 'Class' + 'Option', 'Class' + 'CardText', 'Class' + 'Progress', 'Class' + 'Board',
                 'Class' + 'Screen', 'Class' + 'Audio', 'Class' + 'Question', 'Class' + 'Validation', 'class' + 'Lesson',
                 'class' + 'Teacher', 'class' + 'Model', 'class' + '-teacher', 'class' + '-model', 'song' + '-class', 'song' + '_class',
                 'MediaGroup.' + 'CLASS', 'SONG_' + 'CLASS', 'patrick' + '_hand', 'normalizeClass' + 'Answer', 'gradeClass' + 'Check',
                 'record' + 'ClassMisses']
        pattern = re.compile('|'.join(re.escape(n) for n in names), re.IGNORECASE)
        for top in ['android', 'contracts', 'scripts']:
            for path in (ROOT / top).rglob('*'):
                if not path.is_file() or path.suffix not in {'.kt', '.kts', '.json', '.py', '.md', '.xml', '.txt', '.yml', '.pro'}:
                    continue
                if any(part in {'build', '.gradle', '__pycache__'} for part in path.parts):
                    continue
                match = pattern.search(path.read_text(encoding='utf-8', errors='ignore'))
                self.assertIsNone(match, f'{path.relative_to(ROOT)}: {match.group(0) if match else ""}')
        # D-2: no class voice names. The entry cap was ten until Studio 1.0.75 raised it to twenty for the teaching-language
        # files lang-XX.json (TEACHING_LANGUAGES_FA.md §7); the extra room is for those only (TeachingLanguagesTest).
        zip_rules = (main / 'install/StrictPackZip.kt').read_text()
        self.assertIn('count in 2..20', zip_rules)
        self.assertIn('TeachingLanguages.MAX_ENTRIES', zip_rules)
        self.assertIn('require(nameLength in 1..13)', zip_rules)
        # D-3: four media groups (Studio 1.0.76 dropped the story narration; only `voice` is audio now).
        offload = (main / 'domain/MediaOffload.kt').read_text(encoding='utf-8')
        self.assertEqual(['song', 'voices', 'dialogue', 'clips'], re.findall(r'^    [A-Z]+\("([a-z]+)", "', offload.split('enum class MediaGroup')[1].split('}')[0], re.M))
        self.assertIn('val audioTracks = setOf("voice")', (main / 'install/PackMedia.kt').read_text())
        # D-4: no route, button or screen.
        ui = main / 'ui'
        self.assertNotIn('onClass', (ui / 'LessonTabs.kt').read_text())
        self.assertNotIn('onClass', (ui / 'Song.kt').read_text())
        self.assertNotIn('"کلاس"', (ui / 'LessonTabs.kt').read_text(encoding='utf-8'))
        # D-5: the voice questions' own types, graded like Studio's voiceAnswer.ts.
        checks = (main / 'domain/VoiceChecks.kt').read_text(encoding='utf-8')
        for token in ['sealed class VoiceCheckType', 'sealed class VoiceAnswer', 'data class VoiceGrade(', 'fun gradeVoiceCheck(',
                      'fun normalizeVoiceAnswer(', 'data class VoiceOption(', 'data class VoiceMatchPair(', 'data class VoiceOrderChunk(',
                      'fun <T> shuffleNotIdentity(']:
            self.assertIn(token, checks)
        self.assertIn('data class VoiceLyric(', (main / 'domain/SongVoices.kt').read_text(encoding='utf-8'))
        self.assertIn('normalizeVoiceAnswer(value, locale)', (main / 'install/VoiceValidation.kt').read_text())
        self.assertIn('model.recordVoiceMisses(songId, box.links.lexemeIds)', (ui / 'VoicesScreen.kt').read_text(encoding='utf-8'))
        icons = load(ASSETS / 'main/assets/uicons-provenance.json')['icons']
        self.assertEqual('chalkboard', icons['ChalkboardFilled']['glyph'])

    def test_main_tabs_swipe_as_one_pager(self):
        # Home ⇄ Explore ⇄ Study follow the finger (HorizontalPager), like Playback ⇄ Discussion on the song page.
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        app = (ui / 'App.kt').read_text()
        for token in ['val mainPager = rememberPagerState(initialPage = mainTabRoutes.indexOf(page).coerceAtLeast(0)) { mainTabRoutes.size }',
                      'HorizontalPager(mainPager, Modifier.fillMaxSize(), userScrollEnabled = onMainTab && !artistDetail && !reeViewPage,',
                      'snapshotFlow { mainPager.settledPage }', 'if(slide && !jump) mainPager.animateScrollToPage(index) else mainPager.scrollToPage(index)',
                      'val barPage = if(onMainTab) mainTabRoutes[mainPager.targetPage] else page',
                      'mountedPages.filter { it !in mainTabRoutes }.forEach { mountedPage ->']:
            self.assertIn(token, app)
        self.assertNotIn('mainTabSwipe(', app)  # the old flick-to-switch gesture is replaced
        catalog = (ui / 'Catalog.kt').read_text()
        self.assertNotIn('userScrollEnabled = false', catalog)  # Songs ⇄ Artists scroll first (nested)

    def test_playback_shows_a_small_rounded_cover_beside_the_title(self):
        song = (ASSETS / 'main/java/com/hydro/reedance/ui/Song.kt').read_text()
        player = song.split('@Composable private fun PlayerPanel')[1].split('@Composable private fun CompactSongController')[0]
        self.assertIn('private val PlayerCoverShape = RoundedCornerShape(PlayerCoverRadius)', song)
        self.assertIn('cornerRadius = PlayerCoverRadius)', player)  # the catalog cover must not round itself into a circle
        self.assertIn('cornerRadius = cornerRadius)', (ASSETS / 'main/java/com/hydro/reedance/ui/SongArtwork.kt').read_text())
        self.assertIn('private val PlayerCoverSize = 52.dp', song)
        self.assertIn('SongArtwork(data.s("songId"), data.s("title"), coverPath,', player)
        self.assertIn('.clip(PlayerCoverShape)', player)
        # Small cover beside title and artist, not above them; the card keeps its size.
        row = player.split('SongArtwork(')[1].split('WaveSeekBar(')[0]
        self.assertIn('Foreign(data.s("title"), large = true)', row)
        self.assertIn('val collapseThreshold = with(LocalDensity.current) { 140.dp.roundToPx() }', song)

    def test_spellpad_handwriting_spelling_with_song_key_words(self):
        # «املانویس»: meaning + word with blanks (sm _ _ t); missing letters are handwritten on a whiteboard and
        # recognised on the device ($P recognizer, no model download). Words: songs' highlights.vocabulary only.
        java = ASSETS / 'main/java/com/hydro/reedance'
        hub = (java / 'ui/StudyHub.kt').read_text()
        self.assertIn('SpellingRoute, EssentialWordsRoute, Words1100Route, "game"', hub)
        self.assertIn('SpellingRoute -> tr("املانویس", "SpellPad")', hub)
        self.assertIn('StudyTile(SpellingRoute, UiIcons.Pencil, UiIcons.PencilFilled', hub)
        self.assertIn('SpellingRoute -> SpellingScreen(model) { navigate("explore") }', (java / 'ui/App.kt').read_text())
        practice = (java / 'domain/SpellingPractice.kt').read_text()
        self.assertIn('val highlights = lessonHighlights() ?: return emptyList()', practice)
        self.assertIn('highlights.vocabulary.filter { it.unlocked(access) }', practice)
        recognizer = (java / 'domain/LetterRecognizer.kt').read_text()
        for token in ['internal object LetterRecognizer', 'fun accepts(points: List<Point>, expected: Char, personal: Map<Char, List<List<Point>>> = emptyMap()): Boolean', "'z' to listOf("]:
            self.assertIn(token, recognizer)
        self.assertNotIn('mlkit', (ASSETS.parent / 'build.gradle.kts').read_text())  # fully offline
        ui = (java / 'ui/Spelling.kt').read_text()
        for token in ['awaitEachGesture', 'LetterRecognizer.acceptsRanking(ranking, expected)', 'delay(650)', 'UiIcons.Eraser', 'UiIcons.Bulb',
                      'getSharedPreferences("spelling_progress"', 'model.spellingWords(language)']:
            self.assertIn(token, ui)
        # Persian meaning + the word with only some letters blank (never the whole word, never all blanks), and any
        # handwriting is supported: handwritten forms + slant/tail variants + the learner's own letters.
        self.assertIn('val wanted = (letters * ratio).roundToInt().coerceIn(1, maxOf(1, letters - 1))', practice)
        self.assertIn('SpellingCard(word, Random.nextInt(), stats[word.key]?.level ?: 0)', ui)
        self.assertIn('fun blanks(hard: Boolean): List<Int> = spellingBlanks(word.word, seed, level, hard)', ui)
        # Easy (default) / hard switch on every SpellPad; hard shows only the first letter.
        for token in ['getSharedPreferences("spelling_settings"', 'options.getBoolean("hard", false)',
                      'SegmentOption(tr("آسان", "Easy"), color = UiTint.Green), SegmentOption(tr("سخت", "Hard"), color = UiTint.Red)',
                      'val blanks = remember(card, hard) { card.blanks(hard) }', 'key(index, hard)']:
            self.assertIn(token, ui)
        practice = (java / 'domain/SpellingPractice.kt').read_text()
        self.assertIn('fun spellingBlanks(word: String, seed: Int, level: Int = 0, hard: Boolean = false)', practice)
        self.assertIn('return (spellable - firstLetter).ifEmpty { spellable }', practice)
        self.assertIn('val meaning = card.word.translationFa.ifBlank { card.word.translationEn }', ui)
        self.assertNotIn('card.word.translationEn.ifBlank', ui)
        for token in ['val handwritten: List<Pair<Char, List<LetterStroke>>>', 'fun variants()', 'slant(strokes, .28f)', 'withTail(strokes)']:
            self.assertIn(token, recognizer)
        for token in ['getSharedPreferences("spelling_handwriting"', 'LetterRecognizer.rank(points, personal)',
                      '"درست نوشتم؛ دست‌خطم رو یاد بگیر"', 'LetterRecognizer.learn(taught)']:
            self.assertIn(token, ui)
        icons = load(ASSETS / 'main/assets/uicons-provenance.json')['icons']
        for name in ['Pencil', 'PencilFilled', 'Eraser', 'Bulb', 'Skip']:
            self.assertIn('val %s = R.drawable.%s' % (name, icons[name]['drawable']), (java / 'ui/Icons.kt').read_text())
            self.assertTrue((ASSETS / ('main/res/drawable/' + icons[name]['drawable'] + '.xml')).exists())

    def test_game_page_offers_word_game_and_boat_game(self):
        java = ASSETS / 'main/java/com/hydro/reedance'
        game = (java / 'ui/Game.kt').read_text()
        self.assertIn('object GameKind { const val WORDS = 0; const val BOAT = 1; const val SLICE = 2 }', game)
        # A hub of tiles like Learn; every game runs full screen in its own activity.
        self.assertIn('HubTile(gameTitle(tile.kind)', game)
        self.assertIn('launcher.launch(GameActivity.intent(context, kind))', game)
        self.assertIn('GameKind.BOAT -> BoatGameScreen(model, Modifier.fillMaxSize(), exit = back)', game)
        self.assertIn('WordGame(model, premium)', game)
        self.assertIn('HoneycombPuzzle(', game)
        self.assertNotIn('PillTabs(', game)
        self.assertIn('@Composable internal fun HubTile(', (java / 'ui/StudyHub.kt').read_text())
        activity = (java / 'GameActivity.kt').read_text()
        for token in ['abstract class GameActivity(private val game: Int): ComponentActivity()',
                      'hide(WindowInsetsCompat.Type.systemBars())', 'BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE',
                      'FLAG_KEEP_SCREEN_ON', 'AppModel(application, gamesOnly = true)',
                      'class WordGameActivity: GameActivity(GameKind.WORDS)', 'class BoatGameActivity: GameActivity(GameKind.BOAT)',
                      'model.foregroundActivity(true)', 'model.foregroundActivity(false)']:
            self.assertIn(token, activity)
        manifest = (ASSETS / 'main/AndroidManifest.xml').read_text()
        self.assertIn('<activity android:name=".WordGameActivity" android:exported="false"', manifest)
        self.assertIn('<activity android:name=".BoatGameActivity" android:exported="false"', manifest)
        self.assertIn('if(gamesOnly) {', (java / 'data/AppModel.kt').read_text())
        boat = (java / 'ui/BoatGame.kt').read_text()
        self.assertIn('x < size.width / 2f) -1 else 1', boat)
        self.assertIn('getSharedPreferences("boat_game"', boat)
        self.assertIn('if(!running) { game.pause()', boat)
        self.assertIn('BackHandler {', boat)
        self.assertNotIn('RoundedCornerShape(24.dp)', boat)
        self.assertIn('withFrameNanos', boat)
        physics = (java / 'domain/BoatGame.kt').read_text()
        self.assertIn('playerVx += (target - playerVx) * (1f - exp(-k * d))', physics)
        self.assertIn('140f + 165f * (1f - exp(-elapsed / 80f))', physics)
        # Spelling on the water: words of the downloaded songs, meaning on top, letters among other letters.
        self.assertIn('model.syncGameWords(language, subscribed)', boat)
        self.assertIn('boatWordsFrom(definitions)', boat)
        self.assertIn('WordCard(word, filled, wordComplete, lives, wrongCount', boat)
        self.assertIn('model.speak(done.display, locale', boat)
        self.assertIn('val includeNeed = sinceNeeded >= 2 ||', physics)
        self.assertIn('fromWord.isNotEmpty() && random.nextFloat() < .45f', physics)
        self.assertIn('const val MaxLives = 3', physics)
        self.assertIn('score = 0; coins = 0', physics)
        self.assertNotIn('327', physics)
        # The game's own text uses the app font (Estedad), never the phone's; start / pause / game over are iOS-style
        # cards (app surface, 28 dp corners, grouped rows, full-width primary button and a red leave action).
        self.assertNotRegex(boat, r'TextStyle\((?!fontFamily = EstedadFamily)')
        for token in ['@Composable internal fun GameSheet(', 'shape = RoundedCornerShape(28.dp), color = colors.surface',
                      'StatGroup(rows)', 'SheetButtons(tr("دوباره بازی کن", "Play again")', 'internal val SheetRed = Color(0xFFFF3B30)',
                      'GameSheet(dim = .26f, swallowTaps = false)']:
            self.assertIn(token, boat)
        self.assertNotIn('YellowButton', boat)

    def test_game_page_offers_the_fruit_slice_letter_game(self):
        # «شکار حروف»: the fruit-slicing game of khodehydro/Drop (fruit-sword-game-development) as a third full-screen
        # game: its wooden board, fruits, bombs, halves, juice and blade, with the boat game's words and iOS cards.
        java = ASSETS / 'main/java/com/hydro/reedance'
        game = (java / 'ui/Game.kt').read_text()
        self.assertIn('GameTile(GameKind.SLICE, UiIcons.Fruit, UiIcons.FruitFilled,', game)
        self.assertIn('GameKind.SLICE -> SliceGameScreen(model, Modifier.fillMaxSize(), exit = back)', game)
        self.assertIn('GameKind.SLICE -> tr("شکار حروف", "Letter Slice")', game)
        activity = (java / 'GameActivity.kt').read_text()
        self.assertIn('class SliceGameActivity: GameActivity(GameKind.SLICE)', activity)
        self.assertIn('GameKind.SLICE -> SliceGameActivity::class.java', activity)
        manifest = (ASSETS / 'main/AndroidManifest.xml').read_text()
        self.assertIn('<activity android:name=".SliceGameActivity" android:exported="false" android:theme="@style/Theme.Reedance" android:screenOrientation="portrait" />', manifest)
        icons = load(ASSETS / 'main/assets/uicons-provenance.json')['icons']
        for name in ['Fruit', 'FruitFilled']:
            self.assertEqual('watermelon', icons[name]['glyph'])
            self.assertIn('val %s = R.drawable.%s' % (name, icons[name]['drawable']), (java / 'ui/Icons.kt').read_text())
            self.assertTrue((ASSETS / ('main/res/drawable/' + icons[name]['drawable'] + '.xml')).exists())
        physics = (java / 'domain/SliceGame.kt').read_text()
        for token in ['internal const val SliceWorldWidth = 397f', 'enum class FruitKind(val juice: Long, val inside: Long)',
                      'WATERMELON(0xFFF36550, 0xFFF78370)', 'KIWI(0xFF9FBF48, 0xFFDCE79A)', 'val vy = -sqrt(2f * g * (y - peak))',
                      'val points = 10 + max(0, combo - 1) * 5', 'combo = if(clock - lastCutAt < .62f) combo + 1 else 1',
                      'it.r * .88f', 'it.r * .82f', '.sortedBy { along(it.x, it.y, x0, y0, x1, y1) }',
                      'val includeNeed = sinceNeeded >= 2 ||', 'fromWord.isNotEmpty() && random.nextFloat() < .45f',
                      'lives = min(MaxLives, lives + 1)', 'const val MaxLives = 3', 'private fun firstBomb() = if(wordMode) 9f else 4.2f']:
            self.assertIn(token, physics)
        ui = (java / 'ui/SliceGame.kt').read_text()
        for token in ['getSharedPreferences("slice_game"', 'model.syncGameWords(language, subscribed)', 'boatWordsFrom(definitions)',
                      'model.speak(done.display, locale, "slice:" + done.key)', 'if(!running) { game.pause()', 'BackHandler {',
                      'withFrameNanos', 'game.swipe(last.x / k, last.y / k, p.x / k, p.y / k)', 'private fun DrawScope.paintWood(',
                      'Color(0xFF4B290F)', 'private fun DrawScope.drawBlade(', 'private fun DrawScope.drawHalf(',
                      'FruitKind.WATERMELON to FruitColors(Color(0xFFB8E16A), Color(0xFF62A83A), Color(0xFF28602C))',
                      'GameSheet(dim = .3f, swallowTaps = false)', 'SheetButtons(tr("دوباره بازی کن", "Play again")',
                      'RunWords(learned,', 'game.topReserve = hudBottom * SliceWorldWidth / widthPx']:
            self.assertIn(token, ui)
        # The game's text is Estedad, never the phone's font; the letters on the fruit are solid Rubik Black.
        self.assertIn('private val FruitLetterFamily = FontFamily(Font(R.font.rubik_black, FontWeight.Black))', ui)
        self.assertIn('val letterStyle = TextStyle(fontFamily = FruitLetterFamily', ui)
        self.assertIn('val lean = (rot * .25f).coerceIn(-.35f, .35f)', ui)
        fonts = load(ASSETS / 'main/assets/fonts-provenance.json')['gameLetters']
        font = ASSETS / 'main/res/font/rubik_black.ttf'
        self.assertEqual(hashlib.sha256(font.read_bytes()).hexdigest(), fonts['sha256'])
        self.assertTrue((ASSETS / 'main/assets/Rubik-OFL.txt').is_file())
        from fontTools.ttLib import TTFont
        cmap = set(TTFont(font).getBestCmap())
        self.assertEqual('', ''.join(ch for ch in 'ABCDEFGHIJKLMNOPQRSTUVWXYZÇĞİÖŞÜÄÖÜÉÈÊÀÂÑ0123456789+×' if ord(ch) not in cmap))
        self.assertNotRegex(ui, r'TextStyle\((?!fontFamily = (EstedadFamily|FruitLetterFamily))')
        self.assertNotIn('Arial', ui)

    def test_mini_player_matches_switch_and_tabs_width(self):
        # The mini player (playback page scrolled) lines up with the section switch above and the lesson tabs below.
        song = (ASSETS / 'main/java/com/hydro/reedance/ui/Song.kt').read_text()
        self.assertIn('Surface(Modifier.fillMaxWidth().padding(horizontal = CompactPlayerMargin, vertical = 4.dp)', song)
        self.assertEqual(2, song.count('padding(start = CompactPlayerMargin, end = CompactPlayerMargin, bottom = 8.dp)'))
        self.assertIn('private val CompactPlayerMargin = 20.dp', song)

    def test_screenshots_blocked_only_on_release_song_playback(self):
        java = ASSETS / 'main/java/com/hydro/reedance'
        for name in ['MainActivity.kt', 'GameActivity.kt']:
            self.assertNotIn('FLAG_SECURE', (java / name).read_text(), name)
        lock = (java / 'ui/ScreenshotLock.kt').read_text()
        self.assertIn('internal val ScreenshotLockEnabled: Boolean = !BuildConfig.DEMO_BUILD', lock)
        self.assertIn('if(secure) window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)', lock)
        self.assertIn('SecureWindow(ScreenshotLockEnabled && page == "song-playback")', (java / 'ui/App.kt').read_text())
        self.assertIn('DialogProperties(securePolicy = SecureFlagPolicy.Inherit)', (java / 'ui/CardSharing.kt').read_text())
        self.assertIn('com.hydro.reedance.ui.SecureOverlayFlag', (java / 'media/PlaybackLyricsOverlay.kt').read_text())
        gradle = (ASSETS.parent / 'build.gradle.kts').read_text()
        self.assertIn('buildConfigField("boolean", "DEMO_BUILD", "false")', gradle)

    def test_1100_words_in_english_learn_like_504(self):
        # 1100 Words You Need to Know (reednace-contents-doc en/1100-words): 46 weeks × 4 days, 5 words and an idiom
        # per day; an index for the list/SpellPad and one file per lesson, read when it is opened.
        folder = ASSETS / 'main/assets/vocab1100'
        index = load(folder / 'index.json')
        self.assertEqual(1, index['formatVersion'])
        self.assertEqual('en/1100-words', index['source']['path'])
        lessons = index['lessons']
        self.assertEqual(184, len(lessons))
        self.assertEqual(184, len(list(folder.glob('en-1100-words-w*-d*.json'))))
        self.assertEqual(list(range(1, 185)), [l['number'] for l in lessons])
        self.assertEqual({'B2', 'C1', 'C2'}, {l['level'] for l in lessons})
        self.assertEqual(920, sum(len(l['words']) for l in lessons))
        self.assertTrue(index['noticeFa'] and index['noticeEn'])
        for info in lessons:
            self.assertEqual(f"en-1100-words-w{info['week']:02d}-d{info['day']}", info['songId'])
            self.assertEqual((info['week'] - 1) * 4 + info['day'], info['number'])
            self.assertEqual(5, len(info['words']), info['songId'])
            lesson = load(folder / f"{info['songId']}.json")
            self.assertEqual(info['songId'], lesson['songId'])
            self.assertEqual([w['lexemeId'] for w in info['words']], [w['lexemeId'] for w in lesson['vocabulary']])
            # Studio 1.0.74: the day's idiom is a `sentences` item of kind "idiom" (no `idioms` list).
            self.assertNotIn('idioms', lesson)
            self.assertEqual(1, sum(1 for item in lesson['sentences'] if item['kind'] == 'idiom'), info['songId'])
            self.assertEqual(15, len(lesson['questions']), info['songId'])
            core = {w['lexemeId'] for w in lesson['vocabulary']}
            story = {t.get('lexemeId') for page in lesson['story']['pages'] for line in page for t in line['tokens']}
            self.assertTrue(core <= story, info['songId'])
        java = ASSETS / 'main/java/com/hydro/reedance'
        domain = (java / 'domain/EssentialWords.kt').read_text()
        for token in ['E1100("1100", "en-1100-words-", 5)', 'internal fun isEssentialSongId(songId: String): Boolean = vocabBookOf(songId) != null',
                      '"1100 · Week %02d · Day %d".format(week, day)']:
            self.assertIn(token, domain)
        hub = (java / 'ui/StudyHub.kt').read_text()
        self.assertIn('StudyTile(Words1100Route, UiIcons.Notes, UiIcons.NotesFilled, UiTint.Teal, language = "en")', hub)
        self.assertIn('Words1100Route -> tr("۱۱۰۰ واژه", "1100 Words")', hub)
        self.assertIn('Words1100Route -> EssentialWordsScreen(model, VocabBook.E1100)', (java / 'ui/App.kt').read_text())
        ui = (java / 'ui/EssentialWords.kt').read_text()
        for token in ['internal const val Words1100Route = "words1100"', '"C2" -> tr("سطح C2 · تسلط", "Level C2 · Proficient")',
                      'model.vocabLesson(id)', 'tr("هفتهٔ ${digits("$week", true)} · روز ${digits("$day", true)}", "Week $week · Day $day")']:
            self.assertIn(token, ui)
        # Lessons of both books turn green once their practice is passed (best score ≥ 80%, 12 of 15) and orange
        # when it was finished below that.
        self.assertIn('internal const val LessonPassPercent = 80', domain)
        self.assertIn('score.first >= lessonPassCount(score.second) -> LessonStatus.DONE', domain)
        for token in ['internal val LessonDoneColor = Color(0xFF12A150)', 'LessonStatus.PARTIAL -> LessonPartialColor',
                      'lerp(colors.surfaceContainerLow, accent, .13f)', 'if(best != null) LessonStatusNote(best)',
                      'val done = lessons.count { essentialLessonStatus(scores[it.songId]) == LessonStatus.DONE }']:
            self.assertIn(token, ui)
        store = (java / 'data/EssentialWordsStore.kt').read_text()
        self.assertIn('parseWords1100Index(read(context, Words1100Index))', store)
        self.assertIn('override fun removeEldestEntry(', store)

    def test_4000_words_book1_in_english_learn(self):
        # 4000 Essential English Words (reednace-contents-doc en/4000-words/Book 1): a red «4000» Learn tile with six
        # book tiles; Book 1 (30 units × 20 words) is bundled like 1100 Words, Books 2–6 show «به‌زودی».
        folder = ASSETS / 'main/assets/vocab4000/book1'
        index = load(folder / 'index.json')
        self.assertEqual(1, index['formatVersion'])
        self.assertEqual(1, index['book'])
        self.assertEqual('en/4000-words/Book 1', index['source']['path'])
        lessons = index['lessons']
        self.assertEqual(list(range(1, 31)), [l['number'] for l in lessons])
        self.assertEqual(30, len(list(folder.glob('en-4000-book1-u*.json'))))
        self.assertEqual(600, sum(len(l['words']) for l in lessons))
        self.assertEqual({'A1', 'A2'}, {l['level'] for l in lessons})
        self.assertTrue(index['noticeFa'] and index['noticeEn'])
        # The generated drafts' defects are repaired on import (see scripts/import_4000_words.py).
        self.assertEqual(180, index['repairs']['answerKey'])
        parts = {'noun', 'verb', 'adjective', 'adverb', 'preposition', 'pronoun', 'conjunction'}
        for info in lessons:
            self.assertEqual(f"en-4000-book1-u{info['number']:02d}", info['songId'])
            self.assertEqual(20, len(info['words']), info['songId'])
            lesson = load(folder / f"{info['songId']}.json")
            self.assertEqual([w['lexemeId'] for w in info['words']], [w['lexemeId'] for w in lesson['vocabulary']])
            self.assertTrue(all(w['partEn'] in parts and w['partFa'] != 'واژه' for w in lesson['vocabulary']), info['songId'])
            cards = {w['lexemeId']: w for w in lesson['vocabulary']}
            # 15 questions like the 1100 lessons: 10 meanings, 2 match rounds, 2 typed blanks, 1 sentence order.
            self.assertEqual(['choice'] * 10 + ['match', 'match', 'typing', 'typing', 'order'], [q['type'] for q in lesson['questions']])
            practised = set()
            for q in lesson['questions']:
                practised.update(q.get('relatedLexemeIds', []))
                if q['type'] == 'choice':
                    right = [o for o in q['options'] if o['id'] == q['correctId']]
                    self.assertEqual(1, len(right), (info['songId'], q['id']))
                    target = cards[q['relatedLexemeIds'][0]]
                    self.assertIn(right[0]['fa'], (target['translationFa'], target['lemma']), (info['songId'], q['id']))
                    self.assertEqual(len(q['options']), len({o['fa'] for o in q['options']}))
                elif q['type'] == 'match':
                    self.assertTrue(all(cards[p['lexemeId']]['translationFa'] == p['fa'] for p in q['pairs']))
                    self.assertEqual(len(q['pairs']), len({p['fa'] for p in q['pairs']}))
                elif q['type'] == 'typing':
                    self.assertEqual(1, q['context'].count('____'), q['context'])
                    line = next(l for l in lesson['lyrics'] if l['id'] == q['lineId'])
                    self.assertEqual(line['text'], q['context'].replace('____', q['accepted'][0]))
                else:
                    self.assertEqual(3, len(q['chunks']))
                    self.assertIn(' '.join(c['text'] for c in q['chunks']), [l['text'] for l in lesson['lyrics']])
            self.assertEqual(set(cards), practised, info['songId'])
            # The book's own reading text (en/data/book1/data.json), titled like the unit; not the drafts' "The Word
            # Wall" template and not an invented story.
            self.assertNotIn('Word Wall', lesson['story']['title'])
            self.assertEqual(info['storyTitle'], lesson['story']['title'])
            self.assertTrue(lesson['story']['titleFa'])
            self.assertTrue(all(4 <= len(page) <= 10 for page in lesson['story']['pages'][:-1]), info['songId'])
            self.assertTrue(all('نمونه‌ای برای کاربرد' not in line['translationFa'] for page in lesson['story']['pages'] for line in page))
            self.assertTrue(all(line['translationFa'] for page in lesson['story']['pages'] for line in page))
            self.assertTrue(all(not re.search('[A-Za-z]', w['translationFa']) for w in lesson['vocabulary']), info['songId'])
            # Lines: each word used in its example sentence (not «The word X means …»), with a real translation.
            self.assertEqual(20, len(lesson['lyrics']))
            for line, card in zip(lesson['lyrics'], lesson['vocabulary']):
                self.assertFalse(line['text'].startswith('The word'), line['text'])
                self.assertEqual(card['example']['text'], line['text'])
                self.assertIn(card['lexemeId'], {t.get('lexemeId') for t in line['tokens']}, line['text'])
                self.assertNotIn('نمونه‌ای برای کاربرد', line['translationFa'])
            lines = lesson['lyrics'] + [line for page in lesson['story']['pages'] for line in page]
            for line in lines:
                self.assertIsNone(re.search('[\u0600-\u06FF]', line['text']), line['text'])
                self.assertEqual(line['text'], ' '.join(t['surface'] for t in line['tokens']))
                self.assertTrue(all(any(c.isalnum() for c in t['surface']) for t in line['tokens']))
            story = {t.get('lexemeId') for page in lesson['story']['pages'] for line in page for t in line['tokens']}
            self.assertTrue(set(cards) <= story, info['songId'])
        stories = {l['number']: load(folder / f"{l['songId']}.json")['story'] for l in lessons}
        first = lambda n: stories[n]['pages'][0][0]['text']
        self.assertEqual('The Amalfi Coast in Italy is a beautiful place to travel.', first(1))
        self.assertEqual("Mia's father had a laboratory, but she had no idea what was in it.", first(2))
        self.assertEqual('A dog saw a group of animals across the road.', first(15))
        self.assertEqual('That\'s how the idiom "let the cat out of the bag" came to mean to tell a secret.',
                         stories[30]['pages'][-1][-1]['text'])
        self.assertEqual(1078, sum(len(page) for story in stories.values() for page in story['pages']))
        self.assertEqual('مسابقهٔ بزرگ', stories[15]['titleFa'])
        java = ASSETS / 'main/java/com/hydro/reedance'
        domain = (java / 'domain/EssentialWords.kt').read_text()
        for token in ['E4000B1("4000-1", "en-4000-book1-", 20)', 'internal const val Words4000Book1Folder = "vocab4000/book1"',
                      '"4000 · Book %d · Unit %02d".format(book, unit)', 'internal fun parseWords4000Index(text: String, book: VocabBook): VocabCatalog']:
            self.assertIn(token, domain)
        self.assertIn('parseWords4000Index(read(context, Words4000Book1Index), book)', (java / 'data/EssentialWordsStore.kt').read_text())
        hub = (java / 'ui/StudyHub.kt').read_text()
        self.assertIn('StudyTile(Words4000Route, UiIcons.BookOpen, UiIcons.BookOpenFilled, UiTint.Red, language = "en")', hub)
        self.assertIn('Words4000Route -> tr("۴۰۰۰ واژه", "4000 Words")', hub)
        ui = (java / 'ui/EssentialWords.kt').read_text()
        self.assertIn('internal val Words4000Color = Color(0xFFDC2626)', ui)  # red
        self.assertIn('VocabBook.E4000B1, VocabBook.E4000B2, VocabBook.E4000B3, VocabBook.E4000B4, VocabBook.E4000B5, VocabBook.E4000B6 -> tr("واحد ${digits("$number", true)}", "Unit $number")', ui)
        shelf = (java / 'ui/Words4000.kt').read_text()
        self.assertEqual(7, shelf.count('Words4000Book('))  # the data class and its six books
        self.assertIn('Words4000Book(1, "اول", Words4000Book1Route)', shelf)
        self.assertIn('Words4000Book(2, "دوم", Words4000Book2Route, Words4000Book2Color)', shelf)
        self.assertNotIn('null)', shelf.split('words4000Books = listOf(')[1].split('\n)')[0])  # all six books are bundled
        app = (java / 'ui/App.kt').read_text()
        self.assertIn('Words4000Route -> Words4000Screen(model, navigate)', app)
        self.assertIn('Words4000Book1Route -> EssentialWordsScreen(model, VocabBook.E4000B1)', app)
        self.assertIn('Words4000Book1Route, Words4000Book2Route, Words4000Book3Route, Words4000Book4Route, Words4000Book5Route,\n            Words4000Book6Route -> Words4000Route', app)
        self.assertTrue((ASSETS / 'main/res/drawable/uicon_book_open_filled.xml').exists())

    def test_4000_words_book2_from_the_book_with_a_yellow_tile(self):
        # Book 2 has no drafts: headwords, definitions, examples and stories come from the book (reednace-contents-doc
        # en/data/book2/data.json); Persian meanings, IPA, readings (scripts/data/4000-book2-meanings.txt) and all
        # translations (scripts/data/4000-book2-fa.txt) are hand-written. Its tile on the 4000 shelf is yellow.
        folder = ASSETS / 'main/assets/vocab4000/book2'
        index = load(folder / 'index.json')
        self.assertEqual((1, 2), (index['formatVersion'], index['book']))
        self.assertEqual('en/data/book2', index['source']['path'])
        lessons = index['lessons']
        self.assertEqual(list(range(1, 31)), [l['number'] for l in lessons])
        self.assertEqual(30, len(list(folder.glob('en-4000-book2-u*.json'))))
        self.assertEqual(600, len({w['lexemeId'] for l in lessons for w in l['words']}))
        self.assertEqual({'A2'}, {l['level'] for l in lessons})
        self.assertTrue(index['noticeFa'] and index['noticeEn'])
        parts = {'noun', 'verb', 'adjective', 'adverb', 'preposition', 'pronoun', 'conjunction'}
        book1 = {w['lexemeId'] for l in load(ASSETS / 'main/assets/vocab4000/book1/index.json')['lessons'] for w in l['words']}
        lines_total = 0
        for info in lessons:
            song = info['songId']
            self.assertEqual(f"en-4000-book2-u{info['number']:02d}", song)
            lesson = load(folder / f'{song}.json')
            self.assertEqual(info['storyTitle'], lesson['story']['title'])
            words = lesson['vocabulary']
            self.assertEqual([w['lexemeId'] for w in info['words']], [w['lexemeId'] for w in words])
            self.assertEqual(20, len({w['translationFa'] for w in words}), song)
            for w in words:
                self.assertIn(w['partEn'], parts, (song, w['lemma']))
                self.assertIsNone(re.search('[A-Za-z]', w['translationFa']), w['lemma'])
                self.assertIsNone(re.search('[A-Za-z]', w['faReading']), w['lemma'])
                self.assertRegex(w['ipa'], r'^/[^/]+/$')
                self.assertTrue(w['translationEn'] and w['translationEn'][-1] in '.!?', w['lemma'])
                self.assertIn(w['lemma'].lower(), w['example']['text'].lower().replace('-', ' ') + ' ' + w['lemma'].lower())
                self.assertRegex(w['example']['translationFa'], '[\u0600-\u06FF]')
            self.assertEqual(['choice'] * 10 + ['match', 'match', 'typing', 'typing', 'order'], [q['type'] for q in lesson['questions']])
            cards = {w['lexemeId']: w for w in words}
            practised = set()
            for q in lesson['questions']:
                practised.update(q.get('relatedLexemeIds', []))
                if q['type'] == 'choice':
                    right = [o for o in q['options'] if o['id'] == q['correctId']]
                    self.assertEqual([cards[q['relatedLexemeIds'][0]]['translationFa']], [o['fa'] for o in right])
                    self.assertEqual(3, len({o['fa'] for o in q['options']}))
            self.assertEqual(set(cards), practised, song)
            # Lines: the book's example sentences with the word marked.
            self.assertEqual([w['example']['text'] for w in words], [l['text'] for l in lesson['lyrics']])
            for line, card in zip(lesson['lyrics'], words):
                self.assertIn(card['lexemeId'], {t.get('lexemeId') for t in line['tokens']}, line['text'])
            pages = lesson['story']['pages']
            self.assertTrue(all(4 <= len(page) <= 10 for page in pages[:-1]), song)
            self.assertRegex(lesson['story']['titleFa'], '[\u0600-\u06FF]')
            for line in lesson['lyrics'] + [line for page in pages for line in page]:
                self.assertRegex(line['translationFa'], '[\u0600-\u06FF]', line['text'])
                self.assertNotIn('*', line['text'])  # footnote marks and footnotes are dropped
                self.assertEqual(line['text'], ' '.join(t['surface'] for t in line['tokens']))
                self.assertTrue(all('translationFa' in t for t in line['tokens'] if re.search('[A-Za-z]', t['surface'])), line['text'])
            story = {t.get('lexemeId') for page in pages for line in page for t in line['tokens']}
            self.assertTrue(set(cards) <= story, song)
            lines_total += sum(len(page) for page in pages)
        self.assertEqual(797, lines_total)
        stories = {l['number']: load(folder / f"{l['songId']}.json") for l in lessons}
        self.assertEqual('More people visit France than any other place in the world.', stories[1]['story']['pages'][0][0]['text'])
        self.assertEqual('How Comet Got His Tail', stories[25]['story']['title'])  # the book's typo "Taill" is fixed
        self.assertEqual('I finally climbed Mt. Everest, the tallest mountain in the world.', stories[5]['story']['pages'][0][1]['text'])
        also = next(w for w in stories[6]['vocabulary'] if w['lemma'] == 'also')
        self.assertEqual(('adverb', 'قید'), (also['partEn'], also['partFa']))  # the book tags it adj.
        consist = next(w for w in stories[2]['vocabulary'] if w['lemma'] == 'consist')
        self.assertEqual('To consist of certain parts or things is to be made of them.', consist['translationEn'])
        self.assertEqual('دوازده ماه', stories[2]['story']['titleFa'])
        java = ASSETS / 'main/java/com/hydro/reedance'
        domain = (java / 'domain/EssentialWords.kt').read_text()
        for token in ['E4000B2("4000-2", "en-4000-book2-", 20)', 'internal const val Words4000Book2Folder = "vocab4000/book2"',
                      'words4000Book2Id.matches(songId) -> "$Words4000Book2Folder/$songId.json"',
                      'VocabBook.E4000B2 -> words4000LessonLabel(2, number)']:
            self.assertIn(token, domain)
        self.assertIn('parseWords4000Index(read(context, Words4000Book2Index), book)', (java / 'data/EssentialWordsStore.kt').read_text())
        ui = (java / 'ui/EssentialWords.kt').read_text()
        self.assertIn('internal val Words4000Book2Color = Color(0xFFCA8A04)', ui)  # yellow
        self.assertIn('VocabBook.E4000B2 -> Words4000Book2Color', ui)
        # Its name is in the app header (StudyHub.kt's route title), not inside the page (asserted above).
        shelf = (java / 'ui/Words4000.kt').read_text()
        self.assertIn('val container = if(available) tone else lerp(colors.surfaceContainerLow, tone, .10f)', shelf)
        self.assertNotIn('Words4000Color.copy', shelf)
        self.assertIn('Words4000Book2Route -> tr("۴۰۰۰ واژه · کتاب دوم", "4000 Words · Book 2")', (java / 'ui/StudyHub.kt').read_text())
        self.assertIn('Words4000Book2Route -> EssentialWordsScreen(model, VocabBook.E4000B2)', (java / 'ui/App.kt').read_text())

    def test_4000_words_book3_from_the_book_with_a_turquoise_tile(self):
        # Book 3 like Book 2: headwords, definitions, examples and stories from the book (reednace-contents-doc
        # en/data/book3/data.json); Persian meanings, IPA, readings (scripts/data/4000-book3-meanings.txt) and all
        # translations (scripts/data/4000-book3-fa.txt) are hand-written. Its tile on the 4000 shelf is turquoise.
        folder = ASSETS / 'main/assets/vocab4000/book3'
        index = load(folder / 'index.json')
        self.assertEqual((1, 3), (index['formatVersion'], index['book']))
        self.assertEqual('en/data/book3', index['source']['path'])
        lessons = index['lessons']
        self.assertEqual(list(range(1, 31)), [l['number'] for l in lessons])
        self.assertEqual(30, len(list(folder.glob('en-4000-book3-u*.json'))))
        self.assertEqual(600, len({w['lexemeId'] for l in lessons for w in l['words']}))
        self.assertEqual({'B1'}, {l['level'] for l in lessons})
        self.assertTrue(index['noticeFa'] and index['noticeEn'])
        parts = {'noun', 'verb', 'adjective', 'adverb', 'preposition', 'pronoun', 'conjunction'}
        lines_total = 0
        for info in lessons:
            song = info['songId']
            self.assertEqual(f"en-4000-book3-u{info['number']:02d}", song)
            lesson = load(folder / f'{song}.json')
            self.assertEqual(info['storyTitle'], lesson['story']['title'])
            words = lesson['vocabulary']
            self.assertEqual([w['lexemeId'] for w in info['words']], [w['lexemeId'] for w in words])
            self.assertEqual(20, len({w['translationFa'] for w in words}), song)
            for w in words:
                self.assertIn(w['partEn'], parts, (song, w['lemma']))
                self.assertIsNone(re.search('[A-Za-z]', w['translationFa']), w['lemma'])
                self.assertIsNone(re.search('[A-Za-z]', w['faReading']), w['lemma'])
                self.assertRegex(w['ipa'], r'^/[^/]+/$')
                self.assertTrue(w['translationEn'] and w['translationEn'][-1] in '.!?', w['lemma'])
                self.assertIn(w['lemma'].lower(), w['example']['text'].lower().replace('-', ' ') + ' ' + w['lemma'].lower())
                self.assertRegex(w['example']['translationFa'], '[\u0600-\u06FF]')
            self.assertEqual(['choice'] * 10 + ['match', 'match', 'typing', 'typing', 'order'], [q['type'] for q in lesson['questions']])
            cards = {w['lexemeId']: w for w in words}
            practised = set()
            for q in lesson['questions']:
                practised.update(q.get('relatedLexemeIds', []))
                if q['type'] == 'choice':
                    right = [o for o in q['options'] if o['id'] == q['correctId']]
                    self.assertEqual([cards[q['relatedLexemeIds'][0]]['translationFa']], [o['fa'] for o in right])
                    self.assertEqual(3, len({o['fa'] for o in q['options']}))
            self.assertEqual(set(cards), practised, song)
            # Lines: the book's example sentences with the word marked.
            self.assertEqual([w['example']['text'] for w in words], [l['text'] for l in lesson['lyrics']])
            for line, card in zip(lesson['lyrics'], words):
                self.assertIn(card['lexemeId'], {t.get('lexemeId') for t in line['tokens']}, line['text'])
            pages = lesson['story']['pages']
            self.assertTrue(all(4 <= len(page) <= 10 for page in pages[:-1]), song)
            self.assertRegex(lesson['story']['titleFa'], '[\u0600-\u06FF]')
            for line in lesson['lyrics'] + [line for page in pages for line in page]:
                self.assertRegex(line['translationFa'], '[\u0600-\u06FF]', line['text'])
                self.assertNotIn('*', line['text'])  # footnote marks and footnotes are dropped
                self.assertEqual(line['text'], ' '.join(t['surface'] for t in line['tokens']))
                self.assertTrue(all('translationFa' in t for t in line['tokens'] if re.search('[A-Za-z]', t['surface'])), line['text'])
            story = {t.get('lexemeId') for page in pages for line in page for t in line['tokens']}
            self.assertTrue(set(cards) <= story, song)
            lines_total += sum(len(page) for page in pages)
        self.assertEqual(874, lines_total)
        stories = {l['number']: load(folder / f"{l['songId']}.json") for l in lessons}
        self.assertEqual('The distinct history of the famous Great Pyramids has been studied for many years by people who study archaeology.',
                         stories[1]['story']['pages'][0][0]['text'])
        self.assertEqual(['The Great Pyramids Of Egypt', 'The Real Saint Nick', 'The Island'],
                         [stories[n]['story']['title'] for n in (1, 2, 30)])
        self.assertEqual('سنت نیک واقعی', stories[2]['story']['titleFa'])
        story_lines = lambda n: [line for page in stories[n]['story']['pages'] for line in page]
        # Source slips fixed on import: the malformed "occupy" item, a glued "Thunderboomed", missing quotes.
        self.assertIn('en:occupy', {w['lexemeId'] for w in stories[2]['vocabulary']})
        thunder = next(line for line in story_lines(18) if line['text'] == 'Thunder boomed.')
        self.assertEqual(['en:thunder', 'en:boom'], [t.get('lexemeId') for t in thunder['tokens']])
        self.assertIn('"Just give her a pear," she said.', [line['text'] for line in story_lines(19)])
        self.assertIn('"That\'s not true!" said my mom.', [line['text'] for line in story_lines(26)])
        part = lambda n, lemma: next(w['partEn'] for w in stories[n]['vocabulary'] if w['lemma'] == lemma)
        self.assertEqual(('verb', 'noun'), (part(13, 'inhabit'), part(11, 'host')))  # the book tags them n. and v.
        java = ASSETS / 'main/java/com/hydro/reedance'
        domain = (java / 'domain/EssentialWords.kt').read_text()
        for token in ['E4000B3("4000-3", "en-4000-book3-", 20)', 'internal const val Words4000Book3Folder = "vocab4000/book3"',
                      'words4000Book3Id.matches(songId) -> "$Words4000Book3Folder/$songId.json"',
                      'VocabBook.E4000B3 -> words4000LessonLabel(3, number)']:
            self.assertIn(token, domain)
        self.assertIn('parseWords4000Index(read(context, Words4000Book3Index), book)', (java / 'data/EssentialWordsStore.kt').read_text())
        ui = (java / 'ui/EssentialWords.kt').read_text()
        self.assertIn('internal val Words4000Book3Color = Color(0xFF11A7A0)', ui)  # turquoise
        self.assertNotIn(ui.split('Words4000Book3Color = Color(')[1][:10], {'0xFF0F766E', '0xFF0891B2'})
        self.assertIn('VocabBook.E4000B3 -> Words4000Book3Color', ui)
        shelf = (java / 'ui/Words4000.kt').read_text()
        self.assertIn('Words4000Book(3, "سوم", Words4000Book3Route, Words4000Book3Color)', shelf)
        self.assertIn('Words4000Book3Route -> tr("۴۰۰۰ واژه · کتاب سوم", "4000 Words · Book 3")', (java / 'ui/StudyHub.kt').read_text())
        self.assertIn('Words4000Book3Route -> EssentialWordsScreen(model, VocabBook.E4000B3)', (java / 'ui/App.kt').read_text())

    def test_4000_words_book4_from_the_book_with_a_purple_tile(self):
        # Book 4 like Books 2 and 3: headwords, definitions, examples and stories from the book (reednace-contents-doc
        # en/data/book4/data.json); Persian meanings, IPA, readings (scripts/data/4000-book4-meanings.txt) and all
        # translations (scripts/data/4000-book4-fa.txt) are hand-written. Its tile on the 4000 shelf is purple.
        folder = ASSETS / 'main/assets/vocab4000/book4'
        index = load(folder / 'index.json')
        self.assertEqual((1, 4), (index['formatVersion'], index['book']))
        self.assertEqual('en/data/book4', index['source']['path'])
        lessons = index['lessons']
        self.assertEqual(list(range(1, 31)), [l['number'] for l in lessons])
        self.assertEqual(30, len(list(folder.glob('en-4000-book4-u*.json'))))
        self.assertEqual(600, len({w['lexemeId'] for l in lessons for w in l['words']}))
        self.assertEqual({'B1'}, {l['level'] for l in lessons})
        self.assertTrue(index['noticeFa'] and index['noticeEn'])
        parts = {'noun', 'verb', 'adjective', 'adverb', 'preposition', 'pronoun', 'conjunction'}
        lines_total = 0
        for info in lessons:
            song = info['songId']
            self.assertEqual(f"en-4000-book4-u{info['number']:02d}", song)
            lesson = load(folder / f'{song}.json')
            self.assertEqual(info['storyTitle'], lesson['story']['title'])
            words = lesson['vocabulary']
            self.assertEqual([w['lexemeId'] for w in info['words']], [w['lexemeId'] for w in words])
            self.assertEqual(20, len({w['translationFa'] for w in words}), song)
            for w in words:
                self.assertIn(w['partEn'], parts, (song, w['lemma']))
                self.assertIsNone(re.search('[A-Za-z]', w['translationFa']), w['lemma'])
                self.assertIsNone(re.search('[A-Za-z]', w['faReading']), w['lemma'])
                self.assertRegex(w['ipa'], r'^/[^/]+/$')
                self.assertTrue(w['translationEn'] and w['translationEn'].rstrip('"')[-1] in '.!?', w['lemma'])  # '… "in the beginning."'
                self.assertIn(w['lemma'].lower(), w['example']['text'].lower().replace('-', ' ') + ' ' + w['lemma'].lower())
                self.assertRegex(w['example']['translationFa'], '[\u0600-\u06FF]')
            self.assertEqual(['choice'] * 10 + ['match', 'match', 'typing', 'typing', 'order'], [q['type'] for q in lesson['questions']])
            cards = {w['lexemeId']: w for w in words}
            practised = set()
            for q in lesson['questions']:
                practised.update(q.get('relatedLexemeIds', []))
                if q['type'] == 'choice':
                    right = [o for o in q['options'] if o['id'] == q['correctId']]
                    self.assertEqual([cards[q['relatedLexemeIds'][0]]['translationFa']], [o['fa'] for o in right])
                    self.assertEqual(3, len({o['fa'] for o in q['options']}))
            self.assertEqual(set(cards), practised, song)
            # Lines: the book's example sentences with the word marked.
            self.assertEqual([w['example']['text'] for w in words], [l['text'] for l in lesson['lyrics']])
            for line, card in zip(lesson['lyrics'], words):
                self.assertIn(card['lexemeId'], {t.get('lexemeId') for t in line['tokens']}, line['text'])
            pages = lesson['story']['pages']
            self.assertTrue(all(4 <= len(page) <= 10 for page in pages[:-1]), song)
            self.assertRegex(lesson['story']['titleFa'], '[\u0600-\u06FF]')
            for line in lesson['lyrics'] + [line for page in pages for line in page]:
                self.assertRegex(line['translationFa'], '[\u0600-\u06FF]', line['text'])
                self.assertNotIn('*', line['text'])  # footnote marks and footnotes are dropped
                self.assertEqual(line['text'], ' '.join(t['surface'] for t in line['tokens']))
                self.assertTrue(all('translationFa' in t for t in line['tokens'] if re.search('[A-Za-z]', t['surface'])), line['text'])
            story = {t.get('lexemeId') for page in pages for line in page for t in line['tokens']}
            self.assertTrue(set(cards) <= story, song)
            lines_total += sum(len(page) for page in pages)
        self.assertEqual(744, lines_total)
        stories = {l['number']: load(folder / f"{l['songId']}.json") for l in lessons}
        self.assertEqual('All around the world, people who have mobile devices are likely to have a presence on social media.',
                         stories[1]['story']['pages'][0][0]['text'])
        self.assertEqual(['Social Media', 'Enhanced Weathering', 'Hundred Plays'],
                         [stories[n]['story']['title'] for n in (1, 2, 30)])
        self.assertEqual('هوازدگی تقویت‌شده', stories[2]['story']['titleFa'])
        story_lines = lambda n: [line for page in stories[n]['story']['pages'] for line in page]
        # Source slips fixed on import: missing closing quotes and mixed quote marks.
        self.assertIn('"Next week, we\'ll be studying humanitarian efforts around the world since the time of the Renaissance, '
                      'including those to help the blind," she said.', [line['text'] for line in story_lines(13)])
        self.assertIn('"Thank you all so much," the landlord said during the party.', [line['text'] for line in story_lines(17)])
        self.assertIn('He thought to himself, "Those idiots should have been more alert.', [line['text'] for line in story_lines(9)])
        part = lambda n, lemma: next(w['partEn'] for w in stories[n]['vocabulary'] if w['lemma'] == lemma)
        self.assertEqual(('adjective',) * 3, (part(9, 'integral'), part(11, 'latter'), part(15, 'quantum')))  # the book tags them n.
        java = ASSETS / 'main/java/com/hydro/reedance'
        domain = (java / 'domain/EssentialWords.kt').read_text()
        for token in ['E4000B4("4000-4", "en-4000-book4-", 20)', 'internal const val Words4000Book4Folder = "vocab4000/book4"',
                      'words4000Book4Id.matches(songId) -> "$Words4000Book4Folder/$songId.json"',
                      'VocabBook.E4000B4 -> words4000LessonLabel(4, number)']:
            self.assertIn(token, domain)
        self.assertIn('parseWords4000Index(read(context, Words4000Book4Index), book)', (java / 'data/EssentialWordsStore.kt').read_text())
        ui = (java / 'ui/EssentialWords.kt').read_text()
        self.assertIn('internal val Words4000Book4Color = Color(0xFF9C27B0)', ui)  # purple
        self.assertNotIn(ui.split('Words4000Book4Color = Color(')[1][:10], {'0xFF8B3DF5', '0xFF4F46E5'})  # games, SpellPad
        self.assertIn('VocabBook.E4000B4 -> Words4000Book4Color', ui)
        shelf = (java / 'ui/Words4000.kt').read_text()
        self.assertIn('Words4000Book(4, "چهارم", Words4000Book4Route, Words4000Book4Color)', shelf)
        self.assertIn('Words4000Book4Route -> tr("۴۰۰۰ واژه · کتاب چهارم", "4000 Words · Book 4")', (java / 'ui/StudyHub.kt').read_text())
        self.assertIn('Words4000Book4Route -> EssentialWordsScreen(model, VocabBook.E4000B4)', (java / 'ui/App.kt').read_text())

    def test_4000_words_book5_from_the_book_with_a_green_tile(self):
        # Book 5 like Books 2–4: headwords, definitions, examples and stories from the book (reednace-contents-doc
        # en/data/book5/data.json); Persian meanings, IPA, readings (scripts/data/4000-book5-meanings.txt) and all
        # translations (scripts/data/4000-book5-fa.txt) are hand-written. Its tile on the 4000 shelf is green.
        folder = ASSETS / 'main/assets/vocab4000/book5'
        index = load(folder / 'index.json')
        self.assertEqual((1, 5), (index['formatVersion'], index['book']))
        self.assertEqual('en/data/book5', index['source']['path'])
        lessons = index['lessons']
        self.assertEqual(list(range(1, 31)), [l['number'] for l in lessons])
        self.assertEqual(30, len(list(folder.glob('en-4000-book5-u*.json'))))
        self.assertEqual(600, len({w['lexemeId'] for l in lessons for w in l['words']}))
        self.assertEqual({'B2'}, {l['level'] for l in lessons})
        self.assertTrue(index['noticeFa'] and index['noticeEn'])
        parts = {'noun', 'verb', 'adjective', 'adverb', 'preposition', 'pronoun', 'conjunction'}
        lines_total = 0
        for info in lessons:
            song = info['songId']
            self.assertEqual(f"en-4000-book5-u{info['number']:02d}", song)
            lesson = load(folder / f'{song}.json')
            self.assertEqual(info['storyTitle'], lesson['story']['title'])
            words = lesson['vocabulary']
            self.assertEqual([w['lexemeId'] for w in info['words']], [w['lexemeId'] for w in words])
            self.assertEqual(20, len({w['translationFa'] for w in words}), song)
            for w in words:
                self.assertIn(w['partEn'], parts, (song, w['lemma']))
                self.assertIsNone(re.search('[A-Za-z]', w['translationFa']), w['lemma'])
                self.assertIsNone(re.search('[A-Za-z]', w['faReading']), w['lemma'])
                self.assertRegex(w['ipa'], r'^/[^/]+/$')
                self.assertTrue(w['translationEn'] and w['translationEn'].rstrip('"')[-1] in '.!?', w['lemma'])  # '… "in the beginning."'
                self.assertIn(w['lemma'].lower(), w['example']['text'].lower().replace('-', ' ') + ' ' + w['lemma'].lower())
                self.assertRegex(w['example']['translationFa'], '[\u0600-\u06FF]')
            self.assertEqual(['choice'] * 10 + ['match', 'match', 'typing', 'typing', 'order'], [q['type'] for q in lesson['questions']])
            cards = {w['lexemeId']: w for w in words}
            practised = set()
            for q in lesson['questions']:
                practised.update(q.get('relatedLexemeIds', []))
                if q['type'] == 'choice':
                    right = [o for o in q['options'] if o['id'] == q['correctId']]
                    self.assertEqual([cards[q['relatedLexemeIds'][0]]['translationFa']], [o['fa'] for o in right])
                    self.assertEqual(3, len({o['fa'] for o in q['options']}))
            self.assertEqual(set(cards), practised, song)
            # Lines: the book's example sentences with the word marked.
            self.assertEqual([w['example']['text'] for w in words], [l['text'] for l in lesson['lyrics']])
            for line, card in zip(lesson['lyrics'], words):
                self.assertIn(card['lexemeId'], {t.get('lexemeId') for t in line['tokens']}, line['text'])
            pages = lesson['story']['pages']
            self.assertTrue(all(4 <= len(page) <= 10 for page in pages[:-1]), song)
            self.assertRegex(lesson['story']['titleFa'], '[\u0600-\u06FF]')
            for line in lesson['lyrics'] + [line for page in pages for line in page]:
                self.assertRegex(line['translationFa'], '[\u0600-\u06FF]', line['text'])
                self.assertNotIn('*', line['text'])  # footnote marks and footnotes are dropped
                self.assertEqual(line['text'], ' '.join(t['surface'] for t in line['tokens']))
                self.assertTrue(all('translationFa' in t for t in line['tokens'] if re.search('[A-Za-z]', t['surface'])), line['text'])
            story = {t.get('lexemeId') for page in pages for line in page for t in line['tokens']}
            self.assertTrue(set(cards) <= story, song)
            lines_total += sum(len(page) for page in pages)
        self.assertEqual(913, lines_total)
        stories = {l['number']: load(folder / f"{l['songId']}.json") for l in lessons}
        self.assertEqual('Many people believe that chocolate originally came from Europe.', stories[1]['story']['pages'][0][0]['text'])
        self.assertEqual(['The History of Chocolate', 'Monkey Island', "Isaac's First Plane Trip", 'How the Dinosaurs Really Died', 'The Heirs'],
                         [stories[n]['story']['title'] for n in (1, 2, 19, 23, 30)])  # the <h3> titles, not the misspelt unit names
        self.assertEqual('جزیرهٔ میمون‌ها', stories[2]['story']['titleFa'])
        story_lines = lambda n: [line['text'] for page in stories[n]['story']['pages'] for line in page]
        # Source slips fixed on import: a broken example, a cut definition, a capitalised headword, quotes and hyphens.
        card = lambda n, lemma: next(w for w in stories[n]['vocabulary'] if w['lemma'] == lemma)
        self.assertEqual('The thick blanket made the bed very cozy.', card(22, 'cozy')['example']['text'])
        self.assertTrue(card(27, 'equator')['translationEn'].startswith('The equator is'))
        self.assertEqual('en:oxygen', card(27, 'oxygen')['lexemeId'])
        self.assertIn('"The race is about to start," said the coach.', story_lines(13))
        self.assertIn('"I proclaim that the office building should be built," he said.', story_lines(7))
        self.assertIn('Some say he even sang the melodies of well-known songs while the capital burned.', story_lines(4))
        self.assertIn('She turned it to the “on” mode, but it wouldn\'t work.', story_lines(8))
        for n in stories:
            for text in story_lines(n):
                self.assertFalse('"' in text and ('“' in text or '”' in text), text)  # one kind of quote mark per line
        java = ASSETS / 'main/java/com/hydro/reedance'
        domain = (java / 'domain/EssentialWords.kt').read_text()
        for token in ['E4000B5("4000-5", "en-4000-book5-", 20)', 'internal const val Words4000Book5Folder = "vocab4000/book5"',
                      'words4000Book5Id.matches(songId) -> "$Words4000Book5Folder/$songId.json"',
                      'VocabBook.E4000B5 -> words4000LessonLabel(5, number)']:
            self.assertIn(token, domain)
        self.assertIn('parseWords4000Index(read(context, Words4000Book5Index), book)', (java / 'data/EssentialWordsStore.kt').read_text())
        ui = (java / 'ui/EssentialWords.kt').read_text()
        self.assertIn('internal val Words4000Book5Color = Color(0xFF2E7D32)', ui)  # green
        self.assertNotIn(ui.split('Words4000Book5Color = Color(')[1][:10], {'0xFF12A150', '0xFF0F766E', '0xFF11A7A0'})  # Gym, 1100, Book 3
        self.assertIn('VocabBook.E4000B5 -> Words4000Book5Color', ui)
        shelf = (java / 'ui/Words4000.kt').read_text()
        self.assertIn('Words4000Book(5, "پنجم", Words4000Book5Route, Words4000Book5Color)', shelf)
        self.assertIn('Words4000Book5Route -> tr("۴۰۰۰ واژه · کتاب پنجم", "4000 Words · Book 5")', (java / 'ui/StudyHub.kt').read_text())
        self.assertIn('Words4000Book5Route -> EssentialWordsScreen(model, VocabBook.E4000B5)', (java / 'ui/App.kt').read_text())

    def test_4000_words_book6_from_the_book_with_a_blue_tile(self):
        # Book 6 like Books 2–5: headwords, definitions, examples and stories from the book (reednace-contents-doc
        # en/data/book6/data.json); Persian meanings, IPA, readings (scripts/data/4000-book6-meanings.txt) and all
        # translations (scripts/data/4000-book6-fa.txt) are hand-written. Its tile on the 4000 shelf is a medium dark blue («آبی تیره روشن»).
        folder = ASSETS / 'main/assets/vocab4000/book6'
        index = load(folder / 'index.json')
        self.assertEqual((1, 6), (index['formatVersion'], index['book']))
        self.assertEqual('en/data/book6', index['source']['path'])
        lessons = index['lessons']
        self.assertEqual(list(range(1, 31)), [l['number'] for l in lessons])
        self.assertEqual(30, len(list(folder.glob('en-4000-book6-u*.json'))))
        self.assertEqual(600, len({w['lexemeId'] for l in lessons for w in l['words']}))
        self.assertEqual({'B2'}, {l['level'] for l in lessons})
        self.assertTrue(index['noticeFa'] and index['noticeEn'])
        parts = {'noun', 'verb', 'adjective', 'adverb', 'preposition', 'pronoun', 'conjunction'}
        lines_total = 0
        for info in lessons:
            song = info['songId']
            self.assertEqual(f"en-4000-book6-u{info['number']:02d}", song)
            lesson = load(folder / f'{song}.json')
            self.assertEqual(info['storyTitle'], lesson['story']['title'])
            words = lesson['vocabulary']
            self.assertEqual([w['lexemeId'] for w in info['words']], [w['lexemeId'] for w in words])
            self.assertEqual(20, len({w['translationFa'] for w in words}), song)
            for w in words:
                self.assertIn(w['partEn'], parts, (song, w['lemma']))
                self.assertIsNone(re.search('[A-Za-z]', w['translationFa']), w['lemma'])
                self.assertIsNone(re.search('[A-Za-z]', w['faReading']), w['lemma'])
                self.assertRegex(w['ipa'], r'^/[^/]+/$')
                self.assertTrue(w['translationEn'] and w['translationEn'].rstrip('"')[-1] in '.!?', w['lemma'])  # '… "in the beginning."'
                self.assertIn(w['lemma'].lower(), w['example']['text'].lower().replace('-', ' ') + ' ' + w['lemma'].lower())
                self.assertRegex(w['example']['translationFa'], '[\u0600-\u06FF]')
            self.assertEqual(['choice'] * 10 + ['match', 'match', 'typing', 'typing', 'order'], [q['type'] for q in lesson['questions']])
            cards = {w['lexemeId']: w for w in words}
            practised = set()
            for q in lesson['questions']:
                practised.update(q.get('relatedLexemeIds', []))
                if q['type'] == 'choice':
                    right = [o for o in q['options'] if o['id'] == q['correctId']]
                    self.assertEqual([cards[q['relatedLexemeIds'][0]]['translationFa']], [o['fa'] for o in right])
                    self.assertEqual(3, len({o['fa'] for o in q['options']}))
            self.assertEqual(set(cards), practised, song)
            # Lines: the book's example sentences with the word marked.
            self.assertEqual([w['example']['text'] for w in words], [l['text'] for l in lesson['lyrics']])
            for line, card in zip(lesson['lyrics'], words):
                self.assertIn(card['lexemeId'], {t.get('lexemeId') for t in line['tokens']}, line['text'])
            pages = lesson['story']['pages']
            self.assertTrue(all(4 <= len(page) <= 10 for page in pages[:-1]), song)
            self.assertRegex(lesson['story']['titleFa'], '[\u0600-\u06FF]')
            for line in lesson['lyrics'] + [line for page in pages for line in page]:
                self.assertRegex(line['translationFa'], '[\u0600-\u06FF]', line['text'])
                self.assertNotIn('*', line['text'])  # footnote marks and footnotes are dropped
                self.assertEqual(line['text'], ' '.join(t['surface'] for t in line['tokens']))
                self.assertTrue(all('translationFa' in t for t in line['tokens'] if re.search('[A-Za-z]', t['surface'])), line['text'])
            story = {t.get('lexemeId') for page in pages for line in page for t in line['tokens']}
            self.assertTrue(set(cards) <= story, song)
            lines_total += sum(len(page) for page in pages)
        self.assertEqual(868, lines_total)
        stories = {l['number']: load(folder / f"{l['songId']}.json") for l in lessons}
        self.assertEqual('Plastic shopping bags are utilized almost everywhere.', stories[1]['story']['pages'][0][0]['text'])
        self.assertEqual(['Environment Over Convenience', '"I Didn\'t Do It!"', 'Watch Out!', "The Editor's Choice", 'The Shortcut'],
                         [stories[n]['story']['title'] for n in (1, 11, 19, 27, 30)])
        self.assertEqual('میان‌بر', stories[30]['story']['titleFa'])
        story_lines = lambda n: [line['text'] for page in stories[n]['story']['pages'] for line in page]
        card = lambda n, lemma: next(w for w in stories[n]['vocabulary'] if w['lemma'] == lemma)
        self.assertEqual('adjective', card(14, 'relevant')['partEn'])  # the book tags it an adverb
        # Source slips fixed on import: a typo, quotes left open or mixed, a missing full stop.
        self.assertIn('After I eat, I release nitrogen gas.', story_lines(5))
        self.assertIn('"You should give up," his friends told him.', story_lines(24))
        self.assertIn('“What was that?” he wondered.', story_lines(22))
        self.assertIn('"You will just have to live with the change."', story_lines(29))
        # Names that are also common words read as names ("Bill" ≠ bill).
        bill = next(t for page in stories[7]['story']['pages'] for line in page for t in line['tokens'] if t['surface'] == 'Bill')
        self.assertEqual('بیل (نام خاص)', bill['translationFa'])
        for n in stories:
            for text in story_lines(n):
                self.assertFalse('"' in text and ('“' in text or '”' in text), text)  # one kind of quote mark per line
        java = ASSETS / 'main/java/com/hydro/reedance'
        domain = (java / 'domain/EssentialWords.kt').read_text()
        for token in ['E4000B6("4000-6", "en-4000-book6-", 20)', 'internal const val Words4000Book6Folder = "vocab4000/book6"',
                      'words4000Book6Id.matches(songId) -> "$Words4000Book6Folder/$songId.json"',
                      'VocabBook.E4000B6 -> words4000LessonLabel(6, number)']:
            self.assertIn(token, domain)
        self.assertIn('parseWords4000Index(read(context, Words4000Book6Index), book)', (java / 'data/EssentialWordsStore.kt').read_text())
        ui = (java / 'ui/EssentialWords.kt').read_text()
        self.assertIn('internal val Words4000Book6Color = Color(0xFF1565C0)', ui)  # medium dark blue
        self.assertNotIn(ui.split('Words4000Book6Color = Color(')[1][:10], {'0xFF3557F5', '0xFF0284C7', '0xFF0891B2', '0xFF4F46E5'})  # review, Boat, ReeTalk, SpellPad
        self.assertIn('VocabBook.E4000B6 -> Words4000Book6Color', ui)
        shelf = (java / 'ui/Words4000.kt').read_text()
        self.assertIn('Words4000Book(6, "ششم", Words4000Book6Route, Words4000Book6Color)', shelf)
        self.assertIn('Words4000Book6Route -> tr("۴۰۰۰ واژه · کتاب ششم", "4000 Words · Book 6")', (java / 'ui/StudyHub.kt').read_text())
        self.assertIn('Words4000Book6Route -> EssentialWordsScreen(model, VocabBook.E4000B6)', (java / 'ui/App.kt').read_text())

    def test_504_essential_words_in_english_learn_and_spellpad(self):
        # 504 Essential Words (khodehydro/reednace-contents-doc en/504-words): 42 bundled lessons of 12 words with
        # word cards, sentences, a story, the authored questions (choice/match/typing/order) and per-lesson
        # spelling; all 504 words also join SpellPad for English.
        data = load(ASSETS / 'main/assets/vocab504.json')
        self.assertEqual(2, data['formatVersion'])
        self.assertEqual(42, len(data['lessons']))
        words = [w['lemma'].lower() for l in data['lessons'] for w in l['vocabulary']]
        self.assertEqual(504, len(words))
        self.assertEqual(504, len(set(words)))
        self.assertEqual(['abandon', 'keen', 'jealous'], words[:3])
        self.assertEqual({'B1', 'B2', 'C1'}, {l['level'] for l in data['lessons']})
        for lesson in data['lessons']:
            self.assertEqual(15, len(lesson['questions']), lesson['songId'])
            self.assertEqual(12, len(lesson['lyrics']))
            # Sentences and the story keep their tokens (tap a word for its meaning); core words are marked by lexemeId.
            self.assertTrue(all(line['tokens'] and all(t['translationFa'] for t in line['tokens']) for line in lesson['lyrics']))
            core = {w['lexemeId'] for w in lesson['vocabulary']}
            story = {t.get('lexemeId') for page in lesson['story']['pages'] for line in page for t in line['tokens']}
            self.assertTrue(core <= story, lesson['songId'])
            self.assertTrue(all(q['promptFa'] for q in lesson['questions']))
            for q in lesson['questions']:
                if q['type'] == 'typing':
                    self.assertEqual(1, len(re.findall('_{2,}', q['context'])))
        self.assertTrue(data['noticeFa'])
        java = ASSETS / 'main/java/com/hydro/reedance'
        hub = (java / 'ui/StudyHub.kt').read_text()
        self.assertIn('StudyTile(EssentialWordsRoute, UiIcons.Words, UiIcons.WordsFilled, UiTint.Amber, language = "en")', hub)
        self.assertIn('it.language == null || it.language == targetLanguage', hub)
        self.assertIn('EssentialWordsRoute -> EssentialWordsScreen(model, VocabBook.E504)', (java / 'ui/App.kt').read_text())
        model = (java / 'data/AppModel.kt').read_text()
        self.assertIn('if(targetLanguage == EssentialWordsLanguage) VocabBook.entries.forEach { words += vocabCatalog(it).spellingWords() }', model)
        self.assertIn('assets.open(EssentialWordsAsset)', (java / 'data/EssentialWordsStore.kt').read_text())
        # «لایتنر» (was «مرور»): 504 words can be marked for the Leitner box (one word, or all 12 of a lesson) and are
        # reviewed there and on the widget from the bundled lessons, without an installed pack.
        self.assertIn('"review" -> tr("لایتنر", "Leitner")', hub)
        for token in ['fun toggleEssentialLeitner(songId: String, lexemeId: String)', 'fun addEssentialLessonToLeitner(',
                      'prefs.targetLanguage == EssentialWordsLanguage && isEssentialSongId(it.songId)',
                      'isEssentialSongId(songId) -> vocabLesson(songId)?.source', 'else -> content.installedLesson(songId)']:
            self.assertIn(token, model)
        self.assertIn('suspend fun deleteReview(id: String, song: String)', (java / 'data/Database.kt').read_text())
        review = (java / 'ui/ReviewScreen.kt').read_text()
        self.assertIn('due.filter { it.songId in installed || isManualSongId(it.songId) || isEssentialSongId(it.songId) || isReeViewSongId(it.songId) }', review)
        self.assertIn('EssentialReviewAudio(model, reviewLesson, word)', review)
        self.assertIn('VocabStore.lesson(app, songId)?.source', (java / 'widget/ReviewWidget.kt').read_text())
        for token in ['LeitnerMark(essentialWordKey(lesson.songId, word.s("lexemeId")) in leitner)', 'LessonLeitnerAction(model, lesson, leitner)',
                      'tr("افزودن به لایتنر", "Add to Leitner")']:
            self.assertIn(token, (java / 'ui/EssentialWords.kt').read_text())
        ui = (java / 'ui/EssentialWords.kt').read_text()
        for token in ['LessonPracticeSession(model, lesson.questions', 'WordSetSpelling(words, EssentialWordsLanguage)',
                      'WordLearningContent(word)', 'model.speak(', 'BackHandler(openId != null)']:
            self.assertIn(token, ui)
        # Pronunciation under the word; meanings blurred until tapped; story translation hidden by default; lesson
        # words bold + blue in sentences and the story; tapped words open a sheet; no sentence audio (word audio only).
        # The hidden meanings are a Telegram-like spoiler: drifting dots over the text's lines, revealed in a circle
        # from the tap; the dots' clock only runs while they are visible, and reduced motion keeps them still.
        spoiler = (java / 'ui/SpoilerText.kt').read_text()
        for token in ['@Composable internal fun SpoilerText(', 'if(covered && !reduced) LaunchedEffect(Unit)',
                      'clipPath(Path().apply { addOval(Rect(from, radius)) })', 'canvas.nativeCanvas.drawPoints(',
                      'if(reduced) reveal.snapTo(target)', 'detectTapGestures { tap ->', 'stateDescription = hiddenState']:
            self.assertIn(token, spoiler)
        self.assertNotIn('Modifier.blur', ui)
        for token in ['SpoilerText(text, style, showLabel = tr("نمایش معنی", "Show meaning")',
                      'var translations by rememberSaveable { mutableStateOf(false) }',
                      'val key = base.copy(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)',
                      'opened = lesson.tokenCard(token, line)', 'BlurredMeaning(line.tr("translation", fa)']:
            self.assertIn(token, ui)
        self.assertNotIn('model.speak(line.s("text")', ui)
        # The word's audio button lights up (blue, filled icon) while it plays and goes back when the utterance ends.
        self.assertIn('PronunciationUnderWord(word, speaking == speakKey(word))', ui)
        self.assertIn('if(playing) colors.primary else colors.secondaryContainer', ui)
        self.assertIn('val speaking: StateFlow<String?> = speakingNow.asStateFlow()', model)
        speech = (java / 'media/Speech.kt').read_text()
        self.assertIn('override fun onDone(utteranceId: String?) { end(utteranceId) }', speech)
        self.assertIn('override fun onStop(utteranceId: String?, interrupted: Boolean) { end(utteranceId) }', speech)
        # Swipe between Words / Lines / Story / Quiz / Spell like the song page: one pager for segments and swipes.
        for token in ['HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f), beyondViewportPageCount = beyond',
                      'pageNestedScrollConnection = rememberPagerHandoff(pager)', 'snapshotFlow { pager.settledPage }',
                      'SegmentedControl(parts.map { SegmentOption(partLabel(it), color = partTint(it)) }, pager.targetPage']:
            self.assertIn(token, ui)
        self.assertIn('onGrade = model::recordGym', (java / 'ui/Quiz.kt').read_text())
        self.assertIn('@Composable internal fun WordSetSpelling(words: List<SpellingWord>, language: String)', (java / 'ui/Spelling.kt').read_text())

    def test_pagers_hand_off_smoothly_in_rtl(self):
        # Main tabs and song sections use the RTL-correct hand-off with their inner scrollers (no sticking or
        # reversed movement in Persian) and keep all tabs composed so nothing is built mid-swipe.
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        handoff = (ui / 'PagerHandoff.kt').read_text()
        for token in ['internal fun toScroll(x: Float) = if(rtl) x else -x', 'override suspend fun onPreFling(available: Velocity): Velocity',
                      'internal fun pagerHandoffDelta(fraction: Float, space: Float, scrollDelta: Float): Float',
                      'internal fun pagerHandoffTarget(']:
            self.assertIn(token, handoff)
        app = (ui / 'App.kt').read_text()
        self.assertIn('pageNestedScrollConnection = mainHandoff', app)
        self.assertIn('beyondViewportPageCount = mainBeyond', app)
        self.assertNotIn('snapshotFlow { mainPager.currentPage }', app)  # Explore never jumps while on screen
        self.assertIn('pageNestedScrollConnection = rememberPagerHandoff(sectionPager)', (ui / 'Song.kt').read_text())

    def test_lyric_line_reply_quotes_the_line_in_the_comment(self):
        # List-mode lyrics: the bubble on a line opens the discussion with that line quoted ("> line" + comment).
        java = ASSETS / 'main/java/com/hydro/reedance'
        model = (java / 'comments/Comments.kt').read_text()
        for token in ['internal fun quoteCommentText(quote: String?, body: String): String', '"> $it\\n$body"',
                      'internal fun splitCommentQuote(text: String): QuotedComment', 'internal const val MAX_COMMENT_QUOTE = 200']:
            self.assertIn(token, model)
        line = (java / 'ui/LyricLine.kt').read_text()
        self.assertIn('onReply: (() -> Unit)? = null', line)
        self.assertIn('if(onReply != null && !single) PressIconButton(onReply', line)
        song = (java / 'ui/Song.kt').read_text()
        self.assertIn('onReply = if(commentsOn && !singleLyric && lineId in visibleLyricIndices) ({ replyLine = line.s("text"); section = 1 }) else null', song)
        self.assertIn('lineQuote = replyLine, onLineQuote = { replyLine = it }', song)
        comments = (java / 'ui/Comments.kt').read_text()
        for token in ['val quoted = quoteCommentText(lineQuote, text)', 'repository.post(thread, author, quoted, target)',
                      'splitCommentQuote(comment.text)', 'CommentLineQuote(quote,', 'tr("پاسخ به این خط", "Replying to this line")']:
            self.assertIn(token, comments)

    def test_lyric_lines_share_as_a_story_with_a_rounded_square_card(self):
        # List-mode lyrics: reply and share sit side by side under the line (not beside it); share opens a 9:16 story.
        java = ASSETS / 'main/java/com/hydro/reedance'
        line = (java / 'ui/LyricLine.kt').read_text()
        self.assertIn('onReply: (() -> Unit)? = null, onShare: (() -> Unit)? = null,', line)
        # Slow play and repeat-line (AppModel.practiceLine) sit in the same row, before reply and share.
        self.assertIn('onSlow: (() -> Unit)? = null, onLoop: (() -> Unit)? = null, practice: Int = 0) {', line)
        row = 'if(!single && (onReply != null || onShare != null || onSlow != null || onLoop != null)) Row(Modifier.align(Alignment.End)'
        actions = line.split(row)[1]
        self.assertLess(actions.index('PressIconButton(onSlow'), actions.index('PressIconButton(onLoop'))
        self.assertLess(actions.index('PressIconButton(onLoop'), actions.index('PressIconButton(onReply'))
        self.assertLess(actions.index('PressIconButton(onReply'), actions.index('if(onShare != null) PressIconButton(onShare'))
        # The action row comes after the translation, inside the text column.
        self.assertLess(line.index('if(mode == 1) CompositionLocalProvider'), line.index(row))
        self.assertIn('AppIcon(UiIcons.Share, tr("اشتراک‌گذاری این خط: ${line.s("text")}"', line)
        song = (java / 'ui/Song.kt').read_text()
        self.assertIn('onShare = if(!singleLyric && lineId in visibleLyricIndices) ({ shareLineId = lineId }) else null', song)
        self.assertIn('LyricShareDialog(model, lesson, song, line) { shareLineId = null }', song)
        sharing = (java / 'ui/LyricSharing.kt').read_text()
        poster = sharing.split('internal fun drawLyricPoster(')[1]
        # Story-sized output (9:16) with a rounded square card; the palette recolours background, brand, card and accents.
        self.assertIn('Bitmap.createBitmap(width, width * 16 / 9, Bitmap.Config.ARGB_8888)', poster)
        for token in ['const val Width = 1080f', 'const val Height = 1920f', 'const val Card = 952f', 'const val CardRadius = 64f',
                      'const val Seam = Card / 2f', 'const val Brand = "Reedance"', 'const val Tagline = "آموزش زبان با موسیقی"',
                      'const val Download = "ری‌دنس رو از بازار دانلود کن"']:
            self.assertIn(token, sharing)
        self.assertIn('canvas.drawColor(palette.color)', poster)
        self.assertIn('canvas.drawRoundRect(card, p.CardRadius, p.CardRadius, paint)', poster)
        self.assertIn('val palette = posterPalettes[index]', sharing)
        self.assertIn('posterPalettes.forEachIndexed { i, choice ->', sharing)
        self.assertIn('internal val posterPalettes = listOf(', (java / 'ui/CardSharing.kt').read_text())
        # Header mascot, then the brand name (not upper case) at the top centre outside the card;
        # tagline and the Bazaar capsule (with its icons) beneath the card.
        self.assertNotIn('REEDANCE', sharing)
        self.assertLess(poster.index('R.drawable.reedance_header'), poster.index('centered(p.Brand,'))
        self.assertIn('centered(p.Brand, style(p.BrandSize, accent, brandFace), p.Width / 2f, p.Margin + p.HeaderLogo + 46f)', poster)
        self.assertLess(poster.index('centered(p.Brand,'), poster.index('canvas.drawRoundRect(card,'))
        self.assertIn('tinted(R.drawable.bazaar_icon', poster)
        self.assertIn('tinted(R.drawable.reedance_mark_mono', poster)
        self.assertIn('centered(p.Tagline,', poster)
        # Cover on the card's top half; no app icon inside the card any more.
        self.assertIn('val half = RectF(0f, 0f, p.Card, p.Seam)', poster)
        self.assertIn('val cropHeight = side / 2', poster)
        self.assertNotIn('reedance_logo', sharing)
        self.assertIn('val bodyTop = p.Seam + 24f', poster)
        # Lyric and meaning stay on one line each and shrink to fit.
        self.assertIn('lyricStyle.textSize = singleLineSize(text.lyric, lyricStyle, contentWidth, p.LyricSize)', poster)
        self.assertIn('meaningStyle.textSize = singleLineSize(text.meaning, meaningStyle, contentWidth, p.MeaningSize)', poster)
        self.assertIn('posterTextLayout(text.lyric, lyricStyle, contentWidth.toInt(), 1, PosterTextDirection.SOURCE', poster)
        self.assertIn('posterTextLayout(it, meaningStyle, contentWidth.toInt(), 1, PosterTextDirection.PERSIAN', poster)
        self.assertIn('max * width / measured', sharing)
        self.assertIn('addOval(avatar, Path.Direction.CW)', poster)
        self.assertIn('line.tr("translation", true)', sharing)
        self.assertIn('artistImageUrl(registry, artist)', sharing)
        # Estedad everywhere (Manrope only for Cyrillic glyphs Estedad lacks).
        self.assertIn('withCyrillicFallback(context, R.font.estedad, R.font.manrope)', poster)
        self.assertIn('withCyrillicFallback(context, R.font.estedad_bold, R.font.manrope_bold)', poster)
        self.assertNotIn('Typeface.DEFAULT', poster)
        self.assertIn('shareRenderedImage(context, instagram) { drawLyricPoster(app, 1080, palette, cover, photo, text) }', sharing)
        self.assertIn('internal suspend fun shareRenderedImage(context: Context, instagram: Boolean, render: () -> Bitmap)',
                      (java / 'ui/CardSharing.kt').read_text())
        self.assertIn('internal fun artistKey(name: String)', (java / 'ui/Catalog.kt').read_text())

    def test_song_page_header_menu_and_practice_row(self):
        # Song page: the bookmark before ⋯ (the menu at the far end), every pull-down menu in the iOS look (IosMenu.kt, no
        # Material dropdown left), the removal sheet in the iOS look, and the essentials plus both games in one short row.
        java = ASSETS / 'main/java/com/hydro/reedance'
        for path in java.rglob('*.kt'):
            self.assertNotIn('DropdownMenu', path.read_text(), path.name)
        song = (java / 'ui/Song.kt').read_text()
        self.assertLess(song.index('BookmarkButton(bookmarks.any { it.songId == songId && it.itemType == "song"'),
                        song.index('SongMediaMenu(model, songId, lesson?.takeIf'))
        self.assertIn('SongPracticeTiles(listOf(highlights != null, hasGapGame, hasEchoGame).count { it }) {', song)
        menu = (java / 'ui/IosMenu.kt').read_text()
        for token in ['PopupProperties(focusable = true)', 'rememberTransition(state, label = "ios-menu")', 'transformOrigin = origin',
                      'if(layoutDirection == LayoutDirection.Rtl) anchorBounds.left else anchorBounds.right - width',
                      'IosMenuRow(item, picker, dark) { onDismiss(); item.onClick() }']:
            self.assertIn(token, menu)
        media = (java / 'ui/MediaOffloadUi.kt').read_text()
        for token in ['IosMenuItem(removeLabel, UiIcons.Trash, detail = freeNote, destructive = true) { sheet = true }.takeIf { present.isNotEmpty() }',
                      '.toggleable(on, role = Role.Checkbox)', 'dismissSheet { remove(picked) }', 'tr("انصراف", "Cancel")']:
            self.assertIn(token, media)
        self.assertNotIn('Checkbox(', media)
        tiles = (java / 'ui/SongPracticeTiles.kt').read_text()
        self.assertIn('CompositionLocalProvider(LocalPracticeTileWide provides (count == 1))', tiles)
        for name, entry in [('LyricGapGameSheet.kt', 'RowScope.GapGameEntry('), ('LyricEchoSheet.kt', 'RowScope.EchoGameEntry('),
                            ('SongHighlights.kt', 'RowScope.SongHighlightsEntry(')]:
            self.assertIn(entry, (java / 'ui' / name).read_text())

    def test_smoothness_is_measured_and_hidden_pages_are_capped(self):
        # Lag is measured, not guessed: test builds log each page's frames ([frames], FrameMonitor.kt), and the debuggable
        # build says it is slow. Only the last few pages away from the main tabs stay composed (App.kt).
        java = ASSETS / 'main/java/com/hydro/reedance'
        monitor = (java / 'FrameMonitor.kt').read_text()
        for token in ['if(!BuildConfig.DEMO_BUILD) return', 'addOnFrameMetricsAvailableListener(', 'HandlerThread("reedance-frames")',
                      'FrameMetrics.ANIMATION_DURATION', 'FrameMetrics.FIRST_DRAW_FRAME']:
            self.assertIn(token, monitor)
        activity = (java / 'MainActivity.kt').read_text()
        self.assertIn('FrameMonitor.attach(this)', activity)
        self.assertIn('savedInstanceState == null && FrameMonitor.debuggable(this)', activity)
        app = (java / 'ui/App.kt').read_text()
        for token in ['internal const val MaxHiddenPages = 3', 'com.hydro.reedance.FrameMonitor.page = page',
                      'while(mountedPages.count { it !in mainTabRoutes } > MaxHiddenPages + 1)',
                      'mountedPages.remove(mountedPages.first { it !in mainTabRoutes && it != to })']:
            self.assertIn(token, app)
        self.assertNotIn('if(to in mainPageTypes && to !in mountedPages) mountedPages += to', app)

    def test_notices_are_ios_banners(self):
        # Every app message is an iOS-style banner (ui/NoticeBanner.kt fed by data/Notices.kt): no Material snackbar and
        # no system toast anywhere; the app hosts one banner and every bottom sheet its own (above the sheet's window).
        java = ASSETS / 'main/java/com/hydro/reedance'
        for path in java.rglob('*.kt'):
            text = path.read_text()
            for gone in ['Snackbar', 'Toast.makeText', 'android.widget.Toast']:
                self.assertNotIn(gone, text, path.name)
        banner = (java / 'ui/NoticeBanner.kt').read_text()
        for token in ['@Composable internal fun AppNoticeHost()', '@Composable internal fun SheetNoticeHost()',
                      'return noticeHosts.lastOrNull() == id', 'PopupProperties(focusable = false',
                      'detectVerticalDragGestures(', 'liveRegion = LiveRegionMode.Polite', 'HapticFeedbackConstants.CONFIRM',
                      'HapticFeedbackConstants.REJECT', 'text.substring(0, split).trim() else text.substring(split + 3).trim()']:
            self.assertIn(token, banner)
        self.assertIn('AppNoticeHost()', (java / 'ui/App.kt').read_text())
        self.assertIn('SheetNoticeHost()', (java / 'ui/ReedanceBottomSheet.kt').read_text())
        notices = (java / 'data/Notices.kt').read_text()
        self.assertIn('enum class NoticeKind { INFO, SUCCESS, ERROR, OFFLINE, PREMIUM }', notices)
        model = (java / 'data/AppModel.kt').read_text()
        self.assertIn('fun showNotice(text: String, kind: NoticeKind = NoticeKind.ERROR) = Notices.show(text, kind)', model)
        self.assertNotIn('val message = MutableStateFlow', model)

    def test_package_versions_follow_the_handoff(self):
        # #40: the only version is the one inside the pack; nothing in the app or its catalogs pins one. The host's
        # headers (Last-Modified / ETag / length, RemoteStamps) tell when it serves a new pack: Download when nothing is
        # installed, Update when the host's file changed, up to date (or restore removed media) otherwise. Any higher
        # version installs; the installed version again is «already up to date»; lower is refused (no rollback).
        java = ASSETS / 'main/java/com/hydro/reedance'
        versions = (java / 'install/PackVersions.kt').read_text()
        for token in ['installedVersion == null -> Update.NOT_INSTALLED', 'hostChanged == true -> Update.AVAILABLE',
                      'mediaRemoved -> Update.RESTORE_MEDIA', 'require(version > installed)', 'require(version >= highestSeen)',
                      'enum class Update { NOT_INSTALLED, NONE, UP_TO_DATE, AVAILABLE, RESTORE_MEDIA }']:
            self.assertIn(token, versions)
        for gone in ['CONFLICT', 'UNKNOWN', 'sha256', '[a-f0-9]{64}', 'catalogVersion', 'StaleHost', 'STALE_HOST', 'packageVersion']:
            self.assertNotIn(gone, versions)
        stamps = (java / 'install/RemotePackStamp.kt').read_text()
        for token in ['fun changed(installed: RemoteStamp?, host: RemoteStamp?): Boolean?', 'removePrefix("W/")',
                      'if(installed == null || !installed.known) return true', '"remote_pack_stamps.json"']:
            self.assertIn(token, stamps)
        # No version is pinned anywhere in the app's sources or catalogs.
        for path in list(java.rglob('*.kt')) + list((ASSETS / 'main/assets').glob('*.json')) + list((ASSETS / 'debug/assets').glob('*.json')):
            if path.name in ('lesson.schema.json', 'reeview.schema.json'):
                continue # contract copies (descriptions only)
            text = path.read_text()
            for gone in ['"packageVersion"', 'StaleHostException', 'requireCatalogVersion', 'catalogVersion: Int']:
                self.assertNotIn(gone, text, path.name)
        install = java / 'install'
        for path in install.glob('*.kt'):
            self.assertIsNone(re.search(r'\[0-9a-f\]\{64\}|\[a-f0-9\]\{64\}', path.read_text()), path.name)
        direct = (install / 'DirectSongPack.kt').read_text()
        self.assertIn('require(name.version == null || name.version == packVersion)', direct)
        installer = (install / 'PackInstaller.kt').read_text()
        for token in ['.also { stamps.put(song, stamp) }', 'follow(url, hosts, allowHttp = false, headOnly = true) { stampOf(it) }',
                      'header("Accept-Encoding", "identity")', 'suspend fun songHostChanged(song: String): Boolean?',
                      '?.let { return activeLesson(it) }']:
            self.assertIn(token, installer)
        reeview = (install / 'ReeViewInstaller.kt').read_text()
        for token in ['suspend fun hostChanged(spec: ReeViewPackSpec): Boolean?', 'stamps.remove(reeViewAccessKey(movieId))',
                      'if(current != null && version == current.version) { stamps.put(reeViewAccessKey(spec.movieId), stamp); return@withContext current }']:
            self.assertIn(token, reeview)
        repository = (java / 'data/LocalContentRepository.kt').read_text()
        for token in ['if(com.hydro.reedance.install.DirectSongPack.installable(source)) song.addProperty("remotePackReady", true)',
                      'addProperty("installedVersion", row.activeVersionCode)']:
            self.assertIn(token, repository)
        self.assertNotIn('Sha256', repository)
        ui = java / 'ui'
        update = (ui / 'PackUpdate.kt').read_text()
        self.assertNotIn('isStaleHost', update)
        for token in ['if(state != Update.AVAILABLE) return', 'NewVersionBadge()', 'internal fun songUpdate(song: JsonObject, hostChanged: Boolean?): Update',
                      'PackContent.SONG -> tr("نسخهٔ تازهٔ این آهنگ آماده‌ست"', 'PackContent.FILM -> tr("نسخهٔ تازهٔ این فیلم آماده‌ست"']:
            self.assertIn(token, update)
        # The card names what it updates: a song on the song page, a film on a ReeView film page.
        self.assertIn('PackUpdateCard(PackContent.SONG, update,', (ui / 'Song.kt').read_text())
        self.assertIn('PackUpdateCard(PackContent.FILM, update,', (ui / 'ReeViewCatalog.kt').read_text())
        song = (ui / 'Song.kt').read_text()
        self.assertIn('val update = songUpdate(song, hostChanges[songId])', song)
        self.assertIn('LaunchedEffect(songId, installedVersion) { if(installedVersion != null) model.checkSongHost(songId) }', song)
        self.assertIn('model.installPackage(songId)', song)

    def test_smoothness_large_artwork_off_main_thread_profile_and_fast_variant(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        # 1089x1361 banners, the Premium mascot and hero are decoded once on IO and cached, never by painterResource
        # (which decodes on the main thread each time the pager page or grid item is composed again).
        for name in ['home_banner_community', 'premium_placeholder']:
            for path in ui.glob('*.kt'):
                self.assertNotIn(f'painterResource(R.drawable.{name})', path.read_text(), path)
        self.assertNotIn('painterResource(banner.artwork)', (ui / 'HomePager.kt').read_text())
        self.assertIn('rememberResourceBitmap(banner.artwork)', (ui / 'HomePager.kt').read_text())
        bitmaps = (ui / 'ResourceBitmaps.kt').read_text()
        for token in ['withContext(Dispatchers.IO)', 'inSampleSize = sample', 'Bitmap::prepareToDraw', 'LruCache<Int, ImageBitmap>']:
            self.assertIn(token, bitmaps)
        self.assertIn('loadResourceBitmap(app, com.hydro.reedance.R.drawable.reedance_setup_mascot, PremiumMascotDecodeWidth)', (ui / 'App.kt').read_text())
        # Typography and shapes are built once, not on every theme recomposition.
        self.assertIn('val typography = remember { appTypography(EstedadFamily) }', (ui / 'Theme.kt').read_text())
        # Layout callbacks that run every scroll frame don't write snapshot state (the bar measures nothing itself).
        self.assertNotIn('onGloballyPositioned', (ui / 'FloatingNavigation.kt').read_text())
        # App code ships a Baseline Profile; the non-debuggable fastDemo variant is Studio's default.
        profile = (ASSETS / 'main/baseline-prof.txt').read_text()
        self.assertIn('HSPLcom/hydro/reedance/**->**(**)**', profile.splitlines())
        gradle = (ASSETS.parent / 'build.gradle.kts').read_text()
        fast = gradle[gradle.index('create("fastDemo")'):gradle.index('release {')]
        for token in ['isDefault = true', 'isDebuggable = false']:
            self.assertIn(token, fast)

    def test_studio_fixed_keys_are_embedded_for_every_build_type(self):
        # reedance-desktop docs/ANDROID_PACK_SPEC.md §1: one fixed pack key, in every build.
        self.assertEqual(studio_key_hex('PACK_KEY_HEX'), '54a096a2fab980c58aae27f6b92e2716ea5c55ad8de1644c37fc4717ed0f2000')
        java = ASSETS / 'main/java/com/hydro/reedance'
        keys = (java / 'install/StudioEmbeddedKeys.kt').read_text()
        self.assertIn('const val PACK_KEY_ID = "enc-main"', keys)
        # Studio 1.0.72: no manifest, so no signature and no signing key (the GCM tag authenticates every byte).
        for gone in ['SIGNING', 'signingPublicKey', 'a5ee7bee7a114353']:
            self.assertNotIn(gone, keys)
        self.assertNotIn('ab3c2e1b621c98e4', keys)  # the Studio signing seed never ships; only the public key
        self.assertIn('return StudioEmbeddedKeys.packKey()', (java / 'install/PackDistributionKey.kt').read_text())
        installer = (java / 'install/PackInstaller.kt').read_text()
        self.assertNotIn('publicKeys', installer)
        self.assertIn('val key = PackDistributionKey.load(keyId)', installer)
        self.assertNotIn('studioDebugConfig', installer)
        gradle = (ASSETS.parent / 'build.gradle.kts').read_text()
        for token in ['REEDANCE_ENC_MAIN_KEY', 'PACK_ENC_MAIN_KEY', 'PACK_ENC_TEST_KEY', 'debugTestPackKey']:
            self.assertNotIn(token, gradle)
        for path in java.rglob('*.kt'):
            text = path.read_text()
            for token in ['PACK_ENC_TEST_KEY', 'PACK_ENC_MAIN_KEY', 'studio_embedded_pack.json']:
                self.assertNotIn(token, text, path)
            # The removed debug-only direct test pack (its install path, state and asset) leaves no trace.
            self.assertIsNone(re.search(r'(?i)direct.?test', text), path)
        self.assertFalse((ASSETS / 'debug/assets/studio_embedded_pack.json').exists())
        self.assertEqual([], [p.name for p in ASSETS.rglob('*.json') if re.search(r'(?i)direct.?test', p.name)])

    def test_mixed_persian_english_lines_lay_out_by_their_own_text(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        bidi = (ASSETS / 'main/java/com/hydro/reedance/domain/BidiText.kt').read_text()
        for token in ["const val LRM = '\\u200E'", 'private const val SENTENCE_END = "?!.…"', 'fun anchorLatin(line: String)',
                      "c == '_' ->", 'strongAfter(line, end) == true']:
            self.assertIn(token, bidi)
        text = (ui / 'LearningText.kt').read_text()
        self.assertIn('val line = if(rtl) BidiText.anchorLatin(raw) else raw', text)
        self.assertIn('val paragraphs = remember(text, persian) { bidiParagraphs(text, persian) }', text)
        # "hear ___ calling: I یا me؟" (the user's screenshot): a colon or Persian comma between two English stretches in a
        # Persian line is Persian, kept apart from the English sentence with a right-to-left mark.
        bidi = (ASSETS / 'main/java/com/hydro/reedance/domain/BidiText.kt').read_text(encoding='utf-8')
        self.assertIn("const val RLM = '\\u200F'", bidi)
        self.assertIn('if(strongBefore(line, i) == false && strongAfter(line, i + 1) == false) out.append(RLM)', bidi)
        self.assertNotIn('if(!LocalOwnTextAlignment.current) {\n        Text(text, width', text)
        self.assertIn('Text(if(rtl) BidiText.anchorLatin(text) else text', text)
        self.assertIn('if(LocalOwnTextAlignment.current || learningCellRtl(text))', (ui / 'Components.kt').read_text())
        # The lyric translation is a plain Text: the app-wide Text (DirectionalText.kt) gives it its direction and anchors.
        self.assertIn('Text(line.tr("translation", fa), Modifier.fillMaxWidth(), style = LocalTextStyle.current', (ui / 'LyricLine.kt').read_text())
        for token in ['fun lineRtl(line: CharSequence): Boolean?', 'fun isolate(text: String): String', 'fun display(text: String): String']:
            self.assertIn(token, bidi)
        # Every screen uses the direction-aware Text: no file may import material3.Text past it.
        directional = (ui / 'DirectionalText.kt').read_text()
        for token in ['fun Text(\n    text: String,', 'fun Text(\n    text: AnnotatedString,', 'planDirections(text, layout)',
                      'BidiText.display(text)', 'absoluteAlign(textAlign ?: style.textAlign, layout)', 'text.paragraphStyles.isNotEmpty()']:
            self.assertIn(token, directional)
        for path in ui.glob('*.kt'):
            self.assertNotIn('\nimport androidx.compose.material3.Text\n', path.read_text(), path.name)
        self.assertIn('TextDirectionHeuristics.ANYRTL_LTR', (ASSETS / 'main/java/com/hydro/reedance/widget/WidgetText.kt').read_text())
        self.assertIn('View.TEXT_DIRECTION_ANY_RTL', (ASSETS / 'main/java/com/hydro/reedance/media/PlaybackLyricsOverlay.kt').read_text())
        self.assertIn('if(BidiText.hasRtl(meaning)) " ← " else " → "', (ui / 'Quiz.kt').read_text())

    def test_learning_card_audio_is_the_review_round_speaker(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        audio = (ui / 'ListeningAudio.kt').read_text()
        for token in ['tonal: Boolean = false, failed: Boolean = false, onClick: () -> Unit)',
                      'RoundCardButton(onClick, enabled = enabled, failed = failed, content = icon)', 'Modifier.size(44.dp)',
                      'UiIcons.VolumeFilled', 'last = (last + 1) % clips.size',
                      'compact = compact || tonal, tonal = tonal']:
            self.assertIn(token, audio)
        # The speaker sits at the bottom of the card, facing the share/bookmark actions.
        components = (ui / 'Components.kt').read_text()
        self.assertIn('fun CardFooter(audio: (@Composable () -> Unit)?, actions: @Composable () -> Unit)', components)
        self.assertIn('Box(Modifier.weight(1f)) { actions() }', components)
        self.assertIn('if(audio != null || save != null) CardFooter(audio) { save?.invoke() }', components)
        cards = (ui / 'LearningCards.kt').read_text()
        self.assertIn('CardFooter(source?.let { lesson -> { SongCardAudio(model, lesson, word, "vocabulary", access, onUnlock, tonal = true) } }) { save() }', cards)
        song = (ui / 'Song.kt').read_text()
        line = (ui / 'LineLearningSheet.kt').read_text()
        library = (ui / 'LibraryBookmarkCard.kt').read_text()
        for source in (song, line):
            self.assertIn('LearningNote(note, audio = { SongCardAudio(', source)
        # Song: grammar, words and sentences take the round speaker; a note's «▶ شنیدن در آهنگ» is the labelled button.
        self.assertEqual(song.count('tonal = true'), 3)
        self.assertEqual(song.count('CardFooter({ SongCardAudio('), 2)
        self.assertIn('if(note.strings("lineIds").isNotEmpty()) SongCardAudio(model, data, note, "notes", access, unlock, open)', song)
        # Line sheet: grammar, notes, sentences and words.
        self.assertEqual(line.count('tonal = true'), 4)
        self.assertEqual(line.count('CardFooter({ SongCardAudio('), 3)
        self.assertIn('CardFooter(audio, remove)', library)
        # The Leitner card is white (dark grey in dark mode): its speaker is the tonal round button.
        self.assertIn('SongCardAudio(model, reviewLesson, word, "vocabulary", access, { subscriptionInfo = true }, tonal = true)', (ui / 'ReviewScreen.kt').read_text())

    def test_turkish_is_removed_and_shown_as_coming_soon(self):
        # This version teaches English only: no Turkish songs anywhere, Turkish is «به‌زودی» in the language sheet.
        catalog = load(ASSETS / 'main/assets/catalog_preview.json')
        distribution = load(ASSETS / 'main/assets/pack_distribution_default.json')['songs']
        self.assertEqual({'en'}, {song['language'] for song in catalog})
        self.assertEqual({'en'}, {source['language'] for source in distribution.values()})
        self.assertFalse(list((ASSETS / 'main/res').glob('drawable*/gulum_ii.*')))
        languages = (ASSETS / 'main/java/com/hydro/reedance/domain/TargetLanguages.kt').read_text()
        self.assertIn('"abcçdefgğhıijklmnoöprsştuüvyzqwx", launched = false),', languages)
        self.assertEqual(1, languages.count('launched = true'))
        settings = (ASSETS / 'main/java/com/hydro/reedance/data/Settings.kt').read_text()
        self.assertIn('code?.takeIf { it in LAUNCHED_LANGUAGE_CODES } ?: "en"', settings)
        self.assertIn('require(value in LAUNCHED_LANGUAGE_CODES)', settings)
        header = (ASSETS / 'main/java/com/hydro/reedance/ui/SongLanguageSheet.kt').read_text()
        self.assertIn('val comingSoon = !language.launched', header)
        for path in (ASSETS / 'main/java').rglob('*.kt'):
            self.assertNotIn('gulum', path.read_text().lower(), path.name)

    def test_player_tab_replaces_explore_with_downloaded_and_phone_songs(self):
        # The Player tab sits first in the bar (where Explore was before it became one); Explore itself now follows it,
        # in the slot beside Home that ReeView used to hold (ReeViewVisibility.kt).
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        swipe = (ui / 'MainTabSwipe.kt').read_text()
        self.assertIn(TAB_ROUTES, swipe)
        nav = (ui / 'FloatingNavigation.kt').read_text()
        self.assertIn('Destination(PlayerRoute, tr("پلیر", "Player"), UiIcons.MusicNote, UiIcons.MusicNoteFilled)', nav)
        self.assertIn('else Destination("explore", tr("کشف", "Explore"), UiIcons.Explore, UiIcons.ExploreFilled)', nav)
        app = (ui / 'App.kt').read_text()
        for token in ['PlayerRoute -> MusicPlayerScreen(model, targetLanguage, openSong, openPremium) { navigate("explore") }',
                      '"explore" -> "home"', 'if(to == "explore" && page != "explore") exploreArtistDirect =',
                      '"explore" -> tr("کشف", "Explore")', 'val miniSong = activePlayback.takeIf { started }',
                      'model.requestPlayerFull()', 'navigateAction(PlayerRoute)']:
            self.assertIn(token, app)
        self.assertNotIn('explorePager.requestScrollToPage(segment)', app)
        player = (ui / 'MusicPlayer.kt').read_text()
        # One colour for the whole tab (the user's later call): «گوشی» blue like «ری‌دنس», no purple or orange marks.
        for token in ['private val PlayerTint = UiTint.Blue', 'private val ReedanceTabTint = PlayerTint', 'private val PhoneTabTint = PlayerTint']:
            self.assertIn(token, player)
        for token in ['UiTint.Orange', 'UiTint.Purple', 'UiTint.Pink', 'UiTint.Green']:
            self.assertNotIn(token, player)
        for token in ['internal const val PlayerRoute = "player"', 'PillOption(tr("ری‌دنس", "Reedance")', 'PillOption(tr("گوشی", "Phone")',
                      'ActivityResultContracts.RequestPermission()', 'model.playMusic(list, track)', 'model::musicPrevious', 'model::musicNext',
                      'model::toggleShuffle', 'model::cycleMusicRepeat', 'WaveSeekBar(', 'tr("رفتن به درس این آهنگ"',
                      'Settings.ACTION_APPLICATION_DETAILS_SETTINGS', 'LocalOverlayTopInset.current', 'LocalOverlayBottomInset.current']:
            self.assertIn(token, player)
        library = (ASSETS / 'main/java/com/hydro/reedance/data/MusicLibrary.kt').read_text()
        for token in ['Manifest.permission.READ_MEDIA_AUDIO', 'Manifest.permission.READ_EXTERNAL_STORAGE', 'MediaStore.Audio.Media.IS_MUSIC',
                      'internal const val LocalTrackPrefix = "local:"']:
            self.assertIn(token, library)
        manifest = (ASSETS / 'main/AndroidManifest.xml').read_text()
        self.assertIn('android.permission.READ_MEDIA_AUDIO', manifest)
        self.assertIn('android:name="android.permission.READ_EXTERNAL_STORAGE" android:maxSdkVersion="32"', manifest)
        model = (ASSETS / 'main/java/com/hydro/reedance/data/AppModel.kt').read_text()
        for token in ['fun playMusic(tracks: List<MusicTrack>, start: MusicTrack)', 'player.setMediaItems(', 'val queue = tracks.filterNot { it.locked }',
                      'override fun onMediaItemTransition(', 'musicQueue.value = emptyList()', 'if(isLocalTrackId(id)) return',
                      'internal suspend fun reedanceTracks(targetLanguage: String)']:
            self.assertIn(token, model)
        # A changed song never keeps the old cover (the art is keyed by the song); the neighbours are loaded ahead:
        # the next song by the player's own preload, both warmed in AppModel, their covers decoded in the Player tab.
        for token in ['var art by remember(key) { mutableStateOf(phoneArtCache.get(key)', 'LaunchedEffect(key) {', 'PrefetchNeighbourArt(model)',
                      'model.musicNeighbours.collectAsStateWithLifecycle()']:
            self.assertIn(token, player)
        self.assertNotIn('produceState<ImageBitmap?>(phoneArtCache.get(id), id)', player)
        # The look (like a music app's home): a greeting, «اخیراً گوش دادی» two per row, «تازه‌های ری‌دنس» as big covers with a
        # frosted button, the songs as one card each (the playing one opens up with its progress), a search on long lists,
        # and a cover-coloured full player with «بعدی». The tab has no player card of its own: the app's mini player under
        # the navigation bar opens the full player, since the queue plays from the player and not from a lesson page.
        for token in ['@Composable private fun Greeting(', '@Composable private fun RecentCard(', '@Composable private fun NewSongCard(',
                      '@Composable private fun TrackCard(', '@Composable private fun EqualizerBars(', 'HomeSectionHeader(tr("اخیراً گوش دادی"',
                      'HomeSectionHeader(tr("تازه‌های ری‌دنس"', 'internal fun coverTone(source: android.graphics.Bitmap): Int?',
                      'CatalogSearchField(query, { query = it }', 'val upNext by model.musicUpNext.collectAsStateWithLifecycle()',
                      'Brush.verticalGradient(listOf(wash, wash.copy(alpha = 0f)))', 'val moving = playing && !LocalReducedMotion.current && !LocalBackgroundMotion.current.paused',
                      'if(track != null) play(reedance.orEmpty(), track) else openSong(id)']:
            self.assertIn(token, player)
        # Long names scroll sideways in both mini players; the app's mini player shows a phone song's own album art.
        mini = (ui / 'MiniPlayer.kt').read_text()
        self.assertIn('modifier.basicMarquee(iterations = Int.MAX_VALUE', (ui / 'DirectionalText.kt').read_text())
        for token in ['MarqueeText(song.title, Modifier.weight(1f, fill = false)', 'phoneArtwork(it.id, it.uri, it.artworkUri, SmallArt)']:
            self.assertIn(token, mini)
        self.assertIn('track = musicQueue.firstOrNull { it.id == active.songId }', (ui / 'App.kt').read_text())
        # The app's mini player: a blue tab tucked behind the navigation bar (drawn before it), sliding up from behind it.
        for token in ['private val MiniPlayerTabColor = UiTint.Blue', 'RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)',
                      'CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr)']:
            self.assertIn(token, mini)
        shell_bar = (ui / 'App.kt').read_text().split('val miniSong = activePlayback')[1]
        self.assertIn('Modifier.padding(bottom = MiniPlayerTabLift).clipToBounds()', shell_bar)
        self.assertLess(shell_bar.index('MiniPlayer(active'), shell_bar.index('FloatingNavigation(barPage'))
        # The Player tab shows the same tab (no exception for it any more).
        self.assertIn('val miniSong = activePlayback.takeIf { started }', (ui / 'App.kt').read_text())
        self.assertNotIn('barPage != PlayerRoute', shell_bar)
        self.assertIn('model.requestPlayerFull()', shell_bar)
        self.assertIn('navigateAction(PlayerRoute)', shell_bar)
        self.assertNotIn('openSongAction(active.songId)', shell_bar)
        # No card of its own above the bar (1.0.76 app: one mini player on every tab, the Player tab too).
        for gone in ['MusicBar', 'MusicBarHeight', 'currentOnScreen']:
            self.assertNotIn(gone, player)
        self.assertIn('bottom = bottomInset + 24.dp', player)
        # A tap on the mini player opens this screen's full player once; a song of the queue never opens its lesson page
        # from the bar (App.kt: requestPlayerFull, then the Player tab).
        for token in ['val fullPlayerRequest by model.playerFullRequest.collectAsStateWithLifecycle()',
                      'if(fullPlayerRequest && current != null) { fullPlayer = true; model.clearPlayerFullRequest() }']:
            self.assertIn(token, player)
        for token in ['internal val playerFullRequest = MutableStateFlow(false)',
                      'internal fun requestPlayerFull() { playerFullRequest.value = true }',
                      'internal fun clearPlayerFullRequest() { playerFullRequest.value = false }']:
            self.assertIn(token, model)
        # The full player: a full-screen sheet edge to edge (never part-way into the status bar), the cover's colour from
        # the very top, a handle and «بستن», and the singer's other songs.
        for token in ['ReedanceBottomSheet(onDismissRequest = dismiss, fullScreen = true)', 'val wash = lerp(base, color,',
                      '.verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding()', 'AppIcon(UiIcons.ChevronDown, tr("بستن", "Close")',
                      '@Composable private fun MoreFromArtist(', 'internal fun artistNames(artist: String): Set<String>',
                      'if(next == null) dismissSheet { openSong(pick.id) } else playPick(next)', 'verticalScroll(rememberScrollState())']:
            self.assertIn(token, player)
        sheet = (ui / 'ReedanceBottomSheet.kt').read_text()
        for token in ['shape = if(fullScreen) RectangleShape else BottomSheetDefaults.ExpandedShape', 'contentWindowInsets = insets',
                      '{ WindowInsets(0, 0, 0, 0) }', 'if(fullScreen) Column(Modifier.fillMaxSize()) { content() } else content()']:
            self.assertIn(token, sheet)
        # Newest first: the last downloaded Reedance songs, the last added phone songs.
        self.assertIn('compareByDescending<JsonObject> { downloadedAt[it.s("id")] ?: 0L }', model)
        self.assertIn('"${MediaStore.Audio.Media.DATE_ADDED} DESC, ${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"', library)
        for token in ['val musicRecent = MutableStateFlow<List<MusicTrack>>(emptyList())', 'getSharedPreferences("music_player"', 'JsonParser.parseString(']:
            self.assertIn(token, model)
        for token in ['listOf(p.previousMediaItemIndex, p.nextMediaItemIndex)', 'private suspend fun warmTrack(track: MusicTrack)',
                      'override fun onTimelineChanged(timeline: Timeline, reason: Int) = updateNeighbours()']:
            self.assertIn(token, model)
        service = (ASSETS / 'main/java/com/hydro/reedance/media/PlaybackService.kt').read_text()
        self.assertIn('preloadConfiguration = ExoPlayer.PreloadConfiguration(10_000_000L)', service)
        provenance = json.loads((ASSETS / 'main/assets/uicons-provenance.json').read_text())['icons']
        for name in ['MusicNote', 'Phone', 'PhoneFilled', 'ListMusic', 'Shuffle', 'RepeatOne', 'PreviousFilled', 'NextFilled']:
            self.assertTrue((ASSETS / 'main/res/drawable' / (provenance[name]['drawable'] + '.xml')).exists(), name)

    def test_sub_pages_never_repeat_their_name_as_a_big_title(self):
        # The user's request: with one plain header naming every sub-page, a page opened with its name again
        # («کتابخانهٔ تو», «بازی‌ها», «کشف موسیقی», a book's name) looked cluttered. Each opens with one hint line
        # (PageHint) about what it holds, or straight into its content — never a second big title.
        ui = ROOT / 'android/app/src/main/java/com/hydro/reedance/ui'
        grouped = (ui / 'GroupedUi.kt').read_text()
        self.assertIn('@Composable internal fun PageHint(text: String) {', grouped)
        self.assertIn('style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)', grouped)
        for name in ['Library.kt', 'EssentialWords.kt', 'Words4000.kt', 'Game.kt', 'Spelling.kt', 'Catalog.kt']:
            self.assertIn('PageHint(', (ui / name).read_text(), name)
        for name, gone in [('Library.kt', 'Heading('), ('Library.kt', 'Your little collection'), ('EssentialWords.kt', 'Heading('),
                           ('Words4000.kt', 'Heading('), ('Game.kt', 'PageTitle('),
                           ('Catalog.kt', 'Heading(tr("کشف موسیقی"'), ('Spelling.kt', 'Heading(studySectionTitle(')]:
            self.assertNotIn(gone, (ui / name).read_text(), name)

    def test_library_search_is_a_header_magnifier_not_an_always_on_bar(self):
        # The user's request: the Library's search moved into the app header — a magnifier at the end of the page name
        # that opens the field inside the header itself, so no search bar is on screen until it is tapped. The page and
        # the header share one state (HeaderSearch.kt), and back with the field open closes the search, not the page.
        ui = ROOT / 'android/app/src/main/java/com/hydro/reedance/ui'
        header = (ui / 'HeaderSearch.kt').read_text()
        for token in ['@Stable internal class HeaderSearchState', 'var open by mutableStateOf(false)', 'fun show() { open = true }',
                      'fun close() { open = false; query = "" }', '@Composable internal fun HeaderSearchField(',
                      'focus.requestFocus()', 'onFocusChanged', 'KeyboardActions(onSearch = { keyboard?.hide() })']:
            self.assertIn(token, header)
        app = (ui / 'App.kt').read_text()
        self.assertIn('val librarySearch = remember(settings.targetLanguage) { HeaderSearchState() }', app)
        self.assertIn('if(page == "library") LibraryPageHeader(plainTitle, ::goBack, librarySearch)', app)
        self.assertIn('@Composable private fun LibraryPageHeader(title: String, back: () -> Unit, search: HeaderSearchState)', app)
        # Closed: the page name and the magnifier only. Open: the field takes the header's own row.
        self.assertIn('PressIconButton({ search.show() }', app)
        self.assertIn('AppIcon(UiIcons.Search, tr("جست‌وجو در کتابخانه", "Search the library"))', app)
        self.assertIn('HeaderSearchField(search.query, { search.query = it }', app)
        self.assertIn('PressIconButton({ search.close() }', app)
        self.assertIn('if(page == "library" && librarySearch.open) librarySearch.close()', app)
        self.assertIn('"library" -> LibraryScreen(model, openSong, librarySearch.query, { librarySearch.query = "" })', app)
        # The page itself only takes the typed text and a way to clear it: the header keeps the state (and the page,
        # being public, never names the internal state type).
        library = (ui / 'Library.kt').read_text()
        self.assertIn('@Composable fun LibraryScreen(model: AppModel, song: (String) -> Unit, query: String, onClearQuery: () -> Unit)', library)
        self.assertIn('PressTextButton({ onClearQuery(); sourceFilter = "" })', library)
        self.assertNotIn('HeaderSearchState', library)
        # The page no longer carries a search field of its own.
        self.assertNotIn('CatalogSearchField', library)
        self.assertNotIn('OutlinedTextField', library)

    def test_a_word_can_be_typed_into_the_leitner_box_ten_times_for_free(self):
        # Manual words (no song, no film, no book): a Premium feature with ten free words. The text lives in a small JSON
        # store; each word is an ordinary ReviewCard (`songId = "manual"`), so boxes, deck, schedule and widget are
        # unchanged, and the tenth word after the allowance asks for the subscription instead of adding.
        java = ASSETS / 'main/java/com/hydro/reedance'
        store = (java / 'data/ManualWords.kt').read_text()
        for token in ['const val ManualSongId = "manual"', 'const val FreeManualWords = 10',
                      'fun manualWordsLesson(words: List<ManualWord>, language: String): JsonObject = JsonObject().apply {',
                      'check(temp.renameTo(file)) { "Could not save the manual words" }',
                      'val lexemeId: String get() = "manual:$id"']:
            self.assertIn(token, store)
        model = (java / 'data/AppModel.kt').read_text()
        for token in ['fun addManualWord(word: String, meaning: String, example: String = "") {',
                      'if(!PremiumEntitlement.active.value && manualWords.words.value.size >= FreeManualWords) {',
                      'premiumRequired.tryEmit(Unit)',
                      'isManualSongId(songId) -> manualWordsLesson(manualWords.words.value, settings.value.targetLanguage)',
                      'rows.filter { it.songId in ids || isManualSongId(it.songId) ||']:
            self.assertIn(token, model)
        # The deck's flow stays one chain: a typed-off word must not cut `combine { … }` from its `stateIn`
        # (that leaves `reviews` a cold Flow, and `collectAsStateWithLifecycle` then asks for an initialValue).
        self.assertIn('            isReeViewSongId(it.songId) && reeViewLanguage(it.songId) == prefs.targetLanguage }\n'
                      '    }\n        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())', model)
        # The plus sits in the Leitner header (a slot the section header keeps free for other pages); the sheet holds
        # the form, the count left and the learner's own list with its removals.
        self.assertNotIn('action = {', (java / 'ui/StudySectionStyle.kt').read_text())
        screen = (java / 'ui/ReviewScreen.kt').read_text()
        for token in ['FloatingActionButton({ addSheet = true },',
                      'Modifier.align(if(rtl) Alignment.BottomStart else Alignment.BottomEnd)',
                      '.padding(horizontal = 24.dp)', '.padding(bottom = LocalOverlayBottomInset.current + 24.dp)',
                      '.size(64.dp),',
                      'shape = CircleShape, containerColor = ReviewBlue, contentColor = Color.White',
                      'AppIcon(UiIcons.Plus, tr("افزودن واژه", "Add a word"), Modifier.size(30.dp))',
                      'if(pageActive && addSheet) ManualWordsSheet(model) { addSheet = false }',
                      'due.filter { it.songId in installed || isManualSongId(it.songId)']:
            self.assertIn(token, screen)
        sheet = (java / 'ui/ManualWords.kt').read_text()
        for token in ['fun ManualWordsSheet(model: AppModel, onDismiss: () -> Unit)',
                      'if(left > 0) tr(', 'model.addManualWord(word, meaning, example)',
                      'model.removeManualWord(entry.id)']:
            self.assertIn(token, sheet)
        self.assertIn('val Plus = R.drawable.uicon_plus', (java / 'ui/Icons.kt').read_text())
        self.assertTrue((ASSETS / 'main/res/drawable/uicon_plus.xml').exists())
        # The home-screen widget reviews a typed word too (same deck, one synthetic lesson).
        widget = (java / 'widget/ReviewWidget.kt').read_text()
        self.assertIn('manual -> manualWordsLesson(ManualWordsStore.get(app).words.value, settings.targetLanguage)', widget)

    def test_the_library_mark_and_the_leitner_box_are_two_marks(self):
        # A bookmark saves a card to the library; the box — its own button, a package icon — puts a word into the Leitner
        # boxes. Marking no longer fills the box by itself, every mark says so at the top of the screen, and that notice
        # is one language (the banner shows one side of a bilingual «فارسی / English» text).
        java = ASSETS / 'main/java/com/hydro/reedance'
        model = (java / 'data/AppModel.kt').read_text()
        library = model.split('private suspend fun toggleBookmarkNow')[1].split('\n    private ')[0]
        self.assertNotIn('addReviewWord', library, 'a library bookmark must not fill the Leitner boxes')
        self.assertIn('fun toggleLeitner(songId: String, lexemeId: String) {', model)
        self.assertIn('if(dao.review(lexemeId, songId) != null) { dao.deleteReview(lexemeId, songId); false }', model)
        for token in ['به کتابخانه اضافه شد / Saved to your library', 'از کتابخانه برداشته شد / Removed from your library',
                      'به لایتنر اضافه شد / Added to Leitner', 'از لایتنر برداشته شد / Leitner card removed']:
            self.assertIn(token, model)
        icons = (java / 'ui/Icons.kt').read_text()
        for token in ['val Box = R.drawable.uicon_box', 'val BoxFilled = R.drawable.uicon_box_filled']:
            self.assertIn(token, icons)
        for name in ['uicon_box', 'uicon_box_filled']:
            self.assertTrue((ASSETS / ('main/res/drawable/' + name + '.xml')).exists(), name)
        motion = (java / 'ui/BookmarkMotion.kt').read_text()
        self.assertIn('fun LeitnerButton(saved: Boolean, onClick: () -> Unit) {', motion)
        self.assertIn('AppIcon(if(inBox) UiIcons.BoxFilled else UiIcons.Box', motion)
        # The box sits on word cards only: the song page's word cards, the library's saved words and a film's words.
        self.assertIn('if(type == "vocabulary" && songId.isNotEmpty()) LeitnerButton(', (java / 'ui/Song.kt').read_text())
        self.assertIn('if(mark.itemType == "vocabulary") LeitnerButton(', (java / 'ui/LibraryBookmarkCard.kt').read_text())
        self.assertIn('if(type == "vocabulary") LeitnerButton(', (java / 'ui/ReeViewCard.kt').read_text())
        # One language in the banner: a bilingual notice is split at « / » (ui/NoticeBanner.kt).
        self.assertIn('val split = text.indexOf(" / ")', (java / 'ui/NoticeBanner.kt').read_text())

    def test_a_library_card_has_one_footer_row(self):
        # The mark and Leitner buttons showed up in two rows: CardFooter already draws the card's action row, so
        # the extra remove() right below it doubled the footer of every library card.
        card = (ASSETS / 'main/java/com/hydro/reedance/ui/LibraryBookmarkCard.kt').read_text()
        self.assertIn('CardFooter(audio, remove)\n    }\n}', card)
        self.assertNotIn('CardFooter(audio, remove)\n        remove()', card)
        self.assertEqual(1, card.count('CardFooter(audio, remove)'))

    def test_voices_are_optional_and_their_tab_only_appears_with_the_take(self):
        # Studio 1.0.78 (docs/interop/ANDROID_VOICES_FA.md): voices are an optional part of a pack. One flag decides the
        # tab — the `voices` block *with* its take — installation refuses each half-written side by name, and a pack
        # without voices shows no empty tab, no placeholder player and no «ویسی موجود نیست» line anywhere.
        java = ASSETS / 'main/java/com/hydro/reedance'
        self.assertTrue((ROOT / 'docs/interop/ANDROID_VOICES_FA.md').exists())
        voices = (java / 'domain/SongVoices.kt').read_text()
        for token in ['fun hasVoice(lesson: JsonObject): Boolean = lesson.obj("voices").obj("audio").s("path").isNotBlank()',
                      'if(!hasVoice(lesson)) return null']:
            self.assertIn(token, voices)
        song = (java / 'ui/Song.kt').read_text()
        for token in ['val voicesTab = if(voices != null && lesson != null) key(songId) {',
                      'if(tab == VOICES_TAB && lesson?.s("songId") == songId && voices == null) setTab(0)']:
            self.assertIn(token, song)
        self.assertIn('if(voices) VOICES_TAB else null', (java / 'ui/LessonTabs.kt').read_text())
        # Installation: a block without its take, and a take without its block, are refused with the contract's words.
        self.assertIn('بلوک ویس بدون صوت', (java / 'install/VoiceValidation.kt').read_text())
        media = (java / 'install/PackMedia.kt').read_text()
        for token in ['val voiceFiles = setOf("voice.mp3", "voice.m4a", "voice.wav")',
                      'fun voiceWithoutBlock(files: Collection<String>, voices: Boolean): Boolean']:
            self.assertIn(token, media)
        installer = (java / 'install/PackInstaller.kt').read_text()
        self.assertIn('PackMedia.voiceWithoutBlock(', installer)
        self.assertIn('فایل صوت بدون بلوک ویس / A voice file without a voices block', installer)
        # Nothing in the UI ever says a song «has no voices»: the screen is built only with the data.
        for path in (java / 'ui').glob('*.kt'):
            self.assertNotIn('ویسی موجود نیست', path.read_text(), path.name)

    def test_one_plain_header_on_every_sub_page_and_pages_run_behind_it(self):
        ui = ROOT / 'android/app/src/main/java/com/hydro/reedance/ui'
        header = (ui / 'PageHeader.kt').read_text()
        # The floating-card header experiment is gone: the header is the plain one (back at the start, name centred),
        # the same on every sub-page (the user's request). What stays here is where the header sits over a page.
        self.assertNotIn('FloatingHeader', header)
        for token in ['val LocalOverlayTopInset = staticCompositionLocalOf { 0.dp }', 'internal val behindHeaderRoutes = setOf(EqualizerRoute, FloatingLyricsRoute, StorageRoute)',
                      'windowInsetsTopHeight(WindowInsets.statusBars)', 'import androidx.compose.foundation.layout.statusBars']:
            self.assertIn(token, header)
        self.assertFalse((ui / 'FloatingHeader.kt').exists())
        app = (ui / 'App.kt').read_text()
        # One header path only: the flat bar with PlainPageHeader, then the Scaffold's page body.
        self.assertEqual(1, app.count('PlainPageHeader(plainTitle, ::goBack)'))
        self.assertNotIn('FloatingHeaderBar(', app)
        self.assertNotIn('FloatingHeaderTest', app)
        self.assertIn('if(plainTitle != null) Surface(color = headerBackground, contentColor = MaterialTheme.colorScheme.onSurface) {', app)
        # Sub-pages behind the header drop the outer top padding and start their scroll content at the header's height
        # instead; the main tabs have no header (their top padding is the status bar only).
        self.assertIn('val behind = mountedPage in behindHeaderRoutes', app)
        self.assertEqual(app.count('CompositionLocalProvider(LocalOverlayTopInset provides if(behind) topPadding else 0.dp)'), 1)
        grouped = (ui / 'GroupedUi.kt').read_text()
        self.assertIn('top = top + LocalOverlayTopInset.current', grouped)
        catalog = (ui / 'Catalog.kt').read_text()
        self.assertIn('top = 20.dp + headerInset', catalog)

    def test_leitner_and_gym_wear_the_app_grouped_look(self):
        # Leitner and Gym follow the app's current look: the app header (back + «لایتنر»/«باشگاه») instead of their own
        # big gradient title, the plain background without a colour wash, flat cards without shadows, and the Learn
        # tiles' colours (UiTint.Blue / UiTint.Green) on a status card with a badge and progress ring.
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        style = (ui / 'StudySectionStyle.kt').read_text()
        for token in ['internal class StudyPalette(val dark: Boolean, val tile: Color)', 'MaterialTheme.colorScheme.background.luminance() < .5f',
                      'val card = if(dark) Color(0xFF1C1C1C) else Color.White', 'val bar = card', 'val ask = if(dark) lerp(tile, Color.White, .15f) else tile',
                      'Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), content = content)',
                      'progressDescription: String, icon: Int, onBack: (() -> Unit)?)', 'if(onBack != null) Row(', 'IconBadge(icon, palette.tile, size = 40.dp)',
                      'Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = palette.card', '@Composable internal fun StudyCounterBar(',
                      'internal val GymGreen = UiTint.Green', 'internal fun Modifier.tuckedUnder(tuck: Dp): Modifier', '@Composable internal fun StudyTuckedSheet(']:
            self.assertIn(token, style)
        for gone in ['glowStart', 'washPartner', 'StudyBackdrop', 'displayMedium', 'Brush.verticalGradient(palette.title)']:
            self.assertNotIn(gone, style)
        sources = {name: (ui / name).read_text() for name in ['StudySectionStyle.kt', 'ReviewScreen.kt', 'Quiz.kt', 'ReviewAnswerButtons.kt']}
        for name, text in sources.items():
            self.assertNotIn('shadowElevation = if(palette.dark)', text, name)
        self.assertNotIn('.shadow(', sources['ReviewAnswerButtons.kt'])
        review = sources['ReviewScreen.kt']
        for token in ['studyPalette(UiTint.Blue)', 'StudyPage(palette) {', 'StudySectionHeader(palette, tr("لایتنر", "Leitner")', 'UiIcons.ReviewFilled, null)',
                      'Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())', '.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 108.dp + LocalOverlayBottomInset.current),',
                      'LeitnerCardStack(palette, word, reveal, { reveal = !reveal })', 'tr("کاربرد واژه", "Word in use")', 'val highlight = palette.accent',
                      'LeitnerDeckBar(palette, card.stage, reviewedThisSession, dueWords)', 'LeitnerAskBar(palette) { reveal = true; details = true }',
                      'tr("ببین", "Ask")', 'RelatedWordSections(word, openRelated)']:
            self.assertIn(token, review)
        self.assertNotIn('statusBarsPadding', review)
        quiz = sources['Quiz.kt']
        # The song quiz keeps its own back row (it has no app header) in the same flat look.
        for token in ['val palette = look?.let { studyPalette(it.tile) }', 'PracticeHeading(palette, look, index.toFloat() / questionCount.coerceAtLeast(1), onBack)',
                      'PracticeLook(GymGreen, tr("باشگاه", "Gym")', 'UiIcons.DumbbellFilled, appHeader = true)', 'PracticeLook(GymGreen, tr("آزمون", "Quiz")',
                      'look.icon, onBack.takeUnless { look.appHeader })', 'val edges = if(look != null && !look.appHeader) Modifier.statusBarsPadding().navigationBarsPadding() else Modifier',
                      'PracticeSession(model, prepared.questions, prepared.skipped, look = look, onBack = done,', 'Panel(cardModifier, tone = cardTone)',
                      'val cardModifier: Modifier = Modifier', 'StudyCounterBar(palette, JalaliText.digits(', 'GymQuestionStack(palette, skill, q.questionText("prompt", wording),',
                      'if(hasContext) StudyTuckedSheet(palette, contextLabel, tuck, content = context)',
                      'GymRoundSummary(palette, title, correctCount, questionCount)', 'PracticeSession(model, current, 0, look = look, onBack = onBack']:
            self.assertIn(token, quiz)
        buttons = sources['ReviewAnswerButtons.kt']
        for token in ['val palette = leitnerColors()', 'if(know) palette.know else palette.repeat', 'RoundedCornerShape(18.dp)']:
            self.assertIn(token, buttons)
        app = (ui / 'App.kt').read_text()
        self.assertIn('if(!onMainTab && !artistDetail && !songPage && !reeViewPage && !ownStudyHeader) {', app)
        self.assertIn('val ownStudyHeader = page in studyStyledRoutes || page == "quiz"', app)
        self.assertIn('"review" -> ReviewScreen(model, onBack = closeStudySection)', app)
        self.assertIn('"gym" -> GymScreen(model, onBack = closeStudySection)', app)
        hub = (ui / 'StudyHub.kt').read_text()
        self.assertIn('internal val studyStyledRoutes = emptySet<String>()', hub)
        self.assertIn('StudyTile("gym", UiIcons.Dumbbell, UiIcons.DumbbellFilled, UiTint.Green)', hub)
        self.assertIn('StudyTile("review", UiIcons.Review, UiIcons.ReviewFilled, UiTint.Blue)', hub)
        self.assertIn('val idle = leitnerChip()', (ui / 'EssentialWords.kt').read_text())

    def test_gym_has_no_language_switch_and_match_has_no_audio(self):
        # The user's calls: no Persian/English switch on Gym questions; a word–meaning match has no play button.
        quiz = (ASSETS / 'main/java/com/hydro/reedance/ui/Quiz.kt').read_text(encoding='utf-8')
        self.assertIn('GymQuestionStack(palette, skill, q.questionText("prompt", wording), skillPersian = skillPersian, promptPersian = promptPersian,', quiz)
        self.assertNotIn('QuestionLanguageSwitch', quiz)
        self.assertIn('private fun JsonObject.hasNoQuestionAudio(): Boolean = s("type") == "match"', quiz)
        self.assertEqual(quiz.count('!q.hasNoQuestionAudio()'), 3)

    def test_song_equalizer_is_songs_only_with_bands_and_knobs(self):
        # Settings → Equalizer, right under text size: ten vertical bands, bass and depth knobs, no presets, icons only;
        # only PlaybackService's (song) player gets the processor.
        java = ASSETS / 'main/java/com/hydro/reedance'
        service = (java / 'media/PlaybackService.kt').read_text(encoding='utf-8')
        self.assertIn('.setAudioProcessors(arrayOf<AudioProcessor>(SongEqualizerProcessor()))', service)
        self.assertIn('ExoPlayer.Builder(this, renderers)', service)
        for other in java.rglob('*.kt'):
            if other.name not in ('PlaybackService.kt', 'SongEqualizer.kt'):
                self.assertNotIn('SongEqualizerProcessor', other.read_text(encoding='utf-8'), other.name)
        dsp = (java / 'media/EqualizerDsp.kt').read_text(encoding='utf-8')
        self.assertIn('intArrayOf(31, 62, 125, 250, 500, 1_000, 2_000, 4_000, 8_000, 16_000)', dsp)
        self.assertNotIn('Preset', dsp)
        profile = (java / 'ui/Profile.kt').read_text(encoding='utf-8')
        size = profile.index('tr("اندازهٔ نوشته", "Text size")')
        eq = profile.index('tr("اکولایزر", "Equalizer")')
        self.assertLess(size, eq)
        self.assertEqual(profile[size:eq].count('SettingsAction('), 1)
        screen = (java / 'ui/EqualizerScreen.kt').read_text(encoding='utf-8')
        for token in ['EqualizerBar(', 'EqualizerKnob(tr("بیس", "Bass")', 'EqualizerKnob(tr("عمق", "Depth")', 'UiIcons.RotateLeft', 'detectVerticalDragGestures', 'atan2(']:
            self.assertIn(token, screen)
        self.assertNotIn('Preset', screen)
        self.assertNotIn('پیش‌تنظیم', screen)
        self.assertIsNone(re.search('[\U0001F300-\U0001FAFF\u2600-\u27BF]', screen))
        provenance = json.loads((ASSETS / 'main/assets/uicons-provenance.json').read_text(encoding='utf-8'))
        drawables = json.dumps(provenance)
        for name in ['uicon_equalizer', 'uicon_equalizer_filled', 'uicon_speaker_filled', 'uicon_waveform_filled', 'uicon_rotate_left']:
            self.assertTrue((ASSETS / f'main/res/drawable/{name}.xml').exists(), name)
            self.assertIn(name, drawables)

    def test_premium_songs_and_films_have_no_free_part(self):
        # The user's rule: Premium songs and films are Premium as a whole; downloading them needs a subscription.
        java = ASSETS / 'main/java/com/hydro/reedance'
        model = (java / 'data/AppModel.kt').read_text(encoding='utf-8')
        for token in ['fun songLocked(songId: String, lessonData: JsonObject? = null): Boolean =',
                      'fun installPackage(id: String) { if(songLocked(id)) premiumRequired.tryEmit(Unit) else',
                      'fun installBundledPackage(id: String) { if(songLocked(id)) premiumRequired.tryEmit(Unit) else',
                      'if(songLocked(data.s("songId"), data)) { premiumRequired.tryEmit(Unit); return@withLock null }',
                      'else if(songLocked(current.mediaId)) premiumRequired.tryEmit(Unit)',
                      'if(isPlaying && current != null && songLocked(current)) { p.pause(); premiumRequired.tryEmit(Unit); return }',
                      'if(!subscribed && current != null && contentPremium(current)) {',
                      'if(row.songId in paid && !subscribed) continue', 'if (!subscribed && isPaidSong(row.songId, source)) continue']:
            self.assertIn(token, model)
        app = (java / 'ui/App.kt').read_text(encoding='utf-8')
        self.assertIn('navigate(if(id in installedIds && !model.songLocked(id)) "song-playback" else "song-download")', app)
        self.assertIn('if(page in setOf("song-playback", "quiz") && songId.isNotBlank() && model.songLocked(songId))', app)
        store = (java / 'ui/SongDownloadScreen.kt').read_text(encoding='utf-8')
        self.assertNotIn('پیش‌نمایش رایگان', store)
        self.assertNotIn('دریافتش رایگانه', store)
        # PREMIUM_ACCESS_ANDROID_FA.md §9.1: a locked Premium pack opens nothing, in every section (films included).
        access = (java / 'domain/ContentAccess.kt').read_text(encoding='utf-8')
        self.assertIn('fun limit(section: String): Int = if(locked) 0 else Int.MAX_VALUE', access)
        for token in ['"vocabulary" -> 5', '"lyrics" -> 3', '"voices" -> 1']:
            self.assertNotIn(token, access)
        # The tier of an installed pack comes from the pack (ContentAccessStore), never lesson.s("access") (an object).
        for name in ['ui/Quiz.kt', 'ui/ReviewScreen.kt', 'ui/LibraryBookmarkCard.kt', 'data/AppModel.kt']:
            source = (java / name).read_text(encoding='utf-8')
            for token in ['source.s("access")', 'lesson?.s("access")', 'Lesson?.s("access")', 'lessonData?.s("access")', '?.s("access") == "paid" ||']:
                self.assertNotIn(token, source, name)
        installer = (java / 'install/PackInstaller.kt').read_text(encoding='utf-8')
        for token in ['val tier = PackAccessReader.read(lesson)', 'catalogAccessProblem(tier, catalogAccess)',
                      'ContentAccessStore.get(context).put(song, tier, version.toLong())']:
            self.assertIn(token, installer)
        reeview = (java / 'install/ReeViewInstaller.kt').read_text(encoding='utf-8')
        for token in ['val tier = PackAccessReader.read(result.film)', 'catalogAccessProblem(tier, spec.catalogAccess)',
                      'ContentAccessStore.get(app).put(reeViewAccessKey(spec.movieId), tier, version.toLong())',
                      'ContentAccessStore.get(app).remove(reeViewAccessKey(movieId))']:
            self.assertIn(token, reeview)
        films = (java / 'ui/ReeViewCatalog.kt').read_text(encoding='utf-8')
        self.assertNotIn('صحنهٔ اول بازه', films)
        # The installed film's own recorded tier (A-5) decides its Start button and its Premium note, never the catalog.
        self.assertIn('installed != null && cards.isNotEmpty() && model.reeViewPremium(film) && !subscribed ->', films)
        self.assertIn('if(model.reeViewPremium(film) && !subscribed) item(key = "premium") {', films)
        faq = (java / 'ui/SettingsFaq.kt').read_text(encoding='utf-8')
        self.assertNotIn('صحنهٔ اول بازه', faq)
        self.assertNotIn('حالت پیش‌نمایش', faq)

    def test_floating_lyrics_has_its_own_page_under_the_equalizer(self):
        # The user's call: floating lyrics sits under the equalizer in «تنظیمات برنامه», opens a page of its own like the
        # equalizer, and the «پخش» section is gone.
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        profile = (ui / 'Profile.kt').read_text(encoding='utf-8')
        self.assertNotIn('tr("پخش", "Playback")', profile)
        self.assertNotIn('LyricsOverlayControls', profile)
        self.assertFalse((ui / 'LyricsOverlayControls.kt').exists())
        eq = profile.index('tr("اکولایزر", "Equalizer")')
        lyrics = profile.index('tr("متن شناور آهنگ", "Floating lyrics"), floatingLyricsSummary(model)')
        self.assertLess(eq, lyrics)
        self.assertLess(lyrics, profile.index('SettingsSection(tr("اعضای ری‌دنس"'))
        app = (ui / 'App.kt').read_text(encoding='utf-8')
        # Back from Settings goes where it was opened from, never to one of its own pages (whose back is Settings).
        self.assertIn('val settingsPages = remember { setOf(EqualizerRoute, FloatingLyricsRoute, StorageRoute) }', app)
        self.assertIn('if(to == "profile" && page != to && page !in settingsPages) profileReturnPage = page', app)
        for token in ['EqualizerRoute, FloatingLyricsRoute, StorageRoute -> "profile"', 'FloatingLyricsRoute -> FloatingLyricsScreen(model, openPremium)',
                      'FloatingLyricsRoute -> tr("متن شناور آهنگ", "Floating lyrics")']:
            self.assertIn(token, app)
        page = (ui / 'FloatingLyricsScreen.kt').read_text(encoding='utf-8')
        for token in ['Settings.ACTION_MANAGE_OVERLAY_PERMISSION', 'LifecycleEventEffect(Lifecycle.Event.ON_RESUME)', 'model.lyricsOverlayMode(index)',
                      'backgroundPlaybackAllowed(subscribed)', 'onClick = premium']:
            self.assertIn(token, page)

    def test_settings_end_with_an_accordion_faq(self):
        # The user's call: an FAQ at the bottom of Settings answering what a learner can ask, as an accordion.
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        profile = (ui / 'Profile.kt').read_text(encoding='utf-8')
        body = profile[profile.index('@Composable fun ProfileScreen('):profile.index('    if(picker.isNotEmpty())')]
        self.assertEqual(body.count('SettingsFaqSection()'), 1)
        self.assertGreater(body.index('SettingsFaqSection()'), body.index('DeveloperCredit()'))  # the last section
        faq = (ui / 'SettingsFaq.kt').read_text(encoding='utf-8')
        topics = re.findall(r'FaqTopic\("([a-z]+)"', faq)
        self.assertEqual(topics, ['account', 'songs', 'learn', 'reeview', 'premium', 'settings', 'help'])
        self.assertGreaterEqual(faq.count('        Faq("'), 40)
        for token in ['AnimatedVisibility(visible', 'openTopic = if(expanded) "" else topic.key', 'openQuestion = if(open) -1 else itemIndex',
                      'UiIcons.ChevronDown', 'rotate(turn)', 'stateDescription = state']:
            self.assertIn(token, faq)
        self.assertIsNone(re.search('[\U0001F300-\U0001FAFF\u2600-\u27BF]', faq))

    def test_review_answer_buttons_share_shape_and_equal_row_geometry(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        source = (ui / 'ReviewAnswerButtons.kt').read_text()
        self.assertIn('GradeOption(ReviewGrade.DontKnow, UiIcons.Repeat, null, "بلد نیستم", "Don\'t know")', source)
        self.assertIn('GradeOption(ReviewGrade.Know, null, "👍", "بلدم", "I know it")', source)
        self.assertIn('EmojiGradeButton(option, enabled, option.grade == selected, intervals[option.grade], Modifier.weight(1f))', source)
        # The adaptive schedule's finer answers (domain/Leitner.kt), each with the interval it gives.
        self.assertIn('GradeOption(ReviewGrade.Hard, null, "😅", "سخت بود", "Hard")', source)
        self.assertIn('GradeOption(ReviewGrade.Easy, null, "⚡", "خیلی راحت", "Easy")', source)
        self.assertIn('FineGradeButton(option, enabled, option.grade == selected, intervals[option.grade], Modifier.weight(1f))', source)
        self.assertIn('ReviewAnswerButtons(enabled = reveal && chosen == null, selected = chosen, intervals = intervals)', (ui / 'ReviewScreen.kt').read_text())

    def test_reveal_controls_use_official_eye_icons_and_dynamic_labels(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        source = (ui / 'RevealButton.kt').read_text()
        self.assertIn('if(revealed) UiIcons.EyeClosed else UiIcons.Eye', source)
        self.assertIn('Hide answer', source)
        self.assertIn('Hide meaning', source)
        self.assertIn('stateDescription = state', source)
        self.assertIn('RevealButton(answer, { answer = !answer })', (ui / 'Components.kt').read_text())
        review = (ui / 'ReviewScreen.kt').read_text()
        self.assertEqual(1, review.count('ReviewFlashcard(palette, word, revealed, onToggle, audio)'))
        self.assertIn('LeitnerCardStack(palette, word, reveal, { reveal = !reveal })', review)
        icons = load(ASSETS / 'main/assets/uicons-provenance.json')['icons']
        self.assertEqual('eye', icons['Eye']['glyph'])
        self.assertEqual('eye-crossed', icons['EyeClosed']['glyph'])

    def test_table_cells_center_text_without_changing_bidi_direction(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        cell = (ui / 'LearningText.kt').read_text().split('@Composable internal fun LearningCell')[1].split('/** The answer')[0]
        # Centred in a table; a cell that aligns by its own direction (LocalOwnTextAlignment) keeps Right/Left.
        self.assertIn('textAlign = if(!directional) TextAlign.Center else if(rtl) TextAlign.Right else TextAlign.Left', cell)
        self.assertIn('if(rtl) TextDirection.Rtl else TextDirection.Ltr', cell)
        table = (ui / 'Components.kt').read_text().split('@Composable fun LearningTable')[1].split('@Composable fun LearningNote')[0]
        self.assertIn('LearningCell(columns[index].cell(fa)', table)
        self.assertIn('LearningCell(cell?.cell(fa).orEmpty()', table)

    def test_profile_has_no_placeholder_offline_storage_block(self):
        # It only showed the open lesson's title and promised a song removal that the app doesn't offer.
        profile = (ASSETS / 'main/java/com/hydro/reedance/ui/Profile.kt').read_text()
        for text in ['Offline storage', 'فضای آفلاین', 'No package installed.', 'model.lesson']:
            self.assertNotIn(text, profile)

    def test_library_tabs_filter_sort_and_remove_bookmarks_idempotently(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        library = (ui / 'Library.kt').read_text().split('@Composable fun LibraryScreen')[1]
        self.assertIn('listOf("song", "vocabulary", "grammar", "notes", "sentences", "voice")', library)
        self.assertIn('prepareLibraryRows(bookmarks, types[page], requestKey, catalogById', library)
        self.assertIn('rememberSaveable(settings.targetLanguage)', library)
        self.assertIn('LazyColumn(', library)
        self.assertNotIn('installedSongs', library)
        self.assertIn('contentType = { it.itemType }', library)
        card = (ui / 'LibraryBookmarkCard.kt').read_text()
        self.assertIn('rows.filter { matchesLibraryTab(it, type) }.sortedByDescending { it.createdAt }', card)
        self.assertIn('ItemBookmarkButton(true) { model.removeBookmark(mark) }', card)
        model = (ASSETS / 'main/java/com/hydro/reedance/data/AppModel.kt').read_text().split('fun removeBookmark(')[1].split('private fun learningMutation')[0]
        self.assertIn('dao.deleteBookmark(it)', model)
        self.assertNotIn('saveBookmark', model)

    def test_large_library_uses_bounded_index_cache_and_rolling_prefetch(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        card = (ui / 'LibraryBookmarkCard.kt').read_text()
        self.assertIn('model.cachedLibraryItem(mark)', card)
        self.assertNotIn('lesson?.a(mark.itemType)?.find', card)
        self.assertIn('AppIcon(UiIcons.PlayFilled, tr("باز کردن آهنگ", "Open song")', card)
        self.assertIn('if(mark.itemType != "song" && mark.itemType != "voice") Text(source', card)
        self.assertIn('load: suspend (Bookmark) -> LibraryItemContent?): List<Bookmark> = withContext(Dispatchers.Default) {',
                      (ui / 'LibrarySearch.kt').read_text())
        library = (ui / 'Library.kt').read_text()
        for token in ['entries.subList(from, until)', '.distinctBy { it.songId }.take(4)', 'collectLatest', 'catalogById[mark.songId]']:
            self.assertIn(token, library)
        loader = (ASSETS / 'main/java/com/hydro/reedance/data/LibraryContentLoader.kt').read_text()
        for token in ['size > 4', 'lock.withLock', 'cached?.revision == revision', 'val revision = "${row.activeVersionCode}:${row.activePath}"', 'withContext(Dispatchers.Default)', 'items[mark.itemType to mark.itemId]']:
            self.assertIn(token, loader)

    def test_library_header_and_tabs_collapse_on_user_scroll_without_consuming_it(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        library = (ui / 'Library.kt').read_text().split('@Composable fun LibraryScreen')[1]
        for token in ['var compact by rememberSaveable(settings.targetLanguage)', 'LibraryScrollConnection(threshold)', '.nestedScroll(scrollConnection)', 'CollapsingPillTabs(listOf(', '), selectedPage, compact)']:
            self.assertIn(token, library)
        # The tabs sit above the pager of lists, so they stay while a list scrolls.
        self.assertLess(library.index('CollapsingPillTabs(listOf('), library.index('HorizontalPager('))
        tabs = (ui / 'CollapsingPillTabs.kt').read_text()
        self.assertIn('height(56.dp)', tabs)
        self.assertIn('ColorChip(item, tabColor(item, index), active', tabs)
        self.assertIn('Modifier.semantics { contentDescription = option.description }', (ui / 'ColorTabs.kt').read_text())
        self.assertIn('alpha = progress.value', tabs)
        self.assertNotIn('AnimatedVisibility', tabs)

    def test_compact_library_tabs_center_and_scroll_avoids_redundant_motion_work(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        tabs = (ui / 'Components.kt').read_text()
        collapsing = (ui / 'CollapsingPillTabs.kt').read_text()
        self.assertIn('contentAlignment = if(compact) Alignment.Center else Alignment.CenterStart', collapsing)
        self.assertIn('Modifier.clearAndSetSemantics', collapsing)
        self.assertNotIn('.animateContentSize(tween(duration))', tabs)
        self.assertNotIn('.itemEntrance()', tabs)
        library = (ui / 'Library.kt').read_text().split('@Composable fun LibraryScreen')[1]
        self.assertIn('delay(100)', library)
        self.assertIn('if(model.cachedLibraryItem(mark) == null) model.libraryItem(mark)', library)
        self.assertNotIn('animateDpAsState', library)
        # Only the heading (title, count, search) folds away, once, with one short expand/shrink.
        self.assertEqual(1, library.count('expandVertically('))
        self.assertIn('visible = !compact,', library)

    def test_library_collapse_animation_uses_fixed_slot_and_draw_only_progress(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        tabs = (ui / 'CollapsingPillTabs.kt').read_text()
        self.assertIn('Modifier.fillMaxWidth().height(56.dp)', tabs)
        self.assertEqual(2, tabs.count('Modifier.graphicsLayer {'))
        self.assertIn('interactive: Boolean', tabs)
        self.assertIn('enabled = interactive', tabs)
        self.assertNotIn('animateContentSize', tabs)
        self.assertNotIn('expandHorizontally', tabs)
        self.assertNotIn('shrinkHorizontally', tabs)
        library = (ui / 'Library.kt').read_text().split('@Composable fun LibraryScreen')[1]
        # Heading, then the fixed tab slot, then the pager of lists: the tabs are never an item of a list.
        self.assertLess(library.index('AnimatedVisibility('), library.index('CollapsingPillTabs(listOf('))
        self.assertLess(library.index('CollapsingPillTabs(listOf('), library.index('HorizontalPager('))
        self.assertNotIn('stickyHeader(', library)
        self.assertIn('Modifier.fillMaxSize().nestedScroll(scrollConnection)', library)

    def test_active_library_tab_strip_is_above_transparent_inactive_strip(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        source = (ui / 'CollapsingPillTabs.kt').read_text()
        self.assertIn('modifier.zIndex(if(interactive) 1f else 0f)', source)
        self.assertIn('enabled = interactive', source)
        self.assertIn('if(interactive) Modifier else Modifier.clearAndSetSemantics', source)
        regression = (ASSETS / 'androidTest/java/com/hydro/reedance/CollapsingLibraryTabsTest.kt').read_text()
        self.assertGreaterEqual(regression.count('performTouchInput { click(center) }'), 4)

    def test_library_collapse_requires_consumed_scroll_not_overscroll(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        source = (ui / 'LibraryScrollConnection.kt').read_text()
        self.assertIn('val dy = consumed.y', source)
        self.assertIn('if(dy == 0f)', source)
        self.assertIn('distance += dy', source)
        self.assertNotIn('onPreScroll', source)
        self.assertNotIn('distance += available.y', source)
        self.assertIn('return Offset.Zero', source)
        # A list that cannot scroll consumes nothing, so it never collapses the header.
        self.assertIn('if(available.y > 0f) onCompact(false)', source)

    def test_library_first_window_is_resolved_before_rows_are_published(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        library = (ui / 'Library.kt').read_text()
        self.assertLess(library.index('val initialWindow = libraryInitialWindow'), library.index('value = PreparedLibraryEntries'))
        window = (ui / 'LibraryInitialWindow.kt').read_text()
        self.assertIn('entries.take(4)', window)
        self.assertIn('if(mark.itemType == "song") continue', window)
        self.assertIn('catch(cancelled: CancellationException) { throw cancelled }', window)
        card = (ui / 'LibraryBookmarkCard.kt').read_text()
        self.assertLess(card.index('if(preloaded) {'), card.index('model.libraryItem(mark)'))
        self.assertIn('return@produceState', card)

    def test_profile_has_no_manual_package_file_import(self):
        # The pack controls (with their password field) are gone with the password import; no screen picks a file.
        source = ASSETS / 'main/java/com/hydro/reedance'
        self.assertFalse((source / 'ui/PackControls.kt').exists())
        for path in source.rglob('*.kt'):
            text = path.read_text()
            for token in ['OpenDocument', 'importLocalPackage', 'Choose and install rdpack', 'Local import does not verify',
                          'savePackPassword', 'PasswordVisualTransformation']:
                self.assertNotIn(token, text, path)
        self.assertNotIn('picker.launch', (source / 'ui/Profile.kt').read_text())

    def test_word_class_badges_have_distinct_accessible_theme_palettes(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        source = (ui / 'PartOfSpeechBadge.kt').read_text()
        self.assertIn('PartOfSpeechBadge(part)', (ui / 'LearningCards.kt').read_text())
        self.assertIn('PersianText(label', source)
        self.assertIn('luminance() < .5f', source)
        import re
        palettes = re.findall(r'if\(dark\) (0x[0-9A-F]+) to (0x[0-9A-F]+) else (0x[0-9A-F]+) to (0x[0-9A-F]+)', source)
        self.assertEqual(9, len(palettes))
        self.assertEqual(9, len({row[2] for row in palettes}))
        def luminance(hex_color):
            value = int(hex_color, 16)
            channels = [(value >> shift & 255) / 255 for shift in (16, 8, 0)]
            linear = [c / 12.92 if c <= .04045 else ((c + .055) / 1.055) ** 2.4 for c in channels]
            return sum(a*b for a, b in zip(linear, (.2126, .7152, .0722)))
        for row in palettes:
            for bg, fg in (row[:2], row[2:]):
                low, high = sorted((luminance(bg), luminance(fg)))
                self.assertGreaterEqual((high + .05) / (low + .05), 4.5)

    def test_lesson_matches_unchanged_v1_schema(self):
        Draft202012Validator(load(ROOT / 'contracts/v1/lesson.schema.json')).validate(load(ROOT / 'tests/fixtures/legacy-demo/demo_lesson.json'))

    def test_bootstrap_has_no_invented_urls(self):
        catalog = load(ASSETS / 'main/assets/bootstrap_catalog.json')
        Draft202012Validator(load(ROOT / 'contracts/v1/bootstrap-catalog.schema.json')).validate(catalog)
        self.assertEqual([], catalog['songs'])

    def test_audio_matches_lesson_and_markers(self):
        lesson = load(ROOT / 'tests/fixtures/legacy-demo/demo_lesson.json')
        audio = ROOT / 'tests/fixtures/legacy-demo/midnight-avenue-demo.wav'
        self.assertEqual(hashlib.sha256(audio.read_bytes()).hexdigest(), lesson['media']['audio']['sha256'])
        with wave.open(str(audio)) as w:
            self.assertLessEqual(abs(w.getnframes()/w.getframerate()*1000-lesson['media']['audio']['durationMs']), 1000)
        marks = [l['startMs'] for l in lesson['lyrics']]
        self.assertEqual(sorted(set(marks)), marks)
        self.assertTrue(all(0 <= m < 64000 for m in marks))

    def test_quiz_references_and_four_formats(self):
        lesson = load(ROOT / 'tests/fixtures/legacy-demo/demo_lesson.json')
        words = {w['lexemeId'] for w in lesson['vocabulary']}
        self.assertEqual({'choice','match','order','typing'}, {q['type'] for q in lesson['questions']})
        for q in lesson['questions']:
            self.assertTrue(set(q.get('relatedLexemeIds', [])) <= words)
            if q['type'] == 'match': self.assertTrue({p['lexemeId'] for p in q['pairs']} <= words)
            if q['type'] == 'order': self.assertEqual({p['id'] for p in q['chunks']}, set(q['presentationOrder']))
            if q['type'] == 'choice': self.assertIn(q['correctId'], {o['id'] for o in q['options']})
        for line in lesson['lyrics']:
            self.assertTrue({t['lexemeId'] for t in line['tokens'] if 'lexemeId' in t} <= words)

    def test_upstream_fixture_vector_opens_with_its_test_key(self):
        # Studio 1.0.74 (#38): v000001.rdpack and keys.test.json are re-copied together (the nonce changed); there is no
        # signed manifest any more (1.0.72). The vector decrypts with the TEST key and its lesson.json passes the schema.
        keys = load(FIX/'keys.test.json')
        self.assertEqual('enc-test-v1', keys['encryptionKeyId'])
        self.assertFalse((FIX/'latest.json').exists())
        pack = (FIX/'v000001.rdpack').read_bytes()
        length = pack[8]
        header = pack[:29+length]
        self.assertEqual(b'RDPACK1\0', pack[:8])
        self.assertEqual(keys['encryptionKeyId'].encode(), pack[9:9+length])
        self.assertEqual(len(pack), 45+length+struct.unpack('>Q',pack[21+length:29+length])[0])
        nonce = pack[9+length:21+length]
        self.assertEqual(b64(keys['nonceBase64url']), nonce)
        plain = AESGCM(b64(keys['aes256KeyBase64url'])).decrypt(nonce,pack[29+length:],header)
        with zipfile.ZipFile(io.BytesIO(plain)) as z:
            self.assertEqual((FIX/'lesson.json').read_bytes(), z.read('lesson.json'))
            self.assertEqual((FIX/'audio.wav').read_bytes(), z.read('audio.wav'))
            Draft202012Validator(load(ROOT/'contracts/v1/lesson.schema.json')).validate(json.loads(z.read('lesson.json')))

    def test_release_assets_do_not_contain_test_keys_or_demos(self):
        main = ROOT/'android/app/src/main'
        for p in main.rglob('*'):
            if p.is_file():
                self.assertNotIn(b'aes256KeyBase64url', p.read_bytes(), str(p))
                self.assertNotIn(b'enc-test-v1', p.read_bytes(), str(p))
        self.assertFalse((main/'assets/demo_lesson.json').exists())

    def test_package_pages_say_get_with_a_cloud_download_icon(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        icons = load(ASSETS / 'main/assets/uicons-provenance.json')['icons']
        self.assertEqual('cloud-download-alt', icons['CloudDownloadFilled']['glyph'])
        self.assertEqual('Solid Rounded', icons['CloudDownloadFilled']['style'])
        self.assertIn('icon: Int? = null, onClick: () -> Unit)', (ui / 'Components.kt').read_text())
        song = (ui / 'SongDownloadScreen.kt').read_text()
        self.assertIn('fun GetPill(onGet: () -> Unit, text: String = tr("دریافت", "Get"), icon: Int = UiIcons.CloudDownloadFilled)', song)
        for old in ['"Download song"', '"Cancel download"']:
            self.assertNotIn(old, song)

    def test_song_download_page_is_an_app_store_style_product_page(self):
        main = ASSETS / 'main/java/com/hydro/reedance'
        page = (main / 'ui/SongDownloadScreen.kt').read_text()
        # Hero: cover beside title, the Get pill, a cancel ring while installing, free / premium line.
        for token in ['@Composable private fun StoreHero(', '@Composable internal fun GetPill(', '@Composable internal fun CancelRing(',
                      'caption = if(busy) fraction', '?: phaseText else null']:
            self.assertIn(token, page)
        # No free / premium beside the Get pill: the facts row below already says it.
        self.assertNotIn('tr("پریمیوم · پیش‌نمایش رایگان", "Premium · Free preview")', page)
        # Facts strip (likes, comments, access…), likes and comments with a preview row, similar content.
        for token in ['@Composable private fun StoreFacts(', 'tr("پسندها", "Likes")', 'tr("دسترسی", "Access")',
                      '@Composable internal fun LikesAndComments(', 'arrangeComments(comments.orEmpty(), CommentSort.TOP)',
                      'tr("مشاهدهٔ همه", "See All")', 'tr("نوشتن نظر", "Write a Comment")',
                      'CommentsPane(thread, Modifier.weight(1f), focusComposer = writeComment)',
                      'BackHandler(discussion && LocalPageActive.current)',
                      'tr("محتوای مشابه", "You Might Also Like")', 'similarSongs(catalog, song)', '@Composable internal fun PremiumNote(']:
            self.assertIn(token, page)
        self.assertIn('commentsConfig.enabledFor(CommentThreadKind.SONG)', page)
        app = (main / 'ui/App.kt').read_text()
        self.assertIn('SongDownloadScreen(model, songId, { navigate(songReturnPage) }, openSong,\n            openPremium)', app)
        likes = (main / 'comments/ContentLikes.kt').read_text()
        for token in ['internal interface ContentLikeRepository', 'fun observe(thread: CommentThread, publishedCount: Int?): Flow<ContentLikes>',
                      'getSharedPreferences("content_likes"', 'putStringSet(KEY, HashSet(next))', 'internal fun compactCount(']:
            self.assertIn(token, likes)
        self.assertIn('fun likes(context: Context): ContentLikeRepository', (main / 'comments/LocalCommentRepository.kt').read_text())
        self.assertIn('focusComposer: Boolean = false', (main / 'ui/Comments.kt').read_text())
        similar = (main / 'domain/SimilarSongs.kt').read_text()
        for token in ['fun similarSongs(catalog: List<JsonObject>, song: JsonObject, limit: Int = 10)', 'other.s("id") != id',
                      '(language.isBlank() || other.s("language") == language)']:
            self.assertIn(token, similar)

        # compactCount, mirrored: 950, 1.2K, 12K, 1.2M (Persian ۱٫۲ هزار).
        def compact(n, fa):
            def scaled(unit, en, persian):
                tenths = n * 10 // unit
                number = str(tenths // 10) if tenths >= 100 or tenths % 10 == 0 else f'{tenths // 10}.{tenths % 10}'
                return (number.translate(str.maketrans('0123456789', '۰۱۲۳۴۵۶۷۸۹')).replace('.', '٫') + ' ' + persian) if fa else number + en
            return (str(n) if not fa else str(n).translate(str.maketrans('0123456789', '۰۱۲۳۴۵۶۷۸۹'))) if n < 1000 else \
                scaled(1000, 'K', 'هزار') if n < 1_000_000 else scaled(1_000_000, 'M', 'میلیون')
        self.assertEqual(['950', '1K', '1.2K', '12K', '999K', '1.2M'], [compact(n, False) for n in [950, 1000, 1250, 12400, 999_999, 1_250_000]])
        self.assertEqual('۱٫۲ هزار', compact(1250, True))
        self.assertIn('val number = if(tenths >= 100 || tenths % 10 == 0) (tenths / 10).toString() else "${tenths / 10}.${tenths % 10}"', likes)

    def test_starter_is_removed_everywhere(self):
        # The Starter course is gone: no activity, screens, artwork, course file or entry points (Home, Settings).
        main = ASSETS / 'main'
        java = main / 'java/com/hydro/reedance'
        for path in ['StarterActivity.kt', 'ui/Starter.kt', 'ui/StarterArtwork.kt', 'ui/StarterDestination.kt', 'data/StarterPreload.kt']:
            self.assertFalse((java / path).exists(), path)
        self.assertFalse((main / 'assets/starter.json').exists())
        self.assertFalse((main / 'res/drawable-nodpi/reedance_starter.png').exists())
        self.assertNotIn('ico_starter', load(main / 'assets/brand-icons-provenance.json'))
        self.assertNotIn('Starter', (main / 'AndroidManifest.xml').read_text())
        for path in ['ui/App.kt', 'ui/Catalog.kt', 'ui/Profile.kt', 'ui/ProfileCards.kt', 'data/AppModel.kt', 'data/LocalContentRepository.kt']:
            source = (java / path).read_text()
            self.assertNotIn('StarterActivity', source, path)
            self.assertNotIn('StarterPreload', source, path)
            self.assertNotIn('starter: () -> Unit', source, path)
        self.assertIn('class AppModel @JvmOverloads constructor(app: Application, private val gamesOnly: Boolean = false)',
                      (java / 'data/AppModel.kt').read_text())
        # Room keeps the old table, so existing databases open without a migration.
        self.assertIn('StarterProgress::class', (java / 'data/Database.kt').read_text())

    def test_display_name_is_edited_in_the_account_tab_and_follows_own_comments(self):
        # One display name (the commenter's, CommentProfileStore) is shown and edited in the account tab; own comments show the current name.
        java = ASSETS / 'main/java/com/hydro/reedance'
        tab = (java / 'ui/AccountTab.kt').read_text()
        for token in ['val profile = remember(context) { CommentServices.profile(context) }', 'val displayName by profile.name.collectAsStateWithLifecycle()',
                      'GroupedRow(UiIcons.PencilFilled, UiTint.Purple, tr("نام نمایشی", "Display name")', 'CommentNameDialog(displayName.orEmpty(), commentConfig',
                      'profile.setName(name)', 'if(name != null) CommentAvatar(name, 52)']:
            self.assertIn(token, tab)
        self.assertIn('@Composable internal fun CommentNameDialog(', (java / 'ui/Comments.kt').read_text())
        repo = (java / 'comments/LocalCommentRepository.kt').read_text()
        for token in ['private val myName: StateFlow<String?> = MutableStateFlow(null)', 'combine(state, myName) { current, name ->',
                      'if(comment.mine && name != null) comment.copy(authorName = name) else comment', 'myName = profile.name)']:
            self.assertIn(token, repo)

    def test_every_successful_invite_gives_three_days_of_premium(self):
        # A friend who installs Reedance and signs in with the code is a successful invite: the server grants the inviter
        # three days of Premium after what is left; the app shows the rule, the days and the code in the account tab and in
        # the Premium sheet, and PremiumEntitlement turns on while the reward runs. Never granted on the device.
        java = ASSETS / 'main/java/com/hydro/reedance'
        sub = (java / 'domain/Subscription.kt').read_text()
        for token in ['internal const val InviteRewardDays = 3', 'fun updateFromVerifiedInviteReward(untilMs: Long?',
                      'mutableActive.value = DemoOpensPremium || mutableState.value?.active == true || reward != null', 'val start = maxOf(currentUntilMs ?: nowMs, nowMs)',
                      'internal fun inviteRewardDaysLeft(untilMs: Long?, nowMs: Long): Int']:
            self.assertIn(token, sub)
        account = (java / 'account/Account.kt').read_text()
        self.assertIn('val rewardUntilMs: Long? = null', account)
        self.assertIn('PremiumEntitlement.updateFromVerifiedInviteReward(it.rewardUntilMs)', account)
        self.assertNotIn('updateFromVerifiedInviteReward', (java / 'account/LocalTestAccountRepository.kt').read_text())
        self.assertIn('accountRepository.refreshInvites(current)', (java / 'ui/Account.kt').read_text())
        tab = (java / 'ui/AccountTab.kt').read_text()
        for token in ['InviteRewardBanner()', 'InviteRewardProgress(stats)', 'repository.refreshInvites(it)', 'روز پریمیوم برای هر دعوت موفق',
                      'internal fun inviteShareText(code: String?, fa: Boolean)']:
            self.assertIn(token, tab)
        premium = (java / 'ui/Premium.kt').read_text()
        for token in ['InviteRewardSection()', 'GroupedSectionTitle("پریمیوم رایگان با دعوت")', '"$days روز پریمیوم برای هر دعوت موفق"',
                      'inviteShareText(code, fa = true)']:
            self.assertIn(token, premium)
        self.assertTrue((ASSETS / 'test/java/com/hydro/reedance/InviteRewardTest.kt').exists())

    def test_premium_locks_everywhere_when_the_subscription_ends(self):
        # PREMIUM_ACCESS_ANDROID_FA.md §9.2: playback stops (also with no screen open), one snackbar, Leitner and the
        # widget skip locked cards (a word in an open song stays), bookmarks show only the title and a lock.
        java = ASSETS / 'main/java/com/hydro/reedance'
        model = (java / 'data/AppModel.kt').read_text(encoding='utf-8')
        for token in ['controller?.clearMediaItems()', 'if(wasActive && !subscribed) showNotice(SubscriptionEndedMessage, NoticeKind.PREMIUM)',
                      'اشتراکت تمام شد. محتوای پریمیوم تا تمدید قفله. پیشرفتت محفوظه.']:
            self.assertIn(token, model)
        service = (java / 'media/PlaybackService.kt').read_text(encoding='utf-8')
        for token in ['PremiumEntitlement.active.collect { stopLocked() }', 'access.recorded(key)?.tier == com.hydro.reedance.domain.AccessTier.PREMIUM']:
            self.assertIn(token, service)
        self.assertIn('fun List<ReviewCard>.openWords(open: (String) -> Boolean)', (java / 'data/Database.kt').read_text(encoding='utf-8'))
        review = (java / 'ui/ReviewScreen.kt').read_text(encoding='utf-8')
        self.assertIn('.openWords { songId -> subscribed || !model.contentPremium(songId) }', review)
        self.assertIn('کارت از محتوای پریمیوم قفله — تمدید اشتراک', review)
        self.assertIn('if(!manual && !com.hydro.reedance.domain.isContentOpen(access.tierOf(accessKey), subscribed)) continue',
                      (java / 'widget/ReviewWidget.kt').read_text(encoding='utf-8'))
        self.assertIn('if(access.locked) {', (java / 'ui/LibraryBookmarkCard.kt').read_text(encoding='utf-8'))
        # Tiles: the recorded tier (installed) or the catalog, where anything but free is Premium; never `== "paid"`.
        for path in (java / 'ui').glob('*.kt'):
            self.assertNotIn('s("access") == "paid"', path.read_text(encoding='utf-8'), path.name)
        self.assertNotIn('s("access") == "paid"', model)
        self.assertIn('film.copy(premium = it.tier == com.hydro.reedance.domain.AccessTier.PREMIUM)', (java / 'ui/ReeViewCatalog.kt').read_text(encoding='utf-8'))

    def test_removed_media_comes_back_from_the_same_pack_only(self):
        # MEDIA_OFFLOAD_ANDROID_FA.md: the learner may remove a pack's audio (or a film's clips) and get exactly the same
        # files back; the lesson JSON and the cover never go, a missing file is "without audio", never a broken install.
        java = ASSETS / 'main/java/com/hydro/reedance'
        plan = (java / 'domain/MediaOffload.kt').read_text(encoding='utf-8')
        # Studio 1.0.72: the same version is the same pack (deterministic), so no pack hash is compared.
        self.assertNotIn('different sha256', plan)
        for token in ['"older than the installed version (no rollback)"',
                      'voicesListenChecks = MediaGroup.VOICES in groups && has(MediaGroup.SONG)']:
            self.assertIn(token, plan)
        self.assertIn('"media_offload.json"', (java / 'install/MediaOffloadStore.kt').read_text(encoding='utf-8'))
        installer = (java / 'install/PackInstaller.kt').read_text(encoding='utf-8')
        for token in ['offload.put(song, OffloadRecord(', 'files.forEach { File(dir, it.path).delete() }', 'offload.clear(song) // files first, then the record',
                      'if(hash(File(output, "lesson.json")) != hash(File(active, "lesson.json")))', 'offload.clear(song) // a new install is complete',
                      'recoverLocked(); reconcileMediaLocked()']:
            self.assertIn(token, installer)
        # The record goes before the files are deleted; the files come back before the record is cleared.
        self.assertLess(installer.index('offload.put(song, OffloadRecord('), installer.index('files.forEach { File(dir, it.path).delete() }'))
        film = (java / 'install/ReeViewInstaller.kt').read_text(encoding='utf-8')
        for token in ['suspend fun removeClips(movieId: String)', 'suspend fun restoreClips(spec: ReeViewPackSpec', 'offload.clear(reeViewAccessKey(movieId))']:
            self.assertIn(token, film)
        self.assertIn('File(row.activePath, name).takeIf { it.isFile }', (java / 'data/LocalContentRepository.kt').read_text(encoding='utf-8'))
        # The film page (§8.1): «حذف ویدئوها (⟨حجم⟩)» sized by PackMediaPlan, removed through the model (freed / failure
        # message), re-read only once the removal has finished.
        catalog = (java / 'ui/ReeViewCatalog.kt').read_text(encoding='utf-8')
        self.assertIn('model.removeReeViewClips(film.movieId).join()\n                installedRevision++', catalog)
        self.assertNotIn('model.reeView.removeClips(', catalog)
        # The size sits under the label in the iOS menu (IosMenu.kt).
        self.assertIn('val clipsSize = clipsBytes?.let { formatBytes(it, LocalFa.current) }', catalog)
        self.assertIn('IosMenuItem(tr("حذف ویدئوها", "Remove videos"), UiIcons.Film, detail = clipsSize, destructive = true)', catalog)
        self.assertIn('model.reeViewStorage(installedFilm).removableBytes', catalog)
        model = (java / 'data/AppModel.kt').read_text(encoding='utf-8')
        self.assertIn('PackMediaPlan.packStorage(com.hydro.reedance.domain.PackKind.REEVIEW, film.film, sizes)', model)
        self.assertIn('fun removeReeViewClips(movieId: String): Job =', model)
        self.assertIn('internal fun hasSongAudio(lesson: JsonObject): Boolean = songFeatures(lesson).songAudio', model)
        self.assertIn('if(groups.isEmpty() || isEssentialSongId(songId)) return', model)
        song = (java / 'ui/Song.kt').read_text(encoding='utf-8')
        self.assertIn('if(features.songAudio) PlayerPanel(', song)
        self.assertIn('Update.RESTORE_MEDIA', (java / 'install/PackVersions.kt').read_text(encoding='utf-8'))

    def test_offline_subscription_is_a_signed_envelope_judged_on_the_device(self):
        # PREMIUM_ACCESS_ANDROID_FA.md §5–§8: Premium comes from a server-signed Ed25519 envelope kept encrypted in
        # noBackupFilesDir, judged offline with a clock that never goes back; release never trusts the test key.
        java = ASSETS / 'main/java/com/hydro/reedance'
        ent = (java / 'domain/Entitlement.kt').read_text()
        for token in ['const val DOMAIN = "reedance-entitlement-v1\\n"', 'CLOCK_TOLERANCE_MS = 5 * 60 * 1000L', 'if(now >= payload.expiresAtMs)',
                      'fun isContentOpen(tier: AccessTier, active: Boolean)']:
            self.assertIn(token, ent)
        store = (java / 'install/EntitlementStore.kt').read_text()
        for token in ['noBackupFilesDir', '"entitlement.bin"', '"reedance_entitlement_v1"', '"install_id"', 'Ed25519Signer()',
                      'if(includeTest) mapOf("ent-test-1"', 'includeTest: Boolean = BuildConfig.DEMO_BUILD']:
            self.assertIn(token, store)
        self.assertNotIn('ANDROID_ID', store)
        runtime = (java / 'install/EntitlementRuntime.kt').read_text()
        for token in ['ProcessLifecycleOwner', 'Intent.ACTION_TIME_CHANGED', 'delay(minOf(30_000L, left + 50))', 'PremiumEntitlement.signOut()',
                      'addProperty("knownSeq"', 'MAX_RESPONSE = 65_536L']:
            self.assertIn(token, runtime)
        manifest = (ASSETS / 'main/AndroidManifest.xml').read_text()
        self.assertIn('android:name=".ReedanceApp"', manifest)
        self.assertIn('EntitlementRuntime.start(this)', (java / 'ReedanceApp.kt').read_text())
        self.assertIn('org.bouncycastle:bcprov-jdk18on', (ROOT / 'android/app/build.gradle.kts').read_text())
        self.assertTrue((ROOT / 'contracts/v1/fixtures/entitlement/vectors.json').exists())

    def test_a_crash_is_kept_and_offered_and_background_jobs_cannot_close_the_app(self):
        # The app closed by itself on the main screen with no log to read: every crash is now written to the phone
        # (CrashLog, installed first in ReedanceApp) and offered once on the next launch to send or copy.
        java = ASSETS / 'main/java/com/hydro/reedance'
        app = (java / 'ReedanceApp.kt').read_text()
        self.assertLess(app.index('CrashLog.install(this)'), app.index('EntitlementRuntime.start(this)'))
        log = (java / 'CrashLog.kt').read_text()
        for token in ['Thread.setDefaultUncaughtExceptionHandler', 'previous.uncaughtException(thread, error)', 'noBackupFilesDir',
                      'if(pending(context) != null) return']:
            self.assertIn(token, log)
        prompt = (java / 'ui/CrashReport.kt').read_text()
        for token in ['Intent.ACTION_SEND', 'clipboard.setText', 'CrashLog.clear(context)', 'LayoutDirection.Ltr, LocalFa provides false',
                      '"دفعهٔ قبل برنامه یهو بسته شد"', '"فرستادن گزارش"']:
            self.assertIn(token, prompt)
        self.assertNotIn('TextButton(onClick', prompt.replace('PressTextButton(onClick', ''))
        self.assertIn('if(destination == null && ready && !showBrandSplash) CrashReportPrompt()', (java / 'ui/App.kt').read_text())
        # The subscription's process-wide scope: a failed refresh or sync is caught, never fatal; the 30 s timer goes on.
        runtime = (java / 'install/EntitlementRuntime.kt').read_text()
        self.assertIn('CoroutineScope(SupervisorJob() + Dispatchers.IO + failures)', runtime)
        self.assertIn('CoroutineExceptionHandler {', runtime)
        self.assertIn('catch(error: Exception) { CrashLog.recordCaught(app, "EntitlementRuntime.refresh", error) }', runtime)
        # Diagnostics in logcat under one tag (AppLog): start, activities, pages, memory and a 10 s heartbeat (demo builds),
        # the crash itself and the one kept from the last run. Never the phone number, the token or content.
        applog = (java / 'AppLog.kt').read_text()
        self.assertIn('const val TAG = "Reedance"', applog)
        for token in ['registerActivityLifecycleCallbacks', 'AppLog.i("alive"', 'HEARTBEAT_MS = 10_000L', 'override fun onTrimMemory',
                      'AppLog.long("crash", "last crash (kept from the previous run)"', 'BuildConfig.DEMO_BUILD']:
            self.assertIn(token, app)
        self.assertIn('AppLog.e("crash", "FATAL in thread', log)
        self.assertIn('com.hydro.reedance.AppLog.i("page", page)', (java / 'ui/App.kt').read_text())
        for path in java.rglob('*.kt'):
            for line in path.read_text().splitlines():
                if 'AppLog.' in line:
                    for secret in ['session.token', '.phone', 'testCode', 'Authorization']:
                        self.assertNotIn(secret, line, path.name)

    def test_premium_is_a_persian_bottom_sheet_in_the_grouped_look(self):
        # Premium is no longer a page: every way to it (locked songs, films, topics, Settings, the account tab, the
        # premium-required event) opens PremiumSheet over the current page. It is Persian only (RTL) and lists ReeView's films.
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        app = (ui / 'App.kt').read_text()
        self.assertNotIn('"premium"', app)
        self.assertNotIn('PremiumScreen', app)
        self.assertNotIn('premiumReturnPage', app)
        for token in ['var premiumSheet by rememberSaveable { mutableStateOf(false) }', 'model.premiumRequired.collect { premiumSheet = true }',
                      'val openPremiumAction = remember { { premiumSheet = true } }', 'if(premiumSheet) PremiumSheet { premiumSheet = false }',
                      'openPremium: () -> Unit,', '"game" -> GameScreen(model, openPremium)', '"profile" -> ProfileScreen(model, openPremium,']:
            self.assertIn(token, app)
        premium = (ui / 'Premium.kt').read_text()
        self.assertNotIn('fun PremiumScreen', premium)
        sheet = premium[premium.index('@Composable internal fun PremiumSheet('):]
        self.assertNotIn('tr(', sheet)
        for token in ['@Composable internal fun PremiumSheet(onDismiss: () -> Unit)', 'ReedanceBottomSheet(onDismissRequest = onDismiss)',
                      'CompositionLocalProvider(LocalFa provides true, LocalLayoutDirection provides LayoutDirection.Rtl)',
                      '"خرید اشتراک $period · $price تومان"', 'PremiumEntitlement.active.collectAsStateWithLifecycle()', 'if(!active) {',
                      'امکان خرید قسطی با اسنپ‌پی']:
            self.assertIn(token, sheet)
        # SnappPay installments are only for the three-month plan: the monthly plan says so and drops the logo.
        self.assertIn('if(quarterly) "امکان خرید قسطی با اسنپ‌پی', sheet)
        self.assertIn('"خرید قسطی فقط برای طرح سه‌ماهه‌ست', sheet)
        self.assertIn('if(quarterly) {\n                        Image(painterResource(R.drawable.snapppay_wordmark)', sheet)
        for english in ['Subscribe', 'Monthly', 'Three months', 'toman', 'Reedance Premium', 'SnappPay', 'Got it', 'Payments']:
            self.assertNotIn(f'"{english}', sheet)
        tab = (ui / 'AccountTab.kt').read_text()
        self.assertIn('GroupedRow(UiIcons.FilmFilled, UiTint.Indigo, tr("دسترسی کامل به فیلم‌ها و انیمیشن‌های ری‌ویو", "Full access to ReeView films and animations")', tab)

    def test_the_account_chart_has_no_story_kind(self):
        """Studio 1.0.76 removed the song story, so «یادگیری من» lists six kinds (no Stories)."""
        java = ASSETS / 'main/java/com/hydro/reedance'
        domain = (java / 'domain/LearningCollection.kt').read_text(encoding='utf-8')
        self.assertNotIn('Stories(', domain)
        self.assertNotIn('storyObject()', domain)
        self.assertIn('enum class CollectionKind(val key: String, val labelFa: String, val labelEn: String) {', domain)
        tab = (java / 'ui/AccountTab.kt').read_text(encoding='utf-8')
        self.assertNotIn('CollectionKind.Stories', tab)
        self.assertNotIn('StoryPreview', tab)
        # The voice sheet shows the box's text only: the one take is heard on the song page's Voices tab.
        self.assertIn('CollectionKind.Voices -> VoicePreview(model, item)', tab)
        app = (java / 'ui/App.kt').read_text(encoding='utf-8')
        for gone in ['StoriesScreen(', 'openStory']:
            self.assertNotIn(gone, app)
        hub = (java / 'ui/StudyHub.kt').read_text(encoding='utf-8')
        self.assertNotIn('StoriesRoute', hub)
        self.assertFalse((java / 'ui/StoriesScreen.kt').exists())

    def test_grouped_look_is_shared_by_settings_account_and_learn(self):
        # The account tab's look (flat colour badges, grouped cards, bold values, chevrons) lives in GroupedUi.kt and
        # every list-like page uses it: Settings, the account tab, Learn, Games and the settings rows elsewhere.
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        kit = (ui / 'GroupedUi.kt').read_text()
        for token in ['internal object UiTint', '@Composable internal fun appNumber(', '@Composable internal fun GroupedPage(',
                      '@Composable internal fun PageTitle(', '@Composable internal fun GroupedSectionTitle(', '@Composable internal fun GroupedSection(',
                      '@Composable internal fun GroupedCard(', '@Composable internal fun IconBadge(', '@Composable internal fun GroupedDivider(',
                      '@Composable internal fun GroupedRow(', '@Composable internal fun StatTile(', 'UiIcons.ChevronForward']:
            self.assertIn(token, kit)
        self.assertNotIn('Brush.', kit)
        components = (ui / 'ProfileSettingsComponents.kt').read_text()
        self.assertIn('GroupedSection(title, subtitle, content)', components)
        self.assertIn('GroupedRow(icon, color, title, subtitle = subtitle, value = value, onClick = onClick)', components)
        self.assertIn('@Composable fun Heading(title: String, subtitle: String = "") = PageTitle(title, subtitle)', (ui / 'Components.kt').read_text())
        profile = (ui / 'Profile.kt').read_text()
        self.assertIn('@Composable fun ProfileScreen(model: AppModel, premium: () -> Unit, openEqualizer: () -> Unit = {}, openFloatingLyrics: () -> Unit = {}, openStorage: () -> Unit = {})', profile)
        for gone in ['tr("فضای من", "My space")', 'UiIcons.Library', 'tr("عضویت پریمیوم"', 'StarterActivity', 'library: () -> Unit']:
            self.assertNotIn(gone, profile)
        # Settings names itself in a plain header (App.kt), not as a big title in the page: back at the start and the
        # name centred. Its own pages and the account's lists (My learning, downloaded songs) share the same header.
        self.assertNotIn('PageTitle(', profile_source := (ASSETS / 'main/java/com/hydro/reedance/ui/Profile.kt').read_text(encoding='utf-8'))
        app_source = (ASSETS / 'main/java/com/hydro/reedance/ui/App.kt').read_text(encoding='utf-8')
        plain = app_source.split('val plainTitle = when(page) {')[1].split('else -> null')[0]
        for route, title in [('"profile"', 'tr("تنظیمات", "Settings")'), ('EqualizerRoute', 'tr("اکولایزر", "Equalizer")'),
                             ('FloatingLyricsRoute', 'tr("متن شناور آهنگ", "Floating lyrics")'), ('StorageRoute', 'tr("حافظه و دانلودها", "Storage and downloads")'),
                             ('CollectionRoute', 'tr("یادگیری من", "My learning")'), ('DownloadedSongsRoute', 'tr("آهنگ‌های دانلودشده", "Downloaded songs")')]:
            self.assertIn(f'{route} -> {title}', plain)
        # Explore and every Learn section (Library, SpellPad, Gym, Leitner, the word books) share the same header.
        self.assertIn('"explore" -> tr("کشف", "Explore")', plain)
        self.assertIn('in studySectionRoutes -> studySectionTitle(page)', plain)
        self.assertIn('PlainPageHeader(plainTitle, ::goBack)', app_source)
        self.assertIn('if(plainTitle != null) Surface(color = headerBackground, contentColor = MaterialTheme.colorScheme.onSurface) {', app_source)
        header = app_source.split('private fun RowScope.PlainPageHeader(')[1]
        for token in ['PressIconButton(back, Modifier.size(48.dp).align(Alignment.CenterStart))', 'Modifier.align(Alignment.Center).padding(horizontal = 52.dp).semantics { heading() }',
                      'textAlign = TextAlign.Center']:
            self.assertIn(token, header)
        self.assertNotIn('FloatingHeaderTest', app_source)
        for token in ['GroupedPage(', 'UiTint.Purple', 'UiTint.Sky', 'UiIcons.LyricsFilled', 'GroupedDivider()']:
            self.assertIn(token, profile)
        tab = (ui / 'AccountTab.kt').read_text()
        for token in ['GroupedPage {', 'PremiumCard(openPremium)', '@Composable private fun PremiumCard(openPremium: () -> Unit)',
                      'PremiumEntitlement.active.collectAsStateWithLifecycle()', 'tr("مدیریت اشتراک", "Manage subscription")', 'tr("تهیهٔ پریمیوم", "Get Premium")',
                      'GroupedRow(UiIcons.LockOpen, UiTint.Red, tr("خروج از حساب", "Sign out"), destructive = true)', 'StatTile(icon, label',
                      'CollectionKind.Words -> TabTint.Words']:
            self.assertIn(token, tab)
        app = (ui / 'App.kt').read_text()
        self.assertIn('AccountTabScreen(model, targetLanguage, openCollection, openPremium, openSongs = ', app)
        self.assertIn('"profile" -> ProfileScreen(model, openPremium,', app)
        hub = (ui / 'StudyHub.kt').read_text()
        for token in ['GroupedPage {', 'GroupedSectionTitle(tr("کتاب‌های واژه", "Word books"), tr("واژه‌های پرکاربرد، درس به درس", "Essential words, lesson by lesson"))', 'GroupedSectionTitle(tr("تمرین و مرور", "Practice & review"))']:
            self.assertIn(token, hub)
        self.assertIn('GroupedPage(top = 24.dp)', (ui / 'Game.kt').read_text())

    def test_account_tab_with_learning_chart_invites_and_settings_gear(self):
        java = ASSETS / 'main/java/com/hydro/reedance'
        ui = java / 'ui'
        # Settings open from the Account tab's gear row (the main header is gone); the account is a tab after Learn.
        account_tab = (ui / 'AccountTab.kt').read_text(encoding='utf-8')
        self.assertIn('GroupedRow(UiIcons.Gear, UiTint.Gray, tr("تنظیمات اپ", "App settings"), onClick = openSettings)', account_tab)
        self.assertIn('Destination(AccountRoute, tr("حساب", "Account"), UiIcons.User, UiIcons.UserFilled)', (ui / 'FloatingNavigation.kt').read_text())
        icons = load(ASSETS / 'main/assets/uicons-provenance.json')['icons']
        self.assertEqual('settings', icons['Gear']['glyph'])
        for name in ['Gear', 'UserFilled', 'UserAdd', 'Users', 'Gift']:
            self.assertTrue((ASSETS / ('main/res/drawable/' + icons[name]['drawable'] + '.xml')).is_file(), name)
        app = (ui / 'App.kt').read_text()
        for token in ['AccountRoute -> AccountTabScreen(model, targetLanguage, openCollection, openPremium, openSongs = { navigate(DownloadedSongsRoute) })',
                      'CollectionRoute, DownloadedSongsRoute -> AccountRoute',
                      # Explore is a tab now: only the artist page inside it is a page of its own.
                      'val independent = artistDetail || songPage || studySection || reeViewPage || page in listOf("quiz", "profile", EqualizerRoute, FloatingLyricsRoute, StorageRoute, CollectionRoute, DownloadedSongsRoute)',
                      'openCollection = openCollectionAction', 'DownloadedSongsRoute -> DownloadedSongsScreen(model, targetLanguage, openSong)',
                      'DownloadedSongsRoute -> tr("آهنگ‌های دانلودشده", "Downloaded songs")']:
            self.assertIn(token, app)
        # My learning: a «آهنگ‌ها» row (the downloaded songs) above the words, opening the downloaded songs' grid.
        chart = (ui / 'AccountTab.kt').read_text().split('@Composable private fun LearningChartCard(')[1].split('@Composable private fun KindBadge')[0]
        self.assertLess(chart.index('SongsLegendRow(collection?.songs, openSongs)'), chart.index('CollectionLegendRow(kind, collection?.count(kind))'))
        self.assertEqual('Words', re.search(r'enum class CollectionKind[^{]*\{\s*(\w+)\(', (java / 'domain/LearningCollection.kt').read_text()).group(1))
        songs = (ui / 'AccountTab.kt').read_text().split('@Composable internal fun DownloadedSongsScreen(')[1].split('private const val SliceStaggerMs')[0]
        for token in ['model.downloadedSongs(targetLanguage)', 'SongTile(song, Modifier.fillMaxWidth()) { openSong(song.s("id")) }',
                      'LocalOverlayBottomInset.current']:
            self.assertIn(token, songs)
        self.assertIn('GroupedRow(UiIcons.MusicNoteFilled, TabTint.Downloaded, tr("آهنگ‌ها", "Songs")', (ui / 'AccountTab.kt').read_text())
        self.assertIn('internal suspend fun downloadedSongs(targetLanguage: String): List<JsonObject>', (java / 'data/AppModel.kt').read_text())
        tab = (ui / 'AccountTab.kt').read_text()
        # The chart: rounded slices that grow in one after the other (once on screen), pills around, songs in the middle.
        for token in ['collectionSweeps(counts, minimum = 28f)', 'cap = StrokeCap.Round', 'SliceStaggerMs', 'if(!active) return@LaunchedEffect',
                      'if(reduced) { appear.snapTo(1f)', 'accountNumber(shown)', 'detectTapGestures { tap ->', '.clickable(role = Role.Button, onClickLabel = label) { open(kind) }',
                      'LazyVerticalGrid(GridCells.Adaptive(158.dp)', 'CollectionKind.Words -> WordLearningContent(item.json)',
                      'CollectionKind.Grammar -> LearningNote(item.json)', 'repository.refreshInvites(it)', 'clipboard.setText(AnnotatedString(code))',
                      'repository.signOut()']:
            self.assertIn(token, tab)
        self.assertNotIn('requestSignIn', tab)
        # My learning: the kinds are pager pages (swipe between lists, like the main tabs); the chips follow the finger.
        for token in ['val pager = rememberPagerState(initialPage = initial.ordinal) { kinds.size }',
                      'HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f), beyondViewportPageCount = 1, key = { kinds[it].key })',
                      'val active = index == pager.targetPage', 'pager.animateScrollToPage(index)', 'chips.animateScrollToItem(',
                      'CollectionGrid(kinds[page], collection, query) { opened = it }']:
            self.assertIn(token, tab)
        # Studio 1.0.76: one take narrates every box, so the voice sheet has no player of its own (no per-box audio).
        for token in ['CollectionKind.Voices -> VoicePreview(model, item)', '@Composable private fun VoicePreview(model: AppModel, item: CollectionItem)']:
            self.assertIn(token, tab)
        for gone in ['SheetVoicePlayer', 'VoicePlayer(context)', 'boxId, source, duration']:
            self.assertNotIn(gone, tab)
        model_source = (java / 'data/AppModel.kt').read_text()
        self.assertIn('internal suspend fun voiceTake(lesson: JsonObject): File? =', model_source)
        self.assertIn('content.voiceAudioFile(lesson.s("songId"), lesson.obj("voices").obj("audio").s("path"))', model_source)
        self.assertNotIn('suspend fun voiceAudio(songId: String, box: JsonObject)', model_source)
        domain = (java / 'domain/LearningCollection.kt').read_text()
        for token in ['Words("words", "واژه‌ها", "Words")', 'Voices("voices", "ویس‌ها", "Voices")', 'Grammar("grammar", "گرامر", "Grammar")', 'Notes("notes", "نکته‌ها", "Notes")',
                      'Sentences("sentences", "جمله‌ها و اصطلاحات", "Sentences & expressions")',
                      'Questions("questions", "سؤال‌ها"',
                      'seenWords.add(normalizedLemma(item.title, language).ifEmpty { item.title.lowercase().trim() })']:
            self.assertIn(token, domain)
        self.assertIn('internal suspend fun learningCollection(targetLanguage: String): LearningCollection', (java / 'data/AppModel.kt').read_text())
        account = (java / 'account/Account.kt').read_text()
        self.assertIn('suspend fun inviteStats(session: AccountSession): InviteStats', account)
        self.assertIn('internal fun personalInviteCode(userId: String): String', account)
        self.assertIn('val invite = given?.takeIf { it != personalInviteCode(userId) }', (java / 'account/LocalTestAccountRepository.kt').read_text())

    def test_launcher_icon_is_an_adaptive_logo3_or_logo2(self):
        # The app-list icon (not the in-app logo) is an adaptive icon picked by reedance.launcherIcon: logo3 by default.
        android = ASSETS.parent
        manifest = (ASSETS / 'main/AndroidManifest.xml').read_text()
        self.assertIn('android:icon="${appIcon}" android:roundIcon="${appIcon}"', manifest)
        gradle = (android / 'build.gradle.kts').read_text()
        self.assertIn('manifestPlaceholders["appIcon"] = "@mipmap/ic_launcher_$launcherIcon"', gradle)
        self.assertIn('reedance.launcherIcon=logo3', (android.parent / 'gradle.properties').read_text())
        res = ASSETS / 'main/res'
        for name in ['logo3', 'logo2']:
            icon = (res / f'mipmap-anydpi-v26/ic_launcher_{name}.xml').read_text()
            self.assertIn('<background android:drawable="@color/ic_launcher_background" />', icon)
            self.assertIn(f'<foreground android:drawable="@drawable/ic_launcher_{name}_foreground" />', icon)
            png = (res / f'drawable-nodpi/ic_launcher_{name}_foreground.png').read_bytes()
            self.assertEqual((int.from_bytes(png[16:20], 'big'), int.from_bytes(png[20:24], 'big')), (432, 432))  # 108dp at xxxhdpi
        self.assertIn('#0090FF', (res / 'values/ic_launcher.xml').read_text())

    def test_setup_requires_a_phone_account_before_the_app(self):
        # The app is entered only with an account: Setup is the welcome, then the mobile number (required) and an optional
        # invite code, then the one-time code (shown on the page in the test phase). Downloads no longer ask to sign in,
        # and signing out goes back to Setup's number step.
        java = ASSETS / 'main/java/com/hydro/reedance'
        account = (java / 'account/Account.kt').read_text()
        for token in ['interface AccountRepository', 'suspend fun requestCode(phone: String): OtpChallenge',
                      'suspend fun verify(challenge: OtpChallenge, code: String, inviteCode: String?): AccountSession',
                      'fun normalizeIranMobile(', 'Regex("9[0-49]\\\\d{8}")', '"0098"', 'fun normalizeInviteCode(', '"۰۱۲۳۴۵۶۷۸۹"']:
            self.assertIn(token, account)
        test = (java / 'account/LocalTestAccountRepository.kt').read_text()
        for token in ['override val isTest: Boolean get() = true', 'CODE_LENGTH = 5', 'VALID_MS = 120_000L', 'RESEND_MS = 60_000L',
                      'MAX_ATTEMPTS = 5', 'SecureRandom()', 'testCode = code', 'internal object AccountServices']:
            self.assertIn(token, test)
        for gone in ['requireSignIn', 'requestSignIn', 'AccountPrompt', 'fun finish(']:
            self.assertNotIn(gone, test)
        app = (java / 'ui/App.kt').read_text()
        # Without a server the session is never waited for (ServerFeatures.Account is false): the welcome is the only
        # thing before the app.
        for token in ['val needsSetup = !settings.onboardingComplete ||',
                      '(com.hydro.reedance.domain.ServerFeatures.Account && session == null)',
                      'LaunchedEffect(ready, needsSetup, signedOut) { if(ready && needsSetup && signedOut) setupOpen = true }',
                      'inSetup -> Setup(showWelcome = !settings.onboardingComplete) {', 'if(!settings.onboardingComplete) model.completeOnboarding()', 'AccountSync()']:
            self.assertIn(token, app)
        self.assertLess(app.index('inSetup -> Setup('), app.index('else -> MainShell('))
        setup = (java / 'ui/Setup.kt').read_text()
        for token in ['@Composable internal fun Setup(showWelcome: Boolean, onFinished: () -> Unit)',
                      'if(ServerFeatures.Account) AccountSignIn(onSignedIn = onFinished, intro = showWelcome)',
                      'else GuestWelcome(onFinished)']:
            self.assertIn(token, setup)
        ui = (java / 'ui/Account.kt').read_text()
        for token in ['@Composable internal fun AccountSignIn(onSignedIn: () -> Unit, intro: Boolean)', '@Composable internal fun AccountSync()',
                      '@Composable private fun SetupHeader(step: AccountStep, canGoBack: Boolean, onBack: () -> Unit, rise: Float, reveal: Float,',
                      'BackHandler(enabled = step == AccountStep.CODE) { back() }',
                      'SetupFieldLabel(tr("شمارهٔ موبایل", "Mobile number"), tr("الزامی", "Required"), required = true)',
                      'SetupFieldLabel(tr("کد دعوت", "Invite code"), tr("اختیاری", "Optional"), required = false)',
                      'Text(if(fa) "+۹۸" else "+98"', 'PhoneGrouping(persian = fa)', 'val shownDigits = if(fa) JalaliText.digits(digits, true) else digits', 'BasicTextField(shownDigits, onDigits', 'JalaliText.digits(test, fa)', 'KeyboardType.Phone', 'KeyboardType.NumberPassword', 'tr("ویرایش شماره", "Edit number")', 'tr("ارسال دوباره کد"',
                      'challenge.testCode?.let', 'PressButton(onClick', '@Composable internal fun AccountSettingsSection()', 'repository.signOut()']:
            self.assertIn(token, ui)
        for gone in ['AccountSheetHost', 'tr("انصراف", "Cancel"), fontWeight', 'inviteOpen', 'tr("کد دعوت دارم"']:
            self.assertNotIn(gone, ui)
        # The account is no longer inside Settings: it has its own tab after Learn (AccountTab.kt).
        self.assertNotIn('AccountSettingsSection()', (java / 'ui/Profile.kt').read_text())
        for name in ['SongDownloadScreen.kt', 'Song.kt', 'ReeViewCatalog.kt', 'Premium.kt', 'AccountTab.kt']:
            text = (java / 'ui' / name).read_text()
            self.assertNotIn('requireSignIn', text, name)
            self.assertNotIn('requestSignIn', text, name)
        # Getting a song just starts (no sign-in step); a Premium song without a subscription opens the Premium sheet.
        self.assertIn('premium && !subscribed -> openPremium()\n            bundled -> model.installBundledPackage(songId)\n            else -> model.installPackage(songId)',
                      (java / 'ui/SongDownloadScreen.kt').read_text())

    def test_app_runs_without_a_server_and_hides_what_needs_one(self):
        # The project's decision (2026-12): no backend for the first releases — content, covers and pack links ship in
        # the APK, and every release adds the new songs. Nothing is deleted: signing in, invitations, comments/likes
        # and buying Premium are built, and hidden behind one switch (domain/ServerFeatures.kt).
        main = ASSETS / 'main'
        java = main / 'java/com/hydro/reedance'
        flags = (java / 'domain/ServerFeatures.kt').read_text()
        for token in ['internal object ServerFeatures', 'const val Online = false',
                      'val Account: Boolean get() = Online', 'val Comments: Boolean get() = Online',
                      'val Invites: Boolean get() = Online', 'val PremiumPurchase: Boolean get() = Online']:
            self.assertIn(token, flags)
        # Comments: the asset switch is off, and the code refuses them whatever the asset says (a server-sent config
        # cannot switch them back on by itself).
        config = json.loads((main / 'assets/comments_config.json').read_text())
        self.assertFalse(config['enabled'])
        self.assertIn('com.hydro.reedance.domain.ServerFeatures.Comments && enabled',
                      (java / 'comments/CommentsConfig.kt').read_text())
        # The account is never asked for.
        app = (java / 'ui/App.kt').read_text()
        self.assertIn('(com.hydro.reedance.domain.ServerFeatures.Account && session == null)', app)
        setup = (java / 'ui/Setup.kt').read_text()
        self.assertIn('if(ServerFeatures.Account) AccountSignIn(onSignedIn = onFinished, intro = showWelcome)', setup)
        self.assertIn('else GuestWelcome(onFinished)', setup)
        self.assertIn('@Composable private fun GuestWelcome(onFinished: () -> Unit)', setup)
        # The account row (number, sign-out) and the invite code are hidden in the account tab; the invitation
        # section is hidden in the Premium sheet too.
        account_tab = (java / 'ui/AccountTab.kt').read_text()
        self.assertIn('if(com.hydro.reedance.domain.ServerFeatures.Account) AccountCard(session, repository)', account_tab)
        self.assertIn('if(com.hydro.reedance.domain.ServerFeatures.Invites) InviteCard(session, repository)', account_tab)
        self.assertIn('if(com.hydro.reedance.domain.ServerFeatures.Invites) InviteRewardSection()',
                      (java / 'ui/Premium.kt').read_text())
        # Hidden, not deleted: both are still here, and the screens that held them still compile against them.
        self.assertIn('@Composable internal fun AccountSignIn(onSignedIn: () -> Unit, intro: Boolean)',
                      (java / 'ui/Account.kt').read_text())
        self.assertIn('@Composable private fun InviteCard(', account_tab)
        self.assertIn('@Composable private fun AccountCard(', account_tab)

    def test_playback_pages_can_like_downloaded_content_with_its_count(self):
        # After downloading: like a song on its playback card, with the
        # count, sharing the download page's likes (same thread key, same repository).
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        controls = (ui / 'ContentLikeControls.kt').read_text()
        for token in ['@Composable internal fun rememberContentLikes(thread: CommentThread, publishedLikes: Int?): ContentLikeState',
                      'CommentServices.likes(context)', 'repository.setLiked(thread, !now.likedByMe)', '@Composable internal fun PlaybackLikeButton(',
                      '@Composable internal fun LikePill(', 'compactCount(it.count, fa)', 'stateDescription = stateText']:
            self.assertIn(token, controls)
        self.assertIn('val likes = rememberContentLikes(thread, publishedLikes)', (ui / 'SongDownloadScreen.kt').read_text())
        song = (ui / 'Song.kt').read_text()
        self.assertIn('val songLikes = rememberContentLikes(commentThread, song.get("likeCount")', song)
        self.assertIn('PlayerPanel(model, data, coverPath, song.s("coverUrl"), songLikes)', song)
        panel = song.split('@Composable private fun PlayerPanel(')[1].split('WaveSeekBar(')[0]
        self.assertIn('PlaybackLikeButton(likes)', panel)
        self.assertIn('private val PlayerCoverSize = 52.dp', song)  # the card keeps its size

    def test_uicons_vectors_and_reference_style(self):
        import xml.etree.ElementTree as ET
        provenance = load(ASSETS / 'main/assets/uicons-provenance.json')
        self.assertEqual('3.3.1', provenance['version'])
        self.assertEqual('Regular Rounded', provenance['style'])
        self.assertEqual('compass-alt', provenance['icons']['Explore']['glyph'])
        for icon in provenance['icons'].values():
            vector = ET.parse(ASSETS / ('main/res/drawable/' + icon['drawable'] + '.xml')).getroot()
            self.assertTrue(vector.find('path').attrib['{http://schemas.android.com/apk/res/android}pathData'])
        for path in (ASSETS / 'main/java/com/hydro/reedance/ui').glob('*.kt'):
            self.assertNotIn('Icons.Rounded', path.read_text())
        self.assertTrue((ASSETS / 'main/assets/Uicons-LICENSE.txt').is_file())

    def test_catalog_explore_search_and_lazy_offthread_covers(self):
        source = (ASSETS / 'main/java/com/hydro/reedance/ui/Catalog.kt').read_text()
        self.assertIn('if(!home) item(key = "filters"', source)
        self.assertIn('CatalogSearchField(query, { query = it }', source)
        self.assertIn('OutlinedTextField(\n        value = query, onValueChange = onQuery', (ASSETS / 'main/java/com/hydro/reedance/ui/SearchDismiss.kt').read_text())
        self.assertIn('LazyVerticalGrid', source)
        self.assertIn('withContext(Dispatchers.IO)', source)
        # The language flag comes from the shared language list.
        self.assertIn('targetLanguageOf(song.s("language"))?.emoji', source)
        self.assertIn('"🇬🇧"', (ASSETS / 'main/java/com/hydro/reedance/domain/TargetLanguages.kt').read_text())
        for name in ['estedad.ttf','estedad_bold.ttf','estedad_black.ttf','manrope_bold.ttf']:
            self.assertGreater((ASSETS / ('main/res/font/' + name)).stat().st_size, 10000)

    def test_only_one_splash_and_no_whole_page_transition(self):
        source = (ASSETS / 'main/java/com/hydro/reedance/ui/App.kt').read_text()
        # One system splash; the user asked for a second, in-app layer (BrandSplash) on launches after signing in.
        self.assertEqual(1, source.count('BrandSplash(ready = ready,'))
        self.assertNotIn('AnimatedContent(page', source)
        activity = (ASSETS / 'main/java/com/hydro/reedance/MainActivity.kt').read_text()
        self.assertEqual(1, activity.count('= installSplashScreen()'))
        self.assertIn('setKeepOnScreenCondition', activity)

    def test_navigation_filled_variants_are_distinct_and_valid(self):
        data = load(ASSETS / 'main/assets/uicons-provenance.json')['icons']
        for name in ['Home', 'Explore', 'Review', 'Library']:
            self.assertEqual('Solid Rounded', data[name+'Filled']['style'])
            normal = ASSETS / ('main/res/drawable/' + data[name]['drawable'] + '.xml')
            filled = ASSETS / ('main/res/drawable/' + data[name+'Filled']['drawable'] + '.xml')
            self.assertNotEqual(normal.read_bytes(), filled.read_bytes())

    def test_circle_flags_and_downloaded_filter(self):
        for code in ['gb','es','kr']:
            png = (ASSETS / ('main/res/drawable-nodpi/flag_' + code + '_circle.png')).read_bytes()
            self.assertEqual(b'\x89PNG\r\n\x1a\n', png[:8])
            self.assertEqual((192,192), struct.unpack('>II', png[16:24]))
            self.assertEqual(6, png[25])  # RGBA: transparent outside circular edge
        source = (ASSETS / 'main/java/com/hydro/reedance/ui/Catalog.kt').read_text()
        self.assertIn('3 -> s.s("id") in installedIds', source)
        self.assertIn('remember(catalog, targetLanguage, home, access, installedIds, query)', source)
        self.assertIn('.animateItem(', source)
        self.assertNotIn('"Playable"', source)
        for path in (ASSETS / 'main/java/com/hydro/reedance/ui').glob('*.kt'):
            self.assertNotIn('Uicons by Flaticon', path.read_text())

    def test_navigation_is_capsule_transparent_and_observes_scroll(self):
        nav = (ASSETS / 'main/java/com/hydro/reedance/ui/FloatingNavigation.kt').read_text()
        # A white card with a bump over the open tab, on a soft shadow; names hidden only in the compact (icons) form.
        self.assertIn('NavigationBarShape(rise, corner = 28.dp, bumpHalfWidth = 54.dp, position = position)', nav)
        self.assertIn('.shadow(8.dp, shape, clip = false)', nav)
        self.assertIn('if(!compact) Text(', nav)
        self.assertIn('if(active) destination.filled else destination.outline', nav)
        self.assertIn('val barHeight = if(compact) 52.dp else 64.dp', nav)
        app = (ASSETS / 'main/java/com/hydro/reedance/ui/App.kt').read_text()
        # The bar keeps its full form while content scrolls under it.
        self.assertIn('FloatingNavigation(barPage, compact = false,', app)
        self.assertIn('window.isNavigationBarContrastEnforced = false', app)
        self.assertIn('android.graphics.Color.TRANSPARENT', app)

    def test_global_press_feedback_without_ripple(self):
        theme = (ASSETS / 'main/java/com/hydro/reedance/ui/Theme.kt').read_text()
        self.assertIn('LocalIndication provides rememberPressFeedback()', theme)
        self.assertIn('LocalRippleConfiguration provides null', theme)
        feedback = (ASSETS / 'main/java/com/hydro/reedance/ui/PressFeedback.kt').read_text()
        for token in ['IndicationNodeFactory','PressInteraction.Release','PressInteraction.Cancel','PressFeedback(!reduced)']:
            self.assertIn(token, feedback)
        import re
        # A RadioButton with onClick = null is only a mark inside a selectable row (the row gets the press feedback).
        for path in (ASSETS / 'main/java/com/hydro/reedance/ui').glob('*.kt'):
            if path.name != 'PressFeedback.kt':
                text = re.sub(r'\bRadioButton\(selected = [^,()]+, onClick = null\)', '', path.read_text())
                self.assertIsNone(re.search(r'\b(?:Button|TextButton|OutlinedButton|IconButton|FilledIconButton|RadioButton|Switch|FilterChip)\(', text), str(path))
        nav = (ASSETS / 'main/java/com/hydro/reedance/ui/FloatingNavigation.kt').read_text()
        self.assertNotIn('secondaryContainer', nav)

    def test_overlay_navigation_and_splash_resources(self):
        import xml.etree.ElementTree as ET
        app = (ASSETS / 'main/java/com/hydro/reedance/ui/App.kt').read_text()
        self.assertIn('CompositionLocalProvider(LocalOverlayBottomInset provides padding.calculateBottomPadding())', app)
        self.assertNotIn('Box(Modifier.padding(padding)', app)
        # Profile is an independent page (no bar over it); the starter screen is gone. Explore is not: it is a tab.
        self.assertIn('page in listOf("quiz", "profile",', app)
        self.assertNotIn('page in listOf("explore",', app)
        for name in ['Catalog.kt','Library.kt']:
            self.assertIn('LocalOverlayBottomInset.current', (ASSETS / ('main/java/com/hydro/reedance/ui/' + name)).read_text())
        styles = ET.parse(ASSETS / 'main/res/values/styles.xml')
        items = {x.attrib['name']: x.text for x in styles.findall(".//style[@name='Theme.Reedance.Starting']/item")}
        self.assertEqual('@color/reedance_splash_background', items['windowSplashScreenBackground'])
        # A plain blue splash: no logo, no wordmark (the setup mascot is the first picture).
        self.assertEqual('@drawable/reedance_splash_blank', items['windowSplashScreenAnimatedIcon'])
        self.assertIn('@android:color/transparent', (ASSETS / 'main/res/drawable/reedance_splash_blank.xml').read_text())
        self.assertFalse((ASSETS / 'main/res/drawable-nodpi/reedance_splash_icon.png').exists())
        v31 = ET.parse(ASSETS / 'main/res/values-v31/styles.xml')
        items31 = {x.attrib['name']: x.text for x in v31.findall(".//style[@name='Theme.Reedance.Starting']/item")}
        self.assertEqual('@drawable/reedance_splash_blank', items31['windowSplashScreenAnimatedIcon'])
        self.assertNotIn('android:windowSplashScreenBrandingImage', items31)

    def test_long_learning_screens_are_lazy_and_nav_slot_is_stable(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        for name in ['Song.kt']:
            source = (ui / name).read_text()
            self.assertIn('LazyColumn(', source)
            # Word-detail sheets have their own bounded scroll; the main lesson stays lazy.
            main = source.split('    selectedWord?.let')[0] if name == 'Song.kt' else source
            self.assertNotIn('.verticalScroll(', main)
            self.assertIn('contentType =', source)
        song = (ui / 'Song.kt').read_text()
        self.assertIn('rememberLazyListState()', song)
        self.assertIn('SongArtwork(songId', song)
        self.assertIn('Modifier.size(40.dp).clip(CircleShape)', song)
        self.assertIn('itemsIndexed(lines, key = { _, line -> "lyric-${line.s("id")}" }, contentType = { _, _ -> "lyric" })', song)
        nav = (ui / 'FloatingNavigation.kt').read_text()
        # Five equal slots filling the bar's height: a slot never changes size when it opens.
        self.assertIn('Modifier.weight(1f).fillMaxHeight()', nav)
        self.assertIn('Slots never change width, so nothing jumps.', nav)

    def test_persistent_song_language_picker(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        header = (ui / 'SongLanguageSheet.kt').read_text()
        for token in ['ReedanceBottomSheet', 'Modifier.weight(1f)', 'selectableGroup()', 'verticalScroll(rememberScrollState())']:
            self.assertIn(token, header)
        self.assertIn('private val songLanguages = TARGET_LANGUAGES', header)
        languages = (ASSETS / 'main/java/com/hydro/reedance/domain/TargetLanguages.kt').read_text()
        for code in ['en', 'tr', 'es', 'ko', 'de', 'fr', 'ru']:
            self.assertIn('TargetLanguage("' + code + '"', languages)
        app = (ui / 'App.kt').read_text()
        self.assertIn('SettingsCard(targetLanguage, model::targetLanguage, openSettings)', (ui / 'AccountTab.kt').read_text(encoding='utf-8'))
        self.assertNotIn('LocalFaValue', app)
        self.assertNotIn('model.language(if', app)
        catalog = (ui / 'Catalog.kt').read_text()
        self.assertIn('s.s("language") == targetLanguage', catalog)
        self.assertNotIn('flag = R.drawable.flag_', catalog)
        self.assertNotIn('var language', catalog)
        settings = (ASSETS / 'main/java/com/hydro/reedance/data/Settings.kt').read_text()
        self.assertIn('val targetLanguage: String = "en"', settings)
        self.assertIn('stringPreferencesKey("target_language")', settings)
        self.assertIn('val languages = listOf("English", "فارسی")', (ui / 'Profile.kt').read_text())

    def test_premium_crown_is_filled_inline_without_background(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        source = (ui / 'Components.kt').read_text()
        title = source[source.index('@Composable fun SongTitle'):]
        self.assertIn('UiIcons.CrownFilled', title)
        self.assertIn('style.fontSize.toDp() * .9f', title)
        self.assertIn('if(premium)', title)
        self.assertLess(title.index('if(premium) AppIcon'), title.index('Text(title,'))
        self.assertNotIn('Surface(', title)
        self.assertNotIn('.background(', title)
        tile = (ui / 'Catalog.kt').read_text().split('@Composable internal fun SongTile')[1]
        self.assertNotIn('Alignment.TopEnd', tile)
        self.assertIn('SongTitle(', tile)
        import xml.etree.ElementTree as ET
        normal = (ASSETS / 'main/res/drawable/uicon_crown.xml').read_bytes()
        filled = (ASSETS / 'main/res/drawable/uicon_crown_filled.xml').read_bytes()
        self.assertNotEqual(normal, filled)
        ET.fromstring(filled)

    def test_home_latest_and_premium_learning_preview(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        catalog = (ui / 'Catalog.kt').read_text()
        self.assertIn('if(!home) item(key = "filters"', catalog)
        self.assertIn('when(if(home) 0 else access)', catalog)
        self.assertIn('if(home) latestSongs(it)', catalog)
        self.assertNotIn('UiIcons.Lock', catalog)
        self.assertIn('SongTitle(song.s("title"), premium = tilePremium(song))', catalog)
        song = (ui / 'Song.kt').read_text()
        # Every card of a locked Premium song is drawn locked, with the Premium note after the section (P10).
        for section in ['lyrics', 'grammar', 'vocabulary', 'sentences', 'notes']:
            self.assertIn('access.limit("' + section + '")', song)
        self.assertIn('if(index < access.limit("sentences")) content() else LockedLessonItem(onUnlock = unlock) { content() }', song)
        self.assertIn('if(all.size > access.limit("sentences")) item(key = "sentences-preview") { PremiumPreview() }', song)
        self.assertIn('if(open) content() else LockedLessonItem(onUnlock = unlock) { content() }', song)
        self.assertIn('if(notes.size > access.limit("notes")) item(key = "notes-preview") { PremiumPreview() }', song)
        self.assertIn('if(!access.locked) items(data.a("vocabularyTables")', song)
        premium = (ui / 'Premium.kt').read_text()
        self.assertIn('Modifier.blur(7.dp)', premium)
        self.assertNotIn('JsonObject', premium)  # never compose hidden lesson text/actions
        policy = (ASSETS / 'main/java/com/hydro/reedance/domain/ContentAccess.kt').read_text()
        # P10 (PREMIUM_ACCESS_ANDROID_FA.md §9.1): no free cards or lines in a locked pack.
        self.assertIn('fun limit(section: String): Int = if(locked) 0 else Int.MAX_VALUE', policy)
        self.assertIn('.take(40)', policy)

    def test_local_reminders_permissions_search_and_hearts(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        catalog = (ui / 'Catalog.kt').read_text()
        search = catalog[catalog.index('if(!home) item(key = "filters"'):catalog.index('fun songItems(')]
        self.assertIn('CatalogSearchField(query, { query = it }', search)
        self.assertIn('home || query.isBlank()', catalog)
        for name in ['Catalog.kt', 'Profile.kt']:
            self.assertIn('DeveloperCredit()', (ui / name).read_text())
        hearts = (ui / 'Hearts.kt').read_text()
        for token in ['positionInRoot()', 'Canvas(Modifier.matchParentSize())', 'origin.y - t *', 'job?.cancel()', 'if(reduced)']:
            self.assertIn(token, hearts)
        app = (ui / 'App.kt').read_text()
        self.assertIn('HeartOverlay {', app)
        self.assertIn('inSetup -> Setup(showWelcome = !settings.onboardingComplete)', app)
        manifest = (ASSETS / 'main/AndroidManifest.xml').read_text()
        for permission in ['WRITE_EXTERNAL_STORAGE', 'MANAGE_EXTERNAL_STORAGE', 'SCHEDULE_EXACT_ALARM']:
            self.assertNotIn(permission, manifest)
        # Phone songs (the music player): READ_MEDIA_AUDIO, and the old storage read only up to Android 12L.
        self.assertIn('<uses-permission android:name="android.permission.READ_MEDIA_AUDIO" />', manifest)
        self.assertEqual(1, manifest.count('READ_EXTERNAL_STORAGE'))
        self.assertIn('<uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE" android:maxSdkVersion="32" />', manifest)

    def test_learn_shows_the_word_books_as_wide_gradient_rows_and_the_rest_as_tiles(self):
        # Now in the account tab's look: the books are rows of one grouped card, the rest white tiles with colour badges.
        main = ASSETS / 'main'
        hub = (main / 'java/com/hydro/reedance/ui/StudyHub.kt').read_text()
        self.assertIn('private val bookRoutes = setOf(EssentialWordsRoute, Words1100Route, Words4000Route)', hub)
        screen = hub.split('@Composable internal fun StudyHubScreen(')[1].split('\n}\n')[0]
        self.assertIn('GroupedCard {', screen)
        self.assertIn('if(index > 0) GroupedDivider(StudyBookInset)', screen)
        self.assertIn('StudyBookRow(tile, bookSubtitle(tile.route, completed)) { open(tile.route) }', screen)
        self.assertIn('shown.filter { it.route !in bookRoutes }.chunked(2)', screen)
        self.assertIn('StudySectionTile(tile, Modifier.weight(1f).fillMaxHeight())', screen)
        row = hub.split('@Composable private fun StudyBookRow(')[1].split('\n}\n')[0]
        self.assertNotIn('Gradient', hub)
        self.assertNotIn('drawBehind', hub)
        self.assertIn('StudyBookIcon(tile)', row)
        self.assertIn('color = colors.onSurface, maxLines = 1', row)
        self.assertIn('AppIcon(UiIcons.ChevronForward, null', row)
        # The book icon is the account tab's flat badge in the book's colour (4000 stays red).
        self.assertIn('@Composable private fun StudyBookIcon(tile: StudyTile) = IconBadge(tile.backdrop, tile.color, 44.dp)', hub)
        tile = hub[hub.index('@Composable internal fun HubTile('):]
        for token in ['shape = GroupedCardShape, color = colors.surface', 'IconBadge(backdrop, color, 40.dp)', 'tint = color.copy(alpha = .09f)',
                      'if(hint.isNotEmpty()) Text(hint']:
            self.assertIn(token, tile)
        for token in ['StudyTile(SpellingRoute, UiIcons.Pencil, UiIcons.PencilFilled, UiTint.Indigo)', 'StudyTile("game", UiIcons.Game, UiIcons.GameFilled, UiTint.Purple)',
                      'StudyTile("library", UiIcons.Library, UiIcons.LibraryFilled, UiTint.Orange)', '"review" -> tr("مرور هوشمند با جعبه‌ها", "Smart review in boxes")']:
            self.assertIn(token, hub)
        # Subtitles count the book, then the lessons passed so far.
        for text in ['"${hubNumber(42)} درس · ${hubNumber(504)} واژه", "42 lessons · 504 words"',
                     '"${hubNumber(46)} هفته · ${hubNumber(1100)} واژه", "46 weeks · 1,100 words"',
                     '"${hubNumber(6)} کتاب · ${hubNumber(4000)} واژه", "6 books · 4,000 words"']:
            self.assertIn(text, hub)
        self.assertIn('if(active) value = withContext(Dispatchers.IO) { completedLessonsByBook(context) }', screen)
        words = (main / 'java/com/hydro/reedance/ui/EssentialWords.kt').read_text()
        self.assertIn('internal fun completedLessonsByBook(context: Context): Map<String, Int>', words)
        self.assertIn(".mapNotNull { vocabBookOf(it)?.key?.substringBefore('-') }", words)
        # The chevron is the Uicons glyph and flips with the layout direction.
        icons = load(main / 'assets/uicons-provenance.json')['icons']
        self.assertEqual(('angle-small-right', 'Regular Rounded'), (icons['ChevronForward']['glyph'], icons['ChevronForward']['style']))
        self.assertIn('val ChevronForward = R.drawable.uicon_chevron_forward', (main / 'java/com/hydro/reedance/ui/Icons.kt').read_text())
        chevron = (main / 'res/drawable/uicon_chevron_forward.xml').read_text()
        self.assertIn('android:autoMirrored="true"', chevron)
        self.assertIn('android:pathData="M', chevron)

    def test_home_pull_to_refresh_reloads_the_content(self):
        java = ASSETS / 'main/java/com/hydro/reedance'
        catalog = (java / 'ui/Catalog.kt').read_text()
        feed = catalog.split('@Composable private fun CatalogFeed(')[1].split('internal data class ExploreArtist')[0]
        self.assertIn('import androidx.compose.material3.pulltorefresh.PullToRefreshBox', catalog)
        self.assertIn('val refreshing by model.refreshing.collectAsStateWithLifecycle()', feed)
        self.assertIn('PullToRefreshBox(refreshing, model::refreshContent, Modifier.fillMaxSize(), state = refreshState,', feed)
        # The whole Home feed is inside the refresh box.
        self.assertLess(feed.index('PullToRefreshBox('), feed.index('LazyVerticalGrid(columns = GridCells.Fixed(2), state = grid'))
        model = (java / 'data/AppModel.kt').read_text()
        refresh = model.split('fun refreshContent() {')[1].split('\n    }\n')[0]
        for token in ['if(refreshing.value) return', 'content.syncRemote()', 'catalog.value = songs.await()',
                      'artists.value = registered.await()', 'contentRevision.value++', 'finally { refreshing.value = false }']:
            self.assertIn(token, refresh)
        self.assertIn('private const val MinRefreshMs = 700L', model)
        # The server hook: nothing to fetch in test mode; the place to download new content once the server exists.
        self.assertIn('suspend fun syncRemote(): Boolean = false', (java / 'data/LocalContentRepository.kt').read_text())
        # Home's films are read again after a refresh.
        self.assertIn('val revision by model.contentRevision.collectAsStateWithLifecycle()', (java / 'ui/HomeFilms.kt').read_text())

    def test_every_activity_is_locked_to_portrait(self):
        # The app never rotates, even with the phone's auto-rotate on: every activity is fixed to portrait.
        manifest = (ASSETS / 'main/AndroidManifest.xml').read_text()
        activities = re.findall(r'<activity\b[^>]*>', manifest)
        self.assertEqual(4, len(activities))
        for activity in activities:
            self.assertIn('android:screenOrientation="portrait"', activity)
        self.assertNotIn('requestedOrientation', ''.join(f.read_text() for f in (ASSETS / 'main/java').rglob('*.kt')))

    def test_learning_reminders_are_removed(self):
        source = ASSETS / 'main/java/com/hydro/reedance'
        manifest = (ASSETS / 'main/AndroidManifest.xml').read_text()
        self.assertNotIn('android.permission.POST_NOTIFICATIONS', manifest)
        self.assertFalse((source / 'notifications/LearningReminders.kt').exists())
        self.assertFalse((source / 'ui/PermissionSetup.kt').exists())
        self.assertNotIn('ReminderControls', (source / 'ui/Profile.kt').read_text())
        model = (source / 'data/AppModel.kt').read_text()
        # No build with reminders was ever published, so nothing scheduled by one needs retiring.
        self.assertNotIn('learning-reminder', model)
        self.assertNotIn('learning_reminders', model)

    def test_supplied_header_icon(self):
        # The header's brand (Drop's logo_typo_en / logo_typo_fa) went with the main header; the logo files stay in the
        # app with their provenance for later use.
        self.assertFalse((ASSETS / 'main/java/com/hydro/reedance/ui/MainHeader.kt').exists())
        provenance = load(ASSETS / 'main/assets/brand-icons-provenance.json')
        for name in ['en', 'fa']:
            png = (ASSETS / f'main/res/drawable-nodpi/reedance_typo_{name}.png').read_bytes()
            self.assertEqual(b'\x89PNG\r\n\x1a\n', png[:8])
            self.assertEqual(6, png[25])  # RGBA
            self.assertEqual(f'https://github.com/khodehydro/Drop/blob/main/logo_typo_{name}.png', provenance[f'logo_typo_{name}']['source'])
        # The mascot PNG stays for the share cards.
        self.assertTrue(provenance['ico_header']['source'].endswith('/ico_header.png'))
        self.assertTrue((ASSETS / 'main/res/drawable-nodpi/reedance_header.png').exists())

    def test_search_dismissal(self):
        source = ASSETS / 'main/java/com/hydro/reedance'
        search = (source / 'ui/SearchDismiss.kt').read_text()
        for token in ['BackHandler(session.focused)', 'PointerEventPass.Initial', '!session.bounds.contains', 'focus.clearFocus(force = true)', 'keyboard?.hide()']:
            self.assertIn(token, search)
        self.assertNotIn('.consume()', search)
        # The search fields live with the dismissal: the Explore catalog's (CatalogSearchField) and the Library's in
        # the app header (HeaderSearchField, HeaderSearch.kt), which reports its focus the same way.
        self.assertIn('CatalogSearchField(', (source / 'ui/Catalog.kt').read_text())
        self.assertIn('session.focused = it.isFocused', (source / 'ui/HeaderSearch.kt').read_text())
        self.assertIn('shape = InsetControlShape', search)
        self.assertIn('onFocusChanged', search)
        self.assertIn('KeyboardActions(onSearch = { session?.dismiss?.invoke() })', search)

    def test_cover_clips_every_draw_and_resets_resource_state(self):
        source = (ASSETS / 'main/java/com/hydro/reedance/ui/Catalog.kt').read_text()
        self.assertIn('onDrawWithContent { clipPath(outline)', source)
        self.assertIn('addRoundRect(RoundRect(', source)
        self.assertIn('if(resource == null) null else withContext', source)
        self.assertNotIn('if(value == null)', source)

    def test_home_pager_and_real_persian_activity_ledger(self):
        source = ASSETS / 'main/java/com/hydro/reedance'
        pager = (source / 'ui/HomePager.kt').read_text()
        # Home's banners (artwork pages; more slide once there are several). The old banner's Persian month grid is gone.
        for token in ['HorizontalPager(', 'rememberPagerState { pages.size }']:
            self.assertIn(token, pager)
        self.assertNotIn('currentPersianMonth', pager)
        activity = (source / 'data/ActivityRepository.kt').read_text()
        self.assertIn('ACTIVE_DAY_MILLIS = 120_000L', activity)
        self.assertIn('date.plusDays(1).atStartOfDay(zone)', activity)
        self.assertIn('preferencesDataStore("daily_activity")', activity)
        model = (source / 'data/AppModel.kt').read_text()
        self.assertIn('SystemClock.elapsedRealtime()', model)
        self.assertIn('if(completed) activity.complete()', model)
        self.assertIn('previous?.join()', model)
        main = (source / 'MainActivity.kt').read_text()
        self.assertIn('appModel.foregroundActivity(true)', main)
        self.assertIn('appModel.foregroundActivity(false)', main)

    def test_explore_magnifier(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        self.assertIn('leadingIcon = { AppIcon(UiIcons.Search, null, Modifier.size(20.dp)) }', (ui / 'SearchDismiss.kt').read_text())
        provenance = load(ASSETS / 'main/assets/uicons-provenance.json')
        self.assertEqual('search', provenance['icons']['Search']['glyph'])
        self.assertEqual('Regular Rounded', provenance['icons']['Search']['style'])

    def test_all_sheets_follow_active_theme_palette(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        sheet = (ui / 'ReedanceBottomSheet.kt').read_text()
        for token in ['val colors = MaterialTheme.colorScheme', 'if(colors.background.luminance() < .5f) colors.surfaceContainerLow else lerp(colors.surfaceContainerLow, colors.surface, .6f)', 'containerColor = sheetContainerColor(colors)', 'contentColor = colors.onSurface', 'color = colors.onSurfaceVariant', 'tonalElevation = 0.dp']:
            self.assertIn(token, sheet)
        for name in ['SongLanguageSheet.kt', 'LearningCards.kt']:
            source = (ui / name).read_text()
            self.assertIn('ReedanceBottomSheet(', source)
            self.assertNotIn('ModalBottomSheet(', source)
        self.assertNotIn('ModalBottomSheet(', (ui / 'Song.kt').read_text())

    def test_sheets_animate_before_removal_and_pause_background_motion(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        sheet = (ui / 'ReedanceBottomSheet.kt').read_text()
        for token in ['skipPartiallyExpanded = true', 'sheetState.hide()', 'if(!sheetState.isVisible)', 'afterHidden()', 'motion.overlays++', 'motion.overlays--', 'if(!closing)']:
            self.assertIn(token, sheet)
        self.assertLess(sheet.index('sheetState.hide()'), sheet.index('afterHidden()'))
        self.assertIn('dismissSheet { onLanguage(language.code) }', (ui / 'SongLanguageSheet.kt').read_text())

    def test_headers_have_consistent_opaque_background(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        theme = (ui / 'Theme.kt').read_text()
        header = theme[theme.index('@Composable internal fun HeaderSurface'):]
        for token in ['color = MaterialTheme.colorScheme.background', 'tonalElevation = 0.dp', 'shadowElevation = 0.dp']:
            self.assertIn(token, header)
        # The song page draws its own header; the app header leaves it out.
        self.assertIn('if(!onMainTab && !artistDetail && !songPage && !reeViewPage && !ownStudyHeader) {', (ui / 'App.kt').read_text())
        song = (ui / 'Song.kt').read_text()
        self.assertIn('HeaderSurface {', song)
        self.assertNotIn('shadowElevation = if(collapsed)', song)

    def test_coroutine_startup_and_observer_driven_playback(self):
        source = (ASSETS / 'main/java/com/hydro/reedance/data/AppModel.kt').read_text()
        # Start-up reads run concurrently and none of them can hold the splash (bounded waits, clean-up on its own).
        self.assertIn('val catalogTask = viewModelScope.launch {', source)
        self.assertIn('PackInstaller(app).recover()', source)
        self.assertIn('catalog.value = content.catalog()', source)
        self.assertIn('try { artists.value = content.artists() }', source)
        self.assertIn('combine(playing, position.subscriptionCount)', source)
        self.assertIn('delay(5_000); checkpoint', source)
        self.assertIn('Channel.CONFLATED', source)
        self.assertNotIn('delay(700)', source)
        self.assertIn('catch(cancelled: CancellationException) { throw cancelled }', source)
        self.assertIn('private var speech: Speech? = null', source)
        self.assertIn('private var controllerFuture: ListenableFuture<MediaController>? = null', source)
        song = (ASSETS / 'main/java/com/hydro/reedance/ui/Song.kt').read_text()
        song_screen = song[:song.index('@Composable private fun PlayerPanel')]
        self.assertNotIn('model.position.collectAsStateWithLifecycle()', song_screen)
        self.assertIn('model.activeLineId.collectAsStateWithLifecycle()', song_screen)

    def test_repository_keeps_file_and_cpu_work_off_main(self):
        source = (ASSETS / 'main/java/com/hydro/reedance/data/LocalContentRepository.kt').read_text()
        self.assertIn('Dispatchers.IO', source)
        self.assertIn('Dispatchers.Default', source)
        self.assertIn('withContext(cpu)', source)
        self.assertIn('withContext(io)', source)
        self.assertIn('require(file.length() <= 4 * 1024 * 1024)', source)
        self.assertNotIn('audio.readBytes()', source)
        speech = (ASSETS / 'main/java/com/hydro/reedance/media/Speech.kt').read_text()
        self.assertIn('suspend fun say', speech)
        self.assertIn('initialized.await()', speech)
        self.assertIn('withContext(Dispatchers.IO)', speech)
        quiz = (ASSETS / 'main/java/com/hydro/reedance/ui/Quiz.kt').read_text()
        self.assertIn('withContext(Dispatchers.Default)', quiz)

class ReeViewAssetTests(unittest.TestCase):
    # REEVIEW_ANDROID_FA.md §13: the bundled schema is Studio's self-contained copy, byte for byte, with nothing merged
    # in; the contract copy is the same file.
    SCHEMA = ASSETS / 'main/assets/reeview.schema.json'
    # sha256 of Studio 1.0.74's contracts/reeview.android.schema.json (reedance-desktop). A new Studio copy changes it.
    STUDIO_SHA256 = 'fced4c56770e623e115ac12774fe677e26bbb1d140ecec450c6c2fb02dfbc5fc'

    def test_schema_matches_contract_copy(self):
        self.assertEqual(self.SCHEMA.read_bytes(), (ROOT / 'contracts/reeview/reeview.android.schema.json').read_bytes())

    def test_schema_is_studios_copy(self):
        for path in [ROOT / 'contracts/reeview/reeview.android.schema.json', self.SCHEMA]:
            self.assertEqual(self.STUDIO_SHA256, hashlib.sha256(path.read_bytes()).hexdigest(), path)

    def test_fixture_film_is_valid(self):
        schema = load(self.SCHEMA)
        Draft202012Validator.check_schema(schema)
        errors = list(Draft202012Validator(schema).iter_errors(load(FIX / 'android-packs/reeview/reeview.v1.json')))
        self.assertEqual([], [e.message for e in errors])

    def test_schema_only_local_refs_and_no_format(self):
        refs, formats = [], []
        def walk(node):
            if isinstance(node, dict):
                for key, value in node.items():
                    if key == '$ref': refs.append(value)
                    if key == 'format': formats.append(value)
                    walk(value)
            elif isinstance(node, list):
                for value in node: walk(value)
        walk(load(self.SCHEMA))
        self.assertTrue(refs)
        self.assertEqual([], [r for r in refs if not r.startswith('#/$defs/')])
        self.assertEqual([], formats)

    def test_film_pages_cover_backdrop_comments_and_scene_pictures(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        catalog = (ui / 'ReeViewCatalog.kt').read_text()
        card = (ui / 'ReeViewCard.kt').read_text()
        visuals = (ui / 'ReeViewVisuals.kt').read_text()
        # The film's cover across the top of the film page and the scene page, fading into the background.
        for source in (catalog, card):
            self.assertIn('ReeViewBackdrop(film,', source)
            self.assertIn('ReeViewHeaderSurface(solid = !overCover)', source)
        self.assertIn('Brush.verticalGradient(', visuals)
        self.assertIn('background(Color.Black.copy(alpha =', visuals)  # the dark see-through layer over the cover
        # One discussion per film, on the film page and in its scenes; it can be switched off from the config.
        self.assertIn('CommentThread(CommentThreadKind.REEVIEW, it)', catalog)
        self.assertIn('LikesAndComments(social.likes', catalog)
        self.assertIn('CommentsPane(thread, Modifier.weight(1f), focusComposer = writeComment)', catalog)
        # Scene ⇄ discussion is swipeable (HorizontalPager) like the song page, kept in sync with the switch.
        for token in ['LessonSectionSwitch(sectionPager.targetPage, rememberCommentCount(thread)', 'if(thread != null) HorizontalPager(sectionPager,',
                      'pageNestedScrollConnection = rememberPagerHandoff(sectionPager)', 'snapshotFlow { sectionPager.settledPage }',
                      'sectionPager.animateScrollToPage(target)', 'CommentsPane(thread, Modifier.fillMaxSize())', '} else scenePage(Modifier.weight(1f))',
                      'BackHandler(discussion && LocalPageActive.current) { section = 0 }']:
            self.assertIn(token, card)
        # Next scene: beside the title, on the picture when the clip ends, in the pinned controller, and an up-next card.
        for token in ['NextScenePill(next)', 'ReeViewEndOverlay(play, next,', 'CompactVideoController(video, cardTitle, playVideo, next)',
                      'ReeViewUpNext(nextCard,']:
            self.assertIn(token, card)
        self.assertNotIn('AppIcon(UiIcons.Skip, tr("صحنهٔ بعد", "Next scene"), Modifier.size(20.dp))\n                    } else Spacer', card)
        # The scene list shows a picture of every scene, read small from its clip.
        self.assertIn('ReeViewSceneThumb(clip, frameMs,', catalog)
        self.assertIn('getScaledFrameAtTime(', visuals)

    def test_reeview_is_hidden_and_explore_takes_its_tab(self):
        # The user's request: the film-learning section (ReeView) is hidden — only hidden, never deleted — until a later
        # release unveils it, and the Explore fragment sits beside Home in its place.
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        flag = (ui / 'ReeViewVisibility.kt').read_text(encoding='utf-8')
        self.assertIn('internal const val ReeViewVisible = false', flag)
        for kept in ('ReeViewScreen', 'ReeViewHome', 'install/', 'turning this to `true`'):
            self.assertIn(kept, flag.lower() if kept == 'turning this to `true`' else flag)
        # The bar walks Player ⇄ Explore ⇄ Home ⇄ Learn ⇄ Account: Explore is in ReeView's slot and no tab shows ReeView.
        swipe = (ui / 'MainTabSwipe.kt').read_text(encoding='utf-8')
        self.assertIn(TAB_ROUTES, swipe)
        nav = (ui / 'FloatingNavigation.kt').read_text(encoding='utf-8')
        start = nav.split('val start = listOf(')[1].split('val end = listOf(')[0]
        self.assertIn('if(ReeViewVisible) Destination(ReeViewRoute, tr("ری‌ویو", "ReeView"), UiIcons.Film, UiIcons.FilmFilled)', start)
        self.assertIn('else Destination("explore", tr("کشف", "Explore"), UiIcons.Explore, UiIcons.ExploreFilled)', start)
        # Five slots: two before Home (the Player, and the one that is ReeView's or Explore's), Home itself and two
        # after it — so the bar always has five equal slots.
        self.assertEqual(3, start.count('Destination('))
        end = nav.split('val end = listOf(')[1].split('val destinations =')[0]
        self.assertEqual(2, end.count('Destination('))
        self.assertIn('Destination("home", tr("خانه", "Home"), UiIcons.Home, UiIcons.HomeFilled)', nav)
        self.assertIn('"explore" -> UiTint.Pink', nav)
        # Explore is a tab now: it keeps the bar and the swiping, and back from it returns to Home.
        app = (ui / 'App.kt').read_text(encoding='utf-8')
        self.assertNotIn('page in listOf("explore",', app)
        self.assertIn('"explore" -> "home"', app)
        self.assertIn('else if(artistDetail) { exploreArtistKey = null; exploreArtistDirect = false; navigate("home") }', app)
        self.assertIn('StatusBarWash { if(reeViewIndex < 0) 1f else', app)
        # Nothing else offers films: Home has no films section, Settings no ReeView questions, Premium no films row.
        catalog = (ui / 'Catalog.kt').read_text(encoding='utf-8')
        self.assertIn('val homeFilms = if(home && ReeViewVisible) rememberHomeFilms(model, targetLanguage) else emptyList()', catalog)
        faq = (ui / 'SettingsFaq.kt').read_text(encoding='utf-8')
        self.assertIn('FaqTopics.filter { it.key != "reeview" || ReeViewVisible }', faq)
        account = (ui / 'AccountTab.kt').read_text(encoding='utf-8')
        self.assertIn('if(ReeViewVisible) {', account)
        self.assertIn('UiIcons.FilmFilled, UiTint.Indigo', account)
        # Explore draws its own top edge now (the tab has no app header): its content starts below the status bar.
        self.assertIn('Column(Modifier.fillMaxSize().padding(top = LocalOverlayTopInset.current)) {', catalog)
        for name in ('uicon_explore.xml', 'uicon_explore_filled.xml'):
            self.assertTrue((ASSETS / 'main/res/drawable' / name).exists(), name)
        # The hidden page itself is untouched: its screen, home, catalog and player still branch from the route.
        self.assertIn('ReeViewRoute -> key(targetLanguage) { ReeViewDarkTheme {', app)
        for name in ('ReeViewHome.kt', 'ReeViewCatalog.kt', 'ReeViewCard.kt', 'ReeViewVisuals.kt'):
            self.assertTrue((ui / name).exists(), name)

    def test_reeview_is_a_main_tab_with_its_own_home(self):
        ui = ROOT / 'android/app/src/main/java/com/hydro/reedance/ui'
        swipe = (ui / 'MainTabSwipe.kt').read_text(encoding='utf-8')
        nav = (ui / 'FloatingNavigation.kt').read_text(encoding='utf-8')
        study = (ui / 'StudyHub.kt').read_text(encoding='utf-8')
        app = (ui / 'App.kt').read_text(encoding='utf-8')
        home = (ui / 'ReeViewHome.kt').read_text(encoding='utf-8')
        catalog = (ui / 'ReeViewCatalog.kt').read_text(encoding='utf-8')
        # ReeView's own slot in the bar and the pager, beside the Player, out of Learn; Home in the middle (the account
        # tab follows Learn). The slot is Explore's for now — ReeView is hidden, the switch gives it this slot back.
        self.assertIn(TAB_ROUTES, swipe)
        self.assertIn('if(ReeViewVisible) Destination(ReeViewRoute, tr("ری‌ویو", "ReeView"), UiIcons.Film, UiIcons.FilmFilled)', nav)
        self.assertNotIn('ReeViewRoute,', study.split('studySectionRoutes =')[1].split('\n\n')[0])
        self.assertNotIn('loadReeViewFilms', study)
        for name in ('uicon_film.xml', 'uicon_film_filled.xml'):
            self.assertTrue((ASSETS / 'main/res/drawable' / name).exists(), name)
        # The home runs under the app header; deeper pages hide the bar and stop tab swiping.
        self.assertIn('ReeViewScreen(model, targetLanguage, reeViewTopInset, onReeViewDepth, reeViewRequest, closeReeView, openPremium)', app)
        self.assertIn('val reeViewPage = page == ReeViewRoute && reeViewDeep', app)
        self.assertIn('BackHandler(deep && LocalPageActive.current)', catalog)
        for token in ('PosterCarousel(', 'FeaturedInfo(', 'PagerDots(', 'ContinueCard(', 'PosterCard(', 'openAll',
                      'ReeViewBackdrop(', 'تماشا', 'مشاهدهٔ همه'):
            self.assertIn(token, home)

    def test_home_has_a_films_section(self):
        ui = ROOT / 'android/app/src/main/java/com/hydro/reedance/ui'
        catalog = (ui / 'Catalog.kt').read_text(encoding='utf-8')
        films = (ui / 'HomeFilms.kt').read_text(encoding='utf-8')
        app = (ui / 'App.kt').read_text(encoding='utf-8')
        screen = (ui / 'ReeViewCatalog.kt').read_text(encoding='utf-8')
        feed = catalog.split('@Composable private fun CatalogFeed(')[1].split('internal data class ExploreArtist')[0]
        # After the banner, before the songs (which get their own section title).
        self.assertLess(feed.index('item(key = "hero"'), feed.index('item(key = "home-films"'))
        self.assertLess(feed.index('item(key = "home-films"'), feed.index('item(key = "home-songs-heading"'))
        self.assertLess(feed.index('item(key = "home-songs-heading"'), feed.index('songItems(filtered'))
        for token in ('fun rememberHomeFilms(', 'fun HomeFilmsSection(', 'fun HomeFilmCards(', 'fun HomeFilmCard(',
                      'ReeViewContinueCard(', 'یادگیری با فیلم', 'delay(6_000)'):
            self.assertIn(token, films)
        # A film opened from Home is a ReeView page; back returns to Home without sliding through the tabs.
        self.assertIn('var reeViewRequest by rememberSaveable', app)
        self.assertIn('if(slide && !jump) mainPager.animateScrollToPage(index) else mainPager.scrollToPage(index)', app)
        self.assertIn('cardId != null && fromHome == 2 -> leaveToHome()', screen)
        self.assertIn('movieId != null && fromHome != 0 -> leaveToHome()', screen)

    def test_scene_sentences_have_three_views_play_and_sheets(self):
        card = (ROOT / 'android/app/src/main/java/com/hydro/reedance/ui/ReeViewCard.kt').read_text(encoding='utf-8')
        # Word by word is the third view of the sentences (like a song's lyrics), not a tab.
        self.assertNotIn('TabTokens', card)
        self.assertNotIn('ReeViewTokenLine', card)
        for token in ('private const val LinesOriginal = 0', 'private const val LinesTranslation = 1', 'private const val LinesWordByWord = 2',
                      'ReeViewLinesModes(linesMode) { linesMode = it; settings.lines = it }',
                      # The sentence's own play button, a sheet for every word and one for the sentence.
                      'onPlay = { toggle(line) }', 'onToken = { openToken(line, it) }', 'fun ReeViewLineSheet(',
                      'addProperty("lemma", token.s("surface"))', 'یادگیری این جمله'):
            self.assertIn(token, card)
        # Listen-and-fill and every question tied to a sentence: the sentence from the clip (no song audio for films).
        quiz = (ROOT / 'android/app/src/main/java/com/hydro/reedance/ui/Quiz.kt').read_text(encoding='utf-8')
        self.assertEqual(3, quiz.count('if(questionAudio != null) questionAudio(entry)'))
        self.assertIn('questionAudio = { entry ->', card)
        # The sentence's slow play is the turtle (as on a song's lyric line), never a «آهسته» text button.
        self.assertIn('{ toggle(line) }) { slow(line) }', card)
        self.assertIn('onSlow = { slow(line) }', card)
        self.assertIn('AppIcon(UiIcons.Turtle, null', card)
        self.assertNotIn('tr("آهسته", "Slow")', card)

    def test_catalog_films_and_debug_catalog(self):
        # The release catalog lists the published films (Iyanu is film 01: dl.reedance.ir/reeview/01/01.rdpack and its
        # cover beside it, any image extension). Deterministic packs (Studio 1.0.72): a simple file name is replaced in
        # place on every release, and the version is only the one inside the pack (#40: no packageVersion). No hash is
        # listed anywhere; the size is optional and approximate.
        release = load(ASSETS / 'main/assets/reeview_catalog.json')
        self.assertEqual(1, release['schemaVersion'])
        ids = [f['movieId'] for f in release['films']]
        self.assertEqual(len(ids), len(set(ids)))
        for film in release['films']:
            self.assertRegex(film['movieId'], r'^[a-z]{2}-[a-z0-9]+(-[a-z0-9]+)*$')
            self.assertEqual(film['language'], film['movieId'].split('-')[0])
            self.assertIn(film['access'], ('free', 'paid'))
            self.assertRegex(film['packageUrl'], r'^https://dl[.]reedance[.]ir/reeview/[0-9]{2}/[0-9]{2}[.]rdpack$')
            self.assertRegex(film['coverUrl'], r'^https://dl[.]reedance[.]ir/reeview/[0-9]{2}/[0-9]{2}[.](?i:png|jpe?g|webp)$')
            self.assertEqual(film['packageUrl'].rsplit('.', 1)[0], film['coverUrl'].rsplit('.', 1)[0])
            self.assertNotIn('package' + 'Sha256', film)
            self.assertNotIn('packageVersion', film)
            self.assertTrue(film['titleFa'] and film['titleEn'] and film['summaryFa'] and film['cardCount'] > 0)
        iyanu = next(f for f in release['films'] if f['movieId'] == 'en-iyanu-the-war-of-twin-princes')
        self.assertEqual(('https://dl.reedance.ir/reeview/01/01.rdpack', 'free', 24),
            (iyanu['packageUrl'], iyanu['access'], iyanu['cardCount']))
        # The debug catalog replaces the release one in debug builds: every release film plus the fixture film.
        debug = load(ASSETS / 'debug/assets/reeview_catalog.json')
        self.assertEqual(release['films'], debug['films'][:len(release['films'])])
        film, = [f for f in debug['films'] if f['movieId'] == 'en-the-lighthouse-keeper']
        pack = FIX / 'android-packs/reeview/v000001.rdpack'
        self.assertNotIn('package' + 'Sha256', film)
        self.assertNotIn('packageVersion', film)
        self.assertEqual(film['packageSizeBytes'], pack.stat().st_size)
        self.assertNotIn('/COMMIT/', film['packageUrl'])
        self.assertTrue(film['packageUrl'].startswith('https://raw.githubusercontent.com/khodehydro/reedance-android/'))
        self.assertTrue(film['packageUrl'].endswith('/' + pack.name))

    def test_reeview_covers_are_allowed_on_the_cdn(self):
        source = (ASSETS / 'main/java/com/hydro/reedance/ui/CoverUrls.kt').read_text()
        self.assertIn('private val reeViewPath = Regex("/reeview/[0-9]{2}/[0-9]{2}$ext")', source)
        self.assertIn('url.encodedPath.matches(reeViewPath)', source)

    def test_lyrics_help_is_an_orange_tip_closed_for_good(self):
        # The user's call: the song page's help («روی واژه برای معنی، روی کارت برای نکات خط، …») sits in an orange
        # box like a tip, with a × that hides it for good. The same on a ReeView card's lines.
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        tip = (ui / 'DismissibleTip.kt').read_text()
        for token in ['getSharedPreferences("dismissed_tips", Context.MODE_PRIVATE)', 'prefs.edit().putBoolean(key, true).apply()',
                      'var shown by mutableStateOf(!prefs.dismissed(key))', 'fun close() { shown = false; prefs.dismiss(key) }',
                      'val orange = UiTint.Orange', 'AppIcon(UiIcons.Bulb, null', 'PressIconButton(onClose',
                      'AppIcon(UiIcons.Cross, tr("بستن راهنما", "Close tip")']:
            self.assertIn(token, tip)
        icons = load(ASSETS / 'main/assets/uicons-provenance.json')['icons']
        self.assertEqual(icons['Cross']['glyph'], 'cross-small')
        self.assertTrue((ASSETS / 'main/res/drawable/uicon_cross.xml').exists())
        self.assertIn('val Cross = R.drawable.uicon_cross', (ui / 'Icons.kt').read_text())
        song = (ui / 'Song.kt').read_text()
        # Closed: the item goes away (no empty gap in the list) and the lyric lines' list offset follows it.
        for token in ['val lyricTip = rememberTip(TipKeys.SongLyrics)', 'val lyricListOffset = if(lyricTip.shown) 3 else 2',
                      'if(lyricTip.shown) item(key = "lyric-help") {', 'TipBox(tipText, lyricTip::close, Modifier.animateItem(']:
            self.assertIn(token, song)
        self.assertNotIn('item(key = "lyric-help") { Text(', song)
        card = (ui / 'ReeViewCard.kt').read_text()
        for token in ['val linesTip = rememberTip(TipKeys.ReeViewLines)', 'AnimatedVisibility(linesTip.shown', 'linesTip::close)']:
            self.assertIn(token, card)

    def test_repeated_line_never_reaches_the_next_line(self):
        # The user's report: repeat played the line, a bit of the next one, then went back. The line now pauses right
        # at its end (a hair before it) and the breath between rounds is silence.
        model = (ASSETS / 'main/java/com/hydro/reedance/data/AppModel.kt').read_text()
        practice = model[model.index('fun practiceLine('):model.index('fun seek(ms: Long)')]
        for token in ['val stopAt = (end - LineStopLeadMs).coerceAtLeast(start + 250)', 'val precise = setLineStop(player, stopAt)',
                      'if(!playUntil(player, stopAt, precise)) break', 'if(slow) break\n                    delay(LineLoopGapMs)',
                      'setLineStop(player, LineStop.NONE)', 'delay((left / speed).toLong().coerceIn(4, 40))',
                      'player.sendCustomCommand(LineStop.command, LineStop.args(atMs))']:
            self.assertIn(token, practice)
        self.assertNotIn('delay(LineLoopGapMs); player.seekTo(start)', model)
        self.assertIn('const val LineStopLeadMs = 40L', model)
        # Then still not exact: the controller's position is an IPC estimate and its pause arrives late. The song's own
        # ExoPlayer now pauses itself at the stop (a PlayerMessage that stays armed for every round), and MP3 seeks
        # through an index so the line starts (and the position matches the sound) to the millisecond.
        media = ASSETS / 'main/java/com/hydro/reedance/media'
        stop = (media / 'LineStop.kt').read_text()
        for token in ['player.createMessage { _, _ -> player.pause() }', '.setLooper(player.applicationLooper)',
                      '.setPosition(player.currentMediaItemIndex, atMs)', '.setDeleteAfterDelivery(false)', 'message?.cancel()']:
            self.assertIn(token, stop)
        service = (media / 'PlaybackService.kt').read_text()
        for token in ['setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)', 'setMediaSourceFactory(DefaultMediaSourceFactory(this, extractors))',
                      'if(controller.packageName != packageName) return super.onConnect(session, controller)',
                      'DEFAULT_SESSION_COMMANDS.buildUpon().add(LineStop.command).build()',
                      'stopper.set(args.getLong(LineStop.KEY_AT, LineStop.NONE))',
                      'override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { stopper.clear() }']:
            self.assertIn(token, service)
        # The gap game's stop goes the same way.
        self.assertIn('if(at != armed) { precise = setLineStop(player, at ?: LineStop.NONE); armed = at }', model)
        # Still "it goes to the next line and back": the highlight runs LyricClock.LeadMs ahead of the sound, so it (and
        # the following list) jumped to the next line before the stop. While a line is practised the highlight stays on it.
        # And an endMs that runs into the next line is cut at the next line's start.
        self.assertIn('fun lineAt(ms: Long) = linePractice.value?.lineId?.takeIf { id -> lines.any { it.second == id } }', model)
        self.assertIn('linePractice.value = mode\n            activeLine.value = lineId', model)
        self.assertIn('val end = own?.let { if(next != null) minOf(it, next) else it } ?: next ?: (start + fallbackLengthMs)', model)
        gap = (ASSETS / 'main/java/com/hydro/reedance/domain/LyricGapGame.kt').read_text()
        self.assertIn('val end = own?.let { if(next != null) minOf(it, next) else it } ?: next ?: fallback', gap)

    def test_listen_and_say_game_plays_real_lines_and_scores_a_held_microphone(self):
        # The user's feature «گوش بده و بخون»: a line plays, the learner holds the microphone and says it back, the
        # offline recogniser scores it. Only the pack's echo.lineIds (ANDROID_PACKS_HANDOFF_FA.md §B9); singing sounds
        # (ooh, oh, na na na) are not words and are never asked for.
        root = ASSETS / 'main/java/com/hydro/reedance'
        domain = (root / 'domain/LyricEcho.kt').read_text()
        self.assertNotIn('EchoMinDistinctWords', domain)
        for token in ['val wanted = lesson.obj("echo").strings("lineIds").toSet()', 'if(words.isEmpty()) return@mapIndexedNotNull null',
                      '"ooh"', '"oh"', '"na"', '"la"', '"yeah"', 'private val sometimesVocables', 'if(word in sometimesVocables && (english || repeated)) return true',
                      'lyricLineEndMs(lyrics, index, fallback)',
                      'scoreSpeech(listOf(line.target), hypotheses.map { echoRealWords(it, locale).joinToString(" ") }, locale, EchoPassScore)']:
            self.assertIn(token, domain)
        speech = (root / 'speech/OfflineSpeech.kt').read_text()
        self.assertIn('if(release != null) launch { release.first { it }; runCatching { recognizer.stopListening() } }', speech)
        model = (root / 'data/AppModel.kt').read_text()
        echo = model[model.index('fun playEchoLine('):model.index('private fun setLineStop(')]
        for token in ['val precise = setLineStop(player, stopAt)', 'heard = playUntil(player, stopAt, precise)', 'setLineStop(player, LineStop.NONE)',
                      'if(heard) onEnd()']:
            self.assertIn(token, echo)
        sheet = (root / 'ui/LyricEchoSheet.kt').read_text()
        for token in ['tr("گوش بده و بخون", "Listen and say")', 'detectTapGestures(onPress = {', 'tryAwaitRelease()',
                      'OfflineSpeech.listen(context, language, released)', 'permission.launch(Manifest.permission.RECORD_AUDIO)',
                      'model.playEchoLine(songId, current.startMs, current.endMs, slow)', 'LaunchedEffect(game.index) { if(stillActive && line != null) listen() }',
                      'BackHandler(enabled = playingGame, onBack = toStart)', 'UiIcons.Turtle']:
            self.assertIn(token, sheet)
        song = (root / 'ui/Song.kt').read_text()
        # Without the song's audio (removed, part C) the entry stays and downloads it (ANDROID_PACKS_HANDOFF_FA.md §B8/§B9).
        # A locked Premium song (P10) opens neither game: the lock comes first, then the missing audio.
        self.assertIn('val gamesNeedAudio = !features.songAudio && !access.locked', song)
        self.assertIn('EchoGameEntry(gamesNeedAudio) {', song)
        self.assertIn('GapGameEntry(gamesNeedAudio) {', song)
        self.assertEqual(2, song.count('access.locked -> subscriptionInfo = true'))
        self.assertIn('features.songAudio -> { model.pause(); showEchoGame = true }', song)
        self.assertIn('LyricEchoSheet(model, lesson) { showEchoGame = false }', song)

if __name__ == '__main__': unittest.main(verbosity=2)
