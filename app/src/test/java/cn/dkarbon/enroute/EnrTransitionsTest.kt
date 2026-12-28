package cn.dkarbon.enroute

import cn.dkarbon.enroute.ui.RootRoutes
import cn.dkarbon.enroute.ui.motion.EnrMotionSpec
import cn.dkarbon.enroute.ui.motion.tabFlightFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 转场纯规则单测（2026-12-28）：
 * - 主人指定：底部主页 Tab → A 纸页平推（方向由 tab 索引判断），资讯正文 → C 展卷揭幕，
 *   子标签进入 → D 承物转场（点击的 tab 绝不消失、有确定落点）；
 * - `tabFlightFrame` 保证飞行胶囊任意时刻有界、非负尺寸、起点终点精确闭合。
 */
class EnrTransitionsTest {

    @Test
    fun `根路由与三栏索引一一对应且详情页非顶层`() {
        assertEquals(0, RootRoutes.tabIndexOf(RootRoutes.TIMETABLE))
        assertEquals(1, RootRoutes.tabIndexOf(RootRoutes.FEED))
        assertEquals(2, RootRoutes.tabIndexOf(RootRoutes.USER))
        assertEquals(RootRoutes.TIMETABLE, RootRoutes.routeOfTab(0))
        assertEquals(RootRoutes.FEED, RootRoutes.routeOfTab(1))
        assertEquals(RootRoutes.USER, RootRoutes.routeOfTab(2))

        assertTrue(RootRoutes.isTopLevel(RootRoutes.TIMETABLE))
        assertTrue(RootRoutes.isTopLevel(RootRoutes.FEED))
        assertTrue(RootRoutes.isTopLevel(RootRoutes.USER))
        assertFalse(RootRoutes.isTopLevel(RootRoutes.FEED_ARTICLE))
        assertFalse(RootRoutes.isTopLevel(RootRoutes.SYLLABUS))
        assertFalse(RootRoutes.isTopLevel(RootRoutes.EXAM_DETAIL))
        assertEquals(-1, RootRoutes.tabIndexOf(null))
    }

    @Test
    fun `底部主页 Tab 切换方向由索引大小决定不依赖返回栈`() {
        assertTrue(EnrMotionSpec.isForwardTab(0, 1))  // 课表 → 资讯：向右推入
        assertTrue(EnrMotionSpec.isForwardTab(0, 2))  // 课表 → 我的
        assertFalse(EnrMotionSpec.isForwardTab(2, 0)) // 我的 → 课表：向左推回
        assertFalse(EnrMotionSpec.isForwardTab(2, 1)) // 我的 → 资讯
        assertTrue(EnrMotionSpec.isForwardTab(1, 1))  // 点当前 tab 不后退
    }

    @Test
    fun `D 承物飞行帧起点在源 tab 终点精确落在目标徽章且全程尺寸合法`() {
        val sL = 24f; val sT = 80f; val sW = 40f; val sH = 20f
        val tL = 64f; val tT = 220f; val tW = 72f; val tH = 30f

        val start = tabFlightFrame(sL, sT, sW, sH, tL, tT, tW, tH, 0f)
        assertEquals(sL, start.left, 1e-4f)
        assertEquals(sT, start.top, 1e-4f)
        assertEquals(sW, start.width, 1e-4f)
        assertEquals(1f, start.labelAlpha, 1e-4f)

        val end = tabFlightFrame(sL, sT, sW, sH, tL, tT, tW, tH, 1f)
        assertEquals(tL, end.left, 1e-4f)
        assertEquals(tT, end.top, 1e-4f)
        assertEquals(tW, end.width, 1e-4f)
        assertEquals(tH, end.height, 1e-4f)
        // 落地段 labelAlpha 收敛为 0，把显示无缝交给目标页徽章
        assertEquals(0f, end.labelAlpha, 1e-4f)

        // 任意 progress 越界/NaN 输入都不产生负尺寸或 NaN
        listOf(-1f, 0.5f, 2f, Float.NaN).forEach { p ->
            val f = tabFlightFrame(sL, sT, sW, sH, tL, tT, tW, tH, p)
            assertTrue(!f.left.isNaN() && !f.top.isNaN())
            assertTrue(f.width >= 8f && f.height >= 8f)
            assertTrue(f.labelAlpha in 0f..1f)
        }
        // 极小目标尺寸时宽度/高度仍不低于 8f 下限，绝不缩成负值
        val tiny = tabFlightFrame(0f, 0f, 4f, 2f, 100f, 200f, 1f, 1f, 1f)
        assertTrue(tiny.width >= 8f && tiny.height >= 8f)
    }
}
