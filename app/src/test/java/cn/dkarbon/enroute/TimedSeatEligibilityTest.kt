package cn.dkarbon.enroute

import cn.dkarbon.enroute.library.LibrarySeat
import cn.dkarbon.enroute.library.RemotePlanCheck
import cn.dkarbon.enroute.library.RemoteSeatPlanning
import cn.dkarbon.enroute.library.SeatMapTone
import cn.dkarbon.enroute.library.SeatRule
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimedSeatEligibilityTest {
    private val rule = SeatRule(ruleId = 88001L)

    @Test
    fun prereleaseGrayToneStillAllowsTimedPreselectionWhenRuleExists() {
        // 大后天尚未放号，按当前时间规则评估成 UNAVAILABLE 并写入 mapToneOverride；
        // 定时选座仍必须可预点，不能被「当前不可约」误判成「座位不开放」。
        val seat = LibrarySeat(
            id = 100489511L,
            label = "2A001",
            devSn = "001",
            devName = "2A001",
            rawStatus = "1",
            rawOpenState = "1",
            rule = rule,
            mapToneOverride = SeatMapTone.UNAVAILABLE,
        )
        assertTrue("未到放号时间的座位必须可预点定时候选", seat.timedCandidateEligible)
        assertFalse("现场立即可约资格不应被放宽", seat.candidateSelectable)
    }

    @Test
    fun onSiteOnlyOrMissingRuleOrDisabledSeatIsExcludedFromTimedPlan() {
        val onSite = LibrarySeat(
            id = 1L, label = "1", devSn = "1", devName = "1", rawStatus = "1",
            onlyView = true, rule = rule,
        )
        val noRule = LibrarySeat(
            id = 2L, label = "2", devSn = "2", devName = "2", rawStatus = "1",
            rule = null, rawRuleId = null,
        )
        val closed = LibrarySeat(
            id = 3L, label = "3", devSn = "3", devName = "3", rawStatus = "关闭",
            rule = rule,
        )
        assertFalse(onSite.timedCandidateEligible)
        assertFalse(noRule.timedCandidateEligible)
        assertFalse(closed.timedCandidateEligible)
    }

    @Test
    fun candidateCountAboveServerLimitIsRejectedWithClearMessage() {
        val now = LocalDateTime.of(2026, 12, 25, 20, 30)
        val zone = ZoneId.of("Asia/Shanghai")
        val tomorrow = LocalDate.of(2026, 12, 26)
        val ids = (1L..13L).toList()
        val tooMany = RemoteSeatPlanning.validate(
            areaId = 100489476L,
            candidateSeatIds = ids,
            date = tomorrow,
            beginMinutes = 14 * 60,
            endMinutes = 16 * 60,
            runDate = LocalDate.of(2026, 12, 25),
            runMinutes = 21 * 60,
            now = now,
            zone = zone,
        )
        assertTrue(tooMany is RemotePlanCheck.Invalid)
        assertTrue((tooMany as RemotePlanCheck.Invalid).message.contains("12"))

        // 晚间 23:00–23:59 合法，不超出 0..1439；24:00 (1440) 仍拒绝
        assertTrue(
            RemoteSeatPlanning.validate(
                100489476L, listOf(11L, 12L), tomorrow, 23 * 60, 23 * 60 + 59,
                LocalDate.of(2026, 12, 25), 21 * 60, now, zone,
            ) is RemotePlanCheck.Ready,
        )
        assertEquals(
            "时段或执行时刻超出一天范围",
            (RemoteSeatPlanning.validate(
                100489476L, listOf(11L), tomorrow, 23 * 60, 1440,
                LocalDate.of(2026, 12, 25), 21 * 60, now, zone,
            ) as RemotePlanCheck.Invalid).message,
        )
    }
}
