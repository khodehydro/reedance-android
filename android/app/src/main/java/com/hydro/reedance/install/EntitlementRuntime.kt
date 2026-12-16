package com.hydro.reedance.install

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.google.gson.JsonObject
import com.hydro.reedance.AppLog
import com.hydro.reedance.BuildConfig
import com.hydro.reedance.CrashLog
import com.hydro.reedance.account.AccountServices
import com.hydro.reedance.contract.PackVerifier
import com.hydro.reedance.domain.AcceptResult
import com.hydro.reedance.domain.DeviceClock
import com.hydro.reedance.domain.Entitlement
import com.hydro.reedance.domain.PremiumEntitlement
import com.hydro.reedance.domain.StoredEntitlement
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.TimeUnit

/** Why the last sync could not bring the subscription (shown in the account tab); null: nothing to say. */
internal enum class EntitlementSyncProblem { SIGN_IN_AGAIN, DEVICE_LIMIT }

/**
 * Keeps [PremiumEntitlement] live for the whole process (PREMIUM_ACCESS_ANDROID_FA.md §7.4, §8), started once from
 * `ReedanceApp.onCreate`:
 * - judges the stored envelope at once (synchronously), then every 30 s and exactly at the end, on return to the app,
 *   before going to the background (to save the high-water mark) and when the clock or the date is changed;
 * - asks the server for a fresh envelope (`POST <entitlementApi>`) at start, on return after 6 h (or every return in
 *   the last 24 h), when the network comes back, when the clock was turned back and right after signing in;
 * - forgets the envelope when the user signs out.
 * Nothing here can turn Premium on by itself: only an envelope signed with a key in [EntitlementKeys] does.
 */
internal object EntitlementRuntime {
    private const val SIX_HOURS = 6 * 3_600_000L
    private const val DAY = 24 * 3_600_000L
    private const val MAX_BACKOFF = 3_600_000L
    private const val MAX_RESPONSE = 65_536L

    @Volatile private var appContext: Context? = null
    /**
     * Nothing in this process-wide scope may close the app: a failed refresh or sync is logged and kept (CrashLog), the
     * kept envelope stays, and the 30 s timer and the next sync carry on.
     */
    private val failures = CoroutineExceptionHandler { _, error ->
        appContext?.let { CrashLog.recordCaught(it, "EntitlementRuntime", error) } ?: AppLog.w("entitlement", "background failure", error)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + failures)
    private val syncLock = Mutex()
    @Volatile private var started = false
    @Volatile private var lastSyncOkElapsed = Long.MIN_VALUE / 2
    @Volatile private var retryAtElapsed = 0L
    @Volatile private var backoffMs = 30_000L
    private val mutableProblem = MutableStateFlow<EntitlementSyncProblem?>(null)
    val problem: StateFlow<EntitlementSyncProblem?> = mutableProblem.asStateFlow()

    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS).build()

    private class AndroidSource(private val context: Context) : PremiumEntitlement.Source {
        private val store = EntitlementFileStore(context)
        override val deviceId: String = EntitlementFileStore.installId(context)
        override val verify = EntitlementKeys.verifier()
        override fun read(): StoredEntitlement? = store.read()
        override fun write(stored: StoredEntitlement) = store.write(stored)
        override fun clear() = store.clear()
        override fun clock() = DeviceClock(System.currentTimeMillis(), SystemClock.elapsedRealtime(),
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1))
    }

    @Synchronized fun start(context: Context) {
        if(started) return
        started = true
        val app = context.applicationContext
        appContext = app
        // A broken keystore must never crash the app: Premium just stays off.
        val source = runCatching { AndroidSource(app) }.onFailure { AppLog.w("entitlement", "no store", it) }.getOrNull() ?: return
        PremiumEntitlement.attach(source)

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { local(); sync(app, onlyIfDue = true) }
            override fun onStop(owner: LifecycleOwner) { local() }
        })
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { local() }
        }, IntentFilter().apply { addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_DATE_CHANGED) },
            ContextCompat.RECEIVER_NOT_EXPORTED)
        runCatching {
            app.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { sync(app, onlyIfDue = true) }
            })
        }
        AppLog.i("entitlement", "started: ${PremiumEntitlement.state.value?.let { "active=${it.active} (${it.reason})" } ?: "no state"}")
        scope.launch {
            var lastSeen: String? = null
            while(isActive) {
                // One failed judgement (a damaged file, the keystore) must not end the timer.
                try { PremiumEntitlement.refreshLocal() } catch(cancelled: CancellationException) { throw cancelled }
                    catch(error: Exception) { CrashLog.recordCaught(app, "EntitlementRuntime.refresh", error) }
                // Only a change is written (the timer runs every 30 s).
                val seen = PremiumEntitlement.state.value?.let { "active=${it.active} (${it.reason})" }
                if(seen != lastSeen) { AppLog.i("entitlement", "subscription now $seen"); lastSeen = seen }
                val left = PremiumEntitlement.state.value?.takeIf { it.active }?.remainingMs ?: Long.MAX_VALUE
                delay(minOf(30_000L, left + 50))
            }
        }
        // Signing in fetches the subscription; signing out forgets it (only after a session was seen in this process,
        // so a slow first read can never wipe it).
        scope.launch {
            var seen: String? = null
            AccountServices.repository(app).session.collect { session ->
                when {
                    session != null && session.userId != seen -> { seen = session.userId; sync(app, onlyIfDue = false) }
                    session == null && seen != null -> { seen = null; mutableProblem.value = null; PremiumEntitlement.signOut() }
                }
            }
        }
    }

    private fun local() = scope.launch { PremiumEntitlement.refreshLocal() }

    /** The sync endpoint from the distribution config (`entitlementApi`, https on an allowed host), or null: not yet. */
    private fun endpoint(context: Context): okhttp3.HttpUrl? = runCatching {
        val config = try { context.assets.open("pack_distribution.json") } catch(_: java.io.FileNotFoundException) {
            context.assets.open("pack_distribution_default.json")
        }.use { PackVerifier.strictJson(it.readBytes(), 65536) }
        val hosts = config.getAsJsonArray("allowedHosts")?.map { it.asString }?.toSet().orEmpty()
        val url = config.get("entitlementApi")?.takeIf { it.isJsonPrimitive }?.asString?.toHttpUrlOrNull() ?: return null
        url.takeIf { it.isHttps && it.host in hosts && it.query == null && it.fragment == null }
    }.getOrNull()

    /**
     * One sync. [onlyIfDue]: skip unless 6 h passed since the last good one, less than a day is left, or the clock was
     * turned back. Network errors, 5xx and broken answers change nothing (the kept envelope stays); 429/5xx back off up
     * to an hour.
     */
    fun sync(context: Context, onlyIfDue: Boolean) = scope.launch {
        syncLock.withLock {
            val now = SystemClock.elapsedRealtime()
            val state = PremiumEntitlement.state.value
            val due = !onlyIfDue || now - lastSyncOkElapsed >= SIX_HOURS || state?.clockMovedBack == true ||
                (state?.active == true && state.remainingMs < DAY)
            if(!due || now < retryAtElapsed) return@withLock
            val url = endpoint(context) ?: return@withLock
            val repository = AccountServices.repository(context)
            if(repository.isTest) return@withLock // a device-only test account has no token the server knows
            val session = repository.session.value ?: return@withLock
            val deviceId = runCatching { EntitlementFileStore.installId(context) }.getOrNull() ?: return@withLock
            val body = JsonObject().apply {
                addProperty("deviceId", deviceId)
                addProperty("knownSeq", PremiumEntitlement.knownSeq())
                addProperty("appVersion", BuildConfig.VERSION_NAME)
            }.toString().toRequestBody("application/json".toMediaType())
            val request = Request.Builder().url(url).post(body).header("Authorization", "Bearer ${session.token}").build()
            val outcome = runCatching {
                client.newCall(request).execute().use { response ->
                    // At most 64 KB: a bigger answer is not ours.
                    val body = response.body?.source()?.let { src -> src.request(MAX_RESPONSE + 1); src.buffer.takeIf { it.size <= MAX_RESPONSE }?.readUtf8() }
                    response.code to body
                }
            }.getOrElse { AppLog.w("entitlement", "sync failed", it); null }
            val text = outcome?.second
            when(outcome?.first) {
                200 -> {
                    val envelope = runCatching { Entitlement.envelopeOf(com.google.gson.JsonParser.parseString(text!!).asJsonObject.getAsJsonObject("envelope")) }.getOrNull()
                    when(val result = envelope?.let { PremiumEntitlement.accept(it) }) {
                        is AcceptResult.Ok -> { lastSyncOkElapsed = now; backoffMs = 30_000L; retryAtElapsed = 0L; mutableProblem.value = null }
                        is AcceptResult.Refused -> AppLog.w("entitlement", "refused: ${result.reason}")
                        null -> AppLog.w("entitlement", "broken answer")
                    }
                }
                401 -> mutableProblem.value = EntitlementSyncProblem.SIGN_IN_AGAIN
                403 -> if(text?.contains("device-limit") == true) mutableProblem.value = EntitlementSyncProblem.DEVICE_LIMIT
                else -> { retryAtElapsed = now + backoffMs; backoffMs = minOf(backoffMs * 2, MAX_BACKOFF) }
            }
        }
    }
}
