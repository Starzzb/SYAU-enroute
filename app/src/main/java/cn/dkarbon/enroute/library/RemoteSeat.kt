package cn.dkarbon.enroute.library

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

data class RemoteSeatPlan(
    val roomId: Long,
    val date: String,
    val beginTime: String,
    val endTime: String,
    val runAt: Long,
    val candidateDevIds: List<Long>,
    val testName: String = "",
    val memo: String = "",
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
    ): RemotePlanCheck {
        if (areaId == null || areaId <= 0L) return RemotePlanCheck.Invalid("请先选择场馆区域")
        if (candidateSeatIds.isEmpty()) return RemotePlanCheck.Invalid("请先在座位图中选择至少一个候选")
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

data class RemoteSeatJob(
    val id: String,
    val state: RemoteSeatState,
    val runAt: Long,
    val updatedAt: Long? = null,
    val currentIndex: Int? = null,
    val total: Int? = null,
    val message: String = "",
    val attempts: List<RemoteSeatAttempt> = emptyList(),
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
 * Application-layer envelope for the timed lift scheduler. TLS still has to be valid; this second
 * layer means the reverse proxy never obtains plaintext tokens or booking parameters.
 * No password is part of the request.
 */
object RemoteSeatCrypto {
    const val VERSION = 1
    const val KID = "seat-2026-12-r1"
    const val ENDPOINT = "https://wb.dkarbon.cn/api/seat/v1"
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
 * Blocking HTTPS client. Call from a background dispatcher. The booking status response is
 * deliberately sanitized: it has no portal token, password, raw reservation payload, or secret.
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
    ): RemoteSeatTicket {
        val token = session.token
        val accNo = session.accNo
        if (token.isBlank() || accNo == null || accNo <= 0L || session.expired) {
            throw RemoteSeatException("session_required", "请先登录图书馆门户")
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
                put("testName", plan.testName.take(100))
                put("memo", plan.memo.take(50))
            })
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
        return RemoteSeatJob(
            id = id.take(80),
            state = state,
            runAt = job["runAt"]?.jsonPrimitive?.longOrNull ?: 0L,
            updatedAt = job["updatedAt"]?.jsonPrimitive?.longOrNull,
            currentIndex = job["currentIndex"]?.jsonPrimitive?.intOrNull,
            total = job["total"]?.jsonPrimitive?.intOrNull,
            message = job.string("message")?.take(160).orEmpty(),
            attempts = attempts.take(64),
        )
    }

    companion object {
        /** Create the client-owned credential before sending, so an ambiguous network result can still be checked. */
        fun newTicket(plan: RemoteSeatPlan, random: SecureRandom = SecureRandom()): RemoteSeatTicket {
            val uuid = java.util.UUID.randomUUID().toString()
            val secret = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(random::nextBytes))
            return RemoteSeatTicket(uuid, secret, plan.runAt, plan.roomId, plan.date, plan.beginTime, plan.endTime)
        }
    }
}

private fun JsonObject.string(name: String): String? = this[name]?.let { it as? JsonPrimitive }?.contentOrNull

private fun remoteErrorLabel(code: String): String = when (code) {
    "session_required", "invalid_session", "session_expired" -> "当前会话不可用或已过期，远端任务不会继续"
    "not_found" -> "托管任务不存在，可能已完成清理或凭据无效"
    "invalid_request", "invalid_plan" -> "托管请求未通过服务器字段校验"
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
