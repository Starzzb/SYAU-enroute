package cn.dkarbon.enroute.library

import java.net.URLDecoder
import java.net.URLEncoder
import java.net.URI
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.util.Base64
import javax.crypto.Cipher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM fixtures only: fake HTTP, a generated test key and fictional credentials.
 * These tests prove the ordinary CAS exchange we send and accept, not real-account SSO.
 */
class LibraryCasAuthenticatorTest {
    private data class Call(val method: String, val url: String, val headers: Map<String, String>, val body: String?)

    private class RecordingTransport(private val handler: (Call) -> LibraryAuthHttpResponse) :
        LibraryAuthHttpTransport, LibraryAuthCookieSource {
        val calls = mutableListOf<Call>()
        var sharedCookies: Map<String, String> = emptyMap()
        override fun cookiesForOrigin(host: String): Map<String, String> =
            if (host == "58.154.100.28") sharedCookies else emptyMap()
        override fun execute(method: String, url: String, headers: Map<String, String>, body: String?): LibraryAuthHttpResponse {
            val call = Call(method, url, headers.toMap(), body)
            calls += call
            return handler(call)
        }
    }

    private val keyPair: KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
    private val publicKey = Base64.getEncoder().encodeToString(keyPair.public.encoded)
    private val service = "$PORTAL/authcenter/doAuth/cas"
    private val login = "$CAS/tpass/login?service=${enc(service)}"
    private val address = "${IC}auth/address?finalAddress=${enc("https://wb.dkarbon.cn/#/ic/home")}" +
        "&errPageUrl=${enc("https://wb.dkarbon.cn/#/error")}&manager=false&consoleType=16"
    private val callback = "$PORTAL/authcenter/doAuth/cas?ticket=ST-fixture-1"
    private val userInfo = "${IC}auth/userInfo"

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")

    private fun fields(body: String): Map<String, String> = body.split("&").associate { part ->
        val at = part.indexOf('=')
        require(at > 0) { "malformed form field" }
        part.substring(0, at) to URLDecoder.decode(part.substring(at + 1), "UTF-8")
    }

    private fun decrypt(value: String, pair: KeyPair = keyPair): String {
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.DECRYPT_MODE, pair.private)
        return String(cipher.doFinal(Base64.getDecoder().decode(value)), Charsets.UTF_8)
    }

    private fun successfulTransport(
        infoBody: String = """{"code":0,"data":{"token":"fresh-token-123","accNo":20240001,"trueName":"张三","logonName":"fixture"}}""",
        pair: KeyPair = keyPair,
        encodedKey: String = publicKey,
    ) =
        RecordingTransport { call ->
            when {
                call.method == "GET" && call.url == address -> {
                    LibraryAuthHttpResponse(200, body = """{"code":0,"data":"$login"}""")
                }
                call.method == "GET" && call.url == login -> LibraryAuthHttpResponse(
                    200,
                    body = """<form><input type="hidden" name="execution" value="exec-fixture-1"><input name="lt" value="LT-fixture&amp;1"></form>""",
                )
                call.method == "POST" && call.url == "$CAS/tpass/rsa" -> {
                    assertEquals("", call.body)
                    LibraryAuthHttpResponse(200, body = """{"publicKey":"$encodedKey"}""")
                }
                call.method == "POST" && call.url == login -> {
                    assertEquals("https://pass.syau.edu.cn", call.headers["Origin"])
                    assertEquals(login, call.headers["Referer"])
                    assertEquals("application/x-www-form-urlencoded", call.headers["Content-Type"])
                    val form = fields(requireNotNull(call.body))
                    assertEquals(setOf("ul", "pl", "lt", "execution", "_eventId"), form.keys)
                    assertEquals("20240001", decrypt(form.getValue("ul"), pair))
                    assertEquals("P@ss中文!", decrypt(form.getValue("pl"), pair))
                    assertEquals("LT-fixture&1", form["lt"])
                    assertEquals("exec-fixture-1", form["execution"])
                    assertEquals("submit", form["_eventId"])
                    assertFalse(call.body.contains("P@ss"))
                    LibraryAuthHttpResponse(302, mapOf("location" to callback))
                }
                call.method == "GET" && call.url == callback -> {
                    LibraryAuthHttpResponse(302, mapOf("location" to "$PORTAL/#/ic/home", "Set-Cookie" to "JSESSIONID=fixture"))
                }
                call.method == "GET" && call.url == userInfo -> {
                    assertEquals("1", call.headers["lan"])
                    LibraryAuthHttpResponse(200, body = infoBody)
                }
                else -> throw AssertionError("unexpected request ${call.method} ${call.url}")
            }
        }

    @Test
    fun ordinaryCasExchangeEncryptsOnlyCredentialsAndRequiresPortalToken() = runBlocking {
        val transport = successfulTransport()
        val session = LibraryPortalCasAuthenticator(transport).authenticate(LibraryLoginCredentials("20240001", "P@ss中文!"))
        assertEquals(LibrarySession("fresh-token-123", 20240001, "张三", "fixture", false), session)
        assertEquals(
            listOf("GET", "GET", "POST", "POST", "GET", "GET"),
            transport.calls.map(Call::method),
        )
        assertFalse(transport.calls.any { it.url.contains("#/ic/home") })
        assertTrue(transport.calls.filter { it.url.contains("pass.syau.edu.cn") }.all { it.method == "GET" || it.url.endsWith("/tpass/rsa") || it.url == login })
    }

    @Test
    fun published512BitRsaKeyIsAcceptedForShortCredentials() = runBlocking {
        // Regression for the live CAS key (128 Base64 chars / 94 DER bytes); no live key is embedded here.
        val small = KeyPairGenerator.getInstance("RSA").apply { initialize(512) }.generateKeyPair()
        val encoded = Base64.getEncoder().encodeToString(small.public.encoded)
        assertEquals(128, encoded.length)
        val transport = successfulTransport(pair = small, encodedKey = encoded)
        val session = LibraryPortalCasAuthenticator(transport)
            .authenticate(LibraryLoginCredentials("20240001", "P@ss中文!"))
        assertEquals("fresh-token-123", session?.token)
        assertEquals(20240001L, session?.accNo)
        assertEquals(6, transport.calls.size)
    }

    @Test
    fun nestedUserInfoAndDirectSuccessfulCallbackAreAccepted() = runBlocking {
        val transport = RecordingTransport { call ->
            when {
                call.url == address -> LibraryAuthHttpResponse(200, body = """{"code":0,"data":"$login"}""")
                call.url == login && call.method == "GET" -> LibraryAuthHttpResponse(200, body = """<input name='lt' value='lt2'><input name=execution value=exec2>""")
                call.url == "$CAS/tpass/rsa" -> LibraryAuthHttpResponse(200, body = """{"publicKey":"$publicKey"}""")
                call.url == login && call.method == "POST" -> LibraryAuthHttpResponse(302, mapOf("Location" to callback))
                call.url == callback -> LibraryAuthHttpResponse(200, body = "landing")
                call.url == userInfo -> LibraryAuthHttpResponse(200, body = """{"code":0,"data":{"userInfo":{"token":"nested-token","accNo":"42"}}}""")
                else -> throw AssertionError("unexpected request ${call.method} ${call.url}")
            }
        }
        val session = LibraryPortalCasAuthenticator(transport).authenticate(LibraryLoginCredentials("u", "p"))
        assertEquals("nested-token", session?.token)
        assertEquals(42L, session?.accNo)
        assertFalse(session?.expired ?: true)
    }

    @Test
    fun redirectWithoutUsableTokenIsNeverReportedAsLogin() = runBlocking {
        val transport = successfulTransport("""{"code":0,"data":{"token":"","accNo":20240001}}""")
        assertNull(LibraryPortalCasAuthenticator(transport).authenticate(LibraryLoginCredentials("20240001", "P@ss中文!")))
        assertEquals(userInfo, transport.calls.last().url)
    }

    @Test
    fun expiredCodeAndMissingAccountAreRejected() = runBlocking {
        assertNull(LibraryPortalCasAuthenticator(successfulTransport("""{"code":300,"msg":"session expired"}""")).authenticate(LibraryLoginCredentials("20240001", "P@ss中文!")))
        assertNull(LibraryPortalCasAuthenticator(successfulTransport("""{"code":0,"data":{"token":"token-without-account","accNo":0}}""")).authenticate(LibraryLoginCredentials("20240001", "P@ss中文!")))
    }

    @Test
    fun untrustedCallbackOrFrontendRedirectIsNotFollowed() = runBlocking {
        val transport = RecordingTransport { call ->
            when {
                call.url == address -> LibraryAuthHttpResponse(200, body = """{"code":0,"data":"$login"}""")
                call.url == login && call.method == "GET" -> LibraryAuthHttpResponse(200, body = """<input name="lt" value="lt"><input name="execution" value="exec">""")
                call.url == "$CAS/tpass/rsa" -> LibraryAuthHttpResponse(200, body = """{"publicKey":"$publicKey"}""")
                call.url == login && call.method == "POST" -> LibraryAuthHttpResponse(302, mapOf("location" to callback))
                call.url == callback -> LibraryAuthHttpResponse(302, mapOf("location" to "https://evil.example/landing#/ic/home"))
                else -> throw AssertionError("must not follow ${call.url}")
            }
        }
        assertNull(LibraryPortalCasAuthenticator(transport).authenticate(LibraryLoginCredentials("u", "p")))
        assertEquals(callback, transport.calls.last().url)
        assertFalse(transport.calls.any { it.url.contains("evil.example") })
    }

    @Test
    fun foreignAuthEntryMalformedRsaAndBlankCredentialsStopBeforePost() = runBlocking {
        val foreign = RecordingTransport { LibraryAuthHttpResponse(200, body = """{"code":0,"data":"https://evil.example/tpass/login?service=$service"}""") }
        assertNull(LibraryPortalCasAuthenticator(foreign).authenticate(LibraryLoginCredentials("u", "p")))
        assertEquals(1, foreign.calls.size)

        val badKey = RecordingTransport { call ->
            when (call.url) {
                address -> LibraryAuthHttpResponse(200, body = """{"code":0,"data":"$login"}""")
                login -> LibraryAuthHttpResponse(200, body = """<input name="lt" value="lt"><input name="execution" value="exec">""")
                "$CAS/tpass/rsa" -> LibraryAuthHttpResponse(200, body = """{"publicKey":"not-a-key"}""")
                else -> throw AssertionError("unexpected request")
            }
        }
        assertNull(LibraryPortalCasAuthenticator(badKey).authenticate(LibraryLoginCredentials("u", "p")))
        assertEquals("$CAS/tpass/rsa", badKey.calls.last().url)

        val blank = successfulTransport()
        assertNull(LibraryPortalCasAuthenticator(blank).authenticate(LibraryLoginCredentials(" ", "p")))
        assertTrue(blank.calls.isEmpty())
    }

    @Test
    fun successfulLoginHandsPortalOriginCookieToTheApiClientNotTheCredentialCiphertext() = runBlocking {
        val transport = successfulTransport().apply {
            sharedCookies = mapOf("PORTAL_SESSION" to "fixture-session-value")
        }
        val session = LibraryPortalCasAuthenticator(transport)
            .authenticate(LibraryLoginCredentials("20240001", "P@ss中文!"))
        assertTrue(requireNotNull(session).isUsable)
        val cookies = LibraryPortalClient.installCookieManager().cookieStore
            .get(URI("http://58.154.100.28/ic-web/areaBoard"))
            .associate { it.name to it.value }
        assertEquals("fixture-session-value", cookies["PORTAL_SESSION"])
        assertFalse(cookies.values.any { it.contains("P@ss") })
    }

    @Test
    fun fullProfilePayloadFromObservedUserInfoShapeIsAcceptedAndCookiesStayPortalOnly() = runBlocking {
        val body = """{"code":0,"msg":"成功","data":{"accNo":132154780,"token":"fixture-0123456789abcdef0123456789ab","trueName":"张三","logonName":"2024000000","sex":"1","deptName":"某学院","roleId":2,"expiredDate":null,"balance":0,"cardNo":"fixture"}}"""
        val transport = successfulTransport(infoBody = body).apply {
            sharedCookies = mapOf("ic-cookie" to "fresh-portal-cookie")
        }
        val session = LibraryPortalCasAuthenticator(transport).authenticate(LibraryLoginCredentials("20240001", "P@ss中文!"))
        assertEquals("fixture-0123456789abcdef0123456789ab", session?.token)
        assertEquals(132154780L, session?.accNo)
        assertEquals("张三", session?.trueName)
        assertEquals("2024000000", session?.logonName)
        val manager = LibraryPortalClient.installCookieManager()
        val portal = manager.cookieStore.get(URI("http://58.154.100.28/ic-web/auth/userInfo"))
        assertEquals("fresh-portal-cookie", portal.firstOrNull { it.name == "ic-cookie" }?.value)
        assertTrue(manager.cookieStore.get(URI("https://pass.syau.edu.cn/tpass/login")).isNullOrEmpty())
    }

    @Test
    fun cancellationIsPropagatedInsteadOfLookingLikeBadCredentials() {
        try {
            runBlocking {
                val transport = RecordingTransport { throw CancellationException("cancelled fixture") }
                LibraryPortalCasAuthenticator(transport).authenticate(LibraryLoginCredentials("u", "p"))
            }
            fail("cancellation must not be swallowed")
        } catch (_: CancellationException) {
            // Expected: a cancelled coroutine is not an invalid password.
        }
    }

    private companion object {
        const val PORTAL = "http://58.154.100.28"
        const val IC = "$PORTAL/ic-web/"
        const val CAS = "https://pass.syau.edu.cn"
    }
}
