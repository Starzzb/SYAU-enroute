package cn.dkarbon.enroute.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibrarySeatBackgroundUrlTest {
    @Test
    fun metadataPathBecomesFixedPortalImageUrl() {
        // Observed 2026-12-22 for area 100489476; backslashes are stored path separators.
        assertEquals(
            "http://58.154.100.28/ic-web/upload/sysInfo/rm100489476.jpg",
            LibraryUrls.resolveSeatBackgroundUrl("upload\\sysInfo\\rm100489476.jpg"),
        )
        assertEquals(
            "http://58.154.100.28/ic-web/upload/sysInfo/rm100489476.jpg",
            LibraryUrls.resolveSeatBackgroundUrl("/upload\\sysInfo/rm100489476.jpg"),
        )
        assertEquals(
            "http://58.154.100.28/ic-web/upload/sysInfo/rm100489476.jpg",
            LibraryUrls.resolveSeatBackgroundUrl("/ic-web/upload/sysInfo/rm100489476.jpg"),
        )
        assertEquals(
            "http://58.154.100.28/ic-web/sysInfo?sysType=2&sysKind=16&sysValue=100489476",
            LibraryUrls.seatBackgroundInfo(100489476),
        )
    }

    @Test
    fun externalSchemesTraversalAndQueriesAreRejected() {
        listOf(
            null, "", "   ", "https://evil.example/a.jpg", "//evil.example/a.jpg",
            "javascript:alert(1)", "\\\\evil.example\\a.jpg", "../../secret", "upload/../x.jpg",
            "upload/x.jpg?token=oops", "/ic-web/upload/x#fragment", "/ic-web/upload/other:stream",
        ).forEach { raw -> assertNull("accepted: $raw", LibraryUrls.resolveSeatBackgroundUrl(raw)) }
    }
}
