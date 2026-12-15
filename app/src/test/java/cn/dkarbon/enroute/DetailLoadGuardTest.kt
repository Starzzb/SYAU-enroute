package cn.dkarbon.enroute

import cn.dkarbon.enroute.ui.feed.DetailLoadGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 详情加载代次闸门（2026-12-11）。
 *
 * 真机场景：点开 A，正文还没回来就返回列表或再点 B —— 先发的那次请求可能后完成。
 * 这里锁住「只有最后一次 begin 的 token 能上屏」。
 */
class DetailLoadGuardTest {

    @Test
    fun `后开始的加载作废先开始的`() {
        val g = DetailLoadGuard()
        val a = g.begin("a")
        val b = g.begin("b")
        assertFalse("A 的结果不该再上屏", g.isCurrent(a, "a"))
        assertTrue("B 的结果应当上屏", g.isCurrent(b, "b"))
    }

    @Test
    fun `关闭详情后所有在途结果作废`() {
        val g = DetailLoadGuard()
        val a = g.begin("a")
        g.cancel()
        assertFalse(g.isCurrent(a, "a"))
    }

    @Test
    fun `token 与条目 key 必须同时匹配`() {
        val g = DetailLoadGuard()
        val a = g.begin("a")
        assertFalse("同一个 token 换个条目也不算当前", g.isCurrent(a, "b"))
        assertTrue(g.isCurrent(a, "a"))
    }

    @Test
    fun `重试同一篇 旧 token 作废 新 token 有效`() {
        val g = DetailLoadGuard()
        val first = g.begin("a")
        val retry = g.begin("a")
        assertFalse(g.isCurrent(first, "a"))
        assertTrue(g.isCurrent(retry, "a"))
    }
}
