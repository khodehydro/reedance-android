package com.hydro.reedance.install

/**
 * The fixed pack key shared with Reedance Studio (reedance-desktop `src/main/crypto/appkey.ts`,
 * `docs/ANDROID_PACK_SPEC.md` §1). Studio exports every song and ReeView pack with exactly this key,
 * so every build (debug, fastDemo and release) uses them. Nothing is provisioned at build time and
 * nothing is asked from the user.
 *
 * It is distribution material, not a secret: they keep generic tools out of the `.rdpack` format.
 * Packs are installed straight from the catalog link: only HTTPS from allowed hosts, AES-GCM, full
 * content validation, the catalog's identity/language and the catalog's `packageVersion` (`DirectSongPack`). Since
 * Studio 1.0.72 there is no manifest, so no signing key either: the GCM tag authenticates every byte.
 */
internal object StudioEmbeddedKeys {
    const val PACK_KEY_ID = "enc-main"
    private const val PACK_KEY_HEX = "54a096a2fab980c58aae27f6b92e2716ea5c55ad8de1644c37fc4717ed0f2000"

    /** A fresh copy each call: callers wipe it after use. */
    fun packKey(): ByteArray = hex(PACK_KEY_HEX)

    private fun hex(value: String): ByteArray = ByteArray(value.length / 2) { value.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
