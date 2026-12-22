package cn.dkarbon.enroute.library

import java.time.LocalDate
import java.time.LocalDateTime

/** Base class for user-presentable failures from the library data layer. */
open class LibraryException(
    message: String,
    val code: Int? = null,
    cause: Throwable? = null,
) : Exception(message, cause)

/** The portal answered with a non-zero business code. */
class LibraryApiException(code: Int, message: String) : LibraryException(message, code)

/** The portal explicitly reported code 300, or no usable local session exists. */
class LibrarySessionExpiredException(
    message: String = "登录已过期，请重新登录",
) : LibraryException(message, 300)

/** Connect/read failure or timeout before a usable HTTP response was received. */
class LibraryNetworkException(
    message: String,
    cause: Throwable? = null,
) : LibraryException(message, null, cause)

/** A non-2xx HTTP status. The response body (possibly an HTML error page) is never parsed. */
class LibraryHttpException(
    val statusCode: Int,
    message: String,
) : LibraryException(message)

/** The portal returned something that is not the expected JSON shape. */
class LibraryFormatException(message: String) : LibraryException(message)

/**
 * The only persisted library identity. There is intentionally no password field.
 * Treat [trueName] and [logonName] as host-WebView-provided values, not server re-verified data.
 */
data class LibrarySession(
    val token: String,
    val accNo: Long?,
    val trueName: String? = null,
    val logonName: String? = null,
    val expired: Boolean = false,
) {
    val isUsable: Boolean
        get() = token.isNotBlank() && !expired && accNo != null
}

/** Read-only local account view. It is derived from the captured session, not from a profile API. */
data class LibraryAccount(
    val accNo: Long?,
    val trueName: String?,
    val logonName: String?,
    val expired: Boolean = false,
)

/** A validated JPEG/PNG challenge. It is never decoded or logged by this layer. */
class CaptchaImage(bytes: ByteArray, val mime: String?) {
    val bytes: ByteArray = bytes.copyOf()

    override fun equals(other: Any?): Boolean =
        other is CaptchaImage && mime == other.mime && bytes.contentEquals(other.bytes)

    override fun hashCode(): Int = 31 * bytes.contentHashCode() + (mime?.hashCode() ?: 0)

    override fun toString(): String = "CaptchaImage(size=${bytes.size}, mime=$mime)"
}

/** Coarse, deliberately conservative UI gate. AVAILABLE is never inferred from an unknown status. */
enum class SeatAvailability(val label: String) {
    ON_SITE_ONLY("仅限现场查看"),
    UNAVAILABLE("当前不可用"),
    UNKNOWN("状态未知，需进一步确认"),
}

data class SeatArea(
    val id: Long,
    val name: String,
    val total: Int? = null,
    val remain: Int? = null,
    val spanDay: Boolean? = null,
    val property: Int? = null,
)

data class SeatBuilding(
    val id: Long,
    val name: String,
    val total: Int? = null,
    val remain: Int? = null,
    val areas: List<SeatArea> = emptyList(),
)

/**
 * An announcement. [contentPlain] is inert plain text decoded from the portal's four HTML tokens;
 * it is null when the response contains no recognised encoded body.
 */
data class SeatNotice(
    val uuid: String,
    val title: String,
    val contentPlain: String? = null,
    val gmtCreate: String? = null,
)

/** A generic, ordered scalar key/value record used for FAQs, public feedback and credit records. */
data class LibraryRecord(
    val title: String,
    val lines: List<Pair<String, String>> = emptyList(),
)

data class LibraryOverview(
    val title: String = "",
    val sysKind: Int? = null,
    val available: Int? = null,
    val used: Int? = null,
    val buildings: List<SeatBuilding> = emptyList(),
    val announcements: List<SeatNotice> = emptyList(),
    val faqs: List<LibraryRecord> = emptyList(),
    val publicFeedback: List<LibraryRecord> = emptyList(),
    val aboutText: String? = null,
    val homeText: String? = null,
)

/**
 * Rule fields are nullable because deployments differ. [raw] keeps every scalar returned in
 * `resvRule`; only [ruleId] is sent back during the verified tips request.
 */
data class SeatRule(
    val ruleId: Long? = null,
    val limit: Int? = null,
    val cancelMinutes: Int? = null,
    val earliestMinutes: Int? = null,
    val latestMinutes: Int? = null,
    val minResvMinutes: Int? = null,
    val maxResvMinutes: Int? = null,
    val raw: Map<String, String> = emptyMap(),
)

/** A compact reference from `resvInfo`; full records come from `fetchReservations`. */
data class OwnBookingRef(
    val uuid: String? = null,
    val resvId: Long? = null,
    val resvStatus: Int? = null,
    val title: String? = null,
    val startTime: String? = null,
    val endTime: String? = null,
)

/**
 * One seat exactly as far as the portal exposes it. No availability is guessed from coordinates.
 * [raw] and [rawOpenState] retain fields that can become meaningful on other deployments.
 */
data class LibrarySeat(
    val id: Long,
    val label: String,
    val devSn: String,
    val devName: String,
    val rawStatus: String,
    val onlyView: Boolean = false,
    val resvInfo: List<OwnBookingRef> = emptyList(),
    val rule: SeatRule? = null,
    val rawOpenState: String? = null,
    val rawRuleId: Long? = null,
    val raw: Map<String, String> = emptyMap(),
) {
    val ruleId: Long?
        get() = rule?.ruleId ?: rawRuleId

    val availability: SeatAvailability
        get() = LibraryRules.inferAvailability(onlyView, rawStatus, rawOpenState)
}

/** Alias matching the short `Seat(...)` name used in the UI brief. */
typealias Seat = LibrarySeat

data class AreaBoard(
    val areaId: Long,
    val date: LocalDate,
    val seats: List<LibrarySeat>,
    val count: Int? = null,
)

/** Result of `prepareAttempt`: only [Ready] permits fetching a captcha and submitting. */
sealed class AttemptTicket {
    data class Ready(
        val seat: LibrarySeat,
        val begin: LocalDateTime,
        val end: LocalDateTime,
        val tipsDataJson: String?,
        val message: String,
    ) : AttemptTicket()

    data class Refused(
        val code: Int?,
        val message: String,
        val sessionExpired: Boolean = false,
    ) : AttemptTicket()

    /** The read-only tips request did not yield a definite answer; safe to retry explicitly. */
    data class Uncertain(val message: String) : AttemptTicket()
}

/** One submission's outcome. Success never invents a reservation number. */
sealed class BookingOutcome {
    data class Success(
        val message: String,
        val dataJson: String? = null,
    ) : BookingOutcome()

    data object SessionExpired : BookingOutcome()

    data class Failed(
        val code: Int?,
        val message: String,
    ) : BookingOutcome()

    /** Timeout, broken connection, malformed response or other ambiguous submission result. */
    data class Unknown(
        val message: String,
        val detail: String? = null,
    ) : BookingOutcome()
}

/** Outcome of cancel / temporary-leave operations, where ambiguity must not trigger blind retries. */
sealed class LibraryActionResult {
    data class Success(val message: String, val dataJson: String? = null) : LibraryActionResult()
    data object SessionExpired : LibraryActionResult()
    data class Failed(val code: Int?, val message: String) : LibraryActionResult()
    data class Uncertain(val message: String, val detail: String? = null) : LibraryActionResult()
}

/**
 * One reservation row. Missing fields stay null and should be rendered as "暂缺" or "—" by UI.
 * [statusText] uses only the six bit values confirmed for this endpoint.
 */
data class LibraryReservation(
    val uuid: String,
    val resvId: Long? = null,
    val resvStatus: Int? = null,
    val title: String? = null,
    val roomName: String? = null,
    val devName: String? = null,
    val trueName: String? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val gmtCreate: String? = null,
    val resvBeginTime: String? = null,
    val resvEndTime: String? = null,
    val latestCheckInTime: String? = null,
    val checkInTime: String? = null,
    val raw: Map<String, String> = emptyMap(),
) {
    val statusText: String
        get() = LibraryRules.describeReservationStatus(resvStatus)

    val canRequestCancel: Boolean
        get() = uuid.isNotBlank()

    val appAccNo: Long?
        get() = raw["appAccNo"]?.trim()?.toLongOrNull()

    val endEarly: Boolean?
        get() = raw["endEarly"]?.trim()?.lowercase()?.toBooleanStrictOrNull()
}

data class ReservationPage(
    val items: List<LibraryReservation>,
    val total: Int? = null,
)

data class RecordPage(
    val items: List<LibraryRecord>,
    val total: Int? = null,
)

/** One body section from `sysInfo/help?sysType=16&sysKind=4` decoded for the native reader. */
data class LibraryHelpSection(
    val category: String? = null,
    val body: String,
)

/** Own feedback item. Field roles follow the portal feedback component, not guessed words. */
data class LibraryFeedbackItem(
    val uuid: String,
    val content: String,
    val reply: String? = null,
    val gmtCreate: String? = null,
    val unread: Boolean? = null,
)

data class FeedbackPage(
    val items: List<LibraryFeedbackItem>,
    val total: Int? = null,
)

/** Contact fields returned by `account/info`; only fields present in the response are shown. */
data class LibraryContactDetails(
    val handPhone: String? = null,
    val email: String? = null,
)

/** A server-provided scalar balance/limit. Keys remain visible instead of guessing a unit. */
data class CreditSurplus(
    val lines: List<Pair<String, String>>,
)

/** `reserve/time/expand/duration`; duration values are minutes as integer server options. */
data class RenewalQuote(
    val resvId: Long,
    val minimum: Int,
    val maximum: Int,
    val interval: Int,
    val options: List<Int>,
)
