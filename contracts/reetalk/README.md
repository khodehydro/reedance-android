# ReeTalk manifests (source records)

Signed ReeTalk manifests copied unchanged from `khodehydro/reetalk-docs` (`سناریو/<language>/manifest/<dialogueId>/`).
They are not shipped in the APK. The app installs ReeTalk packs through the direct-link profile:
`android/app/src/main/assets/reetalk_catalog.json` → `scenarioMetadata[<dialogueId>]` pins
`downloadBytes`, `downloadSha256` and `contentVersionCode`, which must equal `package.sizeBytes`,
`package.sha256` and `contentVersionCode` of the signed `latest.json` here.
`scripts/test_assets.py` (`test_reetalk_manifests_are_signed_and_match_catalog_pins`) checks the
Ed25519 signature and these pins for every dialogue in this folder.

Adding a dialogue (e.g. `en-t02-s02`):

1. Copy `manifest/<dialogueId>/` (with `latest.json` and `manifests/`) to `manifests/<language>/<dialogueId>/`.
2. Add `scenarioMetadata[<dialogueId>]` to the catalog. CDN links: `https://dl.reedance.ir/reetalk/<language>/<TT>/<TTSS>.rdpack`
   and cover `.../<TTSS>.png`; the season cover is `topicMetadata["<language>-t<TT>"].coverUrl = .../<TT>/<TT>.png`.
   Other languages (e.g. `tr`) share the topics and lesson slots of English, so their `coverUrl` and season cover
   are the English links (`reetalk/en/<TT>/<TTSS>.png`, `reetalk/en/<TT>/<TT>.png`): one download and one cache file per image.
   Covers may be uploaded as png, jpg, jpeg, webp, …: the app tries the listed link, then the same name with
   jpg, png, webp and jpeg, and decodes whatever format the bytes are.
   Since Android 0.1.5 (Studio 1.0.24) a pack may omit the cover (`dialogue.json` + audio, no `media.cover`);
   the reader then shows this catalog `coverUrl`. Packs with a cover inside install exactly as before.
3. `titleEn`, `level`, `titleFa` and `learningStats` (turns, words, grammar, phrases, questions) come from the dialogue JSON.
4. Update `packageManifestSourceRevision` / `scenarioStatsSourceRevision` to the reetalk-docs commit used.
