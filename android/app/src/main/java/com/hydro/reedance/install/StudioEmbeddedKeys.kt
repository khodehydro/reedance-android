package com.hydro.reedance.install

/**
 * The fixed key material shared with Reedance Studio (reedance-desktop `src/main/crypto/appkey.ts`,
 * `docs/ANDROID_PACK_SPEC.md` §1). Studio exports every song and ReeTalk pack with exactly these keys,
 * so every build (debug, fastDemo and release) uses them. Nothing is provisioned at build time and
 * nothing is asked from the user.
 *
 * They are distribution material, not secrets: they keep generic tools out of the `.rdpack` format.
 * Song packs (Studio 1.0.28+) are installed straight from the catalog link: only HTTPS from allowed
 * hosts, AES-GCM, full lesson validation, the catalog's songId/language and a version that only grows
 * (`DirectSongPack`). ReeTalk packs are pinned by size and SHA-256 in `reetalk_catalog.json`.
 */
internal object StudioEmbeddedKeys {
    const val PACK_KEY_ID = "enc-main"
    const val SIGNING_KEY_ID = "sig-studio-embedded"
    private const val PACK_KEY_HEX = "54a096a2fab980c58aae27f6b92e2716ea5c55ad8de1644c37fc4717ed0f2000"
    private const val SIGNING_PUBLIC_KEY_HEX = "a5ee7bee7a114353c169baf6a50ae3ceb25002418a71632ecf2b012e84ebd4e3"

    /** A fresh copy each call: callers wipe it after use. */
    fun packKey(): ByteArray = hex(PACK_KEY_HEX)

    fun signingPublicKey(): ByteArray = hex(SIGNING_PUBLIC_KEY_HEX)

    /** The only signer Studio uses; any other `signatureKeyId` is rejected by [com.hydro.reedance.contract.PackVerifier.manifest]. */
    fun publicKeys(): Map<String, ByteArray> = mapOf(SIGNING_KEY_ID to signingPublicKey())

    private fun hex(value: String): ByteArray = ByteArray(value.length / 2) { value.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
