package cn.dkarbon.enroute.widget

import cn.dkarbon.enroute.data.Course
import cn.dkarbon.enroute.data.ScheduleMath
import cn.dkarbon.enroute.data.Timetable
import java.time.LocalDate
import java.time.LocalDateTime

/** 桌面课表当前该显示哪一种真实状态。 */
enum class WidgetState {
    /** 本机没有可解析的课表缓存。 */
    NoTimetable,
    /** 今天有课（周次未校准时按既有课表口径不过滤周次，并在标题处明确标注）。 */
    Classes,
    /** 今天无课，但本周其他日期仍有排课。 */
    TodayEmpty,
    /** 本周整周都没有排课。 */
    WeekEmpty,
}

/**
 * 一张课格。
 *
 * 同一门课连续的多个大节合并成一张课格，时间跨度为第一节开始到最后一节结束。
 * 只携带本机课表里已有的字段：课程名、起止时间、地点；空字段用明确的「暂缺」，不补造。
 */
data class WidgetClass(
    val course: Course,
    val startMin: Int,
    val endMin: Int,
) {
    val name: String get() = course.name.trim().ifBlank { "课程名暂缺" }
    val room: String get() = course.roomShort.ifBlank { "地点暂缺" }
    val startLabel: String get() = fmt(startMin)
    val endLabel: String get() = fmt(endMin)

    private fun fmt(minutes: Int): String = "%02d:%02d".format(minutes / 60, minutes % 60)
}

/** 「霜青」课表小组件的纯数据模型；不引用 Android，便于 JVM 单测。 */
data class WidgetModel(
    val state: WidgetState,
    val date: LocalDate,
    val dayLabel: String,
    val monthWeekdayLabel: String,
    val week: Int?,
    val weekLabel: String,
    val totalToday: Int,
    /** 最多三张课格；超过三张时窗口围绕当前课或下一节课，不把当前课藏到第四格。 */
    val visible: List<WidgetClass>,
    /** 正在上的课在 [visible] 里的下标；没有正在上的课则为 null。 */
    val currentVisibleIndex: Int?,
) {
    val countLabel: String
        get() = when (state) {
            WidgetState.NoTimetable -> "本机缓存"
            WidgetState.Classes -> if (week == null) "周次待校准" else "今日 $totalToday 节"
            WidgetState.TodayEmpty, WidgetState.WeekEmpty -> "今日 0 节"
        }

    /** 只有「今天有课且周次已校准」才点亮青瓷圆点；其余用空心环或干脆不用圆点。 */
    val accentDot: Boolean get() = state == WidgetState.Classes && week != null

    val bodyTitle: String
        get() = when (state) {
            WidgetState.NoTimetable -> "还未载入课表"
            WidgetState.TodayEmpty -> "今日无课"
            WidgetState.WeekEmpty -> "本周无课"
            WidgetState.Classes -> ""
        }

    val bodySubtitle: String
        get() = when (state) {
            WidgetState.NoTimetable -> "本机还没有可显示的课程。"
            WidgetState.TodayEmpty -> "今天没有排课，留一片空白。"
            WidgetState.WeekEmpty -> "本周没有排课安排，留一片空白。"
            WidgetState.Classes -> ""
        }
}

/**
 * 把本机课表 + 周次 + 当前时间排成小组件视图。
 *
 * 口径与 [ScheduleMath] 一致：只读本地数据；未校准周次时不猜一个周数，也不丢课程，
 * 而是显示「周次暂缺 / 周次待校准」。不联网、不触发成绩、课表或其他任何抓取。
 */
object WidgetPlanner {
    const val MAX_VISIBLE = 3

    fun build(
        timetable: Timetable?,
        now: LocalDateTime,
        week: Int?,
        summer: Boolean,
        maxVisible: Int = MAX_VISIBLE,
    ): WidgetModel {
        require(maxVisible > 0) { "maxVisible 必须大于 0" }
        val date = now.toLocalDate()
        val dayLabel = date.dayOfMonth.toString()
        val monthWeekdayLabel = "${date.monthValue}月 · ${weekdayLabel(date.dayOfWeek.value)}"
        val weekLabel = when (week) {
            null -> "周次暂缺"
            else -> "第 $week 周"
        }
        if (timetable == null) {
            return WidgetModel(
                state = WidgetState.NoTimetable,
                date = date,
                dayLabel = dayLabel,
                monthWeekdayLabel = monthWeekdayLabel,
                week = week,
                weekLabel = weekLabel,
                totalToday = 0,
                visible = emptyList(),
                currentVisibleIndex = null,
            )
        }

        val classes = group(ScheduleMath.slotsOf(timetable, date, week, summer))
        val state = when {
            classes.isNotEmpty() -> WidgetState.Classes
            hasClassAnyDayThisWeek(timetable, date, week, summer) -> WidgetState.TodayEmpty
            else -> WidgetState.WeekEmpty
        }
        val focus = focusWindow(classes, now.hour * 60 + now.minute, maxVisible)
        return WidgetModel(
            state = state,
            date = date,
            dayLabel = dayLabel,
            monthWeekdayLabel = monthWeekdayLabel,
            week = week,
            weekLabel = weekLabel,
            totalToday = classes.size,
            visible = focus.first,
            currentVisibleIndex = focus.second,
        )
    }

    private data class Draft(
        val course: Course,
        val startMin: Int,
        var endMin: Int,
        var lastBigIndex: Int,
    )

    /** 同一 Course 的连续大节合并；同一门课早晚各上一次、或不同教师/地点的同名课不合并。 */
    private fun group(slots: List<ScheduleMath.Slot>): List<WidgetClass> {
        val drafts = mutableListOf<Draft>()
        for (slot in slots) {
            val last = drafts.lastOrNull()
            if (last != null && last.course == slot.course && slot.big.index == last.lastBigIndex + 1) {
                last.endMin = slot.endMin
                last.lastBigIndex = slot.big.index
            } else {
                drafts += Draft(
                    course = slot.course,
                    startMin = slot.startMin,
                    endMin = slot.endMin,
                    lastBigIndex = slot.big.index,
                )
            }
        }
        return drafts.map { WidgetClass(it.course, it.startMin, it.endMin) }
    }

    private fun hasClassAnyDayThisWeek(
        timetable: Timetable,
        today: LocalDate,
        week: Int?,
        summer: Boolean,
    ): Boolean {
        val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
        return (0..6).any { offset ->
            val day = monday.plusDays(offset.toLong())
            ScheduleMath.slotsOf(timetable, day, week, summer).isNotEmpty()
        }
    }

    private fun focusWindow(
        classes: List<WidgetClass>,
        nowMin: Int,
        maxVisible: Int,
    ): Pair<List<WidgetClass>, Int?> {
        if (classes.isEmpty()) return emptyList<WidgetClass>() to null
        val currentIndex = classes.indexOfFirst { nowMin >= it.startMin && nowMin < it.endMin }
        val upcomingIndex = classes.indexOfFirst { it.startMin > nowMin }
        val latestStart = (classes.size - maxVisible).coerceAtLeast(0)
        val start = when {
            currentIndex >= 0 -> currentIndex.coerceAtMost(latestStart)
            upcomingIndex >= 0 -> upcomingIndex.coerceAtMost(latestStart)
            else -> latestStart
        }
        val end = minOf(classes.size, start + maxVisible)
        val visible = classes.subList(start, end)
        val currentVisible = currentIndex
            .takeIf { it in start until end }
            ?.minus(start)
        return visible to currentVisible
    }

    private fun weekdayLabel(value: Int): String = when (value) {
        1 -> "周一"
        2 -> "周二"
        3 -> "周三"
        4 -> "周四"
        5 -> "周五"
        6 -> "周六"
        else -> "周日"
    }
}
