package cn.dkarbon.enroute.widget

import cn.dkarbon.enroute.data.Course
import cn.dkarbon.enroute.data.Timetable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** 「霜青」课表小组件的显示口径；只测纯 JVM 模型，不依赖 Android / 启动器。 */
class WidgetPlannerTest {

    private val tuesdayMorning = LocalDateTime.of(2026, 11, 10, 8, 30) // 周二，第 10 周

    private fun course(
        name: String,
        weekday: Int = 2,
        sections: List<Int>,
        weeks: List<Int> = (1..16).toList(),
        room: String = "主校 / 606",
        teacher: String = "张老师",
    ) = Course(
        name = name,
        teacher = teacher,
        weeks = weeks,
        weekday = weekday,
        sections = sections,
        room = room,
    )

    private fun tt(vararg c: Course) = Timetable(courses = c.toList())

    @Test
    fun `没有本机课表时不补造课程并显示未载入`() {
        val m = WidgetPlanner.build(null, tuesdayMorning, week = 10, summer = false)

        assertEquals(WidgetState.NoTimetable, m.state)
        assertEquals("10", m.dayLabel)
        assertEquals("11月 · 周二", m.monthWeekdayLabel)
        assertEquals("第 10 周", m.weekLabel)
        assertEquals("本机缓存", m.countLabel)
        assertEquals("还未载入课表", m.bodyTitle)
        assertEquals(0, m.totalToday)
        assertTrue(m.visible.isEmpty())
        assertNull(m.currentVisibleIndex)
        assertFalse(m.accentDot)
    }

    @Test
    fun `连续大节合并为一张课格 时间从第一节开始到最后一节结束`() {
        val morning = course("高等数学", sections = listOf(1, 2, 3, 4))
        val m = WidgetPlanner.build(tt(morning), tuesdayMorning, week = 10, summer = false)

        assertEquals(WidgetState.Classes, m.state)
        assertEquals(1, m.totalToday)
        assertEquals("今日 1 节", m.countLabel)
        assertTrue(m.accentDot)
        assertEquals(1, m.visible.size)
        val card = m.visible.single()
        assertEquals("高等数学", card.name)
        assertEquals("08:00", card.startLabel)
        assertEquals("11:40", card.endLabel)
        assertEquals("主校606", card.room)
        assertEquals(0, m.currentVisibleIndex)
    }

    @Test
    fun `同一门课不连续的大节不合并`() {
        val separated = course("普通物理", sections = listOf(1, 2, 7, 8))
        val m = WidgetPlanner.build(tt(separated), tuesdayMorning, week = 10, summer = false)

        assertEquals(2, m.totalToday)
        assertEquals(listOf("08:00" to "09:40", "15:30" to "17:10"), m.visible.map { it.startLabel to it.endLabel })
        assertEquals(0, m.currentVisibleIndex)
    }

    @Test
    fun `同名但教师或地点不同的课不合并`() {
        val a = course("大学英语", sections = listOf(1, 2), room = "一教 / 204", teacher = "李老师")
        val b = course("大学英语", sections = listOf(3, 4), room = "一教 / 204", teacher = "王老师")
        val c = course("大学英语", sections = listOf(3, 4), room = "二教 / 101", teacher = "李老师")
        val m = WidgetPlanner.build(tt(a, b, c), tuesdayMorning, week = 10, summer = false)

        assertEquals(3, m.totalToday)
        assertEquals(3, m.visible.size)
        assertTrue(m.visible[0].course == a)
        assertTrue(m.visible[1].course == b)
        assertTrue(m.visible[2].course == c)
    }

    @Test
    fun `课程名或地点缺失时明确说暂缺`() {
        val blank = course(name = "  ", sections = listOf(1, 2), room = "")
        val m = WidgetPlanner.build(tt(blank), tuesdayMorning, week = 10, summer = false)

        assertEquals("课程名暂缺", m.visible.single().name)
        assertEquals("地点暂缺", m.visible.single().room)
    }

    @Test
    fun `今天无课但本周其他日有课显示今日无课`() {
        val thursday = course("植物生理学", weekday = 4, sections = listOf(3, 4))
        val m = WidgetPlanner.build(tt(thursday), tuesdayMorning, week = 10, summer = false)

        assertEquals(WidgetState.TodayEmpty, m.state)
        assertEquals("今日无课", m.bodyTitle)
        assertEquals("今日 0 节", m.countLabel)
        assertEquals(0, m.totalToday)
        assertTrue(m.visible.isEmpty())
        assertNull(m.currentVisibleIndex)
        assertFalse(m.accentDot)
    }

    @Test
    fun `本周整周无排课显示本周无课`() {
        val otherWeek = course("植物生理学", weekday = 4, sections = listOf(3, 4), weeks = listOf(3, 4))
        val m = WidgetPlanner.build(tt(otherWeek), tuesdayMorning, week = 10, summer = false)

        assertEquals(WidgetState.WeekEmpty, m.state)
        assertEquals("本周无课", m.bodyTitle)
        assertEquals("今日 0 节", m.countLabel)
        assertTrue(m.visible.isEmpty())
        assertFalse(m.accentDot)
    }

    @Test
    fun `完全没有课程的课表属于本周无课而不是未载入`() {
        val m = WidgetPlanner.build(tt(), tuesdayMorning, week = 10, summer = false)
        assertEquals(WidgetState.WeekEmpty, m.state)
    }

    @Test
    fun `周次未校准不猜周数 沿用不过滤口径并明确待校准`() {
        val oddWeek = course("单周课", sections = listOf(3, 4), weeks = listOf(1, 3, 5, 7))
        val m = WidgetPlanner.build(tt(oddWeek), tuesdayMorning, week = null, summer = false)

        assertEquals(WidgetState.Classes, m.state)
        assertEquals("周次暂缺", m.weekLabel)
        assertEquals("周次待校准", m.countLabel)
        assertFalse(m.accentDot)
        assertEquals(1, m.visible.size)
        assertEquals("单周课", m.visible.single().name)
    }

    @Test
    fun `夏季作息下午课格顺延半小时`() {
        val afternoon = course("有机化学", sections = listOf(5, 6))
        val may = LocalDateTime.of(2026, 5, 12, 14, 10) // 周二

        val winter = WidgetPlanner.build(tt(afternoon), tuesdayMorning, week = 10, summer = false).visible.single()
        val summer = WidgetPlanner.build(tt(afternoon), may, week = 10, summer = true).visible.single()

        assertEquals("13:30", winter.startLabel)
        assertEquals("15:10", winter.endLabel)
        assertEquals("14:00", summer.startLabel)
        assertEquals("15:40", summer.endLabel)
    }

    @Test
    fun `正在上的第一节高亮 其余课格不高亮`() {
        val a = course("高等数学", sections = listOf(1, 2))
        val b = course("大学英语", sections = listOf(3, 4))
        val c = course("植物生理学", sections = listOf(5, 6))

        val during = WidgetPlanner.build(tt(a, b, c), LocalDateTime.of(2026, 11, 10, 10, 15), 10, false)
        assertEquals(listOf("高等数学", "大学英语", "植物生理学"), during.visible.map { it.name })
        assertEquals(1, during.currentVisibleIndex)

        // 09:40 恰好下课：当前课不包含结束时刻，焦点转向 10:00 的下一节。
        val boundary = WidgetPlanner.build(tt(a, b, c), LocalDateTime.of(2026, 11, 10, 9, 40), 10, false)
        assertNull(boundary.currentVisibleIndex)
        assertEquals(3, boundary.visible.size)

        // 10:00 恰好上课：包含开始时刻。
        val start = WidgetPlanner.build(tt(a, b, c), LocalDateTime.of(2026, 11, 10, 10, 0), 10, false)
        assertEquals(1, start.currentVisibleIndex)
    }

    @Test
    fun `五节课时当前课不会被挤到第四格`() {
        val t = tt(
            course("一", sections = listOf(1, 2)),   // 08:00–09:40
            course("二", sections = listOf(3, 4)),   // 10:00–11:40
            course("三", sections = listOf(5, 6)),   // 13:30–15:10
            course("四", sections = listOf(7, 8)),   // 15:30–17:10
            course("五", sections = listOf(9, 10)),  // 18:30–20:10
        )

        val second = WidgetPlanner.build(t, LocalDateTime.of(2026, 11, 10, 10, 15), 10, false)
        assertEquals(5, second.totalToday)
        assertEquals("今日 5 节", second.countLabel)
        assertEquals(listOf("二", "三", "四"), second.visible.map { it.name })
        assertEquals(0, second.currentVisibleIndex)

        val last = WidgetPlanner.build(t, LocalDateTime.of(2026, 11, 10, 19, 0), 10, false)
        assertEquals(listOf("三", "四", "五"), last.visible.map { it.name })
        assertEquals(2, last.currentVisibleIndex)

        val gapBeforeSecond = WidgetPlanner.build(t, LocalDateTime.of(2026, 11, 10, 9, 50), 10, false)
        assertEquals(listOf("二", "三", "四"), gapBeforeSecond.visible.map { it.name })
        assertNull(gapBeforeSecond.currentVisibleIndex)

        val afterAll = WidgetPlanner.build(t, LocalDateTime.of(2026, 11, 10, 21, 0), 10, false)
        assertEquals(listOf("三", "四", "五"), afterAll.visible.map { it.name })
        assertNull(afterAll.currentVisibleIndex)
    }

    @Test
    fun `不是今天的课不混入今日课格`() {
        val today = course("高等数学", weekday = 2, sections = listOf(1, 2))
        val tomorrow = course("大学英语", weekday = 3, sections = listOf(1, 2))
        val m = WidgetPlanner.build(tt(today, tomorrow), tuesdayMorning, week = 10, summer = false)

        assertEquals(1, m.totalToday)
        assertEquals(listOf("高等数学"), m.visible.map { it.name })
    }

    @Test
    fun `较矮的桌面宿主使用紧凑霜青版式而常规高度保留原尺寸`() {
        val compact = frostMetricsForHeight(107f)
        assertTrue(compact.compact)
        assertEquals(6, compact.rootVertical)
        assertEquals(24, compact.daySize)
        assertEquals(22, compact.pillHeight)
        assertEquals(4, compact.cardVertical)
        assertEquals(11, compact.nameSize)

        val threshold = frostMetricsForHeight(132f)
        assertFalse(threshold.compact)
        assertEquals(14, threshold.rootVertical)
        assertEquals(30, threshold.daySize)
        assertEquals(27, threshold.pillHeight)
        assertEquals(8, threshold.cardVertical)
        assertEquals(12, threshold.nameSize)
    }
}
