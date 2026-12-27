package cn.dkarbon.enroute

import cn.dkarbon.enroute.ui.timetable.TtAxis
import cn.dkarbon.enroute.ui.timetable.TtOverrides
import cn.dkarbon.enroute.ui.timetable.TtPresets
import cn.dkarbon.enroute.ui.timetable.TtSlots
import cn.dkarbon.enroute.ui.timetable.TtPresetCount
import cn.dkarbon.enroute.ui.timetable.TtDefaultPresetIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 槽位解析（m41）的契约测试。
 *
 * 这里锁的是**序号**：设置页的下标、SharedPreferences 里存的值、
 * 渲染器 when 分支的常量，三处必须一致。改序号先改这里。
 */
class TtPresetTest {

    @Test
    fun `十二套预设齐全且互不相同`() {
        assertEquals(12, TtPresets.ALL.size)
        assertEquals(TtPresetCount, TtPresets.ALL.size)
        val ids = TtPresets.ALL.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        // 任意两套至少差三条轴，否则「换预设」看起来没变化
        for (i in TtPresets.ALL.indices) for (j in i + 1 until TtPresets.ALL.size) {
            val a = TtPresets.of(i).slots
            val b = TtPresets.of(j).slots
            val diff = listOf(
                a.shape != b.shape, a.decor != b.decor, a.meta != b.meta,
                a.badge != b.badge, a.erosion != b.erosion, a.motion != b.motion,
                a.tone != b.tone, a.header != b.header, a.grid != b.grid,
                a.backdrop != b.backdrop, a.bgMotion != b.bgMotion,
                a.tess != b.tess, a.tessMode != b.tessMode,
            ).count { it }
            assertTrue("$i vs $j 只差 $diff 条轴", diff >= 3)
        }
    }

    @Test
    fun `默认预设是农事`() {
        assertEquals(7, TtDefaultPresetIndex)
        assertEquals("field", TtPresets.of(TtDefaultPresetIndex).id)
        assertEquals("农事", TtPresets.of(TtDefaultPresetIndex).label)
        val s = TtPresets.of(TtDefaultPresetIndex).slots
        assertEquals(0, s.shape)
        assertEquals(1, s.decor)
        assertEquals(2, s.backdrop)
        assertTrue(s.bgMotion)
        assertEquals(4, s.tessMode)
        assertEquals(0, TtPresets.layoutOf(TtDefaultPresetIndex))
    }

    @Test
    fun `第一套预设是硬朗农业`() {
        // 2026-11-28 主人定：第 0 套回到「最初的农业主题」——
        // 直角硬卡 + 左脊 + 三行 + 四色 + 田垄底纹，不侵蚀、不动。
        val s = TtPresets.of(0).slots
        assertEquals("hard", TtPresets.of(0).id)
        assertEquals(5, s.shape)   // 硬卡（0 圆角 + 实边）
        assertEquals(1, s.decor)   // 左脊
        assertEquals(0, s.meta)    // 三行
        assertEquals(0, s.erosion) // 不褪
        assertEquals(0, s.tone)    // 四色
        assertEquals(0, s.motion)  // 不动
        assertEquals(2, s.backdrop)// 田垄
    }

    @Test
    fun `覆盖位全为负时沿用预设`() {
        for (i in TtPresets.ALL.indices) {
            assertEquals(TtPresets.of(i).slots, TtPresets.resolve(i, TtOverrides()))
        }
    }

    @Test
    fun `单条覆盖只改那一条`() {
        val base = TtPresets.resolve(0, TtOverrides())
        val only = TtPresets.resolve(0, TtOverrides(tone = 2))
        assertEquals(2, only.tone)
        assertEquals(base.shape, only.shape)
        assertEquals(base.decor, only.decor)
        assertEquals(base.meta, only.meta)
    }

    @Test
    fun `越界的覆盖值被钳制而不是崩溃`() {
        val s = TtPresets.resolve(0, TtOverrides(shape = 99, tone = -5, backdrop = 42))
        assertTrue(s.shape in 0..7)
        assertTrue(s.tone in 0..3)
        assertTrue(s.backdrop in 0..5)
    }

    @Test
    fun `互斥由 sanitize 消掉`() {
        // 斜纹带会吃掉第二行，强制只课名
        assertEquals(3, TtPresets.sanitize(TtSlots(badge = 2, meta = 0)).meta)
        // 折角与角点抢同一角落
        assertEquals(0, TtPresets.sanitize(TtSlots(decor = 3, badge = 1)).badge)
        // 细线框允许淡底/斜纹（画在描边内），不再被改写
        assertEquals(5, TtPresets.sanitize(TtSlots(shape = 2, decor = 5)).decor)
        // 无色 + 色块 = 退化成描边
        assertNotEquals(3, TtPresets.sanitize(TtSlots(shape = 3, tone = 2)).shape)
        // 硬卡是浅底 + 实边，无色（描边）与它不冲突，不该被改掉
        assertEquals(5, TtPresets.sanitize(TtSlots(shape = 5, tone = 2)).shape)
    }

    @Test
    fun `超立方体关掉时不改写转动逻辑`() {
        // 锁只表达在设置页那一行（置灰 + 不显示选中值），值的保存不受影响：
        // 关掉再打开要能回到原来选的档，所以 sanitize 不许把它压成定格。
        val off = TtPresets.resolve(0, TtOverrides(tess = 0, tessMode = 2))
        assertEquals(0, off.tess)
        assertEquals(2, off.tessMode)

        // 显示时可以自由选档
        val on = TtPresets.resolve(0, TtOverrides(tess = 2, tessMode = 4))
        assertEquals(2, on.tess)
        assertEquals(4, on.tessMode)
    }

    @Test
    fun `转动逻辑是超立方体的子轴`() {
        assertEquals(-1, TtAxis.parentOf(TtAxis.SHAPE))
        assertEquals(TtAxis.TESS, TtAxis.parentOf(TtAxis.TESS_MODE))
        assertEquals(TtAxis.TESS, TtAxis.parentOf(TtAxis.TRAIL))
        assertEquals(TtAxis.TESS, TtAxis.parentOf(TtAxis.DENSITY))
        // 15 条母轴/子轴 + m64 新增的「质地」母轴 = 16 条
        val n = TtAxis.sizes.size
        assertEquals(16, n)
        assertEquals(n, TtAxis.names.size)
        assertEquals(n, TtAxis.options.size)
        for (i in 0 until n) {
            assertEquals(TtAxis.options[i].size, TtAxis.sizes[i])
        }
    }

    @Test
    fun `图形不同能配的子项也不同`() {
        // 不显示与洛伦兹什么都不用配：设置页那几行整块收起
        assertTrue(TtAxis.childrenOf(0).isEmpty())
        assertTrue(TtAxis.childrenOf(6).isEmpty())
        // 超立方体、莫比乌斯、球面谐波：驱动 + 浓淡（没有循迹点可放）
        for (fig in intArrayOf(1, 4, 5)) {
            assertEquals(listOf(TtAxis.TESS_MODE, TtAxis.DENSITY), TtAxis.childrenOf(fig).toList())
        }
        // 利萨茹结与环面纽结才有「轨迹点」
        for (fig in intArrayOf(2, 3)) {
            assertEquals(
                listOf(TtAxis.TESS_MODE, TtAxis.TRAIL, TtAxis.DENSITY),
                TtAxis.childrenOf(fig).toList(),
            )
        }
        // 越界不该炸，也不该凭空冒出子项
        assertTrue(TtAxis.childrenOf(-1).isEmpty())
        assertTrue(TtAxis.childrenOf(99).isEmpty())
    }

    @Test
    fun `轨迹点与浓淡按档位落到槽位里`() {
        val s = TtPresets.resolve(0, TtOverrides(tess = 2, tessMode = 1, trail = 1, density = 2))
        assertEquals(2, s.tess)
        assertEquals(1, s.tessMode)
        assertEquals(1, s.trail)
        assertEquals(2, s.density)
        // 越界一律夹回合法档，不许出现读不出来的值
        val clamped = TtPresets.resolve(0, TtOverrides(trail = 9, density = 9))
        assertEquals(3, clamped.trail)
        assertEquals(2, clamped.density)
        // withAxis 写进去后能原样读出来
        assertEquals(3, TtPresets.axisValue(TtPresets.withAxis(s, TtAxis.TRAIL, 3), TtAxis.TRAIL))
        assertEquals(0, TtPresets.axisValue(TtPresets.withAxis(s, TtAxis.DENSITY, 0), TtAxis.DENSITY))
    }

    @Test
    fun `背景动效与底纹是两条独立轴`() {
        // 关动效但保留底纹
        val a = TtPresets.resolve(0, TtOverrides(backdrop = 2, bgMotion = 0))
        assertEquals(2, a.backdrop)
        assertEquals(false, a.bgMotion)
        // 换纯色但开着动效
        val b = TtPresets.resolve(0, TtOverrides(backdrop = 4, bgMotion = 1))
        assertEquals(4, b.backdrop)
        assertEquals(true, b.bgMotion)
    }

    @Test
    fun `预设可以展开成显式覆盖值`() {
        // 2026-11-23：点预设 = 把 13 条轴写成具体值，界面里不再有「跟随」这一枚。
        // 展开后再解析必须回到同一套槽位（不然点了预设观感会飘）。
        for (i in TtPresets.ALL.indices) {
            val slots = TtPresets.of(i).slots
            val e = TtPresets.explicit(slots)
            assertEquals(slots, TtPresets.resolve(i, e))
            // 展开的结果不许留 -1：设置页每一行都得读得出一个确定值
            assertTrue(e.shape >= 0 && e.decor >= 0 && e.meta >= 0 && e.badge >= 0)
            assertTrue(e.erosion >= 0 && e.motion >= 0 && e.tone >= 0)
            assertTrue(e.header >= 0 && e.grid >= 0 && e.backdrop >= 0)
            assertTrue(e.bgMotion >= 0 && e.tess >= 0 && e.tessMode >= 0)
            assertTrue(e.trail >= 0 && e.density >= 0)
        }
    }

    @Test
    fun `旧五套序号映射到两套`() {
        // 账页原样保留，其余四套并到「硬朗」
        assertEquals(1, TtPresets.migrateIndex(1))
        assertEquals(0, TtPresets.migrateIndex(0))
        assertEquals(0, TtPresets.migrateIndex(2))
        assertEquals(0, TtPresets.migrateIndex(3))
        assertEquals(0, TtPresets.migrateIndex(4))
        // 旧表必须是五套，且每一套都能对上一个新序号 —— 迁移只读它做「动没动过」的判断
        assertEquals(5, TtPresets.LEGACY_M43.size)
        for (i in TtPresets.LEGACY_M43.indices) assertTrue(TtPresets.migrateIndex(i) in 0..1)
    }

    @Test
    fun `账页是唯一带版式标记的预设`() {
        // 版式标记只影响页头质感与未排课行；格子一律由 slots 决定，
        // 所以除账页外都必须是 0，否则又会出现「格子走另一条渲染分支」。
        assertEquals(1, TtPresets.layoutOf(TtPresets.indexOf("ledger")))
        assertEquals(0, TtPresets.layoutOf(TtPresets.indexOf("hard")))
        assertTrue("m64 新预设均不带版式标记，保持原样硬卡版式", TtPresets.ALL.drop(2).all { it.layout == 0 })
        for (i in TtPresets.ALL.indices) {
            if (TtPresets.of(i).id != "ledger") assertEquals(0, TtPresets.layoutOf(i))
        }
    }

    /** 抽屉里「选了也算数」的判据 = sanitize 等价：13 轴 × 全取值遍历 */
    @Test
    fun optionApplies与sanitize等价_13轴全取值() {
        val base = TtPresets.of(0).slots
        for (axis in 0 until TtAxis.sizes.size) {
            for (v in 0 until TtAxis.sizes[axis]) {
                val applies = TtPresets.optionApplies(base, axis, v)
                val after = TtPresets.sanitize(TtPresets.withAxis(base, axis, v)).let { TtPresets.axisValue(it, axis) }
                assertEquals("axis=$axis v=$v", after == v, applies)
            }
        }
    }

    /** 13 轴往返：写进去什么读出来就是什么（没被 sanitize 的原始值） */
    @Test
    fun withAxis与axisValue往返一致() {
        val base = TtPresets.of(0).slots
        for (axis in 0 until TtAxis.sizes.size) {
            for (v in 0 until TtAxis.sizes[axis]) {
                assertEquals("axis=$axis v=$v", v, TtPresets.axisValue(TtPresets.withAxis(base, axis, v), axis))
            }
        }
    }

    /** 互斥：输入是 badge=1 且 decor=3，生效是 badge=0 —— 输入与生效值必须分得开 */
    @Test
    fun override与生效值分离() {
        val r = TtPresets.resolve(0, TtOverrides(badge = 1, decor = 3))
        assertEquals(0, TtPresets.axisValue(r, TtAxis.BADGE))
        // 输入侧没被改写：抽屉据此画虚线边
        assertFalse(TtPresets.optionApplies(r, TtAxis.BADGE, 1))
        // 只改角标回到折角（装饰不动）仍然选了白选；装饰换回左脊后折角就算数
        assertFalse(TtPresets.optionApplies(TtPresets.withAxis(r, TtAxis.DECOR, 3), TtAxis.BADGE, 1))
        assertTrue(TtPresets.optionApplies(TtPresets.withAxis(r, TtAxis.DECOR, 1), TtAxis.BADGE, 1))
    }

    // ── 2026-12-24「选择确认必须有效果」契约锁 ─────────────────────────────

    @Test
    fun `pickAxis_八套预设所有轴所有档位_点哪档生效就是哪档`() {
        for (p in TtPresets.ALL) {
            for (axis in 0 until TtAxis.sizes.size) {
                for (v in 0 until TtAxis.sizes[axis]) {
                    // 不管当前槽位里别的轴处于什么状态，用户点 value 后，axis 的生效值就必须是 value
                    val after = TtPresets.pickAxis(p.slots, axis, v)
                    assertEquals("preset=${p.id} axis=$axis value=$v", v, TtPresets.axisValue(after, axis))
                    assertEquals("结果必须已过 sanitize", after, TtPresets.sanitize(after))
                }
            }
        }
    }

    @Test
    fun `pickAxis_斜纹带不再把字段永久锁死在只课名`() {
        // 复刻线上 bug：先点角标「斜纹带」(2)，badge=2 → meta 被 sanitize 成 3（只课名）；
        // 再点字段「三行」(0) / 「同行」(1) / 「底栏」(2)，旧代码只存 meta 不改 badge，永远只课名。
        val withStripe = TtPresets.pickAxis(TtSlots(), TtAxis.BADGE, 2)
        assertEquals(3, withStripe.meta)
        for (meta in 0..2) {
            val next = TtPresets.pickAxis(withStripe, TtAxis.META, meta)
            assertEquals(meta, next.meta)
            assertEquals("斜纹带已让位给字段", 0, next.badge)
        }
        // 反向：字段已是三行，点斜纹带则字段自动收为只课名，而斜纹带确实生效
        val badgeNext = TtPresets.pickAxis(TtSlots(meta = 0), TtAxis.BADGE, 2)
        assertEquals(2, badgeNext.badge)
        assertEquals(3, badgeNext.meta)
    }

    @Test
    fun `pickAxis_角点与折角冲突时互相让位_不再确认后弹回无`() {
        val cornerDecor = TtPresets.pickAxis(TtSlots(), TtAxis.DECOR, 3)
        assertEquals(3, cornerDecor.decor)
        val fold = TtPresets.pickAxis(cornerDecor, TtAxis.BADGE, 1)
        assertEquals("折角点了必须生效", 1, fold.badge)
        assertEquals("冲突的角点装饰当场降到无", 0, fold.decor)
    }

    @Test
    fun `pickAxis_无色与色块冲突_选色块自动恢复四色_选细线淡底斜纹不被吞`() {
        val colorless = TtPresets.pickAxis(TtSlots(), TtAxis.TONE, 2)
        assertEquals(2, colorless.tone)
        val solid = TtPresets.pickAxis(colorless, TtAxis.SHAPE, 3)
        assertEquals(3, solid.shape)
        assertEquals(0, solid.tone)

        for (decor in intArrayOf(5, 6)) {
            val s = TtPresets.pickAxis(TtSlots(shape = 2), TtAxis.DECOR, decor)
            assertEquals("细线框下选淡底/斜纹也要生效", decor, s.decor)
        }
    }

    @Test
    fun `focusAxisAfterChange_切到洛伦兹后轨迹点子轴自动回图形轴`() {
        val lissajous = TtSlots(tess = 2)
        assertEquals(TtAxis.TRAIL, TtPresets.focusAxisAfterChange(TtAxis.TRAIL, lissajous))
        val lorenz = TtSlots(tess = 6)
        assertEquals(TtAxis.TESS, TtPresets.focusAxisAfterChange(TtAxis.TRAIL, lorenz))
        assertEquals(TtAxis.TESS, TtPresets.focusAxisAfterChange(TtAxis.TESS_MODE, lorenz))
        assertEquals(TtAxis.TESS, TtPresets.focusAxisAfterChange(TtAxis.DENSITY, TtSlots(tess = 0)))
        assertEquals(TtPresets.shownAxes(lorenz), listOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 15))
        assertEquals(16, TtPresets.shownAxes(TtSlots(tess = 2)).size)
        assertEquals(15, TtPresets.shownAxes(TtSlots(tess = 1)).size)
    }

    @Test
    fun `动效与缓移参数确保肉眼可辨_单墨统一走tone`() {
        assertTrue("底纹缓移周期不能慢到像静止（旧 48s）", TtPresets.BACKDROP_DRIFT_PERIOD_MS in 4000..10000)
        assertEquals(0f, TtPresets.motionAlpha(0, 1f))
        assertTrue(TtPresets.motionAlpha(1, 1f) - TtPresets.motionAlpha(1, 0f) >= 0.15f)
        assertTrue(TtPresets.motionUsesPaperVeil(2))
        assertTrue(!TtPresets.motionUsesPaperVeil(1))

        for (tone in 0..3) assertEquals(tone, TtPresets.effectiveTint(TtSlots(tone = tone)))
    }

    @Test
    fun `m64新轴取值_形状装饰底纹质地往返与钳制`() {
        // 新形状 6 票根、7 胶囊；新装饰 7 右脊；新底纹 5 方格；新质地 0..4
        val s = TtSlots()
        assertEquals(6, TtPresets.axisValue(TtPresets.withAxis(s, TtAxis.SHAPE, 6), TtAxis.SHAPE))
        assertEquals(7, TtPresets.axisValue(TtPresets.withAxis(s, TtAxis.DECOR, 7), TtAxis.DECOR))
        assertEquals(5, TtPresets.axisValue(TtPresets.withAxis(s, TtAxis.BACKDROP, 5), TtAxis.BACKDROP))
        assertEquals(4, TtPresets.axisValue(TtPresets.withAxis(s, TtAxis.TEX, 4), TtAxis.TEX))
        // resolve 上限跟随 TtAxis.sizes，超界收进合法档而不是写死的旧上限 5
        val r = TtPresets.resolve(0, TtOverrides(shape = 99, decor = 99, backdrop = 99, tex = 99))
        assertEquals(7, r.shape)
        assertEquals(7, r.decor)
        assertEquals(5, r.backdrop)
        assertEquals(4, r.tex)
    }

    @Test
    fun `外部预设码往返一致_越界与未知键容错_错版本拒绝`() {
        val custom = TtSlots(
            shape = 6, decor = 7, meta = 1, badge = 0, erosion = 0, motion = 0, tone = 0,
            header = 2, grid = 0, backdrop = 5, bgMotion = true,
            tess = 2, tessMode = 4, trail = 1, density = 1, tex = 3,
        )
        val code = TtPresets.encode(custom, name = "票根实验")
        assertTrue(code.startsWith("enr1 "))
        assertEquals("票根实验", TtPresets.decodeName(code))
        assertEquals(custom, TtPresets.decode(code))

        // 越界钳制、未知键忽略、乱序也认
        val messy = "enr1 shape=99 tex=3 unknownKey=5 backdrop=5"
        val m = TtPresets.decode(messy)!!
        assertEquals(7, m.shape)
        assertEquals(3, m.tex)
        assertEquals(5, m.backdrop)
        assertEquals(1, m.decor) // 缺省键走默认

        // 版本不对 / 空串 / 垃圾输入一律 null，不猜
        assertEquals(null, TtPresets.decode("enr0 shape=3"))
        assertEquals(null, TtPresets.decode(""))
        assertEquals(null, TtPresets.decode("随便一段话"))
    }

    @Test
    fun `底纹行区间严格对齐网格几何_不重叠不跨时段条`() {
        val rowH = 100f
        val bandH = 14f
        val segs = cn.dkarbon.enroute.ui.timetable.backdropRowSegments(rowH, bandH)
        assertEquals(6, segs.size)
        assertEquals(14f, segs[0].first, 1e-4f)
        assertEquals(114f, segs[1].first, 1e-4f)
        assertEquals(228f, segs[2].first, 1e-4f)
        assertEquals(328f, segs[3].first, 1e-4f)
        assertEquals(442f, segs[4].first, 1e-4f)
        assertEquals(542f, segs[5].first, 1e-4f)
        for (i in 1 until segs.size) {
            val prevBottom = segs[i - 1].first + segs[i - 1].second
            val gap = segs[i].first - prevBottom
            assertTrue("相邻大节之间必须隔 0（同时段）或一条时段条（跨时段），实际 $gap", gap == 0f || gap == bandH)
        }
    }
}
