package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.domain.DeviceClock
import com.hydro.reedance.domain.Entitlement
import com.hydro.reedance.install.EntitlementKeys
import org.junit.Assert.*
import org.junit.Test

/** The app's own verifier (BouncyCastle Ed25519, what runs on the phone) on the desktop's vectors, and the key table rule. */
class EntitlementVerifierTest {
    private val vectors = JsonParser.parseString(javaClass.getResourceAsStream("/entitlement/vectors.json")!!.readBytes().decodeToString()).asJsonObject

    @Test fun bouncyCastleAgreesWithEveryEvaluationVector() {
        val verify = EntitlementKeys.verifier(EntitlementKeys.table(includeTest = true))
        vectors.getAsJsonArray("evaluate").map { it.asJsonObject }.forEach { case ->
            val stored = case.get("stored")?.takeUnless { it.isJsonNull }?.let { Entitlement.storedOf(it.toString()) }
            val c = case.getAsJsonObject("clock")
            val result = Entitlement.evaluate(stored, case.get("deviceId").asString,
                DeviceClock(c.get("wallMs").asLong, c.get("elapsedMs").asLong, c.get("bootCount").asInt), verify)
            assertEquals(case.get("name").asString, case.getAsJsonObject("expect").get("reason").asString, result.reason)
        }
    }

    @Test fun releaseNeverTrustsTheTestKey() {
        assertFalse("ent-test-1" in EntitlementKeys.table(includeTest = false))
        assertTrue("ent-test-1" in EntitlementKeys.table(includeTest = true))
    }
}
