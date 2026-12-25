package cn.dkarbon.enroute

import cn.dkarbon.enroute.ui.kit.inkTabIndicatorAnchor
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 共享标签的滑动指示条：换栏前连续跟手，整栏边界只换绘制的文字栏，不产生跳变。
 */
class InkTabIndicatorTest {
    private fun assertAnchor(
        expectedIndex: Int,
        expectedFraction: Float,
        progress: Float,
        count: Int,
    ) {
        val actual = inkTabIndicatorAnchor(progress, count)
        assertEquals(expectedIndex, actual.index)
        assertEquals(expectedFraction, actual.fraction, 0.0001f)
    }

    @Test
    fun `pager position moves continuously inside the anchor cell`() {
        assertAnchor(0, 0f, 0f, 3)
        assertAnchor(0, 0.25f, 0.25f, 3)
        assertAnchor(0, 0.5f, 0.5f, 3)
        assertAnchor(0, 0.999f, 0.999f, 3)
        assertAnchor(1, 0.375f, 1.375f, 3)
        assertAnchor(1, 0.999f, 1.999f, 3)
    }

    @Test
    fun `whole page hands the underline to that page without a fractional jump`() {
        assertAnchor(0, 0f, 0f, 3)
        assertAnchor(1, 0f, 1f, 3)
        assertAnchor(2, 0f, 2f, 3)
    }

    @Test
    fun `overscroll is clamped to the end labels`() {
        assertAnchor(0, 0f, -0.5f, 3)
        assertAnchor(2, 0f, 2.5f, 3)
        assertAnchor(2, 0f, Float.POSITIVE_INFINITY, 3)
        assertAnchor(0, 0f, Float.NEGATIVE_INFINITY, 3)
    }

    @Test
    fun `empty single and non-finite positions never address a missing cell`() {
        assertAnchor(0, 0f, 0.7f, 1)
        assertAnchor(0, 0f, 0.7f, 0)
        assertAnchor(0, 0f, Float.NaN, 3)
    }
}
