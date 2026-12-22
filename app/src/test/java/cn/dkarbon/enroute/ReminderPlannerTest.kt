package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.Course
import cn.dkarbon.enroute.data.ReminderPlanner
import cn.dkarbon.enroute.data.Timetable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** 上课提醒的排程窗口与时效口径。 */
class ReminderPlannerTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    private fun at(isoDateTime: String): ZonedDateTime =
        ZonedDateTime.of(LocalDateTime.parse(isoDateTime), zone)

    private fun tt(weekday: Int = 2, weeks: List<Int> = listOf(10)) = Timetable(
        courses = listOf(
            Course(
                name = "高等数学",
                teacher = "张老师",
                weeks = weeks,
                weekday = weekday,
                sections = listOf(1, 2),
                room = "主校 / 606",
            ),
        ),
    )

    @Test
    fun `课前 60 和 30 分钟各排一次且只保留未来触发`() {
        val events = ReminderPlanner.plan(tt(), 10, at("2026-11-10T06:50:00"), daysAhead = 1)
        assertEquals(listOf(60, 30), events.map { it.lead })
        assertEquals(at("2026-11-10T07:00:00").toInstant().toEpochMilli(), events[0].triggerAt)
        assertEquals(at("2026-11-10T07:30:00").toInstant().toEpochMilli(), events[1].triggerAt)

        // 07:00 整已经过了 60 分钟提醒的触发点，后续重排不再把它塞回来。
        val after = ReminderPlanner.plan(tt(), 10, at("2026-11-10T07:00:01"), daysAhead = 1)
        assertEquals(listOf(30), after.map { it.lead })
    }

    @Test
    fun `周日排到下周一使用下一周而不是旧周`() {
        // 2026-11-01 是周日，次日的课属于第 11 周。
        val events = ReminderPlanner.plan(
            tt(weekday = 1, weeks = listOf(11)),
            week = 10,
            now = at("2026-11-01T20:00:00"),
            daysAhead = 7,
        )
        assertEquals(2, events.size)
        assertTrue(events.all { it.startsAt == at("2026-11-02T08:00:00").toInstant().toEpochMilli() })

        val oldWeek = ReminderPlanner.plan(
            tt(weekday = 1, weeks = listOf(10)),
            week = 10,
            now = at("2026-11-01T20:00:00"),
            daysAhead = 7,
        )
        assertTrue(oldWeek.isEmpty())
    }

    @Test
    fun `迟到的闹钟只在开课前十分钟宽限内投递`() {
        val trigger = at("2026-11-10T07:00:00").toInstant().toEpochMilli()
        val starts = at("2026-11-10T08:00:00").toInstant().toEpochMilli()
        assertFalse(ReminderPlanner.shouldDeliver(trigger - 1, trigger, starts))
        assertTrue(ReminderPlanner.shouldDeliver(trigger, trigger, starts))
        assertTrue(ReminderPlanner.shouldDeliver(trigger + 10 * 60_000L, trigger, starts))
        assertFalse(ReminderPlanner.shouldDeliver(trigger + 10 * 60_000L + 1, trigger, starts))
    }

    @Test
    fun `打开 App 时绝不补发已经开课或过期的提醒`() {
        val trigger = at("2026-11-10T07:30:00").toInstant().toEpochMilli()
        val starts = at("2026-11-10T08:00:00").toInstant().toEpochMilli()
        assertFalse(ReminderPlanner.shouldDeliver(at("2026-11-10T07:45:00").toInstant().toEpochMilli(), trigger, starts))
        assertFalse(ReminderPlanner.shouldDeliver(at("2026-11-10T08:00:00").toInstant().toEpochMilli(), trigger, starts))
        assertFalse(ReminderPlanner.shouldDeliver(at("2026-11-10T09:00:00").toInstant().toEpochMilli(), trigger, starts))
        assertEquals(15, ReminderPlanner.minutesRemaining(at("2026-11-10T07:45:00").toInstant().toEpochMilli(), starts))
    }
}
