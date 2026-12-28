package cn.dkarbon.enroute

import cn.dkarbon.enroute.library.SeatBundleComposer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 2026-12-28 主人定稿边界（修正版）：
 * - 定时抢座与立即预约一样受门户放号窗口（今/明、每天 06:30 放号）与单次 2–5 小时规则约束；
 * - 服务器是受委托方：未来目标日期自动对齐到「它在放号窗口内放出那一天」的放号前 06:29 执行，时长超限在客户端与服务端双重拦截；
 * - 同一波内多时段兜底、座位多选前成后即停。
 */
class SeatBundleComposerTest {
    private val now = LocalDateTime.of(2026, 12, 28, 20, 0) // 周一晚上 20:00
    private val portalRule = cn.dkarbon.enroute.library.SeatRule(
        ruleId = 1L, earliestMinutes = 1440, latestMinutes = 0,
        minResvMinutes = 120, maxResvMinutes = 300, timeIntervalMinutes = 5,
    )
    private val portalOpenTimes = listOf(cn.dkarbon.enroute.library.LibraryOpenRange("06:30", "23:30"))

    @Test
    fun `多选未来日期自动对齐各自放号日 06_29 执行且时段须符合门户时长`() {
        // 门户 latest=0/earliest=1440：今天 06:30 放今天+明天，每天只往前多放 1 天（放出后天）
        // 因此目标日 d 的放号日是 d-1 天（targetDate - earliestDays(1)），当天 06:29 执行时在放号窗口内（今天+明天 = d-1 与 d）
        // 选周五 2027-01-01、周六 2027-01-02、下周一 2027-01-04
        val d1 = LocalDate.of(2027, 1, 1)
        val d2 = LocalDate.of(2027, 1, 2)
        val d3 = LocalDate.of(2027, 1, 4)
        val b = SeatBundleComposer.composeOnce(
            dates = listOf(d3, d2, d1), // 故意乱序传入，验证自动按时间排
            slots = listOf(8 * 60 to 12 * 60, 13 * 60 to 18 * 60),
            now = now,
        )
        // 3 个日期 × 2 个时段 = 6 个组合，但因为同一天的 2 个时段 runAt 相同，合并为 3 个波次！
        assertEquals(6, b.itemCount)
        assertEquals(3, b.waveCount)
        assertNull(SeatBundleComposer.validateBundle(b, now))

        val distinctRuns = b.items.distinctBy { it.runAt }.map { it.runAt }
        assertEquals(LocalDateTime.of(2026, 12, 31, 6, 29), distinctRuns[0])
        assertEquals(LocalDateTime.of(2027, 1, 1, 6, 29), distinctRuns[1])
        assertEquals(LocalDateTime.of(2027, 1, 3, 6, 29), distinctRuns[2])
        // 每个波次内部时段按先后顺序排列
        val wave0 = b.items.filter { it.runAt == distinctRuns[0] }
        assertEquals(2, wave0.size)
        assertEquals(8 * 60, wave0[0].beginMinutes)
        assertEquals(13 * 60, wave0[1].beginMinutes)

        // 携带门户规则校验：4h 时段（240 分钟）符合 120–300 规则 -> 通过
        assertNull(SeatBundleComposer.validateBundle(b, now, portalRule, portalOpenTimes))
        // 超 5h 时段（如 08:00–14:00 = 360 分钟）-> validateBundle 拒绝
        val over = SeatBundleComposer.composeOnce(listOf(LocalDate.of(2027, 1, 1)), listOf(8 * 60 to 14 * 60), now)
        assertNotNull(SeatBundleComposer.validateBundle(over, now, portalRule, portalOpenTimes))
        // 不足 2h 时段（如 08:00–09:30 = 90 分钟）-> validateBundle 拒绝
        val under = SeatBundleComposer.composeOnce(listOf(LocalDate.of(2027, 1, 1)), listOf(8 * 60 to 9 * 60 + 30), now)
        assertNotNull(SeatBundleComposer.validateBundle(under, now, portalRule, portalOpenTimes))
        // 执行时刻设在非放号窗口内（今天 23:00 执行去约后天 1/1，后天在 12/30 06:30 才放号）-> 放号窗口校验拒绝
        val earlyRun = b.copy(items = b.items.map { it.copy(runAt = LocalDateTime.of(2026, 12, 28, 23, 0)) })
        assertNotNull(SeatBundleComposer.validateBundle(earlyRun, now, portalRule, portalOpenTimes))
    }

    @Test
    fun `用户开启自定义统一执行时刻则按指定时刻生成`() {
        val b = SeatBundleComposer.composeOnce(
            dates = listOf(LocalDate.of(2026, 12, 30)),
            slots = listOf(9 * 60 to 13 * 60),
            now = now,
            customRunTimeMinute = 7 * 60 + 45,
        )
        assertEquals(LocalDateTime.of(2026, 12, 29, 7, 45), b.items[0].runAt)
    }

    @Test
    fun `周期模式按周几与每月几号生成下一期且闰年小月自动跳过不存在的日期`() {
        // 每周六(6)和周日(7)
        val w = SeatBundleComposer.composeRepeat(
            kind = "weekly", weekdays = setOf(7, 6), monthDays = emptySet(),
            slots = listOf(8 * 60 to 12 * 60), now = now, periods = 4,
        )
        assertEquals("repeat", w.mode)
        // 防预展开重叠 bug：多选周六+周日时只生成最近 1 个周六和最近 1 个周日两个初始波次，后续由服务端各自顺延
        assertEquals(2, w.itemCount)
        assertEquals(2, w.waveCount)
        val targets = w.items.map { it.date }
        assertEquals(listOf(LocalDate.of(2027, 1, 2), LocalDate.of(2027, 1, 3)), targets)
        assertNull(SeatBundleComposer.validateBundle(w, now))

        // 每月 30 和 31 号：2 月 31 号必须跳过，绝不出 2027-02-31（不存在的日期）
        val next31 = SeatBundleComposer.nextPeriodicTargetDate(LocalDate.of(2027, 1, 31), "monthly", emptySet(), setOf(31))
        assertEquals(LocalDate.of(2027, 3, 31), next31)

        // 当月还有命中日则取当月（inclusive = true）
        val todayPick = SeatBundleComposer.nextPeriodicTargetDate(LocalDate.of(2027, 1, 15), "monthly", emptySet(), setOf(15), inclusive = true)
        assertEquals(LocalDate.of(2027, 1, 15), todayPick)
    }

    @Test
    fun `校验拦截超 45 天执行排程与过去日期`() {
        val far = SeatBundleComposer.composeOnce(
            dates = listOf(now.toLocalDate().plusDays(50)),
            slots = listOf(8 * 60 to 12 * 60),
            now = now,
        )
        // runAt 是目标前一日，距离 now 49 天，超过 45 天窗口
        assertNotNull(SeatBundleComposer.validateBundle(far, now))

        // 过去日期自动过滤后不剩下任何目标 -> 报错提示选日期
        val past = SeatBundleComposer.composeOnce(
            dates = listOf(now.toLocalDate().minusDays(3)),
            slots = listOf(8 * 60 to 12 * 60),
            now = now,
        )
        assertNotNull(SeatBundleComposer.validateBundle(past, now))
    }

    @Test
    fun `晚上选今天作为定时目标时自动顺延到现在加两分钟而不是落在过去`() {
        val tonight = LocalDateTime.of(2026, 12, 28, 20, 0)
        val b = SeatBundleComposer.composeOnce(
            dates = listOf(LocalDate.of(2026, 12, 28)),
            slots = listOf(20 * 60 + 30 to 23 * 60), // 20:30-23:00 今晚
            now = tonight,
        )
        assertEquals(tonight.plusMinutes(2), b.items[0].runAt)
        assertNull(SeatBundleComposer.validateBundle(b, tonight))
    }

    @Test
    fun `runs JSON 带 roomId 与 repeat 字段且可直接序列化`() {
        val w = SeatBundleComposer.composeRepeat(
            kind = "weekly", weekdays = setOf(6), monthDays = emptySet(),
            slots = listOf(8 * 60 to 12 * 60), now = now, periods = 2,
        )
        val arr = w.toRunsJson(100489476L, listOf(100489511L, 100489512L))
        assertEquals(1, arr.size) // 单选周六只生成 1 个初始周次，后续由服务端滚动
        val str = arr.toString()
        assertTrue(str.contains("\"roomId\":100489476"))
        assertTrue(str.contains("\"bundleMode\"").not()) // bundleMode 在外层 createBundle 传
        assertTrue(str.contains("repeat"))
    }
}
