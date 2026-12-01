package cn.dkarbon.enroute.data.srun

/**
 * 深澜自服务端的一次 HTTP 交换。
 *
 * 为什么自己带一套而不是复用 `UrpResponse`：
 * - 深澜的失败形态和 URP 不同（它 302 回**自己的首页** `https://a.syau.edu.cn:8800/`，
 *   不是 CAS 回跳）；判据要按它自己来。
 * - Cookie 名不一样（`PHPSESSID_8800`），路径还带 `:8800` 端口。
 *   URP 的会话是给 `10.2.0.47` 写的，混用会把两套登录态搅在一起。
 */
internal data class SrunResponse(
    val code: Int,
    val body: String,
    /** 3xx 的 Location（若本次是重定向） */
    val location: String? = null,
    /** 本次响应带下来的 Set-Cookie 原文，交给 session 更新 */
    val setCookies: List<String> = emptyList(),
) {
    val ok: Boolean get() = code in 200..299

    /** 拿到了 2xx，且正文不是登录页 —— 这才是真的拿到数据。 */
    val usable: Boolean get() = ok && !SrunParse.looksLikeLogin(body)

    /**
     * 失败分类。**只有 [SrunFailure.SESSION_EXPIRED] / [SrunFailure.LANDED_ON_LOGIN]
     * 允许上层清会话**，其余只表示「这一次没拿到」。
     *
     * 判据来自实测（2026-12-01）：
     * 未登录访问 `/home` → 302 到 `https://a.syau.edu.cn:8800/`，
     * 而那个地址本身就是登录页。所以「302 到根路径」= 掉线。
     */
    val failure: SrunFailure
        get() = when {
            usable -> SrunFailure.NONE
            code == 401 || code == 403 -> SrunFailure.SESSION_EXPIRED
            code in 300..399 -> if (isLoginRedirect(location)) {
                SrunFailure.SESSION_EXPIRED
            } else {
                SrunFailure.UNREACHABLE
            }
            ok -> SrunFailure.LANDED_ON_LOGIN
            else -> SrunFailure.UNREACHABLE
        }

    /**
     * 2xx 且不是登录页 → 正文。
     *
     * @throws SrunSessionExpired 会话过期（该重新登录）
     * @throws SrunHttpException  这一次没拿到（不清会话）
     */
    fun requireOk(where: String): String = when (failure) {
        SrunFailure.NONE -> body
        SrunFailure.SESSION_EXPIRED, SrunFailure.LANDED_ON_LOGIN ->
            throw SrunSessionExpired("$where → HTTP $code（登录页 / 会话过期）")
        else -> throw SrunHttpException(code, where, "$where → HTTP $code（${failure.name}）")
    }
}

/** 会话过期：唯一该清会话、提示重登的情况 */
class SrunSessionExpired(message: String) : Exception(message)

/** 这一次没拿到，但会话可能还好 —— 不许据此清会话 */
class SrunHttpException(
    val code: Int,
    val where: String,
    message: String,
) : Exception(message)

/**
 * 302 的目标是不是登录入口。
 *
 * 实测（2026-12-01，两次取样一致）：
 * ```
 * GET /home  未登录  →  302  Location: https://a.syau.edu.cn:8800/login
 * GET /login         →  200  15116 字节，<title>登录</title>，action="/login"
 * ```
 * 所以判据是 `/login`，不是根路径。之前按根路径判是错的 ——
 * 那会把「真实掉线」漏成「跳转异常」（`UNREACHABLE`），
 * 上层就不会清会话，用户会一直卡在「这次没拿到」。
 */
private fun isLoginRedirect(location: String?): Boolean {
    if (location.isNullOrBlank()) return false
    val lower = location.lowercase().trimEnd('/')
    return lower.endsWith("/login") ||
        lower.contains("/site/login") ||
        lower.contains("loginform")
}
