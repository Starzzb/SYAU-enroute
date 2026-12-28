package cn.dkarbon.enroute.library

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 座位分时占用展示项（2026-12-28）。
 *
 * 数据来自源站 `GET /ic-web/reserve` 返回的每个座位 `resvInfo`（只读）。
 * 按主人决定，源站公开返回的占用者姓名、学号、主题在详情弹窗中**原样展示**；
 * 但仅保存在内存中用于当前界面渲染，**绝不写入本机磁盘缓存、SharedPreferences 或日志**。
 */
data class SeatBusySpan(
    val startMinute: Int,
    val endMinute: Int,
    val label: String,
    val personName: String? = null,
    val loginNo: String? = null,
    val topic: String? = null,
    /** 是否本人预约（按登录名与本机会话一致判定） */
    val isOwn: Boolean = false,
    /** 重叠合并前包含的段数（>1 表示同一时段有多条来源记录合并） */
    val mergedCount: Int = 1,
) {
    val durationMinutes: Int get() = (endMinute - startMinute).coerceAtLeast(0)
    val displayPerson: String get() = listOfNotNull(
        personName?.takeIf { it.isNotBlank() },
        loginNo?.takeIf { it.isNotBlank() }?.let { "($it)" },
    ).joinToString(" ").ifBlank { "信息暂缺" }
}

/** 一段未被预约覆盖的开放空档 `[startMinute, endMinute)`。 */
data class SeatFreeSpan(
    val startMinute: Int,
    val endMinute: Int,
) {
    val durationMinutes: Int get() = (endMinute - startMinute).coerceAtLeast(0)
}

data class SeatOccupancyTimeline(
    val date: LocalDate,
    val envelopeStart: Int,
    val envelopeEnd: Int,
    val openSpans: List<SeatFreeSpan> = emptyList(),
    /** 尚未结束（`resvStatus & 128 == 0`）的占用明细，重叠段合并 */
    val busySpans: List<SeatBusySpan> = emptyList(),
    /** 可用于快捷填入当前时段的空档（已裁掉过去/超提前窗口且满足最短时长） */
    val bookableFreeSpans: List<SeatFreeSpan> = emptyList(),
    /** 原始完整明细（含未重叠合并的每一条源站记录，用于「全部占用明细」列表原样查看） */
    val allRecords: List<SeatBusySpan> = emptyList(),
    /** 已结束的历史占用（`resvStatus & 128 != 0`），展示在时间轴底部「今日已结束」折叠参考里 */
    val finishedRecords: List<SeatBusySpan> = emptyList(),
) {
    val envelopeMinutes: Int get() = (envelopeEnd - envelopeStart).coerceAtLeast(1)
}

data class BookingWindowCheck(
    val ok: Boolean,
    val reason: String = "",
    val suggestion: String? = null,
)

object SeatOccupancyRules {
    const val DEFAULT_MAX_DURATION_MINUTES = 300
    const val DEFAULT_MIN_DURATION_MINUTES = 120
    const val DEFAULT_OPEN_START_MINUTE = 6 * 60 + 30

    fun maxDurationOf(rule: SeatRule?): Int =
        (rule?.maxResvMinutes ?: DEFAULT_MAX_DURATION_MINUTES).takeIf { it > 0 } ?: DEFAULT_MAX_DURATION_MINUTES

    fun minDurationOf(rule: SeatRule?): Int =
        (rule?.minResvMinutes ?: 0).coerceAtLeast(0)

    fun reservableDates(rule: SeatRule?, now: LocalDateTime): List<LocalDate> {
        val range = LibrarySeatRules.reservableDateRange(rule, hasOpenTimes = rule != null, now = now)
        if (range != null) {
            val days = java.time.temporal.ChronoUnit.DAYS.between(range.first, range.second).coerceIn(0, 7)
            return (0L..days).map { range.first.plusDays(it) }
        }
        return listOf(now.toLocalDate(), now.toLocalDate().plusDays(1))
    }

    fun timeline(
        seat: LibrarySeat,
        date: LocalDate,
        now: LocalDateTime,
        zone: ZoneId = ZoneId.systemDefault(),
        accountLogonName: String? = null,
    ): SeatOccupancyTimeline {
        val rule = seat.rule
        val openTimes = seat.openTimes
        val rawOpen = LibrarySeatRules.continuousOpenRanges(openTimes)
        val openSpans = rawOpen.map { SeatFreeSpan(it.first, it.last + 1) }
        val envStart = parseMin(seat.openStart) ?: rawOpen.firstOrNull()?.first ?: (openTimes.firstOrNull()?.startMinute ?: DEFAULT_OPEN_START_MINUTE)
        val envEnd = parseMin(seat.openEnd) ?: rawOpen.lastOrNull()?.let { it.last + 1 } ?: (openTimes.lastOrNull()?.endMinute ?: 23 * 60 + 30)
        val safeEnvEnd = if (envEnd > envStart) envEnd else envStart + 1

        val dayStartMs = date.atStartOfDay(zone).toInstant().toEpochMilli()

        data class Item(val s: Int, val e: Int, val prio: Int, val label: String, val ref: OwnBookingRef)

        val activeItems = ArrayList<Item>()
        val finishedItems = ArrayList<SeatBusySpan>()
        for (ref in seat.resvInfo) {
            val status = ref.resvStatus ?: 0
            val sMs = ref.startMillis ?: parseDateTimeMs(ref.startTime, date, zone)
            val eMs = ref.endMillis ?: parseDateTimeMs(ref.endTime, date, zone)
            if (sMs == null || eMs == null || eMs <= sMs) continue
            val s = ((sMs - dayStartMs) / 60_000L).toInt().coerceIn(0, 1440)
            val e = ((eMs - dayStartMs) / 60_000L).toInt().coerceIn(0, 1440)
            if (e <= s || e <= envStart || s >= safeEnvEnd) continue
            val cs = maxOf(s, envStart)
            val ce = minOf(e, safeEnvEnd)
            if (ce <= cs) continue
            if (status and 128 != 0) {
                finishedItems.add(SeatBusySpan(cs, ce, statusLabel(status), ref.personName, ref.loginNo, ref.topicOrNull(), isOwn(ref, accountLogonName)))
                continue
            }
            val label = statusLabel(status)
            val priority = when {
                status and 64 != 0 || status and 4 != 0 -> 4 // 使用中/已开始
                status and 2048 != 0 -> 3 // 暂离
                else -> 1 // 已预约
            }
            activeItems.add(Item(cs, ce, priority, label, ref))
        }
        activeItems.sortWith(compareBy({ it.s }, { -it.prio }))
        finishedItems.sortBy { it.startMinute }

        val allRecords = activeItems.map { item ->
            SeatBusySpan(item.s, item.e, item.label, item.ref.personName, item.ref.loginNo, item.ref.topicOrNull(), isOwn(item.ref, accountLogonName))
        }

        val merged = ArrayList<SeatBusySpan>()
        for (item in activeItems) {
            val last = merged.lastOrNull()
            if (last != null && item.s <= last.endMinute) {
                val curRank = item.ref.priorityLabelRank()
                val lastRank = last.labelPriorityRank()
                val takePerson = if (curRank >= lastRank) item.ref.personName ?: last.personName else last.personName ?: item.ref.personName
                val takeLogin = if (curRank >= lastRank) item.ref.loginNo ?: last.loginNo else last.loginNo ?: item.ref.loginNo
                val takeTopic = if (curRank >= lastRank) item.ref.topicOrNull() ?: last.topic else last.topic ?: item.ref.topicOrNull()
                val label = if (curRank >= lastRank) item.label else last.label
                merged[merged.lastIndex] = SeatBusySpan(
                    last.startMinute, maxOf(last.endMinute, item.e), label, takePerson, takeLogin,
                    takeTopic, last.isOwn || isOwn(item.ref, accountLogonName), last.mergedCount + 1,
                )
            } else {
                merged.add(SeatBusySpan(item.s, item.e, item.label, item.ref.personName, item.ref.loginNo, item.ref.topicOrNull(), isOwn(item.ref, accountLogonName)))
            }
        }

        val minDur = minDurationOf(rule)
        val step = (rule?.timeIntervalMinutes ?: 5).let { if (it in 1..60) it else 5 }
        val latestLead = rule?.latestMinutes ?: 0
        val earliestLead = rule?.earliestMinutes ?: 0

        val freeAll = ArrayList<SeatFreeSpan>()
        for (seg in openSpans) {
            var cursor = seg.startMinute
            val cuts = merged.filter { it.endMinute > cursor && it.startMinute < seg.endMinute }.sortedBy { it.startMinute }
            for (b in cuts) {
                if (b.startMinute > cursor) freeAll.add(SeatFreeSpan(cursor, minOf(b.startMinute, seg.endMinute)))
                cursor = maxOf(cursor, b.endMinute)
            }
            if (cursor < seg.endMinute) freeAll.add(SeatFreeSpan(cursor, seg.endMinute))
        }

        val today = now.toLocalDate()
        val nowMs = now.atZone(zone).toInstant().toEpochMilli()
        val earliestMs = now.plusMinutes(earliestLead.toLong()).let { dt ->
            if (earliestLead % 1440 == 0) today.plusDays(earliestLead / 1440L).atStartOfDay(zone).toInstant().toEpochMilli()
            else dt.atZone(zone).toInstant().toEpochMilli()
        }
        val latestMs = now.plusMinutes(latestLead.toLong()).let { dt ->
            if (latestLead != 0 && latestLead % 1440 == 0) today.plusDays(latestLead / 1440L).atStartOfDay(zone).toInstant().toEpochMilli()
            else dt.atZone(zone).toInstant().toEpochMilli()
        }
        val earliestBoundaryMs = when {
            date == today -> nowMs
            earliestLead % 1440 == 0 -> nowMs
            else -> maxOf(nowMs, earliestMs)
        }
        val bookable = ArrayList<SeatFreeSpan>()
        for (f in freeAll) {
            val lo = maxOf(f.startMinute, minuteOfEpoch(earliestBoundaryMs, date, zone))
            val hi = if (date == today || (latestLead != 0 && latestLead % 1440 != 0)) {
                if (dayStartMs + f.endMinute * 60_000L < latestMs) 0 else f.endMinute
            } else f.endMinute
            if (hi > lo && hi - lo >= maxOf(minDur, step)) {
                bookable.add(SeatFreeSpan(lo, hi))
            }
        }

        return SeatOccupancyTimeline(
            date = date,
            envelopeStart = envStart,
            envelopeEnd = safeEnvEnd,
            openSpans = openSpans,
            busySpans = merged,
            bookableFreeSpans = bookable,
            allRecords = allRecords,
            finishedRecords = finishedItems,
        )
    }

    private fun OwnBookingRef.priorityLabelRank(): Int {
        val s = resvStatus ?: 0
        return when {
            s and 64 != 0 || s and 4 != 0 -> 4
            s and 2048 != 0 -> 3
            else -> 1
        }
    }
    private fun OwnBookingRef.topicOrNull(): String? = title?.trim()?.takeIf { it.isNotEmpty() && it != "座位预约" && it.length <= 60 }
    private fun SeatBusySpan.labelPriorityRank(): Int = when (label) {
        "使用中", "已开始" -> 4
        "暂离中" -> 3
        else -> 1
    }
    private fun isOwn(ref: OwnBookingRef, accountLogonName: String?): Boolean =
        !accountLogonName.isNullOrBlank() && !ref.loginNo.isNullOrBlank() && ref.loginNo == accountLogonName

    /**
     * 把门户 `SeatRule` 整理成可上送给定时服务器的规则快照（只含数值时长、分钟窗口与排程提前量，不含个人数据）。
     */
    fun ruleSnapshotOf(rule: SeatRule?, openTimes: List<LibraryOpenRange>): Map<String, Int>? {
        if (rule == null) return null
        val ranges = LibrarySeatRules.continuousOpenRanges(openTimes)
        val snap = LinkedHashMap<String, Int>()
        rule.minResvMinutes?.takeIf { it > 0 }?.let { snap["minDurationMin"] = it }
        rule.maxResvMinutes?.takeIf { it > 0 }?.let { snap["maxDurationMin"] = it }
        rule.latestMinutes?.takeIf { it >= 0 }?.let { snap["latestMinutes"] = it }
        rule.earliestMinutes?.takeIf { it >= 0 }?.let { snap["earliestMinutes"] = it }
        rule.timeIntervalMinutes?.takeIf { it > 0 }?.let { snap["timeIntervalMin"] = it }
        val openStart = ranges.firstOrNull()?.first ?: DEFAULT_OPEN_START_MINUTE
        val openEnd = ranges.lastOrNull()?.let { it.last + 1 } ?: (23 * 60 + 30)
        if (openEnd > openStart) {
            snap["openStartMinute"] = openStart
            snap["openEndMinute"] = openEnd
        }
        return snap.takeIf { it.isNotEmpty() }
    }

    /** 门户放出新名额时刻（开馆前 1 分钟，默认 06:29）对应的分钟数。 */
    fun releaseRunMinuteOf(rule: SeatRule?, openTimes: List<LibraryOpenRange> = emptyList()): Int {
        val start = LibrarySeatRules.continuousOpenRanges(openTimes).firstOrNull()?.first ?: DEFAULT_OPEN_START_MINUTE
        return (start - 1).coerceIn(0, 1439)
    }

    /**
     * 校验一个预约时段在「指定执行时刻 runLocalDateTime 时刻的门户规则」下是否合法。
     *
     * 定时抢座与立即预约受同一套门户规则约束（放号提前窗口 latest/earliest、最短/最长时长、开放时段）：
     * 立即预约传 `runLocalDateTime = null`（以 now 为锚点）；定时任务传它计划实际发起预约的时刻，
     * 未来日期若在「放号日前一日 06:29」触发，届时锚点已是放号窗口内，因此今/明之外的日期也能合法通过——
     * 但时长超限（如 >5h 或 <2h）、早于开馆、晚于闭馆等门户硬规则一律拦截，绝不靠乱填参数碰运气。
     */
    fun checkPlan(
        rule: SeatRule?,
        openTimes: List<LibraryOpenRange>,
        date: LocalDate,
        beginMinute: Int,
        endMinute: Int,
        now: LocalDateTime,
        runLocalDateTime: LocalDateTime? = null,
        checkReleaseWindow: Boolean = true,
    ): BookingWindowCheck {
        if (beginMinute !in 0..1439 || endMinute !in 0..1439 || endMinute <= beginMinute) {
            return BookingWindowCheck(false, "结束时间必须晚于开始时间")
        }
        val maxDur = maxDurationOf(rule)
        val minDur = minDurationOf(rule)
        val duration = endMinute - beginMinute
        if (maxDur > 0 && duration > maxDur) {
            val h = maxDur / 60
            val m = maxDur % 60
            val label = if (m == 0) "${h} 小时" else "${maxDur} 分钟"
            return BookingWindowCheck(false, "门户规则单次预约最长 $label（${maxDur} 分钟），当前选了 $duration 分钟，请缩短结束时间")
        }
        if (minDur > 0 && duration < minDur) {
            return BookingWindowCheck(false, "一次预约最短 $minDur 分钟（门户规则），当前只有 $duration 分钟")
        }

        val anchorNow = runLocalDateTime ?: now
        if (checkReleaseWindow) {
            val allowedDates = reservableDates(rule, anchorNow)
            if (date !in allowedDates) {
                val first = allowedDates.firstOrNull()?.let { "${it.monthValue}月${it.dayOfMonth}日" } ?: "今天"
                val last = allowedDates.lastOrNull()?.let { "${it.monthValue}月${it.dayOfMonth}日" } ?: "明天"
                val execHint = if (runLocalDateTime != null) "定时执行时刻" else "当前"
                val releaseOpen = LibrarySeatRules.hhmmToMinutes(openTimes.firstOrNull()?.openStartTime) ?: DEFAULT_OPEN_START_MINUTE
                val releaseText = fmtMin(releaseOpen)
                return BookingWindowCheck(
                    false,
                    "门户${execHint}只开放预约「${first}–${last}」（每天 $releaseText 放出新一天名额），在执行时刻尚不能预约 ${date.monthValue}/${date.dayOfMonth}",
                    suggestion = "可把执行时刻排在放号日开始前（默认 ${releaseText} 前 1 分钟）并选择届时已放号的日期，未放号时服务器也会等到放号窗口再执行",
                )
            }
        }

        val segs = LibrarySeatRules.continuousOpenRanges(openTimes)
        if (segs.isNotEmpty()) {
            val insideOne = segs.any { seg -> beginMinute >= seg.first && endMinute <= seg.last + 1 }
            if (!insideOne) {
                val openText = segs.joinToString("、") { "${fmtMin(it.first)}–${fmtMin(it.last + 1)}" }
                return BookingWindowCheck(false, "预约时段需完整落在开放时间内（$openText）")
            }
        }

        val begin = date.atTime(beginMinute / 60, beginMinute % 60)
        if (runLocalDateTime != null) {
            if (runLocalDateTime.isBefore(now.minusMinutes(1))) {
                return BookingWindowCheck(false, "定时执行时间不能早于当前时间")
            }
            if (!runLocalDateTime.isBefore(begin)) {
                return BookingWindowCheck(false, "定时执行时刻必须早于预约开始时间（建议设在放号时刻前几分钟，系统会在放号前上线守候）")
            }
        } else if (!begin.isAfter(now)) {
            return BookingWindowCheck(false, "预约开始时间需晚于当前时间")
        }
        return BookingWindowCheck(true)
    }

    fun fmtMin(minute: Int): String {
        val m = minute.coerceIn(0, 1439)
        return String.format(java.util.Locale.ROOT, "%02d:%02d", m / 60, m % 60)
    }

    private fun parseMin(text: String?): Int? = LibrarySeatRules.hhmmToMinutes(text)

    private fun parseDateTimeMs(text: String?, date: LocalDate, zone: ZoneId): Long? {
        val p = text?.trim().orEmpty()
        if (p.isBlank()) return null
        val minute = if (p.matches(Regex("\\d{1,2}:\\d{2}(:\\d{2})?"))) parseMin(p) else null
        return if (minute != null) date.atStartOfDay(zone).plusMinutes(minute.toLong()).toInstant().toEpochMilli() else null
    }

    private fun minuteOfEpoch(epochMs: Long, date: LocalDate, zone: ZoneId): Int {
        val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
        return ((epochMs - dayStart) / 60_000L).toInt().coerceIn(0, 1439)
    }

    private fun statusLabel(status: Int): String = when {
        status and 2048 != 0 -> "暂离中"
        status and 64 != 0 -> "使用中"
        status and 128 != 0 -> "已结束"
        else -> "已预约"
    }
}
