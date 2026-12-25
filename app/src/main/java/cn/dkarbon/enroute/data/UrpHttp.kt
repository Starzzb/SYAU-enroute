package cn.dkarbon.enroute.data

/**
 * URP 一次 HTTP 交换的完整结果。
 *
 * 为什么不再只返回正文：以前非 2xx 一律回空串，于是「500 维护页」和「真的没有数据」
 * 在调用方看来一模一样 —— 空列表写进缓存，界面上就成了「这学期没有考试」。
 * 状态码、正文、最终地址一起带回来，判失败的活交给 [UrpFailure]，由调用方决定是
 * 「过期了要重登」还是「这次没拿到」，两者不许混成同一个 null。
 */
internal data class UrpResponse(
    val code: Int,
    val body: String,
    val path: String,
    val location: String? = null,
) {
    val ok: Boolean get() = code in 200..299

    val failure: UrpFailure get() = UrpFailure.of(code, body, location)

    /**
     * 2xx 且不是登录页 / 不是权限拒绝页 → 正文。
     *
     * @throws SessionExpiredException 明确的登录页 / 401 / 403 —— 只有这一种该清会话；
     * @throws UrpForbiddenException 教务整页「无权访问」（多是本学期教学评估没做完）—— 不清会话；
     * @throws UrpHttpException 其余非 2xx（4xx/5xx/跟不动的 3xx）—— 只是这一次没拿到。
     */
    fun requireOk(where: String): String = when (failure) {
        UrpFailure.None -> body
        UrpFailure.Expired -> throw SessionExpiredException(where + " → HTTP " + code + "（登录页/401/403）")
        UrpFailure.Forbidden -> throw UrpForbiddenException(
            where = where,
            needsEvaluation = UrpSigns.needsEvaluation(body),
        )
        else -> throw UrpHttpException(code, where, where + " → HTTP " + code + "（" + failure.name + "）")
    }
}

/** 非 2xx 但不是「会话过期」的失败 —— 界面该说「这次没拿到」，不许清会话 */
class UrpHttpException(
    val code: Int,
    val where: String,
    message: String,
) : Exception(message)

/**
 * 教务整页「无权访问」。
 *
 * 2026-12-23 实测：成绩查询 / 方案完成情况 / 指导性教学计划这些 integratedQuery 页面，
 * 本学期教学评估没做完时回的是 **HTTP 200 + 一整页菜单壳**，`<title>无权访问</title>`，
 * 正文里一句「没有完成评估不能查询成绩、方案完成情况、指导性教学计划完成情况！」。
 * 页里没有 token、没有 fajhh、没有 callback 地址 —— 以前被当成「页面改版了，抠不到数据」。
 *
 * 这不是会话过期（登录页记号一个都没有），所以绝不能清会话；也不是普通网络失败，
 * 所以要单独一类，让界面说人话并给出「去浏览器完成评估」的出口。
 */
class UrpForbiddenException(
    val where: String,
    val needsEvaluation: Boolean,
) : Exception(
    if (needsEvaluation) "教务要求先完成本学期教学评估，才能看这一项" else "教务对这一项返回了「无权访问」",
)

/**
 * 失败分类。**只有 [Expired] 能让上层清会话**，这条是 2026-11-27 定的：
 * 以前「5xx 维护页」也被 [UrpClient.judgeSession] 当成过期，学生被踢下线重登，
 * 而服务器其实只是 502 了一下。
 */
internal enum class UrpFailure {
    None,
    Expired,
    Forbidden,
    Server,
    Client,
    Redirect,
    Unknown;

    companion object {
        fun of(code: Int, body: String, location: String? = null): UrpFailure = when {
            code == 401 || code == 403 -> Expired
            code in 300..399 -> if (UrpSigns.isLoginRedirect(location)) Expired else Redirect
            code in 200..299 -> when {
                UrpSigns.isLoginPage(body) -> Expired
                UrpSigns.isForbiddenPage(body) -> Forbidden
                else -> None
            }
            code in 500..599 -> Server
            code in 400..499 -> Client
            else -> Unknown
        }
    }
}

/**
 * 会话粘滞流程的互斥闸。
 *
 * 空闲教室是「先 POST 选中楼栋，再 GET 问那一栋」的两步流程，选楼状态存在**服务器会话**里。
 * 快速切楼或并发刷新时，A 的第二步可能插到 B 的第一步后面，答出来的是 B 选的那栋 ——
 * 数据不错，但答非所问。所以整段独占，两步之间不许别人选楼。
 *
 * 用 ReentrantLock 而不是协程 Mutex：包里两步本来就是阻塞式 HttpURLConnection，
 * 这段临界区里没有任何挂起点，用协程锁反而要在阻塞线程上再挂一次。
 */
internal object UrpSticky {
    private val freeRoom = java.util.concurrent.locks.ReentrantLock()

    fun <T> withFreeRoom(block: () -> T): T {
        freeRoom.lock()
        return try {
            block()
        } finally {
            freeRoom.unlock()
        }
    }
}

/** 认「这是不是登录页」的记号 —— 写法都来自实测抓包（`docs/_probe/urp/`） */
internal object UrpSigns {

    /** CAS 登录页 / URP 自己的登录页 */
    fun isLoginPage(body: String): Boolean {
        if (body.isBlank()) return false
        val head = if (body.length > 8192) body.substring(0, 8192) else body
        return head.contains("tpass/login") ||
            head.contains("loginForm") ||
            (head.contains("name=\"lt\"") && head.contains("name=\"execution\""))
    }

    /**
     * 教务整页「无权访问」。
     *
     * 判据只认 `<title>无权访问</title>` 这一个记号，而且扫全文不只扫头 8K ——
     * 实测这页是 200 + 约 50KB 的整页菜单壳，标题在 `<head>` 里，但真正说明原因的那句
     * 「没有完成评估不能查询成绩、方案完成情况、指导性教学计划完成情况！」在正文最末尾。
     * 只扫前 8192 字符会漏掉原因那句（[needsEvaluation] 就得扫全文）。
     *
     * 不认登录页记号（`tpass/login` / `loginForm` / `name="lt"`+`name="execution"` 一个都没有），
     * 所以 [UrpFailure.of] 里它排在登录页之后、正常页之前，且**绝不能**当成会话过期。
     */
    fun isForbiddenPage(body: String): Boolean {
        if (body.isBlank()) return false
        return body.contains("<title>无权访问</title>") || body.contains(">无权访问<")
    }

    /** 这张「无权访问」页是不是因为本学期教学评估没做完（实测的正文原话） */
    fun needsEvaluation(body: String): Boolean =
        body.contains("没有完成评估") ||
            body.contains("完成评估才能") ||
            body.contains("教学评估")

    /**
     * 302 的目标是不是登录入口（被踢回登录页 = 会话过期）。
     *
     * 两种形态，都是实测过的：
     * - URP 自家的网关：`http://10.2.0.47/gotoLogin`（会话失效时教务直接回这个，**不带 CAS 域名**）；
     * - CAS 登录页：`https://pass.syau.edu.cn/tpass/login?service=…`。
     *
     * gotoLogin 只按**路径**认（去掉协议/主机/查询串后整段等于 `/gotologin`），
     * 不用裸子串 —— 免得哪天某个正常地址的查询参数里带了这个词就被误判成过期。
     */
    fun isLoginRedirect(location: String?): Boolean {
        if (location.isNullOrBlank()) return false
        val lower = location.lowercase()
        if (lower.contains("pass.syau.edu.cn") || lower.contains("tpass/login")) return true
        val path = lower
            .substringBefore('#')
            .substringBefore('?')
            .removePrefix("http://")
            .removePrefix("https://")
            .let { if (it.contains('/')) it.substring(it.indexOf('/')) else "" }
            .trimEnd('/')
        return path == "/gotologin"
    }
}
