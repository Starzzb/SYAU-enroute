package cn.dkarbon.enroute.library

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Mirrors the SPA `reservationCapabilities` matrix in `d5f0defc.js`. */
data class ReservationCapabilities(
    val canCancel: Boolean = false,
    val canEarlyEnd: Boolean = false,
    val canTempLeave: Boolean = false,
    val canRenew: Boolean = false,
    val canSignOff: Boolean = false,
)

data class SeatSlotPlan(
    val startOptions: List<Int> = emptyList(),
    val endOptions: List<Int> = emptyList(),
    val beginMinute: Int? = null,
    val endMinute: Int? = null,
    val reason: String? = null,
)

private data class MinuteSpan(val start: Int, val end: Int)

/**
 * Pure JVM port of the Shenyang Agricultural University seat portal's booking rules.
 *
 * Evidence (served bundles inspected 2026-12-23):
 * - `bea8137a.js` shared seat mixin: `handleItemClass`, `handleItemCurrentClass`,
 *   `formatDisablectData`, `mergeReserveInfo`, `initStartTimeArr`, `initEndTimeArr`,
 *   `getSelectedSegTimes`, `canReserve`, `removeReserveInfo`, `endTimeArrRemoveReserveInfo`.
 * - `36c2729b.js` PC seat page: `timeCallback`, `setEndTimeStr`, `refreshSeats` and `goReserve`.
 * - `d5f0defc.js` my-reservation guards and served `lang.json` labels.
 *
 * [now] is always passed explicitly; no date or fallback number is guessed as a real value.
 */
internal object LibrarySeatRules {
    const val MINUTE_END = 24 * 60

    fun hhmmToMinutes(text: String?): Int? = parseMinuteOfDay(text)

    /** Parses `"HH:mm"`, `"HH:mm:ss"` or fractional `"HH:mm:00.0"` into minute-of-day. */
    fun parseMinuteOfDay(text: String?): Int? {
        val parts = text?.trim().orEmpty().split(':')
        if (parts.size < 2) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour * 60 + minute
    }

    fun formatMinute(minute: Int?): String? {
        if (minute == null || minute !in 0..MINUTE_END) return null
        val normalized = minute % MINUTE_END
        return String.format(java.util.Locale.ROOT, "%02d:%02d", normalized / 60, normalized % 60)
    }

    fun isJudgLimit(rule: SeatRule?): Boolean = (rule?.limit ?: 0) and 128 != 0

    /** Portal flag: only whole open segments may be booked (`openTimes[0].openLimit & 2`). */
    fun isNotFreelySelectTime(openTimes: List<LibraryOpenRange>): Boolean =
        openTimes.isNotEmpty() && ((openTimes.first().openLimit ?: 0) and 2 != 0)

    /**
     * `canReserve` in `bea8137a.js`: null means the rule did not supply both window fields.
     * `earliest == 0` (whole day) maps to today just like `moment(today).add(0, "days")`.
     */
    fun reservableDateRange(
        rule: SeatRule?,
        hasOpenTimes: Boolean,
        now: LocalDateTime,
    ): Pair<LocalDate, LocalDate>? {
        if (rule == null || !hasOpenTimes) return null
        val latest = rule.latestMinutes ?: return null
        val earliest = rule.earliestMinutes ?: return null
        val today = now.toLocalDate()
        val earliestDate = if (earliest % 1440 == 0) {
            today.plusDays(earliest / 1440L)
        } else {
            now.plusMinutes(earliest.toLong()).toLocalDate()
        }
        val latestDate = if (latest != 0 && latest % 1440 == 0) {
            today.plusDays(latest / 1440L)
        } else {
            now.plusMinutes(latest.toLong()).toLocalDate()
        }
        if (latestDate.isAfter(earliestDate)) return null
        return latestDate to earliestDate
    }

    fun isDateReservable(rule: SeatRule?, hasOpenTimes: Boolean, date: LocalDate, now: LocalDateTime): Boolean =
        reservableDateRange(rule, hasOpenTimes, now)?.let { date >= it.first && date <= it.second } == true

    /** Sorted, merged open intervals `[start, end)` in minutes-of-day. */
    fun continuousOpenRanges(openTimes: List<LibraryOpenRange>): List<IntRange> {
        val raw = openTimes.mapNotNull { r ->
            val s = parseMinuteOfDay(r.openStartTime) ?: return@mapNotNull null
            val e = parseMinuteOfDay(r.openEndTime) ?: return@mapNotNull null
            if (e > s) s to e else null
        }.sortedBy { it.first }
        val merged = ArrayList<Pair<Int, Int>>()
        for ((s, e) in raw) {
            val last = merged.lastOrNull()
            if (last != null && s <= last.second) {
                if (e > last.second) merged[merged.lastIndex] = last.first to e
            } else {
                merged.add(s to e)
            }
        }
        return merged.map { (s, e) -> (s until e) }
    }

    /**
     * Candidate start/end times following the portal SeatForm logic (`initStartTimeArr` +
     * `removeReserveInfo` + `initEndTimeArr` + `endTimeArrRemoveReserveInfo`) so the picker only
     * offers starts that can lead to a rule-compliant end before the next reservation.
     */
    fun slotPlan(
        rule: SeatRule?,
        openTimes: List<LibraryOpenRange>,
        openStart: String?,
        openEnd: String?,
        resvInfo: List<OwnBookingRef>,
        date: LocalDate,
        preferredBegin: Int? = null,
        preferredEnd: Int? = null,
        now: LocalDateTime,
        zone: ZoneId = ZoneId.systemDefault(),
    ): SeatSlotPlan {
        if (rule == null || openTimes.isEmpty()) {
            return SeatSlotPlan(reason = "该区域暂未返回完整预约规则或开放时间")
        }
        if (!isDateReservable(rule, true, date, now)) {
            return SeatSlotPlan(reason = "所选日期不在门户允许的预约时间范围内")
        }
        val segments = continuousOpenRanges(openTimes)
        if (segments.isEmpty()) return SeatSlotPlan(reason = "所选日期暂无开放预约时段")
        // Site computes timeInterval < 1 ? 1 : parseInt(timeInterval); a missing value falls back to 30 min.
        val step = (rule.timeIntervalMinutes ?: 30).let { if (it < 1) 30 else it }
        val minDuration = (rule.minResvMinutes ?: 0).coerceAtLeast(0)
        val maxDuration = (rule.maxResvMinutes ?: 0).takeIf { it > 0 } ?: MINUTE_END
        val latest = rule.latestMinutes ?: 0
        val earliest = rule.earliestMinutes ?: 0
        val today = now.toLocalDate()
        val latestBoundaryMs = now.plusMinutes(latest.toLong()).atZone(zone).toInstant().toEpochMilli()
        val earliestBoundaryMs = now.plusMinutes(earliest.toLong()).atZone(zone).toInstant().toEpochMilli()
        val latestDate = java.time.Instant.ofEpochMilli(latestBoundaryMs).atZone(zone).toLocalDate()
        val earliestDate = java.time.Instant.ofEpochMilli(earliestBoundaryMs).atZone(zone).toLocalDate()
        val occupied = mergedOccupiedMinutes(resvInfo, rule.freezingMinutes, date, zone)

        val fixedSegments = isNotFreelySelectTime(openTimes)
        fun isStartAllowed(cursor: Int): Boolean {
            val candMs = epochAt(date, cursor, zone)
            val keep = when {
                date == today || (latest % 1440 != 0 && latestDate == date) ->
                    candMs >= floorMinute(latestBoundaryMs)
                earliest % 1440 != 0 && earliestDate == date ->
                    candMs < floorMinute(earliestBoundaryMs)
                else -> true
            }
            if (!keep) return false
            val insideOccupied = occupied.any { (s, e) -> cursor > s && cursor < e }
            return !insideOccupied
        }

        val starts = sortedSetOf<Int>()
        if (fixedSegments) {
            for (seg in segments) {
                val end = seg.last + 1
                if (end - seg.first >= minDuration && isStartAllowed(seg.first)) starts.add(seg.first)
            }
        } else {
            for (seg in segments) {
                var cursor = seg.first
                while (cursor <= seg.last) {
                    if (isStartAllowed(cursor)) starts.add(cursor)
                    cursor += step
                }
            }
        }
        val startList = starts.toList()
        if (startList.isEmpty()) {
            return SeatSlotPlan(reason = if (date == today) "今日剩余可约时间不足，请改选其他日期" else "该日已无可预约的开始时间")
        }

        fun endOptionsFor(start: Int): List<Int> {
            val seg = segments.firstOrNull { start >= it.first && start < it.last + 1 } ?: return emptyList()
            if (fixedSegments) {
                val end = seg.last + 1
                val nextBlocker = occupied.firstOrNull { (s, _) -> s >= start }
                return if (nextBlocker == null || end <= nextBlocker.first) listOf(end) else emptyList()
            }
            val out = ArrayList<Int>()
            // `initEndTimeArr` walks the segment's start in `step` increments (bea8137a.js:823-845).
            var cursor = seg.first
            while (cursor <= seg.last) {
                if (cursor >= start + minDuration) {
                    if (cursor > start + maxDuration) break
                    out.add(cursor)
                }
                cursor += step
            }
            // `endTimeArrRemoveReserveInfo`: end not after first booking whose start >= begin.
            val nextBlocker = occupied.firstOrNull { (s, _) -> s >= start }
            return if (nextBlocker != null) out.filter { it <= nextBlocker.first } else out
        }

        val chosenBegin = when {
            preferredBegin != null && preferredBegin in startList -> preferredBegin
            preferredBegin != null -> startList.minByOrNull { kotlin.math.abs(it - preferredBegin) } ?: startList.first()
            else -> startList.first()
        }
        val endOptions = endOptionsFor(chosenBegin)
        val chosenEnd = when {
            preferredEnd != null && preferredEnd in endOptions -> preferredEnd
            preferredEnd != null && endOptions.isNotEmpty() ->
                endOptions.minByOrNull { kotlin.math.abs(it - preferredEnd) } ?: endOptions.last()
            endOptions.isNotEmpty() -> endOptions.last()
            else -> null
        }
        val reason = when {
            endOptions.isEmpty() -> "所选开始时间后剩余时长不足最短预约时长（${minDuration} 分钟）"
            else -> null
        }
        return SeatSlotPlan(startOptions = startList, endOptions = endOptions, beginMinute = chosenBegin, endMinute = chosenEnd, reason = reason)
    }

    private fun floorMinute(epochMs: Long): Long = epochMs / 60_000L * 60_000L

    private fun epochAt(date: LocalDate, minute: Int, zone: ZoneId): Long =
        date.atStartOfDay(zone).plusMinutes(minute.toLong()).toInstant().toEpochMilli()

    /** `mergeReserveInfo` mapped to minute-of-day on the selected date (same conversion as handleItemClass). */
    private fun mergedOccupiedMinutes(
        resvInfo: List<OwnBookingRef>,
        freezingMinutes: Int,
        date: LocalDate,
        zone: ZoneId,
    ): List<Pair<Int, Int>> {
        val padMs = freezingMinutes.toLong() * 60_000L
        val merged = ArrayList<Pair<Long, Long>>()
        for (ref in resvInfo.sortedBy { it.startMillis ?: Long.MAX_VALUE }) {
            if ((ref.resvStatus ?: 0) and 128 != 0) continue
            val s: Long
            val e: Long
            if (ref.startMillis != null && ref.endMillis != null && ref.endMillis > ref.startMillis) {
                s = ref.startMillis
                e = ref.endMillis
            } else {
                val sm = parseMinuteOfDay(ref.startTime) ?: continue
                val em = parseMinuteOfDay(ref.endTime) ?: continue
                if (em <= sm) continue
                s = epochAt(date, sm, zone)
                e = epochAt(date, em, zone)
            }
            val last = merged.lastOrNull()
            if (last != null && last.second == s) {
                merged[merged.lastIndex] = last.first to e
            } else {
                merged.add((s - padMs) to (e + padMs))
            }
        }
        return merged.map { (a, b) ->
            val sa = minuteOfDayOn(a, date, zone)
            val sb = minuteOfDayOn(b, date, zone)
            sa to sb
        }.filter { it.second > it.first }.sortedBy { it.first }
    }

    private fun minuteOfDayOn(epochMs: Long, date: LocalDate, zone: ZoneId): Int {
        val startOfDay = epochAt(date, 0, zone)
        val mins = (epochMs - startOfDay) / 60_000L
        return mins.toInt().coerceIn(0, MINUTE_END)
    }

    /**
     * `formatDisablectData` in minute-of-day (`HH:00` floor/ceil of `openStart`/`openEnd` envelope).
     */
    private fun formatDisableSpans(openTimes: List<LibraryOpenRange>, openStart: String?, openEnd: String?): List<MinuteSpan> {
        if (openTimes.isEmpty()) return emptyList()
        val envStart = parseMinuteOfDay(openStart)?.let { (it / 60) * 60 } ?: (parseMinuteOfDay(openTimes.first().openStartTime) ?: 0 / 60) * 60
        val envEnd = parseMinuteOfDay(openEnd)?.let { m ->
            val h = m / 60
            if (h * 60 < m) minOf(MINUTE_END, (h + 1) * 60) else h * 60
        }?.let { if (it == 0) 1439 else it } ?: (parseMinuteOfDay(openTimes.last().openEndTime) ?: MINUTE_END)
        val out = ArrayList<MinuteSpan>()
        val firstStart = parseMinuteOfDay(openTimes.first().openStartTime)
        val lastEnd = parseMinuteOfDay(openTimes.last().openEndTime)
        if (firstStart != null && firstStart - envStart > 0) out.add(MinuteSpan(envStart, firstStart))
        if (openTimes.size > 1) {
            for (i in 0 until openTimes.size - 1) {
                val s = parseMinuteOfDay(openTimes[i].openEndTime) ?: continue
                val e = parseMinuteOfDay(openTimes[i + 1].openStartTime) ?: continue
                if (e >= s) out.add(MinuteSpan(s, e))
            }
        }
        if (lastEnd != null && lastEnd - envEnd < 0) out.add(MinuteSpan(lastEnd, envEnd))
        return out
    }

    /** `getCanSelectTime` returns open segments when disableTime is non-empty too. */
    private fun canSelectSegments(openTimes: List<LibraryOpenRange>): List<IntRange> = continuousOpenRanges(openTimes)

    /** Exact port of `getSeatNoOpenTimes` (`bea8137a.js:173-200`). */
    private fun getSeatNoOpenTimes(openTimes: List<LibraryOpenRange>): List<MinuteSpan> {
        if (openTimes.isEmpty()) return emptyList()
        val out = ArrayList<MinuteSpan>()
        val firstStart = parseMinuteOfDay(openTimes.first().openStartTime) ?: 0
        val lastEnd = parseMinuteOfDay(openTimes.last().openEndTime) ?: MINUTE_END
        // Original checks `r[0].startTime != "00:00"` (undefined != "00:00" is always true in JS).
        if (firstStart > 0) out.add(MinuteSpan(0, firstStart))
        for (i in 0 until openTimes.size - 1) {
            val endI = parseMinuteOfDay(openTimes[i].openEndTime) ?: continue
            val endNext = parseMinuteOfDay(openTimes[i + 1].openEndTime) ?: continue
            if (endI < endNext) {
                val s = parseMinuteOfDay(openTimes[0].openEndTime) ?: continue
                val e = parseMinuteOfDay(openTimes[1].openStartTime) ?: continue
                out.add(MinuteSpan(s, e))
            }
        }
        if (openTimes.last().openEndTime.trim() != "23:59") {
            out.add(MinuteSpan(lastEnd, 23 * 60 + 59))
        }
        return out
    }

    /** Exact port of `getSelectedSegTimes` (`bea8137a.js:507-534`). */
    private fun getSelectedSegTimes(begin: Int, end: Int, t: List<MinuteSpan>): List<MinuteSpan> {
        val out = ArrayList<MinuteSpan>()
        for (item in t) {
            if (begin < item.end && end > item.start) {
                if (out.isEmpty()) {
                    if (begin > item.start && begin < item.end) {
                        out.add(MinuteSpan(item.end, -1))
                    } else {
                        out.add(MinuteSpan(begin, item.start))
                        if (end > item.end) out.add(MinuteSpan(item.end, -1))
                    }
                } else {
                    val last = out.last()
                    if (last.end < 0) out[out.lastIndex] = MinuteSpan(last.start, item.start)
                    if (end > item.end) out.add(MinuteSpan(item.end, -1))
                }
            }
        }
        if (out.isNotEmpty() && out.last().end < 0) {
            out[out.lastIndex] = MinuteSpan(out.last().start, end)
        }
        return out
    }

    /** Evaluates seat colour for the selected date and slot, mirroring `refreshSeats` (`36c2729b.js`). */
    fun seatMapTone(
        seat: LibrarySeat,
        date: LocalDate,
        beginMinute: Int,
        endMinute: Int,
        now: LocalDateTime,
    ): SeatMapTone {
        if (seat.onlyView) return SeatMapTone.ON_SITE_ONLY
        val rule = seat.rule ?: return SeatMapTone.UNAVAILABLE
        if (seat.openTimes.isEmpty()) return SeatMapTone.UNAVAILABLE
        return if (isJudgLimit(rule)) {
            currentClassTone(rule, seat.openTimes, seat, date, now)
        } else {
            fullClassTone(rule, seat.openTimes, seat, date, beginMinute, endMinute, now)
        }
    }

    /** `goReserve` (`36c2729b.js:4856-4876`): gray and yellow block opening the booking form; yellowGreen is allowed. */
    fun selectionBlockReason(
        seat: LibrarySeat,
        tone: SeatMapTone,
        rule: SeatRule?,
        date: LocalDate,
        beginMinute: Int,
        endMinute: Int,
        now: LocalDateTime,
    ): String? = when (tone) {
        SeatMapTone.OPEN_HINT, SeatMapTone.PARTIAL_HINT -> null
        SeatMapTone.OCCUPIED_HINT -> "您选择的座位在该时段已有人占用"
        SeatMapTone.UNAVAILABLE -> if (rule == null || seat.openTimes.isEmpty()) "该区域暂未返回座位开放或预约规则" else "当前不开放或不满足预约规则（时段/时长限制）"
        SeatMapTone.ON_SITE_ONLY -> "该座位仅支持现场预约"
        SeatMapTone.UNKNOWN -> "座位状态暂未确认，请刷新座位图后重试"
    }

    private fun currentClassTone(
        rule: SeatRule,
        openTimes: List<LibraryOpenRange>,
        seat: LibrarySeat,
        date: LocalDate,
        now: LocalDateTime,
    ): SeatMapTone {
        val openEndText = seat.openEnd ?: openTimes.last().openEndTime
        val openStartText = seat.openStart ?: openTimes.first().openStartTime
        val oEnd = parseMinuteOfDay(openEndText) ?: MINUTE_END
        val oStart = parseMinuteOfDay(openStartText) ?: 0
        val latest = rule.latestMinutes ?: 0
        val earliest = rule.earliestMinutes ?: 0
        val latestDate = now.plusMinutes(latest.toLong()).toLocalDate()
        val earliestDate = now.plusMinutes(earliest.toLong()).toLocalDate()
        val nowMinute = now.hour * 60 + now.minute
        val closedToday = date == now.toLocalDate() && nowMinute >= oEnd
        if (date > earliestDate || date < latestDate || closedToday || oEnd <= oStart) {
            return SeatMapTone.UNAVAILABLE
        }
        // `getCurentTimeStatus`: non-empty resvInfo -> 2048 bit means temp-leave (yellowGreen), else yellow.
        val info = seat.resvInfo
        return when {
            info.isEmpty() -> SeatMapTone.OPEN_HINT
            info.any { (it.resvStatus ?: 0) and 2048 != 0 } -> SeatMapTone.PARTIAL_HINT
            else -> SeatMapTone.OCCUPIED_HINT
        }
    }

    private fun fullClassTone(
        rule: SeatRule,
        openTimes: List<LibraryOpenRange>,
        seat: LibrarySeat,
        date: LocalDate,
        beginMinute: Int,
        endMinute: Int,
        now: LocalDateTime,
    ): SeatMapTone {
        val openEnd = seat.openEnd ?: openTimes.last().openEndTime
        val openStart = seat.openStart ?: openTimes.first().openStartTime
        val minResv = rule.minResvMinutes ?: 0
        val maxResv = rule.maxResvMinutes ?: 0
        val earliest = rule.earliestMinutes ?: 0
        val latest = rule.latestMinutes ?: 0
        val zone = ZoneId.systemDefault()
        val beginEpoch = epochAt(date, beginMinute, zone)
        val endEpoch = epochAt(date, endMinute, zone)

        // t = formatDisablectData + mergeReserveInfo, all projected onto selected date's HH:mm.
        val t = ArrayList<MinuteSpan>()
        for (span in formatDisableSpans(openTimes, seat.openStart, seat.openEnd)) {
            t.add(span)
        }
        for ((s, e) in mergedOccupiedMinutes(seat.resvInfo, rule.freezingMinutes, date, zone)) {
            t.add(MinuteSpan(s, e))
        }
        if (date == now.toLocalDate()) {
            t.add(MinuteSpan(0, now.hour * 60 + now.minute))
        }

        var sFlag = false
        var cLimit: Int? = null
        if (earliest % 1440 == 0) {
            val earliestDate = now.plusMinutes(earliest.toLong()).toLocalDate()
            if (date.isAfter(earliestDate)) sFlag = true
        } else {
            val earliestMs = now.plusMinutes(earliest.toLong()).atZone(zone).toInstant().toEpochMilli()
            val earliestDate = java.time.Instant.ofEpochMilli(earliestMs).atZone(zone).toLocalDate()
            if (date == earliestDate) {
                val f = now.plusMinutes((earliest + maxResv).toLong())
                cLimit = if (f.toLocalDate() == date) f.hour * 60 + f.minute else 23 * 60 + 59
            }
            if (beginEpoch > floorMinute(earliestMs)) sFlag = true
        }

        var pFlag = false
        var lLimit: Int? = null
        val latestMs = now.plusMinutes(latest.toLong()).atZone(zone).toInstant().toEpochMilli()
        if (latest % 1440 == 0 && latest != 0) {
            val latestDate = java.time.Instant.ofEpochMilli(latestMs).atZone(zone).toLocalDate()
            if (date.isBefore(latestDate)) pFlag = true
        } else {
            val latestDate = java.time.Instant.ofEpochMilli(latestMs).atZone(zone).toLocalDate()
            if (latest != 0 && date == latestDate) {
                val ldt = java.time.Instant.ofEpochMilli(latestMs).atZone(zone).toLocalDateTime()
                lLimit = ldt.hour * 60 + ldt.minute
            }
            if (endEpoch < floorMinute(latestMs) && latest != 0) pFlag = true
        }

        val h = getSeatNoOpenTimes(openTimes)
        val oEndMin = parseMinuteOfDay(openEnd) ?: MINUTE_END
        val oStartMin = parseMinuteOfDay(openStart) ?: 0
        val deadlineMs = seat.deadlineTime ?: 0L
        val deadlinePassed = deadlineMs > 0L && epochAt(date, 0, zone) > deadlineMs

        val outsideGap = (
            (beginMinute == 0 && h.isNotEmpty() && endMinute < h[0].end && openTimes.first().openStartTime.trim() != "00:00") ||
                (endMinute == 23 * 60 + 59 && openTimes.last().openEndTime.trim() != "23:59" && h.isNotEmpty() && beginMinute > h.last().start)
            )
        val insideNoOpen = h.any { span -> span.start < beginMinute && span.end > endMinute }
        val gray = outsideGap ||
            insideNoOpen ||
            sFlag ||
            pFlag ||
            oEndMin <= oStartMin ||
            deadlinePassed ||
            (endMinute - beginMinute) < minResv
        if (gray) return SeatMapTone.UNAVAILABLE

        val w = getSelectedSegTimes(beginMinute, endMinute, t)
        val contained = t.any { span -> beginMinute >= span.start && endMinute <= span.end }
        val allRemainderTooShort = w.isNotEmpty() && w.all { span -> span.start + minResv > span.end }
        if (contained || allRemainderTooShort) return SeatMapTone.OCCUPIED_HINT

        val beginInGap = h.any { span -> beginMinute > span.start && beginMinute < span.end }
        val endInGap = h.any { span -> endMinute > span.start && endMinute < span.end }
        val beforeLatestLimit = lLimit != null && beginMinute < lLimit
        val afterEarliestLimit = cLimit != null && endMinute > cLimit
        if (beginInGap || endInGap || beforeLatestLimit || afterEarliestLimit) return SeatMapTone.PARTIAL_HINT

        val overlapsAny = t.any { span -> !(endMinute <= span.start || beginMinute >= span.end) }
        return if (overlapsAny) SeatMapTone.PARTIAL_HINT else SeatMapTone.OPEN_HINT
    }

    /** Action visibility matrix matching `d5f0defc.js` and `config.js` switches. */
    fun reservationCapabilities(
        row: LibraryReservation,
        accountAccNo: Long?,
        accountLogonName: String?,
        policy: LibraryRuntimePolicy,
        inSignOffList: Boolean = false,
    ): ReservationCapabilities {
        val status = row.resvStatus ?: 0
        val samePersonByAccNo = accountAccNo != null && row.appAccNo == accountAccNo
        val samePersonByLogin = !row.logonName.isNullOrBlank() && !accountLogonName.isNullOrBlank() && row.logonName == accountLogonName
        val deviceKind = row.deviceClassKind ?: row.classKind
        val canCancel = status and 4 == 0 && status and 128 == 0 && samePersonByLogin && row.uuid.isNotBlank()
        val canEarlyEnd = !policy.isCloseEndEarly && row.endEarly == true && samePersonByAccNo
        val deviceOk = deviceKind == null || deviceKind == 8
        val canTempLeave = !policy.isZju && !policy.isCloseTempleave && !policy.isSeatHideTempleave &&
            status and 64 != 0 && status and 128 == 0 && status and 2048 == 0 &&
            samePersonByAccNo && deviceOk
        val canRenew = policy.showNextSeat && status and 64 != 0 && status and 128 == 0 &&
            (row.classKind == 8 || row.deviceClassKind == 8)
        val canSignOff = inSignOffList && policy.seatModuleEnabled && status and 4096 == 0 && (row.resvId ?: 0L) > 0L
        return ReservationCapabilities(canCancel, canEarlyEnd, canTempLeave, canRenew, canSignOff)
    }
}
