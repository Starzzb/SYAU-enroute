package cn.dkarbon.enroute.ui.timetable

import androidx.compose.runtime.Immutable

/**
 * 课表格子的「槽位」取值（m41）。
 *
 * 一个格子 = 七条正交轴叠出来，换一条就换一种长相，不用换组件：
 * shape × decor × meta × badge × erosion × motion × tone。
 * 布局侧另有 header / grid / backdrop / bgMotion 四条轴。
 *
 * 全部用 Int 存：设置页的 SegRow 直接按序号选中，
 * 存进 SharedPreferences 也不用序列化。**序号就是契约，改动要同步改测试。**
 */
@Immutable
data class TtSlots(
    /** 0 方卡 / 1 便签 / 2 细线 / 3 色块 / 4 标签 / 5 硬卡（0 圆角 + 实边） */
    val shape: Int = 0,
    /** 0 无 / 1 左脊 / 2 顶帽 / 3 角点 / 4 底线 / 5 淡底 / 6 斜纹 */
    val decor: Int = 1,
    /** 0 三行 / 1 同行 / 2 底栏 / 3 只课名 */
    val meta: Int = 0,
    /** 0 无 / 1 折角 / 2 斜纹带 */
    val badge: Int = 0,
    /** 0 不褪 / 1 上褪 / 2 斜线 / 3 整块淡 */
    val erosion: Int = 1,
    /** 0 关 / 1 呼吸 / 2 褪色呼吸 */
    val motion: Int = 0,
    /** 0 四色 / 1 单墨 / 2 无色 / 3 墨底（深墨底 + 纸白字，深浅主题都暗下去） */
    val tone: Int = 0,
    /** 0 紧凑 / 1 标准 / 2 舒展 */
    val header: Int = 1,
    /** 0 紧凑 / 1 标准 / 2 宽松（行高） */
    val grid: Int = 1,
    /** 0 无 / 1 横线 / 2 田垄 / 3 复相 / 4 纯色 */
    val backdrop: Int = 0,
    /** 背景缓慢移动（与 backdrop 正交：关动效 ≠ 换纯色） */
    val bgMotion: Boolean = false,
    /** 超立方体：0 不显示 / 1 淡线 / 2 亮线 */
    val tess: Int = 1,
    /** 它的动法：0 自由旋转 / 1 跟手横滑 / 2 反向双转 / 3 定格 / 4 正交投影 */
    val tessMode: Int = 0,
)

/** 覆盖位序号。设置页、ViewModel、渲染层共用这一份，不各写各的。 */
object TtAxis {
    const val SHAPE = 0
    const val DECOR = 1
    const val META = 2
    const val BADGE = 3
    const val EROSION = 4
    const val MOTION = 5
    const val TONE = 6
    const val HEADER = 7
    const val GRID = 8
    const val BACKDROP = 9
    const val BG_MOTION = 10
    /** 超立方体本体（不显示 / 淡线 / 亮线） */
    const val TESS = 11
    /** 它的动法 —— TESS 的子轴：TESS=0 时整条锁死在「定格」 */
    const val TESS_MODE = 12
    /** 每条轴的取值个数 —— 序号 0..n-1，与 [options] 一一对应 */
    val sizes = intArrayOf(6, 7, 4, 3, 4, 3, 4, 3, 3, 5, 2, 3, 5)
    val names = arrayOf(
        "形状", "装饰", "字段", "角标", "侵蚀", "动效", "底色",
        "页头", "行距", "底纹", "底纹动效", "超立方体", "转动逻辑",
    )
    val options = arrayOf(
        arrayOf("方卡", "便签", "细线", "色块", "标签", "硬卡"),
        arrayOf("无", "左脊", "顶帽", "角点", "底线", "淡底", "斜纹"),
        arrayOf("三行", "同行", "底栏", "只课名"),
        arrayOf("无", "折角", "斜纹带"),
        arrayOf("不褪", "上褪", "斜线", "整块淡"),
        arrayOf("关", "呼吸", "褪色呼吸"),
        arrayOf("四色", "单墨", "无色", "墨底"),
        arrayOf("紧凑", "标准", "舒展"),
        arrayOf("紧凑", "标准", "宽松"),
        arrayOf("无", "横线", "田垄", "复相", "纯色"),
        arrayOf("关", "缓移"),
        arrayOf("不显示", "淡线", "亮线"),
        arrayOf("自由旋转", "跟手横滑", "反向双转", "定格", "正交投影"),
    )

    /**
     * 子轴关系：把 [TESS_MODE] 标成 [TESS] 的子项。
     *
     * 设置页据此把「转动逻辑」缩进一级、并在超立方体不显示时把整行置灰 ——
     * 关系写在这里而不是界面里，是因为渲染层同样要按它做钳制（[TtPresets.sanitize]）。
     */
    fun parentOf(axis: Int): Int = if (axis == TESS_MODE) TESS else -1
}

/** 预设套数（ViewModel 里做上限钳制用） */
const val TtPresetCount = 8

/** decor = 左脊的序号，migration 要用 */
const val TtDecorSpine = 1

/** 一档预设：名字 + 整套槽位取值。预设 = 「一次把 13 条轴写成某一组具体值」。 */
@Immutable
data class TtPreset(
    val id: String,
    val label: String,
    val note: String,
    val slots: TtSlots,
    /**
     * 版式标记：0 常规 / 1 账页。
     *
     * 只影响与格子无关的版面（页头质感、未排课行），**格子一律由 [slots] 决定** ——
     * m41b 之前它是 `tt_card_layout` 这个独立开关，会让格子绕开 slots 走另一条渲染分支，
     * 结果设置页怎么调格子都不变。现在它只是预设的一部分。
     */
    val layout: Int = 0,
)

/**
 * 槽位覆盖：0..n = 具体取值，-1 = 沿用预设值。
 *
 * 主人 2026-11-21 定：「五个都暴露」—— 五套预设全部进设置页，每套下面还能逐轴改。
 * 2026-11-23 再定：界面里不再有「跟随」这一枚 —— 预设点下去就把 13 条轴写成具体值
 * （[TtPresets.explicit]），所以正常运行时这里不会出现 -1；-1 只是 [TtPresets.resolve]
 * 的兜底分支，供老数据与测试使用。
 */
@Immutable
data class TtOverrides(
    val shape: Int = -1,
    val decor: Int = -1,
    val meta: Int = -1,
    val badge: Int = -1,
    val erosion: Int = -1,
    val motion: Int = -1,
    val tone: Int = -1,
    val header: Int = -1,
    val grid: Int = -1,
    val backdrop: Int = -1,
    /** -1 跟随 / 0 关 / 1 开 */
    val bgMotion: Int = -1,
    val tess: Int = -1,
    val tessMode: Int = -1,
)

object TtPresets {

    /**
     * 八套预设，顺序即设置页顺序。每套 = 13 条轴的一组具体取值，点下去整组写入。
     *
     * ## 怎么来的（2026-11-30）
     *
     * 主人定：「根据组件自己搭配出几条预设出来要大方明了」。
     * 设计稿见 `docs/设计-课表卡片-预设扩充方案-2026-11-30.md`：先给 13 轴每个取值标「视觉性格」，
     * 再按「密 → 疏 / 冷 → 暖」排一张矩阵，在空档里各放一套，互不重叠：
     *
     *   0 hard 硬朗 —— 品牌正身：硬卡直角实边 + 左脊四色 + 田垄 + 淡线自由转（信息最满）
     *   1 ledger 账本 —— 细线 + 左脊 + 同行 + 单墨 + 横线格 + 账页版式（气质最统一）
     *   2 blank 留白 —— 细线 + 只课名 + 无色 + 宽松行距，全是减法（给讨厌装饰的人）
     *   3 poster 海报 —— 色块实底反白 + 斜纹带 + 纯色底纹（6 档里对比最强）
     *   4 sticky 便签 —— 便签缝 + 顶帽 + 折角 + 上褪 + 横线（手帐贴纸）
     *   5 paper 铅印 —— 硬卡 + 底线 + 三行 + 单墨 + 复相帘纹 + 紧凑（黑白校报）
     *   6 night 夜读 —— 墨底反白 + 细线 + 整块淡 + 褪色呼吸（浅色主题下也暗下去）
     *   7 field 农事 —— 方卡 + 左脊 + 三行 + 田垄缓移 + 正交投影（hard 的「活」版）
     *
     * 每套都先过了 [sanitize]：写进去的值不会一进界面就被互斥改掉。
     * 前两套的序号被迁移规则（[migrateIndex]）钉死，新增的只能往后排。
     */
    val ALL: List<TtPreset> = listOf(
        TtPreset(
            id = "hard",
            label = "硬朗",
            note = "直角实边 + 左脊四色 + 田垄底纹，最初的农业主题",
            slots = TtSlots(
                shape = 5, decor = 1, meta = 0, badge = 0,
                erosion = 0, motion = 0, tone = 0,
                header = 1, grid = 1, backdrop = 2, bgMotion = false,
                tess = 1, tessMode = 0,
            ),
        ),
        TtPreset(
            id = "ledger",
            label = "账本",
            note = "细线框 + 竖脊单墨 + 横线格，像一本账",
            layout = 1,
            slots = TtSlots(
                shape = 2, decor = 1, meta = 1, badge = 0,
                erosion = 0, motion = 0, tone = 1,
                header = 0, grid = 0, backdrop = 1, bgMotion = false,
                tess = 1, tessMode = 3,
            ),
        ),
        TtPreset(
            id = "blank",
            label = "留白",
            note = "细线描边 + 只课名 + 无色 + 宽松，全是减法",
            slots = TtSlots(
                shape = 2, decor = 0, meta = 3, badge = 0,
                erosion = 0, motion = 0, tone = 2,
                header = 2, grid = 2, backdrop = 0, bgMotion = false,
                tess = 0, tessMode = 3,
            ),
        ),
        TtPreset(
            id = "poster",
            label = "海报",
            note = "色块实底反白 + 斜纹带 + 纯色底纹，对比最强",
            slots = TtSlots(
                shape = 3, decor = 0, meta = 3, badge = 2,
                erosion = 0, motion = 0, tone = 0,
                header = 2, grid = 1, backdrop = 4, bgMotion = false,
                tess = 0, tessMode = 3,
            ),
        ),
        TtPreset(
            id = "sticky",
            label = "便签",
            note = "便签缝 + 顶帽 + 折角 + 上褪 + 横线，手帐贴纸",
            slots = TtSlots(
                shape = 1, decor = 2, meta = 2, badge = 1,
                erosion = 1, motion = 0, tone = 0,
                header = 1, grid = 2, backdrop = 1, bgMotion = false,
                tess = 0, tessMode = 3,
            ),
        ),
        TtPreset(
            id = "paper",
            label = "铅印",
            note = "硬卡 + 底线 + 三行 + 单墨 + 复相帘纹，黑白校报",
            slots = TtSlots(
                shape = 5, decor = 4, meta = 0, badge = 0,
                erosion = 0, motion = 0, tone = 1,
                header = 0, grid = 0, backdrop = 3, bgMotion = false,
                tess = 0, tessMode = 3,
            ),
        ),
        TtPreset(
            id = "night",
            label = "夜读",
            note = "墨底反白 + 细线 + 轻呼吸，夜里看一屏不刺眼",
            slots = TtSlots(
                shape = 2, decor = 1, meta = 1, badge = 0,
                // 墨底上再叠「整块淡 / 褪色呼吸」会把白字咬得读不出，所以这两档都不上
                erosion = 0, motion = 1, tone = 3,
                header = 1, grid = 1, backdrop = 0, bgMotion = false,
                tess = 2, tessMode = 0,
            ),
        ),
        TtPreset(
            id = "field",
            label = "农事",
            note = "方卡 + 左脊 + 三行 + 田垄缓移 + 正交投影，硬朗的活版",
            slots = TtSlots(
                shape = 0, decor = 1, meta = 0, badge = 0,
                erosion = 0, motion = 0, tone = 0,
                header = 1, grid = 1, backdrop = 2, bgMotion = true,
                tess = 1, tessMode = 4,
            ),
        ),
    )

    /** 八套预设里每一套的槽位都必须已经是 sanitize 之后的形态：点下去写什么、画面就是什么 */
    init {
        for (p in ALL) {
            val s = sanitize(p.slots)
            require(s == p.slots) { "预设 ${p.id} 的槽位没过 sanitize：${p.slots} → $s" }
        }
    }

    /**
     * m43 之前的五套（paper / ledger / dense / agenda / quiet）的槽位快照。
     *
     * 只为一件事存在：升级到「两套预设」时判断老用户到底动没动过逐轴设置 ——
     * 现存覆盖位与这张表里对应那一套完全相同 = 没动过，可以安全换成新预设；
     * 动过就保留他自己的取值，只挪预设序号。不是运行时数据源，别在这里调参。
     */
    internal val LEGACY_M43: List<TtSlots> = listOf(
        TtSlots(0, 1, 0, 0, 1, 0, 0, 1, 1, 0, false, 1, 0),
        TtSlots(3, 4, 1, 0, 0, 0, 1, 0, 0, 1, false, 2, 0),
        TtSlots(2, 0, 3, 0, 0, 0, 1, 0, 0, 0, false, 0, 3),
        TtSlots(1, 2, 2, 0, 3, 1, 0, 2, 2, 2, false, 1, 1),
        TtSlots(4, 5, 0, 0, 0, 0, 2, 1, 1, 3, true, 0, 3),
    )

    /**
     * 老预设序号 → 新序号。账页原样保留（1 → 1），其余四套并到「硬朗」（0）。
     *
     * 迁移只搬序号；要不要连槽位一起换由调用方判断（见 [LEGACY_M43]）。
     */
    fun migrateIndex(old: Int): Int = if (old == 1) 1 else 0

    fun of(index: Int): TtPreset = ALL[index.coerceIn(0, ALL.size - 1)]

    fun indexOf(id: String): Int = ALL.indexOfFirst { it.id == id }.coerceAtLeast(0)

    /** 某套预设的版式标记（0 常规 / 1 账页） */
    fun layoutOf(index: Int): Int = of(index).layout

    /**
     * 把一套槽位展开成 13 条**显式**覆盖值。
     *
     * 2026-11-23 主人定：设置页里的预设不是「跟随某个基准」，而是「选择对应字段的效果组合」。
     * 所以点预设 = 直接把这些值逐条写下去，界面任何一行都能读出一个确定值。
     */
    fun explicit(slots: TtSlots): TtOverrides = TtOverrides(
        shape = slots.shape,
        decor = slots.decor,
        meta = slots.meta,
        badge = slots.badge,
        erosion = slots.erosion,
        motion = slots.motion,
        tone = slots.tone,
        header = slots.header,
        grid = slots.grid,
        backdrop = slots.backdrop,
        bgMotion = if (slots.bgMotion) 1 else 0,
        tess = slots.tess,
        tessMode = slots.tessMode,
    )

    /** 预设 + 覆盖 → 最终槽位，并就地消掉互斥组合。 */
    fun resolve(presetIndex: Int, o: TtOverrides): TtSlots {
        val base = of(presetIndex).slots
        fun pick(ov: Int, fallback: Int, max: Int): Int =
            if (ov < 0) fallback else ov.coerceIn(0, max)
        var s = base.copy(
            shape = pick(o.shape, base.shape, 5),
            decor = pick(o.decor, base.decor, 6),
            meta = pick(o.meta, base.meta, 3),
            badge = pick(o.badge, base.badge, 2),
            erosion = pick(o.erosion, base.erosion, 3),
            motion = pick(o.motion, base.motion, 2),
            tone = pick(o.tone, base.tone, 3),
            header = pick(o.header, base.header, 2),
            grid = pick(o.grid, base.grid, 2),
            backdrop = pick(o.backdrop, base.backdrop, 4),
            bgMotion = if (o.bgMotion < 0) base.bgMotion else o.bgMotion == 1,
            tess = pick(o.tess, base.tess, 2),
            tessMode = pick(o.tessMode, base.tessMode, 4),
        )
        s = sanitize(s)
        return s
    }

    /**
     * 互斥消解。规则不是审美偏好，是**算得出来的冲突**：
     *   · 斜纹带贴顶边，会吃掉「只课名」以外的任何一行——所以带子出现时 meta 必须只课名；
     *   · 折角与角点抢同一个右上角，两条都要就互相盖住；
     *   · 细线框没有填充面，淡底与斜纹没有意义（画了看不出，只会以为没生效）；
     *   · 无色 + 色块 = 色块退化成描边（否则「无色」这个选项等于没作用）。
     */
    fun sanitize(s: TtSlots): TtSlots {
        var r = s
        if (r.badge == 2) r = r.copy(meta = 3)
        if (r.decor == 3 && r.badge == 1) r = r.copy(badge = 0)
        if (r.shape == 2 && (r.decor == 5 || r.decor == 6)) r = r.copy(decor = 0)
        if (r.tone == 2 && r.shape == 3) r = r.copy(shape = 0)
        // 超立方体那两条**不做**互斥：不显示时把动法强制定格，等于用户开回来时
        // 发现选的档被偷偷换成定格、值被吃掉了（整合稿 §3「子轴：不是互斥，是锁」）。
        // 锁只在设置页那一行上表达：整行置灰、点不动、不显示选中值。
        return r
    }

    /**
     * 某个取值在当前组合下**选了就算数**吗（不会被 [sanitize] 改写成别的）。
     *
     * 设置页据此把「选了也白选」的取值盖一层斜纹罩。写成纯函数是为了让单测能
     * 13 轴 × 全取值遍历锁住它 —— 原来这段判据只在 UI 里，测试保护不到。
     */
    fun optionApplies(s: TtSlots, axis: Int, value: Int): Boolean =
        axisValue(sanitize(withAxis(s, axis, value)), axis) == value

    /** 把某条轴的取值写进一套槽位，其余轴不动（渲染层与设置页共用） */
    fun withAxis(s: TtSlots, axis: Int, value: Int): TtSlots = when (axis) {
        TtAxis.SHAPE -> s.copy(shape = value)
        TtAxis.DECOR -> s.copy(decor = value)
        TtAxis.META -> s.copy(meta = value)
        TtAxis.BADGE -> s.copy(badge = value)
        TtAxis.EROSION -> s.copy(erosion = value)
        TtAxis.MOTION -> s.copy(motion = value)
        TtAxis.TONE -> s.copy(tone = value)
        TtAxis.HEADER -> s.copy(header = value)
        TtAxis.GRID -> s.copy(grid = value)
        TtAxis.BACKDROP -> s.copy(backdrop = value)
        TtAxis.BG_MOTION -> s.copy(bgMotion = value == 1)
        TtAxis.TESS -> s.copy(tess = value)
        TtAxis.TESS_MODE -> s.copy(tessMode = value)
        else -> s
    }

    /** 读某条轴当前的取值 */
    fun axisValue(s: TtSlots, axis: Int): Int = when (axis) {
        TtAxis.SHAPE -> s.shape
        TtAxis.DECOR -> s.decor
        TtAxis.META -> s.meta
        TtAxis.BADGE -> s.badge
        TtAxis.EROSION -> s.erosion
        TtAxis.MOTION -> s.motion
        TtAxis.TONE -> s.tone
        TtAxis.HEADER -> s.header
        TtAxis.GRID -> s.grid
        TtAxis.BACKDROP -> s.backdrop
        TtAxis.BG_MOTION -> if (s.bgMotion) 1 else 0
        TtAxis.TESS -> s.tess
        TtAxis.TESS_MODE -> s.tessMode
        else -> 0
    }
}
