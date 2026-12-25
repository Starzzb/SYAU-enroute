package cn.dkarbon.enroute

import cn.dkarbon.enroute.ui.settings.workbenchNearestPresetFraction
import cn.dkarbon.enroute.ui.settings.workbenchSettleTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 课程表卡片编辑页底部工作台抽屉：拖拽停位规则测试。
 *
 * 复现的线上 bug：从下往上拉把手后，手指移开抽屉「完全返回到之前位置」。
 * 根因是旧实现在每个 onVerticalDrag 事件里各开一个新协程做 Animatable.stop()+snapTo，
 * 几十个协程互抢 MutatorMutex，最后落笔的反而是先发出的旧目标；叠加 LaunchedEffect(snap)
 * 把高度拉回 snap.fraction。
 *
 * 本组测试锁定新规则：慢速松手原地停（不回起点、不跨大段回拉），快速甩动才向甩动方向换档。
 */
class WorkbenchDrawerDragTest {

    private val total = 2000f

    @Test
    fun slowDragUpFromHalfToTallPositionStaysNearReleaseNotAtStart() {
        val start = total * 0.55f   // 半屏 1100px
        val release = total * 0.72f // 从下往上拉到 72%（1440px）
        val target = workbenchSettleTarget(release, velocityY = 0f, totalPx = total)
        assertEquals("慢速拖到大空档松手应原地停，不许回弹到半屏起点", release, target, 1f)
        assertTrue(target > start + total * 0.15f)
    }

    @Test
    fun slowDragDownFromHalfToShortPositionStaysNearRelease() {
        val release = total * 0.40f
        val target = workbenchSettleTarget(release, velocityY = 50f, totalPx = total)
        assertEquals(release, target, 1f)
    }

    @Test
    fun nearPresetGentlySnapsToPresetInsteadOfFreezingMidSlop() {
        // 离半屏 55% 只差 2%（容差 4% 内）→ 吸附到半屏 55%
        val release = total * 0.57f
        assertEquals(total * 0.55f, workbenchSettleTarget(release, 0f, total), 1f)
        assertEquals(0.55f, workbenchNearestPresetFraction(0.53f), 0.0001f)
    }

    @Test
    fun fastFlingMovesInDirectionOfFlingNeverOpposite() {
        // 往上快甩：目标必须高于松手位置（抽屉更高）
        val releaseUp = total * 0.60f
        val upTarget = workbenchSettleTarget(releaseUp, velocityY = -1800f, totalPx = total)
        assertTrue("往上甩必须升高", upTarget >= releaseUp)

        // 往下快甩：目标必须低于松手位置
        val releaseDown = total * 0.70f
        val downTarget = workbenchSettleTarget(releaseDown, velocityY = 1800f, totalPx = total)
        assertTrue("往下甩必须降低", downTarget <= releaseDown)
    }

    @Test
    fun outOfBoundsReleaseIsClampedWithinBoundsNotResetToDefault() {
        val minH = total * 0.20f
        val maxH = total * 0.86f
        assertEquals(maxH, workbenchSettleTarget(total * 1.5f, 0f, total), 1f)
        assertEquals(minH, workbenchSettleTarget(total * 0.05f, 0f, total), 1f)
    }
}
