package com.hydro.reedance.install

/** The pack (AES-256-GCM) key for a header key id. Studio has exactly one: [StudioEmbeddedKeys.PACK_KEY_ID]. */
object PackDistributionKey {
    fun load(keyId: String): ByteArray {
        require(keyId == StudioEmbeddedKeys.PACK_KEY_ID) { "App update required: unknown encryption key '$keyId'" }
        return StudioEmbeddedKeys.packKey()
    }
}
