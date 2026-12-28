package cn.dkarbon.enroute

import cn.dkarbon.enroute.library.LibraryOpenRange
import cn.dkarbon.enroute.library.LibrarySeat
import cn.dkarbon.enroute.library.OwnBookingRef
import cn.dkarbon.enroute.library.RemotePlanCheck
import cn.dkarbon.enroute.library.RemoteSeatPlanning
import cn.dkarbon.enroute.library.SeatOccupancyRules
import cn.dkarbon.enroute.library.SeatRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 2026-12-28 校园网真实接口与官网公告核对后的规则锁：
 * - `resvRule`: minResvTime=120, maxResvTime=300, earliestResvTime=1440, latestResvTime=0, timeInterval=5
 * - 开放时段 06:30–23:30，每天 06:30 放出次日的号，可约「今天 + 明天」
 * - `resvInfo` 含 resvStatus（1027 已预约 / 1093 使用中 / 1029 已结束 + 2048 暂离）与毫秒时间戳
 */
class SeatOccupancyTimelineTest {
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val today: LocalDate = LocalDate.of(2026, 12, 28)
    private val openTimes = listOf(LibraryOpenRange("06:30", "23:30", openLimit = 1))
    private val rule = SeatRule(
        ruleId = 1L, limit = 4,
        earliestMinutes = 1440, latestMinutes = 0,
        minResvMinutes = 120, maxResvMinutes = 300,
        timeIntervalMinutes = 5, freezingMinutes = 0, cancelMinutes = 30,
    )

    private fun msAt(date: LocalDate, h: Int, m: Int): Long =
        date.atTime(h, m).atZone(zone).toInstant().toEpochMilli()

    private fun ref(sH: Int, sM: Int, eH: Int, eM: Int, status: Int, title: String? = "别人的自习主题") = OwnBookingRef(
        uuid = "secret-uuid-should-not-leak",
        resvId = 12345L,
        resvStatus = status,
        title = title,
        startMillis = msAt(today, sH, sM),
        endMillis = msAt(today, eH, eM),
    )

    private fun seat(info: List<OwnBookingRef>) = LibrarySeat(
        id = 1001L, label = "2A001", devSn = "1001", devName = "2A001",
        rawStatus = "1", rule = rule, openTimes = openTimes,
        openStart = "06:30", openEnd = "23:30", resvInfo = info,
    )

    @Test
    fun `真实规则字段解析与今明两天可约窗口`() {
        assertEquals(300, SeatOccupancyRules.maxDurationOf(rule))
        assertEquals(120, SeatOccupancyRules.minDurationOf(rule))
        val noon = LocalDateTime.of(today, java.time.LocalTime.of(12, 0))
        val dates = SeatOccupancyRules.reservableDates(rule, noon)
        assertEquals(listOf(LocalDate.of(2026, 12, 28), LocalDate.of(2026, 12, 29)), dates)

        // 早上 6:00（尚未到 06:30 开馆放号时刻）同样只有今明两天，但明日的具体起点限制由 openStart=06:30 与规则保证
        val earlyMorning = LocalDateTime.of(today, java.time.LocalTime.of(5, 30))
        assertEquals(2, SeatOccupancyRules.reservableDates(rule, earlyMorning).size)

        // 未知规则时也只给今明两天，不凭空给 7 天
        assertEquals(2, SeatOccupancyRules.reservableDates(null, noon).size)
    }

    @Test
    fun `时间轴合并未结束占用剔除已结束段且不含任何他人身份或主题字段`() {
        val s = seat(
            listOf(
                ref(8, 0, 10, 0, status = 1027),       // 已预约未开始
                ref(9, 30, 11, 30, status = 1093),     // 与上一段重叠且已签到 -> 合并并标「使用中」
                ref(13, 0, 14, 0, status = 1152),      // 已结束（1024 + 128，含 bit 128）-> 从当前占用剔除
                ref(15, 0, 16, 30, status = 1027 + 2048), // 暂离中 -> 单独段标「暂离中」
            )
        )
        val now = LocalDateTime.of(today, java.time.LocalTime.of(7, 0))
        val tl = SeatOccupancyRules.timeline(s, today, now, zone)
        assertEquals(390, tl.envelopeStart)
        assertEquals(1410, tl.envelopeEnd)
        assertEquals(2, tl.busySpans.size)
        assertEquals(480 to 690, tl.busySpans[0].startMinute to tl.busySpans[0].endMinute)
        assertEquals("使用中", tl.busySpans[0].label)
        assertEquals("暂离中", tl.busySpans[1].label)

        // 源站 trueName / logonName 原样保留在详情对象中供界面直接显示
        val namedRef = OwnBookingRef(
            uuid = "u1", resvStatus = 1093, personName = "张三", loginNo = "2024000000", title = "考研自习",
            startMillis = msAt(today, 8, 0), endMillis = msAt(today, 10, 0),
        )
        val tlNamed = SeatOccupancyRules.timeline(seat(listOf(namedRef)), today, LocalDateTime.of(today, java.time.LocalTime.of(7, 0)), zone, accountLogonName = "2024000000")
        assertEquals("张三", tlNamed.busySpans[0].personName)
        assertEquals("2024000000", tlNamed.busySpans[0].loginNo)
        assertTrue(tlNamed.busySpans[0].isOwn)

        // 空档列表：06:30–08:00（90 分钟 < 最短 120 分钟不给出快捷填入）、11:30–15:00（210 分钟，给快捷填入）、16:30–23:30
        assertTrue(tl.bookableFreeSpans.none { it.endMinute - it.startMinute < 120 })
        assertTrue(tl.bookableFreeSpans.any { it.startMinute == 690 && it.endMinute == 900 })
        assertTrue(tl.finishedRecords.isNotEmpty()) // 已结束记录单独保留在 finishedRecords 供回看
    }

    @Test
    fun `checkPlan 拦截超 5 小时、不足最短 2 小时、超出 0630-2330 和超今明窗口`() {
        val now = LocalDateTime.of(today, java.time.LocalTime.of(7, 0))
        // 正好 5 小时（08:00–13:00）且执行在 06:29 -> 通过
        val ok = SeatOccupancyRules.checkPlan(rule, openTimes, today.plusDays(1), 8 * 60, 13 * 60, now, LocalDateTime.of(today.plusDays(1), java.time.LocalTime.of(6, 29)))
        assertTrue(ok.ok)

        // 5 小时 1 分钟（305 分钟）-> 拒绝并写明上限
        val tooLong = SeatOccupancyRules.checkPlan(rule, openTimes, today.plusDays(1), 8 * 60, 13 * 60 + 5, now, LocalDateTime.of(today.plusDays(1), java.time.LocalTime.of(6, 29)))
        assertFalse(tooLong.ok)
        assertTrue(tooLong.reason.contains("5 小时"))

        // 1.5 小时 < min120 -> 拒绝
        val tooShort = SeatOccupancyRules.checkPlan(rule, openTimes, today.plusDays(1), 8 * 60, 9 * 60 + 30, now)
        assertFalse(tooShort.ok)
        assertTrue(tooShort.reason.contains("120 分钟"))

        // 06:00 开始早于 06:30 开放 -> 拒绝
        val early = SeatOccupancyRules.checkPlan(rule, openTimes, today.plusDays(1), 6 * 60, 11 * 60, now)
        assertFalse(early.ok)

        // 预约后天（超出最早提前 1440 分钟的明天窗口）-> 拒绝
        val dayAfter = SeatOccupancyRules.checkPlan(rule, openTimes, today.plusDays(2), 8 * 60, 12 * 60, now, now.plusMinutes(60))
        assertFalse(dayAfter.ok)
        assertTrue(dayAfter.reason.contains("06:30"))
    }

    @Test
    fun `定时计划同样受门户时长与放号窗口规则约束且按放号时刻执行`() {
        val now = LocalDateTime.of(today, java.time.LocalTime.of(20, 0))
        val runDate = today.plusDays(1)
        val runMin = 6 * 60 + 29
        // 6 小时时段超过门户 maxResvTime=300：即使走定时抢座也必须拒绝（服务器只是受委托方）
        val tooLong = RemoteSeatPlanning.validate(
            areaId = 100489476L, candidateSeatIds = listOf(1L),
            date = today.plusDays(1), beginMinutes = 8 * 60, endMinutes = 14 * 60,
            runDate = runDate, runMinutes = runMin, now = now, rule = rule, openTimes = openTimes,
        )
        assertTrue(tooLong is RemotePlanCheck.Invalid)

        // 未来第 10 天的合规 5 小时时段：在「明天 06:29」执行时门户只放到后天，第 10 天仍未放号 -> 拒绝该执行时刻
        val unreleasedAtRun = RemoteSeatPlanning.validate(
            areaId = 100489476L, candidateSeatIds = listOf(1L),
            date = today.plusDays(10), beginMinutes = 8 * 60, endMinutes = 13 * 60,
            runDate = runDate, runMinutes = runMin, now = now, rule = rule, openTimes = openTimes,
        )
        assertTrue(unreleasedAtRun is RemotePlanCheck.Invalid)

        // 未来第 2 天的合规 5 小时时段：排在它放号日（明天）06:29 执行 -> 合法且带规则快照
        val ok = RemoteSeatPlanning.validate(
            areaId = 100489476L, candidateSeatIds = listOf(1L),
            date = today.plusDays(2), beginMinutes = 8 * 60, endMinutes = 13 * 60,
            runDate = runDate, runMinutes = runMin, now = now, rule = rule, openTimes = openTimes,
        )
        assertTrue(ok is RemotePlanCheck.Ready)
        assertEquals(300, (ok as RemotePlanCheck.Ready).plan.ruleSnapshot?.get("maxDurationMin"))

        val badEnd = RemoteSeatPlanning.validate(
            areaId = 100489476L, candidateSeatIds = listOf(1L),
            date = today.plusDays(2), beginMinutes = 14 * 60, endMinutes = 8 * 60,
            runDate = runDate, runMinutes = runMin, now = now, rule = rule, openTimes = openTimes,
        )
        assertTrue(badEnd is RemotePlanCheck.Invalid)
    }
}
