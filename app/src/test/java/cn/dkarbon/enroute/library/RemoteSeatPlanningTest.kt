package cn.dkarbon.enroute.library

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteSeatPlanningTest {
    private val now = LocalDateTime.of(2026, 12, 22, 10, 0)
    private val zone = ZoneId.of("Asia/Shanghai")
    private val day = LocalDate.of(2026, 12, 23)

    private fun valid(
        areaId: Long? = 100489476L,
        ids: List<Long> = listOf(100489511L, 100489512L),
        begin: Int = 14 * 60,
        end: Int = 16 * 60,
        date: LocalDate = day,
        runDate: LocalDate = day,
        runMinutes: Int = 13 * 60 + 55,
    ) = RemoteSeatPlanning.validate(areaId, ids, date, begin, end, runDate, runMinutes, now, zone)

    @Test
    fun buildsPlanWithRealSelectionOrderAndFullTimestamps() {
        val checked = valid()
        assertTrue(checked is RemotePlanCheck.Ready)
        val plan = (checked as RemotePlanCheck.Ready).plan
        assertEquals(100489476L, plan.roomId)
        assertEquals("20261223", plan.date)
        assertEquals("2026-12-23 14:00:00", plan.beginTime)
        assertEquals("2026-12-23 16:00:00", plan.endTime)
        assertEquals(listOf(100489511L, 100489512L), plan.candidateDevIds)
        assertEquals(
            LocalDateTime.of(2026, 12, 23, 13, 55).atZone(zone).toInstant().toEpochMilli(),
            plan.runAt,
        )
    }

    @Test
    fun requiresAreaAndDistinctPositiveCandidates() {
        assertEquals("请先选择场馆区域", (valid(areaId = null) as RemotePlanCheck.Invalid).message)
        assertEquals("请先选择场馆区域", (valid(areaId = 0L) as RemotePlanCheck.Invalid).message)
        assertEquals("请先在座位图中选择至少一个候选", (valid(ids = emptyList()) as RemotePlanCheck.Invalid).message)
        assertTrue((valid(ids = listOf(1L, 1L)) as RemotePlanCheck.Invalid).message.contains("重复"))
        assertTrue((valid(ids = listOf(0L)) as RemotePlanCheck.Invalid).message.contains("无效"))
        assertTrue((valid(ids = listOf(-5L)) as RemotePlanCheck.Invalid).message.contains("无效"))
    }

    @Test
    fun rejectsPastOrReversedBookingInterval() {
        assertEquals(
            "预约开始时间已经过去，请先调整预约时段",
            (valid(begin = 10 * 60, end = 12 * 60, date = now.toLocalDate(), runDate = now.toLocalDate(), runMinutes = 11 * 60 + 50) as RemotePlanCheck.Invalid).message,
        )
        assertEquals("预约结束时间必须晚于开始时间", (valid(begin = 16 * 60, end = 14 * 60) as RemotePlanCheck.Invalid).message)
        assertEquals("预约结束时间必须晚于开始时间", (valid(begin = 14 * 60, end = 14 * 60) as RemotePlanCheck.Invalid).message)
        assertEquals("时段或执行时刻超出一天范围", (valid(end = 1440) as RemotePlanCheck.Invalid).message)
        assertEquals("时段或执行时刻超出一天范围", (valid(runMinutes = -1) as RemotePlanCheck.Invalid).message)
    }

    @Test
    fun executionMustBeFutureBoundedAndBeforeBookingEnds() {
        assertEquals("定时执行时间必须晚于当前时间", (valid(runDate = LocalDate.of(2026, 12, 22), runMinutes = 9 * 60) as RemotePlanCheck.Invalid).message)
        assertEquals("定时执行时间必须晚于当前时间", (valid(runDate = now.toLocalDate(), runMinutes = 10 * 60) as RemotePlanCheck.Invalid).message)
        assertEquals("定时执行时间最多可设在七天内", (valid(runDate = LocalDate.of(2026, 12, 30), runMinutes = 9 * 60) as RemotePlanCheck.Invalid).message)
        assertEquals("定时执行时间必须早于预约结束时间", (valid(runMinutes = 16 * 60) as RemotePlanCheck.Invalid).message)
        // One second-concept boundary: 15:59 is allowed, same-minute end is not.
        assertTrue(valid(runMinutes = 15 * 60 + 59) is RemotePlanCheck.Ready)
        // Exactly seven days later is allowed by "最多七天内".
        assertTrue(
            valid(runDate = now.toLocalDate().plusDays(7), date = now.toLocalDate().plusDays(7), runMinutes = 10 * 60) is RemotePlanCheck.Ready,
        )
        // Booking date must itself be future even if execution time is future.
        assertTrue(valid(begin = 14 * 60, end = 16 * 60, runDate = day, runMinutes = 13 * 60) is RemotePlanCheck.Ready)
    }

    @Test
    fun secondsAndZoneConversionAreExplicit() {
        val before = valid(runDate = LocalDate.of(2026, 12, 22), runMinutes = 23 * 60 + 59)
        assertTrue(before is RemotePlanCheck.Ready)
        val plan = (before as RemotePlanCheck.Ready).plan
        assertEquals(
            LocalDateTime.of(2026, 12, 22, 23, 59).atZone(zone).toInstant().toEpochMilli(),
            plan.runAt,
        )
        val utc = RemoteSeatPlanning.validate(
            1L, listOf(2L), day, 14 * 60, 23 * 60 + 59,
            LocalDate.of(2026, 12, 22), 23 * 60 + 59, now, ZoneId.of("UTC"),
        ) as RemotePlanCheck.Ready
        assertEquals(
            LocalDateTime.of(2026, 12, 22, 23, 59).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli(),
            utc.plan.runAt,
        )
        assertFalse(utc.plan.runAt == plan.runAt)
    }
}
