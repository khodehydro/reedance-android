# Artists and remote artwork

## Registering an artist

Artists live in `android/app/src/main/assets/artists.json`:

```json
{ "id": "selena-gomez", "name": "Selena Gomez", "nameFa": "سلنا گومز", "language": "en", "imageUrl": "" }
```

- A registered artist shows in Explore ▸ Artists (for its `language`) before any song exists, labelled *Coming soon*.
- Songs join the artist automatically when their catalog `artist` equals `name` (case and spacing are ignored).
- Home's artist strip lists only artists that already have songs.
- `imageUrl` is the profile photo; when empty, the first song cover (or initials) is used.

## Allowed image hosts

Remote images are only fetched over HTTPS, port 443, with no query string, from:

- `raw.githubusercontent.com` (any path), e.g. the `khodehydro/Drop` repository;
- `dl.reedance.ir` under `/artists/<slug>.(png|jpg|jpeg|webp)`, `/reeview/<NN>/<NN>.(png|jpg|jpeg|webp)` (film cover),
  and `/songs/<lang>/<artist NN>/<NN>.(png|jpg|jpeg|webp)` (artist photo) or `/songs/<lang>/<artist NN>/<song NN>/<NN>.…` (song cover).

Other URLs are ignored and the placeholder is shown.

## Caching

`ui/RemoteCover.kt` downloads each image once, keeps the original bytes in app storage
(`noBackupFilesDir/remote-artwork`, up to 64 MB / 256 files, least recently used evicted)
and decoded copies in memory. Song covers, artist photos and film
covers all use it, so revisiting screens or restarting the app uses no data for images already
seen. The cache is keyed by URL: to replace an image, publish it under a new file name.

## Song packs (no manifests)

Since Studio 1.0.28 a song release is the `.rdpack` alone; no `latest.json`/`manifests/` ship in the app
(Android 0.1.7 removed `assets/packs/`). A song is referenced from `pack_distribution_default.json` with its
pack link only:

```json
"<songId>": { "language": "en", "packageUrl": "https://dl.reedance.ir/songs/en/01/NN/NN.rdpack" }
```

The link's host must be in `allowedHosts`. Two file names work (`install/DirectSongPack.kt`):

- **Fixed** `NN.rdpack` (our host layout): to publish a new version, upload the new Studio export **under the
  same name**, replacing the old file. The version is read from `release.contentVersionCode` inside the pack, so
  each new export must have a higher version than the one users already have (Studio raises it on every export).
- **Versioned** `vNNNNNN-<sha256>.rdpack` (the Studio's own name): version and hash are checked from the name too.

The installer downloads (≤ 256 MiB), decrypts with `enc-main` (AES-GCM rejects any changed byte), validates the
lesson fully and requires its `songId`/language to equal the catalog entry. A lower version than one installed or
seen is refused; the installed version again is "already installed". Remote signed manifests (`manifestUrl`) still
work for older songs, and win when an entry has both.

Links follow `https://dl.reedance.ir/songs/<lang>/<artist NN>/<song NN>/<song NN>.(png|rdpack)`.
Selena Gomez is artist `01` (photo `…/songs/en/01/01.jpg`), Ed Sheeran `02` (photo `…/songs/en/02/02.jpg`).
Current entries:

| Song | songId | Version | Cover | Package |
|---|---|---|---|---|
| 01 A Year Without Rain | `selena-gomez-a-year-without-rain` | from pack | `…/songs/en/01/01/01.png` | `…/songs/en/01/01/01.rdpack` |
| 02 Come & Get It | `selena-gomez-come-get-it` | from pack | `…/songs/en/01/02/02.png` | `…/songs/en/01/02/02.rdpack` |
| 03 It Ain't Me (with Selena Gomez) | `selena-gomez-it-ain-t-me-with-selena-gomez` | from pack | `…/songs/en/01/03/03.png` | `…/songs/en/01/03/03.rdpack` |
| 04 Kill Em With Kindness | `selena-gomez-kill-em-with-kindness` | from pack | `…/songs/en/01/04/04.png` | `…/songs/en/01/04/04.rdpack` |
| 05 Let Me Get Me | `selena-gomez-let-me-get-me` | from pack | `…/songs/en/01/05/05.png` | `…/songs/en/01/05/05.rdpack` |
| 06 Look At Her Now | `selena-gomez-look-at-her-now` | from pack | `…/songs/en/01/06/06.png` | `…/songs/en/01/06/06.rdpack` |

### 02 · Ed Sheeran (`ed-sheeran`)

43 lessons, numbered by the list order of the content folder `reedance-doc/reedance/en/02` (alphabetical). The link,
the folder and the image of a song all carry that number. The catalog's `vocabularyCount`, `grammarCount`,
`counts.sentences.total`, `counts.notes.total` and `questionCount` — what the song page's *What's Included* block
shows — are counted from each song's own draft. Studio 1.0.76 dropped the story (`hasStory: false`) and the packs
have **no voice yet**: nothing declares `voices`, and the app hides the voice tab on its own (`SongVoices.hasVoice`).
Three lessons are free — **Perfect (29)**, **Shape of You (33)** and **Thinking out Loud (41)**; the other 40 are
Premium (`access: "paid"`, which is the catalog's word for `premium`: `domain/PackAccess.kt`). A pack's own
`access.tier` is what the installer records, so the Studio export of a Premium song has to say `premium` in its pack.

| Song | songId | Level | Cover | Package |
|---|---|---|---|---|
| 01 A Little More | `a-little-more` | B1 | …/02/01/01.png † | `…/02/01/01.rdpack` |
| 02 American Town | `american-town` | B1 | …/02/02/02.png | `…/02/02/02.rdpack` |
| 03 Azizam | `azizam` | A2 | …/02/01/01.png † | `…/02/03/03.rdpack` |
| 04 Bad Habits | `bad-habits` | B1 | …/02/04/04.png | `…/02/04/04.rdpack` |
| 05 Bloodstream | `bloodstream` | B1 | …/02/05/05.png | `…/02/05/05.rdpack` |
| 06 Blue | `blue` | B1 | …/02/06/06.png | `…/02/06/06.rdpack` |
| 07 Boat | `boat` | B1 | …/02/07/07.png | `…/02/07/07.rdpack` |
| 08 Camera | `camera` | B1 | …/02/01/01.png † | `…/02/08/08.rdpack` |
| 09 Castle on the Hill | `castle-on-the-hill` | B1 | …/02/09/09.png † | `…/02/09/09.rdpack` |
| 10 Celestial | `celestial` | B1 | …/02/10/10.png | `…/02/10/10.rdpack` |
| 11 Curtains | `curtains` | B1 | …/02/11/11.png | `…/02/11/11.rdpack` |
| 12 Don't | `don-t` | B1 | …/02/12/12.png | `…/02/12/12.rdpack` |
| 13 Don’t Look Down | `don-t-look-down` | B1 | …/02/01/01.png † | `…/02/13/13.rdpack` |
| 14 End Of Youth | `end-of-youth` | B1 | …/02/14/14.png | `…/02/14/14.rdpack` |
| 15 Eyes Closed | `eyes-closed` | B1 | …/02/15/15.png | `…/02/15/15.rdpack` |
| 16 F64 | `f64` | B1 | …/02/16/16.png | `…/02/16/16.rdpack` |
| 17 Freedom | `freedom` | B1 | …/02/01/01.png † | `…/02/17/17.rdpack` |
| 18 Galway Girl | `galway-girl` | B1 | …/02/09/09.png † | `…/02/18/18.rdpack` |
| 19 Give Me Love | `give-me-love` | B1 | …/02/19/19.png | `…/02/19/19.rdpack` |
| 20 Happier | `happier` | B1 | …/02/09/09.png † | `…/02/20/20.rdpack` |
| 21 Heaven | `heaven` | B1 | …/02/01/01.png † | `…/02/21/21.rdpack` |
| 22 I Don't Care (with Justin Bieber) | `i-don-t-care-with-justin-bieber` | B1 | …/02/22/22.png | `…/02/22/22.rdpack` |
| 23 I See Fire | `i-see-fire` | B1 | …/02/23/23.png | `…/02/23/23.rdpack` |
| 24 In Other Words | `in-other-words` | B1 | …/02/01/01.png † | `…/02/24/24.rdpack` |
| 25 Lego House | `lego-house` | B1 | …/02/25/25.png | `…/02/25/25.rdpack` |
| 26 Magical | `magical` | B1 | …/02/26/26.png | `…/02/26/26.rdpack` |
| 27 Merry Christmas | `merry-christmas` | B1 | …/02/27/27.png | `…/02/27/27.rdpack` |
| 28 Old Phone | `old-phone` | B1 | …/02/01/01.png † | `…/02/28/28.rdpack` |
| 29 Perfect | `ed-sheeran-perfect` | B1 | …/02/09/09.png † | `…/02/29/29.rdpack` |
| 30 Photograph | `photograph` | B1 | …/02/30/30.png | `…/02/30/30.rdpack` |
| 31 Sapphire | `sapphire` | B1 | …/02/01/01.png † | `…/02/31/31.rdpack` |
| 32 Satellite | `satellite` | B1 | …/02/01/01.png † | `…/02/32/32.rdpack` |
| 33 Shape of You | `shape-of-you` | B1 | …/02/09/09.png † | `…/02/33/33.rdpack` |
| 34 Shivers | `shivers` | B1 | …/02/34/34.png | `…/02/34/34.rdpack` |
| 35 Sing | `sing` | B1 | …/02/35/35.png | `…/02/35/35.rdpack` |
| 36 Skeletons | `skeletons` | B1 | …/02/01/01.png † | `…/02/36/36.rdpack` |
| 37 Supermarket Flowers | `supermarket-flowers` | B1 | …/02/09/09.png † | `…/02/37/37.rdpack` |
| 38 Symmetry | `symmetry` | B1 | …/02/01/01.png † | `…/02/38/38.rdpack` |
| 39 Tenerife Sea | `tenerife-sea` | B1 | …/02/39/39.png | `…/02/39/39.rdpack` |
| 40 The A Team | `the-a-team` | B1 | …/02/40/40.png | `…/02/40/40.rdpack` |
| 41 Thinking out Loud | `ed-sheeran-thinking-out-loud` | B1 | …/02/41/41.png | `…/02/41/41.rdpack` |
| 42 Visiting Hours | `visiting-hours` | B1 | …/02/42/42.png | `…/02/42/42.rdpack` |
| 43 You Need Me, I Don't Need You | `you-need-me-i-don-t-need-you` | B1 | …/02/43/43.png | `…/02/43/43.rdpack` |

**Updating one lesson in place:** artist 02's links are the fixed `NN.rdpack` names, so a new Studio export replaces the
old file under the same name — the app pins no version anywhere, reads `release.contentVersionCode` from inside the pack
and shows «به‌روزرسانی» as soon as the host's `Last-Modified`/`ETag`/length says the file changed (installing a lower
version than the one on the phone is refused). *A Little More* is at **pack version 3**; the app needs no change for it.

† Two groups share a picture instead of one file per lesson:

- **A Little More, Azizam, Camera, Don't Look Down, Freedom, Heaven, In Other Words, Old Phone, Sapphire, Satellite,
  Skeletons, Symmetry** → the first song's `…/02/01/01.png`;
- **Castle on the Hill, Galway Girl, Happier, Perfect, Shape of You, Supermarket Flowers** → the first song of that
  group, `…/02/09/09.png`.

`ui/RemoteCover.kt` caches by URL, so each picture is downloaded once and every row of a group shows it. Everything
else (the song's own folder, its `.rdpack` and its number) stays per song.
