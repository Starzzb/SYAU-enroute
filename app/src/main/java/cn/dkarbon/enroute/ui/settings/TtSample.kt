package cn.dkarbon.enroute.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.data.Course
import cn.dkarbon.enroute.ui.common.MathBuffers
import cn.dkarbon.enroute.ui.common.MathFigure
import cn.dkarbon.enroute.ui.common.MathTrail
import cn.dkarbon.enroute.ui.common.drawMathFigure
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.timetable.TesseractBuffers
import cn.dkarbon.enroute.ui.timetable.TtAxis
import cn.dkarbon.enroute.ui.timetable.TtCourseCell
import cn.dkarbon.enroute.ui.timetable.TtPresets
import cn.dkarbon.enroute.ui.timetable.TtSlots
import cn.dkarbon.enroute.ui.timetable.drawTesseract4D
import cn.dkarbon.enroute.ui.timetable.drawTtBackdrop

/**
 * 设置页「胶片」里的实样（m41 v5）。
 *
 * ## 为什么每条取值都要单独出样
 *
 * 主人 2026-11-23 原话：「跟你在 html 文件做出的效果大相径庭，下方配置页面一点没变」。
 * 之前的设置页把每条轴压成一行文字小药丸（「方卡 便签 细线 色块 标签」），
 * 用户读到的是一串名词，读不到差别 —— 方卡和便签到底差在哪，得点一下回课表看。
 *
 * 现在每个取值都按真实渲染路径画一枚实样：格子轴走 [TtCourseCell] 本体
 * （形状/装饰/字段/角标/侵蚀/动效/底色全部生效），其余轴各画各的：
 * 页头画三列日头、行距画横线疏密、底纹画图案块、超立方体按同一套 4D 投影画静态一帧。
 * 所以「看起来是这样」和「点下去会变成这样」是同一份代码算出来的，不可能互相打架。
 *
 * ## 假数据
 *
 * 课名用真课名（不是个人信息），教师一律「张三」，教室「一101」——
 * 依据 AGENTS.md：原型与截图里的假数据不许出现真实姓名。
 */
internal val TtSampleW = 45.dp
internal val TtSampleH = 52.dp

/** 4D 宽样（超立方体那两条轴）的宽度 */
internal val TtSampleWideW = 92.dp

/** 实样用的课：两个字太短看不出换行，五个字能看到「一行四个字」的真宽度 */
internal val ttSampleCourse = Course(name = "不动产估价", teacher = "张三", room = "一101")

/** 宽样带里并排的第二门课：八字课名，用来看「一行四个字」的换行与长课名的溢出处理 */
internal val ttLongCourse = Course(name = "马克思主义基本原理概论", teacher = "张三", room = "一101")

/**
 * 「底色」那条轴的实样换一个蓝家族课程。
 *
 * 道理：不动产估价属于赭色家族，它的「四色」底色和「单墨」的黄灰几乎同色，
 * 两枚样张摆在一起看不出区别（2026-11-23 真机复核）。换蓝家族后，
 * 四色 = 蓝、单墨 = 灰、无色 = 透，三档一眼能分开。
 */
internal val ttToneCourse = Course(name = "马克思主义基本原理", teacher = "张三", room = "一101")

/** 把某条轴的取值写进一套槽位，其余轴不动（转调 [TtPresets.withAxis]，渲染层与设置页同一份） */
internal fun TtSlots.withAxis(axis: Int, value: Int): TtSlots = TtPresets.withAxis(this, axis, value)

/** 读某条轴当前的取值（转调 [TtPresets.axisValue]） */
internal fun TtSlots.axisValue(axis: Int): Int = TtPresets.axisValue(this, axis)

/** 该轴是否属于格子里（真格子样）；否则是布局/背景轴，各画各的 */
internal fun isCellAxis(axis: Int): Boolean = axis <= TtAxis.TONE

/**
 * 一枚实样的宽度（2026-11-30 重定）。
 *
 * 原来格子轴一律 45×52 —— 与课表上一个格子同尺寸，但抽屉里有整条宽度可用：
 *   · 形状/装饰：96 宽样带，两门课并排（四字 + 八字），圆角与斜口才显形；
 *   · 字段：72 宽，三行/同行/底栏的行距关系才读得出；
 *   · 侵蚀：96×12 时间带，三个进度并排；
 *   · 页头/行距/底纹/底纹动效：96 宽，铺满一节的节奏；
 *   · 超立方体两条：92 宽不变。
 */
internal fun sampleWidthOf(axis: Int): Dp = when (axis) {
    TtAxis.SHAPE, TtAxis.DECOR, TtAxis.EROSION, TtAxis.HEADER, TtAxis.GRID,
    TtAxis.BACKDROP, TtAxis.BG_MOTION, TtAxis.TEX -> 96.dp
    TtAxis.META -> 72.dp
    TtAxis.TESS, TtAxis.TESS_MODE, TtAxis.TRAIL, TtAxis.DENSITY -> TtSampleWideW
    else -> TtSampleW
}

/** 一枚实样的高度：侵蚀是扁带，底纹是竖截面，其余同格子 */
internal fun sampleHeightOf(axis: Int): Dp = when (axis) {
    TtAxis.EROSION -> 14.dp
    TtAxis.BG_MOTION -> 10.dp
    TtAxis.BACKDROP -> 72.dp
    TtAxis.META -> 72.dp
    else -> TtSampleH
}

/**
 * 画一枚实样：`slots` 是当前整套槽位，只把 `axis` 换成 `value`，其余照原样参与渲染。
 *
 * 期间会跑一遍 [TtPresets.sanitize]：互斥被改动时（例如角标选「斜纹带」会强制「只课名」），
 * 实样显示的就是真的会生效的那个组合，而不是一个不存在的组合。
 *
 * ## 2026-11-30 抽屉版：每条轴一个自己的样法
 *
 * 审查报告点出的根本问题：所有轴都用同一个 45×52 格子，很多档「画了但看不出」——
 * 左脊只有 2.5dp、动效三档单帧全一样、侵蚀只有一个进度、装饰只露 1~2 条田垄。
 * 现在各轴各画：
 *   · 形状：宽样带并排长短两门课；
 *   · 装饰：左整格 + 右上 2× 局部（放大镜窗），左脊/顶帽/底线才看得出粗细；
 *   · 字段：72 高竖切，三行/同行/底栏的行距关系一眼可读；
 *   · 角标：整格 + 右上 24×24 两倍特写并置；
 *   · 侵蚀：时间带三个进度（0.2 / 0.45 / 0.8）并排；
 *   · 动效：真跑动画（抽屉里）；
 *   · 底色：左赭右蓝双色对照；
 *   · 页头/行距：全宽横带；
 *   · 底纹：96×72 截面铺满 4 行；底纹动效：轨迹带两相叠影 + 真跑；
 *   · 超立方体：同相位两档 alpha 并置；转动逻辑：每枚跑自己的参数。
 */
@Composable
internal fun TtAxisSample(
    axis: Int,
    value: Int,
    slots: TtSlots,
    modifier: Modifier = Modifier,
    big: Boolean = false,
) {
    // 与 setTtOverride 走同一个 pickAxis：样张画出的组合 == 点下去真实生效的组合（绝不出两张皮）
    val s = TtPresets.pickAxis(slots, axis, value)
    val w = if (big) gallerySampleW(axis) else sampleWidthOf(axis)
    val h = if (big) gallerySampleH(axis) else sampleHeightOf(axis)
    when (axis) {
        TtAxis.SHAPE -> SampleBox(w, h) {
            Row(Modifier.fillMaxSize()) {
                SampleCell(ttSampleCourse, s, Modifier.weight(1.1f).fillMaxHeight())
                SampleCell(ttLongCourse, s, Modifier.weight(1f).fillMaxHeight())
            }
        }
        TtAxis.DECOR -> SampleBox(w, h) {
            Row(Modifier.fillMaxSize()) {
                SampleCell(ttSampleCourse, s, Modifier.weight(1.2f).fillMaxHeight())
                Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                    SampleCell(
                        ttSampleCourse, s,
                        Modifier
                            .fillMaxHeight()
                            .width(w)
                            .graphicsLayer { scaleX = 2f; scaleY = 2f; transformOrigin = TransformOrigin(0.75f, 0f) },
                    )
                }
            }
        }
        TtAxis.META -> SampleBox(w, h) {
            SampleCell(ttSampleCourse, s, Modifier.fillMaxSize())
        }
        TtAxis.BADGE -> SampleBox(w, h) {
            Row(Modifier.fillMaxSize()) {
                SampleCell(ttSampleCourse, s, Modifier.weight(1.2f).fillMaxHeight())
                Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                    SampleCell(
                        ttSampleCourse, s,
                        Modifier
                            .width(w / 2)
                            .height(h)
                            .graphicsLayer { scaleX = 2f; scaleY = 2f; transformOrigin = TransformOrigin(1f, 0f) },
                    )
                }
            }
        }
        TtAxis.EROSION -> SampleBox(w, h) {
            if (big) {
                // 大画廊：整条 3 个时间截面并排，咬痕/斜线/整块淡一目了然
                Row(Modifier.fillMaxSize()) {
                    for (p in floatArrayOf(0.15f, 0.45f, 0.78f)) {
                        SampleCell(ttSampleCourse, s, Modifier.weight(1f).fillMaxHeight(), progress = p)
                    }
                }
            } else {
                Row(Modifier.fillMaxSize()) {
                    for (p in floatArrayOf(0.2f, 0.45f, 0.8f)) {
                        SampleCell(ttSampleCourse, s, Modifier.weight(1f).fillMaxHeight(), progress = p)
                    }
                }
            }
        }
        TtAxis.MOTION -> SampleBox(w, h) {
            Row(Modifier.fillMaxSize()) {
                SampleCell(ttSampleCourse, s, Modifier.weight(1f).fillMaxHeight(), progress = 0.35f)
                SampleCell(ttLongCourse, s, Modifier.weight(1f).fillMaxHeight(), progress = 0.65f)
            }
        }
        TtAxis.TONE -> SampleBox(w, h) {
            Row(Modifier.fillMaxSize()) {
                SampleCell(ttSampleCourse, s, Modifier.weight(1f).fillMaxHeight())
                SampleCell(ttToneCourse, s, Modifier.weight(1f).fillMaxHeight())
            }
        }
        TtAxis.TEX -> SampleBox(w, h) {
            // 质地：并排两格不同底色放大看满铺纹理，点阵/细格/斜纹/纸纤维一眼能分
            Row(Modifier.fillMaxSize()) {
                SampleCell(ttToneCourse, s.copy(shape = 5, decor = 0, badge = 0, erosion = 0), Modifier.weight(1f).fillMaxHeight())
                SampleCell(ttSampleCourse, s.copy(shape = 5, decor = 0, badge = 0, erosion = 0), Modifier.weight(1f).fillMaxHeight())
            }
        }
        TtAxis.HEADER -> MiniHeader(value, Modifier.width(w).height(h))
        TtAxis.GRID -> MiniRules(value, Modifier.width(w).height(h))
        TtAxis.BACKDROP -> MiniBackdrop(value, s.bgMotion, Modifier.width(w).height(h))
        TtAxis.BG_MOTION -> MiniBackdrop(
            if (s.backdrop == 0) 1 else s.backdrop,
            value == 1,
            Modifier.width(w).height(h),
        )
        TtAxis.TESS -> MiniFigure(
            figure = MathFigure.of(value),
            alpha = if (value == 0) 0f else 0.55f,
            trail = if (value == 2 || value == 3) MathTrail.of(s.trail) else MathTrail.NONE,
            phase = 0.32f,
            ortho = s.tessMode == 4,
            modifier = Modifier.width(w).height(h),
        )
        TtAxis.TESS_MODE -> Box(Modifier.width(w).height(h).clipToBounds()) {
            val demoTess = when (s.tess) { 0, 6 -> MathFigure.TESSERACT.ordinal else -> s.tess }
            TessMotionLayer(
                TtSlots(tess = demoTess, tessMode = value, trail = s.trail, density = 2),
                Modifier.fillMaxSize(),
                externalDrive = sampleDrivePhase(),
            )
        }
        TtAxis.TRAIL -> MiniFigure(
            figure = if (s.tess == 3) MathFigure.TORUS_KNOT else MathFigure.LISSAJOUS,
            alpha = 0.52f,
            trail = MathTrail.of(value),
            phase = 0.32f,
            modifier = Modifier.width(w).height(h),
        )
        TtAxis.DENSITY -> MiniFigure(
            figure = when (s.tess) {
                2 -> MathFigure.LISSAJOUS
                3 -> MathFigure.TORUS_KNOT
                4 -> MathFigure.MOBIUS
                5 -> MathFigure.HARMONIC
                else -> MathFigure.TESSERACT
            },
            alpha = if (s.tess == 0) 0f else TESS_FIGURE_ALPHA[value.coerceIn(0, 2)],
            trail = MathTrail.TAIL,
            phase = 0.32f,
            modifier = Modifier.width(w).height(h),
        )
        else -> MiniFigure(
            figure = MathFigure.of(s.tess),
            alpha = 0.55f,
            trail = MathTrail.NONE,
            phase = 0.32f,
            modifier = Modifier.width(w).height(h),
        )
    }
}

/** 单轴大画廊样张尺寸（随轴类定制宽高，数学图形给足画布、页头/行距给足横向呼吸） */
internal fun gallerySampleW(axis: Int): Dp = when (axis) {
    TtAxis.SHAPE, TtAxis.DECOR, TtAxis.BADGE -> 168.dp
    TtAxis.META -> 136.dp
    TtAxis.EROSION -> 176.dp
    TtAxis.MOTION, TtAxis.TONE, TtAxis.BACKDROP, TtAxis.TEX -> 152.dp
    TtAxis.HEADER, TtAxis.GRID -> 176.dp
    else -> 132.dp
}

internal fun gallerySampleH(axis: Int): Dp = when (axis) {
    TtAxis.EROSION -> 76.dp
    TtAxis.BG_MOTION -> 72.dp
    TtAxis.HEADER -> 68.dp
    TtAxis.GRID -> 82.dp
    TtAxis.META -> 104.dp
    TtAxis.BACKDROP -> 100.dp
    else -> 92.dp
}

/**
 * 浓淡三档的透明度，用规则值本身。
 *
 * 课表页那层（[TessMotionLayer]）给的是更小的数，因为它后面还要乘近实远虚；
 * 样张是静态一帧、没有深度衰减，用规则值才和主课表最浓那档看起来一样黑。
 */
private val DENSITY_ALPHA = floatArrayOf(0.30f, 0.42f, 0.55f)
private val TESS_FIGURE_ALPHA = floatArrayOf(0.26f, 0.48f, 0.78f)

/**
 * 任意数学图形的一帧静止样。
 *
 * 超立方体仍走原来的四维投影；其余六张走 [drawMathFigure]。
 * 洛伦兹要先预热：它不吃相位，不预热就只有几个点，看不出是吸引子。
 */
@Composable
private fun MiniFigure(
    figure: MathFigure,
    alpha: Float,
    trail: MathTrail,
    phase: Float,
    modifier: Modifier = Modifier,
    ortho: Boolean = false,
) {
    val t = InkTokens.current
    val tessBuffers = remember { TesseractBuffers() }
    val mathBuffers = remember(figure) { MathBuffers().also { if (figure == MathFigure.LORENZ) it.warmLorenz(4000) } }
    Canvas(modifier) {
        if (figure == MathFigure.NONE || alpha <= 0f) return@Canvas
        if (figure == MathFigure.TESSERACT) {
            drawTesseract4D(
                color = t.ink,
                phase = phase,
                alpha = alpha,
                strokeWidth = 1.2f,
                buffers = tessBuffers,
                radiusFactor = 0.72f,
                ortho = ortho,
            )
        } else {
            drawMathFigure(
                figure = figure,
                color = t.ink,
                phase = phase,
                alpha = alpha,
                buffers = mathBuffers,
                trail = trail,
                ortho = ortho,
            )
        }
    }
}

/** 样张外框：固定尺寸 + 裁掉溢出（2× 局部窗靠它） */
@Composable
private fun SampleBox(w: Dp, h: Dp, content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.width(w).height(h).clipToBounds(), content = content)
}

/** 一格真渲染的样张格子 */
@Composable
private fun SampleCell(course: Course, s: TtSlots, modifier: Modifier, progress: Float = 0.45f) {
    TtCourseCell(
        course = course,
        progress = progress,
        slots = s,
        tint = TtPresets.effectiveTint(s),
        onClickLabel = "",
        modifier = modifier,
    )
}

/** 页头三档：日头那一行的高度与字号（全宽横带，靠字号与行高自己说话） */
@Composable
private fun MiniHeader(v: Int, modifier: Modifier = Modifier) {
    val t = InkTokens.current
    val h = when (v) { 0 -> 16.dp; 2 -> 32.dp; else -> 24.dp }
    val fs = when (v) { 0 -> 9.sp; 2 -> 12.sp; else -> 10.5.sp }
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().height(h).padding(horizontal = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf("一", "二", "三").forEach {
                Text(it, fontSize = fs, color = t.inkSoft)
            }
        }
        Box(Modifier.fillMaxWidth().height(0.75.dp).background(t.outline))
        // 底下再画一条格子顶线，让「页头压着格子」的关系看得见
        Box(Modifier.fillMaxWidth().height(8.dp))
        Box(Modifier.fillMaxWidth().height(0.75.dp).background(t.outline.copy(alpha = 0.5f)))
    }
}

/** 行距三档：全宽横带 + 左侧时间戳，行高挂到真实节次 */
@Composable
private fun MiniRules(v: Int, modifier: Modifier = Modifier) {
    val t = InkTokens.current
    val n = when (v) { 0 -> 5; 2 -> 3; else -> 4 }
    val gap = when (v) { 0 -> 3.dp; 2 -> 13.dp; else -> 7.dp }
    Row(modifier) {
        Column(Modifier.width(14.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
            repeat(n) {
                Text(
                    listOf("8", "10", "14", "16", "18")[it],
                    fontSize = 6.sp,
                    color = t.inkSoft,
                )
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
            repeat(n) {
                Box(Modifier.fillMaxWidth().height(0.75.dp).background(t.outline))
            }
        }
    }
}

/** 底纹样：把真课表的底纹画布装进 96×72 的截面，铺满 4 行 */
@Composable
private fun MiniBackdrop(style: Int, drift: Boolean, modifier: Modifier = Modifier) {
    val t = InkTokens.current
    val phase: State<Float> = if (drift) backdropDrift() else remember { mutableFloatStateOf(0f) }
    // 底纹缓移关掉时也画静态底纹；当前底纹 = 无时，用「横线」示范移动（App 真表若是纯无则缓移本就看不出，
    // 因此同时在工作台加一行短提示「当前底纹为『无』，缓移无可见底纹」提示诚实，但样张仍给出可见移动）。
    Canvas(modifier) {
        drawTtBackdrop(
            style = style,
            drift = phase.value,
            axisW = 14.dp.toPx(),
            colW = (size.width - 14.dp.toPx()) / 3f,
            rowH = size.height / 4f,
            bandH = 0f,
            rule = t.ink.copy(alpha = 0.38f),
            band = t.ink.copy(alpha = 0.11f),
        )
    }
}

/**
 * 底纹动效：与课表同一个漂移相位。
 *
 * 帧循环跟着 lifecycle 走：抽屉一开就是 7 张样张在 60fps 重绘，退到后台还继续跑就是白烧电。
 * （[MathBackdrop] 那条循环早就判断了 STARTED，这里对齐。）
 */
@Composable
private fun backdropDrift(): State<Float> {
    val f = remember { mutableFloatStateOf(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val visible = remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> visible.value = true
                Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_PAUSE -> visible.value = false
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(visible.value) {
        if (!visible.value) return@LaunchedEffect
        // 累加 dt 而不是从 0 重算：回前台接着走，不跳回起点
        var last = 0L
        while (true) {
            val now = withFrameNanos { it }
            if (last != 0L) f.floatValue += (now - last) / 1_000_000_000f * 0.08f
            last = now
        }
    }
    return f
}

/** 样张「手势」驱动用的平滑往复相位（无界面手势时也能看出跟手运动） */
@Composable
private fun sampleDrivePhase(): State<Float> {
    val tr = androidx.compose.animation.core.rememberInfiniteTransition(label = "sampleDrive")
    return tr.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(3600, easing = androidx.compose.animation.core.LinearEasing),
            androidx.compose.animation.core.RepeatMode.Restart,
        ),
        label = "sampleDrivePhase",
    )
}

/** 整套槽位的真样（预设 rail 用）：与课表同一个渲染器，改一条轴它自动跟着变 */
@Composable
internal fun TtSlotsSample(slots: TtSlots, modifier: Modifier = Modifier) {
    val s = TtPresets.sanitize(slots)
    Box(modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 3.dp), contentAlignment = Alignment.Center) {
        TtCourseCell(
            course = ttSampleCourse,
            progress = 0.45f,
            slots = s,
            tint = TtPresets.effectiveTint(s),
            onClickLabel = "",
            modifier = Modifier.fillMaxSize(),
        )
    }
}