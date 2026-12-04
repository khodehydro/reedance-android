# Reference snapshot and native mapping

- Repository: `khodehydro/reedance`
- Branch: `arena/e6a6294d-reedance`
- Inspected snapshot: `fbe07e4ed8356fa8f23f5376d8b3618409ec6743`
- Imported on: 2026-11-13
- Architecture briefs preserved under `docs/reference/`; contracts under `contracts/v1/` are unchanged copies.

Reviewed sources: README, all seven architecture documents, schema/fixture files, App/Starter/Quiz/Profile/CardDeck/LearningBlocks components, data modules, review/offline/splash helpers and associated CSS. Reference runtime is React/Vite; this app does not execute it.

## Data and assets

- Original `logo.png` → a 512px resized copy in `res/drawable-nodpi/reedance_logo.png`; six byte-identical reference covers in `drawable-nodpi`, with underscores required by resource names. Nodpi avoids automatic density upscaling.
- `starterData.js` → `assets/starter.json`, including all three languages, Persian approximate readings and tables.
- `midnight-avenue.json` + `enrichDemoLesson` + `demoQuiz` → debug-only lesson JSON using unchanged v1 schema. The converter removes web-only keys and supplies stable line/lexeme references, examples, audio metadata and credits. It is a developer demo migration, NOT a substitute for human approval/Windows publishing.
- Original 64-second generated instrumental WAV is debug-only. Demo text is not sung lyrics. No famous-song audio was introduced.
- Estedad from `aminabedi68/Estedad` (the website's font; Regular/Bold/Black, provenance in `assets/fonts-provenance.json`), Manrope from `google/fonts`, both with bundled OFL notices. Korean song text uses the system Korean font; device QA remains required.
- Android icons now use the same official Uicons Regular Rounded 3.3.1 outlines as the web. `scripts/import_uicons.py` converts those outlines to native vector drawables; provenance and the original license are bundled. The owner requested removal of UI attribution; original license and provenance remain bundled. Publisher licensing requirements must be reviewed before public release.

## Motion translation

Reference deck timing: arrive 390ms with cubic bezier (0.19,0.85,0.3,1), leave 220ms, reveal 260ms; entry from inline-start and exit toward inline-end, mirrored in RTL; two decorative back sheets. The native deck uses those timing values, scale and mirrored slide; back sheets remain decorative and outgoing sheet loses input/semantics. Exact tilt/promotion choreography and interaction timing still need native/React video comparison. Whole-page entry transitions have been removed for immediate navigation; only local filter/deck motions remain. Reduced-motion preference and device animator setting disable custom deck/page entry motions.

## Native boundaries

Shared UI model is an Android ViewModel; Room stores user state, DataStore preferences, Media3 service audio. Files live in private app storage. No server account is implied by “guest”. The app currently ships one Android module with package-level boundaries; splitting into Gradle feature/core modules should follow when the production installer and more songs are added.

Current demo is intentionally labelled as a local install, not “download complete”. A local file hash is not a publisher signature. The release build is blocked rather than pretending that missing endpoints/keys, updater and security gates are ready.

Current typography (0.1.5) uses bundled Estedad Regular/Bold across Persian and English app text, the same font and weights as the landing page; the Reedance wordmark (header, share poster, splash outline) uses Estedad Black. Song-language text keeps one complete font per language: Estedad for en/es/tr/de/fr, Manrope for Russian (Cyrillic), the system Korean font for Korean, and the system font for IPA lines (Estedad lacks some IPA symbols). Only the system splash remains; it is held until local initialization finishes.

Navigation active states additionally use official Solid Rounded outlines from the same 3.3.1 package. Circular country flag PNGs are derived from the reference SVGs; no emoji rendering dependency is used in language-filter buttons.
