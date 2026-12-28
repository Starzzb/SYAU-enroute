package cn.dkarbon.enroute.library

import cn.dkarbon.enroute.data.CredentialStore
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.MGF1ParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** The remotely created task returned once. The secret is a credential and must be stored sealed. */
data class RemoteSeatTicket(
    val jobId: String,
    val secret: String,
    val runAt: Long,
    val roomId: Long,
    val date: String,
    val beginTime: String,
    val endTime: String,
) {
    override fun toString(): String = "RemoteSeatTicket(redacted=true, runAt=$runAt)"
}

data class RemoteSeatTimeOption(
    val date: String,      // YYYYMMDD
    val beginTime: String, // yyyy-MM-dd HH:mm:ss
    val endTime: String,   // yyyy-MM-dd HH:mm:ss
)

data class RemoteSeatPlan(
    val roomId: Long,
    val date: String,
    val beginTime: String,
    val endTime: String,
    val runAt: Long,
    val candidateDevIds: List<Long>,
    val testName: String = "",
    val memo: String = "",
    /** 首选（第 0 项）+ 备选时段（后续项）；为空时仅使用上面的首选 date/beginTime/endTime */
    val timeOptions: List<RemoteSeatTimeOption> = emptyList(),
    /** 门户规则快照（minDurationMin/maxDurationMin/openStartMinute/openEndMinute/latestMinutes/earliestMinutes），服务器据此受委托执行 */
    val ruleSnapshot: Map<String, Int>? = null,
)

sealed class RemotePlanCheck {
    data class Ready(val plan: RemoteSeatPlan) : RemotePlanCheck()
    data class Invalid(val message: String) : RemotePlanCheck()
}

object RemoteSeatPlanning {
    /**
     * Pure checks shared by the VM and tests. [now] is wall clock in the device zone.
     * A schedule is not a promise that the portal accepts the seat at execution time.
     */
    fun validate(
        areaId: Long?,
        candidateSeatIds: List<Long>,
        date: LocalDate,
        beginMinutes: Int,
        endMinutes: Int,
        runDate: LocalDate,
        runMinutes: Int,
        now: LocalDateTime = LocalDateTime.now(),
        zone: ZoneId = ZoneId.systemDefault(),
        testName: String = "",
        memo: String = "",
        backupSlots: List<Triple<LocalDate, Int, Int>> = emptyList(),
        maxCandidates: Int = 12,
        rule: SeatRule? = null,
        openTimes: List<LibraryOpenRange> = emptyList(),
    ): RemotePlanCheck {
        if (areaId == null || areaId <= 0L) return RemotePlanCheck.Invalid("请先选择场馆区域")
        if (candidateSeatIds.isEmpty()) return RemotePlanCheck.Invalid("请先在座位图中选择至少一个候选")
        if (candidateSeatIds.size > maxCandidates) return RemotePlanCheck.Invalid("候选座位最多 $maxCandidates 个（当前 ${candidateSeatIds.size} 个），请去掉一些再提交")
        if (candidateSeatIds.any { it <= 0L } || candidateSeatIds.distinct().size != candidateSeatIds.size) {
            return RemotePlanCheck.Invalid("候选座位含重复或无效标识，请重新选择")
        }
        if (beginMinutes !in 0..1439 || endMinutes !in 0..1439 || runMinutes !in 0..1439) {
            return RemotePlanCheck.Invalid("时段或执行时刻超出一天范围")
        }
        val begin = date.atTime(beginMinutes / 60, beginMinutes % 60)
        val end = date.atTime(endMinutes / 60, endMinutes % 60)
        val runLocal = runDate.atTime(runMinutes / 60, runMinutes % 60)
        if (!end.isAfter(begin)) return RemotePlanCheck.Invalid("预约结束时间必须晚于开始时间")
        if (!begin.isAfter(now)) return RemotePlanCheck.Invalid("预约开始时间已经过去，请先调整预约时段")
        if (!runLocal.isAfter(now)) return RemotePlanCheck.Invalid("定时执行时间必须晚于当前时间")
        if (runLocal.isAfter(now.plusDays(7))) return RemotePlanCheck.Invalid("定时执行时间最多可设在七天内")
        if (!runLocal.isBefore(end)) return RemotePlanCheck.Invalid("定时执行时间必须早于预约结束时间")
        // 定时抢座同样受门户规则约束：单次时长上下限、开放时段、以及执行时刻（含放号窗口等待）须满足门户放号窗口
        if (rule != null || openTimes.isNotEmpty()) {
            val windowCheck = SeatOccupancyRules.checkPlan(
                rule, openTimes, date, beginMinutes, endMinutes, now, runLocal,
                checkReleaseWindow = rule?.earliestMinutes != null || rule?.latestMinutes != null,
            )
            if (!windowCheck.ok) return RemotePlanCheck.Invalid(windowCheck.reason)
        }
        val runAt = runLocal.atZone(zone).toInstant().toEpochMilli()
        if (runAt <= 0L) return RemotePlanCheck.Invalid("定时执行时间无效")
        val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        val plan = RemoteSeatPlan(
            roomId = areaId,
            date = date.format(DateTimeFormatter.BASIC_ISO_DATE),
            beginTime = begin.format(stamp) + ":00",
            endTime = end.format(stamp) + ":00",
            runAt = runAt,
            candidateDevIds = candidateSeatIds.toList(),
            testName = testName.take(100),
            memo = memo.take(50),
            timeOptions = buildList {
                add(RemoteSeatTimeOption(date.format(DateTimeFormatter.BASIC_ISO_DATE), begin.format(stamp) + ":00", end.format(stamp) + ":00"))
                backupSlots.take(3).forEach { (bd, bs, be) ->
                    val bb = bd.atTime(bs / 60, bs % 60)
                    val eb = bd.atTime(be / 60, be % 60)
                    val optionOk = if (rule != null || openTimes.isNotEmpty()) {
                        SeatOccupancyRules.checkPlan(
                            rule, openTimes, bd, bs, be, now, runLocal,
                            checkReleaseWindow = rule?.earliestMinutes != null || rule?.latestMinutes != null,
                        ).ok
                    } else true
                    if (be > bs && optionOk) {
                        add(RemoteSeatTimeOption(bd.format(DateTimeFormatter.BASIC_ISO_DATE), bb.format(stamp) + ":00", eb.format(stamp) + ":00"))
                    }
                }
            },
            ruleSnapshot = SeatOccupancyRules.ruleSnapshotOf(rule, openTimes),
        )
        return RemotePlanCheck.Ready(plan)
    }
}

enum class RemoteSeatState(val label: String) {
    Scheduled("等待到点"),
    Running("正在逐座尝试"),
    Retrying("正在换图重试"),
    Success("预约成功"),
    Exhausted("候选已逐个尝试"),
    SessionExpired("图书馆会话已过期"),
    Canceled("已取消"),
    Error("执行中断"),
    Uncertain("提交结果待核对"),
    Unknown("状态暂不可识别"),
    ;

    val terminal: Boolean
        get() = this == Success || this == Exhausted || this == SessionExpired ||
            this == Canceled || this == Error || this == Uncertain
}

data class RemoteSeatAttempt(
    val seatId: Long?,
    val stage: String,
    val outcome: String,
) {
    val summary: String
        get() = buildList {
            add(remoteSeatSeatText(seatId))
            when (outcome.trim().lowercase()) {
                "accepted" -> add("已预约")
                "rejected" -> add("验证码未通过")
                "rule_refused" -> add("门户拒绝该座")
                "captcha_tried" -> add("已尝试验证码")
                "session_expired" -> add("会话过期")
                "network_uncertain" -> add("提交结果未知")
                else -> add("处理中或结果未明")
            }
        }.joinToString(" · ")
}

/**
 * One execution step reported by the remote scheduler's status/cancel job.
 *
 * [step] is a stable code: `plan`, `wait`, `session`, `seat_list`, `rule`, `tips`, `captcha`, `submit`.
 * [status] is one of `pending`, `running`, `ok`, `failed`, `skipped`, `uncertain`.
 * [detail] is an optional fixed safe code (for example `accepted`, `rejected`, `rule_refused`,
 * `session_expired`, `network_uncertain`, `refreshed`); it is never a portal message, token or
 * credential. Unknown or malformed step entries are dropped while parsing.
 */
data class RemoteSeatStep(
    val step: String,
    val status: String,
    val seatId: Long? = null,
    val at: Long? = null,
    val detail: String? = null,
) {
    val succeeded: Boolean get() = status == "ok"
    val settled: Boolean
        get() = status == "ok" || status == "failed" || status == "skipped" || status == "uncertain"
}

data class RemoteSeatJob(
    val id: String,
    val state: RemoteSeatState,
    val runAt: Long,
    val updatedAt: Long? = null,
    val currentIndex: Int? = null,
    val total: Int? = null,
    val message: String = "",
    val attempts: List<RemoteSeatAttempt> = emptyList(),
    val steps: List<RemoteSeatStep> = emptyList(),
    /** 当前正在尝试的时段序号（0 = 首选，1+ = 备选）与文案（服务器固定白名单短标签） */
    val activeTimeIndex: Int? = null,
    val activeTimeLabel: String = "",
    val windowPollCount: Int = 0,
    /** 服务器托管计划回读（YYYYMMDD / HH:mm:ss / 候选座位 ID 顺序），用于本地重进后展示真实计划 */
    val planDate: String = "",
    val planBeginTime: String = "",
    val planEndTime: String = "",
    val candidateIds: List<Long> = emptyList(),
    val bundleMode: String = "",
    val bundleWaveIndex: Int = 0,
    val bundleWaves: List<RemoteSeatClient.BundleWaveSummary> = emptyList(),
)

class RemoteSeatException(val error: String, message: String) : Exception(message)

internal object RemoteSeatTicketCodec {
    fun encode(ticket: RemoteSeatTicket): String = buildJsonObject {
        put("jobId", ticket.jobId)
        put("secret", ticket.secret)
        put("runAt", ticket.runAt)
        put("roomId", ticket.roomId)
        put("date", ticket.date)
        put("beginTime", ticket.beginTime)
        put("endTime", ticket.endTime)
    }.toString()

    fun decode(raw: String): RemoteSeatTicket? = runCatching {
        val obj = Json.parseToJsonElement(raw).jsonObject
        val id = obj["jobId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val secret = obj["secret"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val runAt = obj["runAt"]?.jsonPrimitive?.longOrNull ?: return null
        val roomId = obj["roomId"]?.jsonPrimitive?.longOrNull ?: return null
        val date = obj["date"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val begin = obj["beginTime"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val end = obj["endTime"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        if (roomId <= 0L || runAt <= 0L) return null
        RemoteSeatTicket(id, secret, runAt, roomId, date, begin, end)
    }.getOrNull()
}

/**
 * Application-layer envelope for the timed seat scheduler. Inner payloads are always sealed with
 * RSA-OAEP-SHA256 + AES-256-GCM and responses authenticated/decrypted with a per-request key, so a
 * TLS-terminating proxy never obtains plaintext tokens or booking parameters. On the campus network
 * the cleartext 18082 port is used because TLS handshakes to this host are reset on some paths.
 */
object RemoteSeatCrypto {
    const val VERSION = 1
    const val KID = "seat-2026-12-r1"
    const val ENDPOINT = "http://47.95.12.198:18082/api/seat/v1"
    const val ACTION_CREATE = "create"
    const val ACTION_STATUS = "status"
    const val ACTION_CANCEL = "cancel"

    internal const val PINNED_SPKI_BASE64 =
        "MIIBojANBgkqhkiG9w0BAQEFAAOCAY8AMIIBigKCAYEA2ai3TOnzDi9sVppR+6nNjedYjXMH8L3bYaFBsXkPC45yx2thhI5tpU9ijeAFbz6PkMHFi1ZQTIvbiGKNvSZQMRPktR8G9qXMlyk7Fh7nbtY4GrBWEbpq/pCJhg42l+IRq2sSYH6oQ+f+S+/F1KxH/GOXMMqpkIszuAZaw5jKX6uhuEHM0VT61XSXb0z2SekjPUPicvolhPw0jHLNZjcF5Et33k1vSCToyNE3zX1R0zS7N7kACaeSQ7kG177jHob36rbOUnxsj6DqK4lVc+N/oD2Mj+2lWHj8Ik2Cc9ZXs8LbJB+ozivHpQ6+gLXzhqJAlgVenekiuMQAtg4tz4NMnAznFRicBtBtNtKWzAwRqkUwRBQrH0Pkk5PBEET2tz+dP0onBsjjxVLITa+dv5mKw6UyPazUyueEXOT1n+srVASThX8VvLTRmgFcdZGR3o15VL5qaFCoz3AZrJvUtjte/V4Umzttlt6kwtdYXyn1gO9Vh62VemG/1rZvHlDVyCH/AgMBAAE="

    private val json = Json { ignoreUnknownKeys = true }

    internal data class SealedCall(val body: JsonObject, val cek: ByteArray, val nonce: String)

    fun publicKey(): PublicKey = decodePublicKey(PINNED_SPKI_BASE64)

    fun decodePublicKey(base64: String): PublicKey {
        val der = Base64.getDecoder().decode(base64.filterNot(Char::isWhitespace))
        val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(der)) as java.security.interfaces.RSAPublicKey
        if (key.modulus.bitLength() < 3072) throw IllegalArgumentException("RSA key too short")
        if (key.publicExponent != java.math.BigInteger.valueOf(65537)) throw IllegalArgumentException("unexpected exponent")
        return key
    }

    internal fun seal(action: String, body: JsonObject, key: PublicKey, nowMs: Long, random: SecureRandom = SecureRandom()): Pair<String, ByteArray> {
        require(action == ACTION_CREATE || action == ACTION_STATUS || action == ACTION_CANCEL)
        val cek = ByteArray(32).also(random::nextBytes)
        val nonce = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val iv = ByteArray(12).also(random::nextBytes)
        val ts = buildJsonObject {
            body.forEach { (name, value) -> put(name, value) }
            put("ts", nowMs)
        }
        val aad = "enroute-seat-v1:request:$action:$nonce".toByteArray(StandardCharsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(cek, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        val ct = cipher.doFinal(json.encodeToString(JsonObject.serializer(), ts).toByteArray(StandardCharsets.UTF_8))
        val rsa = Cipher.getInstance("RSA/ECB/OAEPPadding")
        rsa.init(
            Cipher.ENCRYPT_MODE, key,
            OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT),
        )
        val ek = rsa.doFinal(cek)
        val envelope = buildJsonObject {
            put("v", VERSION)
            put("kid", KID)
            put("ek", Base64.getEncoder().encodeToString(ek))
            put("n", nonce)
            put("iv", Base64.getEncoder().encodeToString(iv))
            put("ct", Base64.getEncoder().encodeToString(ct))
        }
        return envelope.toString() to cek
    }

    internal fun responseKey(cek: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(cek, "HmacSHA256"))
            doFinal("enroute-seat-v1:response-key".toByteArray(StandardCharsets.UTF_8))
        }

    internal fun openResponse(action: String, nonce: String, cek: ByteArray, raw: String): JsonObject {
        val env = json.parseToJsonElement(raw).jsonObject
        if (env["v"]?.jsonPrimitive?.intOrNull != VERSION) throw RemoteSeatException("bad_envelope", "托管服务返回了不兼容的响应")
        if (env["kid"]?.jsonPrimitive?.contentOrNull != KID) throw RemoteSeatException("bad_envelope", "托管服务密钥标识不匹配")
        val iv = Base64.getDecoder().decode(env["iv"]?.jsonPrimitive?.contentOrNull ?: throw RemoteSeatException("bad_envelope", "响应缺少必要字段"))
        val ct = Base64.getDecoder().decode(env["ct"]?.jsonPrimitive?.contentOrNull ?: throw RemoteSeatException("bad_envelope", "响应缺少必要字段"))
        if (iv.size != 12 || ct.size < 16) throw RemoteSeatException("bad_envelope", "托管服务响应格式异常")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(responseKey(cek), "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD("enroute-seat-v1:response:$action:$nonce".toByteArray(StandardCharsets.UTF_8))
        return try {
            json.parseToJsonElement(String(cipher.doFinal(ct), StandardCharsets.UTF_8)).jsonObject
        } catch (_: Exception) {
            throw RemoteSeatException("bad_envelope", "托管服务响应校验失败")
        }
    }
}

private fun remoteSeatSeatText(id: Long?): String = if (id != null && id > 0) "座位 #$id" else "候选"

/**
 * Blocking HTTP(S) client over the application-layer encrypted envelope. Call from a background
 * dispatcher. The booking status response is deliberately sanitized: it has no portal token,
 * password, raw reservation payload, or secret.
 */
class RemoteSeatClient(
    endpoint: String = RemoteSeatCrypto.ENDPOINT,
    private val publicKey: PublicKey = RemoteSeatCrypto.publicKey(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val post: (String, String) -> String = ::postJson,
) {
    private val base = endpoint.trimEnd('/')

    fun create(
        session: LibrarySession,
        plan: RemoteSeatPlan,
        ticket: RemoteSeatTicket = newTicket(plan),
        relogin: CredentialStore.Credentials? = null,
        portalCookies: String = "",
    ): RemoteSeatTicket {
        val token = session.token
        val accNo = session.accNo
        if (token.isBlank() || accNo == null || accNo <= 0L || session.expired) {
            throw RemoteSeatException("session_required", "请先登录图书馆门户")
        }
        if (relogin != null && (relogin.user.isBlank() || relogin.pass.isEmpty())) {
            throw RemoteSeatException("relogin_invalid", "本机统一身份凭据不完整，未向服务器发送")
        }
        val body = buildJsonObject {
            put("token", token)
            put("accNo", accNo)
            put("jobId", ticket.jobId)
            put("jobSecret", ticket.secret)
            put("plan", buildJsonObject {
                put("roomId", plan.roomId)
                put("date", plan.date)
                put("beginTime", plan.beginTime)
                put("endTime", plan.endTime)
                put("runAt", plan.runAt)
                put("candidateDevIds", buildJsonArray { plan.candidateDevIds.forEach { add(JsonPrimitive(it)) } })
                if (plan.timeOptions.size > 1) {
                    put("timeOptions", buildJsonArray {
                        plan.timeOptions.take(MAX_TIME_OPTIONS_WIRE).forEach { opt ->
                            add(buildJsonObject {
                                put("date", opt.date)
                                put("beginTime", opt.beginTime)
                                put("endTime", opt.endTime)
                            })
                        }
                    })
                }
                putRuleSnapshot(plan.ruleSnapshot)
                put("testName", plan.testName.take(100))
                put("memo", plan.memo.take(50))
            })
            // Only an explicit per-task opt-in adds credentials. The entire envelope is
            // encrypted before leaving the phone; no password is stored in RemoteSeatTicket.
            if (relogin != null) {
                put("relogin", buildJsonObject {
                    put("enabled", true)
                    put("username", relogin.user)
                    put("password", relogin.pass)
                })
            }
            // The library portal requires BOTH `token` header and the portal's `ic-cookie`.
            // Send the current portal-origin cookies inside the same encrypted envelope
            // (never stored in the local ticket file).
            val cleanCookies = portalCookies.trim().take(4096).takeIf {
                it.isNotEmpty() && it.none { ch -> ch.code < 32 || ch.code == 127 }
            }
            if (cleanCookies != null) put("cookies", cleanCookies)
        }
        val result = call(RemoteSeatCrypto.ACTION_CREATE, body)
        if (result.error != null) throw RemoteSeatException(result.error!!, remoteErrorLabel(result.error))
        val job = result.job ?: throw RemoteSeatException("bad_response", "托管服务未返回任务信息")
        if (job.string("id") != ticket.jobId) throw RemoteSeatException("bad_response", "托管服务返回了不匹配的任务编号")
        return ticket
    }

    /** 组合计划回读项（服务端白名单字段解析，未知字段忽略） */
    data class BundleItemSummary(
        val date: String = "",
        val beginTime: String = "",
        val endTime: String = "",
    )

    data class BundleWaveSummary(
        val index: Int = 0,
        val runAt: Long = 0L,
        val status: String = "pending",
        val items: List<BundleItemSummary> = emptyList(),
    )

    /**
     * 组合/周期多波次计划：客户端展开成按执行时刻排序的 runs 发送给服务器。
     * 每波内部 items 作为 timeOptions 兜底（前一个时段没抢到才试下一个），每波座位按 candidateIds 顺序尝试；
     * mode="once" 时任一成功全组停；mode="repeat" 时每期各抢一次并自动滚到下一周期。
     */
    fun createBundle(
        session: LibrarySession,
        roomId: Long,
        candidateIds: List<Long>,
        bundle: ComposedBundle,
        ticket: RemoteSeatTicket,
        relogin: CredentialStore.Credentials? = null,
        portalCookies: String = "",
        ruleSnapshot: Map<String, Int>? = null,
    ): RemoteSeatTicket {
        require(bundle.items.isNotEmpty()) { "组合计划不能为空" }
        val token = session.token
        val accNo = session.accNo
        if (token.isBlank() || accNo == null || accNo <= 0L || session.expired) {
            throw RemoteSeatException("session_required", "请先登录图书馆门户")
        }
        val first = bundle.items.first()
        val fmtDate = DateTimeFormatter.BASIC_ISO_DATE
        val fmtTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        val firstRunMs = first.runAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val body = buildJsonObject {
            put("token", token)
            put("accNo", accNo)
            put("jobId", ticket.jobId)
            put("jobSecret", ticket.secret)
            put("plan", buildJsonObject {
                put("roomId", roomId)
                put("date", first.date.format(fmtDate))
                put("beginTime", first.date.atTime(first.beginMinutes / 60, first.beginMinutes % 60).format(fmtTime) + ":00")
                put("endTime", first.date.atTime(first.endMinutes / 60, first.endMinutes % 60).format(fmtTime) + ":00")
                put("runAt", firstRunMs)
                put("candidateDevIds", buildJsonArray { candidateIds.forEach { add(JsonPrimitive(it)) } })
                put("runs", bundle.toRunsJson(roomId, candidateIds))
                put("bundleMode", bundle.mode)
                putRuleSnapshot(ruleSnapshot)
                put("testName", "")
                put("memo", "")
            })
            if (relogin != null) {
                put("relogin", buildJsonObject {
                    put("enabled", true)
                    put("username", relogin.user)
                    put("password", relogin.pass)
                })
            }
            val cleanCookies = portalCookies.trim().take(4096).takeIf {
                it.isNotEmpty() && it.none { ch -> ch.code < 32 || ch.code == 127 }
            }
            if (cleanCookies != null) put("cookies", cleanCookies)
        }
        val result = call(RemoteSeatCrypto.ACTION_CREATE, body)
        if (result.error != null) throw RemoteSeatException(result.error!!, remoteErrorLabel(result.error))
        val job = result.job ?: throw RemoteSeatException("bad_response", "托管服务未返回任务信息")
        if (job.string("id") != ticket.jobId) throw RemoteSeatException("bad_response", "托管服务返回了不匹配的任务编号")
        return ticket
    }

    fun status(ticket: RemoteSeatTicket): RemoteSeatJob {
        val result = call(RemoteSeatCrypto.ACTION_STATUS, buildJsonObject {
            put("jobId", ticket.jobId)
            put("jobSecret", ticket.secret)
        })
        if (result.error != null) throw RemoteSeatException(result.error!!, remoteErrorLabel(result.error))
        return parseJob(result.job) ?: throw RemoteSeatException("bad_response", "托管服务状态格式无法识别")
    }

    fun cancel(ticket: RemoteSeatTicket): RemoteSeatJob {
        val result = call(RemoteSeatCrypto.ACTION_CANCEL, buildJsonObject {
            put("jobId", ticket.jobId)
            put("jobSecret", ticket.secret)
        })
        if (result.error != null) throw RemoteSeatException(result.error!!, remoteErrorLabel(result.error))
        return parseJob(result.job) ?: throw RemoteSeatException("bad_response", "托管服务取消结果无法识别")
    }

    private data class Decoded(val error: String?, val job: JsonObject?)

    private fun call(action: String, body: JsonObject): Decoded {
        val (envelope, cek) = try {
            RemoteSeatCrypto.seal(action, body, publicKey, clock())
        } catch (_: Exception) {
            throw RemoteSeatException("local_crypto", "本机加密失败，未向服务器发送内容")
        }
        val raw = try {
            post("$base/$action", envelope)
        } catch (_: RemoteSeatException) {
            throw RemoteSeatException("network", "未能连接托管服务；请求是否送达未知，请稍后刷新状态再决定是否重试")
        } catch (_: Exception) {
            throw RemoteSeatException("network", "未能连接托管服务；请求是否送达未知，请稍后刷新状态再决定是否重试")
        }
        val obj = RemoteSeatCrypto.openResponse(action, nonceFromEnvelope(envelope), cek, raw)
        val ok = obj["ok"]?.jsonPrimitive?.booleanOrNull ?: false
        if (!ok) return Decoded(obj.string("error") ?: "server_error", null)
        return Decoded(null, obj["job"]?.let { it as? JsonObject })
    }

    private fun nonceFromEnvelope(envelope: String): String =
        Json.parseToJsonElement(envelope).jsonObject["n"]?.jsonPrimitive?.contentOrNull
            ?: throw RemoteSeatException("bad_envelope", "请求封装异常")

    private fun parseJob(job: JsonObject?): RemoteSeatJob? {
        job ?: return null
        val id = job.string("id")?.takeIf { it.isNotBlank() } ?: return null
        val state = RemoteSeatState.entries.firstOrNull { it.name.equals(job.string("state"), ignoreCase = true) }
            ?: RemoteSeatState.Unknown
        val attempts = (job["attempts"] as? JsonArray)?.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            RemoteSeatAttempt(
                seatId = o["seatId"]?.let { it as? JsonPrimitive }?.longOrNull?.takeIf { it > 0 },
                stage = o.string("stage")?.take(24).orEmpty(),
                outcome = o.string("outcome")?.take(32).orEmpty(),
            )
        }.orEmpty()
        val steps = (job["steps"] as? JsonArray)?.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            val step = o.string("step")?.trim()?.lowercase()?.takeIf { it in STEP_CODES } ?: return@mapNotNull null
            val status = o.string("status")?.trim()?.lowercase()?.takeIf { it in STEP_STATUSES } ?: return@mapNotNull null
            val seatId = (o["seatId"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0L }
            val at = (o["at"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0L }
            val detail = o.string("detail")?.trim()?.lowercase()?.takeIf { STEP_DETAIL_PATTERN.matches(it) }
            RemoteSeatStep(step = step, status = status, seatId = seatId, at = at, detail = detail)
        }.orEmpty().take(MAX_STEPS)
        return RemoteSeatJob(
            id = id.take(80),
            state = state,
            runAt = job["runAt"]?.jsonPrimitive?.longOrNull ?: 0L,
            updatedAt = job["updatedAt"]?.jsonPrimitive?.longOrNull,
            currentIndex = job["currentIndex"]?.jsonPrimitive?.intOrNull,
            total = job["total"]?.jsonPrimitive?.intOrNull,
            message = job.string("message")?.take(160).orEmpty(),
            attempts = attempts.take(64),
            steps = steps,
            activeTimeIndex = job["activeTimeIndex"]?.jsonPrimitive?.intOrNull?.takeIf { it >= 0 },
            activeTimeLabel = job.string("activeTimeLabel")?.take(16).orEmpty().filter { it.code >= 0x20 && it.code < 0x7f || it.code in 0x4e00..0x9fff },
            windowPollCount = job["windowPollCount"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: 0,
            planDate = job.string("planDate")?.trim()?.take(8).orEmpty(),
            planBeginTime = job.string("planBeginTime")?.trim()?.take(19).orEmpty(),
            planEndTime = job.string("planEndTime")?.trim()?.take(19).orEmpty(),
            candidateIds = (job["candidateIds"] as? JsonArray)?.mapNotNull {
                (it as? JsonPrimitive)?.longOrNull?.takeIf { id -> id > 0L }
            }?.distinct()?.take(12).orEmpty(),
            bundleMode = job.string("bundleMode")?.takeIf { it in listOf("once", "repeat") }.orEmpty(),
            bundleWaveIndex = job["bundleWaveIndex"]?.jsonPrimitive?.intOrNull?.coerceAtLeast(0) ?: 0,
            bundleWaves = (job["bundleWaves"] as? JsonArray)?.mapNotNull { wEl ->
                val w = wEl as? JsonObject ?: return@mapNotNull null
                val st = w.string("status")?.takeIf { s -> s in WAVE_STATUSES } ?: return@mapNotNull null
                val items = (w["items"] as? JsonArray)?.mapNotNull { iEl ->
                    val io = iEl as? JsonObject ?: return@mapNotNull null
                    BundleItemSummary(
                        date = io.string("date")?.take(8).orEmpty(),
                        beginTime = io.string("beginTime")?.take(19).orEmpty(),
                        endTime = io.string("endTime")?.take(19).orEmpty(),
                    )
                }?.take(MAX_TIME_OPTIONS_WIRE).orEmpty()
                BundleWaveSummary(
                    index = w["index"]?.jsonPrimitive?.intOrNull ?: 0,
                    runAt = w["runAt"]?.jsonPrimitive?.longOrNull ?: 0L,
                    status = st,
                    items = items,
                )
            }?.take(48).orEmpty(),
        )
    }

    companion object {
        const val MAX_TIME_OPTIONS_WIRE = 8
        private const val MAX_STEPS = 192
        private val WAVE_STATUSES = setOf("pending", "running", "success", "exhausted", "session_expired", "error", "uncertain", "canceled", "skipped")

        /** Step codes the server is allowed to report; anything else is ignored as dirty input. */
        private val STEP_CODES = setOf("plan", "wait", "session", "seat_list", "rule", "tips", "captcha", "submit")

        /** Step statuses; an entry with an unknown status is dropped instead of crashing or guessing. */
        private val STEP_STATUSES = setOf("pending", "running", "ok", "failed", "skipped", "uncertain")

        /** Optional detail is a bounded lowercase code only (never portal prose or credentials). */
        private val STEP_DETAIL_PATTERN = Regex("[a-z][a-z0-9_]{0,31}")

        /** Create the client-owned credential before sending, so an ambiguous network result can still be checked. */
        fun newTicket(plan: RemoteSeatPlan, random: SecureRandom = SecureRandom()): RemoteSeatTicket {
            val uuid = java.util.UUID.randomUUID().toString()
            val secret = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(random::nextBytes))
            return RemoteSeatTicket(uuid, secret, plan.runAt, plan.roomId, plan.date, plan.beginTime, plan.endTime)
        }
    }
}

private fun JsonObject.string(name: String): String? = this[name]?.let { it as? JsonPrimitive }?.contentOrNull

private fun kotlinx.serialization.json.JsonObjectBuilder.putRuleSnapshot(snapshot: Map<String, Int>?) {
    if (snapshot.isNullOrEmpty()) return
    val clean = snapshot.filterKeys {
        it in setOf("minDurationMin", "maxDurationMin", "latestMinutes", "earliestMinutes", "timeIntervalMin", "openStartMinute", "openEndMinute")
    }.filterValues { it in 0..10080 }
    if (clean.isEmpty()) return
    put("ruleSnapshot", buildJsonObject {
        clean.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
    })
}

private fun remoteErrorLabel(code: String): String = when (code) {
    "session_required", "invalid_session", "session_expired" -> "当前会话不可用或已过期；服务器可能仍在处理已发出的预约请求，请刷新状态并以门户记录为准"
    "relogin_invalid" -> "本机统一身份凭据不完整，未向服务器发送"
    "not_found" -> "托管任务不存在，可能已完成清理或凭据无效"
    "invalid_request" -> "托管请求未通过服务器字段校验"
    "invalid_plan" -> "预约计划不符合门户规则（如时长、开放时段、放号提前窗口或执行时刻不合法），请调整后重试"
    "rule_duration_violation" -> "所选时段时长不符合门户最短/最长时长限制（本站 120–300 分钟）"
    "rule_open_hours_violation" -> "所选时段超出图书馆开放预约时段"
    "rule_release_window_violation" -> "执行时刻时该日期尚未进入门户放号预约窗口（门户目前只放今明两天）"
    "rule_release_time_invalid" -> "执行时刻未对齐到该日期在门户放号窗口内的放号时刻（请在目标日期放号时刻前后触发）"
    "too_many_requests" -> "请求过于频繁，请稍后再试"
    "invalid_nonce" -> "请求重放校验失败，请重试"
    else -> "托管服务暂未完成请求（$code）"
}

private fun postJson(url: String, body: String): String {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.requestMethod = "POST"
        connection.connectTimeout = 8_000
        connection.readTimeout = 15_000
        connection.instanceFollowRedirects = false
        connection.doOutput = true
        connection.useCaches = false
        // 18082 nginx rejects curl/wget/python/java UAs with 403 (same rule as MapUploader).
        connection.setRequestProperty("User-Agent", "SYAU-Enroute (personal student test build; seat scheduler)")
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        connection.setRequestProperty("Accept", "application/json")
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        connection.setFixedLengthStreamingMode(bytes.size)
        connection.outputStream.use { it.write(bytes) }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val data = stream?.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > 65_536) throw RemoteSeatException("bad_response", "托管服务响应过大")
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        } ?: ByteArray(0)
        if (status !in 200..299) throw RemoteSeatException("http_$status", "托管服务暂时不可用")
        return String(data, StandardCharsets.UTF_8)
    } finally {
        connection.disconnect()
    }
}
