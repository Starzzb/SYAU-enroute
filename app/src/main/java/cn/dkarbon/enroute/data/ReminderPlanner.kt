package cn.dkarbon.enroute.data

import cn.dkarbon.enroute.ui.timetable.SchoolClock
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.time.temporal.ChronoUnit
import kotlin.math.ceil

/** 一条已经算好时刻的上课提醒。闹钟、通知和单测共用同一份数据。 */
data class ReminderEvent(
    val id: String,
    val triggerAt: Long,
    val startsAt: Long,
    val name: String,
    val room: String,
    val teacher: String,
    val time: String,
    val lead: Int,
)

/**
 * 提醒时刻与时效的全部口径。纯 JVM，无 Android 依赖。
 *
 * 闹钟可以迟到（Doze、关机、厂商策略），但迟到的提醒不能把「一小时前」说成「即将上课」。
 * 因此同时带 triggerAt / startsAt：只在 [triggerAt, min(startsAt, triggerAt + 10 分钟)] 内投递。
 */
object ReminderPlanner {
    val LEADS_MIN: List<Int> = listOf(60, 30)
    const val DAYS_AHEAD = 7
    const val LATE_GRACE_MS: Long = 10 * 60 * 1000L

    fun plan(
        tt: Timetable,
        week: Int?,
        now: ZonedDateTime = ZonedDateTime.now(),
        daysAhead: Int = DAYS_AHEAD,
    ): List<ReminderEvent> {
        if (tt.courses.isEmpty()) return emptyList()
        val zone: ZoneId = now.zone
        val today = now.toLocalDate()
        val thisMonday = today.with(TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
        val nowMs = now.toInstant().toEpochMilli()
        val out = ArrayList<ReminderEvent>()

        for (dayOffset in 0 until daysAhead) {
            val date: LocalDate = today.plusDays(dayOffset.toLong())
            val weekOfDay = week?.let { w ->
                // 周次按自然周（周一到周日）递增；不能以「今天 + 每 7 天」切分，
                // 否则周日排到下周一仍会沿用旧周。
                val dateMonday = date.with(TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
                w + (ChronoUnit.DAYS.between(thisMonday, dateMonday) / 7).toInt()
            }
            val summer = SchoolClock.isSummerTime(date)
            for (slot in ScheduleMath.slotsOf(tt, date, weekOfDay, summer)) {
                val startsAt = date.atStartOfDay(zone)
                    .plusMinutes(slot.startMin.toLong())
                    .toInstant().toEpochMilli()
                for (lead in LEADS_MIN) {
                    val triggerAt = startsAt - lead * 60_000L
                    if (triggerAt < nowMs) continue
                    val id = "${date.toEpochDay()}-${slot.startMin}-$lead-" +
                        "${slot.course.name}-${slot.course.roomShort}"
                    out += ReminderEvent(
                        id = id,
                        triggerAt = triggerAt,
                        startsAt = startsAt,
                        name = slot.course.name,
                        room = slot.course.roomShort,
                        teacher = slot.course.teacher,
                        time = slot.rangeLabel,
                        lead = lead,
                    )
                }
            }
        }
        return out.sortedBy { it.triggerAt }
    }

    /** 允许略微迟到，但绝不把已开课/超出一小段宽限的旧提醒补发给用户。 */
    fun shouldDeliver(nowMs: Long, triggerAt: Long, startsAt: Long): Boolean =
        triggerAt > 0L && startsAt > triggerAt &&
            nowMs >= triggerAt &&
            nowMs < startsAt &&
            nowMs <= triggerAt + LATE_GRACE_MS

    /** 通知里按真正剩余时间写，迟到九分钟时写「51 分钟后」，不沿用排程时的 60。 */
    fun minutesRemaining(nowMs: Long, startsAt: Long): Int =
        ceil((startsAt - nowMs).coerceAtLeast(0L) / 60_000.0).toInt()
}
