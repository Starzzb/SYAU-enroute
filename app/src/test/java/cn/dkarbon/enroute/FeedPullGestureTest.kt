package cn.dkarbon.enroute

import cn.dkarbon.enroute.ui.feed.PullTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 下拉刷新判定器（2026-12-11 第三版：照 Material3 `PullToRefresh` 的口径）。
 *
 * 钉三件事：
 * 1. **拖动乘 0.5** —— 手指 2px，内容 1px（M3 `DragMultiplier`）。这不是阻尼，是拉绳手感。
 * 2. **过线即刷** —— 判据只有位移，没有驻留计时、没有速度闸。慢慢拉、快速拉，过线都算。
 * 3. **过线后橡皮筋 + 硬顶** —— 「拉不动了」是收手信号。
 *
 * 夹具按 3.0 密度：阈值 80dp = 240px。
 */
class FeedPullGestureTest {

    private val trigger = 240f

    private fun tracker() = PullTracker(triggerPx = trigger)

    @Test
    fun `阈值内内容按拖动乘数跟手`() {
        val k = tracker()
        k.feed(200f)
        // 手指 200px，内容走一半
        assertEquals(100f, k.pull, 0.01f)
        assertEquals(200f, k.raw, 0.01f)
    }

    @Test
    fun `正好到阈值时内容位移就是阈值本身`() {
        val k = tracker()
        k.feed(trigger / PullTracker.DEFAULT_DRAG_MULTIPLIER)   // 480px 手指
        assertEquals(trigger, k.pull, 0.01f)
        assertTrue("过线就算拉满", k.armed)
    }

    @Test
    fun `过阈值之后变橡皮筋`() {
        val k = tracker()
        k.feed(480f)          // 到线
        k.feed(100f)          // 再拉 100px 手指 → 内容空间 50px
        // 过线后的 50px 内容只兑现 32%（16px）：这是「拉不动了」的信号
        assertEquals(trigger + 100f * 0.5f * 0.32f, k.pull, 0.01f)
    }

    @Test
    fun `拉伸有硬顶`() {
        val k = tracker()
        repeat(80) { k.feed(200f) }
        assertEquals(trigger * 1.6f, k.pull, 0.01f)
    }

    @Test
    fun `快速下甩只要过线也刷新`() {
        // 第二版在这里会判 false（速度闸），第三版按 M3 的口径：只看位移。
        val k = tracker()
        repeat(15) { k.feed(40f) }   // 一甩 600px
        assertTrue("这一甩把内容顶过阈值", k.pull >= trigger)
        assertTrue("按 M3，过线就刷，不看松手速度", k.release(999L))
    }

    @Test
    fun `没过线一律不刷`() {
        val k = tracker()
        k.feed(trigger * 2f * 0.9f)   // 内容只走了阈值的九成
        assertTrue("内容还没到阈值", k.pull < trigger)
        assertFalse(k.release(0L))
    }

    @Test
    fun `慢慢拉到位就是刷新，不需要停留`() {
        val k = tracker()
        var t = 0L
        while (!k.armed) { t += 16L; k.feed(8f) }
        // 刚过线立刻松手 —— 第三版不再要求「停够 120ms」
        assertTrue(k.release(t))
    }

    @Test
    fun `过线后缩回阈值以下立刻作废`() {
        val k = tracker()
        k.feed(600f)
        assertTrue(k.armed)
        k.retract(200f)          // 手指回推 200px → 内容减 100px，从 259 落到 200 以下
        assertTrue("缩回之后内容应当低于阈值", k.pull < trigger)
        assertFalse(k.release(0L))
    }

    @Test
    fun `回推也按同一个乘数跟手`() {
        val k = tracker()
        k.feed(200f)
        val before = k.pull
        k.retract(50f)
        assertEquals(before - 25f, k.pull, 0.01f)
    }

    @Test
    fun `回到零之后 armed 立刻为假`() {
        val k = tracker()
        k.feed(600f)
        k.retract(600f)
        assertEquals(0f, k.pull, 0.01f)
        assertFalse(k.armed)
    }

    @Test
    fun `reset 之后一切归零`() {
        val k = tracker()
        k.feed(600f)
        k.reset()
        assertEquals(0f, k.pull, 0.01f)
        assertEquals(0f, k.raw, 0.01f)
        assertFalse(k.armed)
    }

    @Test
    fun `参数非法时直接报错`() {
        fun throws(block: () -> Unit): Boolean =
            try { block(); false } catch (e: IllegalArgumentException) { true }

        assertTrue(throws { PullTracker(triggerPx = 0f) })
        assertTrue(throws { PullTracker(triggerPx = 240f, dragMultiplier = 0f) })
        assertTrue(throws { PullTracker(triggerPx = 240f, dragMultiplier = 1.5f) })
        assertTrue(throws { PullTracker(triggerPx = 240f, rubber = 1.5f) })
        assertTrue(throws { PullTracker(triggerPx = 240f, cap = 0.5f) })
    }
}
