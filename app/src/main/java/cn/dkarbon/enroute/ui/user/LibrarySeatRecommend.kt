package cn.dkarbon.enroute.ui.user

import cn.dkarbon.enroute.library.LibrarySeat
import cn.dkarbon.enroute.library.SeatMapTone

/**
 * 图书馆「帮我挑空座」纯算法（只读真实门户座位状态，不猜靠窗/插座等未提供属性）。
 *
 * 规则：
 * 1. 只从 [LibrarySeat.candidateSelectable] 为 true 的座位里挑（green 纯空闲优先，yellowGreen 其次）；
 * 2. 有坐标时按 y 位置把候选分成前 / 中 / 后三段，每段优先拿纯空闲 green 座位，做到位置分散、不扎堆；
 * 3. 没有坐标时按原始列表等距取样；
 * 4. [seed] 递增时换一组不重复（尽量不与前一轮重复，座位不够才复用）。
 *
 * 注意：推荐结果只是加入候选列表（selectedSeats），提交预约仍走原有队列与门户逐座校验。
 */
internal fun recommendLibrarySeats(
    seats: List<LibrarySeat>,
    desiredCount: Int = 6,
    seed: Int = 0,
    previousIds: Set<Long> = emptySet(),
): List<LibrarySeat> {
    val eligible = seats.filter { it.candidateSelectable && it.id !in previousIds }.ifEmpty {
        seats.filter { it.candidateSelectable }
    }
    if (eligible.isEmpty() || desiredCount <= 0) return emptyList()
    val n = desiredCount.coerceAtMost(eligible.size)

    fun score(s: LibrarySeat): Int = if (s.mapTone == SeatMapTone.OPEN_HINT) 0 else 1

    // 先全局按「纯绿优先」定池：纯绿够 n 个就只在纯绿池里挑，纯绿不够再用部分可约（yellowGreen）补齐
    val pureGreen = eligible.filter { it.mapTone == SeatMapTone.OPEN_HINT }
    val pool = if (pureGreen.size >= n) {
        pureGreen
    } else {
        pureGreen + eligible.filter { it.mapTone != SeatMapTone.OPEN_HINT }.sortedBy { it.label }
    }

    val sortedByY = pool.sortedWith(compareBy<LibrarySeat>(
        { it.coordinate?.yPercent ?: 50.0 },
        { it.label },
    ))
    val bandSize = (sortedByY.size / 3).coerceAtLeast(1)
    val bands = listOf(
        sortedByY.take(bandSize),
        sortedByY.drop(bandSize).take(bandSize),
        sortedByY.drop(bandSize * 2),
    )

    val quotas = IntArray(3) { n / 3 }.also { q ->
        var rem = n - q.sum()
        var idx = seed.coerceAtLeast(0) % 3
        while (rem > 0) {
            q[idx] = q[idx] + 1
            rem--
            idx = (idx + 1) % 3
        }
    }

    val picked = mutableListOf<LibrarySeat>()
    for (bIdx in 0..2) {
        val bp = bands[bIdx]
        if (bp.isEmpty()) continue
        val quota = minOf(quotas[bIdx], n - picked.size)
        if (quota <= 0) continue
        val step = (bp.size / quota.coerceAtLeast(1)).coerceAtLeast(1)
        var k = 0
        var addedInBand = 0
        while (addedInBand < quota && picked.size < n && k < bp.size * 3) {
            val s = bp[(seed * 7 + k * step) % bp.size]
            if (picked.none { it.id == s.id }) {
                picked.add(s)
                addedInBand++
            }
            k++
        }
    }

    if (picked.size < n) {
        val rest = pool.filter { s -> picked.none { it.id == s.id } }
        for (s in rest) {
            if (picked.size >= n) break
            picked.add(s)
        }
    }
    return picked
}
