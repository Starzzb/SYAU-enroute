package cn.dkarbon.enroute.data.srun

import cn.dkarbon.enroute.data.DebugLog
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher

/**
 * 深澜认证计费系统（自服务端）的客户端。
 *
 * ## 和 `UrpClient` 的关系
 *
 * **两套独立会话，互不干扰**：
 * - URP 在 `10.2.0.47`，cookie 是 `JSESSIONID`；
 * - 深澜在 `a.syau.edu.cn:8800`，cookie 是 `PHPSESSID_8800`。
 *
 * 共用同一份「阻塞式 HttpURLConnection + 手写 cookie」的做法，但不共用实例 ——
 * 把两套登录态塞进一个 jar，任一过期都会牵连另一套。
 *
 * ## 登录流程（2026-12-01 实测）
 *
 * ```
 * ① GET  /                       → csrf token + RSA 公钥 + PHPSESSID_8800
 * ② GET  /site/captcha?refresh=1 → {"hash1":..,"url":"/site/captcha?v=..."}
 *    GET  <url>                  → image/png（90×34，给用户看，App 不 OCR）
 * ③ POST /  表单                 → 302 到 /home（成功）或回登录页带错误（失败）
 * ```
 *
 * **验证码必须由用户手动输入**。实测 `/site/validate-user` 只校验账号密码，
 * 不看验证码；验证码是在真正 `POST /` 时才校验 —— 所以不存在「先验密码再出验证码」
 * 的两段式，必须一开始就把验证码一起带上。
 *
 * ## 只读
 *
 * 只发 GET。写操作（`/home/onekey`、`/user/open`、`/product/change-product`、
 * `/site/logout` 等）**一律不碰**，本类里没有任何调用点。
 */
class SrunClient(private val session: SrunSession = SrunSession()) {
    /** Current srun-only cookie jar, for the separately encrypted SrunSessionStore. */
    fun snapshotCookies(): Map<String, String> = session.snapshot()


    companion object {
        /** 只允许凭据发往这一个主机（与 UrpClient 的 CAS_LOGIN_HOST 同性质） */
        const val BASE = "https://a.syau.edu.cn:8800"

        /**
         * 登录页。
         *
         * 实测：`/` 与 `/login` 都能出登录表单，但**掉线时服务端 302 到 `/login`**，
         * 而且 `/login` 的表单 `action` 也是 `/login`。所以统一走这个地址，
         * 免得「取表单」和「提交」落在两个不同的 URL 上。
         */
        const val LOGIN = BASE + "/login"

        /** 深澜的会话 cookie 名（实测） */
        const val SESSION_COOKIE = "PHPSESSID_8800"

        /**
         * 发请求时的 UA。
         *
         * 深澜**没有** UA 检查（`curl/8.16.0` 直接 200），这里写浏览器的
         * 只是不给运维日志添麻烦，不是绕过什么。
         */
        internal const val UA =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }

    // ── 登录 ──────────────────────────────────────────────

    /**
     * 第一步：取登录页，拿到 csrf 与 RSA 公钥，并建立 session。
     *
     * 深澜的 RSA 公钥**每次请求都变**（实测三次三个不同公钥），所以
     * 「取公钥」这一步必须和「提交」在同一个 session 里，不能缓存复用。
     */
    fun prepareLogin(): SrunLoginForm {
        val r = request(LOGIN, "GET")
        val html = r.body
        val csrf = Regex("""name="_csrf-8800"\s+value="([^"]+)"""")
            .find(html)?.groupValues?.get(1)
            ?: throw SrunHttpException(r.code, "prepareLogin", "登录页里没有 csrf token")
        val publicKey = Regex("""id="public"\s+value="([^"]+)"""", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1)
            ?: throw SrunHttpException(r.code, "prepareLogin", "登录页里没有 RSA 公钥")
        // 公钥原文带 PEM 头尾与换行，用之前要剥掉
        val pem = publicKey
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace(Regex("\\s+"), "")
        DebugLog.step("SRUN", "登录页就绪：csrf=${csrf.length} 字符，公钥=${pem.length} 字符")
        return SrunLoginForm(csrf = csrf, publicKeyPem = pem)
    }

    /**
     * 第二步：取验证码图片。
     *
     * 深澜这里有个坑：`/site/captcha?refresh=1` 返回的是 **JSON**（含一个 `url`），
     * 而不是图片本身。直接 GET `/site/captcha?v=N` 才是 PNG。
     * 所以这里两步合一，调用方只拿到字节。
     */
    fun fetchCaptcha(): ByteArray {
        // 先问一次，让服务端把验证码写进 session，并拿到带随机 v 的地址
        val meta = request(BASE + "/site/captcha?refresh=1&_=" + System.currentTimeMillis(), "GET")
        val url = Regex(""""url"\s*:\s*"([^"]+)"""")
            .find(meta.body)?.groupValues?.get(1)
            ?: "/site/captcha?refresh=1"
        val bytes = requestBytes(BASE + url)
        DebugLog.step("SRUN", "验证码 ${bytes.size} 字节（${url.take(40)}）")
        return bytes
    }

    /**
     * 第三步：提交登录。
     *
     * 密码要 RSA 加密（前端 `jsencrypt` 做的就是这件事，后端会先解密再比对）。
     * 验证码**不加密**，原样提交 —— 它本来就是给人看的四位数字。
     *
     * @return 成功时返回 true；失败抛 [SrunLoginException]，带可展示的原因
     */
    fun submitLogin(form: SrunLoginForm, username: String, password: String, captcha: String): Boolean {
        val encrypted = rsaEncrypt(form.publicKeyPem, password)
        val body = listOf(
            "_csrf-8800" to form.csrf,
            "LoginForm[username]" to username.trim(),
            "LoginForm[password]" to encrypted,
            "LoginForm[verifyCode]" to captcha.trim(),
            "LoginForm[smsCode]" to "",
        ).joinToString("&") { (k, v) -> enc(k) + "=" + enc(v) }

        val r = request(
            LOGIN, "POST", body,
            extra = mapOf(
                "Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8",
                "Referer" to LOGIN,
                "Origin" to BASE,
            ),
        )

        // 成功：302 到 /home；失败：200 回登录页，正文里有 <li>错误原因</li>。
        // 注意这里**不能**用 `r.failure` 判断 —— 302 在 SrunResponse 里被归成
        // SESSION_EXPIRED（对 GET 是对的），但登录成功的 302 恰恰是我们要的结果。
        val wentHome = r.code in 300..399 && r.location?.contains("/home") == true
        if (wentHome) {
            DebugLog.step("SRUN", "登录成功 → /home")
            return true
        }
        // 失败原因只在正文的 error-summary 里。
        //
        // ⚠️ 实测（2026-12-01）：**密码错时验证码根本不校验** ——
        // 故意填错验证码 `0000` + 错密码，报的仍然是「用户名或密码错误」。
        // 也就是说验证码是在密码通过之后才比对的。
        // 所以这里只能按服务器给的那句话分类，**不能**靠「填对了验证码却报错」去推断。
        val reason = Regex("""error-summary.*?<li>([^<]+)</li>""", RegexOption.DOT_MATCHES_ALL)
            .find(r.body)?.groupValues?.get(1)?.trim().orEmpty()
        val kind = when {
            reason.contains("验证码") -> SrunFailure.BAD_CAPTCHA
            reason.contains("密码") || reason.contains("用户名") -> SrunFailure.BAD_CREDENTIALS
            reason.contains("短信") -> SrunFailure.SMS_REQUIRED
            else -> SrunFailure.SCHEMA_CHANGED
        }
        val shown = reason.ifBlank { "登录失败（HTTP ${r.code}，页面里没有错误说明）" }
        DebugLog.step("SRUN", "登录失败：$shown")
        throw SrunLoginException(kind, shown)
    }

    /**
     * 一次完成：取表单 → 不含验证码。
     *
     * 这个重载**不是**给 UI 用的（UI 要先展示验证码让用户输），
     * 是给单测和「会话续期」这类没有验证码的场景留的接口。
     */
    fun isLoggedIn(): Boolean {
        if (!session.hasCookie(SESSION_COOKIE)) return false
        val r = runCatching { request(BASE + "/home", "GET") }.getOrNull() ?: return false
        return r.usable && SrunParse.looksLikeHome(r.body)
    }

    // ── 只读抓取 ──────────────────────────────────────────

    /** 首页：用户信息 + 在线设备 + 产品。 */
    fun home(): SrunHome {
        val r = request(BASE + "/home", "GET")
        val body = r.requireOk("home")
        if (!SrunParse.looksLikeHome(body)) {
            throw SrunHttpException(r.code, "home", "首页结构不符（可能改版）")
        }
        val parsed = SrunParse.parseHome(body, System.currentTimeMillis())
        // 诊断用：把「无感知认证」那一行的原文记进日志。
        //
        // 2026-12-01 真机上这格显示「已关闭」，而 11-26 的夹具是「已开启」。
        // 光看解析结果分不出「深澜那边状态真变了」还是「解析取错了按钮」——
        // 原文一进日志，导出就能比对。
        DebugLog.step(
            "SRUN",
            "无感知认证原文：${SrunParse.macAuthRawSnippet(body)}",
        )
        return parsed
    }

    /** 结算清单（含每个周期用了多少流量）。 */
    fun settlements(page: Int = 1, perPage: Int = 10): SrunSettlePage {
        val url = BASE + "/log/check-out?page=$page&per-page=$perPage"
        val body = request(url, "GET").requireOk("checkout")
        return SrunSettlePage(
            rows = SrunParse.parseSettlements(body),
            page = SrunParse.pageOf(body, page, perPage),
        )
    }

    /** 上网明细。时间窗按深澜的默认（近 30 天），也可以显式给。 */
    fun detailLogs(
        page: Int = 1,
        perPage: Int = 10,
        startTime: String? = null,
        endTime: String? = null,
    ): SrunDetailPage {
        val base = StringBuilder(BASE).append("/log/detail?page=$page&per-page=$perPage")
        if (!startTime.isNullOrBlank() && !endTime.isNullOrBlank()) {
            base.append("&DetailLogSearch%5Bstart_time%5D=").append(enc(startTime))
            base.append("&DetailLogSearch%5Bend_time%5D=").append(enc(endTime))
        }
        val body = request(base.toString(), "GET").requireOk("detail")
        return SrunDetailPage(
            rows = SrunParse.parseDetailLogs(body),
            page = SrunParse.pageOf(body, page, perPage),
        )
    }

    /** 缴费记录。 */
    fun payments(page: Int = 1, perPage: Int = 10): SrunPayPage {
        val url = BASE + "/log/pay?page=$page&per-page=$perPage"
        val body = request(url, "GET").requireOk("pay")
        return SrunPayPage(
            rows = SrunParse.parsePayments(body),
            page = SrunParse.pageOf(body, page, perPage),
        )
    }

    /** 认证失败日志。 */
    fun authLogs(page: Int = 1, perPage: Int = 10): List<SrunAuthLog> {
        val url = BASE + "/log/auth?page=$page&per-page=$perPage"
        return SrunParse.parseAuthLogs(request(url, "GET").requireOk("auth"))
    }

    /** 产品转移历史（只读已发生记录，不发 POST）。 */
    fun productChanges(): List<SrunProductChange> =
        SrunParse.parseProductChanges(request(BASE + "/product/change-product", "GET").requireOk("productChange"))

    /** 多运营商绑定状态。 */
    fun carriers(): List<SrunCarrier> =
        SrunParse.parseCarriers(request(BASE + "/carriers", "GET").requireOk("carriers"))

    /** MAC 绑定列表。 */
    fun macBinds(): List<SrunMacBind> =
        SrunParse.parseMacBinds(request(BASE + "/user/bind-mac", "GET").requireOk("bindMac"))

    /** 无感知认证列表。 */
    fun macAuths(): List<SrunMacAuth> =
        SrunParse.parseMacAuths(request(BASE + "/user/mac-auth", "GET").requireOk("macAuth"))

    /** 会话快照，交给存档（和 UrpClient 的 cookiesSnapshot 同用途） */
    fun cookiesSnapshot(): Map<String, String> = session.snapshot()

    // ── csrf（写操作必需）──────────────────────────────────
    //
    // 2026-12-06 查清：深澜的写按钮虽然 `href` 是 GET 形态，但都带
    // `data-method="post"`，页面里的 yii.js 会把它变成「新建隐藏 form + POST」，
    // 并自动塞一个 `_csrf-8800` 隐藏域（值取自 `<meta name="csrf-token">`）。
    // 也就是说**没有 csrf 的 POST 一定被 Yii 拦掉** —— 之前「一键下线点了没反应」
    // 就是这么来的（代码发了 GET，既换错了方法又没带 csrf）。
    //
    // 这里在每次拿到 200 的 HTML 时顺手把 meta 里的 token 记下来：
    // 它是**带掩码**的 token（Yii2 `maskedCsrfToken`），服务端会先脱掩码再比对，
    // 所以跨页面复用一个旧值是安全的。

    private var csrfToken: String? = null

    private val reCsrfMeta = Regex(
        """<meta\s+name="csrf-token"\s+content="([^"]+)"""",
        RegexOption.IGNORE_CASE,
    )

    private fun absorbCsrf(html: String) {
        if (!html.contains("csrf-token", ignoreCase = true)) return
        reCsrfMeta.find(html)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { csrfToken = it }
    }

    /**
     * 写操作要带的 csrf 表单域。
     *
     * 优先用最近一次页面里的 `<meta name="csrf-token">`（与 yii.js 完全同源），
     * 退而求其次用 cookie 里的 `_csrf-8800`；两者都没有才抛异常 ——
     * 宁可报错也不能发一个注定被拦掉的请求。
     */
    internal fun csrfField(): String {
        val token = csrfToken
            ?: session.snapshot()["_csrf-8800"]?.takeIf { it.isNotEmpty() }
            ?: throw SrunHttpException(0, "csrf", "没有 csrf token：请先刷新一次网费页")
        return "_csrf-8800=" + enc(token)
    }

    // ── 原始请求（只给 SrunActions 的写操作用）────────────────
    //
    // 这两个方法**故意**不解析返回值、不判业务成功 —— 深澜的写端点
    // 都是「改完 302 回首页」，没有结构化结果可判。真正的成功判据是
    // 调用方改完之后**再抓一次首页**看状态变了没。
    //
    // 权限收成 internal，且只在 [SrunActions] 里被调用；
    // UI 层拿不到它们，避免有人绕开双步确认直接发请求。

    /** 发一个 GET（写操作用），结果交给调用方自己再抓一次确认 */
    internal fun rawGet(path: String): Int =
        request(BASE + path, "GET").code

    /**
     * 发一个 POST（写操作用）。
     *
     * @param form 已经拼好的 `k=v&k=v`；**必须**包含 [csrfField] 那一项，否则 Yii 直接拒绝
     * @param refererPath 浏览器点那个按钮时所在的页面（深澜不校验，纯粹为了像浏览器）
     */
    internal fun rawPost(path: String, form: String, refererPath: String = path): Int =
        request(
            BASE + path, "POST", form,
            extra = mapOf(
                "Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8",
                "Referer" to BASE + refererPath,
                "Origin" to BASE,
            ),
        ).code

    // ── HTTP ──────────────────────────────────────────────

    private fun request(
        url: String,
        method: String,
        body: String? = null,
        extra: Map<String, String> = emptyMap(),
    ): SrunResponse {
        var currentUrl = url
        var currentMethod = method
        var currentBody = body
        var hops = 0

        while (hops < 6) {
            val conn = URL(currentUrl).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 10000
            conn.readTimeout = 20000
            conn.requestMethod = currentMethod
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
            val cookie = session.cookieHeader()
            if (cookie.isNotEmpty()) conn.setRequestProperty("Cookie", cookie)
            extra.forEach { (k, v) -> conn.setRequestProperty(k, v) }

            if (currentMethod == "POST") {
                conn.doOutput = true
                val bytes = (currentBody ?: "").toByteArray(Charsets.UTF_8)
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }

            var code: Int
            var location: String? = null
            var text = ""
            var setCookies = emptyList<String>()
            try {
                setCookies = conn.headerFields["Set-Cookie"].orEmpty()
                session.absorb(setCookies)
                code = conn.responseCode
                location = conn.getHeaderField("Location")
                if (code in 200..299) {
                    text = conn.inputStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                    absorbCsrf(text)
                }
            } finally {
                runCatching { conn.disconnect() }
            }

            DebugLog.http(
                tag = "SRUN",
                method = currentMethod,
                url = currentUrl,
                status = code,
                bytes = text.length,
                preview = if (code in 200..299) text else "",
                note = location?.let { "→ " + it.take(80) } ?: "cookie=${session.size()}",
            )

            // 只跟 GET 的重定向。POST 的 302 是登录结果，不该自动跟 ——
            // 跟过去会把「登录成功」变成一次无意义的 /home 抓取，还丢掉 Location 判据。
            if (code in 300..399 && location != null && currentMethod == "GET") {
                currentUrl = URL(URL(currentUrl), location).toString()
                hops++
                continue
            }
            return SrunResponse(code = code, body = text, location = location, setCookies = setCookies)
        }
        return SrunResponse(code = 0, body = "", location = null)
    }

    /** 取字节（验证码图片）。 */
    private fun requestBytes(url: String): ByteArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = 10000
            conn.readTimeout = 20000
            conn.setRequestProperty("User-Agent", UA)
            val cookie = session.cookieHeader()
            if (cookie.isNotEmpty()) conn.setRequestProperty("Cookie", cookie)
            session.absorb(conn.headerFields["Set-Cookie"].orEmpty())
            conn.inputStream.use { it.readBytes() }
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    // ── 工具 ──────────────────────────────────────────────

    /**
     * RSA 公钥加密（X.509 SubjectPublicKeyInfo，PKCS#1 v1.5 填充）。
     *
     * 用 `java.util.Base64` 而不是 `android.util.Base64`：前者在 API 26+ 就有，
     * 而且是**纯 JVM** 的 —— 单元测试里能直接跑真加密，不必给它加 Robolectric。
     */
    internal fun rsaEncrypt(base64Key: String, plain: String): String {
        val der = Base64.getDecoder().decode(base64Key)
        val spec = X509EncodedKeySpec(der)
        val key = KeyFactory.getInstance("RSA").generatePublic(spec)
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(encrypted)
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")
}

/**
 * 登录页上取到的、提交时要用的一次性材料。
 *
 * 两样都是**一次一换**：csrf 绑定 session，RSA 公钥每次 GET 登录页都变。
 * 所以不缓存、不跨 session 复用。
 */
data class SrunLoginForm(
    val csrf: String,
    val publicKeyPem: String,
)

/** 登录失败，带分类与可直接显示的原因 */
class SrunLoginException(
    val kind: SrunFailure,
    val reason: String,
) : Exception(reason)

/**
 * 深澜的会话（cookie 罐）。
 *
 * 只存 `PHPSESSID_8800` 与 `_csrf-8800`。`Language` 之类的无关 cookie 一律不存 ——
 * 存档要加密写入，越少越好。
 */
class SrunSession(
    initial: Map<String, String> = emptyMap(),
) {
    private val cookies = LinkedHashMap<String, String>().apply { putAll(initial) }

    private val keep = setOf("PHPSESSID_8800", "_csrf-8800")

    fun absorb(setCookieHeaders: List<String>) {
        for (raw in setCookieHeaders) {
            val pair = raw.substringBefore(';')
            val i = pair.indexOf('=')
            if (i <= 0) continue
            val name = pair.substring(0, i).trim()
            if (name !in keep) continue
            val value = pair.substring(i + 1).trim()
            if (value.isEmpty()) cookies.remove(name) else cookies[name] = value
        }
    }

    fun hasCookie(name: String): Boolean = cookies[name].orEmpty().isNotEmpty()

    fun cookieHeader(): String =
        cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }

    fun snapshot(): Map<String, String> = cookies.toMap()

    fun size(): Int = cookies.size

    /** 清会话（掉线或用户主动退出） */
    fun clear() = cookies.clear()
}
