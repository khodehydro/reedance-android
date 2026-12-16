package com.hydro.reedance.domain

import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * The offline subscription (PREMIUM_ACCESS_ANDROID_FA.md §5–§7), line for line the desktop's `src/shared/entitlement.ts`.
 * The server signs a small JSON with Ed25519; the app only verifies it, keeps it (encrypted, `EntitlementFileStore`) and
 * decides offline with a clock that never goes back. Pure: the signature check is passed in ([Verify]), so the unit
 * tests run the desktop's vectors unchanged.
 */
data class EntPeriod(val id: String, val startsAtMs: Long, val endsAtMs: Long, val days: Long)
data class EntPayload(
    val userId: String, val deviceId: String, val seq: Long, val status: String, val plan: String,
    val subscriptionCount: Long, val totalDays: Long, val activeFromMs: Long, val expiresAtMs: Long,
    val serverTimeMs: Long, val maxOfflineMs: Long?, val periods: List<EntPeriod>,
)
data class EntEnvelope(val keyId: String, val payload: String, val signature: String)
data class DeviceClock(val wallMs: Long, val elapsedMs: Long, val bootCount: Int)
data class ClockAnchor(val serverTimeMs: Long, val elapsedMs: Long, val bootCount: Int)
data class StoredEntitlement(val envelope: EntEnvelope, val anchor: ClockAnchor, val highWaterMs: Long, val highestSeq: Long)
data class EntEvaluation(
    val active: Boolean, val reason: String, val trustedNowMs: Long, val remainingMs: Long,
    val expiresAtMs: Long, val clockMovedBack: Boolean, val nextHighWaterMs: Long, val payload: EntPayload?,
)
sealed interface AcceptResult {
    data class Ok(val stored: StoredEntitlement) : AcceptResult
    data class Refused(val reason: String) : AcceptResult
}

/** (keyId, message, signature) → true / false, or null when the key id is unknown. */
typealias Verify = (String, ByteArray, ByteArray) -> Boolean?

object Entitlement {
    const val DOMAIN = "reedance-entitlement-v1\n"
    const val CLOCK_TOLERANCE_MS = 5 * 60 * 1000L
    private const val MAX_TIME_MS = 8_640_000_000_000_000L
    private val B64URL = Regex("^[A-Za-z0-9_-]*$")

    /** Unpadded base64url only (the regex keeps the same refusals as the desktop: no `=`, `+`, `/`, length % 4 ≠ 1). */
    fun b64(text: String): ByteArray? {
        if(!B64URL.matches(text) || text.length % 4 == 1) return null
        return runCatching { java.util.Base64.getUrlDecoder().decode(text) }.getOrNull()
    }

    fun signedMessage(payload: ByteArray): ByteArray = DOMAIN.toByteArray(Charsets.UTF_8) + payload

    private fun JsonObject.int(name: String, min: Long, max: Long = MAX_TIME_MS): Long? {
        val e = get(name) ?: return null
        if(!e.isJsonPrimitive || !e.asJsonPrimitive.isNumber) return null
        val d = runCatching { e.asBigDecimal.stripTrailingZeros() }.getOrNull() ?: return null
        if(d.scale() > 0) return null
        val v = runCatching { d.longValueExact() }.getOrNull() ?: return null
        return if(v in min..max) v else null
    }
    private fun JsonObject.text(name: String, max: Int): String? {
        val e = get(name) ?: return null
        if(!e.isJsonPrimitive || !e.asJsonPrimitive.isString) return null
        return e.asString.takeIf { it.length in 1..max }
    }

    fun parsePayload(o: JsonObject): EntPayload? {
        if(o.int("v", 1, 1) == null) return null
        val userId = o.text("userId", 128) ?: return null
        val deviceId = o.text("deviceId", 128) ?: return null
        val plan = o.text("plan", 64) ?: return null
        val seq = o.int("seq", 1, Long.MAX_VALUE) ?: return null
        val statusEl = o.get("status")
        val status = if(statusEl != null && statusEl.isJsonPrimitive && statusEl.asJsonPrimitive.isString) statusEl.asString else return null
        if(status !in setOf("active", "expired", "none", "revoked")) return null
        val count = o.int("subscriptionCount", 0, Long.MAX_VALUE) ?: return null
        val totalDays = o.int("totalDays", 0, Long.MAX_VALUE) ?: return null
        val from = o.int("activeFromMs", 0) ?: return null
        val expires = o.int("expiresAtMs", 0) ?: return null
        val server = o.int("serverTimeMs", 0) ?: return null
        val maxOfflineEl = o.get("maxOfflineMs") ?: return null // the key must be there: null or a number
        val maxOffline = if(maxOfflineEl.isJsonNull) null else (o.int("maxOfflineMs", 1, Long.MAX_VALUE) ?: return null)
        val periodsEl = o.get("periods")
        if(periodsEl == null || !periodsEl.isJsonArray || periodsEl.asJsonArray.size() > 50) return null
        val periods = periodsEl.asJsonArray.map { p ->
            if(!p.isJsonObject) return null
            val po = p.asJsonObject
            val id = po.text("id", 128) ?: return null
            val s = po.int("startsAtMs", 0) ?: return null
            val e = po.int("endsAtMs", 0) ?: return null
            val days = po.int("days", 1, Long.MAX_VALUE) ?: return null
            if(e <= s) return null
            EntPeriod(id, s, e, days)
        }
        if(status == "active" && expires <= from) return null
        return EntPayload(userId, deviceId, seq, status, plan, count, totalDays, from, expires, server, maxOffline, periods)
    }

    /** The payload, or one of "malformed" / "unknown-key" / "bad-signature". */
    fun open(env: EntEnvelope, verify: Verify): Pair<EntPayload?, String?> {
        if(env.keyId.length !in 1..64) return null to "malformed"
        val payload = b64(env.payload); val sig = b64(env.signature)
        if(payload == null || sig == null || sig.size != 64 || payload.isEmpty() || payload.size > 16384) return null to "malformed"
        when(verify(env.keyId, signedMessage(payload), sig)) {
            null -> return null to "unknown-key"
            false -> return null to "bad-signature"
            true -> Unit
        }
        val text = runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(payload)).toString()
        }.getOrNull() ?: return null to "malformed"
        val obj = runCatching { JsonParser.parseString(text) }.getOrNull()?.takeIf { it.isJsonObject }?.asJsonObject ?: return null to "malformed"
        return (parsePayload(obj) ?: return null to "malformed") to null
    }

    /** §7.1: never before the highest time seen, nor (same boot) before the anchor plus the monotonic time since. */
    fun trustedNow(stored: StoredEntitlement, serverTimeMs: Long, clock: DeviceClock): Pair<Long, Boolean> {
        var floor = maxOf(stored.highWaterMs, serverTimeMs)
        val sameBoot = clock.bootCount >= 0 && clock.bootCount == stored.anchor.bootCount && clock.elapsedMs >= stored.anchor.elapsedMs
        if(sameBoot) floor = maxOf(floor, stored.anchor.serverTimeMs + (clock.elapsedMs - stored.anchor.elapsedMs))
        return maxOf(clock.wallMs, floor) to (clock.wallMs + CLOCK_TOLERANCE_MS < floor)
    }

    /** §7.2, in this exact order (the vectors check the reason too). */
    fun evaluate(stored: StoredEntitlement?, deviceId: String, clock: DeviceClock, verify: Verify): EntEvaluation {
        fun off(reason: String, p: EntPayload?, now: Long, back: Boolean, hw: Long) =
            EntEvaluation(false, reason, now, 0, p?.expiresAtMs ?: 0, back, hw, p)
        if(stored == null) return off("no-entitlement", null, clock.wallMs, false, clock.wallMs)
        val (payload, failure) = open(stored.envelope, verify)
        if(payload == null) {
            val (now, back) = trustedNow(stored, 0, clock)
            return off(failure!!, null, now, back, maxOf(stored.highWaterMs, now))
        }
        val (now, back) = trustedNow(stored, payload.serverTimeMs, clock)
        val hw = maxOf(stored.highWaterMs, now)
        if(payload.deviceId != deviceId) return off("other-device", payload, now, back, hw)
        if(payload.seq < stored.highestSeq) return off("older", payload, now, back, hw)
        if(payload.status != "active") return off("not-active", payload, now, back, hw)
        if(now < payload.activeFromMs) return off("not-started", payload, now, back, hw)
        if(now >= payload.expiresAtMs) return off("expired", payload, now, back, hw)
        if(payload.maxOfflineMs != null && now - stored.anchor.serverTimeMs > payload.maxOfflineMs) return off("offline-too-long", payload, now, back, hw)
        return EntEvaluation(true, "active", now, payload.expiresAtMs - now, payload.expiresAtMs, back, hw, payload)
    }

    /** A fresh envelope (purchase, refresh, sign-in): kept with a new clock anchor, or refused with the reason. */
    fun accept(env: EntEnvelope, previous: StoredEntitlement?, deviceId: String, clock: DeviceClock, verify: Verify): AcceptResult {
        val (payload, failure) = open(env, verify)
        if(payload == null) return AcceptResult.Refused(failure!!)
        if(payload.deviceId != deviceId) return AcceptResult.Refused("other-device")
        if(previous != null && payload.seq < previous.highestSeq) return AcceptResult.Refused("older")
        return AcceptResult.Ok(StoredEntitlement(env, ClockAnchor(payload.serverTimeMs, clock.elapsedMs, clock.bootCount), payload.serverTimeMs, payload.seq))
    }

    // The stored JSON (§6.1): exactly the envelope's strings, never re-serialised payload bytes.
    fun toJson(stored: StoredEntitlement): String = JsonObject().apply {
        add("envelope", envelopeJson(stored.envelope))
        add("anchor", JsonObject().apply {
            addProperty("serverTimeMs", stored.anchor.serverTimeMs); addProperty("elapsedMs", stored.anchor.elapsedMs)
            addProperty("bootCount", stored.anchor.bootCount)
        })
        addProperty("highWaterMs", stored.highWaterMs)
        addProperty("highestSeq", stored.highestSeq)
    }.toString()

    fun envelopeJson(env: EntEnvelope) = JsonObject().apply {
        addProperty("keyId", env.keyId); addProperty("payload", env.payload); addProperty("signature", env.signature)
    }

    /** An envelope object (`{keyId, payload, signature}`, all strings), or null. */
    fun envelopeOf(json: JsonObject?): EntEnvelope? {
        json ?: return null
        fun str(name: String) = json.get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        return EntEnvelope(str("keyId") ?: return null, str("payload") ?: return null, str("signature") ?: return null)
    }

    /** A stored entitlement, or null when anything is missing or of the wrong type (then: no entitlement). */
    fun storedOf(text: String): StoredEntitlement? = runCatching {
        val o = JsonParser.parseString(text).asJsonObject
        val env = envelopeOf(o.getAsJsonObject("envelope")) ?: return null
        val a = o.getAsJsonObject("anchor")
        StoredEntitlement(env, ClockAnchor(a.get("serverTimeMs").asLong, a.get("elapsedMs").asLong, a.get("bootCount").asInt),
            o.get("highWaterMs").asLong, o.get("highestSeq").asLong)
    }.getOrNull()
}

/** Content gate (src/shared/entitlement.ts isContentOpen): free is always open, Premium only with the subscription. */
fun isContentOpen(tier: AccessTier, active: Boolean) = tier == AccessTier.FREE || active

/**
 * An item that comes from several packs (a word in two songs): open when any of its packs is open; an item with no
 * pack is open (the `locks` vectors).
 */
fun isItemOpen(sourceTiers: List<AccessTier>, active: Boolean) = sourceTiers.isEmpty() || sourceTiers.any { isContentOpen(it, active) }
