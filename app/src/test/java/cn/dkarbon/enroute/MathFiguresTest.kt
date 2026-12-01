package cn.dkarbon.enroute

import cn.dkarbon.enroute.ui.common.MathFigure
import cn.dkarbon.enroute.ui.common.MathTrail
import cn.dkarbon.enroute.ui.common.figureVertexCount
import cn.dkarbon.enroute.ui.common.harmonicVertexCount
import cn.dkarbon.enroute.ui.common.mathXyCapacity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MathFiguresTest {

    @Test
    fun `每张图写进投影缓冲的点数都不超容量`() {
        // 真机崩过一次：球面谐波 21×41 = 861 个顶点，缓冲按 601 点分配 →
        // ArrayIndexOutOfBoundsException: length=1202; index=1202。
        // 逐图比对「它实际要写多少点」和「缓冲有多少点」，不是拿两个常量互相比大小。
        val cap = mathXyCapacity()
        for (f in MathFigure.entries) {
            val need = figureVertexCount(f)
            assertTrue("$f 要写 $need 个点，缓冲只有 $cap", need <= cap)
        }
        // 谐波的两个口径必须是同一个数：容量推导、绘制、测试三处不能各算各的
        assertEquals(harmonicVertexCount(), figureVertexCount(MathFigure.HARMONIC))
    }

    @Test
    fun `图形编号越界一律回落到不显示`() {
        assertEquals(MathFigure.NONE, MathFigure.of(-1))
        assertEquals(MathFigure.NONE, MathFigure.of(99))
        assertEquals(MathFigure.TESSERACT, MathFigure.of(1))
        assertEquals(MathFigure.LORENZ, MathFigure.of(6))
    }

    @Test
    fun `轨迹点编号越界回落到尾迹`() {
        assertEquals(MathTrail.TAIL, MathTrail.of(-1))
        assertEquals(MathTrail.TAIL, MathTrail.of(9))
        assertEquals(MathTrail.TAIL_RING, MathTrail.of(1))
        assertEquals(MathTrail.NONE, MathTrail.of(3))
    }

    @Test
    fun `七个图形与四个轨迹点都有名字`() {
        assertEquals(7, MathFigure.entries.size)
        assertEquals(4, MathTrail.entries.size)
        for (f in MathFigure.entries) assertTrue(f.label.isNotBlank())
        for (t in MathTrail.entries) assertTrue(t.label.isNotBlank())
    }
}