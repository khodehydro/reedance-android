package com.hydro.reedance

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/**
 * The desktop's subscription vectors (`contracts/v1/fixtures/entitlement/vectors.json`, PREMIUM_ACCESS_ANDROID_FA.md
 * §13.1): 19 evaluations, 6 accepts and 6 locks, all exactly. The signature check here is the JDK's Ed25519; the app's
 * BouncyCastle verifier is tested in [EntitlementVerifierTest].
 */
class EntitlementTest {
    private val vectors = JsonParser.parseString(javaClass.getResourceAsStream("/entitlement/vectors.json")!!.readBytes().decodeToString()).asJsonObject
    private val keys: Map<String, ByteArray> = vectors.getAsJsonObject("keys").entrySet().associate { (id, key) -> id to Entitlement.b64(key.asString)!! }

    /** The JDK's Ed25519 (raw 32-byte key wrapped in its X.509 prefix). */
    private val verify: Verify = { keyId, message, signature ->
        keys[keyId]?.let { raw ->
            val prefix = byteArrayOf(0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00)
            val key = KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(prefix + raw))
            Signature.getInstance("Ed25519").run { initVerify(key); update(message); verify(signature) }
        }
    }

    private fun clock(o: JsonObject) = DeviceClock(o.get("wallMs").asLong, o.get("elapsedMs").asLong, o.get("bootCount").asInt)
    private fun stored(o: JsonObject?): StoredEntitlement? = o?.let { Entitlement.storedOf(it.toString())!! }

    @Test fun constantsMatchTheDesktop() {
        assertEquals(vectors.get("domain").asString, Entitlement.DOMAIN)
        assertEquals(vectors.get("clockToleranceMs").asLong, Entitlement.CLOCK_TOLERANCE_MS)
    }

    @Test fun everyEvaluationVector() {
        val cases = vectors.getAsJsonArray("evaluate").map { it.asJsonObject }
        assertEquals(19, cases.size)
        cases.forEach { case ->
            val name = case.get("name").asString
            val stored = case.get("stored")?.takeUnless { it.isJsonNull }?.asJsonObject
            val result = Entitlement.evaluate(stored(stored), case.get("deviceId").asString, clock(case.getAsJsonObject("clock")), verify)
            val expect = case.getAsJsonObject("expect")
            assertEquals(name, expect.get("active").asBoolean, result.active)
            assertEquals(name, expect.get("reason").asString, result.reason)
            assertEquals(name, expect.get("trustedNowMs").asLong, result.trustedNowMs)
            assertEquals(name, expect.get("remainingMs").asLong, result.remainingMs)
            assertEquals(name, expect.get("clockMovedBack").asBoolean, result.clockMovedBack)
            assertEquals(name, expect.get("nextHighWaterMs").asLong, result.nextHighWaterMs)
        }
    }

    @Test fun everyAcceptVector() {
        val cases = vectors.getAsJsonArray("accept").map { it.asJsonObject }
        assertEquals(6, cases.size)
        cases.forEach { case ->
            val name = case.get("name").asString
            val previous = case.get("previous")?.takeUnless { it.isJsonNull }?.asJsonObject
            val env = Entitlement.envelopeOf(case.getAsJsonObject("envelope"))!!
            val result = Entitlement.accept(env, stored(previous), case.get("deviceId").asString, clock(case.getAsJsonObject("clock")), verify)
            val expect = case.getAsJsonObject("expect")
            if(expect.get("ok").asBoolean) {
                assertTrue(name, result is AcceptResult.Ok)
                assertEquals(name, stored(expect.getAsJsonObject("stored")), (result as AcceptResult.Ok).stored)
                // What is saved reads back the same (the envelope's strings untouched).
                assertEquals(name, result.stored, Entitlement.storedOf(Entitlement.toJson(result.stored)))
            } else assertEquals(name, AcceptResult.Refused(expect.get("reason").asString), result)
        }
    }

    @Test fun everyLockVector() {
        val cases = vectors.getAsJsonArray("locks").map { it.asJsonObject }
        assertEquals(6, cases.size)
        cases.forEach { case ->
            val tiers = case.getAsJsonArray("sourceTiers").map { AccessTier.parse(it.asString)!! }
            assertEquals(case.get("name").asString, case.get("expectOpen").asBoolean, isItemOpen(tiers, case.get("entitlementActive").asBoolean))
        }
    }

    @Test fun base64AndStoredFileRefusals() {
        assertNull(Entitlement.b64("ab=c"))
        assertNull(Entitlement.b64("ab+c"))
        assertNull(Entitlement.b64("abcde")) // length % 4 == 1
        assertArrayEquals("hi".toByteArray(), Entitlement.b64("aGk")!!)
        assertNull(Entitlement.storedOf("{}"))
        assertNull(Entitlement.storedOf("not json"))
        assertNull(Entitlement.envelopeOf(JsonParser.parseString("""{"keyId":"ent-1","payload":1,"signature":"x"}""").asJsonObject))
    }

    /** The live object over a fake store: it opens with a kept envelope, saves the high-water mark, accepts a renewal and forgets everything at sign-out. */
    @Test fun premiumEntitlementFollowsTheStore() {
        val case = vectors.getAsJsonArray("evaluate").map { it.asJsonObject }.first { it.get("name").asString == "active-same-boot" }
        val renewal = vectors.getAsJsonArray("accept").map { it.asJsonObject }.first { it.get("name").asString == "renewal-online" }
        var kept: StoredEntitlement? = stored(case.getAsJsonObject("stored"))
        var now = clock(case.getAsJsonObject("clock"))
        val source = object : PremiumEntitlement.Source {
            override val deviceId = case.get("deviceId").asString
            override val verify = this@EntitlementTest.verify
            override fun read() = kept
            override fun write(stored: StoredEntitlement) { kept = stored }
            override fun clear() { kept = null }
            override fun clock() = now
        }
        PremiumEntitlement.updateFromVerifiedInviteReward(null, now.wallMs)
        PremiumEntitlement.attach(source)
        assertTrue(PremiumEntitlement.active.value)
        assertEquals(now.wallMs, kept!!.highWaterMs) // an hour later than the sync: saved
        assertEquals(5L, PremiumEntitlement.knownSeq())

        now = clock(renewal.getAsJsonObject("clock"))
        assertTrue(PremiumEntitlement.accept(Entitlement.envelopeOf(renewal.getAsJsonObject("envelope"))!!) is AcceptResult.Ok)
        assertEquals(6L, PremiumEntitlement.knownSeq())
        assertTrue(PremiumEntitlement.active.value)
        // The old envelope no longer goes back in.
        assertEquals(AcceptResult.Refused("older"), PremiumEntitlement.accept(case.getAsJsonObject("stored").getAsJsonObject("envelope").let { Entitlement.envelopeOf(it)!! }))

        // Past the end (and the clock turned back afterwards): off, and stays off.
        now = DeviceClock(1_805_104_800_000L, now.elapsedMs + 1, now.bootCount)
        PremiumEntitlement.refreshLocal()
        assertFalse(PremiumEntitlement.active.value)
        assertEquals("expired", PremiumEntitlement.state.value!!.reason)
        now = DeviceClock(1_795_773_600_000L, now.elapsedMs + 1, now.bootCount + 1)
        PremiumEntitlement.refreshLocal()
        assertFalse(PremiumEntitlement.active.value)
        assertTrue(PremiumEntitlement.state.value!!.clockMovedBack)

        PremiumEntitlement.signOut()
        assertNull(kept)
        assertEquals("no-entitlement", PremiumEntitlement.state.value!!.reason)
    }
}
