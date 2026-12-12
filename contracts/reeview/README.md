# ReeView contract (`urn:reedance:reeview:v1`)

Language learning with film scenes. The Android side follows `docs/interop/REEVIEW_ANDROID_FA.md`
(copied from reedance-desktop `arena/0bd4efcc-reedance-desktop` @ `f42da9d`, Studio 1.0.51); that guide is authoritative.

| File | Source | Used by |
|---|---|---|
| `reeview.android.schema.json` | Studio `contracts/reeview.android.schema.json` (`npm run schema:reeview-android`), copied unchanged | `android/app/src/main/assets/reeview.schema.json` must be byte-identical (checked by `scripts/test_assets.py`) |

- Pack: `RDPACK1` container, `enc-main`; the ZIP holds only `reeview.json` (deflate, ≤ 4 MiB) and `clip-c-1.mp4` … `clip-c-35.mp4` (stored).
- Validation order: schema → RV1–RV12 (`install/ReeViewValidation.kt`) → exact file set → per-clip mime, `ftyp`, SHA-256 and media metadata.
- Fixtures (the sample film `en-the-lighthouse-keeper`, v1 and v2 packs, invalid cases): `android/app/src/test/resources/reeview/`.
- Catalog: `android/app/src/main/assets/reeview_catalog.json` (empty in release); `android/app/src/debug/assets/reeview_catalog.json` lists the fixture film for debug builds.

When Studio regenerates the schema, copy it to both places in the same commit.
