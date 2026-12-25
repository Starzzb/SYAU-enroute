package cn.dkarbon.enroute.library

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryAuthRecoveryTest {
    private class FakeStore(initial: LibrarySession? = null) : LibrarySessionPersistence {
        var session: LibrarySession? = initial
        var failSave = false
        var saves = 0

        @Synchronized override fun load() = session
        @Synchronized override fun save(session: LibrarySession): Boolean {
            if (failSave) return false
            saves++
            this.session = session
            return true
        }
        @Synchronized override fun markExpired(): Boolean {
            session = session?.copy(expired = true)
            return session != null
        }
        @Synchronized override fun clear() { session = null }
    }

    private class FakeCredentials(
        var enabled: Boolean = true,
        var blocked: Boolean = false,
        var value: LibraryLoginCredentials? = LibraryLoginCredentials("fixture-user", "fixture-pass"),
    ) : LibraryCredentialSource {
        var failureWrites = 0
        var resets = 0
        override fun isEnabled() = enabled
        override fun isBlocked() = blocked
        override fun read() = value
        override fun recordFailure(): Int { failureWrites++; return failureWrites }
        override fun resetFailures() { resets++ }
    }

    private val rejected = "fixture-old-rejected-token"
    private val expired = LibrarySession(rejected, 123, expired = true)
    private val fresh = LibrarySession("fixture-new-token", 123, trueName = "测试用户", expired = false)

    @Test fun disabledOrBlockedCredentialNeverCallsAuthenticator() = runTest {
        val auth = AtomicInteger()
        val creds = FakeCredentials()
        val store = FakeStore(expired)
        val gate = LibraryAuthRecovery(store, creds) {
            auth.incrementAndGet()
            fresh
        }
        creds.enabled = false
        assertEquals(
            LibraryRecoveryResult.Unavailable(LibraryRecoveryResult.Reason.CREDENTIALS_DISABLED),
            gate.recover(rejected),
        )
        creds.enabled = true
        creds.blocked = true
        assertEquals(
            LibraryRecoveryResult.Unavailable(LibraryRecoveryResult.Reason.RETRY_BLOCKED),
            gate.recover(rejected),
        )
        assertEquals(0, auth.get())
        assertEquals(0, store.saves)
    }

    @Test fun missingAuthenticatorAndMissingCredentialAreDistinctUnavailableResults() = runTest {
        val noAuth = LibraryAuthRecovery(FakeStore(expired), FakeCredentials(), authenticator = null)
        assertEquals(
            LibraryRecoveryResult.Unavailable(LibraryRecoveryResult.Reason.AUTHENTICATOR_NOT_CONFIGURED),
            noAuth.recover(rejected),
        )
        val noCred = LibraryAuthRecovery(
            FakeStore(expired),
            FakeCredentials(value = null),
        ) { fresh }
        assertEquals(
            LibraryRecoveryResult.Unavailable(LibraryRecoveryResult.Reason.CREDENTIALS_MISSING),
            noCred.recover(rejected),
        )
    }

    @Test fun concurrentSameRejectedTokenAuthenticatesOnceAndEveryoneRetriesWithFresh() = runTest {
        val attempts = AtomicInteger()
        val creds = FakeCredentials()
        val store = FakeStore(expired)
        val gate = LibraryAuthRecovery(store, creds) {
            withContext(Dispatchers.Default) {
                Thread.sleep(40)
                attempts.incrementAndGet()
                fresh
            }
        }
        val results = (1..8).map { async { gate.recover(rejected) } }.awaitAll()
        assertEquals(1, attempts.get())
        assertEquals(1, store.saves)
        assertEquals(1, creds.resets)
        assertEquals(1, results.count { it is LibraryRecoveryResult.Recovered })
        assertTrue(results.all { it is LibraryRecoveryResult.Recovered || it is LibraryRecoveryResult.AlreadyFresh })
        assertTrue(results.all { result ->
            when (result) {
                is LibraryRecoveryResult.Recovered -> result.session.token == "fixture-new-token"
                is LibraryRecoveryResult.AlreadyFresh -> result.session.token == "fixture-new-token"
                else -> false
            }
        })
    }

    @Test fun oldCallerSeesFreshSessionSavedByAnotherWithoutReauthentication() = runTest {
        val attempts = AtomicInteger()
        val store = FakeStore(fresh)
        val gate = LibraryAuthRecovery(store, FakeCredentials()) {
            attempts.incrementAndGet()
            error("must not authenticate")
        }
        val result = gate.recover(rejected) as LibraryRecoveryResult.AlreadyFresh
        assertEquals("fixture-new-token", result.session.token)
        assertEquals(0, attempts.get())
        assertTrue(store.load()!!.isUsable)
    }

    @Test fun sameOrUnusableNewTokenIsFailureNotSuccessAndIsLatched() = runTest {
        val attempts = AtomicInteger()
        val store = FakeStore(expired)
        val gate = LibraryAuthRecovery(store, FakeCredentials()) {
            attempts.incrementAndGet()
            fresh.copy(token = "fixture-next", accNo = null) // unusable, must not be persisted
        }
        assertEquals(
            LibraryRecoveryResult.Failed(LibraryRecoveryResult.Reason.AUTHENTICATION_FAILED),
            gate.recover(rejected),
        )
        assertEquals(
            LibraryRecoveryResult.Failed(LibraryRecoveryResult.Reason.AUTHENTICATION_FAILED),
            gate.recover(rejected),
        )
        assertEquals(1, attempts.get())
        assertEquals(0, store.saves)
        assertFalse(store.load()!!.isUsable)
    }

    @Test fun sameTokenReturnedIsFailureAndPersistFailureDoesNotClaimRecovered() = runTest {
        val store = FakeStore(expired)
        val same = LibraryAuthRecovery(store, FakeCredentials()) {
            fresh.copy(token = rejected)
        }
        assertEquals(
            LibraryRecoveryResult.Failed(LibraryRecoveryResult.Reason.AUTHENTICATION_FAILED),
            same.recover(rejected),
        )
        assertEquals(0, store.saves)

        store.failSave = true
        val failingSave = LibraryAuthRecovery(store, FakeCredentials()) { fresh }
        assertEquals(
            LibraryRecoveryResult.Failed(LibraryRecoveryResult.Reason.PERSIST_FAILED),
            failingSave.recover(rejected),
        )
        assertFalse(store.load()!!.isUsable)
    }

    @Test fun thrownAuthenticatorErrorDoesNotLeakCredentialAndCanBeRetriedAfterEdit() = runTest {
        val attempts = AtomicInteger()
        val creds = FakeCredentials()
        val store = FakeStore(expired)
        val gate = LibraryAuthRecovery(store, creds) {
            if (attempts.incrementAndGet() == 1) throw IllegalStateException("network unavailable")
            fresh
        }
        assertEquals(
            LibraryRecoveryResult.Failed(LibraryRecoveryResult.Reason.AUTHENTICATION_FAILED),
            gate.recover(rejected),
        )
        gate.clearFailureLatch()
        assertTrue(gate.recover(rejected) is LibraryRecoveryResult.Recovered)
        assertEquals(1, store.saves)
    }

    @Test fun missingTokenWithNoStoredSessionCanRecoverAndMaskCredentialString() = runBlocking {
        val store = FakeStore(null)
        val gate = LibraryAuthRecovery(store, FakeCredentials()) { fresh }
        assertTrue(gate.recover(null) is LibraryRecoveryResult.Recovered)
        assertEquals("fixture-new-token", store.load()!!.token)
        assertFalse(LibraryLoginCredentials("u", "secret-value").toString().contains("secret-value"))
        assertFalse(LibraryLoginCredentials("account-value", "p").toString().contains("account-value"))
    }

    @Test fun freshInstallFirstLoginRunsOnceAndUsesExistingUsableSessionWithoutAnotherLogin() = runTest {
        val attempts = AtomicInteger()
        val store = FakeStore(null)
        val gate = LibraryAuthRecovery(store, FakeCredentials()) {
            attempts.incrementAndGet()
            fresh
        }
        assertTrue(gate.recover(null) is LibraryRecoveryResult.Recovered)
        assertTrue(gate.recover(null) is LibraryRecoveryResult.AlreadyFresh)
        assertEquals(1, attempts.get())
        assertEquals(1, store.saves)
    }

    @Test fun failedFirstLoginLatchesUntilUserRetriesAndDoesNotConsumePasswordRetryBudget() = runTest {
        val attempts = AtomicInteger()
        val creds = FakeCredentials()
        val store = FakeStore(null)
        val gate = LibraryAuthRecovery(store, creds) {
            if (attempts.incrementAndGet() == 1) null else fresh
        }
        assertEquals(
            LibraryRecoveryResult.Failed(LibraryRecoveryResult.Reason.AUTHENTICATION_FAILED),
            gate.recover(null),
        )
        assertEquals(
            LibraryRecoveryResult.Failed(LibraryRecoveryResult.Reason.AUTHENTICATION_FAILED),
            gate.recover(null),
        )
        assertEquals(1, attempts.get())
        assertEquals(0, creds.failureWrites)
        assertEquals(0, store.saves)
        gate.clearFailureLatch()
        assertTrue(gate.recover(null) is LibraryRecoveryResult.Recovered)
        assertEquals(2, attempts.get())
        assertEquals("fixture-new-token", store.load()!!.token)
    }

    @Test fun replacingTheStoredCredentialAutomaticallyReleasesTheOldFailureLatch() = runTest {
        val attempts = AtomicInteger()
        val seen = mutableListOf<String>()
        val creds = FakeCredentials()
        val store = FakeStore(expired)
        val gate = LibraryAuthRecovery(store, creds) { candidate ->
            seen += candidate.user
            if (attempts.incrementAndGet() == 1) null else fresh
        }
        assertTrue(gate.recover(rejected) is LibraryRecoveryResult.Failed)
        // Same encrypted value must stay latched: no loop against CAS.
        assertTrue(gate.recover(rejected) is LibraryRecoveryResult.Failed)
        assertEquals(1, attempts.get())
        // Simulates a verified replacement committed by Settings, without manually clearing a UI latch.
        creds.value = LibraryLoginCredentials("fixture-replacement", "fixture-new-pass")
        assertTrue(gate.recover(rejected) is LibraryRecoveryResult.Recovered)
        assertEquals(listOf("fixture-user", "fixture-replacement"), seen)
        assertEquals(2, attempts.get())
        assertEquals(0, creds.failureWrites)
        assertEquals("fixture-new-token", store.load()!!.token)
    }

    @Test fun nullCallerAndExpiredTokenCallerShareOneFailedAttemptLatch() = runTest {
        val attempts = AtomicInteger()
        val creds = FakeCredentials()
        var stored: LibrarySession? = LibrarySession(rejected, 123, expired = true)
        val persistence = object : LibrarySessionPersistence {
            override fun load() = stored
            override fun save(session: LibrarySession): Boolean { stored = session; return true }
            override fun markExpired(): Boolean { stored = stored?.copy(expired = true); return stored != null }
            override fun clear() { stored = null }
        }
        val gate = LibraryAuthRecovery(persistence, creds) {
            if (attempts.incrementAndGet() == 1) null else fresh
        }
        // UI-level recovery passes the effective stored token, while a null caller arrives when
        // the local expired marker hid the token. Both must hit the SAME latch after one failure.
        assertTrue(gate.recover(null) is LibraryRecoveryResult.Failed)
        assertTrue(gate.recover(rejected) is LibraryRecoveryResult.Failed)
        assertEquals(1, attempts.get())
        // A user tap clears the single latch and succeeds; the stored session becomes usable.
        gate.clearFailureLatch()
        assertTrue(gate.recover(rejected) is LibraryRecoveryResult.Recovered)
        assertEquals(2, attempts.get())
        assertEquals("fixture-new-token", stored?.token)
    }
}
