"""Host-side asset/schema checks; NOT a substitute for compiling or running Kotlin."""
import hashlib
import json
import pathlib
import re
import unittest
import wave
import zipfile
import io
import base64
import struct
from jsonschema import Draft202012Validator
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey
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

class AssetTests(unittest.TestCase):
    def test_directory_sync_uses_public_android_sdk_and_checks_descriptor(self):
        # Source regression guard only; native compilation/device fsync need Android CI.
        source = (ASSETS / 'main/java/com/hydro/reedance/install/PackInstaller.kt').read_text()
        self.assertNotIn('OsConstants.O_DIRECTORY', source)
        self.assertIn('Os.open(directory.path, android.system.OsConstants.O_RDONLY, 0)', source)
        self.assertIn('OsConstants.S_ISDIR(android.system.Os.fstat(fd).st_mode)', source)
        self.assertIn('android.system.Os.fsync(fd)', source)
        self.assertIn('finally { android.system.Os.close(fd) }', source)

    def test_desktop_password_vectors_and_authenticated_container(self):
        import unicodedata
        data = load(ASSETS / 'test/resources/password-v1.json')
        whitespace = ''.join(chr(c) for c in [9,10,11,12,13,32,160,5760,*range(8192,8203),8232,8233,8239,8287,12288,65279])
        keys = []
        for vector in data['vectors']:
            normalized = unicodedata.normalize('NFKC', vector['password']).strip(whitespace)
            key = hashlib.pbkdf2_hmac('sha256', normalized.encode(), b'reedance-pack-v1', 200000, 32)
            self.assertEqual(key.hex(), vector['key'])
            keys.append(key)
        pack = bytes.fromhex(data['packHex'])
        self.assertEqual(hashlib.sha256(pack).hexdigest(), data['packSha256'])
        length = pack[8]; header = pack[:29 + length]
        self.assertEqual(pack[9:9+length], b'enc-main')
        self.assertEqual(AESGCM(keys[0]).decrypt(header[9+length:21+length], pack[len(header):], header).hex(), data['plaintextHex'])
        from cryptography.exceptions import InvalidTag
        with self.assertRaises(InvalidTag):
            AESGCM(keys[1]).decrypt(header[9+length:21+length], pack[len(header):], header)

    def test_password_storage_and_local_import_remain_distinct_from_signed_downloads(self):
        install = (ASSETS / 'main/java/com/hydro/reedance/install/PackInstaller.kt').read_text()
        self.assertNotIn('config.obj("aesKeys")', install)
        self.assertIn('PackVerifier.manifest(', install)
        self.assertIn('if(!local) dao.saveSeen(', install)
        self.assertIn('Local imports cannot replace a signed publisher installation', install)
        self.assertIn('validateAndActivate(stage, zip, payload, expectedSong, expectedLanguage, null, progress)', install)
        storage = (ASSETS / 'main/java/com/hydro/reedance/install/PackKeyStore.kt').read_text()
        self.assertIn('AndroidKeyStore', storage)
        self.assertIn('cipher.doFinal(key)', storage)
        self.assertNotIn('putString("password"', storage)
        ui = (ASSETS / 'main/java/com/hydro/reedance/ui/PackControls.kt').read_text()
        self.assertNotIn('rememberSaveable', ui.split('@Composable fun PackControls')[1])
        self.assertIn('PasswordVisualTransformation()', ui)

    def test_bundled_gulum_export_matches_pinned_index_and_manifest(self):
        index = load(ASSETS / 'main/assets/bundled_packs.json')['gulum-2']
        root = ASSETS / 'main/assets/packs/gulum-2'
        envelope = load(root / 'latest.json')
        payload = json.loads(b64(envelope['payload']))
        spec = payload['package']
        self.assertEqual((payload['songId'], payload['targetLanguage'], payload['contentVersionCode']), ('gulum-2', 'tr', 2))
        self.assertEqual(spec['encryptionKeyId'], 'enc-main')
        self.assertEqual(index['fileName'], spec['fileName'])
        pack = (root / spec['fileName']).read_bytes()
        self.assertEqual(len(pack), spec['sizeBytes'])
        self.assertEqual(len(pack), index['sizeBytes'])
        self.assertEqual(hashlib.sha256(pack).hexdigest(), spec['sha256'])
        self.assertEqual(index['sha256'], spec['sha256'])
        self.assertEqual(pack[:8], b'RDPACK1\0')
        key_len = pack[8]
        self.assertEqual(pack[9:9+key_len], b'enc-main')
        plain_len = struct.unpack('>Q', pack[21+key_len:29+key_len])[0]
        self.assertEqual(len(pack), 29 + key_len + plain_len + 16)
        self.assertEqual((root / 'latest.json').read_bytes(), (root / 'manifests' / spec['fileName'].replace('.rdpack', '.json')).read_bytes())
        self.assertEqual(len(b64(envelope['signature'])), 64)  # Shape only, not signature verification.
        song = next(s for s in load(ASSETS / 'main/assets/catalog_preview.json') if s['id'] == 'gulum-2')
        self.assertTrue(song['bundledPack'])
        self.assertEqual(song['language'], 'tr')
        installer = (ASSETS / 'main/java/com/hydro/reedance/install/PackInstaller.kt').read_text()
        self.assertIn('context.assets.open("packs/$song/$name")', installer)
        self.assertIn('song, language, progress)', installer)

    def test_mini_player_tracks_active_media_and_uses_solid_white_controls(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        shell = (ui / 'App.kt').read_text()
        mini = (ui / 'MiniPlayer.kt').read_text()
        model = (ASSETS / 'main/java/com/hydro/reedance/data/AppModel.kt').read_text()
        self.assertIn('model.activePlayback.collectAsStateWithLifecycle()', shell)
        self.assertIn('songId = active.songId; navigate("song")', shell)
        self.assertIn('model::toggleActivePlayback', shell)
        mini_toggle = model.split('fun toggleActivePlayback()')[1].split('fun preparePlayback()')[0]
        self.assertNotIn('prepareMedia()', mini_toggle)
        self.assertNotIn('lesson.value', mini_toggle)
        self.assertIn('color = MaterialTheme.colorScheme.surfaceContainerLowest', mini)
        self.assertNotIn('BannerGradient(', mini)
        gradient = (ui / 'BannerGradient.kt').read_text()
        self.assertIn('MIDNIGHT_FLUID_SHADER', gradient)
        self.assertNotIn('seconds * if(palette == FluidPalette.Midnight) .35f', gradient)
        self.assertIn('position.x / resolution.x - 0.5', gradient)
        self.assertIn('float t = time * 0.30', gradient)
        self.assertIn('val drift = if(midnight) .55f else .14f', gradient)
        self.assertIn('if(palette == FluidPalette.Midnight) 66_000_000L', gradient)
        self.assertIn('contentColor = MaterialTheme.colorScheme.onSurface', mini)
        self.assertIn('UiIcons.PauseFilled else UiIcons.PlayFilled', mini)
        self.assertIn('Modifier.size(18.dp)', mini)
        self.assertIn('Modifier.size(32.dp).clip(CircleShape)', mini)
        self.assertIn('song.title', mini)
        self.assertIn('UiIcons.CoffeeFilled', mini)
        self.assertIn('if(shareDialog) ShareAppDialog', mini)
        self.assertIn('Intent.ACTION_SEND', mini)
        self.assertIn('withContext(Dispatchers.IO)', mini)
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
        self.assertIn('PlayerPanel(model, data, coverPath, song.s("coverUrl"))', song)
        nav = (ui / 'FloatingNavigation.kt').read_text()
        self.assertIn('color = Color(0xFF0A2EFE), contentColor = Color.White', nav)
        self.assertIn('val tint = Color.White', nav)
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
        palette = source.split('internal val CharcoalDarkColors = darkColorScheme(')[1].split('@Composable fun tr')[0]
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
        self.assertIn('else lightColorScheme(primary = Blue, background = Paper, surface = Color.White', source)

    def test_header_wordmark_uses_real_estedad_black_and_navigation_avoids_fullscreen_alpha(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        theme = (ui / 'Theme.kt').read_text()
        header = (ui / 'MainHeader.kt').read_text()
        self.assertIn('BrandFont = FontFamily(Font(R.font.estedad_black, FontWeight.Black))', theme)
        self.assertIn('fontFamily = BrandFont, fontWeight = FontWeight.Black', header)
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
        self.assertIn('BannerGradient(', full)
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
        self.assertEqual({'gulum-2', 'leke', 'selena-gomez-a-year-without-rain', 'selena-gomez-come-get-it', 'selena-gomez-it-ain-t-me-with-selena-gomez', 'selena-gomez-kill-em-with-kindness', 'selena-gomez-let-me-get-me', 'selena-gomez-look-at-her-now'}, {song['id'] for song in catalog})
        self.assertTrue(all(not song.get('demo') and not song.get('bundledPack') for song in catalog))
        for song in catalog:
            source = distribution[song['id']]
            self.assertNotIn('manifestAsset', source)
            if 'manifestUrl' in source:
                self.assertTrue(source['manifestUrl'].startswith('https://'))
            else:
                self.assertTrue(source['packageUrl'].startswith('https://'))
        self.assertTrue(next(song for song in catalog if song['id'] == 'leke')['coverUrl'].startswith('https://'))
        for variant in ['main', 'debug', 'release']:
            assets = ASSETS / variant / 'assets'
            self.assertFalse((assets / 'demo_lesson.json').exists())
            self.assertFalse((assets / 'midnight-avenue-demo.wav').exists())
        for file in (ASSETS / 'main/java').rglob('*.kt'):
            text = file.read_text()
            self.assertNotIn('installDemo', text)
            self.assertNotIn('restoreDemo', text)
            self.assertNotIn('midnight-avenue', text)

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
                for key in ['vocabularyCount', 'grammarCount', 'idiomCount', 'sentenceCount', 'questionCount']:
                    self.assertIsInstance(entry[key], int)
                    self.assertGreater(entry[key], 0)
                self.assertIs(True, entry['hasStory'])
                artists = load(ASSETS / 'main/assets/artists.json')['artists']
                self.assertIn(entry['artist'], [artist['name'] for artist in artists])
                base = 'https://dl.reedance.ir/songs/en/01/%02d/%02d' % (number, number)
                # The cover may be any image format; only the path (without extension) is fixed.
                self.assertRegex(entry['coverUrl'], '^' + re.escape(base) + r'[.](?i:png|jpe?g|webp|gif|bmp|hei[cf]|avif)$')
                self.assertEqual({'language': 'en', 'packageUrl': base + '.rdpack'}, distribution['songs'][song])
        direct = (ASSETS / 'main/java/com/hydro/reedance/install/DirectSongPack.kt').read_text()
        for token in ['private val fixed = Regex("^[a-z0-9][a-z0-9_-]{0,63}\\\\.rdpack$")', 'fun version(lesson: JsonObject, nameVersion: Int?, catalogVersion: Int? = null): Int',
                      'nameVersion ?: 1']:
            self.assertIn(token, direct)
        installer = (ASSETS / 'main/java/com/hydro/reedance/install/PackInstaller.kt').read_text()
        self.assertIn('DirectSongPack.version(lesson, payload.get("contentVersionCode")?.asInt, payload.get("catalogVersion")?.asInt))', installer)
        self.assertIn('require(name.sha256 == null || sha256 == name.sha256)', installer)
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
        self.assertIn('if(expanded) Modifier.weight(1f)', tabs)
        self.assertIn('if(expanded) Modifier.fillMaxWidth() else Modifier.horizontalScroll', tabs)

    def test_connected_lesson_tabs_include_quiz_without_separate_button(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        song = (ui / 'Song.kt').read_text()
        self.assertNotIn('item(key = "quiz")', song)
        self.assertNotIn('item(key = "lyric-mode")', song)
        tabs = (ui / 'LessonTabs.kt').read_text()
        self.assertIn('if(index == 4) onQuiz() else onTab(index)', tabs)
        self.assertIn('if(tab == 0) Canvas', tabs)
        self.assertIn('cubicTo(', tabs)
        self.assertIn('if(rtl) size.width - x else x', tabs)
        self.assertIn('if(LocalReducedMotion.current) 0 else 260', tabs)

    def test_review_migration_preserves_progress_and_separates_duplicate_lexemes(self):
        import sqlite3, re
        source = (ASSETS / 'main/java/com/hydro/reedance/data/Database.kt').read_text()
        db = sqlite3.connect(':memory:')
        db.executescript("""
            CREATE TABLE ReviewCard(lexemeId TEXT PRIMARY KEY, stage INTEGER, dueAt INTEGER, savedAt INTEGER);
            CREATE TABLE Bookmark(songId TEXT, itemType TEXT, itemId TEXT);
            INSERT INTO ReviewCard VALUES ('same', 3, 1234, 56), ('orphan', 2, 444, 55);
            INSERT INTO Bookmark VALUES ('turkish', 'vocabulary', 'same'), ('english', 'vocabulary', 'same');
        """)
        migration = source.split('override fun migrate(')[1].split('@Volatile')[0]
        for sql in re.findall(r'db.execSQL\("([^"\n]+)"\)', migration): db.execute(sql)
        self.assertEqual([('english', 'same', 3), ('turkish', 'same', 3), ('', 'orphan', 2)],
            db.execute('SELECT songId, lexemeId, stage FROM ReviewCard ORDER BY lexemeId DESC, songId').fetchall())
        db.execute("UPDATE ReviewCard SET stage=5 WHERE songId='turkish'")
        self.assertEqual(3, db.execute("SELECT stage FROM ReviewCard WHERE songId='english'").fetchone()[0])
        self.assertIn('addMigrations(MIGRATION_1_2)', source)

    def test_language_scoped_learning_and_written_pronunciations(self):
        model = (ASSETS / 'main/java/com/hydro/reedance/data/AppModel.kt').read_text()
        self.assertIn('it.s("language") == prefs.targetLanguage', model)
        for token in ['combine(dao.bookmarks(), languageSongIds)', 'combine(dao.reviews(), languageSongIds)', 'combine(dao.results(), languageSongIds)', 'dao.review(card.lexemeId, card.songId)']:
            self.assertIn(token, model)
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        library = (ui / 'Library.kt').read_text()
        self.assertIn('model.lessonForReview(it.songId)', library)
        self.assertIn('model.libraryItem(mark)', (ui / 'LibraryBookmarkCard.kt').read_text())
        self.assertIn('model.removeBookmark(mark)', (ui / 'LibraryBookmarkCard.kt').read_text())
        for name in ['Song.kt', 'Starter.kt', 'Quiz.kt', 'Components.kt']:
            self.assertNotIn('model.speak', (ui / name).read_text())
        extra = (ui / 'SongLearningExtras.kt').read_text()
        self.assertIn('.filter { it.isNotBlank() }.distinct()', extra)
        self.assertIn('SongQuizInvitation(openQuiz)', (ui / 'Song.kt').read_text())

    def test_practice_choices_submit_on_tap_and_only_errors_wait_for_continue(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        quiz = (ui / 'Quiz.kt').read_text()
        self.assertIn('PracticeChoices(q, answer.singleOrNull(), checked, busy) { submit(listOf(it)) }', quiz)
        self.assertIn('if(!busy && checked == null && complete(q, submitted))', quiz)
        self.assertIn('if(q.s("type") != "choice") Action', quiz)
        self.assertIn('if(!checked!!.correct) Action', quiz)
        effect = quiz.split('LaunchedEffect(index, checked, data, review)')[1].split('    Column')[0]
        self.assertIn('if(result.correct && index < questions.size)', effect)
        self.assertIn('delay(850)', effect)
        self.assertIn('index++', effect)
        choices = (ui / 'PracticeChoices.kt').read_text()
        for token in ['id == question.s("correctId")', 'id == selected && !correct', 'Color(0xFF176B3A)', 'Color(0xFFA82232)', 'disabledContainerColor = background', 'disabledContentColor = foreground', 'enabled = result == null && !busy', 'stateDescription = state']:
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
        self.assertIn('"order" -> SentenceOrder(q, answer, checked, busy)', quiz)
        self.assertNotIn('Reset order', quiz)
        self.assertIn('typingSentenceMeaning(q, data, fa)', quiz)
        self.assertIn('RoundedCornerShape(18.dp), singleLine = true', (ui / 'LearningText.kt').read_text())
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
        for name in ['Song', 'Quiz', 'Starter', 'Components', 'LyricLine', 'Library', 'MatchBoard', 'PracticeChoices', 'SongLearningExtras']:
            source = (ui / (name + '.kt')).read_text()
            self.assertIn('val fa = LearningLanguage.persian', source)
            # Song question wording follows the app language (with a Fa/En switch); meanings stay Persian.
            if name not in ('Quiz', 'PracticeChoices'):
                self.assertNotIn('LocalFa.current', source)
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
        self.assertIn('LearningCell(cell.cell(fa)', components)
        self.assertIn('textDirection = TextDirection.Ltr, textAlign =', components)
        quiz = (ui / 'Quiz.kt').read_text()
        self.assertIn('PersianText(q.questionText("prompt", wording)', quiz)
        self.assertIn('q.questionText("explanation", if(q.s("type") == "match") fa else wording)', quiz)
        self.assertIn('"typing" -> PracticeTypingField(', quiz)
        self.assertIn('PersianText(text, Modifier.weight(1f), color = foreground)', (ui / 'PracticeChoices.kt').read_text())

    def test_song_question_cards_follow_app_language_with_reetalk_switch(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        quiz = (ui / 'Quiz.kt').read_text()
        for token in ['val appPersian = LocalFa.current',
                      'var languageOverride by remember(index, appPersian) { mutableStateOf<Boolean?>(null) }',
                      'val wording = questionPersian(q, languageOverride ?: appPersian)',
                      'if(bilingual) QuestionLanguageSwitch(wording, onLanguage)', 'bilingual = bilingualQuestion(q), wording = wording,',
                      'q.questionText("skill", wording)',
                      'prompt = q.questionText("prompt", wording)', 'PersianText(prompt, style = (if(prompt.length <= 60) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge)',
                      'PracticeChoices(q, optionOrder, answer.singleOrNull(), checked, busy, persian = wording)',
                      'CompositionLocalProvider(LocalReeTalkTextAlignment provides true)']:
            self.assertIn(token, quiz)
        # Grading and match/order meanings keep the Persian teaching language.
        self.assertIn('grade(q, submitted, data.s("locale"), if(fa) "fa" else "en")', quiz)
        choices = (ui / 'PracticeChoices.kt').read_text()
        self.assertIn('persian: Boolean = LearningLanguage.persian', choices)
        self.assertIn('option.s(if(fa) "fa" else "en").ifBlank { option.s("fa") }', choices)
        self.assertIn('learningCellRtl(text)', choices)

    def test_learning_cards_have_theme_aware_sections_and_shared_word_sheet(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        cards = (ui / 'LearningCards.kt').read_text()
        for token in ['fun WordLearningContent(', 'fun PhraseLearningContent(', 'LearningSection("معنی", accent = true)', 'LearningSection("تلفظ نوشتاری")', 'LearningSection("مثال در جمله")', 'LearningSection("کاربرد")', 'colors.secondaryContainer', 'colors.surfaceContainerLow', 'HorizontalDivider(', 'it.isNotBlank()']:
            self.assertIn(token, cards)
        self.assertNotIn('Color(0x', cards)
        song = (ui / 'Song.kt').read_text()
        self.assertIn('WordLearningContent(word, showTables = !access.preview', song)
        self.assertIn('SongWordLearningSheet(model, lesson, word', song)
        self.assertIn('WordLearningContent(word, showTables = !access.preview', cards)
        self.assertIn('PhraseLearningContent(item)', song)
        self.assertIn('ShareableSaveAction(model, data, word, "vocabulary", word.s("lexemeId"), !access.preview)', song)

    def test_home_banners_open_songs_and_reetalk_seasons(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        res = ASSETS / 'main/res/drawable-nodpi'
        for name in ['home_banner_songs', 'home_banner_reetalk']:
            data = (res / (name + '.webp')).read_bytes()[:30]
            # Lossy WebP (VP8): 14-bit width and height follow the frame tag and start code.
            self.assertEqual(b'VP8 ', data[12:16])
            width = int.from_bytes(data[26:28], 'little') & 0x3FFF
            height = int.from_bytes(data[28:30], 'little') & 0x3FFF
            self.assertAlmostEqual(width / height, 0.8, places=2)
        self.assertFalse((res / 'reetalk_home_cafe.webp').exists())
        pager = (ui / 'HomePager.kt').read_text()
        for token in ['fun HomePager(openSongs: () -> Unit, openReeTalk: (() -> Unit)?)',
                      'HomeBanner("songs", R.drawable.home_banner_songs', 'HomeBanner("reetalk", R.drawable.home_banner_reetalk',
                      'kotlin.math.ceil(width * bannerHeightPerWidth)', 'Surface(onClick = banner.open']:
            self.assertIn(token, pager)
        catalog = (ui / 'Catalog.kt').read_text()
        self.assertIn('val openSongs = { onArtist(null); explorePager.requestScrollToPage(0); explore() }', catalog)
        self.assertIn('HomePager(openSongs, if(reeTalkTopics.isNotEmpty()) ({ openDialogues(-1) }) else null)', catalog)

    def test_story_reader_remembers_only_text_size_and_paper(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        prefs = (ui / 'StoryReaderPrefs.kt').read_text()
        for token in ['getSharedPreferences("story_reader"', 'prefs.getInt(FONT, 1).coerceIn(0, 2)', 'prefs.getInt(PAPER, 0).coerceIn(0, 2)']:
            self.assertIn(token, prefs)
        story = (ui / 'SongStory.kt').read_text()
        for token in ['mutableIntStateOf(readerPrefs.paperIndex)', 'mutableIntStateOf(readerPrefs.fontIndex)',
                      'LaunchedEffect(fontIndex, paperIndex) { readerPrefs.save(fontIndex, paperIndex) }',
                      'var meaningMode by rememberSaveable { mutableIntStateOf(0) }', 'var speedIndex by rememberSaveable { mutableIntStateOf(1) }']:
            self.assertIn(token, story)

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
        start = model[model.index('Nothing slow may hold the splash'):model.index('finally { ready.value = true }')]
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
                      'val Notes = UiTint.Teal', 'val Voices = UiTint.Orange', 'fun tabColor(option: PillOption, index: Int)',
                      'if(active) tint else idle', 'if(active) Color.White else idle', 'tween(220)', 'snap()',
                      '@Composable internal fun ColorChip(', 'clip(CircleShape).background(fill)', 'tint = if(active) Color.White else tint']:
            self.assertIn(token, tabs)
        components = (ui / 'Components.kt').read_text(encoding='utf-8')
        self.assertIn('val color: Color? = null)', components)
        row = components[components.index('@Composable private fun PillTabRow('):components.index('fun Modifier.slidingTabIndicator(')]
        self.assertIn('ColorChip(option, tint, active', row)
        self.assertNotIn('surfaceBright', row)
        self.assertIn('animateColorAsState(tint', components)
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
        self.assertIn('val ids = listOfNotNull(0, 1, 2, 3, if(voices) VOICES_TAB else null, QUIZ_TAB)', tabs)
        self.assertIn('LessonTab(option, tabColor(option, index), tab == id, Modifier.weight(1f), compact = compact)', tabs)
        self.assertIn('QUIZ_TAB -> TabTint.Questions', tabs)
        song = (ui / 'Song.kt').read_text(encoding='utf-8')
        self.assertIn('else { if(tab != QUIZ_TAB) model.pause(); setTab(QUIZ_TAB) }', song)
        self.assertIn('val quizOpen = tab == QUIZ_TAB && available && !access.preview', song)
        self.assertIn('if(quizOpen) TabTinted(songTabTint(QUIZ_TAB)) { SongQuizTab(model, lesson!!, modifier.fillMaxWidth(), openReview) }', song)
        self.assertIn('if(tab == QUIZ_TAB && access.preview) setTab(0)', song)
        quiz = (ui / 'Quiz.kt').read_text(encoding='utf-8')
        self.assertIn('@Composable internal fun SongQuizTab(model: AppModel, data: JsonObject, modifier: Modifier, openReview: () -> Unit)', quiz)
        app = (ui / 'App.kt').read_text(encoding='utf-8')
        self.assertIn('{ navigate("review") }, { navigate("song-story") }, { navigate("song-class") }, openPremium', app)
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
                      'HighlightSection(tr("گرامر", "Grammar"), highlights.grammar, TabTint.Notes, UiIcons.NotesFilled)',
                      'HighlightSection(tr("اصطلاح‌ها", "Expressions"), highlights.idioms, TabTint.Phrases, UiIcons.PhrasesFilled)',
                      'HighlightSection(tr("جمله‌ها", "Sentences"), highlights.sentences, TabTint.Phrases, UiIcons.PhrasesFilled)',
                      'AppIcon(section.icon, null, Modifier.size(18.dp), tint = tint)', 'TabTinted(tint) {']:
            self.assertIn(token, sheet)
        self.assertIn('color = if(summary) colors.surfaceContainer else', ui)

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
        for token in ['"home" -> UiTint.Blue', '"explore" -> UiTint.Orange', 'ReeViewRoute -> UiTint.Red', 'StudyHubRoute -> UiTint.Green',
                      'AccountRoute -> UiTint.Purple']:
            self.assertIn(token, tints)
        bar = nav[nav.index('@Composable fun FloatingNavigation('):]
        # A white capsule without a border in light mode, on a soft shadow.
        for token in ['color = colors.surface,', 'border = if(dark) BorderStroke(', 'shadowElevation = 8.dp',
                      # five equal slots, each with its icon and name (no width jump)
                      'Modifier.weight(1f).height(54.dp)', 'style = MaterialTheme.typography.labelSmall',
                      # the open tab: filled icon and name in its colour, on a light capsule of it that slides and changes colour
                      'if(active) destination.filled else destination.outline', 'animateColorAsState(if(active) tint else colors.onSurfaceVariant',
                      'animateColorAsState(navigationTint(page).copy(alpha = if(dark) .24f else .13f)', 'drawRoundRect(color = capsule']:
            self.assertIn(token, bar)
        self.assertNotIn('drawRoundRect(color = Blue', bar)
        self.assertNotIn('padding(horizontal = if(active) 12.dp else 6.dp)', bar)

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
        # The story keeps its white wave.
        self.assertNotIn('capsule = true', (ui / 'SongStory.kt').read_text(encoding='utf-8'))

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
                      'containerColor = brand, contentColor = Color.White', 'PremiumPlan("سه‌ماهه", "۵۶۰٬۰۰۰", "یک ماه رایگان", quarterly, brand)',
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
        tile = catalog[catalog.index('@Composable private fun SongTile('):]
        tile = tile[:tile.index('\n}\n')]
        self.assertIn('CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr)', tile)
        self.assertIn('Text(song.s("artist"), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall,', tile)
        self.assertGreaterEqual(tile.count('textAlign = TextAlign.Left'), 2)
        download = (main / 'ui/SongDownloadScreen.kt').read_text(encoding='utf-8')
        similar = download[download.index('@Composable private fun SimilarTile('):]
        self.assertIn('textDirection = TextDirection.Ltr', similar)
        self.assertIn('textAlign = TextAlign.Left', similar)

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
        # Gold card; the crowned mascot (fetched from khodehydro/Drop) stands in the bottom-right corner.
        for token in ['rememberResourceBitmap(R.drawable.premium_char, PremiumCharacterDecodeWidth)', 'AbsoluteAlignment.BottomRight', 'listOf(GoldLight, Gold, GoldDeep)']:
            self.assertIn(token, banner)
        art = (ASSETS / 'main/res/drawable-nodpi/premium_char.png').read_bytes()
        self.assertEqual(b'\x89PNG', art[:4])
        self.assertEqual((1003, 898), struct.unpack('>II', art[16:24]))
        self.assertIn(b'tRNS', art[:200])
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
        for token in ['restorePracticeOrder(mixPracticeQuestions(questions, prepareListeningQuestions(data)), store.load(key))',
                      'initial = prepared.progress, onProgress = { store.save(prepared.progressKey, it) }',
                      'var index by remember { mutableIntStateOf(initial?.index ?: 0) }',
                      'save(if(index >= questionCount) null else PracticeProgress(order, index,',
                      'tr("شروع دوباره از سؤال اول", "Start over from the first question")']:
            self.assertIn(token, quiz)
        # Gym rounds are random and are not resumed.
        gym = quiz.split('@Composable fun GymScreen')[1].split('@Composable private fun PracticeSession')[0]
        self.assertNotIn('onProgress', gym)

    def test_song_practice_has_at_most_five_listening_questions_mixed_in(self):
        domain = (ASSETS / 'main/java/com/hydro/reedance/domain/ListeningPractice.kt').read_text()
        for token in ['internal const val MaxListeningQuestions = 5',
                      'fun prepareListeningQuestions(source: JsonObject, limit: Int = MaxListeningQuestions)',
                      'evenlySpread(usable, limit)', 'internal fun mixPracticeQuestions(']:
            self.assertIn(token, domain)
        self.assertNotIn('index % 3 == 1', domain)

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
        self.assertEqual({'vocabulary': 12, 'grammar': 5, 'idioms': 5, 'sentences': 5},
                         {k: v['maxItems'] for k, v in defs['highlights']['properties'].items()})
        for name, key in [('highlightWord', 'lexemeId'), ('highlightGrammar', 'grammarId'),
                          ('highlightIdiom', 'idiomId'), ('highlightSentence', 'sentenceId')]:
            self.assertEqual([key], defs[name]['required'])
            self.assertEqual({key, 'reasonFa', 'reasonEn'}, set(defs[name]['properties']))
            self.assertFalse(defs[name]['additionalProperties'])
        validator = Draft202012Validator(schema)
        lesson = load(FIX / 'lesson.json')
        lesson['highlights'] = {
            'vocabulary': [{'lexemeId': 'en:hope', 'reasonFa': 'پرکاربرد', 'reasonEn': 'Common'}, {'lexemeId': 'en:quiet'}],
            'grammar': [{'grammarId': 'keep-object'}], 'idioms': [{'idiomId': 'one-step'}],
            'sentences': [{'sentenceId': 'hope-sentence'}]}
        validator.validate(lesson)
        for bad in [{'vocabulary': [{'lexemeId': 'en:hope', 'weight': 1}]}, {'vocabulary': []},
                    {'vocabulary': [{'lexemeId': 'en:hope'}], 'extra': []},
                    {'grammar': [{'grammarId': 'keep-object'}] * 6}]:
            self.assertFalse(validator.is_valid(dict(lesson, highlights=bad)), bad)
        source = ASSETS / 'main/java/com/hydro/reedance'
        validation = (source / 'install/LessonValidation.kt').read_text()
        for token in ['if(lesson.has("highlights"))', '"Empty highlights"', '"Repeated $list highlight"', '"Unknown $list highlight"']:
            self.assertIn(token, validation)
        model = (source / 'domain/LessonHighlights.kt').read_text()
        for token in ['resolve("vocabulary", "lexemeId", teachingVocabulary(), "lexemeId")',
                      'filterNot { it.s("lineId") in foreignIds }', 'sourceIndex < access.limit(type)']:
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
        story = load(fragments / 'lesson-story-words.fragment.json')
        self.assertEqual(story['defs']['storyGloss']['properties']['lexemeId'], schema['$defs']['storyGloss']['properties']['lexemeId'])
        self.assertFalse(schema['$defs']['storyGloss']['additionalProperties'])
        validator = Draft202012Validator(schema)
        sample = load(ASSETS / 'test/resources/android-0.1.7-sample.lesson.json')
        validator.validate(sample)
        self.assertEqual(8, sample['release']['contentVersionCode'])
        validator.validate(load(FIX / 'lesson.json'))
        for change in [{'contentVersionCode': 0}, {'displayVersion': '1.2'}, {'releasedAt': '2026-11-25T10:00:00'}, {'channel': 'beta'}]:
            self.assertFalse(validator.is_valid(dict(sample, release=dict(sample['release'], **change))), change)
        packs = list((ASSETS / 'test/resources').glob('v*.rdpack'))
        self.assertEqual(1, len(packs))
        name = re.fullmatch(r'v([0-9]{6})-([a-f0-9]{64})\.rdpack', packs[0].name)
        self.assertEqual(('000008', hashlib.sha256(packs[0].read_bytes()).hexdigest()), name.groups())
        source = ASSETS / 'main/java/com/hydro/reedance'
        direct = (source / 'install/DirectSongPack.kt').read_text()
        for token in ['Regex("^v([0-9]{6,10})-([a-f0-9]{64})\\\\.rdpack$")', 'const val MAX_BYTES = 268_435_456L',
                      'uri.scheme == "https"', 'addProperty("encryptionKeyId", "enc-main")', '!source.has("manifestUrl")']:
            self.assertIn(token, direct)
        installer = (source / 'install/PackInstaller.kt').read_text()
        for token in ['if(DirectSongPack.isDirect(source))', 'private suspend fun installDirect(', 'require(name.sha256 == null || sha256 == name.sha256)',
                      'release(lesson, payload.n("contentVersionCode"))', 'direct -> "DIRECT"',
                      'if(manifest != null || direct) dao.saveSeen(', '"VERIFIED", "BUNDLED", "DIRECT", "DIRECT_TEST", "LOCAL_PASSWORD"']:
            self.assertIn(token, installer)
        validation = (source / 'install/LessonValidation.kt').read_text()
        for token in ['fun release(lesson: JsonObject, contentVersionCode: Long)', '"Unknown story word"', '"Story word not in the song"']:
            self.assertIn(token, validation)
        for name in ['data/AppModel.kt', 'data/LibraryContentLoader.kt', 'data/LocalContentRepository.kt']:
            self.assertIn('"DIRECT"', (source / name).read_text(), name)
        stories = (source / 'ui/StorySync.kt').read_text()
        self.assertIn('internal fun storyBoldRanges(line: StoryLine): List<IntRange>', stories)
        self.assertIn('ignoreCase = true', stories)
        reader = (source / 'ui/SongStory.kt').read_text()
        for token in ['storyBoldRanges(line).forEach', 'fontWeight = if(word.fromSong) FontWeight.Bold else null']:
            self.assertIn(token, reader)

    def test_target_languages_have_one_source_matching_the_studio_schema(self):
        lesson_bytes = (ASSETS / 'main/assets/lesson.schema.json').read_bytes()
        # Studio's vendored contracts/lesson.schema.json (19f7705b…) plus the highlights (1.0.26), release (1.0.28) and
        # story-words (1.0.30) fragments, copied in contracts/v1/fragments; the studio should vendor this file next.
        # Song class (Studio 1.0.46, desktop 03026c6): lesson-class.fragment.json merged by scripts/merge_class_fragment.py.
        # Teacher voices (Studio 1.0.48, desktop a1d5403): lesson-voices.fragment.json merged the same way (one-line $defs).
        self.assertEqual('28d2514c235162861d14e7cae9f33fba435469021cfb4d1ad731011ba179609c', hashlib.sha256(lesson_bytes).hexdigest())
        self.assertEqual(lesson_bytes, (ROOT / 'contracts/v1/lesson.schema.json').read_bytes())
        for name, digest in [('manifest-payload.schema.json', 'b3327a60d2e10376aaecdc9799b91651564b9e06e91b67d617ee3c000a4aef6b'),
                             ('bootstrap-catalog.schema.json', '15dd88c0c64c4e57d50543aa18730074d89c1f29d1d51ac64901fa6a2c44e886')]:
            self.assertEqual(digest, hashlib.sha256((ROOT / 'contracts/v1' / name).read_bytes()).hexdigest())
        enum = load(ASSETS / 'main/assets/lesson.schema.json')['$defs']['language']['enum']
        languages = (ASSETS / 'main/java/com/hydro/reedance/domain/TargetLanguages.kt').read_text()
        codes = re.findall(r'TargetLanguage\("([a-z]{2})"', languages)
        self.assertEqual(['en', 'tr', 'es', 'ko', 'de', 'fr', 'ru'], codes)
        self.assertEqual(set(enum), set(codes))
        self.assertEqual(['en', 'tr'], re.findall(r'TargetLanguage\("([a-z]{2})"[^\n]*\n[^\n]*launched = true', languages))
        for path in (ASSETS / 'main/java').rglob('*.kt'):
            text = path.read_text()
            self.assertNotIn('listOf("en", "es", "ko", "tr")', text, path)
            self.assertNotIn('else -> "🇬🇧"', text, path)
        for code in ['de', 'fr', 'ru']:
            png = (ASSETS / ('main/res/drawable-nodpi/flag_' + code + '_circle.png')).read_bytes()
            self.assertEqual(b'\x89PNG\r\n\x1a\n', png[:8])
            self.assertEqual((192, 192), struct.unpack('>II', png[16:24]))
            self.assertEqual(6, png[25])
        for path in ['install/PackInstaller.kt', 'data/Settings.kt']:
            self.assertIn('TARGET_LANGUAGE_CODES', (ASSETS / 'main/java/com/hydro/reedance' / path).read_text())
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        self.assertIn('LocalTargetFont provides targetFontFor(settings.targetLanguage)', (ui / 'Theme.kt').read_text())
        self.assertIn('Typeface.CustomFallbackBuilder(main).addCustomFallback(extra)', (ui / 'CardSharing.kt').read_text())
        # de/fr/ru shipped in 0.1.4; 0.1.5 accepts ReeTalk packs without a cover (Studio 1.0.24);
        # 0.1.6 accepts song lessons with `highlights` (Studio 1.0.26); 0.1.7 adds comments (local test store);
        # 0.1.8 adds the song class (Studio 1.0.46); 0.1.9 adds the teacher voices (Studio 1.0.48): older builds reject
        # packs with `voices` (schema additionalProperties, voice-v-N files), so packs with voices need 0.1.9 (code 10).
        # 0.1.10 (code 11) adds ReeView, language learning with film scenes (Studio 1.0.51, REEVIEW_ANDROID_FA.md).
        self.assertIn('versionName = "0.1.10"', (ASSETS.parent / 'build.gradle.kts').read_text())
        self.assertIn('versionCode = 11', (ASSETS.parent / 'build.gradle.kts').read_text())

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
        self.assertEqual({'songs': True, 'reetalk': True, 'reeview': True}, config['sections'])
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
        reetalk = (ui / 'ReeTalkCatalog.kt').read_text()
        self.assertIn('CommentThread(CommentThreadKind.REETALK', reetalk)
        self.assertIn('sections.SaveableStateProvider("reader:', reetalk)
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
                         ['estedad.ttf', 'estedad_black.ttf', 'estedad_bold.ttf', 'manrope.ttf', 'manrope_bold.ttf', 'patrick_hand.ttf',
                          'rubik_black.ttf'])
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
        for token in ['LearningDatabase.get(app).gradeReview(lexeme, song,', 'combine(dao.reviews(), dao.installedIds(), look)',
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

    def test_song_class_contract_install_and_screens(self):
        # docs/interop/SONG_CLASS_FA.md §12: the merged schema, the pack files and the class screens.
        schema = load(ASSETS / 'main/assets/lesson.schema.json')
        validator = Draft202012Validator(schema)
        fixture = load(ROOT / 'contracts/v1/fixtures/class.lesson.json')
        self.assertEqual([], [e.message for e in validator.iter_errors(fixture)])
        golden = {k: v for k, v in fixture.items() if k != 'class'}
        golden['media'] = {k: v for k, v in fixture['media'].items() if k not in ('classTeacher', 'classModel')}
        self.assertEqual([], [e.message for e in validator.iter_errors(golden)], 'a lesson without class still passes')
        fragment = load(ROOT / 'contracts/v1/fragments/lesson-class.fragment.json')
        self.assertEqual(fragment['$defs']['class'], schema['$defs']['class'])

        def broken(change):
            lesson = json.loads(json.dumps(fixture))
            change(lesson)
            return list(validator.iter_errors(lesson))
        def steps(lesson):
            return [step for chapter in lesson['class']['chapters'] for step in chapter['steps']]
        self.assertTrue(broken(lambda l: l['class']['segments'][0].pop('endMs')), 'an untimed segment')
        # `class` without media.classModel is shape-valid; the fragment leaves cross references to semantics, and L1
        # (ClassValidation, SongClassValidationTest.l1ClassAndBothAudioFilesComeTogether) rejects it at install.
        self.assertFalse(broken(lambda l: l['media'].pop('classModel')))
        # A wrong file name for a class voice is rejected by the schema itself.
        self.assertTrue(broken(lambda l: l['media']['classModel'].update(path='model.mp3')), 'classModel must be class-model.*')
        self.assertTrue(broken(lambda l: next(s for s in steps(l) if s['kind'] == 'check').update(
            cues=[{'say': 't-001'}])), 'a step with both cues and check (oneOf matches two branches)')
        def word_fields_on_text(l):
            element = next(e for s in steps(l) for e in s.get('board', []) if e['type'] == 'text')
            element['meaningFa'] = 'x'
        self.assertTrue(broken(word_fields_on_text), 'a text element with word fields')

        main = ASSETS / 'main/java/com/hydro/reedance'
        install = (main / 'install/PackInstaller.kt').read_text()
        self.assertIn('PackMedia.checkTypeAndMagic(kind, file, item.s("mimeType"))', install)
        media = (main / 'install/PackMedia.kt').read_text()
        for token in ['"classTeacher"', '"classModel"', '"audio.${file.extension}"', '"m4a" -> magic.substring(4, 8) == "ftyp"']:
            self.assertIn(token, media)
        zip_rules = (main / 'install/StrictPackZip.kt').read_text()
        self.assertIn('require(teachers == models && teachers <= (if(reeTalk) 0 else 1))', zip_rules)
        self.assertIn('require(nameLength in 1..17)', zip_rules)
        validation = (main / 'install/LessonValidation.kt').read_text()
        self.assertIn('ClassValidation', validation)

        ui = main / 'ui'
        tabs = (ui / 'LessonTabs.kt').read_text()
        self.assertIn('tr("کلاس", "Song class"), UiIcons.ChalkboardFilled', tabs)
        song = (ui / 'Song.kt').read_text()
        self.assertIn('?.has("class") == true', song)
        self.assertEqual(2, song.count('onClass = openClass'))
        app = (ui / 'App.kt').read_text()
        self.assertIn('"song-class" -> "song-playback"', app)
        self.assertIn('if(active) SongClassScreen(model, routeSongId', app)
        screen = (ui / 'ClassScreen.kt').read_text()
        for token in ['LocalFa provides true, LocalLayoutDirection provides LayoutDirection.Rtl', 'previewChapters = if(preview) 1 else null',
                      'LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { userPaused = true; tapJob[0]?.cancel() }',
                      'ClassTracks.Missing', 'mutableIntStateOf(plan.resumeIndex(if(restored) progress().stepId else startStepId', 'model.recordClassMisses(songId, step.about.lexemeIds)',
                      '"مرور این‌ها"', '"کلاس دوباره"', '"برو به آهنگ"', '"نوبت توست 🎤"', 'ANIMATOR_DURATION_SCALE']:
            self.assertIn(token, screen)
        board = (ui / 'ClassBoard.kt').read_text()
        self.assertNotIn('Brush', board)   # flat: no gradients
        self.assertNotIn('shadow(', board)
        for token in ['ClassMotion.writeMs(chars)', 'ClassMotion.MORPH_MS', 'ClassMotion.ERASE_MS', 'ClassMotion.FOCUS_DIM_ALPHA',
                      'contentDescription = description']:
            self.assertIn(token, board)
        audio = (ui / 'ClassAudioPlayer.kt').read_text()
        for token in ['SeekParameters.EXACT', 'Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING', 'ACTION_AUDIO_BECOMING_NOISY', 'requestAudioFocus',
                      'flow.collect { player.playbackParameters = PlaybackParameters(it) }', 'private val tapPlayer = player(speech)']:
            self.assertIn(token, audio)
        fonts = load(ASSETS / 'main/assets/fonts-provenance.json')['classBoard']
        self.assertEqual(hashlib.sha256((ASSETS / 'main/res/font' / fonts['resource']).read_bytes()).hexdigest(), fonts['sha256'])
        self.assertTrue((ASSETS / 'main/assets/PatrickHand-OFL.txt').is_file())
        icons = load(ASSETS / 'main/assets/uicons-provenance.json')['icons']
        self.assertEqual('chalkboard', icons['ChalkboardFilled']['glyph'])

    def test_reetalk_cover_inside_the_pack_is_optional(self):
        # Studio 1.0.24: a ReeTalk pack may be dialogue.json + audio only; older packs keep their cover.
        install = ASSETS / 'main/java/com/hydro/reedance/install'
        zip_rules = (install / 'StrictPackZip.kt').read_text()
        self.assertIn('require(if(reeTalk) covers <= 1 && stories == 0 else covers <= 1 && stories <= 1)', zip_rules)
        self.assertNotIn('covers == 1', zip_rules)
        # The entry count must allow the cover-less pair too (dialogue.json + audio = 2 entries); a song pack may also
        # carry the song class voices (class-teacher.* + class-model.*, Studio 1.0.46) -> up to 6 entries.
        self.assertIn('require((if(reeTalk) count in 2..3 else count in 2..12) && input.u16() == count)', zip_rules)
        self.assertNotIn('count == 3', zip_rules)
        installer = (install / 'ReeTalkInstaller.kt').read_text()
        for token in ['internal data class InstalledReeTalk(val dialogue: JsonObject, val audio: File, val cover: File?, val sha256: String? = null)',
                      'val cover = if(media.has("cover"))',
                      'require(dir.list()?.toSet() == setOf("dialogue.json", audio.name) + listOfNotNull(cover?.name))',
                      'installed.cover?.let { "cover" to it }', 'installed.cover?.let { cover ->',
                      'result.cover?.let { File(active, it.name) }']:
            self.assertIn(token, installer)
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        self.assertIn('artworkPath = cover?.path, artworkUrl = coverUrl', (ui / 'DialogueLearning.kt').read_text())
        self.assertIn('installed?.toReader(scenario?.coverUrl.orEmpty())', (ui / 'ReeTalkCatalog.kt').read_text())
        self.assertIn('ReeTalkCatalogCover(demo.artworkUrl, modifier, fallback = demo.artwork)', (ui / 'DialogueReader.kt').read_text())

    def test_main_tabs_swipe_as_one_pager(self):
        # Home ⇄ Explore ⇄ Study follow the finger (HorizontalPager), like Playback ⇄ Discussion on the song page.
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        app = (ui / 'App.kt').read_text()
        for token in ['val mainPager = rememberPagerState(initialPage = mainTabRoutes.indexOf(page).coerceAtLeast(0)) { mainTabRoutes.size }',
                      'HorizontalPager(mainPager, Modifier.fillMaxSize(), userScrollEnabled = onMainTab && !artistDetail && !reeViewPage,',
                      'snapshotFlow { mainPager.settledPage }', 'if(slide && !jump) mainPager.animateScrollToPage(index) else mainPager.scrollToPage(index)',
                      'FloatingNavigation(if(onMainTab) mainTabRoutes[mainPager.targetPage] else page,',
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
                      '"درست نوشتم؛ دست‌خطم را یاد بگیر"', 'LetterRecognizer.learn(taught)']:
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
            self.assertEqual(1, len(lesson['idioms']), info['songId'])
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
        self.assertIn('VocabBook.E4000B2 -> tr("۴۰۰۰ واژهٔ ضروری · کتاب دوم", "4000 Essential Words · Book 2")', ui)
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
        self.assertIn('VocabBook.E4000B3 -> tr("۴۰۰۰ واژهٔ ضروری · کتاب سوم", "4000 Essential Words · Book 3")', ui)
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
        self.assertIn('VocabBook.E4000B4 -> tr("۴۰۰۰ واژهٔ ضروری · کتاب چهارم", "4000 Essential Words · Book 4")', ui)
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
        self.assertIn('VocabBook.E4000B5 -> tr("۴۰۰۰ واژهٔ ضروری · کتاب پنجم", "4000 Essential Words · Book 5")', ui)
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
        self.assertIn('VocabBook.E4000B6 -> tr("۴۰۰۰ واژهٔ ضروری · کتاب ششم", "4000 Essential Words · Book 6")', ui)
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
        self.assertIn('due.filter { it.songId in installed || isEssentialSongId(it.songId) || isReeViewSongId(it.songId) }', review)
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
        self.assertIn('onReply: (() -> Unit)? = null, onShare: (() -> Unit)? = null) {', line)
        actions = line.split('if(!single && (onReply != null || onShare != null)) Row(Modifier.align(Alignment.End)')[1]
        self.assertLess(actions.index('PressIconButton(onReply'), actions.index('if(onShare != null) PressIconButton(onShare'))
        # The action row comes after the translation, inside the text column.
        self.assertLess(line.index('if(mode == 1) CompositionLocalProvider'), line.index('if(!single && (onReply != null || onShare != null))'))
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
                      'const val Download = "ری‌دنس را از بازار دانلود کنید"']:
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

    def test_package_versions_follow_the_handoff(self):
        # reedance-site-doc docs/package-version-handoff.md: installed version tracked, Update only for a higher
        # catalog packageVersion, sha/version checked, no rollback, old install kept until the new one is active.
        java = ASSETS / 'main/java/com/hydro/reedance'
        versions = (java / 'install/PackVersions.kt').read_text()
        for token in ['announced.version == null -> Update.UNKNOWN', 'announced.version > installed.version -> Update.AVAILABLE',
                      'announced.version < installed.version -> Update.UP_TO_DATE', '-> Update.CONFLICT',
                      'require(version > current)', 'require(version >= highestSeen)', 'Regex("[a-f0-9]{64}")']:
            self.assertIn(token, versions)
        direct = (java / 'install/DirectSongPack.kt').read_text()
        self.assertIn('require(nameVersion != null || catalogVersion == null)', direct)
        self.assertIn('require(catalogVersion == null || version == catalogVersion)', direct)
        installer = (java / 'install/PackInstaller.kt').read_text()
        self.assertIn('require(announced.sha256 == null || sha256 == announced.sha256)', installer)
        self.assertIn('val announced = DirectSongPack.announced(source, name)', installer)
        repository = (java / 'data/LocalContentRepository.kt').read_text()
        for token in ['song.addProperty("packageVersion", it)', 'song.addProperty("packageSha256", it)', 'addProperty("installedVersion", row.activeVersionCode)']:
            self.assertIn(token, repository)
        reetalk = (java / 'install/ReeTalkInstaller.kt').read_text()
        for token in ['File(root, ".state")', 'PackVersions.requireInstallable(spec.version, spec.sha256, installedNow, record?.highestSeen)',
                      'saveRecord(spec.id, ReeTalkInstallRecord(spec.version, spec.sha256, maxOf(spec.version, record?.highestSeen ?: 0)))',
                      'private fun adoptLegacy(spec: ReeTalkPackSpec)', 'check(temp.renameTo(File(stateRoot, "$id.json")))']:
            self.assertIn(token, reetalk)
        # The new folder is complete before the record switches; the old folder is removed only once replaced.
        self.assertLess(reetalk.index('check(output.renameTo(active))'), reetalk.index('saveRecord(spec.id, ReeTalkInstallRecord(spec.version'))
        self.assertLess(reetalk.index('PackVersions.requireInstallable('), reetalk.index('transport.download('))
        ui = java / 'ui'
        update = (ui / 'PackUpdate.kt').read_text()
        self.assertIn('if(state != Update.AVAILABLE && state != Update.CONFLICT) return', update)
        song = (ui / 'Song.kt').read_text()
        self.assertIn('val update = songUpdate(song)', song)
        self.assertIn('model.installPackage(songId)', song)
        catalog = (ui / 'ReeTalkCatalog.kt').read_text()
        self.assertIn('ReeTalkUpdate(pack, installed,', catalog)
        self.assertIn('if(entry.has("packageVersion")) entry.n("packageVersion") else entry.n("contentVersionCode")', catalog)

    def test_reetalk_catalog_category_ids_match_content_repo(self):
        # Pinned from reetalk-docs (categoryIdSourceRevision); the installer requires dialogue.json categoryId == topics[].id.
        EXPECTED = {
            "t01": "introductions",
            "t02": "family-and-friends",
            "t03": "daily-life-and-habits",
            "t04": "housing-and-rent",
            "t05": "food-and-restaurants",
            "t06": "grocery-and-daily-shopping",
            "t07": "clothes-shopping",
            "t08": "money-and-banking",
            "t09": "city-transport",
            "t10": "travel-and-airport",
        }
        catalog = json.loads((ASSETS / 'main/assets/reetalk_catalog.json').read_text(encoding='utf-8'))
        topics = catalog['topics']
        by_code = {topic['code']: topic for topic in topics}
        for code, category_id in EXPECTED.items():
            self.assertEqual(by_code[code]['id'], category_id, code)
        ids = [topic['id'] for topic in topics]
        for old in ['family-friends', 'daily-life', 'housing', 'food-restaurants', 'groceries', 'money-banking', 'urban-transport', 'travel-airports']:
            self.assertNotIn(old, ids)
        self.assertEqual(len(topics), 30)
        self.assertEqual(len(set(ids)), len(ids))
        for topic_id in ids:
            self.assertRegex(topic_id, r'^[a-z0-9]+(?:-[a-z0-9]+)*$')
            self.assertLessEqual(len(topic_id), 64)
        codes = [topic['code'] for topic in topics]
        self.assertEqual(len(set(codes)), len(codes))
        for code in codes:
            self.assertRegex(code, r'^t\d\d$')
        for key in catalog['scenarioMetadata']:
            match = re.fullmatch(r'([a-z]{2})-(t\d\d)-(s\d\d)', key)
            self.assertIsNotNone(match, key)
            language, topic_code, scenario_code = match.groups()
            self.assertIn(language, catalog['languages'], key)
            self.assertIn(topic_code, by_code, key)
            self.assertIn(scenario_code, [scenario['code'] for scenario in by_code[topic_code]['scenarios']], key)
        self.assertRegex(catalog['categoryIdSourceRevision'], r'^[0-9a-f]{40}$')

    def test_reetalk_manifests_are_signed_and_match_catalog_pins(self):
        from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey

        def b64(value):
            return base64.urlsafe_b64decode(value + '=' * (-len(value) % 4))

        catalog = json.loads((ASSETS / 'main/assets/reetalk_catalog.json').read_text(encoding='utf-8'))
        key = Ed25519PublicKey.from_public_bytes(bytes.fromhex(studio_key_hex('SIGNING_PUBLIC_KEY_HEX')))
        folders = sorted((ROOT / 'contracts/reetalk/manifests').glob('*/*/latest.json'))
        ids = [path.parent.name for path in folders]
        self.assertIn('en-t02-s01', ids)
        self.assertIn('en-t02-s02', ids)
        self.assertIn('en-t02-s03', ids)
        self.assertIn('en-t02-s04', ids)
        self.assertIn('en-t02-s05', ids)
        self.assertIn('en-t02-s06', ids)
        self.assertIn('en-t02-s07', ids)
        self.assertIn('en-t02-s08', ids)
        self.assertIn('en-t02-s09', ids)
        self.assertIn('en-t02-s10', ids)
        self.assertIn('en-t02-s11', ids)
        self.assertIn('en-t02-s12', ids)
        self.assertIn('en-t03-s01', ids)
        self.assertIn('en-t03-s02', ids)
        self.assertIn('en-t03-s03', ids)
        self.assertIn('en-t03-s04', ids)
        self.assertIn('en-t03-s05', ids)
        self.assertIn('en-t03-s06', ids)
        self.assertIn('en-t03-s07', ids)
        self.assertIn('en-t03-s08', ids)
        self.assertIn('en-t03-s09', ids)
        self.assertIn('en-t03-s10', ids)
        self.assertIn('en-t03-s11', ids)
        self.assertIn('en-t03-s12', ids)
        self.assertIn('en-t04-s01', ids)
        self.assertIn('en-t04-s02', ids)
        self.assertIn('en-t04-s03', ids)
        self.assertIn('en-t04-s04', ids)
        self.assertIn('en-t04-s05', ids)
        self.assertIn('en-t04-s06', ids)
        self.assertIn('en-t04-s07', ids)
        self.assertIn('en-t04-s08', ids)
        self.assertIn('en-t04-s09', ids)
        self.assertIn('en-t04-s10', ids)
        self.assertIn('en-t04-s11', ids)
        self.assertIn('en-t04-s12', ids)
        self.assertIn('en-t05-s01', ids)
        self.assertIn('en-t05-s02', ids)
        self.assertIn('en-t05-s03', ids)
        self.assertIn('en-t05-s04', ids)
        self.assertIn('en-t05-s05', ids)
        self.assertIn('en-t05-s06', ids)
        self.assertIn('en-t05-s07', ids)
        self.assertIn('en-t05-s08', ids)
        self.assertIn('en-t05-s09', ids)
        self.assertIn('en-t05-s10', ids)
        self.assertIn('en-t05-s11', ids)
        self.assertIn('en-t05-s12', ids)
        for topic in ['t06', 't07', 't08', 't09', 't10']:
            for lesson in range(1, 13):
                self.assertIn(f'en-{topic}-s{lesson:02d}', ids)
        for topic in ['t01', 't02', 't03', 't04', 't05', 't06', 't07', 't08', 't09', 't10']:
            for lesson in range(1, 13):
                self.assertIn(f'tr-{topic}-s{lesson:02d}', ids)
        for path in folders:
            dialogue_id = path.parent.name
            envelope = json.loads(path.read_text())
            payload = b64(envelope['payload'])
            key.verify(b64(envelope['signature']),
                       b'REEDANCE-MANIFEST-V1\n' + envelope['signatureKeyId'].encode() + b'\n' + payload)
            manifest = json.loads(payload)
            package = manifest['package']
            self.assertEqual((manifest['manifestVersion'], manifest['contentType'], manifest['dialogueId'], manifest['targetLanguage']),
                             (2, 'reetalk', dialogue_id, path.parent.parent.name))
            self.assertTrue((path.parent / 'manifests' / (package['fileName'][:-len('.rdpack')] + '.json')).is_file(), dialogue_id)
            entry = catalog['scenarioMetadata'][dialogue_id]
            self.assertEqual((entry['downloadBytes'], entry['downloadSha256'], entry['contentVersionCode']),
                             (package['sizeBytes'], package['sha256'], manifest['contentVersionCode']), dialogue_id)
            self.assertEqual(envelope['signatureKeyId'], 'sig-studio-embedded', dialogue_id)
            self.assertEqual(package['encryptionKeyId'], 'enc-main', dialogue_id)
            self.assertNotIn('studioQa', entry, dialogue_id)
            language, topic, scenario = dialogue_id.split('-')
            base = f'https://dl.reedance.ir/reetalk/{language}/{topic[1:]}/{topic[1:]}{scenario[1:]}'
            self.assertEqual(entry['downloadUrl'], base + '.rdpack')
            # Every language reuses the English covers of the same topic/lesson slot (one download, one cache file).
            cover = f'https://dl.reedance.ir/reetalk/en/{topic[1:]}/{topic[1:]}{scenario[1:]}'
            self.assertEqual(entry['coverUrl'], cover + '.png')
            self.assertEqual(catalog['topicMetadata'][f'{language}-{topic}']['coverUrl'],
                             f'https://dl.reedance.ir/reetalk/en/{topic[1:]}/{topic[1:]}.png')
            self.assertEqual(set(entry['learningStats']), {'turns', 'words', 'grammar', 'phrases', 'questions'})
            self.assertTrue(entry['titleEn'] and entry['titleFa'] and entry['level'] in {'A1', 'A2', 'B1', 'B2', 'C1', 'C2'})
        season_two = catalog['scenarioMetadata']['en-t02-s01']
        self.assertEqual((season_two['titleEn'], season_two['level'], season_two['learningStats']),
                         ('A Big Family', 'A1', {'turns': 8, 'words': 58, 'grammar': 5, 'phrases': 6, 'questions': 5}))
        lesson_two = catalog['scenarioMetadata']['en-t02-s02']
        self.assertEqual((lesson_two['titleEn'], lesson_two['level'], lesson_two['learningStats']),
                         ('Mina’s Photo Album', 'A1', {'turns': 8, 'words': 71, 'grammar': 5, 'phrases': 7, 'questions': 5}))
        lesson_three = catalog['scenarioMetadata']['en-t02-s03']
        self.assertEqual((lesson_three['titleEn'], lesson_three['level'], lesson_three['learningStats']),
                         ('Brothers and Sisters', 'A1', {'turns': 8, 'words': 51, 'grammar': 5, 'phrases': 6, 'questions': 5}))
        lesson_four = catalog['scenarioMetadata']['en-t02-s04']
        self.assertEqual((lesson_four['titleEn'], lesson_four['level'], lesson_four['learningStats']),
                         ('Sina’s Best Friend', 'A2', {'turns': 10, 'words': 83, 'grammar': 6, 'phrases': 7, 'questions': 5}))
        lesson_five = catalog['scenarioMetadata']['en-t02-s05']
        self.assertEqual((lesson_five['titleEn'], lesson_five['level'], lesson_five['learningStats']),
                         ('Friday Plans with Friends', 'A2', {'turns': 10, 'words': 78, 'grammar': 6, 'phrases': 7, 'questions': 5}))
        lesson_six = catalog['scenarioMetadata']['en-t02-s06']
        self.assertEqual((lesson_six['titleEn'], lesson_six['level'], lesson_six['learningStats']),
                         ('Happy Birthday, Aunt!', 'A2', {'turns': 10, 'words': 82, 'grammar': 6, 'phrases': 7, 'questions': 5}))
        lesson_seven = catalog['scenarioMetadata']['en-t02-s07']
        # The content repo renamed this lesson; the metadata title overrides the older topic list title.
        self.assertEqual((lesson_seven['titleEn'], lesson_seven['titleFa'], lesson_seven['level'], lesson_seven['learningStats']),
                         ('Children at School', 'بچه\u200cها در مدرسه', 'A2', {'turns': 12, 'words': 106, 'grammar': 6, 'phrases': 7, 'questions': 5}))
        lesson_eight = catalog['scenarioMetadata']['en-t02-s08']
        self.assertEqual((lesson_eight['titleEn'], lesson_eight['level'], lesson_eight['learningStats']),
                         ('Memories of Grandfather’s Garden', 'B1', {'turns': 12, 'words': 97, 'grammar': 6, 'phrases': 7, 'questions': 6}))
        lesson_nine = catalog['scenarioMetadata']['en-t02-s09']
        # The content repo spells the family name «امیری»; the metadata title overrides the older topic list title.
        self.assertEqual((lesson_nine['titleEn'], lesson_nine['titleFa'], lesson_nine['level'], lesson_nine['learningStats']),
                         ('Brothers Who Keep Arguing', 'دعوای برادرهای امیری', 'B1', {'turns': 12, 'words': 105, 'grammar': 6, 'phrases': 7, 'questions': 6}))
        lesson_ten = catalog['scenarioMetadata']['en-t02-s10']
        self.assertEqual((lesson_ten['titleEn'], lesson_ten['level'], lesson_ten['learningStats']),
                         ('Making Up after a Disagreement', 'B1', {'turns': 12, 'words': 102, 'grammar': 6, 'phrases': 7, 'questions': 5}))
        lesson_eleven = catalog['scenarioMetadata']['en-t02-s11']
        self.assertEqual((lesson_eleven['titleEn'], lesson_eleven['level'], lesson_eleven['learningStats']),
                         ('Strict Rules and Growing Independence', 'B2', {'turns': 14, 'words': 123, 'grammar': 7, 'phrases': 7, 'questions': 6}))
        lesson_twelve = catalog['scenarioMetadata']['en-t02-s12']
        self.assertEqual((lesson_twelve['titleEn'], lesson_twelve['level'], lesson_twelve['learningStats']),
                         ('Families Then and Now', 'C1', {'turns': 16, 'words': 131, 'grammar': 8, 'phrases': 8, 'questions': 7}))
        # Season 2 is complete: every lesson in the topic list has a pinned pack.
        season_two = next(t for t in catalog['topics'] if t['code'] == 't02')
        self.assertTrue(all(catalog['scenarioMetadata'].get('en-t02-' + s['code'], {}).get('downloadSha256') for s in season_two['scenarios']))
        season_three = catalog['scenarioMetadata']['en-t03-s01']
        self.assertEqual((season_three['titleEn'], season_three['titleFa'], season_three['level'], season_three['learningStats']),
                         ('Reza’s Early Mornings', 'صبح\u200cهای زود رضا', 'A1', {'turns': 8, 'words': 61, 'grammar': 5, 'phrases': 6, 'questions': 5}))
        season_three_lessons = {
            '02': ('What Time Is It?', 'A1', {'turns': 8, 'words': 60, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            '03': ('Maryam’s Household Chores', 'A1', {'turns': 8, 'words': 67, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            '04': ('Friday, a Day to Relax', 'A1', {'turns': 8, 'words': 64, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            '05': ('Nima’s Week', 'A2', {'turns': 10, 'words': 75, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            '06': ('Whose Turn to Wash Up?', 'A2', {'turns': 10, 'words': 87, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            '07': ('Waking during the Night', 'A2', {'turns': 10, 'words': 94, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            '08': ('Planning Next Week', 'A2', {'turns': 10, 'words': 78, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            '09': ('Arash Quits Smoking', 'B1', {'turns': 12, 'words': 102, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            '10': ('Always in a Hurry', 'B1', {'turns': 12, 'words': 100, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            '11': ('The Secret of Productive Days', 'B2', {'turns': 14, 'words': 117, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            '12': ('Living to Work or Working to Live?', 'C1', {'turns': 16, 'words': 122, 'grammar': 8, 'phrases': 6, 'questions': 6}),
        }
        for code, expected in season_three_lessons.items():
            lesson = catalog['scenarioMetadata']['en-t03-s' + code]
            self.assertEqual((lesson['titleEn'], lesson['level'], lesson['learningStats']), expected, code)
        # Season 3 is complete: every lesson in the topic list has a pinned pack.
        season_three_topic = next(t for t in catalog['topics'] if t['code'] == 't03')
        self.assertTrue(all(catalog['scenarioMetadata'].get('en-t03-' + s['code'], {}).get('downloadSha256') for s in season_three_topic['scenarios']))
        season_four_lessons = {
            '01': ('Leila’s Small House', 'خانه کوچک لیلا', 'A1', {'turns': 8, 'words': 51, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            '02': ('Number Twelve, Second Floor', 'پلاک ۱۲، طبقه دوم', 'A1', {'turns': 8, 'words': 65, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            '03': ('Viewing a New Apartment', 'بازدید از آپارتمان نو', 'A2', {'turns': 10, 'words': 77, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            '04': ('A Sofa for the New Home', 'مبل برای خانه جدید', 'A2', {'turns': 10, 'words': 82, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            '05': ('The Faucet Is Dripping', 'شیر آب چکه می\u200cکند', 'A2', {'turns': 10, 'words': 89, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            '06': ('Negotiating the Rent', 'چانه\u200cزنی سر اجاره', 'B1', {'turns': 12, 'words': 97, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            '07': ('When Is the Plumber Coming?', 'لوله\u200cکش کی می\u200cآید؟', 'B1', {'turns': 12, 'words': 100, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            '08': ('The Noisy Neighbor', 'همسایه پرسروصدا', 'B1', {'turns': 12, 'words': 101, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            '09': ('Clause Seven', 'بند ۷ قرارداد', 'B2', {'turns': 14, 'words': 117, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            '10': ('Return My Deposit!', 'ودیعه\u200cام را پس بده!', 'B2', {'turns': 14, 'words': 109, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            '11': ('Hamid’s Move', 'اسباب\u200cکشی حمید', 'B2', {'turns': 14, 'words': 105, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            '12': ('A Mortgage for a First Home', 'وام خانه اول', 'C1', {'turns': 16, 'words': 140, 'grammar': 8, 'phrases': 6, 'questions': 7}),
        }
        for code, expected in season_four_lessons.items():
            lesson = catalog['scenarioMetadata']['en-t04-s' + code]
            self.assertEqual((lesson['titleEn'], lesson['titleFa'], lesson['level'], lesson['learningStats']), expected, code)
        # Season 4 is complete: every lesson in the topic list has a pinned pack.
        season_four_topic = next(t for t in catalog['topics'] if t['code'] == 't04')
        self.assertTrue(all(catalog['scenarioMetadata'].get('en-t04-' + s['code'], {}).get('downloadSha256') for s in season_four_topic['scenarios']))
        season_five_lessons = {
            '01': ('A Coffee, Please', 'یک قهوه، لطفاً', 'A1', {'turns': 8, 'words': 59, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            '02': ('Sina’s Simple Lunch', 'ناهار ساده سینا', 'A1', {'turns': 8, 'words': 63, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            '03': ('The Bill, Please', 'صورت\u200cحساب، لطفاً', 'A1', {'turns': 9, 'words': 73, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            '04': ('A Table for Four', 'میز برای چهار نفر', 'A2', {'turns': 10, 'words': 80, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            '05': ('What Is in This Dish?', 'این غذا چه دارد؟', 'A2', {'turns': 10, 'words': 77, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            '06': ('A Takeaway Pizza', 'پیتزای بیرون\u200cبر', 'A2', {'turns': 10, 'words': 83, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            '07': ('Nigar’s Nut Allergy', 'نگار و حساسیت به بادام', 'B1', {'turns': 12, 'words': 102, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            '08': ('I Did Not Order This!', 'من این را سفارش ندادم!', 'B1', {'turns': 13, 'words': 107, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            '09': ('Where Shall We Have Dinner?', 'شام کجا برویم؟', 'B1', {'turns': 12, 'words': 104, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            '10': ('Was That Steak Really Good?', 'آن استیک واقعاً خوب بود؟', 'B2', {'turns': 14, 'words': 115, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            '11': ('The Engagement Party Menu', 'منوی جشن نامزدی', 'B2', {'turns': 14, 'words': 111, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            '12': ('A Conversation with the Head Chef', 'گفتگو با سرآشپز', 'C1', {'turns': 16, 'words': 120, 'grammar': 8, 'phrases': 6, 'questions': 7}),
        }
        for code, expected in season_five_lessons.items():
            lesson = catalog['scenarioMetadata']['en-t05-s' + code]
            self.assertEqual((lesson['titleEn'], lesson['titleFa'], lesson['level'], lesson['learningStats']), expected, code)
        # Season 5 is complete: every lesson in the topic list has a pinned pack.
        season_five_topic = next(t for t in catalog['topics'] if t['code'] == 't05')
        self.assertTrue(all(catalog['scenarioMetadata'].get('en-t05-' + s['code'], {}).get('downloadSha256') for s in season_five_topic['scenarios']))
        # Seasons 6-10 (reetalk-docs arena/a4f79da4); titleFa follows the content repo where the older topic list differs.
        seasons_six_to_ten = {
            'en-t06-s01': ('How Much Are Apples per Kilo?', 'سیب کیلویی چند؟', 'A1', {'turns': 8, 'words': 47, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'en-t06-s02': ('Where Can I Find the Milk?', 'شیر کجاست؟', 'A1', {'turns': 10, 'words': 65, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'en-t06-s03': ('At the Checkout Line', 'در صف صندوق', 'A1', {'turns': 10, 'words': 70, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'en-t06-s04': ('Fresh Bread in the Morning', 'نان تازه صبح', 'A1', {'turns': 10, 'words': 70, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'en-t06-s05': ('Half a Kilo of Minced Meat', 'نیم کیلو گوشت چرخ\u200cکرده', 'A2', {'turns': 10, 'words': 70, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t06-s06': ('Do You Want a Bag?', 'کیسه می\u200cخواهید؟', 'A2', {'turns': 10, 'words': 70, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t06-s07': ("Roommates' Shopping List", 'فهرست خرید هم\u200cخانه\u200cها', 'A2', {'turns': 10, 'words': 78, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t06-s08': ('Friday Morning at the Market', 'صبح جمعه در بازار', 'A2', {'turns': 10, 'words': 86, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t06-s09': ('Yogurt Past Its Date', 'ماست تاریخ\u200cگذشته', 'B1', {'turns': 12, 'words': 91, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t06-s10': ('Is Organic Worth It?', 'ارگانیک ارزشش را دارد؟', 'B1', {'turns': 12, 'words': 93, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t06-s11': ('The Online Order That Did Not Arrive', 'سفارش اینترنتی که نرسید', 'B2', {'turns': 15, 'words': 112, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            'en-t06-s12': ('The Food We Throw Away', 'غذاهایی که دور می\u200cریزیم', 'C1', {'turns': 16, 'words': 119, 'grammar': 8, 'phrases': 6, 'questions': 7}),
            'en-t07-s01': ('How Much Is This Shirt?', 'این پیراهن چند است؟', 'A1', {'turns': 8, 'words': 54, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'en-t07-s02': ('Do You Have It in Medium?', 'سایز مدیوم دارید؟', 'A1', {'turns': 10, 'words': 66, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'en-t07-s03': ('Maryam in the Fitting Room', 'مریم در اتاق پرو', 'A1', {'turns': 10, 'words': 68, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'en-t07-s04': ('Shoes in Size Forty-Two', 'کفش شماره ۴۲', 'A2', {'turns': 10, 'words': 71, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t07-s05': ('The End-of-Season Sale', 'حراج آخر فصل', 'A2', {'turns': 12, 'words': 90, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t07-s06': ('A Gift for Roya', 'هدیه\u200cای برای رویا', 'A2', {'turns': 11, 'words': 82, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t07-s07': ('The Trousers Are Too Tight', 'شلوار تنگ است', 'B1', {'turns': 12, 'words': 89, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t07-s08': ('I Want My Money Back', 'پولم را پس می\u200cخواهم', 'B1', {'turns': 12, 'words': 83, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t07-s09': ('What Should I Wear to the Wedding?', 'برای عروسی چه بپوشم؟', 'B1', {'turns': 12, 'words': 87, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t07-s10': ('The Order That Got Lost', 'سفارشی که گم شد', 'B2', {'turns': 14, 'words': 104, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            'en-t07-s11': ('The Fabric That Faded', 'پارچه\u200cای که آب رفت', 'B2', {'turns': 14, 'words': 108, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            'en-t07-s12': ('The Real Cost of Cheap Clothes', 'قیمت واقعی لباس ارزان', 'C1', {'turns': 16, 'words': 119, 'grammar': 6, 'phrases': 6, 'questions': 7}),
            'en-t08-s01': ('Dollars into Euros', 'دلار به یورو', 'A1', {'turns': 10, 'words': 65, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'en-t08-s02': ("Parisa's First Bank Account", 'اولین حساب بانکی پریسا', 'A2', {'turns': 12, 'words': 77, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t08-s03': ('The ATM Swallowed My Card', 'خودپرداز کارتم را خورد', 'A2', {'turns': 13, 'words': 92, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t08-s04': ('What Are the Fees on This Account?', 'کارمزد این حساب چقدر است؟', 'A2', {'turns': 12, 'words': 80, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t08-s05': ('I Have Lost My Card!', 'کارتم گم شده!', 'B1', {'turns': 14, 'words': 96, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t08-s06': ('Money for Mother', 'پول برای مادر', 'B1', {'turns': 12, 'words': 79, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t08-s07': ('End-of-Month Accounts', 'حساب\u200cوکتاب آخر ماه', 'B1', {'turns': 12, 'words': 99, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t08-s08': ('A Loan for a Car', 'وام برای ماشین', 'B2', {'turns': 14, 'words': 107, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            'en-t08-s09': ('This Purchase Is Not Mine!', 'این خرید مال من نیست!', 'B2', {'turns': 14, 'words': 109, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            'en-t08-s10': ('What Should I Do with My Savings?', 'پس\u200cاندازم را چه کنم؟', 'B2', {'turns': 16, 'words': 110, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            'en-t08-s11': ("Farzad's Retirement Plan", 'نقشه بازنشستگی فرزاد', 'C1', {'turns': 16, 'words': 123, 'grammar': 7, 'phrases': 6, 'questions': 7}),
            'en-t08-s12': ("Inflation and People's Pockets", 'تورم و جیب مردم', 'C1', {'turns': 16, 'words': 143, 'grammar': 7, 'phrases': 6, 'questions': 7}),
            'en-t09-s01': ('One Ticket to the City Center', 'یک بلیت تا مرکز شهر', 'A1', {'turns': 10, 'words': 60, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'en-t09-s02': ('To the Airport, Please!', 'آقا، فرودگاه!', 'A1', {'turns': 12, 'words': 78, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t09-s03': ('When Is the Next Train?', 'قطار بعدی کی است؟', 'A1', {'turns': 12, 'words': 70, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'en-t09-s04': ('A Monthly Metro Pass', 'کارت ماهانه مترو', 'A2', {'turns': 12, 'words': 75, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t09-s05': ('Where Do I Change Lines?', 'کجا خط عوض کنم؟', 'A2', {'turns': 12, 'words': 81, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t09-s06': ('Cycling in the City', 'دوچرخه\u200cسواری در شهر', 'A2', {'turns': 12, 'words': 88, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t09-s07': ('The Bus Did Not Come', 'اتوبوس نیامد', 'A2', {'turns': 12, 'words': 85, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t09-s08': ('I Left My Bag in the Taxi', 'کیفم در تاکسی ماند', 'B1', {'turns': 14, 'words': 94, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t09-s09': ("Reza's Rental Car", 'ماشین کرایه\u200cای رضا', 'B1', {'turns': 12, 'words': 86, 'grammar': 5, 'phrases': 6, 'questions': 6}),
            'en-t09-s10': ('Where Is Your Ticket?', 'بلیتت کجاست؟', 'B1', {'turns': 12, 'words': 91, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t09-s11': ('A Crash at the Crossroads', 'تصادف سر چهارراه', 'B2', {'turns': 14, 'words': 100, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t09-s12': ('Endless Traffic', 'ترافیک بی\u200cپایان', 'C1', {'turns': 16, 'words': 125, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            'en-t10-s01': ('Passport, Please', 'پاسپورت، لطفاً', 'A1', {'turns': 9, 'words': 62, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'en-t10-s02': ('Where Is Gate 14?', 'گیت ۱۴ کجاست؟', 'A1', {'turns': 10, 'words': 72, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t10-s03': ("Sara's Heavy Suitcase", 'چمدان سنگین سارا', 'A2', {'turns': 11, 'words': 71, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'en-t10-s04': ('A Cheap Ticket to Istanbul', 'بلیت ارزان استانبول', 'A2', {'turns': 12, 'words': 90, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t10-s05': ('Tea or Coffee?', 'چای یا قهوه؟', 'A2', {'turns': 11, 'words': 83, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'en-t10-s06': ('Where Is My Suitcase?', 'چمدانم کجاست؟', 'B1', {'turns': 12, 'words': 102, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t10-s07': ('The Flight Is Delayed', 'پرواز تأخیر دارد', 'B1', {'turns': 12, 'words': 90, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t10-s08': ('Anything to Declare?', 'چیزی برای اظهار دارید؟', 'B1', {'turns': 12, 'words': 70, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'en-t10-s09': ('My Flight Was Canceled!', 'پروازم لغو شد!', 'B2', {'turns': 14, 'words': 104, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t10-s10': ('Missing the Flight', 'جاماندن از پرواز', 'B2', {'turns': 14, 'words': 104, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t10-s11': ("Kamran's Visa Interview", 'مصاحبه ویزای کامران', 'B2', {'turns': 14, 'words': 103, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'en-t10-s12': ('Three Cities in One Week', 'سه شهر در یک هفته', 'C1', {'turns': 16, 'words': 119, 'grammar': 7, 'phrases': 6, 'questions': 6}),
        }
        for dialogue_id, expected in seasons_six_to_ten.items():
            lesson = catalog['scenarioMetadata'][dialogue_id]
            self.assertEqual((lesson['titleEn'], lesson['titleFa'], lesson['level'], lesson['learningStats']), expected, dialogue_id)
        for code in ['t06', 't07', 't08', 't09', 't10']:
            topic = next(t for t in catalog['topics'] if t['code'] == code)
            self.assertTrue(all(catalog['scenarioMetadata'].get(f'en-{code}-' + s['code'], {}).get('downloadSha256') for s in topic['scenarios']), code)

    def test_turkish_reetalk_seasons_one_to_ten_are_pinned(self):
        # From reetalk-docs (scenarioStatsSourceRevision) سناریو/ترکی: signed manifests in manifest/, stats from the dialogue JSONs.
        catalog = json.loads((ASSETS / 'main/assets/reetalk_catalog.json').read_text(encoding='utf-8'))
        self.assertIn('tr', catalog['languages'])
        expected = {
            'tr-t01-s01': ('Hello and Introductions', 'سلام و آشنایی', 'A1', {'turns': 8, 'words': 21, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'tr-t01-s02': ('Where Are You From?', 'اهل کجایی؟', 'A1', {'turns': 8, 'words': 32, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'tr-t01-s03': ('Introducing Yourself in Class', 'معرفی در کلاس', 'A1', {'turns': 8, 'words': 34, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t01-s04': ('Phone Number and Email', 'شماره و ایمیل', 'A1', {'turns': 8, 'words': 37, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'tr-t01-s05': ('The New Neighbor', 'همسایهٔ جدید', 'A2', {'turns': 10, 'words': 65, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t01-s06': ('Introducing a Friend', 'معرفی یک دوست', 'A2', {'turns': 10, 'words': 66, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t01-s07': ('Meeting at a Party', 'آشنایی در مهمانی', 'A2', {'turns': 10, 'words': 57, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t01-s08': ('Work and Leisure', 'شغل و سرگرمی', 'A2', {'turns': 10, 'words': 67, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t01-s09': ('The First Day at Work', 'روز اول کار', 'B1', {'turns': 12, 'words': 88, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t01-s10': ('A Conversation on the Train', 'گفت\u200cوگو در قطار', 'B1', {'turns': 12, 'words': 76, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t01-s11': ('Professional Networking and Collaboration', 'آشنایی حرفه\u200cای و همکاری', 'B2', {'turns': 14, 'words': 96, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            'tr-t01-s12': ('The Conference Speaker', 'سخنران همایش', 'C1', {'turns': 16, 'words': 135, 'grammar': 8, 'phrases': 6, 'questions': 6}),
            'tr-t02-s01': ("Hamid's Large Family", 'خانواده پرجمعیت حمید', 'A1', {'turns': 8, 'words': 52, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'tr-t02-s02': ("Mina's Photo Album", 'آلبوم عکس مینا', 'A1', {'turns': 8, 'words': 54, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'tr-t02-s03': ('How Many Siblings Do You Have?', 'چند خواهر و برادر داری؟', 'A1', {'turns': 8, 'words': 40, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'tr-t02-s04': ("Sina's Closest Friend", 'دوست صمیمی سینا', 'A2', {'turns': 10, 'words': 62, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t02-s05': ('Friday Plans with Friends', 'قرار جمعه با دوستان', 'A2', {'turns': 10, 'words': 62, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t02-s06': ('Happy Birthday, Auntie!', 'تولدت مبارک، خاله جان!', 'A2', {'turns': 10, 'words': 67, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t02-s07': ('Children at School', 'بچه\u200cها در مدرسه', 'A2', {'turns': 12, 'words': 87, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t02-s08': ("Memories of Grandfather's Garden", 'خاطره باغ پدربزرگ', 'B1', {'turns': 12, 'words': 88, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t02-s09': ("Amiri's Brothers Keep Arguing", 'دعوای برادرهای امیری', 'B1', {'turns': 12, 'words': 91, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t02-s10': ('Nazanin and Parisa Make Up', 'آشتی نازنین و پریسا', 'B1', {'turns': 12, 'words': 74, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t02-s11': ('A Strict Father and a Son’s Freedom', 'پدر سخت\u200cگیر و آزادی فرزند', 'B2', {'turns': 14, 'words': 114, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            'tr-t02-s12': ('Families Then and Now', 'خانواده دیروز، خانواده امروز', 'C1', {'turns': 16, 'words': 128, 'grammar': 8, 'phrases': 6, 'questions': 6}),
            'tr-t03-s01': ('Reza’s Early Mornings', 'صبح\u200cهای زود رضا', 'A1', {'turns': 8, 'words': 46, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'tr-t03-s02': ('What Time Is It?', 'ساعت چند است؟', 'A1', {'turns': 8, 'words': 45, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'tr-t03-s03': ('Maryam’s Housework', 'کارهای خانه مریم', 'A1', {'turns': 8, 'words': 63, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'tr-t03-s04': ('Friday, Time to Relax', 'جمعه، فرصتی برای استراحت', 'A1', {'turns': 8, 'words': 60, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'tr-t03-s05': ('Nima’s Weekly Routine', 'برنامه هفتگی نیما', 'A2', {'turns': 10, 'words': 72, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t03-s06': ('Whose Turn Is It to Wash Up?', 'نوبت ظرف\u200cشستن کیست؟', 'A2', {'turns': 10, 'words': 73, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t03-s07': ('Sara Wakes in the Night', 'بیدارشدن\u200cهای نیمه\u200cشب سارا', 'A2', {'turns': 10, 'words': 72, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t03-s08': ('Planning Next Week', 'برنامه هفته بعد', 'A2', {'turns': 10, 'words': 70, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t03-s09': ('Goodbye Cigarettes, Arash!', 'خداحافظ سیگار، آرش!', 'B1', {'turns': 12, 'words': 94, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t03-s10': ('Elham Is Always Rushing', 'الهام همیشه عجله دارد', 'B1', {'turns': 12, 'words': 79, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t03-s11': ('The Secret to Productive Days', 'راز روزهای پربار', 'B2', {'turns': 14, 'words': 102, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            'tr-t03-s12': ('Live to Work or Work to Live?', 'زندگی برای کار یا کار برای زندگی؟', 'C1', {'turns': 16, 'words': 125, 'grammar': 8, 'phrases': 6, 'questions': 6}),
            'tr-t04-s01': ('Leila’s Small Home', 'خانه کوچک لیلا', 'A1', {'turns': 8, 'words': 41, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'tr-t04-s02': ('Apartment Twelve, Second Floor', 'آپارتمان ۱۲، طبقه دوم', 'A1', {'turns': 8, 'words': 45, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'tr-t04-s03': ('Viewing an Apartment', 'بازدید از آپارتمان', 'A2', {'turns': 10, 'words': 66, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t04-s04': ('A Sofa for the New Home', 'مبل برای خانه جدید', 'A2', {'turns': 10, 'words': 70, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t04-s05': ('The Tap Is Dripping', 'شیر آب چکه می\u200cکند', 'A2', {'turns': 10, 'words': 64, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t04-s06': ('Negotiating the Rent', 'چانه\u200cزنی سر اجاره', 'B1', {'turns': 12, 'words': 75, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t04-s07': ('When Is the Plumber Coming?', 'لوله\u200cکش کی می\u200cآید؟', 'B1', {'turns': 12, 'words': 88, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t04-s08': ('The Noisy Neighbor', 'همسایه پرسروصدا', 'B1', {'turns': 12, 'words': 86, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t04-s09': ('Clause Seven of the Contract', 'بند ۷ قرارداد', 'B2', {'turns': 14, 'words': 106, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            'tr-t04-s10': ('Requesting the Deposit Back', 'پیگیری بازپرداخت ودیعه', 'B2', {'turns': 14, 'words': 107, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            'tr-t04-s11': ('Hamid’s Move', 'اسباب\u200cکشی حمید', 'B2', {'turns': 14, 'words': 88, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            'tr-t04-s12': ('A Mortgage for a First Home', 'وام خانه اول', 'C1', {'turns': 16, 'words': 136, 'grammar': 8, 'phrases': 6, 'questions': 6}),
            'tr-t05-s01': ('A Coffee, Please', 'یک قهوه، لطفاً', 'A1', {'turns': 8, 'words': 43, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'tr-t05-s02': ('Sina’s Simple Lunch', 'ناهار ساده سینا', 'A1', {'turns': 8, 'words': 50, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'tr-t05-s03': ('The Bill, Please', 'صورت\u200cحساب، لطفاً', 'A1', {'turns': 9, 'words': 42, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'tr-t05-s04': ('A Table for Four', 'میز برای چهار نفر', 'A2', {'turns': 10, 'words': 55, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t05-s05': ('What Is in This Dish?', 'این غذا چه دارد؟', 'A2', {'turns': 10, 'words': 56, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t05-s06': ('A Takeaway Pizza', 'پیتزای بیرون\u200cبر', 'A2', {'turns': 10, 'words': 56, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t05-s07': ('Nigar’s Almond Allergy', 'نگار و حساسیت به بادام', 'B1', {'turns': 12, 'words': 77, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t05-s08': ('I Did Not Order This!', 'من این را سفارش ندادم!', 'B1', {'turns': 13, 'words': 80, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t05-s09': ('Where Shall We Have Dinner?', 'شام کجا برویم؟', 'B1', {'turns': 12, 'words': 84, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t05-s10': ('Was That Steak Really Good?', 'آن استیک واقعاً خوب بود؟', 'B2', {'turns': 14, 'words': 97, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            'tr-t05-s11': ('The Engagement Celebration Menu', 'منوی جشن نامزدی', 'B2', {'turns': 14, 'words': 108, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            'tr-t05-s12': ('A Conversation with the Chef', 'گفتگو با سرآشپز', 'C1', {'turns': 16, 'words': 101, 'grammar': 8, 'phrases': 6, 'questions': 6}),
            'tr-t06-s01': ('How Much Are Apples per Kilo?', 'سیب کیلویی چند؟', 'A1', {'turns': 8, 'words': 32, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'tr-t06-s02': ('Where Can I Find the Milk?', 'شیر کجاست؟', 'A1', {'turns': 10, 'words': 53, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'tr-t06-s03': ('At the Checkout', 'در صف صندوق', 'A1', {'turns': 10, 'words': 53, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'tr-t06-s04': ('Fresh Bread in the Morning', 'نان تازه صبح', 'A1', {'turns': 10, 'words': 51, 'grammar': 5, 'phrases': 6, 'questions': 5}),
            'tr-t06-s05': ('Half a Kilo of Minced Meat', 'نیم کیلو گوشت چرخ\u200cکرده', 'A2', {'turns': 10, 'words': 59, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t06-s06': ('Do You Want a Bag?', 'کیسه می\u200cخواهید؟', 'A2', {'turns': 10, 'words': 63, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t06-s07': ('Roommates’ Shopping List', 'فهرست خرید هم\u200cخانه\u200cها', 'A2', {'turns': 10, 'words': 69, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t06-s08': ('Friday Morning at the Market', 'صبح جمعه در بازار', 'A2', {'turns': 10, 'words': 70, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t06-s09': ('Yogurt Past Its Use-By Date', 'ماست تاریخ\u200cگذشته', 'B1', {'turns': 12, 'words': 79, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t06-s10': ('Is Organic Worth It?', 'ارگانیک ارزشش را دارد؟', 'B1', {'turns': 12, 'words': 98, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t06-s11': ('The Online Order That Has Not Arrived', 'سفارش اینترنتی که نرسید', 'B2', {'turns': 15, 'words': 115, 'grammar': 7, 'phrases': 6, 'questions': 6}),
            'tr-t06-s12': ('The Food We Throw Away', 'غذاهایی که دور می\u200cریزیم', 'C1', {'turns': 16, 'words': 136, 'grammar': 8, 'phrases': 6, 'questions': 6}),
            'tr-t07-s01': ('How Much Is This Shirt?', 'این پیراهن چند است؟', 'A1', {'turns': 8, 'words': 43, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t07-s02': ('Do You Have It in Medium?', 'سایز مدیوم دارید؟', 'A1', {'turns': 10, 'words': 62, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t07-s03': ('Maryam in the Fitting Room', 'مریم در اتاق پرو', 'A1', {'turns': 10, 'words': 54, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t07-s04': ('Shoes in Size Forty-Two', 'کفش شماره ۴۲', 'A2', {'turns': 10, 'words': 59, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t07-s05': ('The End-of-Season Sale', 'حراج آخر فصل', 'A2', {'turns': 12, 'words': 85, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t07-s06': ('A Gift for Roya', 'هدیه\u200cای برای رویا', 'A2', {'turns': 11, 'words': 74, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t07-s07': ('The Trousers Are Too Tight', 'شلوار تنگ است', 'B1', {'turns': 12, 'words': 69, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t07-s08': ('I Want My Money Back', 'پولم را پس می\u200cخواهم', 'B1', {'turns': 12, 'words': 74, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t07-s09': ('What Should I Wear to the Wedding?', 'برای عروسی چه بپوشم؟', 'B1', {'turns': 12, 'words': 91, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t07-s10': ('The Order That Got Lost', 'سفارشی که گم شد', 'B2', {'turns': 14, 'words': 107, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t07-s11': ('The Fabric That Faded', 'پارچه\u200cای که آب رفت', 'B2', {'turns': 14, 'words': 107, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t07-s12': ('The Real Cost of Cheap Clothes', 'قیمت واقعی لباس ارزان', 'C1', {'turns': 16, 'words': 137, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t08-s01': ('Dollars into Euros', 'دلار به یورو', 'A1', {'turns': 10, 'words': 43, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t08-s02': ("Parisa's First Bank Account", 'اولین حساب بانکی پریسا', 'A2', {'turns': 12, 'words': 80, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t08-s03': ('The ATM Swallowed My Card', 'خودپرداز کارتم را خورد', 'A2', {'turns': 13, 'words': 99, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t08-s04': ('What Are the Fees on This Account?', 'کارمزد این حساب چقدر است؟', 'A2', {'turns': 12, 'words': 80, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t08-s05': ('I Have Lost My Card!', 'کارتم گم شده!', 'B1', {'turns': 14, 'words': 112, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t08-s06': ('Money for Mother', 'پول برای مادر', 'B1', {'turns': 12, 'words': 94, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t08-s07': ('End-of-Month Accounts', 'حساب\u200cوکتاب آخر ماه', 'B1', {'turns': 12, 'words': 93, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t08-s08': ('A Loan for a Car', 'وام برای ماشین', 'B2', {'turns': 14, 'words': 117, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t08-s09': ('This Purchase Is Not Mine!', 'این خرید مال من نیست!', 'B2', {'turns': 14, 'words': 114, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t08-s10': ('What Should I Do with My Savings?', 'پس\u200cاندازم را چه کنم؟', 'B2', {'turns': 16, 'words': 139, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t08-s11': ("Farzad's Retirement Plan", 'نقشه بازنشستگی فرزاد', 'C1', {'turns': 16, 'words': 143, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t08-s12': ("Inflation and People's Pockets", 'تورم و جیب مردم', 'C1', {'turns': 16, 'words': 148, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t09-s01': ('One Ticket to the City Center', 'یک بلیت تا مرکز شهر', 'A1', {'turns': 10, 'words': 55, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t09-s02': ('To the Airport, Please!', 'آقا، فرودگاه!', 'A1', {'turns': 12, 'words': 82, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t09-s03': ('When Is the Next Train?', 'قطار بعدی کی است؟', 'A1', {'turns': 12, 'words': 61, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t09-s04': ('A Monthly Metro Pass', 'کارت ماهانه مترو', 'A2', {'turns': 12, 'words': 81, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t09-s05': ('Where Do I Change Lines?', 'کجا خط عوض کنم؟', 'A2', {'turns': 12, 'words': 75, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t09-s06': ('Cycling in the City', 'دوچرخه\u200cسواری در شهر', 'A2', {'turns': 12, 'words': 96, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t09-s07': ('The Bus Did Not Come', 'اتوبوس نیامد', 'A2', {'turns': 12, 'words': 83, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t09-s08': ('I Left My Bag in the Taxi', 'کیفم در تاکسی ماند', 'B1', {'turns': 14, 'words': 101, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t09-s09': ("Reza's Rental Car", 'ماشین کرایه\u200cای رضا', 'B1', {'turns': 12, 'words': 82, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t09-s10': ('Where Is Your Ticket?', 'بلیتت کجاست؟', 'B1', {'turns': 12, 'words': 80, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t09-s11': ('A Crash at the Crossroads', 'تصادف سر چهارراه', 'B2', {'turns': 14, 'words': 103, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t09-s12': ('Endless Traffic', 'ترافیک بی\u200cپایان', 'C1', {'turns': 16, 'words': 136, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t10-s01': ('Passport, Please', 'پاسپورت، لطفاً', 'A1', {'turns': 9, 'words': 57, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t10-s02': ('Where Is Gate 14?', 'گیت ۱۴ کجاست؟', 'A1', {'turns': 10, 'words': 72, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t10-s03': ("Sara's Heavy Suitcase", 'چمدان سنگین سارا', 'A2', {'turns': 11, 'words': 72, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t10-s04': ('A Cheap Ticket to Istanbul', 'بلیت ارزان استانبول', 'A2', {'turns': 12, 'words': 92, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t10-s05': ('Tea or Coffee?', 'چای یا قهوه؟', 'A2', {'turns': 11, 'words': 77, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t10-s06': ('Where Is My Suitcase?', 'چمدانم کجاست؟', 'B1', {'turns': 12, 'words': 100, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t10-s07': ('The Flight Is Delayed', 'پرواز تأخیر دارد', 'B1', {'turns': 12, 'words': 83, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t10-s08': ('Anything to Declare?', 'چیزی برای اظهار دارید؟', 'B1', {'turns': 12, 'words': 81, 'grammar': 6, 'phrases': 6, 'questions': 5}),
            'tr-t10-s09': ('My Flight Was Canceled!', 'پروازم لغو شد!', 'B2', {'turns': 14, 'words': 107, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t10-s10': ('Missing the Flight', 'جاماندن از پرواز', 'B2', {'turns': 14, 'words': 110, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t10-s11': ("Kamran's Visa Interview", 'مصاحبه ویزای کامران', 'B2', {'turns': 14, 'words': 126, 'grammar': 6, 'phrases': 6, 'questions': 6}),
            'tr-t10-s12': ('Three Cities in One Week', 'سه شهر در یک هفته', 'C1', {'turns': 16, 'words': 144, 'grammar': 6, 'phrases': 6, 'questions': 6}),
        }
        turkish = {key: entry for key, entry in catalog['scenarioMetadata'].items() if key.startswith('tr-')}
        self.assertEqual(set(turkish), set(expected))
        for dialogue_id, (title_en, title_fa, level, stats) in expected.items():
            entry = turkish[dialogue_id]
            self.assertEqual((entry['titleEn'], entry['titleFa'], entry['level'], entry['learningStats']),
                             (title_en, title_fa, level, stats), dialogue_id)
            self.assertTrue((ROOT / 'contracts/reetalk/manifests/tr' / dialogue_id / 'latest.json').is_file(), dialogue_id)
            _, topic, scenario = dialogue_id.split('-')
            self.assertEqual(entry['downloadUrl'], f'https://dl.reedance.ir/reetalk/tr/{topic[1:]}/{topic[1:]}{scenario[1:]}.rdpack')
            # Same topics and lesson slots as English: the Turkish lesson shows the English cover, so it is fetched once.
            self.assertEqual(entry['coverUrl'], catalog['scenarioMetadata']['en-' + dialogue_id[3:]]['coverUrl'], dialogue_id)
            self.assertNotIn('/reetalk/tr/', entry['coverUrl'], dialogue_id)
        for code in ['t01', 't02', 't03', 't04', 't05', 't06', 't07', 't08', 't09', 't10']:
            topic = next(t for t in catalog['topics'] if t['code'] == code)
            self.assertEqual({f'tr-{code}-' + s['code'] for s in topic['scenarios']} - set(turkish), set(), code)
            self.assertEqual(catalog['topicMetadata'][f'tr-{code}'], catalog['topicMetadata'][f'en-{code}'], code)
        # English lessons are untouched by the Turkish ones: same ids, one language per pin.
        self.assertEqual(len([key for key in catalog['scenarioMetadata'] if key.startswith('en-')]), 120)

    def test_reetalk_first_release_shows_only_ten_seasons(self):
        # Version one publishes seasons t01…t10; t11…t30 stay in the catalog but are hidden until an update raises the count.
        catalog = json.loads((ASSETS / 'main/assets/reetalk_catalog.json').read_text(encoding='utf-8'))
        self.assertEqual(catalog['releasedTopicCount'], 10)
        self.assertEqual(len(catalog['topics']), 30)
        released = [t['code'] for t in catalog['topics'] if int(t['code'][1:]) <= catalog['releasedTopicCount']]
        self.assertEqual(released, [f't{n:02d}' for n in range(1, 11)])
        for key in catalog['scenarioMetadata']:
            self.assertLessEqual(int(key.split('-')[1][1:]), catalog['releasedTopicCount'], key)
        loader = (ASSETS / 'main/java/com/hydro/reedance/ui/ReeTalkCatalog.kt').read_text()
        self.assertIn('val released = catalog.n("releasedTopicCount", Long.MAX_VALUE)', loader)
        self.assertIn('catalog.a("topics").filter { (it.s("code").removePrefix("t").toLongOrNull() ?: Long.MAX_VALUE) <= released }.map { topic ->', loader)
        # Every screen and the cover prefetch read topics only through this loader.
        java = ASSETS / 'main/java/com/hydro/reedance'
        users = [path.name for path in java.rglob('*.kt') if 'open("reetalk_catalog.json")' in path.read_text()]
        self.assertEqual(users, ['ReeTalkCatalog.kt'])

    def test_smoothness_large_artwork_off_main_thread_profile_and_fast_variant(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        # 1089x1361 banners, the Premium mascot and hero are decoded once on IO and cached, never by painterResource
        # (which decodes on the main thread each time the pager page or grid item is composed again).
        for name in ['home_banner_songs', 'home_banner_reetalk', 'premium_char', 'premium_placeholder']:
            for path in ui.glob('*.kt'):
                self.assertNotIn(f'painterResource(R.drawable.{name})', path.read_text(), path)
        self.assertNotIn('painterResource(banner.artwork)', (ui / 'HomePager.kt').read_text())
        self.assertIn('rememberResourceBitmap(banner.artwork)', (ui / 'HomePager.kt').read_text())
        bitmaps = (ui / 'ResourceBitmaps.kt').read_text()
        for token in ['withContext(Dispatchers.IO)', 'inSampleSize = sample', 'Bitmap::prepareToDraw', 'LruCache<Int, ImageBitmap>']:
            self.assertIn(token, bitmaps)
        self.assertIn('loadResourceBitmap(app, com.hydro.reedance.R.drawable.premium_char, PremiumCharacterDecodeWidth)', (ui / 'App.kt').read_text())
        # Typography and shapes are built once, not on every theme recomposition.
        self.assertIn('val typography = remember { appTypography(EstedadFamily) }', (ui / 'Theme.kt').read_text())
        # Layout callbacks that run every scroll frame don't write snapshot state needlessly.
        self.assertIn('if(bounds[destination.id] != rect) bounds[destination.id] = rect', (ui / 'FloatingNavigation.kt').read_text())
        # App code ships a Baseline Profile; the non-debuggable fastDemo variant is Studio's default.
        profile = (ASSETS / 'main/baseline-prof.txt').read_text()
        self.assertIn('HSPLcom/hydro/reedance/**->**(**)**', profile.splitlines())
        gradle = (ASSETS.parent / 'build.gradle.kts').read_text()
        fast = gradle[gradle.index('create("fastDemo")'):gradle.index('release {')]
        for token in ['isDefault = true', 'isDebuggable = false']:
            self.assertIn(token, fast)

    def test_studio_fixed_keys_are_embedded_for_every_build_type(self):
        # reedance-desktop docs/ANDROID_PACK_SPEC.md §1: one fixed pack key and one fixed signer, in every build.
        self.assertEqual(studio_key_hex('PACK_KEY_HEX'), '54a096a2fab980c58aae27f6b92e2716ea5c55ad8de1644c37fc4717ed0f2000')
        self.assertEqual(studio_key_hex('SIGNING_PUBLIC_KEY_HEX'), 'a5ee7bee7a114353c169baf6a50ae3ceb25002418a71632ecf2b012e84ebd4e3')
        java = ASSETS / 'main/java/com/hydro/reedance'
        keys = (java / 'install/StudioEmbeddedKeys.kt').read_text()
        self.assertIn('const val PACK_KEY_ID = "enc-main"', keys)
        self.assertIn('const val SIGNING_KEY_ID = "sig-studio-embedded"', keys)
        self.assertNotIn('ab3c2e1b621c98e4', keys)  # the Studio signing seed never ships; only the public key
        self.assertIn('return StudioEmbeddedKeys.packKey()', (java / 'install/PackDistributionKey.kt').read_text())
        installer = (java / 'install/PackInstaller.kt').read_text()
        self.assertIn('val publicKeys = StudioEmbeddedKeys.publicKeys()', installer)
        self.assertNotIn('studioDebugConfig', installer)
        self.assertNotIn('installDirectTestPack', installer)
        reetalk = (java / 'install/ReeTalkInstaller.kt').read_text()
        self.assertIn('transport.decrypt(pack, zip, payload)', reetalk)
        self.assertNotIn('studioQa', reetalk)
        self.assertNotIn('BuildConfig', reetalk)
        gradle = (ASSETS.parent / 'build.gradle.kts').read_text()
        for token in ['REEDANCE_ENC_MAIN_KEY', 'PACK_ENC_MAIN_KEY', 'PACK_ENC_TEST_KEY', 'debugTestPackKey']:
            self.assertNotIn(token, gradle)
        for path in java.rglob('*.kt'):
            text = path.read_text()
            for token in ['PACK_ENC_TEST_KEY', 'PACK_ENC_MAIN_KEY', 'studio_embedded_pack.json', 'pack_direct_test.json']:
                self.assertNotIn(token, text, path)
        self.assertFalse((ASSETS / 'debug/assets/studio_embedded_pack.json').exists())
        self.assertFalse((ASSETS / 'debug/assets/pack_direct_test.json').exists())

    def test_reetalk_covers_are_prefetched_cached_small_and_retried(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        remote = (ui / 'RemoteCover.kt').read_text()
        for token in ['internal suspend fun prefetchRemoteCovers(context: Context, links: Collection<String>)',
                      'diskLock.withLock { cacheCover(dir, file, compactCover(bitmap) ?: bytes) }',
                      'CoverDownload.Failed -> { definitelyMissing = false; continue }',
                      'if(definitelyMissing) missingCovers[key] = System.currentTimeMillis()',
                      '.connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)']:
            self.assertIn(token, remote)
        self.assertNotIn('.callTimeout(', remote)
        app = (ui / 'App.kt').read_text()
        self.assertIn('prefetchRemoteCovers(context.applicationContext, topics.flatMap { topic -> listOf(topic.coverUrl) + topic.scenarios.map { it.coverUrl } })', app)
        catalog = (ui / 'ReeTalkCatalog.kt').read_text()
        self.assertIn('for(wait in listOf(0L, 3_000L, 10_000L, 30_000L))', catalog)
        self.assertIn('remoteCover(context, url)?.let { value = url to it; return@produceState }', catalog)

    def test_mixed_persian_english_lines_lay_out_by_their_own_text(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        bidi = (ASSETS / 'main/java/com/hydro/reedance/domain/BidiText.kt').read_text()
        for token in ["const val LRM = '\\u200E'", 'private const val SENTENCE_END = "?!.…"', 'fun anchorLatin(line: String)',
                      "c == '_' ->", 'strongAfter(line, end) == true']:
            self.assertIn(token, bidi)
        text = (ui / 'LearningText.kt').read_text()
        self.assertIn('val line = if(rtl) BidiText.anchorLatin(raw) else raw', text)
        self.assertIn('val paragraphs = remember(text) { bidiParagraphs(text) }', text)
        self.assertNotIn('if(!LocalReeTalkTextAlignment.current) {\n        Text(text, width', text)
        self.assertIn('Text(if(rtl) BidiText.anchorLatin(text) else text', text)
        self.assertIn('if(LocalReeTalkTextAlignment.current || learningCellRtl(text))', (ui / 'Components.kt').read_text())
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
            self.assertEqual(source.count('tonal = true'), 3)
            self.assertEqual(source.count('CardFooter({ SongCardAudio('), 2)
        self.assertIn('CardFooter(audio, remove)', library)
        reetalk = (ui / 'DialogueReader.kt').read_text()
        self.assertIn('CompactClipButton(playing >= 0, tr("شنیدن در مکالمه", "Hear it in the conversation"), true, tonal = true)', reetalk)
        self.assertNotIn('ClipButtons(clips.size, clips.indexOfFirst', reetalk)
        # The Leitner card is white (dark grey in dark mode): its speaker is the tonal round button.
        self.assertIn('SongCardAudio(model, reviewLesson, word, "vocabulary", access, { subscriptionInfo = true }, tonal = true)', (ui / 'ReviewScreen.kt').read_text())

    def test_leitner_and_gym_share_the_pastel_card_look_washed_in_their_tile_colour(self):
        # The flash-card mockup look (wash behind a big title, white cards, tinted pill, dark counter strip, accent pill)
        # is shared by Leitner and Gym; each washes in its own Study-hub tile colour, in light and dark mode.
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        style = (ui / 'StudySectionStyle.kt').read_text()
        for token in ['internal class StudyPalette(val dark: Boolean, val tile: Color)', 'val partner = washPartner(tile)',
                      'hsv[0] = ((hsv[0] - 40f) % 360f + 360f) % 360f', 'MaterialTheme.colorScheme.background.luminance() < .5f',
                      'Brush.linearGradient(listOf(palette.glowStart, palette.glowEnd)', 'brush = Brush.verticalGradient(palette.title)',
                      '@Composable internal fun StudySectionHeader(', '@Composable internal fun StudyCounterBar(', 'PressIconButton(onBack',
                      'internal val GymGreen = Color(0xFF12A150)', 'internal fun Modifier.tuckedUnder(tuck: Dp): Modifier',
                      '@Composable internal fun StudyTuckedSheet(']:
            self.assertIn(token, style)
        palette = style.split('internal class StudyPalette')[1].split('@Composable internal fun studyPalette')[0]
        for line in [l for l in palette.splitlines() if l.strip().startswith('val ') and '= if(dark)' in l]:
            self.assertRegex(line, r'if\(dark\) (?:listOf\(|lerp\()?(?:Color|tile|partner)')
        review = (ui / 'ReviewScreen.kt').read_text()
        for token in ['studyPalette(ReviewBlue)', 'StudyPage(palette) {', 'StudySectionHeader(palette, tr("لایتنر", "Leitner")',
                      'LeitnerCardStack(palette, word, reveal, { reveal = !reveal })', 'tr("کاربرد واژه", "Word in use")',
                      'LeitnerDeckBar(palette, card.stage, reviewedThisSession, due.size)', 'LeitnerAskBar(palette) { reveal = true; details = true }',
                      'tr("ببین", "Ask")', 'RelatedWordSections(word, openRelated)']:
            self.assertIn(token, review)
        quiz = (ui / 'Quiz.kt').read_text()
        # The song quiz wears the same look as Gym (PracticeLook): its header, question stack, counter strip and score ring.
        for token in ['val palette = look?.let { studyPalette(it.tile) }', 'PracticeHeading(palette, look, index.toFloat() / questionCount.coerceAtLeast(1), onBack)',
                      'PracticeLook(GymGreen, tr("باشگاه", "Gym")', 'PracticeLook(GymGreen, tr("آزمون", "Quiz")',
                      'StudySectionHeader(palette, look.title, look.subtitle, progress, look.progressText(percent), look.icon, onBack)',
                      'PracticeSession(model, prepared.questions, prepared.skipped, look = look, onBack = done,', 'Panel(cardModifier, tone = cardTone)',
                      'Deck(questionIndex, sheetColor = Color.Transparent)',
                      'StudyCounterBar(palette, JalaliText.digits(', 'GymQuestionStack(palette, skill, q.questionText("prompt", wording),',
                      'SongCardAudio(model, entry.source, q, "questions", access, { subscriptionInfo = true }, tonal = true)',
                      'if(hasContext) StudyTuckedSheet(palette, contextLabel, tuck, content = context)', 'val answerArea: @Composable () -> Unit = {',
                      'GymRoundSummary(palette, title, correctCount, questionCount)', 'PracticeSession(model, current, 0, look = look, onBack = onBack']:
            self.assertIn(token, quiz)
        buttons = (ui / 'ReviewAnswerButtons.kt').read_text()
        for token in ['val palette = leitnerColors()', 'if(know) palette.know else palette.repeat', 'RoundedCornerShape(18.dp)']:
            self.assertIn(token, buttons)
        app = (ui / 'App.kt').read_text()
        self.assertIn('page != DialoguesRoute && !ownStudyHeader) Surface(', app)
        self.assertIn('val ownStudyHeader = page in studyStyledRoutes || page == "quiz"', app)
        self.assertIn('"review" -> ReviewScreen(model, onBack = closeDialogues)', app)
        self.assertIn('"gym" -> GymScreen(model, onBack = closeDialogues)', app)
        hub = (ui / 'StudyHub.kt').read_text()
        self.assertIn('internal val studyStyledRoutes = setOf("review", "gym")', hub)
        self.assertIn('StudyTile("gym", UiIcons.Dumbbell, UiIcons.DumbbellFilled, UiTint.Green)', hub)
        self.assertIn('val idle = leitnerChip()', (ui / 'EssentialWords.kt').read_text())

    def test_review_answer_buttons_share_shape_and_equal_row_geometry(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        source = (ui / 'ReviewAnswerButtons.kt').read_text()
        self.assertIn('GradeOption(ReviewGrade.DontKnow, UiIcons.Repeat, null, "بلد نیستم", "Don\'t know")', source)
        self.assertIn('GradeOption(ReviewGrade.Know, null, "👍", "بلدم", "I know it")', source)
        self.assertIn('EmojiGradeButton(option, enabled, option.grade == selected, Modifier.weight(1f))', source)
        self.assertIn('ReviewAnswerButtons(enabled = reveal && chosen == null, selected = chosen)', (ui / 'ReviewScreen.kt').read_text())

    def test_review_generation_uses_real_blanks_safe_fallbacks_and_question_checks(self):
        domain = ASSETS / 'main/java/com/hydro/reedance/domain'
        source = (domain / 'ReviewQuestions.kt').read_text()
        for token in ['fun reviewQuestion(', 'occurrences.singleOrNull()', 'sentence.replaceRange(cloze.range, "____")', 'val choice = index % 2 == 0 && distractors.isNotEmpty()', 'واژهٔ مربوط به این معنی را بنویس.', 'fun usablePracticeQuestion(', 'options.size >= 2', 'validIds(pairs)', 'validIds(chunks)']:
            self.assertIn(token, source)
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        quiz = (ui / 'Quiz.kt').read_text()
        self.assertNotIn('private fun reviewQuestion', quiz)
        self.assertIn('filter { usablePracticeQuestion(it) }', quiz)
        self.assertIn('prepared.skipped > 0', quiz)
        colors = (ui / 'ReviewAnswerButtons.kt').read_text()
        self.assertIn('surface.luminance()', colors)
        self.assertIn('containerColor = green, contentColor = greenInk', colors)
        self.assertIn('containerColor = red, contentColor = redInk', colors)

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
        self.assertIn('textAlign = TextAlign.Center', cell)
        self.assertIn('if(rtl) TextDirection.Rtl else TextDirection.Ltr', cell)
        table = (ui / 'Components.kt').read_text().split('@Composable fun LearningTable')[1].split('@Composable fun LearningNote')[0]
        self.assertIn('LearningCell(it.cell(fa)', table)
        self.assertIn('LearningCell(cell.cell(fa)', table)

    def test_profile_has_no_placeholder_offline_storage_block(self):
        # It only showed the open lesson's title and promised a song removal that the app doesn't offer.
        profile = (ASSETS / 'main/java/com/hydro/reedance/ui/Profile.kt').read_text()
        for text in ['Offline storage', 'فضای آفلاین', 'No package installed.', 'model.lesson']:
            self.assertNotIn(text, profile)

    def test_library_tabs_filter_sort_and_remove_bookmarks_idempotently(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        library = (ui / 'Library.kt').read_text().split('@Composable fun LibraryScreen')[1]
        self.assertIn('listOf("song", "vocabulary", "grammar", "idioms", "sentences")', library)
        self.assertIn('libraryBookmarks(bookmarks, types[selected])', library)
        self.assertIn('rememberSaveable(settings.targetLanguage)', library)
        self.assertIn('LazyColumn(', library)
        self.assertNotIn('installedSongs', library)
        self.assertIn('contentType = { it.itemType }', library)
        card = (ui / 'LibraryBookmarkCard.kt').read_text()
        self.assertIn('rows.filter { it.itemType == type }.sortedByDescending { it.createdAt }', card)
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
        self.assertIn('if(mark.itemType != "song") Text(source', card)
        library = (ui / 'Library.kt').read_text()
        for token in ['withContext(Dispatchers.Default)', 'entries.subList(from, until)', '.distinctBy { it.songId }.take(4)', 'collectLatest', 'catalogById[mark.songId]']:
            self.assertIn(token, library)
        loader = (ASSETS / 'main/java/com/hydro/reedance/data/LibraryContentLoader.kt').read_text()
        for token in ['size > 4', 'lock.withLock', 'cached?.revision == revision', 'row.signedPayloadSha256', 'row.activeVersionCode', 'withContext(Dispatchers.Default)', 'items[mark.itemType to mark.itemId]']:
            self.assertIn(token, loader)

    def test_library_header_and_tabs_collapse_on_user_scroll_without_consuming_it(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        library = (ui / 'Library.kt').read_text().split('@Composable fun LibraryScreen')[1]
        for token in ['compact by remember(requestKey)', 'LibraryScrollConnection(threshold)', '.nestedScroll(scrollConnection)', 'CollapsingPillTabs(listOf(', '), selected, compact)', 'stickyHeader(key = "library-tabs")']:
            self.assertIn(token, library)
        tabs = (ui / 'CollapsingPillTabs.kt').read_text()
        self.assertIn('height(56.dp)', tabs)
        self.assertIn('contentDescription = item.description', tabs)
        self.assertIn('alpha = progress.value', tabs)
        self.assertNotIn('AnimatedVisibility', tabs)

    def test_compact_library_tabs_center_and_scroll_avoids_redundant_motion_work(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        tabs = (ui / 'Components.kt').read_text()
        collapsing = (ui / 'CollapsingPillTabs.kt').read_text()
        self.assertIn('contentAlignment = Alignment.Center', collapsing)
        self.assertIn('Modifier.clearAndSetSemantics', collapsing)
        self.assertNotIn('.animateContentSize(tween(duration))', tabs)
        self.assertNotIn('.itemEntrance()', tabs)
        library = (ui / 'Library.kt').read_text().split('@Composable fun LibraryScreen')[1]
        self.assertIn('delay(100)', library)
        self.assertIn('if(model.cachedLibraryItem(mark) == null) model.libraryItem(mark)', library)
        self.assertNotIn('animateDpAsState', library)
        self.assertNotIn('expandVertically', library)
        self.assertNotIn('shrinkVertically', library)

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
        self.assertIn('stickyHeader(key = "library-tabs")', library)
        self.assertIn('item(key = "library-heading"', library)
        self.assertNotIn('AnimatedVisibility', library)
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
        library = (ui / 'Library.kt').read_text()
        self.assertIn('listState.canScrollForward || listState.canScrollBackward', library)
        self.assertIn('if(!scrollable) scrollConnection.reset()', library)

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
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        controls = (ui / 'PackControls.kt').read_text()
        for token in ['OpenDocument', 'rememberLauncherForActivityResult', 'picker.launch',
                      'importLocalPackage', 'Choose and install rdpack', 'Local import does not verify']:
            self.assertNotIn(token, controls)
        # Internal bundled packages still require the existing secure password flow.
        self.assertIn('model.savePackPassword(password)', controls)
        self.assertIn('PasswordVisualTransformation()', controls)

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

    def test_upstream_fixture_signature_and_authenticated_ciphertext(self):
        keys, envelope = load(FIX/'keys.test.json'), load(FIX/'latest.json')
        payload = b64(envelope['payload'])
        message = b'REEDANCE-MANIFEST-V1\n'+envelope['signatureKeyId'].encode()+b'\n'+payload
        Ed25519PublicKey.from_public_bytes(b64(keys['ed25519PublicKeyBase64url'])).verify(b64(envelope['signature']), message)
        manifest = json.loads(payload)
        package = manifest['package']
        pack = (FIX/package['fileName']).read_bytes()
        self.assertEqual(package['sha256'], hashlib.sha256(pack).hexdigest())
        length = pack[8]
        header = pack[:29+length]
        self.assertEqual(b'RDPACK1\0', pack[:8])
        self.assertEqual(len(pack), 45+length+struct.unpack('>Q',pack[21+length:29+length])[0])
        nonce = pack[9+length:21+length]
        plain = AESGCM(b64(keys['aes256KeyBase64url'])).decrypt(nonce,pack[29+length:],header)
        with zipfile.ZipFile(io.BytesIO(plain)) as z:
            self.assertEqual((FIX/'lesson.json').read_bytes(), z.read('lesson.json'))
            self.assertEqual((FIX/'audio.wav').read_bytes(), z.read('audio.wav'))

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
        talk = (ui / 'ReeTalkCatalog.kt').read_text()
        self.assertIn('if(failed) GetPill({ startGet() }, tr("تلاش دوباره", "Try again"), UiIcons.Repeat) else GetPill({ startGet() })', talk)
        for source in [song, talk, (ui / 'DialoguesScreen.kt').read_text()]:
            for old in ['"Download song"', '"Download dialogue"', '"Cancel download"']:
                self.assertNotIn(old, source)

    def test_song_download_page_is_an_app_store_style_product_page(self):
        main = ASSETS / 'main/java/com/hydro/reedance'
        page = (main / 'ui/SongDownloadScreen.kt').read_text()
        # Hero: cover beside title, the Get pill, a cancel ring while installing, free / premium line.
        for token in ['@Composable private fun StoreHero(', '@Composable internal fun GetPill(', '@Composable internal fun CancelRing(',
                      'tr("پریمیوم · پیش‌نمایش رایگان", "Premium · Free preview")', 'tr("رایگان", "Free")']:
            self.assertIn(token, page)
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

    def test_every_successful_invite_gives_five_days_of_premium(self):
        # A friend who installs Reedance and signs in with the code is a successful invite: the server grants the inviter
        # five days of Premium after what is left; the app shows the rule, the days and the code in the account tab and in
        # the Premium sheet, and PremiumEntitlement turns on while the reward runs. Never granted on the device.
        java = ASSETS / 'main/java/com/hydro/reedance'
        sub = (java / 'domain/Subscription.kt').read_text()
        for token in ['internal const val InviteRewardDays = 5', 'fun updateFromVerifiedInviteReward(untilMs: Long?',
                      'mutableActive.value = storeActive || reward != null', 'val start = maxOf(currentUntilMs ?: nowMs, nowMs)',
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
                      'openPremium: () -> Unit,', '"game" -> GameScreen(model, openPremium)', '"profile" -> ProfileScreen(model, openPremium)']:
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
        for english in ['Subscribe', 'Monthly', 'Three months', 'toman', 'Reedance Premium', 'SnappPay', 'Got it', 'Payments']:
            self.assertNotIn(f'"{english}', sheet)
        tab = (ui / 'AccountTab.kt').read_text()
        self.assertIn('GroupedRow(UiIcons.FilmFilled, UiTint.Indigo, tr("دسترسی کامل به فیلم‌ها و انیمیشن‌های ری‌ویو", "Full access to ReeView films and animations")', tab)

    def test_stories_moved_from_learn_to_the_account_chart(self):
        # Stories are a kind of the account tab's chart (with their own list and sheet); Learn no longer has a Stories tile.
        java = ASSETS / 'main/java/com/hydro/reedance'
        domain = (java / 'domain/LearningCollection.kt').read_text()
        self.assertIn('Stories("stories", "داستان‌ها", "Stories")', domain)
        self.assertIn('lesson.storyObject()?.let { story -> item(CollectionKind.Stories, story, "story", story.s("title"), storyFirstMeaning(story)) }', domain)
        tab = (java / 'ui/AccountTab.kt').read_text()
        for token in ['CollectionKind.Stories -> TabTint.Stories', 'CollectionKind.Stories -> UiIcons.BookOpenFilled',
                      'CollectionKind.Stories -> StoryPreview(item.json)', 'tr("خواندن داستان", "Read the story")', 'dismissSheet { openStory() }',
                      '@Composable private fun StoryPreview(story: JsonObject)', 'SpoilerText(meaning,']:
            self.assertIn(token, tab)
        app = (java / 'ui/App.kt').read_text()
        self.assertIn('CollectionKind.Words, openSong, openStory)', app)
        self.assertNotIn('StoriesScreen(', app)
        hub = (java / 'ui/StudyHub.kt').read_text()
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
        self.assertIn('@Composable fun ProfileScreen(model: AppModel, premium: () -> Unit)', profile)
        for gone in ['tr("فضای من", "My space")', 'UiIcons.Library', 'tr("عضویت پریمیوم"', 'StarterActivity', 'library: () -> Unit']:
            self.assertNotIn(gone, profile)
        for token in ['GroupedPage(', 'PageTitle(tr("تنظیمات", "Settings")', 'UiTint.Purple', 'UiTint.Sky', 'IconBadge(UiIcons.LyricsFilled, UiTint.Pink)', 'GroupedDivider()']:
            self.assertIn(token, profile)
        tab = (ui / 'AccountTab.kt').read_text()
        for token in ['GroupedPage {', 'PremiumCard(openPremium)', '@Composable private fun PremiumCard(openPremium: () -> Unit)',
                      'PremiumEntitlement.active.collectAsStateWithLifecycle()', 'tr("مدیریت اشتراک", "Manage subscription")', 'tr("تهیهٔ پریمیوم", "Get Premium")',
                      'GroupedRow(UiIcons.LockOpen, UiTint.Red, tr("خروج از حساب", "Sign out"), destructive = true)', 'StatTile(icon, label',
                      'CollectionKind.Words -> TabTint.Words']:
            self.assertIn(token, tab)
        app = (ui / 'App.kt').read_text()
        self.assertIn('AccountTabScreen(model, targetLanguage, openCollection, openPremium)', app)
        self.assertIn('"profile" -> ProfileScreen(model, openPremium)', app)
        hub = (ui / 'StudyHub.kt').read_text()
        for token in ['GroupedPage(top = 24.dp)', 'GroupedSectionTitle(tr("کتاب‌های واژه", "Word books"), tr("واژه‌های پرکاربرد، درس به درس", "Essential words, lesson by lesson"))', 'GroupedSectionTitle(tr("تمرین و مرور", "Practice & review"))']:
            self.assertIn(token, hub)
        self.assertIn('GroupedPage(top = 24.dp)', (ui / 'Game.kt').read_text())

    def test_account_tab_with_learning_chart_invites_and_settings_gear(self):
        java = ASSETS / 'main/java/com/hydro/reedance'
        ui = java / 'ui'
        # Settings stay as they were behind the header's gear; the account is a tab of its own after Learn.
        header = (ui / 'MainHeader.kt').read_text()
        self.assertIn('AppIcon(UiIcons.Gear, tr("تنظیمات", "Settings")', header)
        self.assertNotIn('UiIcons.User,', header)
        self.assertIn('Destination(AccountRoute, tr("حساب", "Account"), UiIcons.User, UiIcons.UserFilled)', (ui / 'FloatingNavigation.kt').read_text())
        icons = load(ASSETS / 'main/assets/uicons-provenance.json')['icons']
        self.assertEqual('settings', icons['Gear']['glyph'])
        for name in ['Gear', 'UserFilled', 'UserAdd', 'Users', 'Gift']:
            self.assertTrue((ASSETS / ('main/res/drawable/' + icons[name]['drawable'] + '.xml')).is_file(), name)
        app = (ui / 'App.kt').read_text()
        for token in ['AccountRoute -> AccountTabScreen(model, targetLanguage, openCollection, openPremium)', 'CollectionRoute -> AccountRoute',
                      'page in listOf("quiz", "profile", CollectionRoute)', 'openCollection = openCollectionAction']:
            self.assertIn(token, app)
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
        # A voice's sheet plays the voice: play / pause and a seek bar (the song page's VoicePlayer), the song pauses.
        for token in ['CollectionKind.Voices -> VoicePreview(model, item)', 'SheetVoicePlayer(model, item)',
                      'val player = remember(item) { VoicePlayer(context) }', 'DisposableEffect(player) { onDispose { player.release() } }',
                      'player.toggle(boxId, source, duration)', 'player.seek(boxId, source, duration, target.toLong())',
                      'if(!playing) model.pause()', 'LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }']:
            self.assertIn(token, tab)
        self.assertIn('internal suspend fun voiceAudio(songId: String, box: JsonObject): File?', (java / 'data/AppModel.kt').read_text())
        domain = (java / 'domain/LearningCollection.kt').read_text()
        for token in ['Words("words", "واژه‌ها", "Words")', 'Voices("voices", "ویس‌ها", "Voices")', 'Grammar("grammar", "گرامر و نکته‌ها"',
                      'Questions("questions", "سؤال‌ها"', 'seenWords.add(item.title.lowercase().trim())']:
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
        for token in ['val needsSetup = !settings.onboardingComplete || session == null', 'LaunchedEffect(ready, needsSetup, signedOut) { if(ready && needsSetup && signedOut) setupOpen = true }',
                      'inSetup -> Setup(showWelcome = !settings.onboardingComplete) {', 'if(!settings.onboardingComplete) model.completeOnboarding()', 'AccountSync()']:
            self.assertIn(token, app)
        self.assertLess(app.index('inSetup -> Setup('), app.index('else -> MainShell('))
        setup = (java / 'ui/Setup.kt').read_text()
        for token in ['@Composable internal fun Setup(showWelcome: Boolean, onFinished: () -> Unit)',
                      'AccountSignIn(onSignedIn = onFinished, intro = showWelcome)']:
            self.assertIn(token, setup)
        ui = (java / 'ui/Account.kt').read_text()
        for token in ['@Composable internal fun AccountSignIn(onSignedIn: () -> Unit, intro: Boolean)', '@Composable internal fun AccountSync()',
                      '@Composable private fun SetupHeader(step: AccountStep, canGoBack: Boolean, onBack: () -> Unit, rise: Float, reveal: Float,',
                      'BackHandler(enabled = step == AccountStep.CODE) { back() }',
                      'SetupFieldLabel(tr("شمارهٔ موبایل", "Mobile number"), tr("الزامی", "Required"), required = true)',
                      'SetupFieldLabel(tr("کد دعوت", "Invite code"), tr("اختیاری", "Optional"), required = false)',
                      'Text("+98"', 'KeyboardType.Phone', 'KeyboardType.NumberPassword', 'tr("ویرایش شماره", "Edit number")', 'tr("ارسال دوباره کد"',
                      'challenge.testCode?.let', 'PressButton(onClick', '@Composable internal fun AccountSettingsSection()', 'repository.signOut()']:
            self.assertIn(token, ui)
        for gone in ['AccountSheetHost', 'tr("انصراف", "Cancel"), fontWeight', 'inviteOpen', 'tr("کد دعوت دارم"']:
            self.assertNotIn(gone, ui)
        # The account is no longer inside Settings: it has its own tab after Learn (AccountTab.kt).
        self.assertNotIn('AccountSettingsSection()', (java / 'ui/Profile.kt').read_text())
        for name in ['SongDownloadScreen.kt', 'Song.kt', 'ReeTalkCatalog.kt', 'ReeViewCatalog.kt', 'Premium.kt', 'AccountTab.kt']:
            text = (java / 'ui' / name).read_text()
            self.assertNotIn('requireSignIn', text, name)
            self.assertNotIn('requestSignIn', text, name)
        self.assertIn('val onGet: () -> Unit = { if(bundled) model.installBundledPackage(songId) else model.installPackage(songId) }',
                      (java / 'ui/SongDownloadScreen.kt').read_text())

    def test_playback_pages_can_like_downloaded_content_with_its_count(self):
        # After downloading: like a song on its playback card and a ReeTalk lesson in its reader header, with the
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
        reetalk = (ui / 'ReeTalkCatalog.kt').read_text()
        self.assertIn('LikePill(rememberContentLikes(CommentThread(CommentThreadKind.REETALK, scenario.id), scenario.likeCount))', reetalk)

    def test_reetalk_download_page_matches_the_song_store_page(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        talk = (ui / 'ReeTalkCatalog.kt').read_text()
        for token in ['@Composable private fun ColumnScope.ReeTalkStorePage(', 'StoreHeroLayout(', 'ComingSoonPill()', 'CancelRing(fraction) { job?.cancel() }',
                      '@Composable private fun ReeTalkFacts(', 'rememberStoreSocial(thread ?: CommentThread(CommentThreadKind.REETALK, scenario.id), scenario.likeCount,',
                      'LikesAndComments(social.likes, social.comments,', 'subjectFa = "این گفت‌وگو"',
                      'if(storeDiscussion && commentThread != null) CommentsPane(commentThread, Modifier.weight(1f), focusComposer = writeComment)',
                      'seeAll = { writeComment = false; section = 1 }, write = { writeComment = true; section = 1 }',
                      'internal fun similarReeTalkLessons(', 'tr("محتوای مشابه", "You Might Also Like")',
                      'if(locked) openPremium() else openScenario(entry.topicIndex, entry.lessonIndex)',
                      'entry.get("likeCount")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt)']:
            self.assertIn(token, talk)
        self.assertNotIn('ReeTalkDownloadDetails', talk)
        # Back from the comments returns to the download page first.
        self.assertIn('section == 1 -> section = 0', talk)
        song = (ui / 'SongDownloadScreen.kt').read_text()
        for token in ['@Composable internal fun StoreHeroLayout(', '@Composable internal fun rememberStoreSocial(', '@Composable internal fun LikesAndComments(',
                      'subjectFa = "این آهنگ"', '@Composable internal fun StoreSectionTitle(']:
            self.assertIn(token, song)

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
        self.assertIn('OutlinedTextField(value = query', source)
        self.assertIn('LazyVerticalGrid', source)
        self.assertIn('withContext(Dispatchers.IO)', source)
        self.assertIn('🇬🇧', source)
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
        self.assertIn('shape = CircleShape', nav)
        self.assertIn('shadowElevation = 2.dp', nav)
        self.assertIn('AnimatedVisibility(!compact', nav)
        self.assertIn('if(active) destination.filled else destination.outline', nav)
        self.assertIn('52.dp else 20.dp', nav)
        app = (ASSETS / 'main/java/com/hydro/reedance/ui/App.kt').read_text()
        self.assertIn('.nestedScroll(scrollConnection)', app)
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
        for path in (ASSETS / 'main/java/com/hydro/reedance/ui').glob('*.kt'):
            if path.name != 'PressFeedback.kt':
                self.assertIsNone(re.search(r'\b(?:Button|TextButton|OutlinedButton|IconButton|FilledIconButton|RadioButton|Switch|FilterChip)\(', path.read_text()), str(path))
        nav = (ASSETS / 'main/java/com/hydro/reedance/ui/FloatingNavigation.kt').read_text()
        self.assertNotIn('secondaryContainer', nav)

    def test_overlay_navigation_and_splash_resources(self):
        import xml.etree.ElementTree as ET
        app = (ASSETS / 'main/java/com/hydro/reedance/ui/App.kt').read_text()
        self.assertIn('LocalOverlayBottomInset provides if(independent) 0.dp else padding.calculateBottomPadding()', app)
        self.assertNotIn('Box(Modifier.padding(padding)', app)
        for name in ['Catalog.kt','Library.kt','Profile.kt','Starter.kt']:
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
        self.assertIn('items(lines.take(access.limit("lyrics")), key =', song)
        nav = (ui / 'FloatingNavigation.kt').read_text()
        self.assertIn('heightIn(min = slotHeight)', nav)
        self.assertIn('labelSmall.lineHeight.toDp()', nav)
        self.assertNotIn('if(compact)', nav[nav.index('val slotHeight'):nav.index('// Keep')])

    def test_centered_brand_and_persistent_song_language_picker(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        header = (ui / 'MainHeader.kt').read_text()
        for token in ['ReedanceBottomSheet', 'Modifier.weight(1f)', 'slideInVertically', 'slideOutVertically', 'repeatOnLifecycle(Lifecycle.State.STARTED)', 'if(!reduced && !paused)', 'clearAndSetSemantics']:
            self.assertIn(token, header)
        self.assertIn('private val songLanguages = TARGET_LANGUAGES', header)
        languages = (ASSETS / 'main/java/com/hydro/reedance/domain/TargetLanguages.kt').read_text()
        for code in ['en', 'tr', 'es', 'ko', 'de', 'fr', 'ru']:
            self.assertIn('TargetLanguage("' + code + '"', languages)
        app = (ui / 'App.kt').read_text()
        self.assertIn('MainHeader(settings.targetLanguage, model::targetLanguage', app)
        self.assertNotIn('LocalFaValue', app)
        self.assertNotIn('model.language(if', app)
        catalog = (ui / 'Catalog.kt').read_text()
        self.assertIn('s.s("language") == targetLanguage', catalog)
        self.assertNotIn('flag = R.drawable.flag_', catalog)
        self.assertNotIn('var language', catalog)
        settings = (ASSETS / 'main/java/com/hydro/reedance/data/Settings.kt').read_text()
        self.assertIn('val targetLanguage: String = "en"', settings)
        self.assertIn('stringPreferencesKey("target_language")', settings)
        self.assertIn('ChoiceRow(listOf("English", "فارسی")', (ui / 'Profile.kt').read_text())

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
        tile = (ui / 'Catalog.kt').read_text().split('@Composable private fun SongTile')[1]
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
        self.assertIn('SongTitle(song.s("title"), premium = song.s("access") == "paid")', catalog)
        song = (ui / 'Song.kt').read_text()
        for section in ['lyrics', 'grammar', 'vocabulary']:
            self.assertIn('take(access.limit("' + section + '"))', song)
        self.assertIn('take(access.limit(type))', song)
        self.assertIn('if(access.preview) item(key = "subscription")', song)
        self.assertIn('if(!access.preview) items(data.a("vocabularyTables")', song)
        premium = (ui / 'Premium.kt').read_text()
        self.assertIn('Modifier.blur(7.dp)', premium)
        self.assertNotIn('JsonObject', premium)  # never compose hidden lesson text/actions
        policy = (ASSETS / 'main/java/com/hydro/reedance/domain/ContentAccess.kt').read_text()
        self.assertIn('"vocabulary" -> 5', policy)
        self.assertIn('"lyrics" -> 3', policy)
        self.assertIn('else -> 2', policy)
        self.assertIn('.take(40)', policy)

    def test_local_reminders_permissions_search_and_hearts(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        catalog = (ui / 'Catalog.kt').read_text()
        search = catalog[catalog.index('if(!home) item(key = "filters"'):catalog.index('fun songItems(')]
        self.assertIn('OutlinedTextField(value = query', search)
        self.assertIn('home || query.isBlank()', catalog)
        for name in ['Catalog.kt', 'Profile.kt']:
            self.assertIn('DeveloperCredit()', (ui / name).read_text())
        hearts = (ui / 'Hearts.kt').read_text()
        for token in ['positionInRoot()', 'Canvas(Modifier.matchParentSize())', 'origin.y - t *', 'job?.cancel()', 'if(reduced)']:
            self.assertIn(token, hearts)
        app = (ui / 'App.kt').read_text()
        self.assertIn('HeartOverlay {', app)
        self.assertIn('!settings.onboardingComplete -> Setup(model)', app)
        manifest = (ASSETS / 'main/AndroidManifest.xml').read_text()
        for permission in ['WRITE_EXTERNAL_STORAGE', 'READ_EXTERNAL_STORAGE', 'MANAGE_EXTERNAL_STORAGE', 'SCHEDULE_EXACT_ALARM']:
            self.assertNotIn(permission, manifest)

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
        app = (java / 'ui/App.kt').read_text()
        self.assertIn('produceState<List<ReeTalkTopic>?>(null, context, settings.targetLanguage, contentRevision)', app)
        self.assertIn('if(reeTalkLanguage[0] != settings.targetLanguage) value = null', app)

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
        for token in ['cancelUniqueWork("learning-reminders")', 'cancelUniqueWork("learning-reminder-stages")', 'deleteNotificationChannel("learning_reminders")']:
            self.assertIn(token, model)

    def test_supplied_header_icon(self):
        header = (ASSETS / 'main/java/com/hydro/reedance/ui/MainHeader.kt').read_text()
        self.assertIn('R.drawable.reedance_header', header)
        self.assertNotIn('R.drawable.reedance_logo', header)
        png = (ASSETS / 'main/res/drawable-nodpi/reedance_header.png').read_bytes()
        self.assertEqual(b'\x89PNG\r\n\x1a\n', png[:8])
        self.assertEqual(6, png[25])
        provenance = load(ASSETS / 'main/assets/brand-icons-provenance.json')
        self.assertTrue(provenance['ico_header']['source'].endswith('/ico_header.png'))

    def test_search_dismissal(self):
        source = ASSETS / 'main/java/com/hydro/reedance'
        search = (source / 'ui/SearchDismiss.kt').read_text()
        for token in ['BackHandler(session.focused)', 'PointerEventPass.Initial', '!session.bounds.contains', 'focus.clearFocus(force = true)', 'keyboard?.hide()']:
            self.assertIn(token, search)
        self.assertNotIn('.consume()', search)
        catalog = (source / 'ui/Catalog.kt').read_text()
        self.assertIn('shape = RoundedCornerShape(20.dp)', catalog)
        self.assertIn('onFocusChanged', catalog)
        self.assertIn('KeyboardActions(onSearch', catalog)

    def test_cover_clips_every_draw_and_resets_resource_state(self):
        source = (ASSETS / 'main/java/com/hydro/reedance/ui/Catalog.kt').read_text()
        self.assertIn('onDrawWithContent { clipPath(outline)', source)
        self.assertIn('addRoundRect(RoundRect(', source)
        self.assertIn('if(resource == null) null else withContext', source)
        self.assertNotIn('if(value == null)', source)

    def test_home_pager_and_real_persian_activity_ledger(self):
        source = ASSETS / 'main/java/com/hydro/reedance'
        pager = (source / 'ui/HomePager.kt').read_text()
        for token in ['HorizontalPager(', 'pageCount = { 2 }', 'fa_IR@calendar=persian', 'getActualMaximum(Calendar.DAY_OF_MONTH)', 'TimeZone.getTimeZone(zone.id)', 'day > month.today', 'ACTIVE_DAY_MILLIS']:
            self.assertIn(token, pager)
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

    def test_explore_magnifier_and_draw_only_banner_gradient(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        catalog = (ui / 'Catalog.kt').read_text()
        self.assertIn('leadingIcon = { AppIcon(UiIcons.Search, null, Modifier.size(20.dp)) }', catalog)
        provenance = load(ASSETS / 'main/assets/uicons-provenance.json')
        self.assertEqual('search', provenance['icons']['Search']['glyph'])
        self.assertEqual('Regular Rounded', provenance['icons']['Search']['style'])
        gradient = (ui / 'BannerGradient.kt').read_text()
        for token in ['Canvas(modifier)', 'withFrameNanos', 'repeatOnLifecycle(Lifecycle.State.STARTED)', 'animate && !reduced', 'RuntimeShader(FLUID_SHADER)', 'Brush.radialGradient']:
            self.assertIn(token, gradient)
        self.assertLess(gradient.index('Canvas(modifier)'), gradient.index('val t = seconds'))
        for token in ['fbm(p + warp * 2.6', 'float ribbon = exp(', 'float grain =', 'Build.VERSION.SDK_INT >= 33', 'else drawFluidFallback(t)', '32_000_000L']:
            self.assertIn(token, gradient)
        pager = (ui / 'HomePager.kt').read_text()
        self.assertIn('BannerGradient(animate, Modifier.matchParentSize())', pager)
        self.assertIn('animate = visible && pager.currentPage == 0', pager)
        self.assertIn('boundsInWindow()', pager)

    def test_banner_progress_and_vertical_message_cycle_stay_inside(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        pager = (ui / 'HomePager.kt').read_text()
        self.assertIn('BannerMessages(explore, animate, Modifier.fillMaxSize().padding(26.dp))', pager)
        messages = (ui / 'BannerMessages.kt').read_text()
        for token in ['BANNER_MESSAGE_MILLIS = 6_000', 'repeatOnLifecycle(Lifecycle.State.STARTED)', 'animate && !reduced', 'progress.animateTo(1f', 'index = (index + 1) % bannerCopies.size', 'progress.snapTo(0f)', 'slideInVertically(tween(450)) { it }', 'slideOutVertically(tween(450)) { -it }', 'LinearProgressIndicator(progress = { progress.value }', 'Modifier.weight(1f)']:
            self.assertIn(token, messages)
        self.assertLess(messages.index('PressButton(explore,'), messages.index('LinearProgressIndicator('))
        self.assertIn('YOUR RHYTHM. YOUR WORDS.', messages)

    def test_all_sheets_follow_active_theme_palette(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        sheet = (ui / 'ReedanceBottomSheet.kt').read_text()
        for token in ['val colors = MaterialTheme.colorScheme', 'containerColor = colors.surfaceContainerLow', 'contentColor = colors.onSurface', 'color = colors.onSurfaceVariant', 'tonalElevation = 0.dp']:
            self.assertIn(token, sheet)
        for name in ['MainHeader.kt', 'LearningCards.kt']:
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
        self.assertIn('dismissSheet { onLanguage(language.code) }', (ui / 'MainHeader.kt').read_text())
        for name in ['BannerGradient.kt', 'BannerMessages.kt', 'MainHeader.kt']:
            source = (ui / name).read_text()
            self.assertIn('LocalBackgroundMotion.current.paused', source)
            self.assertIn('!paused', source)

    def test_headers_have_consistent_opaque_background(self):
        ui = ASSETS / 'main/java/com/hydro/reedance/ui'
        theme = (ui / 'Theme.kt').read_text()
        header = theme[theme.index('@Composable internal fun HeaderSurface'):]
        for token in ['color = MaterialTheme.colorScheme.background', 'tonalElevation = 0.dp', 'shadowElevation = 0.dp']:
            self.assertIn(token, header)
        self.assertIn('if(page != "song") HeaderSurface {', (ui / 'App.kt').read_text())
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
        self.assertIn('model.dueReviewCards()', quiz)

class ReeViewAssetTests(unittest.TestCase):
    # REEVIEW_ANDROID_FA.md §13: the bundled schema is Studio's self-contained copy, unchanged.
    SCHEMA = ASSETS / 'main/assets/reeview.schema.json'

    def test_schema_matches_contract_copy(self):
        self.assertEqual(self.SCHEMA.read_bytes(), (ROOT / 'contracts/reeview/reeview.android.schema.json').read_bytes())

    def test_fixture_film_is_valid(self):
        schema = load(self.SCHEMA)
        Draft202012Validator.check_schema(schema)
        errors = list(Draft202012Validator(schema).iter_errors(load(ASSETS / 'test/resources/reeview/reeview.v1.json')))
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

    def test_reeview_is_a_main_tab_with_its_own_home(self):
        ui = ROOT / 'android/app/src/main/java/com/hydro/reedance/ui'
        swipe = (ui / 'MainTabSwipe.kt').read_text(encoding='utf-8')
        nav = (ui / 'FloatingNavigation.kt').read_text(encoding='utf-8')
        study = (ui / 'StudyHub.kt').read_text(encoding='utf-8')
        app = (ui / 'App.kt').read_text(encoding='utf-8')
        home = (ui / 'ReeViewHome.kt').read_text(encoding='utf-8')
        catalog = (ui / 'ReeViewCatalog.kt').read_text(encoding='utf-8')
        # Between Explore and Learn, out of Learn (the account tab follows Learn).
        self.assertIn('listOf("home", "explore", ReeViewRoute, StudyHubRoute, AccountRoute)', swipe)
        self.assertIn('Destination(ReeViewRoute, tr("ری‌ویو", "ReeView"), UiIcons.Film, UiIcons.FilmFilled)', nav)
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
        # After the banners and ReeTalk, before the songs (which get their own section title).
        self.assertLess(feed.index('item(key = "dialogue-categories"'), feed.index('item(key = "home-films"'))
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
        self.assertIn('ReeViewQuestionAudio(sentence?.lineId == line.s("id"), { toggle(line) }) { hear(line, .75f) }', card)

    def test_catalog_films_and_debug_catalog(self):
        # The release catalog lists the published films (Iyanu is film 01: dl.reedance.ir/reeview/01/01.rdpack and its
        # cover beside it, any image extension). A fixed file name is replaced in place on every Studio build (each build
        # is a new version with a new hash), so like song packs nothing is pinned: the version comes from inside the pack.
        # A hash or version that is listed must be well formed; the size is optional and approximate.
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
            if 'packageSha256' in film: self.assertRegex(film['packageSha256'], r'^[0-9a-f]{64}$')
            if 'packageVersion' in film:
                self.assertIsInstance(film['packageVersion'], int)
                self.assertGreaterEqual(film['packageVersion'], 1)
            self.assertTrue(film['titleFa'] and film['titleEn'] and film['summaryFa'] and film['cardCount'] > 0)
        iyanu = next(f for f in release['films'] if f['movieId'] == 'en-iyanu-the-war-of-twin-princes')
        self.assertEqual(('https://dl.reedance.ir/reeview/01/01.rdpack', 'free', 24),
            (iyanu['packageUrl'], iyanu['access'], iyanu['cardCount']))
        self.assertNotIn('packageSha256', iyanu)
        self.assertNotIn('packageVersion', iyanu)
        # The debug catalog replaces the release one in debug builds: every release film plus the fixture film.
        debug = load(ASSETS / 'debug/assets/reeview_catalog.json')
        self.assertEqual(release['films'], debug['films'][:len(release['films'])])
        film, = [f for f in debug['films'] if f['movieId'] == 'en-the-lighthouse-keeper']
        pack, = (ASSETS / 'test/resources/reeview').glob('v000001-*.rdpack')
        self.assertEqual(film['packageSha256'], hashlib.sha256(pack.read_bytes()).hexdigest())
        self.assertEqual(film['packageSizeBytes'], pack.stat().st_size)
        self.assertTrue(film['packageUrl'].startswith('https://raw.githubusercontent.com/khodehydro/reedance-android/'))
        self.assertTrue(film['packageUrl'].endswith('/' + pack.name))

    def test_reeview_covers_are_allowed_on_the_cdn(self):
        source = (ASSETS / 'main/java/com/hydro/reedance/ui/CoverUrls.kt').read_text()
        self.assertIn('private val reeViewPath = Regex("/reeview/[0-9]{2}/[0-9]{2}$ext")', source)
        self.assertIn('url.encodedPath.matches(reeViewPath)', source)

if __name__ == '__main__': unittest.main(verbosity=2)
