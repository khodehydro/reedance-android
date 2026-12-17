package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.contract.PackVerifier as V
import com.hydro.reedance.data.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.util.zip.ZipInputStream
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** The `RDPACK1` container (docs/CRYPTO.md, Studio 1.0.72): the golden `v000001.rdpack` with `keys.test.json`. */
class PackVerifierTest {
    private fun bytes(name: String) = javaClass.getResourceAsStream("/$name")!!.readBytes()
    private fun keys() = JsonParser.parseString(String(bytes("keys.test.json"))).asJsonObject
    private fun testKeys() = mapOf(keys().s("encryptionKeyId") to V.base64(keys().s("aes256KeyBase64url")))
    private fun reject(block: () -> Unit) { try { block() } catch(_: Exception) { return }; fail("Expected rejection") }
    private fun entries(zip: ByteArray): Map<String, ByteArray> {
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zip)).use { input -> while(true) { val e = input.nextEntry ?: break; entries[e.name] = input.readBytes() } }
        return entries
    }

    /** §5 case 1: decrypts with the test key, and the header nonce is the fixture's `nonceBase64url`. */
    @Test fun goldenPackDecryptsWithTheTestKey() {
        val pack = bytes("v000001.rdpack")
        assertArrayEquals(V.base64(keys().s("nonceBase64url")), V.nonce(pack))
        val files = entries(V.decrypt(pack, testKeys()))
        assertEquals(setOf("lesson.json", "audio.wav"), files.keys)
        assertArrayEquals(bytes("lesson.json"), files["lesson.json"])
        assertArrayEquals(bytes("audio.wav"), files["audio.wav"])
    }

    /** The nonce is derived from the content (CRYPTO.md): HMAC-SHA256(key, label ‖ keyId ‖ 0 ‖ u64be(plen) ‖ zip)[0, 12). */
    @Test fun nonceIsDerivedFromTheContent() {
        val pack = bytes("v000001.rdpack")
        val zip = V.decrypt(pack, testKeys())
        val keyId = keys().s("encryptionKeyId").toByteArray(Charsets.US_ASCII)
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(V.base64(keys().s("aes256KeyBase64url")), "HmacSHA256")) }
        mac.update("reedance-pack/1/nonce\u0000".toByteArray(Charsets.US_ASCII)); mac.update(keyId); mac.update(0.toByte())
        mac.update(ByteBuffer.allocate(8).putLong(zip.size.toLong()).array()); mac.update(zip)
        assertArrayEquals(mac.doFinal().copyOf(12), V.nonce(pack))
    }

    /** §5 case 2: the same pack decrypted twice gives the same files (and the same bytes). */
    @Test fun decryptingTwiceGivesTheSameFiles() {
        val pack = bytes("v000001.rdpack")
        val first = V.decrypt(pack, testKeys())
        val second = V.decrypt(pack.copyOf(), testKeys())
        assertArrayEquals(first, second)
        val a = entries(first); val b = entries(second)
        assertEquals(a.keys, b.keys)
        a.forEach { (name, data) -> assertArrayEquals(name, data, b[name]) }
    }

    @Test fun duplicateKeysTrailingJsonAndPaddedBase64AreRejected() {
        reject { V.strictJson("{\"x\":1,\"x\":2}".toByteArray(), 100) }
        reject { V.base64("YQ==") }
        reject { V.strictJson("{} {}".toByteArray(), 100) }
        reject { V.strictJson(byteArrayOf(0xff.toByte()), 100) }
    }

    @Test fun unknownKeyIdIsRefused() {
        reject { V.decrypt(bytes("v000001.rdpack"), mapOf("enc-main" to ByteArray(32))) }
    }

    @Test fun gcmTagHeaderAndNonceTamperingIsRejected() {
        val pack = bytes("v000001.rdpack")
        val length = pack[8].toInt() and 255
        // The tag, the ciphertext, the nonce and the plaintext length (part of the AAD).
        for(offset in listOf(pack.size - 1, pack.size - 20, 9 + length, 21 + length + 7)) {
            val copy = pack.copyOf(); copy[offset] = (copy[offset].toInt() xor 1).toByte()
            reject { V.decrypt(copy, testKeys()) }
        }
    }
}
