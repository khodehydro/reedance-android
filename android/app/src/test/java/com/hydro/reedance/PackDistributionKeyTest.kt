package com.hydro.reedance

import com.hydro.reedance.contract.PackVerifier
import com.hydro.reedance.install.PackDistributionKey
import com.hydro.reedance.install.StudioEmbeddedKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File

/** Reedance Studio exports with one fixed key pair (reedance-desktop docs/ANDROID_PACK_SPEC.md §1), in every build type. */
class PackDistributionKeyTest {
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }

    @Test fun encMainIsTheStudioPackKey() {
        assertEquals("54a096a2fab980c58aae27f6b92e2716ea5c55ad8de1644c37fc4717ed0f2000", hex(PackDistributionKey.load("enc-main")))
        assertEquals("a5ee7bee7a114353c169baf6a50ae3ceb25002418a71632ecf2b012e84ebd4e3", hex(StudioEmbeddedKeys.signingPublicKey()))
        // Each call returns its own copy, so wiping one after decryption never breaks the next install.
        PackDistributionKey.load("enc-main").fill(0)
        assertEquals("54a096a2", hex(PackDistributionKey.load("enc-main")).take(8))
    }

    @Test(expected = IllegalArgumentException::class)
    fun unknownDistributionKeyIdsAreRejected() {
        PackDistributionKey.load("enc-not-provisioned")
    }

    @Test fun bundledSongManifestsVerifyWithTheEmbeddedStudioSigner() {
        val packs = File("src/main/assets/packs").listFiles()!!.filter { it.name.startsWith("selena-gomez-") }
        check(packs.size >= 6)
        for(dir in packs) {
            val payload = PackVerifier.manifest(File(dir, "latest.json").readBytes(), StudioEmbeddedKeys.publicKeys(), dir.name, "en")
            assertEquals("enc-main", payload.getAsJsonObject("package").get("encryptionKeyId").asString)
        }
    }

    @Test fun manifestsFromAnyOtherSignerAreRejected() {
        val dir = File("src/main/assets/packs/selena-gomez-come-get-it")
        val other = mapOf("sig-other" to StudioEmbeddedKeys.signingPublicKey())
        assertThrows(IllegalStateException::class.java) {
            PackVerifier.manifest(File(dir, "latest.json").readBytes(), other, dir.name, "en")
        }
    }
}
