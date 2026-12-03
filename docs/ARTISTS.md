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

## Songs with an in-project manifest

A Studio export's signed `latest.json` (plus its versioned copy) can ship inside the APK:

```
android/app/src/main/assets/packs/<songId>/latest.json
android/app/src/main/assets/packs/<songId>/manifests/vNNNNNN-<sha256>.json
```

and be referenced from `pack_distribution_default.json`:

```json
"<songId>": { "manifestAsset": "packs/<songId>/latest.json", "language": "en", "packageUrl": "https://…/vNNNNNN-<sha256>.rdpack" }
```

The song shows in the catalog right away; *Download* stays disabled until `packageUrl` is set
(its host must also be listed in `allowedHosts`). The installer verifies the manifest signature,
then the package's size and SHA-256 against it before decrypting. Manifests are signed with
Studio's fixed key `sig-studio-embedded`, which every build (debug, fastDemo and release) trusts
(`install/StudioEmbeddedKeys.kt`, see `docs/interop/STUDIO_EMBEDDED_QA_FA.md`).

Links follow `https://dl.reedance.ir/songs/<lang>/<artist NN>/<song NN>/<song NN>.(png|rdpack)`.
Selena Gomez is artist `01` (photo `…/songs/en/01/01.jpg`). Current entries:

| Song | songId | Version | Cover | Package |
|---|---|---|---|---|
| 01 A Year Without Rain | `selena-gomez-a-year-without-rain` | v1 | `…/songs/en/01/01/01.png` | `…/songs/en/01/01/01.rdpack` |
| 02 Come & Get It | `selena-gomez-come-get-it` | v1 | `…/songs/en/01/02/02.png` | `…/songs/en/01/02/02.rdpack` |
| 03 It Ain't Me (with Selena Gomez) | `selena-gomez-it-ain-t-me-with-selena-gomez` | v1 | `…/songs/en/01/03/03.png` | `…/songs/en/01/03/03.rdpack` |
| 04 Kill Em With Kindness | `selena-gomez-kill-em-with-kindness` | v1 | `…/songs/en/01/04/04.png` | `…/songs/en/01/04/04.rdpack` |
| 05 Let Me Get Me | `selena-gomez-let-me-get-me` | v1 | `…/songs/en/01/05/05.png` | `…/songs/en/01/05/05.rdpack` |
| 06 Look At Her Now | `selena-gomez-look-at-her-now` | v1 | `…/songs/en/01/06/06.png` | `…/songs/en/01/06/06.rdpack` |
