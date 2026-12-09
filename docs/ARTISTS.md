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
- `dl.reedance.ir` under `/reetalk/<lang>/<NN>/<digits>.(png|jpg|jpeg|webp)`, `/artists/<slug>.(png|jpg|jpeg|webp)`,
  and `/songs/<lang>/<artist NN>/<NN>.(png|jpg|jpeg|webp)` (artist photo) or `/songs/<lang>/<artist NN>/<song NN>/<NN>.…` (song cover).

Other URLs are ignored and the placeholder is shown.

## Caching

`ui/RemoteCover.kt` downloads each image once, keeps the original bytes in app storage
(`noBackupFilesDir/remote-artwork`, up to 64 MB / 256 files, least recently used evicted)
and decoded copies in memory. Song covers, artist photos and ReeTalk topic/season/dialogue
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
Selena Gomez is artist `01` (photo `…/songs/en/01/01.jpg`). Current entries:

| Song | songId | Version | Cover | Package |
|---|---|---|---|---|
| 01 A Year Without Rain | `selena-gomez-a-year-without-rain` | from pack | `…/songs/en/01/01/01.png` | `…/songs/en/01/01/01.rdpack` |
| 02 Come & Get It | `selena-gomez-come-get-it` | from pack | `…/songs/en/01/02/02.png` | `…/songs/en/01/02/02.rdpack` |
| 03 It Ain't Me (with Selena Gomez) | `selena-gomez-it-ain-t-me-with-selena-gomez` | from pack | `…/songs/en/01/03/03.png` | `…/songs/en/01/03/03.rdpack` |
| 04 Kill Em With Kindness | `selena-gomez-kill-em-with-kindness` | from pack | `…/songs/en/01/04/04.png` | `…/songs/en/01/04/04.rdpack` |
| 05 Let Me Get Me | `selena-gomez-let-me-get-me` | from pack | `…/songs/en/01/05/05.png` | `…/songs/en/01/05/05.rdpack` |
| 06 Look At Her Now | `selena-gomez-look-at-her-now` | from pack | `…/songs/en/01/06/06.png` | `…/songs/en/01/06/06.rdpack` |
