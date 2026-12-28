package cn.dkarbon.enroute.library

import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal const val DEFAULT_BOOKING_TITLE = "图书馆座位预约"
internal const val DEFAULT_MAX_TEXT_CHARS = 4000

/**
 * Converts portal HTML/snippets to inert plain text. It never parses or executes HTML: script,
 * style, noscript, template and iframe bodies are dropped, tags are removed, common entities are
 * decoded once, block boundaries become newlines, whitespace is normalized and output is bounded.
 */
internal object LibraryHtml {
    private val WHITESPACE = Regex("[\\s\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000]+")

    private val SKIP_CONTENT_TAGS = setOf("script", "style", "noscript", "template", "iframe")

    private val BLOCK_TAGS = setOf(
        "p", "div", "li", "ul", "ol", "tr", "table", "tbody", "thead", "tfoot",
        "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "pre", "section",
        "article", "header", "footer", "aside", "dl", "dt", "dd", "figure",
        "figcaption", "main", "nav", "form", "fieldset", "address",
    )

    private val NAMED_ENTITIES = mapOf(
        "amp" to "&",
        "lt" to "<",
        "gt" to ">",
        "quot" to "\"",
        "apos" to "'",
        "nbsp" to " ",
        "ensp" to " ",
        "emsp" to " ",
        "thinsp" to " ",
        "ldquo" to "“",
        "rdquo" to "”",
        "lsquo" to "‘",
        "rsquo" to "’",
        "hellip" to "…",
        "mdash" to "—",
        "ndash" to "–",
        "middot" to "·",
        "bull" to "•",
        "copy" to "©",
        "reg" to "®",
        "times" to "×",
        "divide" to "÷",
        "laquo" to "«",
        "raquo" to "»",
        "zwnj" to "",
        "zwj" to "",
    )

    fun toPlain(input: String?, maxChars: Int = DEFAULT_MAX_TEXT_CHARS): String? {
        if (input == null || maxChars <= 0) return null
        if (input.isEmpty()) return null
        val normalizedInput = input.replace("\r\n", "\n").replace('\r', '\n')
        val withoutMarkup = stripMarkup(normalizedInput)
        val decoded = decodeEntities(withoutMarkup)
        val lines = ArrayList<String>()
        for (rawLine in decoded.split('\n')) {
            val line = rawLine.replace(WHITESPACE, " ").trim()
            if (line.isNotEmpty()) lines.add(line)
        }
        while (lines.isNotEmpty() && lines.last().isEmpty()) lines.removeAt(lines.size - 1)
        val text = lines.joinToString("\n").trim()
        if (text.isEmpty()) return null
        return truncate(text, maxChars)
    }

    private fun truncate(text: String, maxChars: Int): String {
        if (text.length <= maxChars) return text
        if (maxChars == 1) return "…"
        var cut = maxChars - 1
        if (cut > 0 && Character.isHighSurrogate(text[cut - 1])) cut -= 1
        return text.substring(0, cut).trimEnd() + "…"
    }

    private fun stripMarkup(input: String): String {
        val lower = input.lowercase(Locale.ROOT)
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val lt = input.indexOf('<', i)
            if (lt < 0) {
                out.append(input, i, input.length)
                break
            }
            if (lt > i) out.append(input, i, lt)

            if (input.startsWith("<!--", lt)) {
                val end = input.indexOf("-->", lt + 4)
                if (end < 0) break
                i = end + 3
                continue
            }
            if (input.startsWith("<!", lt) || input.startsWith("<?", lt)) {
                val end = findTagEnd(input, lt + 2)
                if (end < 0) break
                i = end + 1
                continue
            }

            val tag = readTag(input, lt)
            if (tag == null) {
                // A literal '<' that does not begin a tag is harmless text.
                out.append('<')
                i = lt + 1
                continue
            }

            if (!tag.closing && !tag.selfClosing && tag.name in SKIP_CONTENT_TAGS) {
                val closeStart = findClosingTagStart(lower, tag.name, tag.end + 1)
                if (closeStart < 0) {
                    i = input.length
                    break
                }
                val closeEnd = input.indexOf('>', closeStart + 2 + tag.name.length)
                i = if (closeEnd < 0) input.length else closeEnd + 1
                continue
            }

            when {
                tag.name == "br" || tag.name == "hr" -> out.append('\n')
                tag.name in BLOCK_TAGS -> out.append('\n')
                tag.name == "td" || tag.name == "th" -> out.append(' ')
            }
            i = tag.end + 1
        }
        return out.toString()
    }

    private fun findTagEnd(input: String, from: Int): Int {
        var quote = '\u0000'
        var i = from
        while (i < input.length) {
            val ch = input[i]
            if (quote != '\u0000') {
                if (ch == quote) quote = '\u0000'
            } else {
                when (ch) {
                    '"', '\'' -> quote = ch
                    '>' -> return i
                }
            }
            i++
        }
        return -1
    }

    private data class MarkupTag(
        val end: Int,
        val closing: Boolean,
        val name: String,
        val selfClosing: Boolean,
    )

    private fun readTag(input: String, start: Int): MarkupTag? {
        var i = start + 1
        if (i >= input.length) return null
        var closing = false
        if (input[i] == '/') {
            closing = true
            i++
        }
        if (i >= input.length) return null
        val nameStart = i
        while (i < input.length) {
            val ch = input[i]
            if (ch.isLetterOrDigit() || ch == '-' || ch == ':' || ch == '_') i++ else break
        }
        if (i == nameStart) return null
        val name = input.substring(nameStart, i).lowercase(Locale.ROOT)

        var quote = '\u0000'
        while (i < input.length) {
            val ch = input[i]
            if (quote != '\u0000') {
                if (ch == quote) quote = '\u0000'
            } else {
                when (ch) {
                    '"', '\'' -> quote = ch
                    '>' -> {
                        val selfClosing = i > start && input[i - 1] == '/'
                        return MarkupTag(i, closing, name, selfClosing)
                    }
                }
            }
            i++
        }
        return null
    }

    private fun findClosingTagStart(lower: String, name: String, from: Int): Int {
        val needle = "</$name"
        var searchFrom = from
        while (searchFrom < lower.length) {
            val index = lower.indexOf(needle, searchFrom)
            if (index < 0) return -1
            val after = index + needle.length
            if (after >= lower.length) return index
            val next = lower[after]
            if (next == '>' || next == '/' || next.isWhitespace()) return index
            searchFrom = index + 2
        }
        return -1
    }

    private fun decodeEntities(input: String): String {
        if ('&' !in input) return input
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch != '&') {
                out.append(ch)
                i++
                continue
            }
            val semi = input.indexOf(';', i + 1)
            if (semi < 0 || semi - i > 32) {
                out.append('&')
                i++
                continue
            }
            val body = input.substring(i + 1, semi)
            val decoded = decodeOneEntity(body)
            if (decoded != null) {
                out.append(decoded)
                i = semi + 1
            } else {
                out.append('&')
                i++
            }
        }
        return out.toString()
    }

    private fun decodeOneEntity(body: String): String? {
        if (body.isEmpty()) return null
        if (body[0] == '#') {
            val hex = body.length > 2 && (body[1] == 'x' || body[1] == 'X')
            val digits = if (hex) body.substring(2) else body.substring(1)
            if (digits.isEmpty()) return null
            val code = if (hex) {
                digits.toIntOrNull(16)
            } else {
                digits.toIntOrNull(10)
            } ?: return null
            if (code <= 0 || code > 0x10FFFF) return null
            if (code in 0xD800..0xDFFF) return null
            if (code in 0xFDD0..0xFDEF) return null
            return String(Character.toChars(code))
        }
        return NAMED_ENTITIES[body.lowercase(Locale.ROOT)]
    }
}

internal object LibraryRules {
    // Portal `statusOption` order and simplified-Chinese labels from the served lang bundle (data[0]).
    private val KNOWN_RESERVATION_BITS = listOf(
        1 to "预约成功",
        2 to "未开始",
        4 to "已开始",
        8 to "未缴费",
        32 to "已缴费",
        256 to "待审核",
        512 to "审核未通过",
        1024 to "审核通过",
        64 to "已签到",
        2048 to "已暂离",
        128 to "已结束",
        16 to "已违约",
        8192 to "待同意",
    )

    private val EXPLICIT_UNAVAILABLE = setOf(
        "false", "0", "closed", "close", "disabled", "disable", "unavailable",
        "stopped", "stop", "off", "no", "不可用", "关闭", "已关闭", "停用", "未开放", "暂停",
    )

    /**
     * Never returns an "available" value. Only `onlyView` and explicit negative states are trusted;
     * positive/unknown status strings wait for the user-selected time and tips check.
     */
    fun inferAvailability(
        onlyView: Boolean,
        rawStatus: String?,
        rawOpenState: String?,
    ): SeatAvailability {
        if (onlyView) return SeatAvailability.ON_SITE_ONLY
        val status = rawStatus?.trim()?.lowercase(Locale.ROOT)
        val open = rawOpenState?.trim()?.lowercase(Locale.ROOT)
        if (status in EXPLICIT_UNAVAILABLE || open in EXPLICIT_UNAVAILABLE) {
            return SeatAvailability.UNAVAILABLE
        }
        return SeatAvailability.UNKNOWN
    }

    fun describeReservationStatus(status: Int?): String {
        if (status == null) return "状态说明暂缺"
        if (status == 0) return "状态说明暂缺（原始值 0）"
        val labels = ArrayList<String>()
        var remaining: Int = status
        for ((bit, label) in KNOWN_RESERVATION_BITS) {
            if ((status and bit) != 0) {
                labels.add(label)
                remaining = remaining and bit.inv()
            }
        }
        if (remaining != 0) labels.add("状态说明暂缺（原始值 $status）")
        return if (labels.isEmpty()) "状态说明暂缺（原始值 $status）" else labels.joinToString("、")
    }

    fun normalizeCaptcha(raw: String): String = raw.trim().uppercase(Locale.ROOT)

    fun isValidCaptcha(normalized: String): Boolean =
        normalized.length == 4 && normalized.all { it in 'A'..'Z' || it in '0'..'9' }

    /** 只有门户明确说图形验证码不对时才允许换图重试；其他拒绝仍按座位失败顺序换座。 */
    fun isCaptchaRejection(message: String?): Boolean {
        val text = message?.trim().orEmpty()
        if (text.isEmpty()) return false
        return text.contains("验证码") || text.contains("验证碼") || text.contains("captcha", ignoreCase = true)
    }

    /**
     * 门户公告接口把 HTML 中的 < > & " 分别写成 PA== Pg== Jg== Ig==（见 chunk-common.js
     * 的 T 函数）。只还原这四种标记，再按 LibraryHtml 的纯文本白名单清洗；没有已知标记的
     * 内容不当作公告正文展示，也绝不把原始字符串或任何脚本交给 WebView。
     */
    fun decodeNoticeContent(input: String?, maxChars: Int = DEFAULT_MAX_TEXT_CHARS): String? {
        if (input.isNullOrBlank()) return null
        if (NOTICE_TOKENS.none { input.contains(it) }) return null
        val decoded = input.replace("PA==", "<")
            .replace("Pg==", ">")
            .replace("Jg==", "&")
            .replace("Ig==", "\"")
        return LibraryHtml.toPlain(decoded, maxChars)
    }

    private val NOTICE_TOKENS = listOf("PA==", "Pg==", "Jg==", "Ig==")
}

private val DISPLAY_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)

private val RESERVATION_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)

internal fun formatReservationTime(time: LocalDateTime): String =
    RESERVATION_TIME_FORMATTER.format(time) + ":00"

internal fun formatEpochMillis(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    DISPLAY_TIME_FORMATTER.format(Instant.ofEpochMilli(millis).atZone(zone))

internal fun friendlyTimeString(raw: String?, zone: ZoneId = ZoneId.systemDefault()): String? {
    val text = raw?.trim() ?: return null
    if (text.isEmpty()) return null
    val isDigits = text.all { it.isDigit() }
    if (isDigits) {
        val number = text.toLongOrNull()
        if (number != null) {
            if (text.length == 13 && number >= 1_000_000_000_000L) {
                return try {
                    formatEpochMillis(number, zone)
                } catch (_: Exception) {
                    text
                }
            }
            if (text.length == 10 && number >= 1_000_000_000L) {
                return try {
                    formatEpochMillis(number * 1000L, zone)
                } catch (_: Exception) {
                    text
                }
            }
        }
    }
    return text
}

internal fun friendlyTimeOf(value: JsonValue?, zone: ZoneId = ZoneId.systemDefault()): String? =
    when (value) {
        is JsonString -> friendlyTimeString(value.value, zone)
        is JsonNumber -> friendlyTimeString(value.raw, zone)
        else -> null
    }

private fun firstFriendlyTime(obj: JsonObject, keys: List<String>, zone: ZoneId): String? {
    for (key in keys) {
        val value = friendlyTimeOf(obj[key], zone)
        if (value != null) return value
    }
    return null
}

private fun firstPlainString(
    obj: JsonObject,
    keys: List<String>,
    maxChars: Int = 160,
): String? {
    for (key in keys) {
        val raw = obj.scalarText(key)
        val plain = LibraryHtml.toPlain(raw, maxChars)
        if (plain != null) return plain
    }
    return null
}

internal object LibraryUrls {
    const val SCHEME = "http"
    const val HOST = "58.154.100.28"
    const val BASE_URL = "http://58.154.100.28/ic-web/"

    fun encode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

    fun endpoint(path: String, params: List<Pair<String, String>> = emptyList()): String {
        val normalizedPath = path.trimStart('/')
        if (params.isEmpty()) return BASE_URL + normalizedPath
        val query = params.joinToString("&") { (name, value) ->
            encode(name) + "=" + encode(value)
        }
        return BASE_URL + normalizedPath + "?" + query
    }

    fun sysConfig(): String = endpoint("sysConfig/public")
    fun seatStatus(): String = endpoint("seatDevice/resvStatus")
    fun seatMenu(): String = endpoint("seatMenu")

    /** Per-area floor-plan artwork metadata (the portal stores it as a sysInfo record). */
    fun seatBackgroundInfo(areaId: Long): String =
        sysInfo(sysType = 2, sysKind = 16, sysValue = areaId)

    /**
     * Normalizes the relative artwork path returned by that record. Backslashes are a storage
     * convention, not a URL scheme: never accept an arbitrary external host from this field.
     */
    fun resolveSeatBackgroundUrl(content: String?): String? {
        val raw = content?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val unified = raw.replace('\\', '/')
        if (unified.startsWith("//") || unified.contains("://")) return null
        val normalized = unified.trimStart('/')
        val relative = normalized.removePrefix("ic-web/")
        if (relative.isEmpty() || relative.contains("..") || relative.contains(':') ||
            relative.contains('?') || relative.contains('#') || relative.startsWith("//")
        ) return null
        val candidate = try {
            java.net.URL(BASE_URL + relative)
        } catch (_: Exception) {
            return null
        }
        if (candidate.protocol != SCHEME || candidate.host != HOST || candidate.port != -1) return null
        if (!candidate.path.startsWith("/ic-web/")) return null
        return candidate.toString()
    }

    fun news(page: Int = 1, pageSize: Int = 10): String = endpoint(
        "news",
        listOf("page" to page.toString(), "pageNum" to pageSize.toString()),
    )

    fun faqQuestions(page: Int = 1, pageSize: Int = 10): String = endpoint(
        "news/questions",
        listOf("page" to page.toString(), "pageNum" to pageSize.toString()),
    )

    fun feedbackOpen(page: Int = 1, pageSize: Int = 10): String = endpoint(
        "feedback/open",
        listOf("page" to page.toString(), "pageNum" to pageSize.toString()),
    )

    fun sysInfo(sysType: Int = 16, sysKind: Int, sysValue: Long = 0L, status: Int? = null): String {
        val params = ArrayList<Pair<String, String>>()
        params.add("sysType" to sysType.toString())
        params.add("sysKind" to sysKind.toString())
        if (status != null) params.add("status" to status.toString())
        params.add("sysValue" to sysValue.toString())
        return endpoint("sysInfo", params)
    }

    fun tips(devId: Long, ruleId: Long, begin: LocalDateTime): String = endpoint(
        "device/tips",
        listOf(
            "devId" to devId.toString(),
            "classKind" to "8",
            "resvRuleId" to ruleId.toString(),
            "chooseBeginTime" to formatReservationTime(begin),
            "isConsole" to "false",
        ),
    )

    fun area(areaId: Long, date: LocalDate): String = endpoint(
        "reserve",
        listOf(
            "roomIds" to areaId.toString(),
            "resvDates" to date.format(DateTimeFormatter.BASIC_ISO_DATE),
            "sysKind" to "8",
        ),
    )

    fun captcha(id: Long = System.currentTimeMillis()): String = endpoint(
        "captcha",
        listOf("id" to id.toString()),
    )

    fun submit(): String = endpoint("reserve")

    fun reservations(
        page: Int,
        pageSize: Int,
        beginDate: LocalDate?,
        endDate: LocalDate?,
        needStatus: Int = 6,
    ): String {
        val params = ArrayList<Pair<String, String>>()
        if (beginDate != null) params.add("beginDate" to beginDate.format(DateTimeFormatter.ISO_LOCAL_DATE))
        if (endDate != null) params.add("endDate" to endDate.format(DateTimeFormatter.ISO_LOCAL_DATE))
        params.add("needStatus" to needStatus.toString())
        params.add("page" to page.toString())
        params.add("pageNum" to pageSize.toString())
        params.add("orderKey" to "gmt_create")
        params.add("orderModel" to "desc")
        return endpoint("reserve/resvInfo", params)
    }

    fun credits(page: Int, pageSize: Int): String = endpoint(
        "creditRec/getOwn",
        listOf("page" to page.toString(), "pageNum" to pageSize.toString()),
    )

    fun cancel(): String = endpoint("reserve/delete")
    fun earlyEnd(): String = endpoint("reserve/endAhaed")
    fun endReserve(): String = endpoint("reserve/endReserve")
    fun expand(): String = endpoint("reserve/time/expand")
    fun expandDuration(resvId: Long): String = endpoint("reserve/time/expand/duration", listOf("resvId" to resvId.toString()))
    fun signRecords(resvId: Long, page: Int, pageSize: Int): String = endpoint(
        "reserve/getSignRec",
        listOf("resvId" to resvId.toString(), "pageNum" to page.toString(), "pageSize" to pageSize.toString(),
            "orderKey" to "createTime", "orderModel" to "desc"),
    )
    fun sysConfigAuth(): String = endpoint("sysConfig")
    fun resvEndList(): String = endpoint("reserve/endList")
    fun help(): String = endpoint("sysInfo/help", listOf("sysType" to "16", "sysKind" to "4", "status" to "2", "sysValue" to "0"))
    fun feedbackOwn(page: Int, pageSize: Int): String = endpoint(
        "feedback/own", listOf("page" to page.toString(), "pageNum" to pageSize.toString(),
            "orderKey" to "gmtCreate", "orderModel" to "desc"),
    )
    fun feedbackSave(): String = endpoint("feedback/save")
    fun feedbackRead(): String = endpoint("feedback/user/read")
    fun accountInfo(): String = endpoint("account/info")
    fun accountUpdate(): String = endpoint("account/update")
    fun creditSurplus(): String = endpoint("creditPunishRec/surPlus")

    fun tempLeave(): String = endpoint("seatOperation/tempLeave")
}

internal object LibraryPayloads {
    private fun jsonObject(entries: List<Pair<String, String>>): String =
        entries.joinToString(prefix = "{", postfix = "}", separator = ",") { (key, rawValue) ->
            LibraryJson.quote(key) + ":" + rawValue
        }

    /**
     * Exactly the eleven fields confirmed for POST reserve. No rule/fee/other unverified fields.
     * Captcha is trimmed/uppercased and title falls back to the required non-empty default.
     */
    fun submitPayload(
        appAccNo: Long,
        resvBeginTime: String,
        resvEndTime: String,
        title: String,
        captcha: String,
        devId: Long,
        memo: String,
    ): String {
        val safeTitle = title.trim().ifBlank { DEFAULT_BOOKING_TITLE }
        val normalizedCaptcha = LibraryRules.normalizeCaptcha(captcha)
        val entries = listOf(
            "sysKind" to "8",
            "appAccNo" to appAccNo.toString(),
            "memberKind" to "1",
            "resvMember" to "[$appAccNo]",
            "resvBeginTime" to LibraryJson.quote(resvBeginTime),
            "resvEndTime" to LibraryJson.quote(resvEndTime),
            "testName" to LibraryJson.quote(safeTitle),
            "captcha" to LibraryJson.quote(normalizedCaptcha),
            "resvProperty" to "0",
            "resvDev" to "[$devId]",
            "memo" to LibraryJson.quote(memo),
        )
        return jsonObject(entries)
    }

    /** The only verified temporary-leave payload. */
    fun tempLeavePayload(resvId: Long): String = "{\"resvId\":$resvId}"
    fun uuidPayload(uuid: String): String = jsonObject(listOf("uuid" to LibraryJson.quote(uuid)))
    fun expandPayload(resvId: Long, duration: Int): String =
        jsonObject(listOf("resvId" to resvId.toString(), "duration" to duration.toString()))
    fun feedbackPayload(content: String): String = jsonObject(listOf("content" to LibraryJson.quote(content)))
    fun contactPayload(field: String, value: String): String {
        require(field == "handPhone" || field == "email")
        return jsonObject(listOf(field to LibraryJson.quote(value)))
    }
}

internal data class PortalEnvelope(
    val code: Int,
    val message: String,
    val data: JsonValue?,
    val count: Int?,
)

internal fun parseEnvelope(body: String): PortalEnvelope {
    val root = try {
        LibraryJson.parse(body)
    } catch (_: JsonParseFailure) {
        throw LibraryFormatException("服务返回内容无法解析，请稍后重试")
    } as? JsonObject ?: throw LibraryFormatException("服务返回格式异常，请稍后重试")
    val codeLong = root.longOrNull("code") ?: throw LibraryFormatException("服务响应缺少状态码")
    if (codeLong !in Int.MIN_VALUE..Int.MAX_VALUE) throw LibraryFormatException("服务响应状态码异常")
    val message = (root.stringOrNull("message") ?: root.stringOrNull("msg"))?.trim().orEmpty()
    val data = root["data"]?.takeUnless { it is JsonNull }
    return PortalEnvelope(codeLong.toInt(), message, data, root.intOrNull("count"))
}

internal data class PortalConfig(
    val title: String,
    val sysKind: Int?,
)

internal fun parseConfig(data: JsonValue?): PortalConfig {
    var title = ""
    var sysKind: Int? = null

    fun apply(key: String, value: String?) {
        val normalized = key.trim().lowercase(Locale.ROOT)
        when (normalized) {
            "sysname", "title", "sysnameinfo" -> {
                val plain = LibraryHtml.toPlain(value, 160)
                if (plain != null) title = plain
            }
            "syskind", "syzkind" -> {
                // "syzkind" is not a real alias; only exact configured keys apply below.
            }
        }
        if (normalized == "syskind") {
            val numeric = LibraryJson.integralOrNull(value.orEmpty())
            if (numeric != null && numeric in Int.MIN_VALUE..Int.MAX_VALUE) sysKind = numeric.toInt()
        }
    }

    when (data) {
        is JsonArray -> {
            for (item in data.items) {
                val obj = item as? JsonObject ?: continue
                val key = obj.nonBlankString("sysKey") ?: obj.nonBlankString("key") ?: continue
                val value = obj.scalarText("sysValue") ?: obj.scalarText("value")
                apply(key, value)
            }
        }
        is JsonObject -> {
            val obj = data as JsonObject
            val directKey = obj.nonBlankString("sysKey") ?: obj.nonBlankString("key")
            if (directKey != null) {
                apply(directKey, obj.scalarText("sysValue") ?: obj.scalarText("value"))
            } else {
                for ((key, value) in obj.fields) {
                    if (value is JsonString || value is JsonNumber || value is JsonBool) {
                        apply(key, value.scalarTextOrNull())
                    }
                }
            }
        }
        else -> Unit
    }
    return PortalConfig(title = title, sysKind = sysKind)
}

internal data class PortalCounts(
    val available: Int?,
    val used: Int?,
)

internal fun parseStatusCounts(data: JsonValue?): PortalCounts {
    val obj = data as? JsonObject ?: return PortalCounts(null, null)
    return PortalCounts(obj.intOrNull("available"), obj.intOrNull("used"))
}

private fun JsonValue?.asArrayList(vararg wrapperKeys: String): JsonArray? = when (this) {
    is JsonArray -> this
    is JsonObject -> {
        var result: JsonArray? = null
        for (key in wrapperKeys) {
            val candidate = this[key]
            if (candidate is JsonArray) {
                result = candidate
                break
            }
        }
        result
    }
    else -> null
}

internal fun parseSeatMenu(data: JsonValue?): List<SeatBuilding> {
    val array = data.asArrayList("list", "records", "rows", "children") ?: return emptyList()
    val buildings = ArrayList<SeatBuilding>()
    for (item in array.items) {
        val obj = item as? JsonObject ?: continue
        val id = obj.longOrNull("id") ?: continue
        val name = LibraryHtml.toPlain(obj.scalarText("name"), 160).orEmpty()
        val total = obj.intOrNull("totalCount") ?: obj.intOrNull("total")
        val remain = obj.intOrNull("remainCount") ?: obj.intOrNull("remain")
        val children = obj["children"].asArrayList("areas", "list", "records", "rows")
        val areas = ArrayList<SeatArea>()
        if (children != null) {
            for (child in children.items) {
                val area = child as? JsonObject ?: continue
                val areaId = area.longOrNull("id") ?: continue
                areas.add(
                    SeatArea(
                        id = areaId,
                        name = LibraryHtml.toPlain(area.scalarText("name"), 160).orEmpty(),
                        total = area.intOrNull("totalCount") ?: area.intOrNull("total"),
                        remain = area.intOrNull("remainCount") ?: area.intOrNull("remain"),
                        spanDay = area.boolOrNull("spanDay"),
                        property = area.intOrNull("property"),
                    ),
                )
            }
        }
        buildings.add(
            SeatBuilding(
                id = id,
                name = name,
                total = total,
                remain = remain,
                areas = areas,
            ),
        )
    }
    return buildings
}

internal fun parseSeatRule(obj: JsonObject): SeatRule = SeatRule(
    ruleId = obj.longOrNull("ruleId"),
    limit = obj.intOrNull("limit"),
    cancelMinutes = obj.intOrNull("cancelMinutes") ?: obj.intOrNull("cancelTime"),
    earliestMinutes = obj.intOrNull("earliestMinutes") ?: obj.intOrNull("earliestResvTime"),
    latestMinutes = obj.intOrNull("latestMinutes") ?: obj.intOrNull("latestResvTime"),
    minResvMinutes = obj.intOrNull("minResvMinutes") ?: obj.intOrNull("minResvTime"),
    maxResvMinutes = obj.intOrNull("maxResvMinutes") ?: obj.intOrNull("maxResvTime"),
    timeIntervalMinutes = obj.intOrNull("timeIntervalMinutes") ?: obj.intOrNull("timeInterval"),
    freezingMinutes = (obj.intOrNull("freezingMinutes") ?: obj.intOrNull("freezingTime") ?: 0).coerceAtLeast(0),
    deadlineTime = obj.longOrNull("deadlineTime")?.takeIf { it > 0L },
    raw = obj.scalarFields(),
)

private val EPOCH_DATE_FORMATTERS: List<DateTimeFormatter> = listOf(
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT),
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT),
    DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss", Locale.ROOT),
    DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm", Locale.ROOT),
    DateTimeFormatter.ISO_LOCAL_DATE,
)

internal fun epochMillisOf(value: JsonValue?, zone: ZoneId = ZoneId.systemDefault()): Long? {
    val text = when (value) {
        is JsonNumber -> value.raw
        is JsonString -> value.value.trim()
        else -> return null
    }
    if (text.all { it.isDigit() }) {
        val number = text.toLongOrNull() ?: return null
        if (text.length == 13) return number
        if (text.length == 10) return number * 1000L
        return null
    }
    for (formatter in EPOCH_DATE_FORMATTERS) {
        try {
            if (formatter === DateTimeFormatter.ISO_LOCAL_DATE) {
                return java.time.LocalDate.parse(text, formatter).atStartOfDay(zone).toInstant().toEpochMilli()
            }
            return java.time.LocalDateTime.parse(text, formatter).atZone(zone).toInstant().toEpochMilli()
        } catch (_: Exception) {
            // Try next known layout; unknown strings stay null rather than inventing a time.
        }
    }
    return null
}

internal fun parseOwnBookingRef(obj: JsonObject): OwnBookingRef {
    val uuid = obj.nonBlankString("uuid")
        ?: obj.nonBlankString("resvUUID")
        ?: obj.nonBlankString("resvUuid")
        ?: ""
    return OwnBookingRef(
        uuid = uuid.ifEmpty { null },
        resvId = obj.longOrNull("resvId"),
        resvStatus = obj.intOrNull("resvStatus"),
        title = firstPlainString(obj, listOf("title", "testName"), 160),
        startTime = firstFriendlyTime(obj, listOf("startTime", "resvBeginTime"), ZoneId.systemDefault()),
        endTime = firstFriendlyTime(obj, listOf("endTime", "resvEndTime"), ZoneId.systemDefault()),
        startMillis = epochMillisOf(obj["startTime"] ?: obj["resvBeginTime"]),
        endMillis = epochMillisOf(obj["endTime"] ?: obj["resvEndTime"]),
        // 源站座位图接口公开返回的占用者字段，按主人要求原样展示（仅内存，不写日志与磁盘）
        personName = firstPlainString(obj, listOf("trueName", "userName", "personName"), 60)?.takeIf { it.isNotBlank() },
        loginNo = obj.scalarText("logonName")?.trim()?.takeIf { it.isNotEmpty() && it.length <= 40 },
    )
}

internal fun parseOpenRanges(array: JsonArray?): List<LibraryOpenRange> {
    if (array == null) return emptyList()
    val out = ArrayList<LibraryOpenRange>()
    for (item in array.items) {
        val obj = item as? JsonObject ?: continue
        val start = obj.nonBlankString("openStartTime") ?: obj.nonBlankString("startTime") ?: continue
        val end = obj.nonBlankString("openEndTime") ?: obj.nonBlankString("endTime") ?: continue
        out.add(LibraryOpenRange(start, end, obj.intOrNull("openLimit")))
    }
    return out
}

/**
 * Parses the portal's top-level seat coordinate (`"x%,y%"`, optionally `",direction"`). Anything
 * malformed or outside the plan returns null; callers retain the raw string for honest fallback.
 */
internal fun parseSeatCoordinate(raw: String?): SeatCoordinate? {
    val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val parts = text.split(',')
    if (parts.size !in 2..3) return null
    val xText = parts[0].trim()
    val yText = parts[1].trim()
    if (xText.isEmpty() || yText.isEmpty()) return null
    val x = xText.toDoubleOrNull() ?: return null
    val y = yText.toDoubleOrNull() ?: return null
    if (!x.isFinite() || !y.isFinite() || x !in 0.0..100.0 || y !in 0.0..100.0) return null
    val rawDirection = if (parts.size == 3) parts[2].trim().takeIf { it.isNotEmpty() } else null
    return SeatCoordinate(
        xPercent = x,
        yPercent = y,
        labelDirection = SeatLabelDirection.fromCode(rawDirection),
        rawDirection = rawDirection,
    )
}

private data class ParsedSeatStyleSize(
    val value: Double?,
    val raw: Map<String, String>,
)

/** Reads a per-device style map, using the PC key `"1"` while preserving every scalar entry. */
private fun parseSeatStyleSize(obj: JsonObject, key: String): ParsedSeatStyleSize {
    val style = obj.objectOrNull(key) ?: return ParsedSeatStyleSize(null, emptyMap())
    val raw = style.scalarFields()
    val value = style.doubleOrNull("1")?.takeIf { it.isFinite() && it >= 0.0 }
    return ParsedSeatStyleSize(value = value, raw = raw.toMap())
}

internal fun parseSeat(obj: JsonObject): LibrarySeat? {
    val id = obj.longOrNull("devId") ?: obj.longOrNull("id") ?: return null
    val devSn = LibraryHtml.toPlain(obj.scalarText("devSn"), 100).orEmpty()
    val devName = LibraryHtml.toPlain(obj.scalarText("devName"), 120).orEmpty()
    val label = devName.ifBlank { devSn }.ifBlank { "—" }
    val rawStatus = obj.scalarText("status")?.trim()?.takeIf { it.isNotEmpty() }
        ?: obj.scalarText("openState")?.trim().orEmpty()
    val rawOpenState = obj.scalarText("openState")?.trim()?.takeIf { it.isNotEmpty() }
    val onlyView = obj.boolOrNull("onlyView") ?: false
    val rule = obj.objectOrNull("resvRule")?.let(::parseSeatRule)
    val rawRuleId = obj.longOrNull("resvRuleId") ?: rule?.ruleId
    val resvInfoArray = obj.arrayOrNull("resvInfo") ?: obj.arrayOrNull("resvInfos")
    val resvInfo = resvInfoArray?.items?.mapNotNull { item ->
        (item as? JsonObject)?.let(::parseOwnBookingRef)
    } ?: emptyList()
    val coordinateRaw = obj["coordinate"]?.scalarTextOrNull()
    val coordinate = obj.stringOrNull("coordinate")?.let(::parseSeatCoordinate)
    val pointSize = parseSeatStyleSize(obj, "pointSize")
    val textSize = parseSeatStyleSize(obj, "textSize")
    return LibrarySeat(
        id = id,
        label = label,
        devSn = devSn,
        devName = devName,
        rawStatus = rawStatus,
        onlyView = onlyView,
        resvInfo = resvInfo,
        rule = rule,
        rawOpenState = rawOpenState,
        rawRuleId = rawRuleId,
        raw = obj.scalarFields(),
        className = obj.stringOrNull("className")?.trim()?.takeIf { it.isNotEmpty() },
        coordinate = coordinate,
        coordinateRaw = coordinateRaw,
        pointProperty = obj.intOrNull("pointProperty"),
        devProp = obj.intOrNull("devProp"),
        pointSize = pointSize.value,
        textSize = textSize.value,
        rawPointSize = pointSize.raw,
        rawTextSize = textSize.raw,
        openTimes = parseOpenRanges(obj.arrayOrNull("openTimes")),
        openStart = obj.nonBlankString("openStart"),
        openEnd = obj.nonBlankString("openEnd"),
        deadlineTime = obj.longOrNull("deadlineTime")?.takeIf { it > 0L },
    )
}

internal fun parseAreaBoard(
    data: JsonValue?,
    areaId: Long,
    date: LocalDate,
    count: Int? = null,
): AreaBoard {
    if (data == null) return AreaBoard(areaId, date, emptyList(), count)
    if (data is JsonNull) return AreaBoard(areaId, date, emptyList(), count)
    val array = data.asArrayList("seatList", "list", "records", "rows", "data")
        ?: throw LibraryFormatException("座位列表格式异常，请稍后重试")
    val seats = array.items.mapNotNull { item -> (item as? JsonObject)?.let(::parseSeat) }
    // Portal reads rule / openTimes from options[0], and per-seat class uses that rule.
    val ruleSource = seats.firstOrNull { it.rule != null }
    val openSource = seats.firstOrNull { it.openTimes.isNotEmpty() } ?: ruleSource
    return AreaBoard(
        areaId = areaId,
        date = date,
        seats = seats.map { seat ->
            if (seat.rule == null && ruleSource != null || seat.openTimes.isEmpty() && !openSource?.openTimes.isNullOrEmpty()) {
                seat.copy(
                    rule = seat.rule ?: ruleSource?.rule,
                    openTimes = if (seat.openTimes.isEmpty()) openSource?.openTimes.orEmpty() else seat.openTimes,
                    openStart = seat.openStart ?: openSource?.openStart,
                    openEnd = seat.openEnd ?: openSource?.openEnd,
                )
            } else {
                seat
            }
        },
        count = count,
    )
}

internal fun parseNews(data: JsonValue?): List<SeatNotice> {
    val array = data.asArrayList("list", "records", "rows") ?: return emptyList()
    val notices = ArrayList<SeatNotice>()
    for (item in array.items) {
        val obj = item as? JsonObject ?: continue
        val uuid = obj.nonBlankString("uuid") ?: obj.scalarText("uuid")?.trim().orEmpty()
        val title = firstPlainString(obj, listOf("title", "noticeTitle"), 200) ?: "暂缺"
        // 门户以四种固定标记混淆 HTML；只解码已核实的标记并输出纯文本。
        val content = obj.scalarText("content")?.let { LibraryRules.decodeNoticeContent(it) }
        notices.add(
            SeatNotice(
                uuid = uuid,
                title = title,
                contentPlain = content,
                gmtCreate = friendlyTimeOf(obj["gmtCreate"]),
            ),
        )
    }
    return notices
}

private fun isSensitiveKey(key: String): Boolean {
    val normalized = key.lowercase(Locale.ROOT).replace("_", "").replace("-", "")
    val sensitiveParts = listOf(
        "token", "password", "passwd", "pwd", "secret", "cookie",
        "authorization", "sessionid", "accesskey",
    )
    return sensitiveParts.any { normalized.contains(it) }
}

private fun JsonValue.asScalarArray(vararg wrapperKeys: String): JsonArray? = when (this) {
    is JsonArray -> this
    is JsonObject -> wrapArrayLookup(this, wrapperKeys)
    else -> null
}

private fun wrapArrayLookup(obj: JsonObject, wrapperKeys: Array<out String>): JsonArray? {
    for (key in wrapperKeys) {
        val value = obj[key]
        if (value is JsonArray) return value
    }
    return null
}

internal fun parseGenericRecords(
    data: JsonValue?,
    titleKeys: List<String> = listOf("title", "name", "question", "testName"),
    maxTitleChars: Int = 160,
): List<LibraryRecord> {
    val array = data.asArrayList("list", "records", "rows") ?: return emptyList()
    val records = ArrayList<LibraryRecord>()
    for (item in array.items) {
        val obj = item as? JsonObject ?: continue
        val title = firstPlainString(obj, titleKeys, maxTitleChars) ?: "—"
        val lines = ArrayList<Pair<String, String>>()
        for ((key, value) in obj.fields) {
            if (isSensitiveKey(key)) continue
            val scalar = value.scalarTextOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val safeValue = LibraryHtml.toPlain(scalar, 800) ?: continue
            if (safeValue.isNotEmpty()) lines.add(key to safeValue)
        }
        records.add(LibraryRecord(title = title, lines = lines))
    }
    return records
}

internal fun parseCredits(data: JsonValue?): List<LibraryRecord> = parseGenericRecords(
    data = data,
    titleKeys = listOf("title", "name", "creditName", "reason", "itemName", "type"),
    maxTitleChars = 160,
)

/** Portal rich text may be the four-token encoded body or already-readable HTML. */
internal fun portalRichText(raw: String?, maxChars: Int = DEFAULT_MAX_TEXT_CHARS): String? {
    if (raw.isNullOrBlank()) return null
    return LibraryRules.decodeNoticeContent(raw, maxChars)
        ?: LibraryHtml.toPlain(raw, maxChars)?.takeIf { it.isNotEmpty() }
}

private fun helpCategory(value: String?): String? = when (value?.trim()) {
    "0" -> "通用"
    "1" -> "空间"
    "2" -> "电子阅览室"
    "4" -> "设备外借"
    "8" -> "座位预约"
    "16" -> "活动空间"
    "32" -> "考研座位"
    else -> null
}

/** Reads help sections lazily. Empty/undecodable bodies are omitted, never replaced with prose. */
internal fun parseHelp(data: JsonValue?): List<LibraryHelpSection> {
    val objects = when (data) {
        is JsonArray -> data.items.mapNotNull { it as? JsonObject }
        is JsonObject -> listOf(data)
        else -> emptyList()
    }
    val result = ArrayList<LibraryHelpSection>()
    for (obj in objects) {
        val raw = obj.scalarText("content") ?: obj.scalarText("sysValue") ?: obj.scalarText("text")
        val body = portalRichText(raw, 12_000) ?: continue
        val rawKind = obj.scalarText("sysKind") ?: obj.scalarText("kind")
        result.add(LibraryHelpSection(category = helpCategory(rawKind), body = body))
    }
    return result
}

/** Own feedback includes only server-returned fields, with portal HTML converted to plain text. */
internal fun parseOwnFeedback(data: JsonValue?, count: Int? = null): FeedbackPage {
    val array = data.asArrayList("list", "records", "rows", "items") ?: return FeedbackPage(emptyList(), count)
    val result = ArrayList<LibraryFeedbackItem>()
    for (item in array.items) {
        val obj = item as? JsonObject ?: continue
        val uuid = obj.nonBlankString("uuid") ?: ""
        val content = portalRichText(obj.scalarText("content"), 4_000) ?: continue
        val status = obj.intOrNull("status")
        result.add(
            LibraryFeedbackItem(
                uuid = uuid,
                content = content,
                reply = portalRichText(obj.scalarText("replyContent"), 4_000)?.takeIf { it.isNotBlank() },
                gmtCreate = friendlyTimeOf(obj["gmtCreate"]),
                unread = status?.let { (it and 8) == 0 },
            ),
        )
    }
    return FeedbackPage(result, count)
}

internal fun parseContactDetails(data: JsonValue?): LibraryContactDetails {
    val obj = data as? JsonObject ?: return LibraryContactDetails()
    val phone = obj.scalarText("handPhone")?.trim()?.takeIf { it.isNotEmpty() }
    val email = obj.scalarText("email")?.trim()?.takeIf { it.isNotEmpty() }
    return LibraryContactDetails(handPhone = phone, email = email)
}

/** Keeps raw server keys for scalar credit limits; does not append guessed points/units. */
internal fun parseCreditSurplus(data: JsonValue?): CreditSurplus {
    val lines = ArrayList<Pair<String, String>>()
    when (data) {
        is JsonNumber, is JsonString -> data.scalarTextOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            lines.add("剩余" to LibraryHtml.toPlain(it, 160).orEmpty())
        }
        is JsonObject -> for ((key, value) in data.fields) {
            if (isSensitiveKey(key)) continue
            val scalar = value.scalarTextOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val safe = LibraryHtml.toPlain(scalar, 400) ?: continue
            if (safe.isNotEmpty()) lines.add(key to safe)
        }
        else -> Unit
    }
    return CreditSurplus(lines)
}

internal fun parseRenewalQuote(data: JsonValue?, resvId: Long): RenewalQuote {
    val obj = data as? JsonObject ?: throw LibraryFormatException("续时选项格式异常，请稍后重试")
    val minimum = obj.intOrNull("min")
    val maximum = obj.intOrNull("max")
    val interval = obj.intOrNull("timeInterval")
    if (minimum == null || maximum == null || interval == null || minimum <= 0 || maximum < minimum || interval <= 0) {
        throw LibraryFormatException("服务返回的续时规则不完整")
    }
    val options = ArrayList<Int>()
    var value = minimum
    while (value <= maximum && options.size < 128) {
        optionAdd(options, value)
        if (value > maximum - interval) break
        value += interval
    }
    if (options.isEmpty()) throw LibraryFormatException("服务没有可用的续时时长")
    return RenewalQuote(resvId, minimum, maximum, interval, options)
}

private fun optionAdd(target: MutableList<Int>, value: Int) { target.add(value) }

internal fun parseReservation(obj: JsonObject, zone: ZoneId = ZoneId.systemDefault()): LibraryReservation {
    val uuid = obj.nonBlankString("uuid")
        ?: obj.nonBlankString("resvUUID")
        ?: obj.nonBlankString("resvUuid")
        ?: ""
    val devices = obj.arrayOrNull("resvDevInfoList")?.items?.mapNotNull { it as? JsonObject }.orEmpty()
    val firstDevice = devices.firstOrNull()
    return LibraryReservation(
        uuid = uuid,
        resvId = obj.longOrNull("resvId"),
        resvStatus = obj.intOrNull("resvStatus"),
        title = firstPlainString(obj, listOf("title", "testName"), 160),
        roomName = firstPlainString(obj, listOf("roomName"), 160)
            ?: firstDevice?.let { firstPlainString(it, listOf("roomName"), 160) },
        devName = firstPlainString(obj, listOf("devName"), 160)
            ?: firstDevice?.let { firstPlainString(it, listOf("devName", "seatName"), 160) },
        trueName = firstPlainString(obj, listOf("trueName"), 100),
        startTime = firstFriendlyTime(obj, listOf("startTime"), zone),
        endTime = firstFriendlyTime(obj, listOf("endTime"), zone),
        gmtCreate = firstFriendlyTime(obj, listOf("gmtCreate"), zone),
        resvBeginTime = firstFriendlyTime(obj, listOf("resvBeginTime"), zone),
        resvEndTime = firstFriendlyTime(obj, listOf("resvEndTime"), zone),
        latestCheckInTime = firstFriendlyTime(obj, listOf("latestCheckInTime"), zone),
        checkInTime = firstFriendlyTime(obj, listOf("checkInTime"), zone),
        raw = obj.scalarFields(),
        logonName = obj.nonBlankString("logonName"),
        classKind = obj.intOrNull("classKind"),
        deviceClassKind = firstDevice?.intOrNull("classKind"),
    )
}

internal fun parseReservations(
    data: JsonValue?,
    count: Int? = null,
    zone: ZoneId = ZoneId.systemDefault(),
): ReservationPage {
    val array = data.asArrayList("list", "records", "rows", "items") ?: return ReservationPage(emptyList(), count)
    val seenUuids = HashSet<String>()
    val items = ArrayList<LibraryReservation>()
    for (item in array.items) {
        val obj = item as? JsonObject ?: continue
        val reservation = parseReservation(obj, zone)
        if (reservation.uuid.isNotBlank() && !seenUuids.add(reservation.uuid)) continue
        items.add(reservation)
    }
    return ReservationPage(items = items, total = count)
}
