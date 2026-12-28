package cn.dkarbon.enroute.library

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 组合/周期任务中一个「目标日期 × 起止时段」项，最终在同执行时刻的波次里作为 timeOptions 顺序兜底。 */
data class BundleSlotItem(
    val date: LocalDate,
    val beginMinutes: Int,
    val endMinutes: Int,
    /** 该项（所在波次）的定时执行时刻 */
    val runAt: LocalDateTime,
    /** 周期模式滚动到下一期时执行时刻相对目标日期的天数偏移（如 -1 表示前一日 06:29） */
    val execDayOffset: Int,
    val execMinuteOfDay: Int,
    /** 该波次自己独立的周期规则（防止多选周几/月日时混用同一个周期规则跳错日期） */
    val itemRepeatRule: Map<String, Any>? = null,
)

/** 组合任务展开结果（含人性化摘要与上送 JSON 所需的字段）。 */
data class ComposedBundle(
    val mode: String, // "once" | "repeat"
    val items: List<BundleSlotItem>,
    /** 周期重复规则（仅 mode == "repeat" 时附带，告诉服务端下一期按什么历法顺延） */
    val repeatRule: Map<String, Any>?,
) {
    val itemCount: Int get() = items.size
    /** 不同 runAt 的数量 = 服务端实际波次数 */
    val waveCount: Int get() = items.map { it.runAt }.distinct().size

    fun toRunsJson(roomId: Long, candidateIds: List<Long>): JsonArray {
        val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        return buildJsonArray {
            items.take(MAX_ITEMS).forEach { it ->
                add(buildJsonObject {
                    put("roomId", JsonPrimitive(roomId))
                    put("date", it.date.format(DateTimeFormatter.BASIC_ISO_DATE))
                    put("beginTime", it.date.atTime(it.beginMinutes / 60, it.beginMinutes % 60).format(stamp) + ":00")
                    put("endTime", it.date.atTime(it.endMinutes / 60, it.endMinutes % 60).format(stamp) + ":00")
                    put("runAt", JsonPrimitive(it.runAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()))
                    put("candidateDevIds", buildJsonArray { candidateIds.forEach { c -> add(JsonPrimitive(c)) } })
                    val repMap = it.itemRepeatRule ?: repeatRule
                    if (mode == "repeat" && repMap != null) {
                        val kind = repMap["kind"] as String
                        put("repeat", buildJsonObject {
                            put("kind", kind)
                            if (kind == "weekly") {
                                @Suppress("UNCHECKED_CAST")
                                val wds = repMap["weekdays"] as List<Int>
                                put("weekdays", buildJsonArray { wds.forEach { w -> add(JsonPrimitive(w)) } })
                            } else {
                                @Suppress("UNCHECKED_CAST")
                                val mds = repMap["monthdays"] as List<Int>
                                put("monthdays", buildJsonArray { mds.forEach { d -> add(JsonPrimitive(d)) } })
                            }
                        })
                    }
                    put("execMinuteOfDay", JsonPrimitive(it.execMinuteOfDay))
                    put("execDayOffset", JsonPrimitive(it.execDayOffset))
                })
            }
        }
    }

    companion object {
        const val MAX_ITEMS = 48
    }
}

/**
 * 定时抢座「多日期 × 多时段 × 多座位」与「周期（周几 / 每月几号）」纯函数展开器（2026-12-28）。
 *
 * 定时抢座同样受门户设定的放号窗口（earliest/latestResvTime）、单次最短/最长时长与开放时段约束：
 * - 服务器是受委托执行方：目标未来日期自动对齐到「该日在门户放号窗口内放出那一天」的放号开馆前 1 分钟执行；
 * - 若到点门户尚未放号，服务器在放号窗口内只读轮询等放号后再执行预约，不提前乱提交也不伪造成功；
 * - 同一波内多个时段互为 timeOptions 兜底（前一个时段/座位成功后面不再尝试），时长与开放时段必须合规。
 */
object SeatBundleComposer {

    /** 站点默认放号日开馆时刻（分钟）：06:30 = 390；执行预设提前 1 分钟 = 06:29（389）。 */
    const val RELEASE_OPEN_MINUTE = 6 * 60 + 30
    const val DEFAULT_RELEASE_RUN_MINUTE = RELEASE_OPEN_MINUTE - 1 // 06:29

    /**
     * 按门户 `earliestResvTime`（最大提前预约分钟数）计算目标日期的放号日，并返回放号开馆前 1 分钟的推荐执行时刻；
     * 若放号时刻已过（例如放号日当天下午才设置），顺延为「现在 + 2 分钟」（由 validateBundle 确认仍早于预约开始时间）。
     */
    fun releaseAlignedRunAt(
        targetDate: LocalDate,
        now: LocalDateTime,
        openStartMinute: Int = RELEASE_OPEN_MINUTE,
        latestMinutes: Int? = null,
        earliestMinutes: Int? = null,
        customRunTimeMinute: Int? = null,
    ): LocalDateTime {
        val leadDays = if (earliestMinutes != null && earliestMinutes > 0 && earliestMinutes % 1440 == 0) {
            (earliestMinutes / 1440).coerceIn(0, 30)
        } else 1
        val releaseDay = targetDate.minusDays(leadDays.toLong())
        val runMin = (customRunTimeMinute ?: (openStartMinute - 1)).coerceIn(0, 1439)
        val cand = releaseDay.atTime(runMin / 60, runMin % 60)
        return if (cand.isBefore(now.plusMinutes(2))) now.plusMinutes(2) else cand
    }

    /** 旧接口保留（未传提前天数规则时等价于 leadDays = 1 的放号对齐）。 */
    fun suggestedRunAt(
        targetDate: LocalDate,
        now: LocalDateTime,
        openStartMinute: Int = RELEASE_OPEN_MINUTE,
        customRunTimeMinute: Int? = null,
    ): LocalDateTime {
        val releaseDate = targetDate.minusDays(1)
        val releaseMinute = (openStartMinute - 1).coerceIn(0, 1439)
        val autoRelease = LocalDateTime.of(releaseDate, LocalTime.of(releaseMinute / 60, releaseMinute % 60))
        val cand = when {
            targetDate.isBefore(now.toLocalDate()) -> null // 过去的日期不自动执行
            customRunTimeMinute != null -> {
                // 用户指定每天执行时刻时，按该日期（或前一日放号）的时分构造
                if (targetDate == now.toLocalDate() || targetDate == now.toLocalDate().plusDays(1)) {
                    LocalDateTime.of(now.toLocalDate(), LocalTime.of(customRunTimeMinute / 60, customRunTimeMinute % 60))
                        .let { if (it.isBefore(now.plusMinutes(1))) it.plusDays(1) else it }
                } else LocalDateTime.of(releaseDate, LocalTime.of(customRunTimeMinute / 60, customRunTimeMinute % 60))
            }
            else -> autoRelease
        } ?: now.plusMinutes(2)
        // 若计算出的默认放号时刻已经过去（例如晚上预约今天剩余时段），自动顺延到「现在+2 分钟」立即执行
        return if (cand.isBefore(now.plusMinutes(2)) && !now.plusMinutes(2).toLocalDate().isAfter(targetDate)) {
            now.plusMinutes(2)
        } else cand
    }

    /** 周期规则（周几 / 每月几号）在 [fromDate] 之后（不含当天或含当天由 [inclusive] 控制）最近一个目标日期 */
    fun nextPeriodicTargetDate(
        fromDate: LocalDate,
        kind: String,
        weekdays: Set<Int>, // DayOfWeek.value：Mon=1..Sun=7
        monthDays: Set<Int>,
        inclusive: Boolean = false,
    ): LocalDate? {
        if (kind == "weekly") {
            if (weekdays.isEmpty()) return null
            val sorted = weekdays.filter { it in 1..7 }.sorted()
            for (delta in (if (inclusive) 0 else 1)..14) {
                val cand = fromDate.plusDays(delta.toLong())
                if (cand.dayOfWeek.value in sorted) return cand
            }
            return null
        }
        if (kind == "monthly") {
            if (monthDays.isEmpty()) return null
            val validDays = monthDays.filter { it in 1..31 }.sorted()
            if (validDays.isEmpty()) return null
            var ym = YearMonth.from(fromDate)
            repeat(14) {
                for (d in validDays) {
                    val maxD = ym.lengthOfMonth()
                    if (d <= maxD) { // 2 月没有 30/31 号时自动跳过，不伪造 2 月 31 日
                        val cand = ym.atDay(d)
                        if (inclusive && !cand.isBefore(fromDate)) return cand
                        if (!inclusive && cand.isAfter(fromDate)) return cand
                    }
                }
                ym = ym.plusMonths(1)
            }
            return null
        }
        return null
    }

    /**
     * 生成组合兜底任务（`once`）：多选目标日期 × 多选时段。
     * 同一目标日期下的多个时段共用「该日期对应放号时刻」（即同一次放号执行里依次兜底时段），
     * 不同日期各自生成不同执行时刻的波次；**任一波任一组合成功，后续所有波全停**。
     */
    fun composeOnce(
        dates: List<LocalDate>,
        slots: List<Pair<Int, Int>>, // (beginMinutes, endMinutes)
        now: LocalDateTime,
        customRunTimeMinute: Int? = null,
        openStartMinute: Int = RELEASE_OPEN_MINUTE,
        latestMinutes: Int? = null,
        earliestMinutes: Int? = null,
    ): ComposedBundle {
        val validDates = dates.distinct().filter { !it.isBefore(now.toLocalDate()) }.sorted().take(16)
        val validSlots = slots.filter { it.first in 0..1439 && it.second in 1..1439 && it.second > it.first }.distinct()
            .sortedWith(compareBy({ it.first }, { it.second })).take(8)
        val items = ArrayList<BundleSlotItem>()
        for (d in validDates) {
            val runAt = releaseAlignedRunAt(d, now, openStartMinute, latestMinutes, earliestMinutes, customRunTimeMinute)
            val offset = java.time.temporal.ChronoUnit.DAYS.between(d, runAt.toLocalDate()).toInt()
            val em = runAt.hour * 60 + runAt.minute
            for ((b, e) in validSlots) {
                items.add(BundleSlotItem(d, b, e, runAt, offset, em))
            }
        }
        val sorted = items.sortedWith(compareBy({ it.runAt }, { it.beginMinutes })).take(ComposedBundle.MAX_ITEMS)
        return ComposedBundle("once", sorted, null)
    }

    /**
     * 生成周期重复任务（`repeat`）：多选周几（如周六+周日）或每月几号（如 1、15 号）× 多选时段。
     *
     * 防重复触发设计（2026-12-28 修复预展开重叠 bug）：
     * 每个被选中的「周几」或「月日」只生成**最近 1 个未来目标日期**作为初始波次（其 `repeat` 字段只携带
     * 它自己那一天对应的周期约束），之后由服务端在该波执行完毕后按它自己的规则顺延到下一期——
     * 绝不预生成未来 8 期再由服务端单波顺延（否则预展开的第 2 期与服务端滚出的第 2 期会撞车重复执行）。
     * 同一周期日下的多个时段合并到同一个波次 `timeOptions` 内顺序兜底。
     */
    fun composeRepeat(
        kind: String, // "weekly" | "monthly"
        weekdays: Set<Int>,
        monthDays: Set<Int>,
        slots: List<Pair<Int, Int>>,
        now: LocalDateTime,
        customRunTimeMinute: Int? = null,
        openStartMinute: Int = RELEASE_OPEN_MINUTE,
        periods: Int = 1,
        latestMinutes: Int? = null,
        earliestMinutes: Int? = null,
    ): ComposedBundle {
        val validSlots = slots.filter { it.first in 0..1439 && it.second in 1..1439 && it.second > it.first }.distinct()
            .sortedWith(compareBy({ it.first }, { it.second })).take(8)
        val items = ArrayList<BundleSlotItem>()
        if (kind == "weekly") {
            for (wd in weekdays.filter { it in 1..7 }.sorted()) {
                val d = nextPeriodicTargetDate(now.toLocalDate(), "weekly", setOf(wd), emptySet(), inclusive = false) ?: continue
                val runAt = releaseAlignedRunAt(d, now, openStartMinute, latestMinutes, earliestMinutes, customRunTimeMinute)
                val offset = java.time.temporal.ChronoUnit.DAYS.between(d, runAt.toLocalDate()).toInt()
                val em = runAt.hour * 60 + runAt.minute
                val rule = mapOf("kind" to "weekly", "weekdays" to listOf(wd))
                for ((b, e) in validSlots) items.add(BundleSlotItem(d, b, e, runAt, offset, em, rule))
            }
        } else {
            for (md in monthDays.filter { it in 1..31 }.sorted()) {
                val d = nextPeriodicTargetDate(now.toLocalDate(), "monthly", emptySet(), setOf(md), inclusive = false) ?: continue
                val runAt = releaseAlignedRunAt(d, now, openStartMinute, latestMinutes, earliestMinutes, customRunTimeMinute)
                val offset = java.time.temporal.ChronoUnit.DAYS.between(d, runAt.toLocalDate()).toInt()
                val em = runAt.hour * 60 + runAt.minute
                val rule = mapOf("kind" to "monthly", "monthdays" to listOf(md))
                for ((b, e) in validSlots) items.add(BundleSlotItem(d, b, e, runAt, offset, em, rule))
            }
        }
        val sorted = items.sortedWith(compareBy({ it.runAt }, { it.beginMinutes })).take(ComposedBundle.MAX_ITEMS)
        val summaryRule: Map<String, Any>? = when (kind) {
            "weekly" -> mapOf("kind" to "weekly", "weekdays" to weekdays.filter { it in 1..7 }.sorted())
            else -> mapOf("kind" to "monthly", "monthdays" to monthDays.filter { it in 1..31 }.sorted())
        }
        return ComposedBundle("repeat", sorted, summaryRule)
    }

    /**
     * 校验组合展开结果合法性（与服务器 bundle_plan 同口径），返回人话错误原因或 null 表示通过。
     *
     * 定时抢座同样受门户规则约束：若传入 rule / openTimes，逐项核对单次时长上下限（如 120–300 分钟）与开放时段；
     * 执行时刻须早于该时段开始时间（未放号时服务器到点先只读等待放号窗口开启）。
     */
    fun validateBundle(
        bundle: ComposedBundle,
        now: LocalDateTime,
        rule: SeatRule? = null,
        openTimes: List<LibraryOpenRange> = emptyList(),
        openStartMinute: Int = RELEASE_OPEN_MINUTE,
    ): String? {
        if (bundle.items.isEmpty()) return "请至少选择一个未来日期/星期与至少一个预约时段"
        if (bundle.waveCount > 32) return "执行波次过多（${bundle.waveCount} 个，最多 32 个），请减少日期或调整统一执行时刻"
        if (bundle.mode == "repeat" && bundle.repeatRule == null) return "周期任务缺少周期规则"
        if (bundle.items.any { it.beginMinutes !in 0..1439 || it.endMinutes !in 1..1439 || it.endMinutes <= it.beginMinutes }) {
            return "存在起止时刻不合法的时段（结束时间必须晚于开始时间）"
        }
        if (rule != null) {
            val maxDur = SeatOccupancyRules.maxDurationOf(rule)
            val minDur = SeatOccupancyRules.minDurationOf(rule)
            for (it in bundle.items) {
                val dur = it.endMinutes - it.beginMinutes
                if (maxDur > 0 && dur > maxDur) {
                    return "时段 ${SeatOccupancyRules.fmtMin(it.beginMinutes)}–${SeatOccupancyRules.fmtMin(it.endMinutes)} 时长 $dur 分钟超过门户上限 $maxDur 分钟（${maxDur / 60} 小时）"
                }
                if (minDur > 0 && dur < minDur) {
                    return "时段 ${SeatOccupancyRules.fmtMin(it.beginMinutes)}–${SeatOccupancyRules.fmtMin(it.endMinutes)} 时长 $dur 分钟不足门户最短时长 $minDur 分钟"
                }
            }
            val segs = LibrarySeatRules.continuousOpenRanges(openTimes)
            if (segs.isNotEmpty()) {
                for (it in bundle.items) {
                    if (segs.none { seg -> it.beginMinutes >= seg.first && it.endMinutes <= seg.last + 1 }) {
                        val text = segs.joinToString("、") { seg -> "${SeatOccupancyRules.fmtMin(seg.first)}–${SeatOccupancyRules.fmtMin(seg.last + 1)}" }
                        return "时段 ${SeatOccupancyRules.fmtMin(it.beginMinutes)}–${SeatOccupancyRules.fmtMin(it.endMinutes)} 未完整落在开放时段内（$text）"
                    }
                }
            }
            val runStep = (rule.timeIntervalMinutes ?: 5).let { if (it in 1..60) it else 5 }
            for (it in bundle.items) {
                if (it.beginMinutes % runStep != 0) {
                    return "预约开始时间 ${SeatOccupancyRules.fmtMin(it.beginMinutes)} 未按门户步长 ${runStep} 分钟对齐"
                }
            }
        }
        val maxMs = now.plusDays(45).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        for (it in bundle.items) {
            val ms = it.runAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            if (ms < now.minusMinutes(1).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()) {
                return "执行时刻 ${it.runAt.toLocalDate()} 已早于当前时间，请重新选择目标日期"
            }
            if (ms > maxMs) return "执行时刻超出服务器支持的最大提前排程（45 天内）"
            if (!it.runAt.isBefore(it.date.atTime(it.beginMinutes / 60, it.beginMinutes % 60))) {
                return "执行时刻 ${it.runAt.format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))} 不早于预约开始时间（${it.date.monthValue}/${it.date.dayOfMonth} ${SeatOccupancyRules.fmtMin(it.beginMinutes)}），请调整日期或执行时刻"
            }
        }
        if (rule != null && (rule.earliestMinutes != null || rule.latestMinutes != null)) {
            for (it in bundle.items) {
                val check = SeatOccupancyRules.checkPlan(
                    rule, openTimes, it.date, it.beginMinutes, it.endMinutes, now, it.runAt, checkReleaseWindow = true,
                )
                if (!check.ok) {
                    // 自定义执行时刻可能落在非放号日；提示用户换到放号日或调整自定义时刻
                    return check.reason + "（当前执行时刻 ${it.runAt.monthValue}/${it.runAt.dayOfMonth} ${SeatOccupancyRules.fmtMin(it.runAt.hour * 60 + it.runAt.minute)}）"
                }
            }
        }
        return null
    }
}
