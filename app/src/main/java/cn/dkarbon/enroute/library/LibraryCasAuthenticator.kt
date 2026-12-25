package cn.dkarbon.enroute.library

import cn.dkarbon.enroute.data.DebugLog
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * One bounded HTTP exchange used by [LibraryPortalCasAuthenticator]. The production transport
 * owns a private cookie jar; callers never receive cookies, passwords or the form ciphertext.
 */
internal data class LibraryAuthHttpResponse(
    val status: Int,
    val headers: Map<String, String> = emptyMap(),
    val body: String = "",
)

internal fun interface LibraryAuthHttpTransport {
    fun execute(method: String, url: String, headers: Map<String, String>, body: String?): LibraryAuthHttpResponse
}

/** Optional capability of the real transport: hand portal-origin cookies to the API client. */
internal interface LibraryAuthCookieSource {
    fun cookiesForOrigin(host: String): Map<String, String>
}

/**
 * Optional capability of the real transport: start a fresh CAS browser session. Without this,
 * re-login inside the same process reused old CAS cookies and `/tpass/login` answered 302
 * instead of the login form, so every later automatic renewal failed until process restart.
 */
internal interface LibraryAuthJarResettable {
    fun resetAuthCookies()
}

/**
 * Ordinary CAS login for the library portal using the encrypted unified-identity credentials.
 *
 * The protocol is deliberately bounded to the observed SYAU hosts and paths. It does not reuse
 * UrpClient's private session/cookie jar, bypass a captcha, or claim success from a CAS redirect.
 * A usable token must be returned by `/ic-web/auth/userInfo`. JVM tests use a fake transport;
 * during development the Android transport was also exercised with a known-good temporary
 * fixture (never stored), because the live CAS server publishes a 512-bit RSA key.
 * Whether automatic login succeeds in production still depends on the saved credential being
 * current: CAS rejection of a stale saved password is reported as a failed attempt, never a token.
 */
class LibraryPortalCasAuthenticator internal constructor(
    private val transport: LibraryAuthHttpTransport,
    private val report: (String) -> Unit = { DebugLog.log("LIB_AUTH", it) },
) : LibraryPortalAuthenticator {
    constructor() : this(JavaLibraryAuthTransport())


    init {
        (transport as? JavaLibraryAuthTransport)?.observer = ::stage
    }

    override suspend fun authenticate(credentials: LibraryLoginCredentials): LibrarySession? {
        return try {
            login(credentials.user, credentials.pass).also { stage(if (it == null) "result=missing" else "result=ok") }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            stage("exception=" + e.javaClass.simpleName)
            null
        } finally {
            // Keep CAS SSO cookies out of the process-wide API CookieManager once this exchange
            // is over. They are deliberately NOT cleared between individual CAS hops: the JDK/
            // Android HttpURLConnection shares that CookieHandler across the redirect/form flow.
            runCatching { LibraryPortalClient.clearNonPortalCookies() }
        }
    }

    /** Diagnostics contain only fixed stage names, HTTP statuses and safe enum values. */
    private fun stage(message: String) {
        runCatching { report(message) }
    }

    private fun login(user: String, pass: String): LibrarySession? {
        if (user.isBlank() || pass.isBlank() || user.length > 256 || pass.length > 512) {
            stage("input=invalid"); return null
        }
        if (user.any { it.isISOControl() } || pass.any { it.isISOControl() }) {
            stage("input=control"); return null
        }
        // Drop any stale portal cookie before starting a fresh CAS exchange. This prevents an old
        // shared-manager cookie from competing with the transport's private jar on portal hops.
        runCatching { LibraryPortalClient.clearPortalCookies() }
        // A new ordinary login must not inherit the previous CAS SSO session; otherwise CAS
        // answers /tpass/login with a redirect and we never see lt/execution (real 2nd-login bug).
        runCatching { LibraryPortalClient.clearNonPortalCookies() }
        runCatching { (transport as? LibraryAuthJarResettable)?.resetAuthCookies() }

        // 1. Ask the portal where its CAS entry is. Never invent the service ticket URL.
        val address = transport.execute(
            "GET",
            PORTAL_BASE + "auth/address?finalAddress=" + queryEncode("https://wb.dkarbon.cn/#/ic/home") +
                "&errPageUrl=" + queryEncode("https://wb.dkarbon.cn/#/error") +
                "&manager=false&consoleType=16",
            mapOf("Accept" to "application/json, text/plain, */*"),
            null,
        )
        val addressJson = jsonObject(address.body)
        stage("address=http${address.status}/code${addressJson?.int("code")}")
        if (address.status != 200) return null
        if (addressJson == null) return null
        if (addressJson.int("code") != 0) return null
        val entryRaw = addressJson.string("data")?.takeIf(String::isNotBlank) ?: run { stage("address=no-entry"); return null }
        val entry = runCatching { URI(PORTAL_BASE).resolve(entryRaw).toString() }.getOrNull() ?: run { stage("address=bad-uri"); return null }
        if (!allowedAuthUrl(entry)) { stage("address=not-allowed"); return null }

        // 2. Follow only bounded, allow-listed redirects until the CAS login form.
        val (loginUrl, loginPage) = followGet(entry, HTML_ACCEPT) ?: run { stage("cas-page=follow-failed"); return null }
        stage("cas-page=http${loginPage.status}/valid${isValidCasLoginUrl(loginUrl)}")
        if (loginPage.status != 200 || !isValidCasLoginUrl(loginUrl)) return null
        val (lt, execution) = parseCasInputs(loginPage.body) ?: run { stage("cas-page=inputs-missing"); return null }

        // 3. Obtain the per-login RSA public key. Only ul/pl are encrypted.
        val rsa = transport.execute(
            "POST",
            CAS_ORIGIN + "/tpass/rsa",
            mapOf(
                "Accept" to "application/json, text/plain, */*",
                "Content-Type" to "application/x-www-form-urlencoded",
                "Referer" to loginUrl,
            ),
            "",
        )
        val publicKey = jsonObject(rsa.body)?.string("publicKey")
        stage("rsa=http${rsa.status}/key${publicKey != null}")
        if (rsa.status != 200) return null
        if (publicKey == null) return null
        val encryptedUser = rsaEncrypt(publicKey, user) ?: run { stage("rsa=encrypt-user-failed"); return null }
        val encryptedPass = rsaEncrypt(publicKey, pass) ?: run { stage("rsa=encrypt-pass-failed"); return null }
        val form = listOf(
            "ul" to encryptedUser,
            "pl" to encryptedPass,
            "lt" to lt,
            "execution" to execution,
            "_eventId" to "submit",
        ).joinToString("&") { (key, value) -> key + "=" + queryEncode(value) }

        // 4. Submit once to the already validated CAS endpoint; redirects after login use GET.
        var current = loginUrl
        var response = transport.execute(
            "POST",
            current,
            mapOf(
                "Accept" to HTML_ACCEPT,
                "Content-Type" to "application/x-www-form-urlencoded",
                "Referer" to loginUrl,
                "Origin" to CAS_ORIGIN,
            ),
            form,
        )
        if (response.status == 200) {
            stage("post=html/" + htmlHints(response.body, lt))
        }
        var hops = 0
        while (response.status in REDIRECTS) {
            if (hops++ >= MAX_REDIRECTS) { stage("post=too-many-redirects"); return null }
            val location = header(response, "location") ?: run { stage("post=no-location"); return null }
            val nextUri = runCatching { URI(current).resolve(location) }.getOrNull() ?: run { stage("post=bad-location"); return null }
            val currentUri = runCatching { URI(current) }.getOrNull() ?: return null
            // The portal callback may redirect the browser to its registered SPA landing page.
            // Its Set-Cookie is already consumed; do not fetch that page, only verify its origin.
            if (isPortalOrigin(currentUri) &&
                currentUri.rawPath.orEmpty().startsWith("/authcenter/doAuth/") &&
                isRegisteredPortalLanding(nextUri)
            ) {
                stage("post=landing/http${response.status}")
                response = LibraryAuthHttpResponse(200)
                break
            }
            val next = nextUri.toString()
            stage("post=hop$hops/http${response.status}/to=${uriKind(nextUri)}")
            if (!allowedAuthUrl(next)) return null
            val followed = followGet(next, HTML_ACCEPT) ?: run { stage("post=follow-failed"); return null }
            current = followed.first
            response = followed.second
        }
        stage("post=final/http${response.status}")
        if (response.status !in 200..299) return null

        // 5. A redirect or HTML page alone is not a login. Require a usable portal token.
        val info = transport.execute(
            "GET",
            PORTAL_BASE + "auth/userInfo",
            mapOf("Accept" to "application/json, text/plain, */*", "lan" to "1"),
            null,
        )
        val infoJson = jsonObject(info.body)
        val codeClass = when (infoJson?.int("code")) {
            0 -> "zero"
            300 -> "expired"
            null -> "missing"
            else -> "other"
        }
        val parsed = if (info.status == 200) parsePortalSession(info.body) else null
        stage("userinfo=http${info.status}/code=$codeClass/token${parsed != null}")
        if (parsed != null) adoptPortalCookies()
        return parsed
    }

    /**
     * The successful callback also establishes cookies on the portal origin. Its token alone is
     * insufficient for authenticated reads, so hand only those portal cookies to the API client's
     * shared manager. CAS-host cookies remain private to this transport.
     */
    private fun adoptPortalCookies() {
        val source = transport as? LibraryAuthCookieSource ?: return
        val portalHost = LibrarySessionCapture.PORTAL_HOST
        val jar = source.cookiesForOrigin(portalHost)
        if (jar.isEmpty()) { stage("cookies=0"); return }
        // Replaces only http://58.154.100.28 cookies in the shared API CookieManager; CAS cookies
        // stay inside the transport's private jar and never reach this store.
        LibraryPortalClient.replacePortalCookies(jar)
        stage("cookies=${jar.size}")
    }

    /** Fixed booleans only: never write HTML, form values, account names or server messages. */
    private fun htmlHints(html: String, originalLt: String): String {
        val lower = html.lowercase()
        return "len${html.length}/form${html.contains("name=\"lt\"") || html.contains("name='lt'") || html.contains("name=lt")}" +
            "/ltSame${originalLt.isNotEmpty() && html.contains(originalLt)}" +
            "/script${lower.contains("<script")}/location${lower.contains("location.href") || lower.contains("window.location")}" +
            "/captcha${lower.contains("captcha") || html.contains("验证码")}" +
            "/rejected${html.contains("密码错误") || html.contains("密码不正确") || html.contains("认证失败") || html.contains("用户名或密码") || html.contains("用户不存在")}" +
            "/success${html.contains("登录成功") || html.contains("认证成功") || html.contains("正在跳转")}"
    }

    private fun uriKind(uri: URI): String = when {
        isPortalOrigin(uri) && uri.rawPath.orEmpty().startsWith("/authcenter/doAuth/") -> "portal-callback"
        isPortalOrigin(uri) -> "portal"
        isCasOrigin(uri) && uri.rawPath == "/tpass/login" -> "cas-login"
        isCasOrigin(uri) -> "cas"
        else -> "other"
    }

    /** Follow GET/redirect responses only. 307/308 after CAS login also become a read-only GET. */
    private fun followGet(start: String, accept: String): Pair<String, LibraryAuthHttpResponse>? {
        var current = start
        repeat(MAX_REDIRECTS + 1) {
            val currentUri = runCatching { URI(current) }.getOrNull() ?: return null
            if (isRegisteredPortalLanding(currentUri)) {
                // The portal's registered SPA landing is a terminal marker, not a resource to fetch.
                return current to LibraryAuthHttpResponse(200)
            }
            if (!allowedAuthUrl(current)) return null
            val response = transport.execute("GET", current, mapOf("Accept" to accept), null)
            if (response.status !in REDIRECTS) return current to response
            val location = header(response, "location") ?: return null
            current = runCatching { currentUri.resolve(location).toString() }.getOrNull() ?: return null
        }
        return null
    }

    companion object {
        private const val PORTAL_ORIGIN = "http://58.154.100.28"
        private const val PORTAL_BASE = PORTAL_ORIGIN + "/ic-web/"
        private const val CAS_ORIGIN = "https://pass.syau.edu.cn"
        private const val HTML_ACCEPT =
            "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
        private const val MAX_REDIRECTS = 8
        private val INPUT_TAG = Regex("<input\\b[^>]*>", RegexOption.IGNORE_CASE)

        private fun queryEncode(value: String): String = URLEncoder.encode(value, "UTF-8")

        private fun header(response: LibraryAuthHttpResponse, name: String): String? =
            response.headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }
                ?.value?.trim()?.takeIf(String::isNotEmpty)

        private fun normalizedPort(uri: URI): Int = when {
            uri.port != -1 -> uri.port
            uri.scheme.equals("http", ignoreCase = true) -> 80
            uri.scheme.equals("https", ignoreCase = true) -> 443
            else -> -1
        }

        private fun isPortalOrigin(uri: URI): Boolean =
            uri.scheme.equals("http", ignoreCase = true) &&
                uri.host.equals("58.154.100.28", ignoreCase = true) &&
                normalizedPort(uri) == 80 && uri.userInfo == null

        private fun isCasOrigin(uri: URI): Boolean =
            uri.scheme.equals("https", ignoreCase = true) &&
                uri.host.equals("pass.syau.edu.cn", ignoreCase = true) &&
                normalizedPort(uri) == 443 && uri.userInfo == null

        private fun allowedAuthUrl(raw: String): Boolean {
            val uri = runCatching { URI(raw) }.getOrNull() ?: return false
            if (!uri.isAbsolute || uri.rawFragment != null) return false
            val path = uri.rawPath.orEmpty()
            return when {
                isPortalOrigin(uri) -> path.startsWith("/ic-web/") || path.startsWith("/authcenter/") || path == "/"
                isCasOrigin(uri) -> path.startsWith("/tpass/")
                else -> false
            }
        }

        private fun isValidCasLoginUrl(raw: String): Boolean {
            val uri = runCatching { URI(raw) }.getOrNull() ?: return false
            if (!isCasOrigin(uri) || uri.rawPath != "/tpass/login") return false
            val services = uri.rawQuery.orEmpty().split("&").mapNotNull { part ->
                val at = part.indexOf('=')
                if (at <= 0 || part.substring(0, at) != "service") null
                else runCatching { URLDecoder.decode(part.substring(at + 1), "UTF-8") }.getOrNull()
            }
            if (services.size != 1) return false
            val service = runCatching { URI(services.single()) }.getOrNull() ?: return false
            return isPortalOrigin(service) && service.rawFragment == null &&
                service.rawPath.orEmpty().startsWith("/authcenter/doAuth/") &&
                service.rawPath.orEmpty().length > "/authcenter/doAuth/".length
        }

        private fun isRegisteredPortalLanding(uri: URI): Boolean {
            val origin = uri.scheme + "://" + uri.host
            val allowed = (origin.equals("http://58.154.100.28", ignoreCase = true) && normalizedPort(uri) == 80) ||
                (origin.equals("https://wb.dkarbon.cn", ignoreCase = true) && normalizedPort(uri) == 443)
            return allowed && uri.userInfo == null && uri.rawPath.orEmpty().let { it.isEmpty() || it == "/" } &&
                (uri.rawFragment == "/ic/home" || uri.rawFragment == "/error")
        }

        private fun decodeEntities(value: String): String {
            if ('&' !in value) return value
            val named = Regex("&(amp|quot|apos|lt|gt|#39|#x27);", RegexOption.IGNORE_CASE)
            return named.replace(value) {
                when (it.groupValues[1].lowercase()) {
                    "amp" -> "&"
                    "quot" -> "\""
                    "apos", "#39", "#x27" -> "'"
                    "lt" -> "<"
                    else -> ">"
                }
            }
        }

        private fun attribute(tag: String, name: String): String? {
            val match = Regex(
                "\\b" + name + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'>]+))",
                RegexOption.IGNORE_CASE,
            ).find(tag) ?: return null
            val raw = match.groups[1]?.value ?: match.groups[2]?.value ?: match.groups[3]?.value.orEmpty()
            return decodeEntities(raw)
        }

        private fun parseCasInputs(html: String): Pair<String, String>? {
            if (html.isBlank()) return null
            var lt: String? = null
            var execution: String? = null
            for (match in INPUT_TAG.findAll(html)) {
                when (attribute(match.value, "name")?.lowercase()) {
                    "lt" -> lt = attribute(match.value, "value")
                    "execution" -> execution = attribute(match.value, "value")
                }
            }
            val cleanLt = lt?.takeIf { it.isNotEmpty() && it.length <= 2048 && it.none(Char::isISOControl) } ?: return null
            val cleanExec = execution?.takeIf {
                it.isNotEmpty() && it.length <= 512 && it.none(Char::isISOControl)
            } ?: return null
            return cleanLt to cleanExec
        }

        private fun rsaEncrypt(encodedKey: String, plain: String): String? {
            if (encodedKey.length !in 32..8192) return null
            return try {
                val der = Base64.getDecoder().decode(encodedKey)
                val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(der)) as? RSAPublicKey
                    ?: return null
                val bytes = plain.toByteArray(Charsets.UTF_8)
                // The live CAS endpoint currently publishes a 512-bit RSA key (128 Base64 chars).
                // Accept that real key size for PKCS#1 v1.5 interop; TLS still protects transport.
                if (key.modulus.bitLength() < 512 || bytes.size > key.modulus.bitLength() / 8 - 11) return null
                val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
                cipher.init(Cipher.ENCRYPT_MODE, key)
                Base64.getEncoder().encodeToString(cipher.doFinal(bytes))
            } catch (_: Throwable) {
                null
            }
        }

        private fun jsonObject(text: String): JsonObject? {
            if (text.isBlank() || text.length > 1_048_576) return null
            return runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        }

        private fun JsonObject.string(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

        private fun JsonObject.int(key: String): Int? =
            (this[key] as? JsonPrimitive)?.content?.toIntOrNull()

        private fun JsonObject.long(key: String): Long? {
            val raw = (this[key] as? JsonPrimitive)?.content ?: return null
            raw.toLongOrNull()?.let { return it }
            val decimal = raw.toDoubleOrNull() ?: return null
            if (!decimal.isFinite() || decimal <= 0.0 || decimal > Long.MAX_VALUE.toDouble() ||
                decimal % 1.0 != 0.0
            ) return null
            return decimal.toLong()
        }

        private fun usableToken(raw: String?): String? =
            raw?.takeIf { it.length in 1..4096 && it.all { ch -> ch.code in 0x21..0x7e } }

        private fun parsePortalSession(body: String): LibrarySession? {
            val root = jsonObject(body) ?: return null
            if (root.int("code") != 0) return null
            val data = root["data"] as? JsonObject ?: return null
            val nested = data["userInfo"] as? JsonObject
            val token = usableToken(data.string("token")) ?: usableToken(nested?.string("token")) ?: return null
            val accNo = data.long("accNo") ?: data.long("appAccNo") ?: nested?.long("accNo") ?: nested?.long("appAccNo")
            if (accNo == null || accNo <= 0L) return null
            val person = if (data.string("trueName") != null || data.string("logonName") != null) data else nested ?: data
            return LibrarySession(
                token = token,
                accNo = accNo,
                trueName = person.string("trueName")?.takeIf(String::isNotBlank),
                logonName = person.string("logonName")?.takeIf(String::isNotBlank),
                expired = false,
            )
        }
    }
}

/**
 * Production transport with its own in-memory jar. Redirects are never followed automatically.
 * It sends only to URLs already admitted by [LibraryPortalCasAuthenticator], ignores proxy
 * inheritance, caps response bytes and does not log requests, credentials or cookies.
 */
private class JavaLibraryAuthTransport(
    private val maxResponseBytes: Int = 1_048_576,
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = 12_000,
) : LibraryAuthHttpTransport, LibraryAuthCookieSource, LibraryAuthJarResettable {
    private val cookies = mutableMapOf<String, MutableMap<String, String>>()
    var observer: ((String) -> Unit)? = null

    @Synchronized
    override fun cookiesForOrigin(host: String): Map<String, String> =
        cookies[host.lowercase()]?.toMap().orEmpty()

    /** Starts every login from an empty private jar like a fresh browser. */
    @Synchronized
    override fun resetAuthCookies() {
        cookies.clear()
    }

    @Synchronized
    override fun execute(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?,
    ): LibraryAuthHttpResponse {
        val connection = (URL(url).openConnection() as? HttpURLConnection)
            ?: throw IOException("unsupported connection")
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.requestMethod = method
            connection.setRequestProperty("Accept-Encoding", "identity")
            for ((name, value) in headers) connection.setRequestProperty(name, value)
            val host = connection.url.host.lowercase()
            val sentCookies = cookies[host]?.size ?: 0
            cookies[host]?.takeIf { it.isNotEmpty() }?.let { jar ->
                connection.setRequestProperty("Cookie", jar.entries.joinToString("; ") { "${it.key}=${it.value}" })
            }
            if (body != null) {
                val bytes = body.toByteArray(Charsets.UTF_8)
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            val received = linkedMapOf<String, String>()
            connection.headerFields?.forEach { (rawName, values) ->
                if (rawName != null && values != null) {
                    received[rawName.lowercase()] = values.joinToString(",")
                    if (rawName.equals("Set-Cookie", ignoreCase = true)) {
                        for (value in values) absorbCookie(host, value)
                    }
                }
            }
            observer?.invoke(
                "net=${method.lowercase()}/${if (host == "pass.syau.edu.cn") "cas" else "portal"}" +
                    "/http$status/sent$sentCookies/have${cookies[host]?.size ?: 0}",
            )
            val text = if (status in 200..299) {
                val stream = runCatching { connection.inputStream }.getOrNull()
                readBounded(stream)
            } else ""
            return LibraryAuthHttpResponse(status, received, text)
        } finally {
            connection.disconnect()
        }
    }

    private fun absorbCookie(host: String, raw: String) {
        val parts = raw.split(';')
        val first = parts.firstOrNull()?.trim().orEmpty()
        val eq = first.indexOf('=')
        if (eq <= 0) return
        val name = first.substring(0, eq).trim()
        val value = first.substring(eq + 1).trim()
        if (name.isEmpty()) return
        val expired = parts.drop(1).any { part ->
            val token = part.trim()
            token.equals("Max-Age=0", ignoreCase = true) ||
                token.startsWith("Max-Age=-", ignoreCase = true) ||
                token.startsWith("Expires=Thu, 01 Jan 1970", ignoreCase = true)
        }
        if (expired || value.isEmpty()) {
            cookies[host]?.remove(name)
        } else {
            cookies.getOrPut(host) { mutableMapOf() }[name] = value
        }
    }

    private fun readBounded(stream: java.io.InputStream?): String {
        if (stream == null) return ""
        val output = ByteArrayOutputStream()
        stream.use { input ->
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxResponseBytes) throw IOException("response too large")
                output.write(buffer, 0, read)
            }
        }
        return output.toByteArray().toString(Charsets.UTF_8)
    }
}
