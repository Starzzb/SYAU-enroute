package cn.dkarbon.enroute

import cn.dkarbon.enroute.library.LibrarySeat
import cn.dkarbon.enroute.library.SeatCoordinate
import cn.dkarbon.enroute.library.SeatMapTone
import cn.dkarbon.enroute.ui.user.recommendLibrarySeats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「帮我挑空座」纯算法测试：只挑 candidateSelectable 为 true 的真实可约座位，且前中后段分散。
 */
class LibrarySeatRecommendTest {

    private fun fakeSeat(id: Long, tone: SeatMapTone, x: Double, y: Double): LibrarySeat = LibrarySeat(
        id = id,
        label = "A$id",
        devSn = "sn$id",
        devName = "A$id",
        rawStatus = "",
        mapToneOverride = tone,
        coordinate = SeatCoordinate(x, y),
    )

    @Test
    fun neverPicksOccupiedOrUnavailableSeats() {
        val seats = buildList {
            for (i in 1..30) add(fakeSeat(i.toLong(), SeatMapTone.OCCUPIED_HINT, (i % 10) * 10.0, 50.0))
            add(fakeSeat(101L, SeatMapTone.UNAVAILABLE, 10.0, 10.0))
            add(fakeSeat(102L, SeatMapTone.ON_SITE_ONLY, 20.0, 10.0))
            add(fakeSeat(103L, SeatMapTone.OPEN_HINT, 15.0, 15.0))
            add(fakeSeat(104L, SeatMapTone.PARTIAL_HINT, 85.0, 85.0))
        }
        val picked = recommendLibrarySeats(seats, desiredCount = 6, seed = 0)
        assertEquals(2, picked.size) // 只有 2 个可约座位，绝不拿占用/不开放凑满 6 个
        assertTrue(picked.all { it.candidateSelectable })
    }

    @Test
    fun prefersPureGreenOverPartialAndSpreadsAcrossBands() {
        val seats = buildList {
            for (i in 0 until 12) add(fakeSeat(i.toLong() + 1, SeatMapTone.PARTIAL_HINT, 10.0 + i * 6.0, 10.0 + (i % 4) * 20.0))
            // 在每个前/中/后 y 段都放一些纯绿 OPEN_HINT
            for (i in 0 until 6) {
                add(fakeSeat(100L + i, SeatMapTone.OPEN_HINT, 10.0 + i * 12.0, 5.0 + i * 2.0))       // y ~5..15 前段
                add(fakeSeat(200L + i, SeatMapTone.OPEN_HINT, 10.0 + i * 12.0, 45.0 + i * 2.0))      // y ~45..55 中段
                add(fakeSeat(300L + i, SeatMapTone.OPEN_HINT, 10.0 + i * 12.0, 85.0 + i * 2.0))      // y ~85..95 后段
            }
        }
        val picked = recommendLibrarySeats(seats, desiredCount = 6, seed = 0)
        assertEquals(6, picked.size)
        assertTrue("有充足纯绿时应优先全选纯绿，而非暂离黄色", picked.all { it.mapTone == SeatMapTone.OPEN_HINT })
        val minY = picked.minOf { it.coordinate!!.yPercent }
        val maxY = picked.maxOf { it.coordinate!!.yPercent }
        assertTrue("推荐座位应分散在前后多个位置，而不是全挤在一起：minY=$minY maxY=$maxY", maxY - minY >= 40.0)
    }

    @Test
    fun handlesEmptyOrTooFewEligibleGracefully() {
        assertTrue(recommendLibrarySeats(emptyList(), 6).isEmpty())
        val one = listOf(fakeSeat(1L, SeatMapTone.OPEN_HINT, 50.0, 50.0))
        assertEquals(1, recommendLibrarySeats(one, 6, 0).size)
        assertTrue(recommendLibrarySeats(one, 0, 0).isEmpty())
    }
}
