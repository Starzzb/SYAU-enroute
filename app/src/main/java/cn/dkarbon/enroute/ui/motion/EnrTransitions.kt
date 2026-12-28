package cn.dkarbon.enroute.ui.motion

import android.provider.Settings
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.ui.theme.InkTokens
import kotlin.math.abs

/**
 * 青途统一转场动效库（2026-12-28，主人在方案原型 A/B/C/D 基础上亲自指定分配）。
 *
 * 方案分配（原型 `docs/prototype/transitions/index.html` 为对照基准）：
 * - **A 纸页平推（Paper Push）**：底部主页 Tab（课表 0 / 资讯 1 / 我的 2）与大纲、考试详情 push/pop。
 *   新页全宽推入、旧页错速退 24% + 轻微淡退，返回严格镜像。
 * - **B 宣纸淡墨（Fade & Rise）**：状态型视图切换（定时抢座「设置 ↔ 进度」T096、网费登录态切换 T139）。
 *   无方向淡入 + 新页轻微上浮 + 旧页微缩 0.98；按「边沿 key」触发，数据轮询绝不重播。
 * - **C 展卷揭幕（Paper Unroll）**：资讯正文进入/返回（T104/T105）。
 *   进入：新页自上而下展开（`clipRect` 高度 0→100% + 淡入），旧列表轻微退后；返回：向上收卷离场。
 * - **D 承物转场（Shared Element）**：页内子标签进入。
 *   核心铁律（主人原话）：**「点击之后那个 tab 一定要有去处而不是消失」**——
 *   见 [EnrSharedTabStrip] 与 [Modifier.enrSharedTabTarget] 的三重保障。
 */
object EnrMotionSpec {
    /** 方案 A：纸页平推时长（原型 A push/pop 360ms；顶栏 Tab 略收敛为 300ms 保证连续切栏跟手）。 */
    const val PAPER_PUSH_MS = 320
    const val TAB_PUSH_MS = 300

    /** 方案 B：宣纸淡墨时长（原型 B tab 260ms）。 */
    const val FADE_RISE_MS = 260

    /** 方案 C：展卷揭幕（原型 C push 440ms / pop 400ms；正文页取下限稍利落一档）。 */
    const val UNROLL_ENTER_MS = 420
    const val UNROLL_EXIT_MS = 360

    /** 方案 D：承物飞行时长（原型 D spring damping 0.86, stiffness 320）。 */
    const val SHARED_TAB_SPRING_DAMPING = 0.86f
    const val SHARED_TAB_SPRING_STIFFNESS = 320f

    val PaperCurve = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)      // FastOutSlowInEasing
    val FadeDecelCurve = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f) // EmphasizedDecelerate
    val UnrollCurve = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)     // 展卷 EnrUnroll
    val RollCurve = CubicBezierEasing(0.55f, 0f, 0.3f, 1f)        // 收拢 EnrRoll

    /** 顶层 Tab 方向判定：右移（目标索引更大）从右侧推入；左移从左侧推入。 */
    fun isForwardTab(fromIndex: Int, toIndex: Int): Boolean = toIndex >= fromIndex

    /** 承物转场共享 key 命名：栏内胶囊与目标页顶部落点共用同一 key，保证一一配对。 */
    fun sharedTabKey(prefix: String, tabKey: Any): String = "${prefix}::tab::${tabKey}"
}

/** 无障碍「 animator 时长缩放 = 0 / 减弱动态效果」：为 true 时所有转场直接跳切。 */
@Composable
fun rememberEnrReducedMotion(): Boolean {
    val ctx = LocalContext.current
    val scale = remember(ctx) {
        runCatching {
            Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
    }
    return scale == 0f
}

/**
 * 方案 A · 纸页平推（AnimatedContent / NavHost 通用 ContentTransform）。
 *
 * [forward] = true 前进（右进左出）；false 返回（左进右出，旧页从右侧回到视野）。
 */
fun enrPaperPushTransform(forward: Boolean, reducedMotion: Boolean = false, tabMode: Boolean = false): ContentTransform {
    if (reducedMotion) return ContentTransform(EnterTransition.None, ExitTransition.None)
    val dur = if (tabMode) EnrMotionSpec.TAB_PUSH_MS else EnrMotionSpec.PAPER_PUSH_MS
    val spec = tween<IntOffset>(dur, easing = EnrMotionSpec.PaperCurve)
    val enter: EnterTransition
    val exit: ExitTransition
    if (forward) {
        enter = slideInHorizontally(spec) { full -> full } + fadeIn(tween(dur / 2, easing = EnrMotionSpec.PaperCurve))
        exit = slideOutHorizontally(spec) { full -> -(full * 0.24f).toInt() } +
            fadeOut(tween(dur, easing = EnrMotionSpec.PaperCurve))
    } else {
        enter = slideInHorizontally(spec) { full -> -(full * 0.24f).toInt() } + fadeIn(tween(dur, easing = EnrMotionSpec.PaperCurve))
        exit = slideOutHorizontally(spec) { full -> full } +
            fadeOut(tween(dur, easing = EnrMotionSpec.PaperCurve))
    }
    return ContentTransform(
        targetContentEnter = enter,
        initialContentExit = exit,
        targetContentZIndex = if (forward) 1f else -1f,
        sizeTransform = SizeTransform(clip = true),
    )
}

/**
 * 方案 B · 宣纸淡墨（状态切换、登录态切换；无方向，不会左右乱窜）。
 */
fun enrFadeRiseTransform(reducedMotion: Boolean = false): ContentTransform {
    if (reducedMotion) return ContentTransform(EnterTransition.None, ExitTransition.None)
    val enter = fadeIn(tween(EnrMotionSpec.FADE_RISE_MS, easing = EnrMotionSpec.FadeDecelCurve)) +
        slideInVertically(tween(EnrMotionSpec.FADE_RISE_MS, easing = EnrMotionSpec.FadeDecelCurve)) { it / 48 } +
        scaleIn(tween(EnrMotionSpec.FADE_RISE_MS), initialScale = 0.985f)
    val exit = fadeOut(tween(190, easing = EnrMotionSpec.PaperCurve)) +
        scaleOut(tween(190), targetScale = 0.985f)
    return ContentTransform(enter, exit, targetContentZIndex = 1f, sizeTransform = SizeTransform(clip = true))
}

/**
 * 保守纯交叉淡入淡出（资讯正文打开/返回专用，2026-12-28 主人反馈展卷手感有问题后改换）。
 *
 * 不做展卷裁切、不做缩放、不做上下或左右位移：新旧页面固定在同一位置纯 alpha 交叉淡换，
 * 尺寸不做任何插值（SizeTransform(clip = false)），进出都是同一节奏，视觉上最稳最干净。
 */
fun enrConservativeFadeTransform(reducedMotion: Boolean = false): ContentTransform {
    if (reducedMotion) return ContentTransform(EnterTransition.None, ExitTransition.None)
    return ContentTransform(
        targetContentEnter = fadeIn(tween(200, easing = FastOutSlowInEasing)),
        initialContentExit = fadeOut(tween(160, easing = FastOutSlowInEasing)),
        targetContentZIndex = 1f,
        sizeTransform = SizeTransform(clip = false),
    )
}

/**
 * 方案 C · 展卷揭幕（保留给其它需要强层级揭幕的场景，资讯正文已改用 [enrConservativeFadeTransform]）。
 *
 * 用原生 `expandVertically`（自带 GPU clipToBounds 层裁切，不落每帧 drawWithContent 手写 Path）：
 * - 进入：新正文从顶部向下展开（0→100%）+ 轻淡入，旧列表轻微退后缩小（0.98）并淡出；
 * - 返回：当前正文向上收拢成卷（shrinkVertically 从底部向上收）+ 淡出，旧列表从 0.985 恢复并淡入。
 */
fun enrPaperUnrollTransform(isPop: Boolean, reducedMotion: Boolean = false): ContentTransform {
    if (reducedMotion) return ContentTransform(EnterTransition.None, ExitTransition.None)
    if (!isPop) {
        val enterSpec = tween<IntSize>(EnrMotionSpec.UNROLL_ENTER_MS, easing = EnrMotionSpec.UnrollCurve)
        val enter = expandVertically(enterSpec, expandFrom = Alignment.Top, clip = true) { it } +
            fadeIn(tween(220, easing = EnrMotionSpec.PaperCurve))
        val exit = slideOutHorizontally(tween(EnrMotionSpec.UNROLL_ENTER_MS, easing = EnrMotionSpec.PaperCurve)) { -(it * 0.16f).toInt() } +
            scaleOut(tween(EnrMotionSpec.UNROLL_ENTER_MS, easing = EnrMotionSpec.PaperCurve), targetScale = 0.985f) +
            fadeOut(tween(EnrMotionSpec.UNROLL_ENTER_MS - 80), targetAlpha = 0.6f)
        return ContentTransform(enter, exit, targetContentZIndex = 1f, sizeTransform = SizeTransform(clip = true))
    } else {
        val exitSpec = tween<IntSize>(EnrMotionSpec.UNROLL_EXIT_MS, easing = EnrMotionSpec.RollCurve)
        val enter = slideInHorizontally(tween(EnrMotionSpec.UNROLL_EXIT_MS, easing = EnrMotionSpec.UnrollCurve)) { -(it * 0.16f).toInt() } +
            fadeIn(tween(240)) +
            scaleIn(tween(EnrMotionSpec.UNROLL_EXIT_MS, easing = EnrMotionSpec.UnrollCurve), initialScale = 0.985f)
        val exit = shrinkVertically(exitSpec, shrinkTowards = Alignment.Top, clip = true) { it } +
            fadeOut(tween(EnrMotionSpec.UNROLL_EXIT_MS - 60, easing = EnrMotionSpec.RollCurve))
        return ContentTransform(enter, exit, targetContentZIndex = -1f, sizeTransform = SizeTransform(clip = true))
    }
}

/**
 * 方案 D · 子标签页内容淡入上浮过渡（承物飞行由 [Modifier.enrSharedTab] 承担）。
 * 只在进入瞬间让正文轻抬落定，不与共享胶囊抢视觉焦点。
 */
fun enrSharedTabContentTransform(reducedMotion: Boolean = false): ContentTransform {
    if (reducedMotion) return ContentTransform(EnterTransition.None, ExitTransition.None)
    val enter = fadeIn(tween(260, easing = EnrMotionSpec.FadeDecelCurve)) +
        slideInVertically(tween(280, easing = EnrMotionSpec.FadeDecelCurve)) { it / 36 }
    val exit = fadeOut(tween(150)) +
        slideOutVertically(tween(150)) { -(it / 40) }
    return ContentTransform(enter, exit, targetContentZIndex = 1f, sizeTransform = SizeTransform(clip = true))
}

/**
 * 方案 D 的确定性「承物飞行」几何插值（纯函数，JVM 单测锁定）。
 *
 * 不依赖两端 sharedBounds 同时存活（那会在源 tab 永不卸载时争夺 overlay 导致栏内 tab 被吞），
 * 而是显式测量「被点击 tab 在栏内的矩形」与「目标页徽章矩形」，画一枚过渡胶囊精确飞过去：
 * - 起点 progress=0：恰好在源 tab 位置；
 * - 终点 progress=1：恰好落在目标徽章矩形（toLeft, toTop, toWidth, toHeight）；
 * - 全程有界：progress 被夹紧在 0..1，尺寸永远 ≥1dp，绝不出现 NaN 或负尺寸。
 */
data class TabFlightFrame(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val labelAlpha: Float,
)

fun tabFlightFrame(
    fromLeft: Float, fromTop: Float, fromWidth: Float, fromHeight: Float,
    toLeft: Float, toTop: Float, toWidth: Float, toHeight: Float,
    progress: Float,
): TabFlightFrame {
    val p = if (progress.isNaN()) 1f else progress.coerceIn(0f, 1f)
    val w = (fromWidth + (toWidth - fromWidth) * p).coerceAtLeast(8f)
    val h = (fromHeight + (toHeight - fromHeight) * p).coerceAtLeast(8f)
    // 落定时飞行层淡出交给目标页徽章接住（0.78 之后淡出，落点始终可见）
    val labelAlpha = if (p < 0.72f) 1f else ((1f - p) / 0.28f).coerceIn(0f, 1f)
    return TabFlightFrame(
        left = fromLeft + (toLeft - fromLeft) * p,
        top = fromTop + (toTop - fromTop) * p,
        width = w,
        height = h,
        labelAlpha = labelAlpha,
    )
}

/**
 * 支持 D 承物转场的通用子标签栏（保留 `InkTabStrip` 的视觉语言：文字 + 16×2dp 短横线 + 选中态字重）。
 *
 * 与旧 `InkTabStrip` 的两点区别：
 * 1. **短横线与选中胶囊平滑过渡**（不再瞬切）；
 * 2. 若提供 [sharedScope] + [animatedVisibilityScope]，被点击的标签文字胶囊带有配对 `sharedBounds`；
 *    栏内常驻胶囊和目标页徽章**样式刻意保持一致**（透明底 + 强调色文字 + 下方短横线），
 *    所以飞行落地的观感是「栏里这枚 tab 飞到页面标题位成了当前页标题，栏里立即补上新的选中态」，
 *    任何时刻用户点击的那枚 tab 都有确定去处、绝不凭空消失。
 */
/**
 * D 承物转场的锚点注册表（每个宿主页面 `remember { EnrTabAnchorRegistry() }` 一个实例）。
 * key = 标签文案，value = 在窗口根坐标系（`boundsInRoot`）里的矩形（px）。
 */
class EnrTabAnchorRegistry {
    val sourceRects = androidx.compose.runtime.mutableStateMapOf<String, Rect>()
    val targetRects = androidx.compose.runtime.mutableStateMapOf<String, Rect>()

    /** 最近一次被点过的源矩形（供从菜单/非标签入口程序化切 tab 时回落作飞行起点）。 */
    var lastClickedSource: Rect? = null
}

val LocalEnrTabAnchors = androidx.compose.runtime.staticCompositionLocalOf<EnrTabAnchorRegistry?> { null }

/** 把非标签栏的入口按钮（如「定时抢座 ›」胶囊、菜单行）也注册为某个目标子标签的飞行起点。 */
fun Modifier.enrRegisterTabSource(label: String, registry: EnrTabAnchorRegistry?): Modifier =
    this.onGloballyPositioned { coords ->
        if (registry != null) registry.sourceRects[label] = coords.boundsInRoot()
    }

/**
 * 方案 D · 承物子标签栏（「点击之后那个 tab 一定要有去处而不是消失」的完整实现）。
 *
 * 1. 栏内源 tab 永不卸载、永不隐藏：点击后立即切换选中态并滑过短横线，原 tab 始终在原位；
 * 2. 新子页顶部挂 `EnrSubTabLandingBadge` 作为落点徽章；
 * 3. 宿主根 `Box` 最上层放 `EnrTabFlightOverlay(registry, activeLabel)`（放在所有子页内容之后，
 *    不被页面 alpha 或裁切遮挡），从源 tab 实测矩形精确飞向落点徽章矩形，落地淡出由徽章接住。
 */
@Composable
fun EnrSharedTabStrip(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    registry: EnrTabAnchorRegistry? = LocalEnrTabAnchors.current,
    equalWidth: Boolean = true,
    scrollable: Boolean = false,
) {
    if (labels.isEmpty()) return
    val t = InkTokens.current
    val safeSelected = selectedIndex.coerceIn(0, labels.size - 1)
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val cellWidthPx = with(androidx.compose.ui.platform.LocalDensity.current) { (maxWidth / labels.size).toPx() }
        val hScroll = rememberScrollState()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .then(if (scrollable && !equalWidth) Modifier.horizontalScroll(hScroll) else Modifier),
            horizontalArrangement = if (equalWidth) Arrangement.Start else Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            labels.forEachIndexed { index, label ->
                val on = index == safeSelected
                val baseMod = if (equalWidth) Modifier.weight(1f) else Modifier.widthIn(min = 56.dp)
                Box(
                    modifier = baseMod
                        .fillMaxHeight()
                        .onGloballyPositioned { coords ->
                            if (registry != null) registry.sourceRects[label] = coords.boundsInRoot()
                        }
                        .semantics { selected = on }
                        .clickable(role = Role.Tab, onClickLabel = "切到$label") {
                            registry?.let { reg -> reg.lastClickedSource = reg.sourceRects[label] ?: reg.lastClickedSource }
                            onSelect(index)
                        }
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(
                            text = label,
                            fontSize = 11.5.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (on) t.ink else t.inkSoft,
                            maxLines = 1,
                        )
                        Spacer(Modifier.height(2.dp))
                        // 每格短横线只做透明度交叉过渡：避免整排位移插值出现重影或多根线并显
                        val markAlpha by animateFloatAsState(targetValue = if (on) 1f else 0f, animationSpec = tween(180), label = "markAlpha")
                        Box(
                            Modifier.width(16.dp).height(2.dp)
                                .graphicsLayer { alpha = markAlpha }
                                .background(t.ink),
                        )
                    }
                }
            }
        }
    }
}

/** 目标页顶部的承物落点徽章：出现在新子页正文顶部，同时作为飞行胶囊的终点矩形。 */
@Composable
fun EnrSubTabLandingBadge(
    label: String,
    registry: EnrTabAnchorRegistry? = LocalEnrTabAnchors.current,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = t.ink,
            maxLines = 1,
            modifier = Modifier.onGloballyPositioned { coords ->
                if (registry != null) registry.targetRects[label] = coords.boundsInRoot()
            },
        )
    }
}

/**
 * 飞行胶囊层：监听 [activeLabel]，从注册表读取源 tab 矩形和目标徽章矩形播一次飞行。
 * 层本身装在宿主根 `Box` 的最上层（调用方用 `Modifier.matchParentSize()` 对齐窗口根 Box）。
 */
@Composable
fun EnrTabFlightOverlay(
    registry: EnrTabAnchorRegistry,
    activeLabel: String,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    val reduced = rememberEnrReducedMotion()
    val progress = remember { androidx.compose.animation.core.Animatable(1f) }
    var flightLabel by remember { mutableStateOf(activeLabel) }
    var fromR by remember { mutableStateOf<Rect?>(null) }
    var toR by remember { mutableStateOf<Rect?>(null) }
    var initialized by remember { mutableStateOf(false) }
    var overlayOrigin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    // 若 targetRects 因页面滚动未及时更新，用最近一次成功值兜底
    var lastResolvedLabel by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(activeLabel, registry.targetRects[activeLabel]) {
        if (reduced) return@LaunchedEffect
        val dst = registry.targetRects[activeLabel] ?: return@LaunchedEffect
        if (!initialized) {
            initialized = true
            lastResolvedLabel = activeLabel
            flightLabel = activeLabel
            return@LaunchedEffect
        }
        if (lastResolvedLabel == activeLabel) return@LaunchedEffect
        val src = registry.sourceRects[activeLabel]
            ?: registry.lastClickedSource
            ?: registry.sourceRects.values.firstOrNull()
            ?: Rect(dst.left, 0f, dst.right, 24f)
        lastResolvedLabel = activeLabel
        flightLabel = activeLabel
        fromR = src
        toR = dst
        progress.snapTo(0f)
        progress.animateTo(1f, animationSpec = tween(360, easing = EnrMotionSpec.PaperCurve))
    }

    val src = fromR
    val dst = toR
    if (src != null && dst != null && progress.value < 0.999f && flightLabel == activeLabel) {
        Box(
            modifier = modifier.onGloballyPositioned { coords ->
                overlayOrigin = coords.positionInRoot()
            },
        ) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            val frame = tabFlightFrame(
                src.left, src.top, src.width, src.height,
                dst.left, dst.top, dst.width, dst.height, progress.value,
            )
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        translationX = frame.left - overlayOrigin.x
                        translationY = frame.top - overlayOrigin.y
                    }
                    .width(with(density) { frame.width.toDp() })
                    .height(with(density) { frame.height.toDp() })
                    .clip(RoundedCornerShape(8.dp))
                    .background(t.key.copy(alpha = 0.92f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = flightLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.ink.copy(alpha = frame.labelAlpha),
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 页面级统一容器切换：把「非导航型页内状态切换」包进标准过渡。
 *
 * [targetState] 只在状态边沿变化时切换；列表数据/轮询字段改变不会重播（因为 targetState 不随它们变）。
 */
@Composable
fun <S> EnrStateSwitch(
    targetState: S,
    transitionSpec: () -> ContentTransform,
    modifier: Modifier = Modifier,
    content: @Composable (S) -> Unit,
) {
    val reduced = rememberEnrReducedMotion()
    androidx.compose.animation.AnimatedContent(
        targetState = targetState,
        modifier = modifier,
        contentAlignment = Alignment.TopStart,
        transitionSpec = { if (reduced) ContentTransform(EnterTransition.None, ExitTransition.None) else transitionSpec() },
        label = "enrStateSwitch",
    ) { target -> content(target) }
}
