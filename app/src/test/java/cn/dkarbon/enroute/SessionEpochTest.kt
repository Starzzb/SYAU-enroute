package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.SessionEpoch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM checks for the generation guard used by TimetableViewModel.
 *
 * Regression: after clearing app data, a cold-start restore/old renewal could finish after the
 * user's manual login and put the UI back to a stale state; a refresh then silently repaired it.
 */
class SessionEpochTest {
    @Test fun restoreSnapshotBecomesStaleAsSoonAsManualLoginBegins() {
        val epoch = SessionEpoch()
        val restoreSnapshot = epoch.snapshot()
        assertTrue(epoch.isCurrent(restoreSnapshot))
        val login = epoch.begin()
        assertFalse("in-flight cold restore must not publish after login starts", epoch.isCurrent(restoreSnapshot))
        assertTrue(epoch.isCurrent(login))
    }

    @Test fun wipeOrLogoutInvalidatesInFlightLoginRenewalAndRestore() {
        val epoch = SessionEpoch()
        val firstLogin = epoch.begin()
        val renewalSnapshot = epoch.snapshot()
        val restoreSnapshot = epoch.snapshot()
        val wipe = epoch.begin()
        assertFalse(epoch.isCurrent(firstLogin))
        assertFalse(epoch.isCurrent(renewalSnapshot))
        assertFalse(epoch.isCurrent(restoreSnapshot))
        assertTrue(epoch.isCurrent(wipe))
    }

    @Test fun newerManualLoginWinsOverOlderInFlightLogin() {
        val epoch = SessionEpoch()
        val older = epoch.begin()
        val newer = epoch.begin()
        assertTrue(epoch.isCurrent(newer))
        assertFalse(epoch.isCurrent(older))
        assertEquals(2, newer)
    }

    @Test fun successfulRenewalAdvancesGenerationSoOlderRestoreCannotOverwriteIt() {
        val epoch = SessionEpoch()
        val restoreSnapshot = epoch.snapshot()
        val renewalSnapshot = epoch.snapshot()
        assertTrue(epoch.isCurrent(renewalSnapshot))
        // silentRelogin calls begin() once the fresh session has been persisted and published.
        epoch.begin()
        assertFalse(epoch.isCurrent(restoreSnapshot))
        assertFalse(epoch.isCurrent(renewalSnapshot))
    }
}
