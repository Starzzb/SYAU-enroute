package cn.dkarbon.enroute.library

import java.net.HttpCookie
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM regression tests for the WebView manual-login capture path.
 * Shapes mirror the observed `/ic-web/auth/userInfo` payload (2026-12-25 probe: 32-char token,
 * numeric accNo, trueName/logonName plus profile fields); all values here are fictional.
 */
class LibrarySessionCaptureTest {
    private val userInfoBody = """
        {"code":0,"msg":"成功","data":{"accNo":132154780,"token":"fixture-token-0123456789abcdef",
        "trueName":"张三","logonName":"2024000000","sex":"1","deptName":"某学院","roleId":2,"expiredDate":null}}
    """.trimIndent()

    @Test fun parsesRealShapedUserInfoAndRequiresPositiveAccNo() {
        val session = LibrarySessionCapture.parseUserInfo(userInfoBody)
        assertNotNull(session)
        assertEquals("fixture-token-0123456789abcdef", session?.token)
        assertEquals(132154780L, session?.accNo)
        assertEquals("张三", session?.trueName)
        assertEquals("2024000000", session?.logonName)
        assertTrue(session?.isUsable == true)
        // Error envelopes and non-JSON pages can never become a session.
        assertNull(LibrarySessionCapture.parseUserInfo("""{"code":300,"msg":"用户未登录"}"""))
        assertNull(LibrarySessionCapture.parseUserInfo("<html>login</html>"))
        assertNull(LibrarySessionCapture.parseUserInfo("""{"code":0,"data":{"token":"t","accNo":0}}"""))
        assertNull(LibrarySessionCapture.parseUserInfo("""{"code":0,"data":{"token":"","accNo":12}}"""))
    }

    @Test fun acceptsNestedUserInfoObjectOrString() {
        val nested = """{"code":0,"data":{"userInfo":{"token":"nested-token","accNo":"42","trueName":"李四"}}}"""
        assertEquals(42L, LibrarySessionCapture.parseUserInfo(nested)?.accNo)
        assertEquals("nested-token", LibrarySessionCapture.parseUserInfo(nested)?.token)
        val nestedString = """{"code":0,"data":{"userInfo":"{\"token\":\"s-token\",\"accNo\":43}"}}"""
        val s = LibrarySessionCapture.parseUserInfo(nestedString)
        assertEquals("s-token", s?.token)
        assertEquals(43L, s?.accNo)
    }

    @Test fun parsesDoubleEncodedEvaluateJavascriptProbeFromEitherStorageShape() {
        // evaluateJavascript returns a JSON string literal wrapping the probe JSON string.
        val probe = """{"href":"http://58.154.100.28/#/ic/home","origin":"http://58.154.100.28",""" +
            """"userInfo":"{\"token\":\"storage-token\",\"accNo\":99,\"trueName\":\"张三\",\"logonName\":\"2024000000\"}",""" +
            """"token":"","accessToken":"","accNo":""}"""
        val wrapped = LibraryJson.stringify(JsonString(probe))
        assertTrue(LibrarySessionCapture.hasCandidate(wrapped))
        val captured = LibrarySessionCapture.parseProbe(wrapped)
        assertEquals("storage-token", captured.session?.token)
        assertEquals(99L, captured.session?.accNo)
        assertEquals("http://58.154.100.28", captured.origin)
        // The JS probe reads the same fixed keys from localStorage when sessionStorage is empty.
        val js = LibrarySessionCapture.jsProbe()
        assertTrue(js.contains("sessionStorage"))
        assertTrue(js.contains("localStorage"))
        assertTrue(js.contains("userInfo"))
    }

    @Test fun combinesTokenOnlyWithSeparateAccountAndFallsBackToCookieProfile() {
        val probe = """{"origin":"http://58.154.100.28","userInfo":"{\"token\":\"only-token\"}","token":"","accNo":"20240001"}"""
        val combined = LibrarySessionCapture.parseProbe(probe)
        assertEquals("only-token", combined.session?.token)
        assertEquals(20240001L, combined.session?.accNo)
        // Token without any accNo is a candidate (so the app can call userInfo with the cookie)
        // but is not yet a usable persisted session.
        val tokenOnly = LibrarySessionCapture.parseProbe("""{"token":"only-token","origin":"https://wb.dkarbon.cn"}""")
        assertNull(tokenOnly.session)
        assertEquals("only-token", tokenOnly.tokenOnly)
        assertTrue(tokenOnly.hasCandidate)
        // Empty probe objects are not candidates and produce no network work.
        assertFalse(LibrarySessionCapture.hasCandidate("""{"origin":"https://wb.dkarbon.cn","userInfo":"","token":"","accNo":""}"""))
        assertFalse(LibrarySessionCapture.hasCandidate("\"\""))
        assertFalse(LibrarySessionCapture.hasCandidate(null))
    }

    @Test fun directUserInfoObjectAndDataPayloadAreAccepted() {
        val direct = LibrarySessionCapture.parseProbe("""{"token":"direct-token","accNo":7}""")
        assertEquals("direct-token", direct.session?.token)
        val data = LibraryJson.parse(userInfoBody) as JsonObject
        val fromData = LibrarySessionCapture.sessionFromData(data.objectOrNull("data"))
        assertEquals("fixture-token-0123456789abcdef", fromData?.token)
        assertFalse(LibrarySessionCapture.hasCandidate("""{"code":300,"data":null}"""))
    }

    @Test fun cookieHeaderImportTouchesOnlyPortalOriginAndReplacesStaleCookies() {
        val manager = LibraryPortalClient.installCookieManager()
        val portal = URI("http://58.154.100.28/ic-web/sysConfig")
        val first = LibraryPortalClient.importPortalCookieHeader("ic-cookie=stale-value; Path=/; HttpOnly; theme=dark")
        assertEquals(2, first)
        var cookies = manager.cookieStore.get(portal).associate { it.name to it.value }
        assertEquals("stale-value", cookies["ic-cookie"])
        assertEquals("dark", cookies["theme"])
        // A new login replaces the old portal cookie; malformed pairs and attributes are ignored.
        val second = LibraryPortalClient.importPortalCookieHeader(
            "ic-cookie=fresh-value; Path=/; Domain=evil.example; bad name=x; another=a b; secure",
        )
        assertEquals(1, second)
        cookies = manager.cookieStore.get(portal).associate { it.name to it.value }
        assertEquals(mapOf("ic-cookie" to "fresh-value"), cookies)
        // Clearing removes portal cookies only; CAS/external hosts were never populated.
        LibraryPortalClient.clearPortalCookies()
        assertTrue(manager.cookieStore.get(portal).isNullOrEmpty())
        assertTrue(manager.cookieStore.get(URI("https://pass.syau.edu.cn/tpass/login")).isNullOrEmpty())
        assertTrue(manager.cookieStore.get(URI("https://evil.example/")).isNullOrEmpty())
    }

    @Test fun casAndExternalCookiesAreClearedFromSharedManagerWhilePortalCookieStays() {
        val manager = LibraryPortalClient.installCookieManager()
        LibraryPortalClient.clearNonPortalCookies()
        LibraryPortalClient.importPortalCookieHeader("ic-cookie=keep-portal")
        val casUri = URI("https://pass.syau.edu.cn/tpass/login?service=x")
        val casCookie = HttpCookie("CASTGC", "cas-sso-value").apply { path = "/tpass"; version = 0 }
        manager.cookieStore.add(casUri, casCookie)
        val landingUri = URI("https://wb.dkarbon.cn/")
        val landingCookie = HttpCookie("landing", "value").apply { path = "/"; version = 0 }
        manager.cookieStore.add(landingUri, landingCookie)
        assertTrue(manager.cookieStore.get(casUri).any { it.name == "CASTGC" })
        assertTrue(manager.cookieStore.get(landingUri).any { it.name == "landing" })
        // Regression: HttpURLConnection mirrors Set-Cookie into the global CookieHandler even for
        // CAS; a second auto-login inside the same process then saw 302 instead of the login form.
        LibraryPortalClient.clearNonPortalCookies()
        assertTrue(manager.cookieStore.get(casUri).isNullOrEmpty())
        assertTrue(manager.cookieStore.get(landingUri).isNullOrEmpty())
        val portal = manager.cookieStore.get(URI("http://58.154.100.28/ic-web/sysConfig"))
        assertEquals("keep-portal", portal.firstOrNull { it.name == "ic-cookie" }?.value)
    }
}
