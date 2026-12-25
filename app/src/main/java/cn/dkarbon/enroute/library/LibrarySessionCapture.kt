package cn.dkarbon.enroute.library

/**
 * Pure-JVM helpers shared by the WebView manual-login fallback and the native portal client.
 *
 * The portal SPA keeps the authenticated profile in `sessionStorage.userInfo` (sometimes only a
 * token is persisted in one of the storages, or in older versions `localStorage`).  The page that
 * finishes the CAS round trip can also live on the registered `wb.dkarbon.cn` landing document,
 * which has its own, empty storage.  In that case only the portal-origin `ic-cookie` is available,
 * so the app asks `/ic-web/auth/userInfo` with that cookie and builds the session from the reply.
 *
 * Nothing in this file logs or persists raw storage/cookie contents.
 */
internal object LibrarySessionCapture {
    const val PORTAL_HOST = "58.154.100.28"
    const val PORTAL_ORIGIN = "http://58.154.100.28"

    data class Captured(
        val session: LibrarySession? = null,
        val tokenOnly: String? = null,
        val origin: String = "",
    ) {
        val hasCandidate: Boolean get() = session?.isUsable == true || !tokenOnly.isNullOrBlank()
        val token: String? get() = session?.takeIf { it.isUsable }?.token ?: tokenOnly
    }

    /**
     * Runs inside the WebView. Only fixed, non-secret storage keys are read and the result is a
     * compact JSON string containing at most that profile/token data; it is never written to logs.
     */
    fun jsProbe(): String =
        "(function(){" +
            "function g(s,k){try{var v=s&&s.getItem(k);return v==null?'':String(v).slice(0,16384)}catch(e){return ''}}" +
            "var ss=null,ls=null;try{ss=window.sessionStorage}catch(e){}try{ls=window.localStorage}catch(e){}" +
            "var o={href:'',origin:'',userInfo:'',token:'',accessToken:'',accNo:''};" +
            "try{o.href=String(location.href).slice(0,2048);o.origin=String(location.origin)}catch(e){}" +
            "o.userInfo=g(ss,'userInfo')||g(ls,'userInfo');" +
            "o.token=g(ss,'token')||g(ls,'token');" +
            "o.accessToken=g(ss,'access_token')||g(ls,'access_token');" +
            "o.accNo=g(ss,'accNo')||g(ls,'accNo')||g(ss,'appAccNo')||g(ls,'appAccNo');" +
            "return JSON.stringify(o);" +
            "})()"

    /** True when an `evaluateJavascript` callback value may contain a profile/token worth handling. */
    fun hasCandidate(raw: String?): Boolean = raw != null && parseProbe(raw).hasCandidate

    /** Parses either a direct `auth/userInfo` JSON body or the compact probe object above. */
    fun parseProbe(raw: String?): Captured {
        val root = unwrapObject(raw) ?: return Captured()
        val origin = root.nonBlankString("origin").orEmpty().take(128)
        // Wrapper produced by jsProbe(): userInfo may be nested JSON text; token/accNo may be separate.
        val userInfoText = root.nonBlankString("userInfo")
        val directToken = tokenValue(root["token"]) ?: tokenValue(root["accessToken"])
        val wrapperAccNo = accNoValue(root)
        var session: LibrarySession? = null
        var tokenOnly: String? = null
        if (userInfoText != null) {
            val fromProfile = parseSessionText(userInfoText, depth = 0)
            if (fromProfile.session != null) {
                session = fromProfile.session
            } else {
                tokenOnly = fromProfile.tokenOnly ?: directToken
                val profileData = runCatching { LibraryJson.parse(userInfoText) }.getOrNull()
                if (tokenOnly != null) {
                    val acc = if (profileData is JsonObject) accNoValue(profileData) else null
                    val finalAcc = acc ?: wrapperAccNo
                    if (finalAcc != null && finalAcc > 0L) {
                        session = LibrarySession(
                            token = tokenOnly,
                            accNo = finalAcc,
                            trueName = if (profileData is JsonObject) nameValue(profileData, "trueName") else null,
                            logonName = if (profileData is JsonObject) nameValue(profileData, "logonName") else null,
                            expired = false,
                        )
                    }
                }
            }
        }
        if (session == null) {
            val direct = extractSession(root)
            if (direct.session != null) {
                session = direct.session
            } else if (tokenOnly == null) {
                tokenOnly = direct.tokenOnly ?: directToken
            }
        }
        if (session == null && tokenOnly != null && wrapperAccNo != null && wrapperAccNo > 0L) {
            session = LibrarySession(tokenOnly, wrapperAccNo, expired = false)
        }
        return Captured(
            session = session?.takeIf { it.isUsable },
            tokenOnly = tokenOnly?.takeIf { it.isNotBlank() && session == null },
            origin = origin,
        )
    }

    /**
     * Parses the body returned by `GET /ic-web/auth/userInfo`. Only code == 0 with a usable token
     * and a positive accNo is accepted; a redirect/HTML page can never masquerade as a login.
     */
    fun parseUserInfo(body: String?): LibrarySession? {
        val root = unwrapObject(body) ?: return null
        if (root.longOrNull("code") != 0L) return null
        return extractSession(root).session
    }

    /** Parses an already-decoded `data` payload from `auth/userInfo` (used by the API client). */
    fun sessionFromData(data: JsonValue?): LibrarySession? =
        (data as? JsonObject)?.let { extractSession(it).session }

    private data class Extracted(val session: LibrarySession?, val tokenOnly: String?)

    private fun parseSessionText(text: String, depth: Int): Extracted {
        if (depth > 3) return Extracted(null, null)
        val root = unwrapObject(text) ?: return Extracted(null, null)
        return extractSession(root, depth)
    }

    private fun extractSession(root: JsonObject, depth: Int = 0): Extracted {
        // Accept {code:0,data:{...}}, {data:{...}}, a profile object itself, or a userInfo string/object.
        val codePresent = root.fields.containsKey("code")
        if (codePresent && root.longOrNull("code") != 0L) return Extracted(null, null)
        val dataObj = root.objectOrNull("data") ?: root
        if (dataObj !== root && dataObj.fields.containsKey("code") && dataObj.longOrNull("code") != 0L) {
            return Extracted(null, null)
        }
        val nested = when (val raw = dataObj["userInfo"]) {
            is JsonObject -> raw
            is JsonString -> if (depth < 3) {
                val nestedRoot = unwrapObject(raw.value) ?: return Extracted(null, null)
                nestedRoot.objectOrNull("data") ?: nestedRoot
            } else null
            else -> null
        }
        val token = tokenValue(dataObj["token"]) ?: tokenValue(nested?.get("token"))
            ?: dataObj.nonBlankString("accessToken")?.let(::usableToken)
            ?: nested?.nonBlankString("accessToken")?.let(::usableToken)
        if (token == null) return Extracted(null, null)
        val accNo = accNoValue(dataObj) ?: accNoValue(nested)
        val person = if (dataObj.fields.containsKey("trueName") || dataObj.fields.containsKey("logonName")) {
            dataObj
        } else nested ?: dataObj
        val trueName = nameValue(person, "trueName") ?: nested?.let { nameValue(it, "trueName") }
        val logonName = nameValue(person, "logonName") ?: nested?.let { nameValue(it, "logonName") }
        if (accNo == null || accNo <= 0L) {
            // A token without an account number cannot be used for bookings, but it may still be
            // combined with accNo from another storage key by [parseProbe].
            return Extracted(null, token)
        }
        return Extracted(
            LibrarySession(
                token = token,
                accNo = accNo,
                trueName = trueName,
                logonName = logonName,
                expired = false,
            ),
            null,
        )
    }

    private fun unwrapObject(raw: String?): JsonObject? {
        var text = raw?.trim().orEmpty()
        if (text.isEmpty() || text.length > 262_144) return null
        repeat(4) {
            val parsed = runCatching { LibraryJson.parse(text) }.getOrNull() ?: return null
            when (parsed) {
                is JsonObject -> return parsed
                is JsonString -> {
                    text = parsed.value.trim()
                    if (text.isEmpty()) return null
                }
                else -> return null
            }
        }
        return null
    }

    private fun tokenValue(value: JsonValue?): String? = when (value) {
        is JsonString -> usableToken(value.value)
        else -> null
    }

    internal fun usableToken(raw: String?): String? =
        raw?.trim()?.takeIf { it.length in 1..4096 && it.all { ch -> ch.code in 0x21..0x7e } }

    private fun accNoValue(obj: JsonObject?): Long? {
        if (obj == null) return null
        for (key in listOf("accNo", "appAccNo")) {
            val raw = obj[key]
            val value = when (raw) {
                is JsonNumber -> raw.toLongOrNull()
                is JsonString -> LibraryJson.integralOrNull(raw.value)
                else -> null
            }
            if (value != null && value > 0L) return value
        }
        return null
    }

    private fun nameValue(obj: JsonObject, key: String): String? {
        val direct = obj.nonBlankString(key)
        if (direct != null) return direct.take(128)
        // Some payloads vary key casing.
        for ((name, value) in obj.fields) {
            if (name.equals(key, ignoreCase = true) && value is JsonString) {
                return value.value.trim().takeIf { it.isNotEmpty() }?.take(128)
            }
        }
        return null
    }

    private val COOKIE_NAME = Regex("[A-Za-z0-9_.\\-]{1,64}")
    private val COOKIE_ATTRIBUTES = setOf(
        "path", "domain", "expires", "max-age", "secure", "httponly", "samesite", "priority", "partitioned",
    )

    /**
     * Parses a `name=value; name2=value2` header (what WebView's CookieManager returns) into a
     * strict cookie map. Set-Cookie attributes and malformed pairs are discarded, never adopted.
     */
    fun parseCookieHeader(header: String?): Map<String, String> {
        if (header.isNullOrBlank() || header.length > 32_768) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (part in header.split(';')) {
            val trimmed = part.trim()
            if (trimmed.isEmpty()) continue
            val eq = trimmed.indexOf('=')
            if (eq <= 0) continue
            val name = trimmed.substring(0, eq).trim()
            var value = trimmed.substring(eq + 1).trim()
            if (!COOKIE_NAME.matches(name)) continue
            if (name.lowercase() in COOKIE_ATTRIBUTES) continue
            if (value.length >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                value = value.substring(1, value.length - 1)
            }
            if (value.isEmpty() || value.length > 4096) continue
            if (value.any { it.isISOControl() || it.isWhitespace() || it == ';' || it == ',' || it == '"' }) continue
            result[name] = value
        }
        return result
    }

    /** Returns a canonical header from a cookie map, or null when there is nothing valid. */
    fun cookieHeader(cookies: Map<String, String>): String? {
        val valid = cookies.entries.filter { (name, value) ->
            COOKIE_NAME.matches(name) && value.isNotEmpty() && value.length <= 4096 &&
                value.none { it.isISOControl() || it.isWhitespace() || it == ';' || it == ',' || it == '"' }
        }
        if (valid.isEmpty()) return null
        return valid.joinToString("; ") { "${it.key}=${it.value}" }
    }
}
