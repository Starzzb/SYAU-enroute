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
 * 2026-12-28 主人定稿边界：
 * - 立即预约才受今/明与单次时长限制；
 * - 定时抢座不受此限：任意未来日期、多时段组合、周期（周几/每月几号）均可提前建；
 * - 未放号目标日自动对齐放号前一日 06:29 执行；同一波内多时段兜底、座位多选前成后即停。
 */
class SeatBundleComposerTest {
    private val now = LocalDateTime.of(2026, 12, 28, 20, 0) // 周一晚上 20:00

    @Test
    fun `多选未来日期不受今明限制且未放号自动对齐放号前一日 06_29`() {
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
