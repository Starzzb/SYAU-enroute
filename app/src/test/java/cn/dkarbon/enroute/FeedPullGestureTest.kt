package cn.dkarbon.enroute

import cn.dkarbon.enroute.ui.feed.PullTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 下拉刷新判定器（2026-12-06 第二版：主人要 QQ 那种跟手感，不要强阻尼）。
 *
 * 这里钉的是两件事：
 * 1. **过程跟手** —— 阈值内内容与手指 1:1，过阈值才橡皮筋；任何速度的手指都不许被「限速」卡住。
 * 2. **收手才算数** —— 松手还在飞的（fling）一律弹回，慢慢拉并停一下的才刷新。
 *
 * 夹具按 3.0 密度：死区 12dp = 36px，阈值 80dp = 240px。
 */
class FeedPullGestureTest {

    private val dead = 36f
    private val trigger = 240f

    private fun tracker() = PullTracker(deadPx = dead, triggerPx = trigger)

    /** 慢拉：每 16ms 走 8px（500 px/s），返回最后一次 feed 的时刻。 */
    private fun PullTracker.slowPullUntilArmed(): Long {
        var t = 0L
        while (pull < trigger) {
            t += 16L
            feed(8f, t)
        }
        return t
    }

    @Test
    fun `死区之内内容一像素都不动`() {
        val k = tracker()
        k.feed(dead - 1f, 16L)
        assertEquals(0f, k.pull, 0.01f)
        assertFalse(k.pastDead())
    }

    @Test
    fun `阈值内内容与手指一比一`() {
        val k = tracker()
        var t = 0L
        var finger = 0f
        while (k.pull < 100f) {
            t += 16L
            k.feed(10f, t)
            finger += 10f
        }
        // 内容位移 = 手指位移 - 死区，不多不少
        assertEquals(finger - dead, k.pull, 0.01f)
    }

    @Test
    fun `任何速度都不被限速卡住`() {
        // 第一版的错就在这：0.32px/ms 的限速把正常拖动也限了，手走了内容才走三分之一。
        // 现在同样的时间里走得越快，内容跟得越远，两者都严格等于「手指位移 - 死区」。
        val slow = tracker()
        var t = 0L
        repeat(8) { t += 16L; slow.feed(8f, t) }    // 500 px/s
        val fast = tracker()
        t = 0L
        repeat(8) { t += 16L; fast.feed(24f, t) }    // 1500 px/s
        assertEquals(8f * 8 - dead, slow.pull, 0.01f)
        assertEquals(24f * 8 - dead, fast.pull, 0.01f)
        assertTrue("快拖的内容位移应当严格更大", fast.pull > slow.pull)
    }

    @Test
    fun `过阈值之后变橡皮筋`() {
        val k = tracker()
        k.feed(dead + trigger, 16L)
        assertEquals("正好到阈值时内容位移就是阈值本身", trigger, k.pull, 0.01f)
        k.feed(100f, 32L)
        // 过线后走 100px，内容只多走 32px
        assertEquals(trigger + 100f * 0.32f, k.pull, 0.01f)
    }

    @Test
    fun `拉伸有硬顶`() {
        val k = tracker()
        var t = 0L
        repeat(80) { t += 16L; k.feed(200f, t) }
        assertEquals(trigger * 1.6f, k.pull, 0.01f)
    }

    @Test
    fun `快速下甩到阈值以上也弹回`() {
        val k = tracker()
        var t = 0L
        // 120ms 内送出 600px，约 5000 px/s —— 单测里复现主人说的「滑着玩」
        repeat(15) { t += 8L; k.feed(40f, t) }
        assertTrue("这一甩应当把内容顶过阈值", k.pull >= trigger)
        assertFalse("松手时手指还在飞，不该刷", k.release(t + 16L))
        assertTrue("松手速度应当被记下来给界面用", k.releaseVelocity > 1400f)
    }

    @Test
    fun `慢慢拉到位并停住才刷新`() {
        val k = tracker()
        val t = k.slowPullUntilArmed()
        assertFalse("刚过线就松手不算", k.release(t + 16L))
        assertTrue("过线后停住 300ms 再松手才算", k.release(t + 300L))
    }

    @Test
    fun `松手判定用最后一次移动的速度`() {
        // 真机踩到的那条：调用方在最后一次滑动事件后约 120ms 才调 release（等手势收尾），
        // 如果这里按「静止够久就归零」处理，fling 判定会整体失效 —— 真机上一甩 1000px 照样刷新。
        val k = tracker()
        var t = 0L
        repeat(15) { t += 8L; k.feed(40f, t) }   // 约 5000 px/s
        assertFalse("120ms 后才判定，仍然必须算作还在飞", k.release(t + 120L))
        assertTrue(k.releaseVelocity > 1400f)
    }

    @Test
    fun `过线后缩回阈值以下立刻作废`() {
        val k = tracker()
        val t = k.slowPullUntilArmed()
        k.retract(20f)
        assertTrue("缩回之后内容应当低于阈值", k.pull < trigger)
        assertFalse(k.release(t + 400L))
    }

    @Test
    fun `回推也跟手`() {
        val k = tracker()
        var t = 0L
        repeat(10) { t += 16L; k.feed(20f, t) }
        val before = k.pull
        k.retract(50f)
        assertEquals(before - 50f, k.pull, 0.01f)
    }

    @Test
    fun `reset 之后一切归零`() {
        val k = tracker()
        k.slowPullUntilArmed()
        k.reset()
        assertEquals(0f, k.pull, 0.01f)
        assertEquals(0f, k.raw, 0.01f)
        assertFalse(k.armed)
        assertFalse(k.pastDead())
        assertEquals(0f, k.releaseVelocity, 0.01f)
    }

    @Test
    fun `参数非法时直接报错`() {
        fun throws(block: () -> Unit): Boolean =
            try { block(); false } catch (e: IllegalArgumentException) { true }

        assertTrue(throws { PullTracker(deadPx = -1f, triggerPx = 240f) })
        assertTrue(throws { PullTracker(deadPx = 36f, triggerPx = 0f) })
        assertTrue(throws { PullTracker(deadPx = 36f, triggerPx = 240f, follow = 0f) })
        assertTrue(throws { PullTracker(deadPx = 36f, triggerPx = 240f, rubber = 1.5f) })
        assertTrue(throws { PullTracker(deadPx = 36f, triggerPx = 240f, cap = 0.5f) })
        assertTrue(throws { PullTracker(deadPx = 36f, triggerPx = 240f, maxReleasePxPerS = 0f) })
    }
}
