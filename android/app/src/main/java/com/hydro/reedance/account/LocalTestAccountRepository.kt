package com.hydro.reedance.account

import android.content.Context
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.SecureRandom
import java.util.UUID

/**
 * Test phase (until the server is ready): the code is made on the device and shown on the sign-in page instead of
 * being sent by SMS; the session is kept in private preferences. The rules match what the server will enforce:
 * 5-digit codes valid for 2 minutes, a new code after 60 s, 5 wrong tries per code.
 */
internal class LocalTestAccountRepository(context: Context, private val now: () -> Long = System::currentTimeMillis) : AccountRepository {
    private val prefs = context.applicationContext.getSharedPreferences("account_session", Context.MODE_PRIVATE)
    private val random = SecureRandom()
    private val _session = MutableStateFlow(load())
    private val codes = mutableMapOf<String, String>()
    private val attempts = mutableMapOf<String, Int>()
    private var lastRequest: Pair<String, Long>? = null

    override val isTest: Boolean get() = true
    override val session: StateFlow<AccountSession?> get() = _session.asStateFlow()

    override suspend fun requestCode(phone: String): OtpChallenge {
        val canonical = normalizeIranMobile(phone) ?: throw AccountException(AccountError.INVALID_PHONE)
        delay(600) // Feels like a network call; the page shows its progress state.
        val time = now()
        synchronized(this) {
            lastRequest?.let { (previous, at) ->
                if(previous == canonical && time < at + RESEND_MS) throw AccountException(AccountError.TOO_MANY_REQUESTS, retryAtMs = at + RESEND_MS)
            }
            val code = (0 until CODE_LENGTH).joinToString("") { random.nextInt(10).toString() }
            val id = UUID.randomUUID().toString()
            codes[id] = code
            attempts[id] = 0
            lastRequest = canonical to time
            return OtpChallenge(id, canonical, CODE_LENGTH, time + VALID_MS, time + RESEND_MS, testCode = code)
        }
    }

    override suspend fun verify(challenge: OtpChallenge, code: String, inviteCode: String?): AccountSession {
        val given = inviteCode?.let { normalizeInviteCode(it) ?: throw AccountException(AccountError.INVALID_INVITE) }?.takeIf { it.isNotEmpty() }
        delay(500)
        val session = synchronized(this) {
            val expected = codes[challenge.id] ?: throw AccountException(AccountError.CODE_EXPIRED)
            if(now() > challenge.expiresAtMs) { codes.remove(challenge.id); throw AccountException(AccountError.CODE_EXPIRED) }
            if(asciiDigits(code) != expected) {
                val used = (attempts[challenge.id] ?: 0) + 1
                attempts[challenge.id] = used
                if(used >= MAX_ATTEMPTS) { codes.remove(challenge.id); throw AccountException(AccountError.TOO_MANY_ATTEMPTS) }
                throw AccountException(AccountError.WRONG_CODE, attemptsLeft = MAX_ATTEMPTS - used)
            }
            codes.remove(challenge.id)
            val known = prefs.getStringSet(KNOWN, emptySet()).orEmpty()
            val newAccount = challenge.phone !in known
            prefs.edit().putStringSet(KNOWN, HashSet(known + challenge.phone)).apply()
            val userId = "test-" + UUID.nameUUIDFromBytes(challenge.phone.toByteArray()).toString()
            // Your own code does not count as an invitation.
            val invite = given?.takeIf { it != personalInviteCode(userId) }
            AccountSession(userId = userId, phone = challenge.phone,
                token = UUID.randomUUID().toString(), createdAtMs = now(), inviteCode = invite, newAccount = newAccount)
        }
        save(session)
        _session.value = session
        return session
    }

    /**
     * No server yet: the code is the account's own, and nobody can have joined with it on this device, so no invite
     * reward either (Premium days are only granted by the server).
     */
    override suspend fun inviteStats(session: AccountSession): InviteStats =
        InviteStats(personalInviteCode(session.userId), prefs.getInt(INVITED, 0), prefs.getInt(CONFIRMED, 0))

    override fun signOut() {
        prefs.edit().remove(USER).remove(PHONE).remove(TOKEN).remove(CREATED).remove(INVITE).apply()
        _session.value = null
    }

    private fun save(session: AccountSession) {
        prefs.edit().putString(USER, session.userId).putString(PHONE, session.phone).putString(TOKEN, session.token)
            .putLong(CREATED, session.createdAtMs).putString(INVITE, session.inviteCode).apply()
    }

    private fun load(): AccountSession? {
        val user = prefs.getString(USER, null) ?: return null
        val phone = prefs.getString(PHONE, null)?.let { normalizeIranMobile(it) } ?: return null
        val token = prefs.getString(TOKEN, null) ?: return null
        return AccountSession(user, phone, token, prefs.getLong(CREATED, 0L), prefs.getString(INVITE, null))
    }

    companion object {
        const val CODE_LENGTH = 5
        const val VALID_MS = 120_000L
        const val RESEND_MS = 60_000L
        const val MAX_ATTEMPTS = 5
        private const val USER = "user"
        private const val PHONE = "phone"
        private const val TOKEN = "token"
        private const val CREATED = "created"
        private const val INVITE = "invite"
        private const val KNOWN = "known_phones"
        private const val INVITED = "invited_count"
        private const val CONFIRMED = "invited_confirmed"
    }
}

/** One account repository for the app, and the request to show the sign-in page (from any screen). */
internal object AccountServices {
    @Volatile private var repo: AccountRepository? = null

    fun repository(context: Context): AccountRepository = repo ?: synchronized(this) {
        repo ?: LocalTestAccountRepository(context).also { repo = it }
    }

    /** Why the sign-in page is open (null: closed). MainShell shows it over every page. */
    val prompt = MutableStateFlow<AccountPrompt?>(null)

    /** Run after signing in (the download that asked for it); main thread only. */
    private var pending: (() -> Unit)? = null

    fun requestSignIn(reason: AccountPrompt = AccountPrompt.GENERAL) { pending = null; prompt.value = reason }

    /**
     * Downloads need an account: runs [action] now when signed in; otherwise opens the sign-in page and runs it once
     * the user has signed in (nothing happens if they cancel).
     */
    fun requireSignIn(context: Context, action: () -> Unit) {
        if(repository(context).session.value != null) action()
        else { pending = action; prompt.value = AccountPrompt.DOWNLOAD }
    }

    /** The sign-in page closed; [signedIn] runs the waiting download. */
    fun finish(signedIn: Boolean) {
        val action = pending
        pending = null
        prompt.value = null
        if(signedIn) action?.invoke()
    }
}

internal enum class AccountPrompt { GENERAL, DOWNLOAD }
