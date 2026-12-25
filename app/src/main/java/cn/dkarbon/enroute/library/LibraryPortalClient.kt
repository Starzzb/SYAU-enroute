package cn.dkarbon.enroute.library

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.CookieHandler
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.HttpCookie
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

internal sealed class TipsCheck {
    data class Allowed(val message: String, val dataJson: String?) : TipsCheck()
    data class Refused(val code: Int?, val message: String, val sessionExpired: Boolean = false) : TipsCheck()
    data class Uncertain(val message: String) : TipsCheck()
}

/**
 * Network client for the library portal.
 *
 * [tokenProvider] supplies the captured session token; [onSessionExpired] is invoked when the
 * portal explicitly answers code 300. Neither this class nor any exception logs a token.
 *
 * [LibraryPortalClient.from] wires both callbacks to [LibrarySessionStore]. Use one instance for
 * a submit flow so the shared [CookieManager] keeps the captcha session cookie between
 * `fetchCaptcha()` and `submitBooking()`.
 */
class LibraryPortalClient(
    private val tokenProvider: () -> String? = { null },
    private val onSessionExpired: () -> Unit = {},
) {
    @Volatile
    private var configuredTitle: String = DEFAULT_BOOKING_TITLE

    init {
        installCookieManager()
    }

    /**
     * Reads the public home overview. Requests are issued concurrently; any failed component fails
     * the call instead of presenting made-up fallback counts or content.
     */
    suspend fun fetchHome(): LibraryOverview = coroutineScope {
        val configDeferred = async(Dispatchers.IO) { executeJson("GET", LibraryUrls.sysConfig()) }
        val statusDeferred = async(Dispatchers.IO) { executeJson("GET", LibraryUrls.seatStatus()) }
        val menuDeferred = async(Dispatchers.IO) { executeJson("GET", LibraryUrls.seatMenu()) }
        val newsDeferred = async(Dispatchers.IO) { executeJson("GET", LibraryUrls.news()) }
        val faqDeferred = async(Dispatchers.IO) { executeJson("GET", LibraryUrls.faqQuestions()) }
        val feedbackDeferred = async(Dispatchers.IO) { executeJson("GET", LibraryUrls.feedbackOpen()) }
        val homeTextDeferred = async(Dispatchers.IO) {
            executeJson("GET", LibraryUrls.sysInfo(sysType = 16, sysKind = 1, sysValue = 0L))
        }
        val aboutTextDeferred = async(Dispatchers.IO) {
            executeJson("GET", LibraryUrls.sysInfo(sysType = 16, sysKind = 8, sysValue = 0L, status = 2))
        }

        val config = parseConfig(configDeferred.await().data)
        if (config.title.isNotBlank()) configuredTitle = config.title
        val counts = parseStatusCounts(statusDeferred.await().data)
        LibraryOverview(
            title = config.title,
            sysKind = config.sysKind,
            available = counts.available,
            used = counts.used,
            buildings = parseSeatMenu(menuDeferred.await().data),
            announcements = parseNews(newsDeferred.await().data),
            faqs = parseGenericRecords(
                faqDeferred.await().data,
                titleKeys = listOf("title", "question", "name", "testName", "content"),
            ),
            publicFeedback = parseGenericRecords(
                feedbackDeferred.await().data,
                titleKeys = listOf("title", "name", "testName", "content"),
            ),
            aboutText = sysInfoPlainText(aboutTextDeferred.await()),
            homeText = sysInfoPlainText(homeTextDeferred.await()),
        )
    }

    /**
     * Reads the portal profile with the cookies already installed for the portal origin.
     * `auth/userInfo` itself needs no token header, only the portal session cookie; therefore this
     * can recover the token/accNo after a manual WebView login even when the SPA redirected to
     * the external landing page and its storage is unreachable from the app.
     */
    suspend fun fetchUserInfoSession(): LibrarySession? = withContext(Dispatchers.IO) {
        val envelope = try {
            rawEnvelope("GET", LibraryUrls.endpoint("auth/userInfo"), body = null, auth = false)
        } catch (_: LibraryException) {
            return@withContext null
        }
        if (envelope.code != 0) return@withContext null
        LibrarySessionCapture.sessionFromData(envelope.data)
    }

    /** Reads one seat area for one local calendar date. Requires a usable token. */
    suspend fun fetchArea(areaId: Long, date: LocalDate): AreaBoard {
        if (areaId <= 0L) throw IllegalArgumentException("区域编号无效")
        val envelope = executeJson("GET", LibraryUrls.area(areaId, date), auth = true)
        return parseAreaBoard(envelope.data, areaId, date, envelope.count)
    }

    /**
     * Loads the portal's own artwork for an area. The metadata request is authenticated; an
     * absent record or a 404 is represented as null so the map can fall back to a neutral grid.
     * Only the fixed portal origin and a bounded image response are accepted.
     */
    suspend fun fetchSeatBackground(areaId: Long): ByteArray? {
        if (areaId <= 0L) throw IllegalArgumentException("区域编号无效")
        val envelope = executeJson("GET", LibraryUrls.seatBackgroundInfo(areaId), auth = true)
        val obj = envelope.data as? JsonObject ?: return null
        val content = obj.scalarText("content")?.trim().orEmpty()
        if (content.isEmpty()) return null
        val imageUrl = LibraryUrls.resolveSeatBackgroundUrl(content)
            ?: throw LibraryFormatException("平面图地址格式暂缺，已保留座位坐标列表")
        val token = tokenProvider()?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw LibrarySessionExpiredException("请先登录后再操作")
        val response = requestWithRedirects(
            method = "GET",
            url = imageUrl,
            body = null,
            contentType = null,
            token = token,
            accept = "image/*",
            maxBytes = SEAT_BACKGROUND_MAX_BYTES,
            tooLargeMessage = "平面图文件过大，已停止读取",
        )
        if (response.status == 404 || response.status == 204) return null
        if (response.status !in 200..299) throw httpFailure(response.status)
        if (response.bytes.isEmpty()) return null
        if (detectImageMime(response.bytes) == null) {
            throw LibraryFormatException("平面图不是可读取的图片，已保留座位坐标列表")
        }
        return response.bytes
    }

    /** Checks reservation tips for one seat. Only an explicit code 0 yields [TipsCheck.Allowed]. */
    internal suspend fun checkTips(seat: LibrarySeat, begin: LocalDateTime): TipsCheck {
        val ruleId = seat.ruleId ?: return TipsCheck.Refused(null, "该座位缺少预约规则，暂不能预约")
        val envelope = try {
            rawEnvelope("GET", LibraryUrls.tips(seat.id, ruleId, begin), body = null, auth = true)
        } catch (e: LibrarySessionExpiredException) {
            return TipsCheck.Refused(300, e.message ?: "登录已过期，请重新登录", sessionExpired = true)
        } catch (e: LibraryException) {
            return TipsCheck.Uncertain(e.message ?: "预约条件校验失败，请稍后重试")
        }
        return when (envelope.code) {
            0 -> TipsCheck.Allowed(
                message = messageOrDefault(envelope, "预约条件校验通过"),
                dataJson = envelope.data?.let(LibraryJson::stringify),
            )
            300 -> {
                onSessionExpired()
                TipsCheck.Refused(300, messageOrDefault(envelope, "登录已过期，请重新登录"), sessionExpired = true)
            }
            else -> TipsCheck.Refused(
                envelope.code,
                messageOrDefault(envelope, "该座位当前不可预约（错误码 ${envelope.code}）"),
            )
        }
    }

    /**
     * Fetches one fresh captcha image. Only JPEG/PNG magic bytes up to 1 MiB are accepted.
     * No OCR is attempted. The shared global CookieManager keeps any session cookie for submit.
     */
    suspend fun fetchCaptcha(): CaptchaImage = withContext(Dispatchers.IO) {
        val token = tokenProvider()?.trim()?.takeIf { it.isNotEmpty() }
        val response = requestWithRedirects(
            method = "GET",
            url = LibraryUrls.captcha(),
            body = null,
            contentType = null,
            token = token,
            accept = "image/png,image/jpeg,image/*;q=0.8",
            maxBytes = CAPTCHA_MAX_BYTES,
            tooLargeMessage = "验证码图片过大，已停止接收",
        )
        if (response.status !in 200..299) throw httpFailure(response.status)
        val mime = detectImageMime(response.bytes)
        if (mime == null) {
            val envelope = try {
                parseEnvelope(String(response.bytes, Charsets.UTF_8))
            } catch (_: LibraryException) {
                null
            }
            if (envelope != null && envelope.code == 300) {
                onSessionExpired()
                throw LibrarySessionExpiredException(messageOrDefault(envelope, "登录已过期，请重新登录"))
            }
            if (envelope != null && envelope.code != 0) {
                throw LibraryApiException(envelope.code, messageOrDefault(envelope, "验证码获取失败，请稍后重试"))
            }
            throw LibraryFormatException("验证码格式异常，请稍后重试")
        }
        CaptchaImage(response.bytes, mime)
    }

    /**
     * Submits exactly the eleven confirmed JSON fields. The caller must first complete
     * `prepareAttempt` and `fetchCaptcha`, then pass the user-entered captcha here.
     *
     * Code 0 -> Success (message/data preserved), code 300 -> SessionExpired, any other business
     * code -> Failed. Timeout/broken connection/invalid response -> Unknown; never retry blindly.
     */
    suspend fun submitBooking(
        seat: LibrarySeat,
        begin: LocalDateTime,
        end: LocalDateTime,
        captcha: String,
        memo: String = "",
        appAccNo: Long,
    ): BookingOutcome {
        val normalizedCaptcha = LibraryRules.normalizeCaptcha(captcha)
        if (!LibraryRules.isValidCaptcha(normalizedCaptcha)) {
            return BookingOutcome.Failed(null, "请输入4位字母或数字验证码")
        }
        if (appAccNo <= 0L) {
            return BookingOutcome.Failed(null, "登录信息不完整，请重新登录")
        }
        if (!begin.truncatedTo(ChronoUnit.MINUTES).isBefore(end.truncatedTo(ChronoUnit.MINUTES))) {
            return BookingOutcome.Failed(null, "预约结束时间必须晚于开始时间")
        }
        val payload = LibraryPayloads.submitPayload(
            appAccNo = appAccNo,
            resvBeginTime = formatReservationTime(begin),
            resvEndTime = formatReservationTime(end),
            title = configuredTitle,
            captcha = normalizedCaptcha,
            devId = seat.id,
            memo = memo,
        )
        val envelope = try {
            rawEnvelope("POST", LibraryUrls.submit(), payload, auth = true)
        } catch (_: LibrarySessionExpiredException) {
            return BookingOutcome.SessionExpired
        } catch (e: LibraryException) {
            return BookingOutcome.Unknown(
                message = "预约请求结果未知，请刷新“我的预约”确认，勿重复提交",
                detail = e.message,
            )
        }
        return when (envelope.code) {
            0 -> BookingOutcome.Success(
                message = messageOrDefault(envelope, "预约请求已提交，请刷新“我的预约”确认结果"),
                dataJson = envelope.data?.let(LibraryJson::stringify),
            )
            300 -> {
                onSessionExpired()
                BookingOutcome.SessionExpired
            }
            else -> BookingOutcome.Failed(
                envelope.code,
                messageOrDefault(envelope, "预约未成功（错误码 ${envelope.code}）"),
            )
        }
    }

    /**
     * Lists own reservations. Dates are optional here; pass the range required by your deployment.
     * `pageSize` maps to the endpoint's `pageNum`; no unlisted query fields are added.
     */
    suspend fun fetchReservations(
        page: Int = 1,
        pageSize: Int = 20,
        beginDate: LocalDate? = null,
        endDate: LocalDate? = null,
        needStatus: Int = 6,
    ): ReservationPage {
        require(page >= 1) { "页码需从1开始" }
        require(pageSize >= 1) { "每页数量必须大于0" }
        val envelope = executeJson(
            "GET",
            LibraryUrls.reservations(page, pageSize, beginDate, endDate, needStatus),
            auth = true,
        )
        return parseReservations(envelope.data, envelope.count)
    }

    /** Portal policy (`sysConfig` returns the full map to an authenticated session). */
    suspend fun fetchRuntimePolicy(): LibraryRuntimePolicy {
        val envelope = executeJson("GET", LibraryUrls.sysConfigAuth(), auth = true)
        val map = LinkedHashMap<String, String>()
        val data = envelope.data
        if (data is cn.dkarbon.enroute.library.JsonArray) {
            for (item in data.items) {
                val obj = item as? cn.dkarbon.enroute.library.JsonObject ?: continue
                val key = obj.nonBlankString("sysKey") ?: continue
                map[key] = obj.scalarText("sysValue")?.trim().orEmpty()
            }
        } else if (data is cn.dkarbon.enroute.library.JsonObject) {
            map.putAll(data.scalarFields())
        }
        return LibraryRuntimePolicy.fromConfigMap(map)
    }

    /** Pending sign-off list (`reserve/endList`); rows that offer "签离" live here on the site. */
    suspend fun fetchPendingSignOff(): List<LibraryReservation> {
        val envelope = executeJson("GET", LibraryUrls.resvEndList(), auth = true)
        return parseReservations(envelope.data, envelope.count).items
    }

    /** Lists own credit records as ordered scalar key/value lines. */
    suspend fun fetchCredits(page: Int = 1, pageSize: Int = 20): RecordPage {
        require(page >= 1) { "页码需从1开始" }
        require(pageSize >= 1) { "每页数量必须大于0" }
        val envelope = executeJson("GET", LibraryUrls.credits(page, pageSize), auth = true)
        return RecordPage(parseCredits(envelope.data), envelope.count)
    }

    /**
     * Cancels one reservation with the SPA-verified JSON body `{"uuid":...}`. No other field is
     * sent. Ambiguous transport results return [LibraryActionResult.Uncertain].
     */
    suspend fun cancelReservation(uuid: String): LibraryActionResult {
        if (uuid.isBlank()) return LibraryActionResult.Failed(null, "缺少预约记录编号，无法取消")
        return postAction(
            url = LibraryUrls.cancel(),
            body = LibraryPayloads.uuidPayload(uuid),
            defaultSuccess = "取消请求已受理，请刷新“我的预约”确认结果",
            unknownMessage = "取消结果未知，请刷新“我的预约”确认，勿重复操作",
        )
    }

    /** Requests temporary leave using JSON body `{"resvId":<id>}`. */
    suspend fun tempLeave(resvId: Long): LibraryActionResult {
        if (resvId <= 0L) return LibraryActionResult.Failed(null, "缺少预约记录编号，无法暂离")
        return postAction(
            url = LibraryUrls.tempLeave(),
            body = LibraryPayloads.tempLeavePayload(resvId),
            defaultSuccess = "暂离请求已受理，请刷新“我的预约”确认结果",
            unknownMessage = "暂离结果未知，请刷新“我的预约”确认，勿重复操作",
        )
    }

    suspend fun earlyEnd(uuid: String): LibraryActionResult {
        if (uuid.isBlank()) return LibraryActionResult.Failed(null, "缺少预约记录编号，无法提前结束")
        return postAction(LibraryUrls.earlyEnd(), LibraryPayloads.uuidPayload(uuid),
            "提前结束请求已受理，请刷新“我的预约”确认结果", "提前结束结果未知，请刷新“我的预约”确认，勿重复操作")
    }

    suspend fun endReserve(resvId: Long): LibraryActionResult {
        if (resvId <= 0L) return LibraryActionResult.Failed(null, "缺少预约记录编号，无法签离")
        return postAction(LibraryUrls.endReserve(), LibraryPayloads.tempLeavePayload(resvId),
            "签离请求已受理，请刷新“我的预约”确认结果", "签离结果未知，请刷新“我的预约”确认，勿重复操作")
    }

    suspend fun renewalQuote(resvId: Long): RenewalQuote {
        if (resvId <= 0L) throw LibraryFormatException("缺少预约记录编号，无法读取续时选项")
        return parseRenewalQuote(executeJson("GET", LibraryUrls.expandDuration(resvId), auth = true).data, resvId)
    }

    suspend fun renewReservation(resvId: Long, duration: Int): LibraryActionResult {
        if (resvId <= 0L || duration <= 0) return LibraryActionResult.Failed(null, "续时选项无效")
        return postAction(LibraryUrls.expand(), LibraryPayloads.expandPayload(resvId, duration),
            "续时请求已受理，请刷新“我的预约”确认结果", "续时结果未知，请刷新“我的预约”确认，勿重复操作")
    }

    suspend fun fetchSignRecords(resvId: Long, page: Int = 1, pageSize: Int = 20): RecordPage {
        require(resvId > 0L && page >= 1 && pageSize >= 1) { "签离记录参数无效" }
        val envelope = executeJson("GET", LibraryUrls.signRecords(resvId, page, pageSize), auth = true)
        return RecordPage(parseGenericRecords(envelope.data, listOf("createTime", "signTime", "title", "name")), envelope.count)
    }

    suspend fun fetchHelp(): List<LibraryHelpSection> =
        parseHelp(executeJson("GET", LibraryUrls.help(), auth = true).data)

    suspend fun fetchOwnFeedback(page: Int = 1, pageSize: Int = 20): FeedbackPage {
        require(page >= 1 && pageSize >= 1) { "反馈分页参数无效" }
        val envelope = executeJson("GET", LibraryUrls.feedbackOwn(page, pageSize), auth = true)
        return parseOwnFeedback(envelope.data, envelope.count)
    }

    suspend fun submitFeedback(content: String): LibraryActionResult {
        if (content.isBlank()) return LibraryActionResult.Failed(null, "请先填写反馈内容")
        return postAction(LibraryUrls.feedbackSave(), LibraryPayloads.feedbackPayload(content),
            "反馈已提交，可刷新“我的反馈”查看", "反馈结果未知，请刷新“我的反馈”确认，勿盲目重复提交")
    }

    suspend fun markFeedbackRead(uuid: String): LibraryActionResult {
        if (uuid.isBlank()) return LibraryActionResult.Failed(null, "缺少反馈编号")
        return postAction(LibraryUrls.feedbackRead(), LibraryPayloads.uuidPayload(uuid),
            "已标记为已读", "标记结果未知，请刷新反馈列表确认")
    }

    suspend fun fetchContactDetails(): LibraryContactDetails =
        parseContactDetails(executeJson("GET", LibraryUrls.accountInfo(), auth = true).data)

    suspend fun fetchCreditSurplus(): CreditSurplus =
        parseCreditSurplus(executeJson("GET", LibraryUrls.creditSurplus(), auth = true).data)

    suspend fun updateContact(field: String, value: String): LibraryActionResult {
        if (field != "handPhone" && field != "email") return LibraryActionResult.Failed(null, "不支持修改该资料项")
        if (value.isBlank()) return LibraryActionResult.Failed(null, "资料内容不能为空")
        return postAction(LibraryUrls.accountUpdate(), LibraryPayloads.contactPayload(field, value.trim()),
            "资料修改请求已受理，请刷新“个人信息”确认", "资料修改结果未知，请刷新“个人信息”确认，勿盲目重复提交")
    }

    private suspend fun postAction(
        url: String,
        body: String?,
        defaultSuccess: String,
        unknownMessage: String,
    ): LibraryActionResult {
        val envelope = try {
            rawEnvelope("POST", url, body, auth = true)
        } catch (_: LibrarySessionExpiredException) {
            return LibraryActionResult.SessionExpired
        } catch (e: LibraryException) {
            return LibraryActionResult.Uncertain(unknownMessage, e.message)
        }
        return when (envelope.code) {
            0 -> LibraryActionResult.Success(
                messageOrDefault(envelope, defaultSuccess),
                envelope.data?.let(LibraryJson::stringify),
            )
            300 -> {
                onSessionExpired()
                LibraryActionResult.SessionExpired
            }
            else -> LibraryActionResult.Failed(
                envelope.code,
                messageOrDefault(envelope, "操作未成功（错误码 ${envelope.code}）"),
            )
        }
    }

    private suspend fun executeJson(
        method: String,
        url: String,
        auth: Boolean = false,
    ): PortalEnvelope {
        val envelope = rawEnvelope(method, url, body = null, auth = auth)
        if (envelope.code == 300) {
            onSessionExpired()
            throw LibrarySessionExpiredException(messageOrDefault(envelope, "登录已过期，请重新登录"))
        }
        if (envelope.code != 0) {
            throw LibraryApiException(
                envelope.code,
                messageOrDefault(envelope, "请求未成功（错误码 ${envelope.code}）"),
            )
        }
        return envelope
    }

    private suspend fun rawEnvelope(
        method: String,
        url: String,
        body: String?,
        auth: Boolean,
    ): PortalEnvelope = withContext(Dispatchers.IO) {
        val suppliedToken = tokenProvider()?.trim()?.takeIf { it.isNotEmpty() }
        if (auth && suppliedToken == null) throw LibrarySessionExpiredException("请先登录后再操作")
        val token = if (auth) suppliedToken else null
        val response = requestWithRedirects(
            method = method,
            url = url,
            body = body?.toByteArray(Charsets.UTF_8),
            contentType = if (body != null) JSON_CONTENT_TYPE else null,
            token = token,
            accept = JSON_ACCEPT,
            maxBytes = JSON_MAX_BYTES,
            tooLargeMessage = "服务返回内容过大，已停止接收",
        )
        if (response.status !in 200..299) throw httpFailure(response.status)
        parseEnvelope(String(response.bytes, Charsets.UTF_8))
    }

    private fun sysInfoPlainText(envelope: PortalEnvelope): String? {
        val raw = when (val data = envelope.data) {
            is JsonString -> data.value
            is JsonObject -> data.scalarText("content") ?: data.scalarText("sysValue") ?: data.scalarText("text")
            is JsonArray -> {
                val first = data.items.firstOrNull() as? JsonObject
                first?.scalarText("content") ?: first?.scalarText("sysValue") ?: first?.scalarText("text")
            }
            else -> null
        }
        return portalRichText(raw, DEFAULT_MAX_TEXT_CHARS)
    }

    private fun messageOrDefault(envelope: PortalEnvelope, default: String): String =
        envelope.message.trim().ifBlank { default }

    private fun httpFailure(status: Int): LibraryHttpException {
        val message = when {
            status >= 500 -> "服务暂时不可用，请稍后重试（HTTP $status）"
            status == 404 -> "该服务暂不可用，请稍后重试（HTTP 404）"
            status == 403 -> "当前请求未被允许，请稍后重试（HTTP 403）"
            else -> "请求失败，请稍后重试（HTTP $status）"
        }
        return LibraryHttpException(status, message)
    }

    private fun requestWithRedirects(
        method: String,
        url: String,
        body: ByteArray?,
        contentType: String?,
        token: String?,
        accept: String,
        maxBytes: Int,
        tooLargeMessage: String,
    ): RawHttpResponse {
        var currentMethod = method
        var currentUrl = try {
            URL(url)
        } catch (_: Exception) {
            throw LibraryFormatException("请求地址无效，已停止请求")
        }
        var currentBody = body
        var currentContentType = contentType
        var redirects = 0

        while (true) {
            validatePortalUrl(currentUrl)
            val connection = try {
                currentUrl.openConnection() as HttpURLConnection
            } catch (_: IOException) {
                throw LibraryNetworkException("网络连接失败，请检查网络后重试")
            }
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.useCaches = false
                connection.requestMethod = currentMethod
                connection.setRequestProperty("Accept", accept)
                connection.setRequestProperty("lan", "1")
                if (!token.isNullOrBlank()) connection.setRequestProperty("token", token)
                if (currentContentType != null) {
                    connection.setRequestProperty("Content-Type", currentContentType)
                }
                if (currentBody != null) {
                    connection.doOutput = true
                    connection.setFixedLengthStreamingMode(currentBody.size)
                    connection.outputStream.use { it.write(currentBody) }
                }

                val status = connection.responseCode
                if (status in REDIRECT_STATUSES) {
                    if (redirects >= MAX_REDIRECTS) {
                        throw LibraryHttpException(status, "服务跳转次数过多，已停止请求")
                    }
                    val location = connection.getHeaderField("Location")
                        ?: throw LibraryFormatException("服务跳转缺少目标地址")
                    val nextUrl = try {
                        URL(currentUrl, location)
                    } catch (_: Exception) {
                        throw LibraryFormatException("服务跳转地址无效，已停止请求")
                    }
                    validatePortalUrl(nextUrl)
                    redirects++
                    if (status == 303 || ((status == 301 || status == 302) && currentMethod != "GET")) {
                        currentMethod = "GET"
                        currentBody = null
                        currentContentType = null
                    }
                    currentUrl = nextUrl
                    continue
                }

                if (status !in 200..299) {
                    return RawHttpResponse(status, ByteArray(0), connection.contentType, currentUrl.toString())
                }
                val bytes = connection.inputStream.use { input ->
                    readLimited(input, maxBytes, tooLargeMessage)
                }
                return RawHttpResponse(status, bytes, connection.contentType, currentUrl.toString())
            } catch (e: LibraryException) {
                throw e
            } catch (_: SocketTimeoutException) {
                throw LibraryNetworkException("网络请求超时，请稍后重试")
            } catch (_: IOException) {
                throw LibraryNetworkException("网络连接失败，请检查网络后重试")
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun readLimited(input: InputStream, limit: Int, tooLargeMessage: String): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > limit) throw LibraryFormatException(tooLargeMessage)
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private data class RawHttpResponse(
        val status: Int,
        val bytes: ByteArray,
        val contentType: String?,
        val finalUrl: String,
    )

    companion object {
        private const val JSON_ACCEPT = "application/json, text/plain, */*"
        private const val JSON_CONTENT_TYPE = "application/json; charset=UTF-8"
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 15_000
        private const val MAX_REDIRECTS = 3
        internal const val JSON_MAX_BYTES = 4 * 1024 * 1024
        private const val SEAT_BACKGROUND_MAX_BYTES = 8 * 1024 * 1024
        internal const val CAPTCHA_MAX_BYTES = 1024 * 1024
        private val REDIRECT_STATUSES = setOf(301, 302, 303, 307, 308)
        private val cookieLock = Any()

        /**
         * Replaces ALL cookies the API client holds for the portal origin. Only the fixed school
         * portal host is touched; CAS-host cookies never enter this shared manager. An empty map
         * clears stale portal cookies (e.g. before a fresh CAS round-trip).
         */
        internal fun replacePortalCookies(cookies: Map<String, String>) {
            val manager = installCookieManager()
            val origin = URI("$PORTAL_ORIGIN_FOR_COOKIES/ic-web/")
            val store = manager.cookieStore
            runCatching { store.get(origin) }.getOrNull().orEmpty().forEach { old ->
                runCatching { store.remove(origin, old) }
            }
            val header = LibrarySessionCapture.cookieHeader(cookies) ?: return
            for ((name, value) in LibrarySessionCapture.parseCookieHeader(header)) {
                runCatching {
                    val cookie = HttpCookie(name, value)
                    cookie.path = "/"
                    cookie.version = 0
                    store.add(origin, cookie)
                }
            }
        }

        /** Clears only portal-origin cookies from the shared API cookie manager. */
        internal fun clearPortalCookies() = replacePortalCookies(emptyMap())

        /**
         * Reads current `58.154.100.28` cookies as `name=value; ...` for explicit per-task opt-in upload
         * to the timed scheduler (CAS host cookies like CASTGC/JSESSIONID for pass.syau.edu.cn are never included).
         */
        fun portalCookieHeader(): String = runCatching {
            val manager = installCookieManager()
            val origin = URI("$PORTAL_ORIGIN_FOR_COOKIES/ic-web/")
            val pairs = manager.cookieStore.get(origin).orEmpty()
                .filter { it.name.equals("ic-cookie", ignoreCase = true) || it.domain.orEmpty().let { d -> !d.contains("pass.syau") } }
                .mapNotNull { c ->
                    val n = c.name?.trim().orEmpty()
                    val v = c.value?.trim().orEmpty()
                    if (n.isNotBlank() && v.isNotBlank() && n.none(Char::isISOControl) && v.none(Char::isISOControl)) "$n=$v" else null
                }
                .distinct()
            pairs.joinToString("; ").take(4_096)
        }.getOrDefault("")

        /**
         * Removes every cookie whose domain is not the school portal (in particular CAS
         * `pass.syau.edu.cn` SSO cookies that HttpURLConnection mirrors into the global
         * CookieHandler automatically). Portal-origin cookies are preserved for API reads.
         */
        internal fun clearNonPortalCookies() {
            val manager = installCookieManager()
            val store = manager.cookieStore
            val uris = runCatching { store.getURIs() }.getOrNull()?.toList().orEmpty()
            for (uri in uris) {
                val uriHost = uri.host?.lowercase()
                val cookies = runCatching { store.get(uri) }.getOrNull()?.toList().orEmpty()
                for (cookie in cookies) {
                    val domain = cookie.domain?.lowercase()?.removePrefix(".")
                    if (uriHost != LibrarySessionCapture.PORTAL_HOST &&
                        domain != LibrarySessionCapture.PORTAL_HOST
                    ) {
                        runCatching { store.remove(uri, cookie) }
                    }
                }
            }
        }

        /**
         * Imports a `name=value; ...` header obtained from WebView's CookieManager. The caller
         * must pass a header read for the portal origin; malformed pairs/attributes are dropped
         * and no other host is ever populated. Returns the number of accepted cookies.
         */
        fun importPortalCookieHeader(header: String?): Int {
            val parsed = LibrarySessionCapture.parseCookieHeader(header)
            if (parsed.isEmpty()) return 0
            replacePortalCookies(parsed)
            return parsed.size
        }

        private const val PORTAL_ORIGIN_FOR_COOKIES = "http://" + LibrarySessionCapture.PORTAL_HOST

        /** Wires the client directly to the encrypted local session store. */
        fun from(store: LibrarySessionStore): LibraryPortalClient = LibraryPortalClient(
            tokenProvider = { store.load()?.takeIf { it.isUsable }?.token },
            onSessionExpired = { store.markExpired() },
        )

        /**
         * Ensures HttpURLConnection has a real CookieManager, preserving an existing one so cookies
         * are shared with the rest of the process. Without this, captcha cookies can be lost.
         */
        fun installCookieManager(): CookieManager = synchronized(cookieLock) {
            val current = CookieHandler.getDefault()
            if (current is CookieManager) {
                current
            } else {
                val created = CookieManager(null, CookiePolicy.ACCEPT_ALL)
                CookieHandler.setDefault(created)
                created
            }
        }

        /** Strict host/scheme/port/path check applied to the first URL and every redirect. */
        internal fun validatePortalUrl(url: URL) {
            val path = url.path ?: ""
            if (!url.protocol.equals(LibraryUrls.SCHEME, ignoreCase = true) ||
                !url.host.equals(LibraryUrls.HOST, ignoreCase = true) ||
                (url.port != -1 && url.port != 80) ||
                !url.userInfo.isNullOrEmpty() ||
                !path.startsWith("/ic-web/") ||
                path.split('/').any { it == ".." }
            ) {
                throw LibraryFormatException("请求地址不在允许的图书馆门户范围内，已停止请求")
            }
        }

        /** Returns image/jpeg or image/png only when the response starts with the real magic. */
        internal fun detectImageMime(bytes: ByteArray): String? {
            if (bytes.size >= 8 &&
                bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() &&
                bytes[4] == 0x0D.toByte() && bytes[5] == 0x0A.toByte() &&
                bytes[6] == 0x1A.toByte() && bytes[7] == 0x0A.toByte()
            ) {
                return "image/png"
            }
            if (bytes.size >= 3 &&
                bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()
            ) {
                return "image/jpeg"
            }
            return null
        }
    }
}
