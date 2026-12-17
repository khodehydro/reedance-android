package com.hydro.reedance.contract

import com.google.gson.*
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.hydro.reedance.data.*
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Pure JVM protocol primitives: strict JSON, canonical Base64URL, sha256 and the in-memory pack reader. */
object PackVerifier {
    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
    fun base64(value: String): ByteArray {
        require(value.matches(Regex("[A-Za-z0-9_-]+"))) { "Non-canonical Base64URL" }
        val bytes = Base64.getUrlDecoder().decode(value)
        require(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes) == value)
        return bytes
    }
    fun strictJson(bytes: ByteArray, limit: Int): JsonObject {
        require(bytes.size <= limit)
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        val reader = JsonReader(StringReader(text)).apply { strictness = Strictness.STRICT }
        fun read(depth: Int): JsonElement {
            require(depth <= 64) { "Excessive nesting" }
            return when(reader.peek()) {
                JsonToken.BEGIN_OBJECT -> JsonObject().apply {
                    reader.beginObject()
                    while(reader.hasNext()) { val key = reader.nextName(); require(!has(key)) { "Duplicate key: $key" }; add(key, read(depth + 1)) }
                    reader.endObject()
                }
                JsonToken.BEGIN_ARRAY -> JsonArray().apply { reader.beginArray(); while(reader.hasNext()) add(read(depth + 1)); reader.endArray() }
                JsonToken.STRING -> JsonPrimitive(reader.nextString())
                JsonToken.NUMBER -> JsonPrimitive(reader.nextString().toBigDecimal())
                JsonToken.BOOLEAN -> JsonPrimitive(reader.nextBoolean())
                JsonToken.NULL -> { reader.nextNull(); JsonNull.INSTANCE }
                else -> error("Invalid JSON")
            }
        }
        val result = read(0).asJsonObject
        require(reader.peek() == JsonToken.END_DOCUMENT)
        reader.close()
        return result
    }
    /**
     * Bounded in-memory `RDPACK1` reader (tests and fixtures; the installer streams). The header (magic, key id, nonce,
     * plaintext length) is the AAD; the GCM tag authenticates every byte, so no whole-file hash is needed (Studio 1.0.72).
     */
    fun decrypt(pack: ByteArray, aesKeys: Map<String, ByteArray>): ByteArray {
        require(pack.size <= 8 * 1024 * 1024) { "Fixture verifier size limit" }
        require(pack.size >= 46 && pack.copyOfRange(0, 8).contentEquals("RDPACK1\u0000".toByteArray()))
        val length = pack[8].toInt() and 255; require(length in 1..32 && pack.size >= 45 + length)
        val id = String(pack, 9, length, Charsets.US_ASCII)
        require(id.matches(Regex("enc-[a-z0-9-]+")))
        val key = aesKeys[id] ?: error("App update required: unknown encryption key")
        require(key.size == 32)
        val headerLength = 29 + length
        val plainLength = ByteBuffer.wrap(pack, 21 + length, 8).order(ByteOrder.BIG_ENDIAN).long
        require(plainLength in 1..8L * 1024 * 1024 && pack.size.toLong() == 45 + length + plainLength)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce(pack)))
        cipher.updateAAD(pack, 0, headerLength)
        return cipher.doFinal(pack, headerLength, pack.size - headerLength).also { require(it.size.toLong() == plainLength) }
    }

    /** The 12-byte nonce of a pack header (Studio 1.0.72 derives it from the content: HMAC-SHA256, see CRYPTO.md). */
    fun nonce(pack: ByteArray): ByteArray {
        val length = pack[8].toInt() and 255
        return pack.copyOfRange(9 + length, 21 + length)
    }
}
