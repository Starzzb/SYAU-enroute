package cn.dkarbon.enroute.library

import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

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
    val timeIntervalMinutes: Int? = null,
    val freezingMinutes: Int = 0,
    val deadlineTime: Long? = null,
    val raw: Map<String, String> = emptyMap(),
)

/** One `[openStartTime, openEndTime)` range from `openTimes` on a seat returned by `reserve`. */
data class LibraryOpenRange(
    val openStartTime: String,
    val openEndTime: String,
    val openLimit: Int? = null,
) {
    val startMinute: Int? get() = LibrarySeatRules.hhmmToMinutes(openStartTime)
    val endMinute: Int? get() = LibrarySeatRules.hhmmToMinutes(openEndTime)
}

/**
 * Deployment switches read from `config.js` and `GET sysConfig` (website `state.config`).
 * Defaults match the public Shenyang Agricultural University `config.js` checked on 2026-12-23.
 */
data class LibraryRuntimePolicy(
    val isCloseTempleave: Boolean = false,
    val isCloseEndEarly: Boolean = false,
    val isSeatHideTempleave: Boolean = false,
    val isZju: Boolean = false,
    val showNextSeat: Boolean = false,
    val seatModuleEnabled: Boolean = true,
    /** Bit `16384` is labelled "举报" in `statusOption` only when `reportKeepTimeMinutes > 0`. */
    val reportEnabled: Boolean = false,
) {
    companion object {
        fun fromConfigMap(map: Map<String, String>): LibraryRuntimePolicy {
            val sysKind = map["syskind"]?.trim()?.toIntOrNull()
            return LibraryRuntimePolicy(
                isCloseTempleave = flag(map["isCloseTempleave"]),
                isCloseEndEarly = flag(map["isCloseEndEarly"]),
                isSeatHideTempleave = flag(map["isSeatHideTempleave"]),
                isZju = map["zju"]?.trim() == "1",
                showNextSeat = flag(map["showNextSeat"]),
                seatModuleEnabled = sysKind == null || (sysKind and 8) != 0,
                reportEnabled = (map["reportKeepTimeMinutes"]?.trim()?.toIntOrNull() ?: 0) > 0,
            )
        }

        private fun flag(value: String?): Boolean {
            val v = value?.trim()?.lowercase(java.util.Locale.ROOT)
            return v == "true" || v == "1"
        }
    }
}

/** A compact reference from `resvInfo`; full records come from `fetchReservations`. */
data class OwnBookingRef(
    val uuid: String? = null,
    val resvId: Long? = null,
    val resvStatus: Int? = null,
    val title: String? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val startMillis: Long? = null,
    val endMillis: Long? = null,
    /** 源站 `resvInfo` 原样返回的真实姓名 `trueName`（仅内存展示，不落盘、不写日志） */
    val personName: String? = null,
    /** 源站 `resvInfo` 原样返回的学号/登录名 `logonName`（仅内存展示，不落盘、不写日志） */
    val loginNo: String? = null,
)

/** The label-orientation code is the optional third segment of `coordinate`. */
enum class SeatLabelDirection(val code: String) {
    UP("1"),
    DOWN("2"),
    LEFT("4"),
    RIGHT("8"),
    CENTER("16"),
    ;

    companion object {
        fun fromCode(raw: String?): SeatLabelDirection? =
            entries.firstOrNull { it.code == raw?.trim() }
    }
}

/**
 * A point from `reserve`'s top-level `coordinate` string (`x%,y%[,direction]`).
 *
 * The percentages are relative to the floor-plan content box and, as in the web frontend, describe
 * the seat element's top-left corner. Out-of-range, non-finite or otherwise malformed values are not
 * repaired: [isValid] is false and [LibrarySeat.coordinate] remains null while the raw string is kept.
 */
data class SeatCoordinate(
    val xPercent: Double,
    val yPercent: Double,
    val labelDirection: SeatLabelDirection? = null,
    val rawDirection: String? = null,
) {
    val isValid: Boolean
        get() = xPercent.isFinite() && yPercent.isFinite() &&
            xPercent in 0.0..100.0 && yPercent in 0.0..100.0
}

/**
 * Display-only interpretation of the web frontend's `className`.
 *
 * `green` and `yellowGreen` are hints only (the original page still sends the request on click);
 * `yellow` means the selected interval is covered by an existing reservation; `gray` is a closed
 * or out-of-window state; `noopenlook` is the original frontend's on-site-only class.
 */
enum class SeatMapTone {
    OPEN_HINT,
    PARTIAL_HINT,
    OCCUPIED_HINT,
    UNAVAILABLE,
    ON_SITE_ONLY,
    UNKNOWN,
}

/** A pixel point in the Compose canvas / pointer-input coordinate space. */
data class SeatMapPoint(val x: Float, val y: Float)

/** An axis-aligned rectangle in Compose pixel coordinates. */
data class SeatMapRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    val isValid: Boolean
        get() = left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite() &&
            right > left && bottom > top

    fun contains(x: Float, y: Float): Boolean = isValid && x in left..right && y in top..bottom

    fun intersects(other: SeatMapRect): Boolean =
        isValid && other.isValid &&
            left <= other.right && right >= other.left && top <= other.bottom && bottom >= other.top
}

/** The aspect-ratio-fitted floor-plan content box inside a larger canvas. */
data class SeatMapFrame(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height

    val isValid: Boolean
        get() = left.isFinite() && top.isFinite() && width.isFinite() && height.isFinite() &&
            width > 0f && height > 0f

    fun asRect(): SeatMapRect = SeatMapRect(left, top, right, bottom)
}

/** The original web floor plan's reference width used by its point/name-size formula. */
const val SEAT_MAP_REFERENCE_WIDTH: Float = 1082f

/** Layout-only aspect ratio for loading / unavailable background states, never a room claim. */
const val DEFAULT_SEAT_MAP_ASPECT_RATIO: Float = 4f / 3f

/**
 * Fits the floor-plan content into the available canvas without stretching it. Extra space is
 * letterboxed. A missing/invalid ratio falls back to a neutral 4:3 schematic box.
 */
fun fitSeatMapFrame(
    containerWidth: Float,
    containerHeight: Float,
    aspectRatio: Float? = null,
): SeatMapFrame {
    if (!containerWidth.isFinite() || !containerHeight.isFinite() ||
        containerWidth <= 0f || containerHeight <= 0f
    ) {
        return SeatMapFrame(0f, 0f, 0f, 0f)
    }
    val ratio = aspectRatio?.takeIf { it.isFinite() && it > 0f } ?: DEFAULT_SEAT_MAP_ASPECT_RATIO
    val width: Float
    val height: Float
    if (containerWidth / containerHeight > ratio) {
        height = containerHeight
        width = height * ratio
    } else {
        width = containerWidth
        height = width / ratio
    }
    if (!width.isFinite() || !height.isFinite() || width <= 0f || height <= 0f) {
        return SeatMapFrame(0f, 0f, 0f, 0f)
    }
    return SeatMapFrame(
        left = (containerWidth - width) / 2f,
        top = (containerHeight - height) / 2f,
        width = width,
        height = height,
    )
}

/** Converts the stored percentages to the fitted canvas origin (the original top-left semantics). */
fun SeatCoordinate.topLeftIn(frame: SeatMapFrame): SeatMapPoint? {
    if (!isValid || !frame.isValid) return null
    val x = frame.left + (xPercent / 100.0 * frame.width).toFloat()
    val y = frame.top + (yPercent / 100.0 * frame.height).toFloat()
    if (!x.isFinite() || !y.isFinite()) return null
    return SeatMapPoint(x, y)
}

/** Centre of a circle whose top-left is the stored coordinate, used for drawing and hit tests. */
fun SeatCoordinate.centerIn(frame: SeatMapFrame, diameterPx: Float): SeatMapPoint? {
    if (!diameterPx.isFinite() || diameterPx <= 0f) return null
    val topLeft = topLeftIn(frame) ?: return null
    return SeatMapPoint(topLeft.x + diameterPx / 2f, topLeft.y + diameterPx / 2f)
}

/** Bounding box of a seat dot, or null for a missing / invalid coordinate or size. */
fun SeatCoordinate.boundsIn(frame: SeatMapFrame, diameterPx: Float): SeatMapRect? {
    val topLeft = topLeftIn(frame) ?: return null
    if (!diameterPx.isFinite() || diameterPx <= 0f) return null
    return SeatMapRect(
        left = topLeft.x,
        top = topLeft.y,
        right = topLeft.x + diameterPx,
        bottom = topLeft.y + diameterPx,
    )
}

fun LibrarySeat.seatBoundsIn(frame: SeatMapFrame, diameterPx: Float): SeatMapRect? =
    coordinate?.boundsIn(frame, diameterPx)

/**
 * Scales the PC point diameter for the available content width. The portal supplies the style at
 * its 1082-pixel reference width; callers that need touch sizing may enlarge only the hit radius.
 */
fun scaledSeatDiameter(
    pointSize: Double?,
    frameWidth: Float,
    fallbackPointSize: Float = 12f,
): Float? {
    if (!frameWidth.isFinite() || frameWidth <= 0f) return null
    val designSize = pointSize?.takeIf { it.isFinite() && it > 0.0 }?.toFloat()
        ?: fallbackPointSize.takeIf { it.isFinite() && it > 0f }
        ?: return null
    val result = designSize * frameWidth / SEAT_MAP_REFERENCE_WIDTH
    return result.takeIf { it.isFinite() && it > 0f }
}

/** Returns the geometrically closest eligible seat, honoring an optional maximum distance. */
fun nearestSeat(
    seats: List<LibrarySeat>,
    frame: SeatMapFrame,
    point: SeatMapPoint,
    diameterPx: (LibrarySeat) -> Float,
    maxDistancePx: Float = Float.POSITIVE_INFINITY,
    predicate: (LibrarySeat) -> Boolean = { true },
): LibrarySeat? {
    if (!frame.isValid || !point.x.isFinite() || !point.y.isFinite() ||
        maxDistancePx.isNaN() || maxDistancePx < 0f
    ) {
        return null
    }
    var best: LibrarySeat? = null
    var bestDistance = maxDistancePx
    for (seat in seats) {
        if (!predicate(seat)) continue
        val diameter = diameterPx(seat)
        if (!diameter.isFinite() || diameter <= 0f) continue
        val center = seat.coordinate?.centerIn(frame, diameter) ?: continue
        val dx = center.x - point.x
        val dy = center.y - point.y
        val distance = kotlin.math.sqrt(dx * dx + dy * dy)
        if (!distance.isFinite() || distance > maxDistancePx) continue
        if (best == null || distance < bestDistance) {
            best = seat
            bestDistance = distance
        }
    }
    return best
}

/**
 * Hit tests the nearest eligible seat containing [point] with a per-seat radius of
 * `diameter / 2 + extraHitRadiusPx`. Overlaps resolve to the nearest centre; equal distances keep
 * input order. Invalid coordinates are skipped, never treated as `(0, 0)`.
 */
fun hitSeat(
    seats: List<LibrarySeat>,
    frame: SeatMapFrame,
    point: SeatMapPoint,
    diameterPx: (LibrarySeat) -> Float,
    extraHitRadiusPx: Float = 0f,
    predicate: (LibrarySeat) -> Boolean = { true },
): LibrarySeat? {
    if (!frame.isValid || !point.x.isFinite() || !point.y.isFinite() ||
        !extraHitRadiusPx.isFinite() || extraHitRadiusPx < 0f
    ) {
        return null
    }
    var best: LibrarySeat? = null
    var bestDistance = Float.POSITIVE_INFINITY
    for (seat in seats) {
        if (!predicate(seat)) continue
        val diameter = diameterPx(seat)
        if (!diameter.isFinite() || diameter <= 0f) continue
        val center = seat.coordinate?.centerIn(frame, diameter) ?: continue
        val dx = center.x - point.x
        val dy = center.y - point.y
        val distance = kotlin.math.sqrt(dx * dx + dy * dy)
        val radius = diameter / 2f + extraHitRadiusPx
        if (distance.isFinite() && distance <= radius && (best == null || distance < bestDistance)) {
            best = seat
            bestDistance = distance
        }
    }
    return best
}

/** Seats whose rendered bounding box intersects [visibleArea]; invalid coordinates are omitted. */
fun visibleSeats(
    seats: List<LibrarySeat>,
    frame: SeatMapFrame,
    diameterPx: (LibrarySeat) -> Float,
    visibleArea: SeatMapRect = frame.asRect(),
    predicate: (LibrarySeat) -> Boolean = { true },
): List<LibrarySeat> {
    if (!frame.isValid || !visibleArea.isValid) return emptyList()
    return seats.filter { seat ->
        if (!predicate(seat)) return@filter false
        val diameter = diameterPx(seat)
        if (!diameter.isFinite() || diameter <= 0f) return@filter false
        seat.seatBoundsIn(frame, diameter)?.intersects(visibleArea) == true
    }
}

/**
 * One seat exactly as far as the portal exposes it. No availability is guessed from coordinates.
 * [raw] and [rawOpenState] retain scalar fields; nested `pointSize`/`textSize` objects are retained
 * verbatim in [rawPointSize]/[rawTextSize]. Geometry fields never rewrite malformed data to zero.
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
    val className: String? = null,
    val coordinate: SeatCoordinate? = null,
    val coordinateRaw: String? = null,
    val pointProperty: Int? = null,
    val devProp: Int? = null,
    val pointSize: Double? = null,
    val textSize: Double? = null,
    val rawPointSize: Map<String, String> = emptyMap(),
    val rawTextSize: Map<String, String> = emptyMap(),
    val openTimes: List<LibraryOpenRange> = emptyList(),
    val openStart: String? = null,
    val openEnd: String? = null,
    val deadlineTime: Long? = null,
    val mapToneOverride: SeatMapTone? = null,
    val blockReasonOverride: String? = null,
) {
    val ruleId: Long?
        get() = rule?.ruleId ?: rawRuleId

    val availability: SeatAvailability
        get() = LibraryRules.inferAvailability(onlyView, rawStatus, rawOpenState)

    /** True when the portal supplied a `coordinate` value, even if it could not be parsed. */
    val hasCoordinateField: Boolean
        get() = coordinateRaw != null

    /** Malformed coordinates are flagged instead of being replaced with `0%,0%`. */
    val coordinateIsInvalid: Boolean
        get() = coordinateRaw != null && (coordinate == null || !coordinate.isValid)

    val mapTone: SeatMapTone
        get() {
            mapToneOverride?.let { return it }
            if (onlyView) return SeatMapTone.ON_SITE_ONLY
            if (availability == SeatAvailability.UNAVAILABLE) return SeatMapTone.UNAVAILABLE
            return when (className?.trim()?.lowercase(Locale.ROOT)) {
                "green" -> SeatMapTone.OPEN_HINT
                "yellowgreen" -> SeatMapTone.PARTIAL_HINT
                "yellow" -> SeatMapTone.OCCUPIED_HINT
                "gray" -> SeatMapTone.UNAVAILABLE
                "noopenlook" -> SeatMapTone.ON_SITE_ONLY
                else -> if (availability == SeatAvailability.ON_SITE_ONLY) {
                    SeatMapTone.ON_SITE_ONLY
                } else {
                    SeatMapTone.UNKNOWN
                }
            }
        }

    /**
     * Candidate-selection gate for the map. Green/partial are only pre-check hints (as in the web
     * frontend); yellow/gray are blocked and missing classes fall back to the old conservative gate.
     */
    val mapCandidateEligible: Boolean
        get() {
            mapToneOverride?.let { evaluated ->
                // After rule evaluation only green / yellowGreen pass `goReserve` on the site.
                return !onlyView && (evaluated == SeatMapTone.OPEN_HINT || evaluated == SeatMapTone.PARTIAL_HINT)
            }
            return !onlyView && when (mapTone) {
                SeatMapTone.OPEN_HINT, SeatMapTone.PARTIAL_HINT -> true
                SeatMapTone.UNKNOWN -> availability == SeatAvailability.UNKNOWN
                else -> false
            }
        }

    /**
     * The single candidate rule used by the view model and the floor-plan pointer handler.
     * Neutral seats without a portal colour class remain candidates; the portal still decides
     * availability when a booking is submitted.
     */
    val candidateSelectable: Boolean
        get() = mapCandidateEligible

    /**
     * 定时抢座候选资格（2026-12-25 主人要求）：定时任务在未来时刻执行，当前被他人占用/暂离
     * 不代表未来时段不可约，因此这里**只排除门户标记「不开放 / 仅现场」或缺规则不可开放的座位**，
     * 允许把当前已占用的座位提前加入定时计划。
     */
    val timedCandidateEligible: Boolean
        get() {
            // 定时任务在未来放号时刻执行：目标日期「还没到放号时间」会被时间规则评估成 UNAVAILABLE，
            // 不能据此禁点（2026-12-25 热修）。与服务端 available_for_attempt 对齐：非仅现场、
            // 有有效预约规则 ID、未被门户静态标记关闭/停用即可预点。
            val rid = ruleId
            return !onlyView && rid != null && rid > 0L && availability != SeatAvailability.UNAVAILABLE
        }

    /** Evaluated against the selected date and time range using the portal's colour rules. */
    fun evaluatedTone(date: LocalDate, beginMinute: Int, endMinute: Int, now: java.time.LocalDateTime): SeatMapTone =
        LibrarySeatRules.seatMapTone(this, date, beginMinute, endMinute, now)
}

/** Alias matching the short `Seat(...)` name used in the UI brief. */
typealias Seat = LibrarySeat

data class AreaBoard(
    val areaId: Long,
    val date: LocalDate,
    val seats: List<LibrarySeat>,
    val count: Int? = null,
) {
    /** The original frontend reads these style values from the first returned seat. */
    val pointProperty: Int? get() = seats.firstOrNull()?.pointProperty
    val pointSize: Double? get() = seats.firstOrNull()?.pointSize
    val textSize: Double? get() = seats.firstOrNull()?.textSize

    /** `pointProperty == 1` (`SHOWNAME`) switches seat-name labels on in the original page. */
    val showSeatNames: Boolean get() = pointProperty == 1
}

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
    val logonName: String? = null,
    val classKind: Int? = null,
    val deviceClassKind: Int? = null,
) {
    val statusText: String
        get() = LibraryRules.describeReservationStatus(resvStatus)

    /** Bit flags from the portal (`statusOption`): 4 already started, 64 signed in, 128 finished. */
    val statusBits: Int get() = resvStatus ?: 0

    val isActive: Boolean
        get() = statusBits and 4 != 0 && statusBits and 128 == 0

    val isUpcomingOrActive: Boolean
        get() = statusBits and (2 or 4) != 0 && statusBits and 128 == 0

    val shouldShowLatestCheckInTime: Boolean
        get() = !latestCheckInTime.isNullOrBlank() &&
            statusBits and 128 == 0 && statusBits and 4 != 0 && statusBits and 64 == 0

    val canRequestCancel: Boolean
        get() = uuid.isNotBlank()

    val appAccNo: Long?
        get() = raw["appAccNo"]?.trim()?.toLongOrNull()

    val endEarly: Boolean?
        get() = when (raw["endEarly"]?.trim()?.lowercase()) {
            "true", "1" -> true
            "false", "0" -> false
            else -> null
        }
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
