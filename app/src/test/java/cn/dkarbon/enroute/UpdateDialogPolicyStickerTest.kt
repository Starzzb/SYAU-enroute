package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.UpdateDialogPolicy
import cn.dkarbon.enroute.data.UpdateDialogPolicy.Cell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 贴纸数字弹窗的纯函数：变化位判定 / 主版本位 / 逐位进度 / 滚轮位置（2026-12-03） */
class UpdateDialogPolicyStickerTest {

    private fun digits(plan: UpdateDialogPolicy.DigitPlan) = plan.cells.filterIsInstance<Cell.Digit>()

    @Test
    fun 只有一位变化时其余位静止() {
        val plan = UpdateDialogPolicy.digitPlan("0.14.0", "0.15.0")
        val d = digits(plan)
        assertEquals(listOf(0, 1, 5, 0), d.map { it.new })
        assertEquals(listOf(false, false, true, false), d.map { it.changed })
        assertTrue(d[2].major)
        assertFalse(d[0].major)
    }

    @Test
    fun 分隔符取新串且后缀整段保留() {
        val plan = UpdateDialogPolicy.digitPlan("0.14.0+m45", "0.15.0+m46")
        val seps = plan.cells.filterIsInstance<Cell.Sep>()
        assertEquals(2, seps.size)
        val suffix = plan.cells.filterIsInstance<Cell.Suffix>().single()
        assertEquals("+m46", suffix.text)
        // 后缀不滚：没有 Digit 生成
        assertEquals(4, digits(plan).size)
    }

    @Test
    fun 位段变长时段内右对齐() {
        val plan = UpdateDialogPolicy.digitPlan("0.9", "0.10.0")
        val d = digits(plan)
        assertEquals(listOf(0, 1, 0, 0), d.map { it.new })
        // 段内右对齐：第一段 "0"="0" 不变；第二段 "9" 对 "10" 两位都变；第三段旧无 → 整段算变化
        assertEquals(listOf(false, true, true, true), d.map { it.changed })
        // 主版本位 = 第一个变化段（第二段）的最后一位 → d[2]（旧 9 → 新 0）
        assertEquals(listOf(false, false, true, false), d.map { it.major })
    }

    @Test
    fun 没变的位进度恒为一() {
        val cell = Cell.Digit(0, 3, 3, major = false, changed = false)
        assertEquals(1f, UpdateDialogPolicy.digitProgress(0f, cell), 0f)
        assertEquals(1f, UpdateDialogPolicy.digitProgress(0.5f, cell), 0f)
    }

    @Test
    fun 主版本位延迟后才开始() {
        val cell = Cell.Digit(2, 4, 5, major = true, changed = true)
        val delayP = UpdateDialogPolicy.MAJOR_DROP_DELAY_MS.toFloat() / UpdateDialogPolicy.TITLE_TOTAL_MS
        assertEquals(0f, UpdateDialogPolicy.digitProgress(0f, cell), 0.001f)
        assertEquals(0f, UpdateDialogPolicy.digitProgress(delayP - 0.01f, cell), 0.001f)
        assertEquals(1f, UpdateDialogPolicy.digitProgress(1f, cell), 0f)
        assertTrue(UpdateDialogPolicy.digitProgress(delayP + 0.1f, cell) > 0f)
    }

    @Test
    fun 普通变化位线性走完且主版本位滚更多圈() {
        val cell = Cell.Digit(1, 1, 2, major = false, changed = true)
        val expected = 0.5f * UpdateDialogPolicy.TITLE_TOTAL_MS / (UpdateDialogPolicy.TITLE_TOTAL_MS - UpdateDialogPolicy.MAJOR_DROP_DELAY_MS)
        assertEquals(expected, UpdateDialogPolicy.digitProgress(0.5f, cell), 0.001f)
        assertEquals(2, UpdateDialogPolicy.spinTurns(false))
        assertEquals(3, UpdateDialogPolicy.spinTurns(true))
        assertEquals(5f + 20f, UpdateDialogPolicy.wheelOffset(1f, 5, 2), 0f)
    }
}
