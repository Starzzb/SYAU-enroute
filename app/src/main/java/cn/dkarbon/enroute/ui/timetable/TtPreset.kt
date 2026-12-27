package cn.dkarbon.enroute.ui.timetable

import androidx.compose.runtime.Immutable

/**
 * 课表格子的「槽位」取值（m41）。
 *
 * 一个格子 = 七条正交轴叠出来，换一条就换一种长相，不用换组件：
 * shape × decor × meta × badge × erosion × motion × tone。
 * 布局侧另有 header / grid / backdrop / bgMotion 四条轴，背景图形另有 tess 四条子轴，
 * m64 起再加一条卡面质地 [TtSlots.tex]。
 *
 * 全部用 Int 存：设置页的 SegRow 直接按序号选中，
 * 存进 SharedPreferences 也不用序列化。**序号就是契约，改动要同步改测试。**
 */
@Immutable
data class TtSlots(
    /** 0 方卡 / 1 便签 / 2 细线 / 3 色块 / 4 标签 / 5 硬卡 / 6 票根 / 7 胶囊 */
    val shape: Int = 0,
    /** 0 无 / 1 左脊 / 2 顶帽 / 3 角点 / 4 底线 / 5 淡底 / 6 斜纹 / 7 右脊 */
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
    /** 0 无 / 1 横线 / 2 田垄 / 3 复相 / 4 纯色 / 5 方格 */
    val backdrop: Int = 0,
    /** 背景缓慢移动（与 backdrop 正交：关动效 ≠ 换纯色） */
    val bgMotion: Boolean = false,
    /**
     * 表格底下的数学图形（m46 起它不再只是超立方体的浓淡）。
     *
     * 0 不显示 / 1 超立方体 / 2 利萨茹结 / 3 环面纽结 / 4 莫比乌斯带 / 5 球面谐波 / 6 洛伦兹。
     * 字段名与 prefs 键沿用 `tess`：改名要动 SharedPreferences 迁移与十几处调用，
     * 而序号本来就是契约，多一条迁移反而更容易错。
     */
    val tess: Int = 1,
    /**
     * 图形怎么动。0 自播放 / 1 手势 / 2 反向双转 / 3 定格 / 4 正交投影 / 5 陀螺仪。
     *
     * 洛伦兹不看这一条：混沌轨迹永不重复，它自己往前走（见 [cn.dkarbon.enroute.ui.common.MathFigure.LORENZ]）。
     */
    val tessMode: Int = 0,
    /** 轨迹点：0 尾迹 / 1 尾迹+环 / 2 等距 / 3 无。只在有循迹点的图形上出现 */
    val trail: Int = 0,
    /**
     * 浓淡：0 淡 / 1 中 / 2 浓。
     *
     * 默认给 2（浓）：曲线的印刷浓淡值 0.30/0.42/0.55 是「线本身有多黑」，
     * 落到课表页还要再乘一层近实远虚（0.55~1.0），中档实际只有 0.08~0.15，
     * 被格线和课卡一压就看不见了 —— 真机上看过之后把默认档抬到最浓。
     */
    val density: Int = 2,
    /**
     * 卡面质地（m64 新增轴）：0 无 / 1 点阵 / 2 细格 / 3 密斜纹 / 4 纸纤维。
     *
     * 与「装饰」轴分工：装饰是**有方向的记号**（左脊、顶帽、角点、底线、淡底、三根斜纹、右脊），
     * 质地是**满铺的底纹**，永远画在底色之上、文字之下，不吃字。
     * 序号追加在最后一条，老数据没有这一项时默认 0（无），升级零变化。
     */
    val tex: Int = 0,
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
    /** 表格底下的数学图形（不显示 / 超立方体 / 利萨茹结 / 环面纽结 / 莫比乌斯带 / 球面谐波 / 洛伦兹） */
    const val TESS = 11
    /** 图形的动法 —— 它是 TESS 的子轴，且不同图形显示的子项不同（见 [childrenOf]） */
    const val TESS_MODE = 12
    /** 轨迹点 —— 只有利萨茹结与环面纽结有 */
    const val TRAIL = 13
    /** 浓淡 —— 不显示时没有意义 */
    const val DENSITY = 14
    /** 卡面质地（m64）：满铺底纹，与装饰轴的「记号」分工 */
    const val TEX = 15

    /** 每条轴的取值个数 —— 序号 0..n-1，与 [options] 一一对应 */
    val sizes = intArrayOf(8, 8, 4, 3, 4, 3, 4, 3, 3, 6, 2, 7, 6, 4, 3, 5)
    val names = arrayOf(
        "形状", "装饰", "字段", "角标", "侵蚀", "动效", "底色",
        "页头", "行距", "底纹", "底纹动效", "图形", "驱动方式", "轨迹点", "浓淡", "质地",
    )
    val options = arrayOf(
        arrayOf("方卡", "便签", "细线", "色块", "标签", "硬卡", "票根", "胶囊"),
        arrayOf("无", "左脊", "顶帽", "角点", "底线", "淡底", "斜纹", "右脊"),
        arrayOf("三行", "同行", "底栏", "只课名"),
        arrayOf("无", "折角", "斜纹带"),
        arrayOf("不褪", "上褪", "斜线", "整块淡"),
        arrayOf("关", "呼吸", "褪色呼吸"),
        arrayOf("四色", "单墨", "无色", "墨底"),
        arrayOf("紧凑", "标准", "舒展"),
        arrayOf("紧凑", "标准", "宽松"),
        arrayOf("无", "横线", "田垄", "复相", "纯色", "方格"),
        arrayOf("关", "缓移"),
        arrayOf("不显示", "超立方体", "利萨茹结", "环面纽结", "莫比乌斯带", "球面谐波", "洛伦兹"),
        arrayOf("自播放", "手势", "反向双转", "定格", "正交投影", "陀螺仪"),
        arrayOf("尾迹", "尾迹+环", "等距", "无"),
        arrayOf("淡", "中", "浓"),
        arrayOf("无", "点阵", "细格", "斜纹", "纸纤维"),
    )

    /**
     * 子轴关系：把 [TESS_MODE] / [TRAIL] / [DENSITY] 标成 [TESS] 的子项。
     *
     * 设置页据此把它们缩进一级 —— 关系写在这里而不是界面里，
     * 是因为渲染层同样要按它做钳制（[TtPresets.sanitize]）。
     *
     * 「是不是子项」与「这一档图形有没有它」是两件事：前者是版式（永远缩进），
     * 后者是可见性，由 [childrenOf] 决定。莫比乌斯带没有轨迹点，就不该出现那一行。
     */
    fun parentOf(axis: Int): Int = if (axis in TESS_MODE..DENSITY) TESS else -1

    /**
     * 某一档图形在设置页里配哪几条子项。
     *
     * 三种情况各不一样，硬凑成同一条会逼着用户配没有效果的东西：
     *   · 超立方体 / 莫比乌斯带 / 球面谐波：形状本身没有循迹点，只有驱动与浓淡；
     *   · 利萨茹结 / 环面纽结：一条闭曲线上有「点跑到哪」，所以多一条轨迹点；
     *   · 洛伦兹：混沌轨迹自己走，驱动与浓淡对它都没意义，整块配置都不出现。
     */
    fun childrenOf(figure: Int): IntArray = when (figure) {
        1, 4, 5 -> intArrayOf(TESS_MODE, DENSITY)
        2, 3 -> intArrayOf(TESS_MODE, TRAIL, DENSITY)
        else -> intArrayOf()
    }

    /** 这一条子轴在当前图形下要不要出现（设置页渲染用） */
    fun showsChild(figure: Int, axis: Int): Boolean = childrenOf(figure).contains(axis)
}

/** 预设套数（ViewModel 里做上限钳制用）；与 [TtPresets.ALL] 的大小由 init 断言钉死 */
const val TtPresetCount = 12

/** 默认预设下标：2026-12-26 主人拍板「农事」（field，列表第 7 项）。前两套序号被迁移规则钉死不能重排。 */
const val TtDefaultPresetIndex = 7

/** decor = 左脊的序号，migration 要用 */
const val TtDecorSpine = 1

/** 一档预设：名字 + 整套槽位取值。预设 = 「一次把 16 条轴写成某一组具体值」。 */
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
 * 2026-11-23 再定：界面里不再有「跟随」这一枚 —— 预设点下去就把 16 条轴写成具体值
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
    val trail: Int = -1,
    val density: Int = -1,
    /** m64 新增：卡面质地；老数据没有这一项时是 -1（跟随预设） */
    val tex: Int = -1,
)

object TtPresets {

    /**
     * 十二套预设，顺序即设置页顺序。每套 = 16 条轴的一组具体取值，点下去整组写入。
     *
     * ## 怎么来的
     *
     * 主人定：「根据组件自己搭配出几条预设出来要大方明了」。
     * 设计稿见 `docs/设计-课表卡片-预设扩充方案-2026-11-30.md`：先给每条轴每个取值标「视觉性格」，
     * 再按「密 → 疏 / 冷 → 暖」排一张矩阵，在空档里各放一套，互不重叠。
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
     * m64 追加的四套专门吃新轴（新形状 / 新装饰 / 新底纹 / 新质地）：
     *   8 ticket 票根 —— 票根缺口 + 右脊 + 同行 + 方格底纹 + 点阵质地（像一张副券）
     *   9 blueprint 蓝图 —— 细线 + 角点 + 单墨 + 方格底纹 + 细格质地 + 定格球面谐波（制图稿）
     *  10 kraft 牛皮纸 —— 方卡 + 淡底 + 底栏 + 宽松 + 纯色底 + 纸纤维质地 + 莫比乌斯带（牛皮纸袋）
     *  11 stamp 邮票 —— 胶囊 + 顶帽 + 只课名 + 无色 + 复相 + 点阵质地 + 带轨迹点的利萨茹结（齿孔邮票）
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
                tess = 1, tessMode = 0, density = 0,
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
                tess = 1, tessMode = 3, density = 0,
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
                // 墨底上要能看见，所以用最浓一档（旧的「亮线」在新语义里换成了浓淡=浓）
                tess = 1, tessMode = 0, density = 2,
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
                tess = 1, tessMode = 4, density = 0,
            ),
        ),
        TtPreset(
            id = "ticket",
            label = "票根",
            note = "票根缺口 + 右脊 + 同行 + 方格底纹 + 点阵质地，像一张副券",
            slots = TtSlots(
                shape = 6, decor = 7, meta = 1, badge = 0,
                erosion = 0, motion = 0, tone = 0,
                header = 1, grid = 1, backdrop = 5, bgMotion = false,
                tess = 0, tessMode = 3, density = 2, tex = 1,
            ),
        ),
        TtPreset(
            id = "blueprint",
            label = "蓝图",
            note = "细线 + 角点 + 单墨 + 方格底纹 + 细格质地，制图稿",
            slots = TtSlots(
                shape = 2, decor = 3, meta = 0, badge = 0,
                erosion = 0, motion = 0, tone = 1,
                header = 0, grid = 0, backdrop = 5, bgMotion = false,
                tess = 5, tessMode = 3, trail = 0, density = 1, tex = 2,
            ),
        ),
        TtPreset(
            id = "kraft",
            label = "牛皮纸",
            note = "方卡 + 淡底 + 底栏 + 宽松 + 纸纤维质地，牛皮纸袋",
            slots = TtSlots(
                shape = 0, decor = 5, meta = 2, badge = 0,
                erosion = 0, motion = 0, tone = 0,
                header = 2, grid = 2, backdrop = 4, bgMotion = false,
                tess = 4, tessMode = 0, trail = 0, density = 1, tex = 4,
            ),
        ),
        TtPreset(
            id = "stamp",
            label = "邮票",
            note = "胶囊 + 顶帽 + 只课名 + 无色 + 复相 + 点阵质地，齿孔邮票",
            slots = TtSlots(
                shape = 7, decor = 2, meta = 3, badge = 0,
                erosion = 0, motion = 0, tone = 2,
                header = 1, grid = 1, backdrop = 3, bgMotion = false,
                tess = 2, tessMode = 0, trail = 1, density = 1, tex = 1,
            ),
        ),
    )

    /** 每一套预设的槽位都必须已经是 sanitize 之后的形态：点下去写什么、画面就是什么 */
    init {
        require(ALL.size == TtPresetCount) { "预设套数与 TtPresetCount 不一致：${ALL.size} vs $TtPresetCount" }
        require(ALL.getOrNull(TtDefaultPresetIndex)?.id == "field") { "默认预设必须是「农事」(field)" }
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
     * 把一套槽位展开成 16 条**显式**覆盖值。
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
        trail = slots.trail,
        density = slots.density,
        tex = slots.tex,
    )

    /** 预设 + 覆盖 → 最终槽位，并就地消掉互斥组合。 */
    fun resolve(presetIndex: Int, o: TtOverrides): TtSlots {
        val base = of(presetIndex).slots
        // 上限一律查 TtAxis.sizes，不写死数字：新增取值忘了改这里会「选了没反应」，
        // 而钳制是静默的，测试也不容易发现。
        fun pick(ov: Int, fallback: Int, axis: Int): Int =
            if (ov < 0) fallback else ov.coerceIn(0, TtAxis.sizes[axis] - 1)
        var s = base.copy(
            shape = pick(o.shape, base.shape, TtAxis.SHAPE),
            decor = pick(o.decor, base.decor, TtAxis.DECOR),
            meta = pick(o.meta, base.meta, TtAxis.META),
            badge = pick(o.badge, base.badge, TtAxis.BADGE),
            erosion = pick(o.erosion, base.erosion, TtAxis.EROSION),
            motion = pick(o.motion, base.motion, TtAxis.MOTION),
            tone = pick(o.tone, base.tone, TtAxis.TONE),
            header = pick(o.header, base.header, TtAxis.HEADER),
            grid = pick(o.grid, base.grid, TtAxis.GRID),
            backdrop = pick(o.backdrop, base.backdrop, TtAxis.BACKDROP),
            bgMotion = if (o.bgMotion < 0) base.bgMotion else o.bgMotion == 1,
            tess = pick(o.tess, base.tess, TtAxis.TESS),
            tessMode = pick(o.tessMode, base.tessMode, TtAxis.TESS_MODE),
            trail = pick(o.trail, base.trail, TtAxis.TRAIL),
            density = pick(o.density, base.density, TtAxis.DENSITY),
            tex = pick(o.tex, base.tex, TtAxis.TEX),
        )
        s = sanitize(s)
        return s
    }

    /**
     * 互斥消解。规则不是审美偏好，是**算得出来的冲突**：
     *   · 斜纹带贴顶边，会吃掉「只课名」以外的任何一行——所以带子出现时 meta 必须只课名；
     *   · 折角与角点抢同一个右上角，两条都要就互相盖住；
     *   · （2026-12-24 取消）细线框不再禁淡底与斜纹：两者都能画在描边内，点下去必须看得见；
     *   · 无色 + 色块 = 色块退化成描边（否则「无色」这个选项等于没作用）。
     */
    fun sanitize(s: TtSlots): TtSlots {
        var r = s
        if (r.badge == 2) r = r.copy(meta = 3)
        if (r.decor == 3 && r.badge == 1) r = r.copy(badge = 0)
        // 细线框（shape==2）允许淡底与斜纹（画在描边内、文字之下），不再悄悄把 decor 改写成 0。

        if (r.tone == 2 && r.shape == 3) r = r.copy(shape = 0)
        // 超立方体那两条**不做**互斥：不显示时把动法强制定格，等于用户开回来时
        // 发现选的档被偷偷换成定格、值被吃掉了（整合稿 §3「子轴：不是互斥，是锁」）。
        // 锁只在设置页那一行上表达：整行置灰、点不动、不显示选中值。
        return r
    }

    /**
     * 「选择确认必须有效果」（2026-12-24）：用户在设置页**点下某个取值确认**时调用，
     * 一次把目标轴与相关联的冲突轴一起写成合法值并返回最终槽位。
     *
     * 旧 `setTtOverride` 只写单轴覆盖位，冲突留给后续 `sanitize` 悄悄改：
     *   · 角标选了「斜纹带」后 `badge=2` 把 `meta` 永久锁死在「只课名」，再点「三行 / 同行 / 底栏」
     *     存是存进去了，渲染出来却永远是「只课名」；
     *   · 装饰选了「角点」时，点「折角」被 `sanitize` 直接弹回「无」，确认了个寂寞。
     * 现在把冲突的**另一方**当场降到无冲突档（并同步到 `prefs`），保证目标轴 `axisValue == value`。
     */
    fun pickAxis(s: TtSlots, axis: Int, value: Int): TtSlots {
        val max = TtAxis.sizes.getOrElse(axis) { 0 }
        if (value !in 0 until max) return s
        var r = withAxis(s, axis, value)
        if (axis == TtAxis.META && value != 3 && r.badge == 2) r = r.copy(badge = 0)
        if (axis == TtAxis.BADGE && value == 1 && r.decor == 3) r = r.copy(decor = 0)
        if (axis == TtAxis.SHAPE && value == 3 && r.tone == 2) r = r.copy(tone = 0)
        return sanitize(r)
    }

    /** 当前图形下在设置页里可见的轴序号（母轴 + 当前图形支持的子轴） */
    fun shownAxes(s: TtSlots): List<Int> = (0 until TtAxis.sizes.size).filter { axis ->
        TtAxis.parentOf(axis) < 0 || TtAxis.showsChild(s.tess, axis)
    }

    /**
     * 工作台「当前精调轴」在图形切换后的安全落点：
     * 若当前精调的子轴被新图形收起（例如从利萨茹切到洛伦兹时的轨迹点），自动回到「图形」轴，
     * 绝不让画廊停在一个已经看不见、选了也不显示的轴上。
     */
    fun focusAxisAfterChange(current: Int, s: TtSlots): Int =
        if (current in 0 until TtAxis.sizes.size && shownAxes(s).contains(current)) current else TtAxis.TESS

    /** 底纹缓移一个行高周期的毫秒数：旧值 48s 太慢（每秒约 2dp，肉眼看成静止），6s 一格舒缓且确实在动 */
    const val BACKDROP_DRIFT_PERIOD_MS: Int = 6000

    /** 呼吸 / 褪色呼吸覆盖层透明度波幅：旧值 6% 叠色，用户肉眼基本看不见 */
    fun motionAlpha(mode: Int, wave: Float): Float {
        val w = wave.coerceIn(0f, 1f)
        return when (mode) {
            1 -> 0.12f + 0.22f * w
            2 -> 0.08f + 0.26f * w
            else -> 0f
        }
    }

    /** 褪色呼吸用「纸色薄雾」呼吸，呼吸用「家族色薄雾」呼吸，两者静态帧就能区分 */
    fun motionUsesPaperVeil(mode: Int): Boolean = mode == 2

    /** 「底色」轴唯一真值：格子一律吃 `slots.tone`（0..3），不再与旧 `ttCardTint` 分家 */
    fun effectiveTint(s: TtSlots): Int = s.tone.coerceIn(0, 3)

    /**
     * 某个取值在当前组合下**选了就算数**吗（不会被 [sanitize] 改写成别的）。
     *
     * 设置页据此把「选了也白选」的取值盖一层斜纹罩。写成纯函数是为了让单测能
     * 全轴 × 全取值遍历锁住它 —— 原来这段判据只在 UI 里，测试保护不到。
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
        TtAxis.TRAIL -> s.copy(trail = value)
        TtAxis.DENSITY -> s.copy(density = value)
        TtAxis.TEX -> s.copy(tex = value)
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
        TtAxis.TRAIL -> s.trail
        TtAxis.DENSITY -> s.density
        TtAxis.TEX -> s.tex
        else -> 0
    }

    // ───────────────────────── 外部预设码（m64）─────────────────────────

    /**
     * 外部预设码的版本标记。改格式就换版本号，旧码一律拒绝而不是猜。
     */
    const val CODEC_VERSION = "enr1"

    /** 码里用的键名，顺序即 [encode] 的输出顺序；与 [TtOverrides] 的字段一一对应 */
    private val CODEC_KEYS = arrayOf(
        "shape", "decor", "meta", "badge", "erosion", "motion", "tone",
        "header", "grid", "backdrop", "bgMotion", "tess", "tessMode", "trail", "density", "tex",
    )

    /**
     * 把一套槽位写成**人能手改**的外部预设码。
     *
     * 主人 2026-12-26 要的是「配置外部预设之后我来检查」——所以码不是压缩串，而是
     * `键=值` 的一行文本：改哪个键、填几、贴回来即可。值越界由 [decode] 钳制，不炸。
     *
     * 例：`enr1 shape=6 decor=7 meta=1 badge=0 … tex=1`
     */
    fun encode(slots: TtSlots, name: String = ""): String = buildString {
        append(CODEC_VERSION)
        if (name.isNotBlank()) append(" name=").append(name.replace(' ', '_'))
        for ((i, key) in CODEC_KEYS.withIndex()) {
            append(' ').append(key).append('=').append(axisValue(slots, i))
        }
    }

    /**
     * 解析外部预设码 → 一套槽位；认不出来返回 null（调用方据此提示「码不对」，不猜）。
     *
     * 宽容度：键顺序随意、未知键忽略、缺省键取 [TtSlots] 默认值、值越界钳到合法档。
     * 严格度：版本标记必须对得上 —— 语义变了就不能按老格式硬解。
     */
    fun decode(code: String): TtSlots? {
        val tokens = code.trim().split(Regex("[\\s,;]+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return null
        if (!tokens.first().equals(CODEC_VERSION, ignoreCase = true)) return null
        var s = TtSlots()
        for (tok in tokens.drop(1)) {
            val eq = tok.indexOf('=')
            if (eq <= 0) continue
            val key = tok.substring(0, eq)
            val raw = tok.substring(eq + 1)
            if (key == "name") continue
            val axis = CODEC_KEYS.indexOf(key)
            if (axis < 0) continue
            val v = raw.toIntOrNull() ?: continue
            val max = TtAxis.sizes[axis] - 1
            s = withAxis(s, axis, v.coerceIn(0, max))
        }
        return sanitize(s)
    }

    /** 外部预设码里的名字（没有就空串） */
    fun decodeName(code: String): String {
        val tok = code.trim().split(Regex("[\\s,;]+")).firstOrNull { it.startsWith("name=") } ?: return ""
        return tok.removePrefix("name=").replace('_', ' ')
    }
}
