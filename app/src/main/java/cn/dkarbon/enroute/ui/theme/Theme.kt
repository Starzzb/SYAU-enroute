package cn.dkarbon.enroute.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * 视觉语言：**黑土 + 农机漆 + 田垄网格**（2026-11-10 重做，三位设计专家评审）。
 *
 * 上一版是「暖纸 + 墨 + 衬线字 + 细线」，主人判定「不应该这样设计，要硬朗 + 农业配色」。
 * 这一版的做法不是换几块颜色，而是换**结构**：
 *
 * | 维度 | 旧（文艺） | 新（硬朗） |
 * |---|---|---|
 * | 圆角 | 3–10dp | **全部 0** |
 * | 阴影 | 柔和 elevation | **无**（要立体用 [hardShadow] 2dp 硬投影） |
 * | 分割 | 极细半透明线 | **1dp 实心** `#D7D0C4` |
 * | 强调色 | 砖红点状使用 | **农械橘 `#C74E17`**，只占小面积（色条/图标/主按钮） |
 * | 底色 | 暖米白 `#F7F3EA` | 纸白偏灰 `#F5F2EC` / 暗色 `#100E0B` |
 * | 字体 | 衬线标题 + 无衬线正文 | **系统黑体 + 等宽数字**，字重 400/500/700/800 |
 * | 装饰 | 纸纹、毛边 | **零纹理零渐变**，靠网格和边线说话 |
 *
 * 名字保留 `Ink` / `InkTokens`（1792 行课表代码都依赖它们），只换值 —— 这样换肤
 * 不用改业务代码，也是唯一能在一天内落地的路径。
 */
object Ink {
    // ── 亮色（大面积是纸白与黑土）──
    val Paper = Soil.n50          // #F5F2EC 页面底
    val Card = Color(0xFFFAF8F4)  // 卡片面（比底略亮，靠 1dp 边线区分，不靠阴影）
    val CardAlt = Soil.n100       // #EDE8DF 次级面（表头、选中态）
    val Ink = Soil.n900           // #1A1611 正文（纯黑太硬，用带土的红黑）
    val InkSoft = Soil.n700       // #443E36 二级文字（原 n600，9.45:1）
    val InkFaint = Soil.n600      // #5F574C 三级文字（9–11sp 用这档，6.36:1；原 n500 只有 4.10:1）
    // 分割线/网格线。原 #D7D0C4 对纸底仅 1.37:1，调暗到同色相的 #8F7E61（纸 3.53 / 卡 3.72 / 卡Alt 3.23，≥3:1）
    val Rule = Color(0xFF8F7E61)

    // ── 语义色 ──
    val Brick = RustRed.n500         // #9B2417 错误、不及格
    val Slate = Steel.n500        // #345A66 信息、教务
    val Olive = Crop.n600         // #3F5A2E 进行中、通过
    val Amber = Wheat.n600        // #8F6713 警告、待办
    val Rust = Machine.n500       // #C74E17 主色/当前时间线/强调条

    // ── 暗色 ──
    val PaperDark = Soil.n950     // #100E0B（不是纯黑，留一点土色）
    val CardDark = Soil.n900      // #1A1611
    val CardAltDark = Soil.n800   // #2B2621
    val InkDark = Soil.n100       // #EDE8DF
    val InkSoftDark = Soil.n400   // #A1978A
    // 原 Soil.n500 #7E7468 对卡Alt 只有 3.27:1，提亮到同色相 #988D82（纸 5.94 / 卡 5.54 / 卡Alt 4.61，≥4.5:1）
    val InkFaintDark = Color(0xFF988D82)

    val BrickDark = RustRed.n200     // #E7A093
    val SlateDark = Steel.n200    // #A0B6BB
    val OliveDark = Crop.n200     // #BCC79B
    val AmberDark = Wheat.n300    // #DDB84D
    val RustDark = Machine.n300   // #EA8F5E
}

/**
 * 暗夜感知的 token 取值。
 *
 * 用法：`val t = InkTokens.current` 然后 `t.card` / `t.paper`。
 * ⚠️ 不要在 @Composable 之外引用 `Ink.Card` 渲染，那会写死浅色。
 * 新代码请优先用 [primary] / [accent] / [outline] / [hardShadow] 这几个新字段。
 */
@Immutable
data class InkTokenSet(
    // 旧的 12 个字段（课表/小组件在用，值已换成农业色板）
    val paper: Color,
    val card: Color,
    val cardAlt: Color,
    val ink: Color,
    val inkSoft: Color,
    val inkFaint: Color,
    val rule: Color,
    val brick: Color,
    val slate: Color,
    val olive: Color,
    val amber: Color,
    val rust: Color,
    val isDark: Boolean,
    // 新字段：硬朗体系专有
    /** 主色：农械橘。只用于 3–4dp 色条、图标、主按钮，不做大面积填充 */
    val primary: Color = Machine.n500,
    /** 装饰亮橙：当前时间线、进行中高亮（不承载文字） */
    val accent: Color = Machine.n400,
    /** 卡片描边（1dp） */
    val outline: Color = Soil.n300,
    /** 强调描边（2dp，用于「下一节课」主卡、对话框） */
    val outlineStrong: Color = Soil.n900,
    /** 硬投影颜色 */
    val hardShadow: Color = Soil.n900,
    /** 信息色（教务提示条） */
    val info: Color = Steel.n500,
    /** 信息条底色 */
    val infoBg: Color = Steel.n50,
    /** 功能键/卡片浅底填充（原型 --key：浅灰底无深边，按钮靠浅底填充而不是描边画出来） */
    val key: Color = Color(0xFFF5F5F2),
    /** 功能键按下/悬停态（原型 --key-press） */
    val keyPress: Color = Color(0xFFECECE8),
) {
    companion object {
        val Light = InkTokenSet(
            // 纯白极简（2026-12-09，主人：「米色的 AI 味太重」）：宣纸转纯白，字转中性黑。
            // 墨洗那套的低饱和语义色（朱砂/苔绿/青灰）保留 —— 它们是「墨分五色」，本来就不暖。
            // 纸与卡同为 #FFFFFF（1.00:1）：分层只能靠 outline 与投影，不许出现无描边白卡。
            paper = Color(0xFFFFFFFF), card = Color(0xFFFFFFFF), cardAlt = Color(0xFFF4F4F2),
            ink = Color(0xFF121413), inkSoft = Color(0xFF46494A), inkFaint = Color(0xFF696D6F),
            rule = Color(0xFF888E89), brick = Color(0xFF8F4A3A), slate = Color(0xFF697A7C),
            olive = Color(0xFF6B7B6E), amber = Color(0xFFA89279), rust = Color(0xFF8F4A3A),
            isDark = false,
            primary = Color(0xFF121413),
            accent = Color(0xFF6B7B6E),
            outline = Color(0xFF7E8580),
            outlineStrong = Color(0xFF121413),
            hardShadow = Color(0x16121413),
            info = Color(0xFF697A7C),
            infoBg = Color(0xFFF4F4F2),
            key = Color(0xFFF5F5F2),
            keyPress = Color(0xFFECECE8),
        )

        val Dark = InkTokenSet(
            // 中性深（2026-12-09）：去掉旧夜墨的棕绿底，纸转中性黑、卡比纸亮一档。
            // 亮度差 1.13:1 是「卡片可分」的底线（见 DarkCardVisibilityTest），不要再压。
            paper = Color(0xFF151516), card = Color(0xFF212121), cardAlt = Color(0xFF2A2A2B),
            ink = Color(0xFFF2F2F0), inkSoft = Color(0xFFC6C6C3), inkFaint = Color(0xFF9A9A96),
            rule = Color(0xFF757570), brick = Color(0xFFC88A78), slate = Color(0xFF96A8A8),
            olive = Color(0xFFA8BAA5), amber = Color(0xFFC9B79C), rust = Color(0xFFC88A78),
            isDark = true,
            primary = Color(0xFFF2F2F0),
            accent = Color(0xFFA89279),
            // 描边：对卡 3.94:1；旧的 #9A9282 偏黄，纯中性后卡边会发脏。
            outline = Color(0xFF7A7F7A),
            outlineStrong = Color(0xFFF2F2F0),
            hardShadow = Color(0x1A000000),
            info = Color(0xFF96A8A8),
            infoBg = Color(0xFF2A2A2B),
            key = Color(0xFF212121),
            keyPress = Color(0xFF2A2A2B),
        )
    }
}

val LocalInkTokens = staticCompositionLocalOf { InkTokenSet.Light }

/**
 * 「主色当文字」时该用哪个色。`null` = 走各主题的固定规则（品牌橙 / 松针绿）；
 * 非 null = 主色被用户换过（自定义配色 / 壁纸取色），由 [PaletteGate.inkVariant] 推出来。
 *
 * 为什么要有这个 Local：`primaryInk()` 写死了 `Machine.n600`，主色一换它就跟不上了 ——
 * 会出现「按钮是松针绿、旁边的小字还是品牌橙」的割裂。
 */
val LocalPrimaryInk = staticCompositionLocalOf<Color?> { null }

/** 简写：`InkTokens.current.card` */
object InkTokens {
    val current: InkTokenSet
        @Composable
        @ReadOnlyComposable
        get() = LocalInkTokens.current
}

/**
 * 两档「浓度」：格线 8 档 + 底纹 10 档（原型 docs/design/格线8档×底纹10档-2026-12-04.html）。
 *
 * 两档都默认 6 = 今天的行为，老用户升级后一个像素不变。
 * 档位是离散的（设置页用等宽数字 chip，不用滑杆 —— 离散档位上滑杆永远对不准）。
 */
@Immutable
data class InkLevels(val rule: Int = 6, val tex: Int = 6)

val LocalInkLevels = staticCompositionLocalOf { InkLevels() }

/**
 * 两档浓度的取值表。纯函数 —— 画线的地方要在 DrawScope 里用，
 * 纸纹的 drawBehind 里读不到 CompositionLocal，所以倍率只能从外层传进来。
 */
object InkLevel {
    const val RULE_MAX = 7
    const val TEX_MAX = 9

    /** 条目线 α：档 0 = 零横线，档 6 = 1.00（现状），档 7 = 1.00 且换 inkFaint + 1.5dp */
    private val RULE_ALPHA = floatArrayOf(0f, 0.20f, 0.34f, 0.50f, 0.66f, 0.83f, 1.00f, 1.00f)

    /** 条目线宽（dp）：档 0 不画，档 7 加到 1.5dp（再重就成表格了） */
    private val RULE_WIDTH = floatArrayOf(0f, 1f, 1f, 1f, 1f, 1f, 1f, 1.5f)

    /** 底纹倍率：档 9 = 1.71，正好把 EDGE 上沿 .105 顶到 18% 硬上限 */
    private val TEX_SCALE =
        floatArrayOf(0f, 0.25f, 0.40f, 0.55f, 0.70f, 0.85f, 1.00f, 1.20f, 1.45f, 1.71f)

    val current: InkLevels
        @Composable
        @ReadOnlyComposable
        get() = LocalInkLevels.current

    /** 条目线在该档的 α（1f = 完全不透明 = 现状） */
    fun ruleAlpha(level: Int): Float = RULE_ALPHA[level.coerceIn(0, RULE_MAX)]

    /**
     * 其它线按条目线等比缩放：
     * 页眉 rule ×.90 / 附件行 ×.80 / 组间线 ×.50 / 导引线 ×.35 / 跑马灯下细线 ×.32 / 灰晕 ×.10
     */
    fun scaledAlpha(level: Int, ratio: Float): Float = ruleAlpha(level) * ratio

    /** 条目线宽（dp）；档 0 归零 */
    fun ruleWidth(level: Int): Float = RULE_WIDTH[level.coerceIn(0, RULE_MAX)]

    /** 档 7 起改用 inkFaint（比 outline 更重），档 0..6 仍用 outline */
    fun usesInkFaint(level: Int): Boolean = level.coerceIn(0, RULE_MAX) >= RULE_MAX

    /** 底纹倍率；档 0 = 零纹线 */
    fun texScale(level: Int): Float = TEX_SCALE[level.coerceIn(0, TEX_MAX)]
}

/**
 * 取某「风格 + 明暗」下的基础色板（**不含**任何取色覆盖）。
 *
 * 为什么单独抽出来：自定义配色的对比度闸门要按**被编辑的那一套**算
 * （编辑深色槽时用墨底，而不是当前界面那套纸白），所以不能只靠 `InkTokens.current`。
 * [EnRouteTheme] 自己也走这一个函数 —— 一处定义，避免两处颜色选择逻辑漂移。
 */
fun baseTokenSet(styleSet: Int, isDark: Boolean): InkTokenSet = when {
    styleSet == StyleSet.EDITORIAL && isDark -> EditorialDarkTokens
    styleSet == StyleSet.EDITORIAL -> EditorialLightTokens
    styleSet == StyleSet.SCHOLAR && isDark -> ScholarDarkTokens
    styleSet == StyleSet.SCHOLAR -> ScholarLightTokens
    isDark -> InkTokenSet.Dark
    else -> InkTokenSet.Light
}

/**
 * 主题入口。
 *
 * 注意：**不做整包 dynamicColor**（Material 的 dynamicColorScheme 会把纸墨体系整个换掉）。
 * 壁纸取色只作为**第三选项**存在，且只接 primary / accent 两个色（见 [DynamicColorRules]）。
 *
 * @param styleSet 风格语汇（[StyleSet.HARD] 硬朗农业 / [StyleSet.SCHOLAR] 学院纸本 /
 *   [StyleSet.EDITORIAL] 校报头版）。与明暗正交 —— 深色纸本是合法组合，所以刻意不塞进 [ThemeMode]。
 *
 * ## 三套主题的差异层次（票 17）
 * | 层 | HARD / SCHOLAR | EDITORIAL |
 * |---|---|---|
 * | 颜色 | `InkTokenSet` / `Scholar*` | `Editorial*` |
 * | 形态（圆角/阴影/描边/字族/是否用卡片容器） | [FormSpec.Hard]（现状值） | [FormSpec.Editorial] |
 * | 排版 | [EnRouteTypography] + [NumericFont] | [EditorialTypography] + 衬线数字 |
 *
 * ⚠️ `HARD` / `SCHOLAR` 的渲染必须逐像素不变：两者仍然拿 `EnRouteTypography` + `HardShapes`，
 * 且 `FormSpec.Hard` 的取值就是现状值。只有 EDITORIAL 走新分支。
 */
@Composable
fun EnRouteTheme(
    themeMode: Int = ThemeMode.System,
    styleSet: Int = StyleSet.HARD,
    /** 取色来源（[ColorSource.FIXED] / [ColorSource.WALLPAPER] / [ColorSource.CUSTOM]） */
    colorSource: Int = ColorSource.FIXED,
    /**
     * 自定义配色的四个槽（票 25）。仅 [colorSource] == [ColorSource.CUSTOM] 时生效；
     * 该模式下的两个槽没填全就**原样返回**主题自带色板（绝不半套色）。
     */
    customPalette: CustomPalette = CustomPalette.NONE,
    /** 格线浓度档 0..7（默认 6 = 现状）；取值表见 [InkLevel] */
    ruleLevel: Int = 6,
    /** 底纹浓度档 0..9（默认 6 = 现状）；取值表见 [InkLevel] */
    texLevel: Int = 6,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
        else -> isSystemInDarkTheme()
    }
    val editorial = styleSet == StyleSet.EDITORIAL
    val scholar = styleSet == StyleSet.SCHOLAR
    val baseTokens = baseTokenSet(styleSet, darkTheme)
    /*
     * 壁纸取色（Material You，票 16 追加项②）：**只覆盖 primary / accent**。
     *
     * 纸白底、墨色正文、砖红/橄榄/琥珀这些语义色必须保持固定 ——
     * 砖红被壁纸染成蓝色，「不及格/已过期」的表达就失真了（数据诚实红线）。
     * 低版本（< API 31）或读不到系统色时**原样返回** base token，不抛不崩。
     */
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val tokens = when {
        /*
         * 自定义配色（票 25）：用户从预设色板里挑的 primary / accent。
         * 保存时已经过 [PaletteGate] 的 4.5:1 闸门，这里只负责覆盖；
         * 该模式缺槽（老数据 / 只设了浅色就切到深色）→ 原样用主题色板，不留半套色。
         */
        colorSource == ColorSource.CUSTOM -> {
            val p = customPalette.primary(darkTheme)
            val a = customPalette.accent(darkTheme)
            if (p != null && a != null) DynamicColorRules.override(baseTokens, p, a) else baseTokens
        }
        colorSource == ColorSource.WALLPAPER &&
            DynamicColorRules.available(android.os.Build.VERSION.SDK_INT) -> {
            val (primaryShade, accentShade) = DynamicColorRules.shades(darkTheme)
            val primary = DynamicColorRules.systemColor(ctx, primaryShade)
            val accent = DynamicColorRules.systemColor(ctx, accentShade)
            if (primary != null && accent != null) {
                DynamicColorRules.override(baseTokens, primary, accent)
            } else {
                baseTokens
            }
        }
        else -> baseTokens
    }
    /*
     * 主色被换过之后，「主色当文字」那一档也要跟着换（否则按钮是新色、旁边小字还是品牌橙）。
     * 自定义配色已被 4.5:1 闸门保证过，直接用；壁纸色没有闸门，用 inkVariant 尽力补偿。
     */
    val primaryTextInk: Color? = when {
        colorSource == ColorSource.CUSTOM && tokens !== baseTokens -> tokens.primary
        colorSource == ColorSource.WALLPAPER && tokens !== baseTokens ->
            PaletteGate.inkVariant(baseTokens, tokens.primary)
        else -> null
    }
    val scheme = when {
        editorial && darkTheme -> EditorialDarkScheme
        editorial -> EditorialLightScheme
        scholar && darkTheme -> ScholarDarkScheme
        scholar -> ScholarLightScheme
        darkTheme -> HardDarkScheme
        else -> HardLightScheme
    }
    // 旧两套继续用 EnRouteTypography + HardShapes（零回归）；编辑版换字族与字号阶梯
    val typography = if (editorial) EditorialTypography else EnRouteTypography
    val shapes = if (editorial) EditorialShapes else HardShapes

    CompositionLocalProvider(
        LocalInkTokens provides tokens,
        LocalPrimaryInk provides primaryTextInk,
        LocalForm provides FormSpec.of(styleSet),
        LocalInkLevels provides InkLevels(ruleLevel, texLevel),
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = typography,
            shapes = shapes,
            content = content,
        )
    }
}

/**
 * 主题模式常量。
 * 显式开关的意义：国产 ROM 上「跟随系统」经常不生效（iQOO 实测系统深色但 App 仍浅色）。
 */
object ThemeMode {
    const val System = 0
    const val Light = 1
    const val Dark = 2
}
