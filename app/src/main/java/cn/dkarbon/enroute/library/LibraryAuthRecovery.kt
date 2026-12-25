package cn.dkarbon.enroute.library

import cn.dkarbon.enroute.data.CredentialStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.Base64

/** Pure-JVM persistence seam implemented by the Android-encrypted [LibrarySessionStore]. */
interface LibrarySessionPersistence {
    fun load(): LibrarySession?
    fun save(session: LibrarySession): Boolean
    fun markExpired(): Boolean
    fun clear()
}

/** In-memory view of the single school-identity credential; never a new library password store. */
data class LibraryLoginCredentials(val user: String, val pass: String) {
    override fun toString(): String = "LibraryLoginCredentials(user=***, pass=***)"
}

interface LibraryCredentialSource {
    fun isEnabled(): Boolean
    fun isBlocked(): Boolean
    fun read(): LibraryLoginCredentials?
    fun recordFailure(): Int
    fun resetFailures()
}

/**
 * Adapter over the existing URP [CredentialStore]. There is deliberately no copy of the
 * password in library preferences: disabling/deleting the unified credential also removes it here.
 */
class UnifiedLibraryCredentialSource(
    private val store: CredentialStore,
) : LibraryCredentialSource {
    override fun isEnabled(): Boolean = store.isEnabled()
    override fun isBlocked(): Boolean = store.autoReloginBlocked()
    override fun read(): LibraryLoginCredentials? =
        if (!store.isEnabled()) null else store.read()?.let { LibraryLoginCredentials(it.user, it.pass) }

    override fun recordFailure(): Int = store.recordFailure()
    override fun resetFailures() = store.resetFailures()
}

/**
 * Exchanges the already-encrypted unified credentials for a NEW library portal session.
 *
 * The production candidate [LibraryPortalCasAuthenticator] performs the observed ordinary CAS
 * exchange and accepts success only from a real portal token. Its protocol is covered by fake
 * transports, not yet by a real-account end-to-end login; failures remain explicit, never a
 * synthetic token or the old token relabelled as fresh.
 */
fun interface LibraryPortalAuthenticator {
    suspend fun authenticate(credentials: LibraryLoginCredentials): LibrarySession?
}

sealed interface LibraryRecoveryResult {
    /** A different, usable token was already installed by another caller. */
    data class AlreadyFresh(val session: LibrarySession) : LibraryRecoveryResult

    /** This call performed authentication and persisted the returned fresh session. */
    data class Recovered(val session: LibrarySession) : LibraryRecoveryResult

    data class Unavailable(val reason: Reason) : LibraryRecoveryResult
    data class Failed(val reason: Reason) : LibraryRecoveryResult

    enum class Reason {
        CREDENTIALS_DISABLED,
        CREDENTIALS_MISSING,
        RETRY_BLOCKED,
        AUTHENTICATOR_NOT_CONFIGURED,
        AUTHENTICATION_FAILED,
        TOKEN_NOT_RENEWED,
        PERSIST_FAILED,
    }
}

/**
 * Single-flight recovery for a rejected/missing library token.
 *
 * All callers that observed the SAME rejected token enter together: the first authenticates;
 * the rest see the newly persisted token and return [AlreadyFresh] without a second login.
 * The same rejected token is latched after a failed attempt, so a stale credential cannot hammer
 * CAS. Only an authenticator-confirmed credential rejection may call
 * [recordDefiniteAuthenticationFailure] to consume the shared CredentialStore retry budget.
 * No plaintext credential is persisted or logged here. The authenticator is injected: this
 * class owns coordination and delegates the network protocol to that implementation.
 */
class LibraryAuthRecovery(
    private val sessions: LibrarySessionPersistence,
    private val credentials: LibraryCredentialSource,
    private val authenticator: LibraryPortalAuthenticator? = null,
) {
    private val mutex = Mutex()
    /**
     * The rejected token (or the stored/expired token when the caller had no token) is attempted
     * once until credentials are explicitly changed. Normalising to the effective stored token
     * prevents a null caller and an expired-token caller from retrying the same failed exchange.
     */
    private var failedTokenKey: String? = null
    private var hasFailedAttempt = false
    /**
     * Binds a failed attempt to the exact in-memory credential value. A verified update saved by
     * the shared CredentialStore changes this fingerprint, so the next recovery may try once
     * without the user having to force-clear an old UI latch. Only an opaque in-memory digest is
     * retained; no plaintext or digest is persisted or logged.
     */
    private var failedCredentialsFingerprint: String? = null

    /** Call after the user edits the unified credential, permitting one new attempt. */
    fun clearFailureLatch() {
        hasFailedAttempt = false
        failedTokenKey = null
        failedCredentialsFingerprint = null
    }

    suspend fun recover(rejectedToken: String?): LibraryRecoveryResult {
        val readCurrent = withContext(Dispatchers.IO) { runCatching { sessions.load() }.getOrNull() }
        if (readCurrent?.isUsable == true && (rejectedToken == null || readCurrent.token != rejectedToken)) {
            return LibraryRecoveryResult.AlreadyFresh(readCurrent)
        }
        return mutex.withLock {
            // Re-read under the lock: an earlier caller may have completed while we waited.
            val current = withContext(Dispatchers.IO) { runCatching { sessions.load() }.getOrNull() }
            if (current?.isUsable == true && (rejectedToken == null || current.token != rejectedToken)) {
                return@withLock LibraryRecoveryResult.AlreadyFresh(current)
            }
            if (!credentials.isEnabled()) {
                return@withLock LibraryRecoveryResult.Unavailable(
                    LibraryRecoveryResult.Reason.CREDENTIALS_DISABLED,
                )
            }
            if (credentials.isBlocked()) {
                return@withLock LibraryRecoveryResult.Unavailable(
                    LibraryRecoveryResult.Reason.RETRY_BLOCKED,
                )
            }
            val auth = authenticator ?: return@withLock LibraryRecoveryResult.Unavailable(
                LibraryRecoveryResult.Reason.AUTHENTICATOR_NOT_CONFIGURED,
            )
            val creds = withContext(Dispatchers.IO) { runCatching { credentials.read() }.getOrNull() }
                ?: return@withLock LibraryRecoveryResult.Unavailable(
                    LibraryRecoveryResult.Reason.CREDENTIALS_MISSING,
                )
            val fingerprint = credentialFingerprint(creds)
            // A stored expired session still carries its old token. Treat a null caller and a
            // token caller as the same attempt so both cannot loop against CAS.
            val effectiveToken = rejectedToken ?: current?.token ?: ""
            if (hasFailedAttempt && failedTokenKey == effectiveToken &&
                failedCredentialsFingerprint == fingerprint
            ) {
                return@withLock LibraryRecoveryResult.Failed(
                    LibraryRecoveryResult.Reason.AUTHENTICATION_FAILED,
                )
            }
            val renewed = try {
                withContext(Dispatchers.IO) { auth.authenticate(creds) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            if (renewed == null || !renewed.isUsable ||
                (rejectedToken != null && renewed.token == rejectedToken)
            ) {
                // Interactive login failure (wrong captcha / transient SSO error) is not a definite
                // wrong password. Do not consume the user's credential retry budget for it.
                hasFailedAttempt = true
                failedTokenKey = effectiveToken
                failedCredentialsFingerprint = fingerprint
                return@withLock LibraryRecoveryResult.Failed(
                    LibraryRecoveryResult.Reason.AUTHENTICATION_FAILED,
                )
            }
            val saved = withContext(Dispatchers.IO) { runCatching { sessions.save(renewed) }.getOrDefault(false) }
            if (!saved) {
                hasFailedAttempt = true
                failedTokenKey = effectiveToken
                failedCredentialsFingerprint = fingerprint
                return@withLock LibraryRecoveryResult.Failed(
                    LibraryRecoveryResult.Reason.PERSIST_FAILED,
                )
            }
            hasFailedAttempt = false
            failedTokenKey = null
            failedCredentialsFingerprint = null
            credentials.resetFailures()
            LibraryRecoveryResult.Recovered(renewed)
        }
    }

    /**
     * Explicit authentication rejection hook for an authenticator that can distinguish bad
     * credentials from a network failure. Never called for code 300 alone.
     */
    fun recordDefiniteAuthenticationFailure(): Int = credentials.recordFailure()

    private fun credentialFingerprint(creds: LibraryLoginCredentials): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(
            (creds.user.trim() + "\u0000" + creds.pass).toByteArray(Charsets.UTF_8),
        )
        return Base64.getEncoder().encodeToString(digest)
    }
}
