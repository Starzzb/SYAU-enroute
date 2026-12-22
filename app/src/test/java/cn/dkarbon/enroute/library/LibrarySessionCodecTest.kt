package cn.dkarbon.enroute.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySessionCodecTest {
    @Test
    fun roundTripKeepsLongAccNoNamesAndExpiredMarker() {
        val session = LibrarySession(
            token = "fixture-token-for-jvm-test",
            accNo = 9007199254740993L,
            trueName = "张三",
            logonName = "2024000000",
            expired = true,
        )
        val payload = LibrarySessionCodec.encode(session)
        assertEquals(session, LibrarySessionCodec.decode(payload))
        val fields = LibraryJson.parse(payload) as JsonObject
        assertEquals(setOf("token", "accNo", "trueName", "logonName", "expired"), fields.fields.keys)
        assertFalse(payload.contains("password", ignoreCase = true))
        assertTrue(session.isUsable == false)
        assertTrue(session.copy(expired = false).isUsable)
    }

    @Test
    fun roundTripAllowsNullOptionalProfileFieldsButTokenCannotBeBlank() {
        val session = LibrarySession(token = "fixture-only", accNo = null, trueName = null, logonName = null)
        val decoded = LibrarySessionCodec.decode(LibrarySessionCodec.encode(session))
        assertNotNull(decoded)
        assertEquals(session, decoded)
        assertFalse(decoded!!.isUsable)
        assertFalse(LibrarySession(token = "   ", accNo = 1L).isUsable)
    }

    @Test
    fun corruptWrongTypeAndLegacyPayloadsAreTreatedAsLoggedOut() {
        assertNull(LibrarySessionCodec.decode("not-json"))
        assertNull(LibrarySessionCodec.decode("<html>broken</html>"))
        assertNull(LibrarySessionCodec.decode("[]"))
        assertNull(LibrarySessionCodec.decode("{\"token\":null,\"accNo\":1}"))
        assertNull(LibrarySessionCodec.decode("{\"token\":\"  \",\"accNo\":1}"))
        assertNull(LibrarySessionCodec.decode("{\"token\":\"fixture\",\"accNo\":\"not-a-number\"}"))
        assertNull(LibrarySessionCodec.decode("{\"token\":\"fixture\",\"accNo\":0}"))
        assertNull(LibrarySessionCodec.decode("{\"token\":\"fixture\",\"accNo\":true}"))
        assertNull(LibrarySessionCodec.decode("{\"token\":\"fixture\",\"trueName\":12}"))
        assertNull(LibrarySessionCodec.decode("{\"token\":\"fixture\",\"logonName\":[]}"))
    }

    @Test
    fun expiredDefaultsFalseAndSeparateStorageNamesAreLibraryOwned() {
        val decoded = LibrarySessionCodec.decode("{\"token\":\"fixture\",\"accNo\":\"42\"}")
        assertEquals(42L, decoded?.accNo)
        assertEquals(false, decoded?.expired)
        assertEquals("enroute_library_session", LibrarySessionStore.PREFS_NAME)
        assertEquals("library_session_sealed_v1", LibrarySessionStore.KEY_SEALED)
        assertEquals("enroute.library.seat.session.key.v1", LibrarySessionStore.KEY_ALIAS)
        assertEquals("cn.dkarbon.enroute.library.session.v1", LibrarySessionStore.AAD)
    }
}
