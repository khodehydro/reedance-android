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
- `dl.reedance.ir` under `/reetalk/<lang>/<NN>/<digits>.(png|jpg|jpeg|webp)` and `/artists/<slug>.(png|jpg|jpeg|webp)`.

Other URLs are ignored and the placeholder is shown.

## Caching

`ui/RemoteCover.kt` downloads each image once, keeps the original bytes in app storage
(`noBackupFilesDir/remote-artwork`, up to 64 MB / 256 files, least recently used evicted)
and decoded copies in memory. Song covers, artist photos and ReeTalk topic/season/dialogue
covers all use it, so revisiting screens or restarting the app uses no data for images already
seen. The cache is keyed by URL: to replace an image, publish it under a new file name.
