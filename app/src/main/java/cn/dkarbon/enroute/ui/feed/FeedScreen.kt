package cn.dkarbon.enroute.ui.feed

import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.provider.CalendarContract
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.rememberTextMeasurer
import cn.dkarbon.enroute.ui.theme.InkLevel
import cn.dkarbon.enroute.ui.theme.InkTokenSet
import cn.dkarbon.enroute.ui.theme.Ledger
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.State
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.foundation.text.selection.SelectionContainer
import cn.dkarbon.enroute.data.feed.BodyBlock
import cn.dkarbon.enroute.data.feed.BodySpan
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import cn.dkarbon.enroute.data.feed.FeedGuard
import cn.dkarbon.enroute.data.feed.FeedImages
import cn.dkarbon.enroute.data.feed.FeedParser
import java.io.File
import cn.dkarbon.enroute.data.feed.FeedItem
import cn.dkarbon.enroute.data.feed.FeedSources
import cn.dkarbon.enroute.data.feed.SourceResult
import cn.dkarbon.enroute.data.feed.SyncSeg
import cn.dkarbon.enroute.ui.common.CampusNetworkHint
import cn.dkarbon.enroute.ui.common.NetFailure
import cn.dkarbon.enroute.ui.common.campusNetworkLine
import cn.dkarbon.enroute.ui.common.openLocalFile
import cn.dkarbon.enroute.ui.common.openWebUrl
import cn.dkarbon.enroute.ui.common.rememberListScrollState
import cn.dkarbon.enroute.ui.ledger.LedgerGroupBreak
import cn.dkarbon.enroute.ui.ledger.LedgerGutter
import cn.dkarbon.enroute.ui.ledger.LedgerGutterGap
import cn.dkarbon.enroute.ui.ledger.LedgerGroupTitle
import cn.dkarbon.enroute.ui.ledger.LedgerRow
import cn.dkarbon.enroute.ui.ledger.LedgerTnum
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.Motion
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.theme.Soil
import cn.dkarbon.enroute.ui.theme.Space
import cn.dkarbon.enroute.ui.theme.Stroke
import cn.dkarbon.enroute.ui.theme.feedChannelInk
import cn.dkarbon.enroute.ui.theme.primaryInk
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import cn.dkarbon.enroute.ui.icons.AppIcons
import cn.dkarbon.enroute.ui.kit.AnchoredCardOverlay
import cn.dkarbon.enroute.ui.kit.DetailScaffold
import cn.dkarbon.enroute.ui.kit.InkTinyLoader
import cn.dkarbon.enroute.ui.kit.PaperTex
import cn.dkarbon.enroute.ui.kit.paperTexture
import cn.dkarbon.enroute.ui.kit.backdropBlur

/** 页眉标题行高度：44dp（触区仍按 48dp 宽给图标）。 */
private val FeedTitleRowHeight = 44.dp

/**
 * 下拉刷新的阈值：**内容位移**到这里就算拉满（2026-12-11 第三版）。
 *
 * 80dp 是 Material3 `PullToRefreshDefaults` 与 SwipeRefreshLayout（64dp）同一量级，
 * JetNews / nowinandroid / tivi 用的也都是这个数。上一版按屏高取 1/3（≈267dp）没有先例，
 * 「拉到能刷」本身成了一件事很累的活 —— 这是主人说「体感不及格」的一半。
 *
 * 配合 [PullTracker] 的 0.5 拖动乘数，手指实际要走 160dp 才拉满。
 */
private val PullTrigger = 80.dp

/**
 * 抓取期间的悬停高度（2026-12-06 第三版）：阈值三分之一屏、抓取时槽要收回到这么高。
 * 阈值大是为了「别一碰就刷」，但刷新跑起来还占着三分之一屏就是在浪费内容位置 ——
 * 一松手就收成 64dp 的一行进度，抓完再按结果收 / 停。
 */
private val PullHoldHeight = 64.dp

/**
 * 「手势结束了吗」的探针窗口（2026-12-11 第三版：80ms）。
 *
 * nestedScroll 只给位移、不给「手指抬起」事件，所以只能看「多久没有新的滚动帧」。
 * 它**不是判定闸**：刷不刷只看位移过没过线；这里只是等手停下来，好在松手后做吸附和回弹。
 * 上一版是 200ms，且兼作判定闸（要求「停够才刷」）—— 那是体感差的另一半来源。
 */
private const val GestureSettleMs = 80L

/** 结果反馈停留时长：只有「新增 N 条 · 时间」「已是最新」会自动收，带校园网提示的不收。 */
private const val PullResultHoldMs = 2600L

/** 竞赛截止跑马灯一行的高度（主人 2026-12-04：原来 98dp 的色带卡太占地方）。 */
private val TickerHeight = 34.dp

/** 跑马灯一条标题从右缘外滚到左缘外的时长，也是换下一条的周期。 */
private const val TickerSpanMs = 7000

/**
 * 页眉吸附的弹簧刚度（2026-12-11 第三版）：临界阻尼、无回弹。
 *
 * 只在「松手且停在一半」时用 —— 拖动期间一律跟手，不走动画。
 * M3 的 appbar settle 用的也是这个量级（`Spring.StiffnessMediumLow` 附近）。
 */
private const val HeaderSettleStiffness = 900f

/**
 * 系统「减少动画」开关（动画时长倍率 = 0）。
 * 每个列表行都要读它，所以只在 [FeedScreen] 根部观察一次、用 CompositionLocal 下发 ——
 * 否则每行一个 ContentObserver。
 */
private val LocalReducedMotion = staticCompositionLocalOf { false }

/** 「想加别的网站？」落到 GitHub issue 新建页，标题与正文预填（不要真实姓名学号）。 */
/** 学校 WebVPN：校外读校内站点的唯一官方通路（mangoVPN 是另一条，学生自备） */
private const val WEBVPN_URL = "https://webvpn.syau.edu.cn/"
private const val NEW_SOURCE_URL =
    "https://github.com/Starzzb/SYAU-enroute/issues/new" +
        "?title=%5B%E6%96%B0%E5%A2%9E%E6%9D%A5%E6%BA%90%5D" +
        "&body=%E7%BD%91%E7%AB%99%E5%90%8D%EF%BC%9A%0A%E7%BD%91%E5%9D%80%EF%BC%9A%0A%E6%83%B3%E7%9C%8B%E4%BB%80%E4%B9%88%EF%BC%9A"

/**
 * 资讯页（2026-11-13 按设计评审规格重做，见 docs/评审-资讯页信息架构.md）。
 *
 * 三层漏斗，不让用户被信息流淹没：
 * ```
 * 待办层  截止提醒条（真实 deadline ≤3 天才出现，可关闭，跨天/新条目重现）
 * 分流层  频道 chips（数字=未读数）+ meta 行（全部已读入口）
 * 阅读层  分组 sticky 头 + 密度分级卡片 + 渲染分页 30+30（已读退后）
 * ```
 *
 * 红点三级同源（条目 6dp 点 / chip 未读数 / tab 徽标），消除路径：
 * 点开详情、长按卡片菜单、频道级「全部已读」（无确认+5s 撤销）、全局级（确认框+撤销）。
 *
 * 正文维持「点开才抓、抓完永久缓存」；缓存命中不闪加载态。
 * 派生行全部由 VM 计算（FeedRows），pager 页只读结果，beyondViewportPageCount=0。
 */
@Composable
fun FeedScreen(ui: FeedUiState, vm: FeedViewModel, modifier: Modifier = Modifier) {
    val detail by vm.detail.collectAsState()
    BackHandler(enabled = detail.item != null) { vm.closeDetail() }

    // 下载后的本地预览（2026-12-13）：PDF / 图片 / 文本都在软件内看；
    // Office / 压缩包交系统查看器。状态提到这一层，预览才能盖住整个详情页。
    val ctx = LocalContext.current
    var previewFile by remember { mutableStateOf<Pair<File, String>?>(null) }
    val onOpenLocal: (File, String, String) -> Unit = { f, name, remoteUrl ->
        if (previewKindOf(f) != LocalPreviewKind.OTHER) {
            previewFile = f to name
        } else if (!openLocalFile(ctx, f)) {
            // 系统里没有能打开它的 App：退回浏览器，不让用户卡在「点了没反应」
            openWebUrl(ctx, remoteUrl)
        }
    }

    // 票 26：详情与列表是 if/else 两个分支，切过去时列表整棵被销毁。
    // 用 SaveableStateHolder 按「路由」存下两个分支的 saveable 状态（pager 页码 + 列表位置），
    // 返回时原位恢复；配合 FeedPage 里的 rememberListScrollState 才完整。
    val routeStates = rememberSaveableStateHolder()
    // 收藏三拍的第三拍落在列表行上：这里持着「刚刚被收藏/取消收藏的那一条」，
    // 详情页与长按菜单都往这里写，回到列表时对应行闪一下再淡掉（m31 A3）。
    val flashKey = remember { mutableStateOf<String?>(null) }
    val d = detail.item
    // 「减少动画」只在这一层观察一次，往下用 CompositionLocal 传
    CompositionLocalProvider(LocalReducedMotion provides rememberReducedMotion()) {
        if (d != null) {
            routeStates.SaveableStateProvider("feed:detail") {
                FeedDetailView(
                    detail = detail,
                    vm = vm,
                    onBack = { vm.closeDetail() },
                    onStarred = { key -> vm.toggleStar(key); flashKey.value = key },
                    onOpenLocal = onOpenLocal,
                )
            }
        } else {
            routeStates.SaveableStateProvider("feed:list") {
                FeedListView(ui = ui, vm = vm, flashKey = flashKey, modifier = modifier)
            }
        }

        // 本地预览盖在最上层；返回键由它自己接
        previewFile?.let { (file, name) ->
            LocalPreviewScreen(file = file, title = name, onClose = { previewFile = null })
        }
    }
}

// ── 列表 ──────────────────────────────────────────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FeedListView(
    ui: FeedUiState,
    vm: FeedViewModel,
    flashKey: MutableState<String?>,
    modifier: Modifier,
) {
    val t = InkTokens.current
    val ruleLv = InkLevel.current.rule
    val cats = FeedViewModel.CATEGORIES
    val pagerState = rememberPagerState(pageCount = { cats.size })
    val scope = rememberCoroutineScope()

    // 浏览器出口：⋯ 菜单「来源」组每行、以及 item 的原文链接。
    // 走 [openWebUrl]：只放行 http/https，打不开时留日志（不再静默吞）。
    val ctx = LocalContext.current
    val openUrl: (String) -> Unit = { u -> openWebUrl(ctx, u) }

    // 首帧后补抓一次：冷启动不被网络拖住
    LaunchedEffect(Unit) { vm.refreshIfEmpty() }
    LaunchedEffect(pagerState.currentPage) { vm.setFilter(cats[pagerState.currentPage]) }
    // 反向同步：详情页点分类名 / 来源名会直接改 VM 的 filter（并切回「全部」），
    // 这时 pager 还停在原来的页 —— 不跟上就会出现「页是竞赛、筛的是全部」的不一致。
    // 这条只在 filter 真的与当前页不同才滚，避免和上一条互相拉扯。
    LaunchedEffect(ui.filter) {
        val idx = cats.indexOf(ui.filter)
        if (idx >= 0 && idx != pagerState.currentPage) {
            scope.launch { pagerState.animateScrollToPage(idx) }
        }
    }

    // 成功横幅 4s / 撤销条 5s 自动收起（只在存在时跑计时，不常驻循环）
    LaunchedEffect(ui.banner?.at) {
        if (ui.banner?.tone == FeedBanner.Tone.OK) {
            delay(4000)
            vm.expireBanner()
        }
    }
    LaunchedEffect(ui.undo?.at) {
        if (ui.undo != null) {
            delay(5000)
            vm.expireUndo()
        }
    }

    // 浮层状态：长按卡片菜单 / 页头⋯菜单 / 全局已读确认 / 失败明细
    var quickItem by remember { mutableStateOf<FeedItem?>(null) }
    // 长按位置的锚点：快捷操作卡要从那条卡片下方长出来（和页头 ⋯ 同一套语言）
    var quickAnchor by remember { mutableStateOf<Rect?>(null) }
    var headerMenu by remember { mutableStateOf(false) }
    // ⋯ 按钮在根坐标里的矩形：锚定卡片的折角据此指回按钮（形态 C，主人 2026-11-20 定案）
    var moreAnchor by remember { mutableStateOf<Rect?>(null) }
    var confirmAllRead by remember { mutableStateOf(false) }
    var failDetail by remember { mutableStateOf(false) }

    val currentCat = cats[pagerState.currentPage]
    // 账页 v3 页眉状态：未读 + 总条数 + 最近更新时间。数字的衬线等宽由 LedgerHeader 内部统一处理。
    val headerStatus = remember(ui.unread, ui.items.size, ui.lastSyncAt) {
        buildString {
            if (ui.unread > 0) append("${ui.unread} 未读 · ")
            append("${ui.items.size} 条")
            if (ui.lastSyncAt > 0) {
                val f = java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT)
                append(" · ").append(f.format(java.util.Date(ui.lastSyncAt))).append(" 更新")
            }
        }
    }
    // 搜索行按需展开（m31 A2）：「查」按钮退役，放大镜就是唯一入口。
    // 放大镜是**开关**：点一次开、再点一次关（主人 2026-11-20 指出旧版点了关不掉）。
    // 有筛选在身时不再强制常驻 —— 否则用户关不掉；改为按钮本身亮起来表示「筛选还开着」。
    val searchFocus = remember { FocusRequester() }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    val wantSearch = searchOpen
    LaunchedEffect(wantSearch) {
        if (wantSearch) runCatching { searchFocus.requestFocus() }
    }

    // 页眉收纳（m31 A1）：只观察「当前页」的滚动状态。
    // 每个分类页在 pager 里是独立 LazyColumn，由 FeedPage 把它的 LazyListState 上报到这个槽位；
    // 切页时旧页 dispose 清空、新页重报 —— 比较相等才清，避免旧页 onDispose 把新页刚报的抹掉。
    val listStateSlot = remember { mutableStateOf<LazyListState?>(null) }

    // 页眉只做两态显隐（主人 2026-12-06 定）：内容区零参与，手势完全交给列表。
    // 页眉浮层自己量高度；列表顶部预留位是恒定值 —— 页眉收不收，正文一像素都不动。
    // headerPx = 可收纳块（标题行 / 搜索 / 播报 / 失败行）的满高，它就是位移的上限；
    // fixedPx = 钉在下面的频道块（频道行 / 来源条 / 下拉槽），不参与收纳。
    val headerPx = remember { mutableIntStateOf(0) }
    val fixedPx = remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val headerPad = with(density) { headerPx.intValue.toDp() }
    val fixedPad = with(density) { fixedPx.intValue.toDp() }
    val listTopPad = headerPad + fixedPad + Space.xs

    // 页眉位移（2026-12-11 第三版）：0 = 完全露出，headerPx = 完全收起。
    // 拖动期由 nestedScroll 直接写 —— 手指上滑多少它收多少，下滑第一像素就开始放；
    // 松手才吸附，吸附只看「过没过一半」，没有速度门、没有淡入淡出叠加在位移上。
    val headerShift = remember { mutableFloatStateOf(0f) }
    var headerJob by remember { mutableStateOf<Job?>(null) }

    // 手势心跳：滚动每来一帧就 +1，吸附动画只认这个计数。
    // 旧版 snapshotFlow 观察的是 collapse 本身，而吸附动画又写回 collapse ——
    // 写一次就打断一次 collectLatest，于是每 140ms 只挪一帧，页眉看起来是「爬」回去的
    // （主人 2026-11-23 报的原症状：下滑之后灵敏度极低、很久才归位、甚至整块不回来）。
    val touchTick = remember { mutableIntStateOf(0) }

    // 下拉刷新槽（主人 2026-12-04 定）：页眉全放回、列表在顶之后继续下滑，这段距离就长成槽。
    // 槽比 24dp 的牛顿摆矮时只露下半颗、球不摆；过阈值松手才摆起来并真的去抓。
    //
    // 2026-12-06 第二版（主人：要 QQ 那种跟手感，别用强阻尼）：
    // 拖动过程 1:1 跟手、过阈值橡皮筋；防误触改成只看「松手那一刻的速度」——
    // fling 的定义就是松手时手指还在飞，慢慢拉的人松手前必然减速到接近 0。
    val pull = remember { mutableFloatStateOf(0f) }
    val pullTrigger = with(density) { PullTrigger.toPx() }
    val tracker = remember(pullTrigger) {
        PullTracker(triggerPx = pullTrigger)
    }
    var pullHold by remember { mutableStateOf(false) }
    var pullArmed by remember { mutableStateOf(false) }
    var pullResult by remember { mutableStateOf<FeedBanner?>(null) }
    val loadingNow by rememberUpdatedState(ui.loading)

    fun nowMs(): Long = System.nanoTime() / 1_000_000L

    // 页眉动画的唯一入口：拖动必须先取消它，否则手指压着、弹簧还在往回拉。
    fun cancelHeaderAnim() {
        headerJob?.cancel()
        headerJob = null
    }

    // 松手吸附（2026-12-11 第三版）：停在中途才动，只看「过没过一半」，不看速度。
    // 拖动期间一律不走动画 —— 位移就是手指位移，这是「跟手」的定义。
    fun settleHeader() {
        val h = headerPx.intValue.toFloat()
        if (h <= 0f) return
        val cur = headerShift.floatValue
        if (cur <= 0.5f) { headerShift.floatValue = 0f; return }
        if (cur >= h - 0.5f) { headerShift.floatValue = h; return }
        val target = if (cur >= h / 2f) h else 0f
        cancelHeaderAnim()
        headerJob = scope.launch {
            animate(
                cur,
                target,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = HeaderSettleStiffness,
                ),
            ) { v, _ -> headerShift.floatValue = v }
        }
    }

    // 手势层（2026-12-11 第三版，照 M3 / yokai 的派发次序）：
    //   上滑在 pre 收 —— 页眉先收，收满了剩余才交给列表；
    //   下滑在 post 收 —— 列表滚不动了剩下的量先放页眉，放满才长下拉槽。
    // 页眉是**连续位移**而不是布尔开关：任何一帧都跟手，不做淡入淡出。
    val collapseConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y >= 0f) return Offset.Zero
                touchTick.intValue++
                // 结果槽先让位：校园网那条不自动收，但不能永远占着顶上一行
                if (pullResult != null) pullResult = null
                // 悬停期间上推 = 手动回弹（主人 2026-12-05：期间可以手动回弹）。
                // 必须先解除 hold，否则下一帧 LaunchedEffect(ui.loading) 又把槽摆回来。
                if (pullHold) {
                    pullHold = false
                    pullArmed = false
                    tracker.reset()
                }

                // ① 下拉槽先收（手指按着往回推）：槽和页眉都跟手，谁在屏上先收谁
                if (pull.floatValue > 0f) {
                    val take = (-available.y).coerceAtMost(pull.floatValue)
                    pull.floatValue -= take
                    tracker.retract(take)
                    pullArmed = tracker.armed
                    return Offset(0f, -take)
                }

                // ② 页眉再收：手指上滑多少它收多少，收满才把剩下的交给列表
                val h = headerPx.intValue.toFloat()
                if (h > 0f && headerShift.floatValue < h) {
                    cancelHeaderAnim()
                    val take = (-available.y).coerceAtMost(h - headerShift.floatValue)
                    headerShift.floatValue += take
                    return Offset(0f, -take)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (available.y <= 0f) return Offset.Zero
                touchTick.intValue++
                if (pullHold) return Offset.Zero

                // ① 页眉还没放回：向下第一像素就开始放（这就是「下滑就回来」）
                val h = headerPx.intValue.toFloat()
                if (h > 0f && headerShift.floatValue > 0f) {
                    cancelHeaderAnim()
                    val use = available.y.coerceAtMost(headerShift.floatValue)
                    headerShift.floatValue -= use
                    val rest = available.y - use
                    if (rest <= 0f) return Offset(0f, use)
                    tracker.feed(rest)
                    pull.floatValue = tracker.pull
                    pullArmed = tracker.armed
                    return Offset(0f, available.y)
                }

                // ② 页眉已放回，剩下的下滑量长下拉槽
                // 只有手指拖动才长槽（2026-12-11 主人指令）：快速甩到顶部时，
                // 手指走后剩下的那段惯性也会以 available.y > 0 报进来，
                // 把它当下拉就会「甩到顶就刷新」。惯性只负责到顶，不负责刷新。
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                tracker.feed(available.y)
                pull.floatValue = tracker.pull
                pullArmed = tracker.armed
                return Offset(0f, available.y)
            }
        }
    }

    // 松手结算：页眉吸附 + 下拉槽「过线就刷、没过弹回」。
    // 80ms 没有新滚动帧就当手势结束 —— 它只决定「什么时候结算」，不参与「刷不刷」。
    LaunchedEffect(Unit) {
        snapshotFlow { touchTick.intValue }.collectLatest {
            delay(GestureSettleMs)
            settleHeader()
            val p0 = pull.floatValue
            if (p0 > 0f && !pullHold) {
                val go = tracker.release(nowMs())
                pullHold = go
                pullArmed = go
                val holdAt = with(density) { PullHoldHeight.toPx() }
                animate(
                    p0,
                    if (go) holdAt else 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = 1500f,
                    ),
                ) { v, _ -> pull.floatValue = v }
                if (go && !loadingNow) vm.refresh()
                tracker.reset()
            }
        }
    }

    // 抓完：把结果摆进槽里。带校园网提示的那条不自动收，等用户滚走
    LaunchedEffect(ui.loading) {
        if (ui.loading || !pullHold) return@LaunchedEffect
        pullHold = false
        val b = ui.banner
        pullResult = b
        // 只有全成功那一档自动收；PARTIAL / FAIL 都要留在屏上（用户得知道内容不完整 / 这轮白抓了）
        if (shouldAutoCollapsePullResult(b)) {
            delay(PullResultHoldMs)
            pullResult = null
        }
    }

    // 槽里没东西了就收掉
    LaunchedEffect(pullResult) {
        if (pullResult == null && !pullHold) {
            val from = pull.floatValue
            if (from > 0f) animate(from, 0f, animationSpec = tween(Motion.base)) { v, _ -> pull.floatValue = v }
        }
    }

    // 详情页/长按菜单收藏后回列表：让那一行闪一下（三拍的第三拍）。没上屏就 600ms 后作废。
    LaunchedEffect(flashKey.value) {
        val k = flashKey.value ?: return@LaunchedEffect
        delay(600)
        if (flashKey.value == k) flashKey.value = null
    }

    // 页眉收满就整块退出组合（不占点击热区）；其余时候位移即手指，没有淡入淡出。
    // 用 derivedStateOf 而不是直接读 floatValue：位移每帧都变，但只有「进出组合」这一位是真状态。
    val headerOn by remember {
        derivedStateOf {
            headerPx.intValue == 0 || headerShift.floatValue < headerPx.intValue - 1f
        }
    }

    // 页眉浮在列表之上（m31 A1）：Box 叠层 —— 列表自己占满，contentPadding.top 预留页眉高度；
    // 页眉只在自己图层上位移 / 淡出，任何一帧都不改布局尺寸，正文纹丝不动。
    Box(modifier.fillMaxSize().clipToBounds()) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                // 列表跟着页眉一起上移（2026-12-11）：页眉是浮层、列表自己占满，
                // 只挪页眉会在它下面留一条空白带。这里把列表整体上移同样距离、并长高同样距离，
                // 于是列表首条正好顶到页眉下沿，界面上下两半永远咬合。
                .layout { measurable, c ->
                    val up = headerShift.floatValue.toInt()
                    val tall = if (c.hasBoundedHeight) c.maxHeight + up else c.maxHeight
                    val placeable = measurable.measure(
                        c.copy(minHeight = if (c.hasBoundedHeight) c.minHeight + up else c.minHeight, maxHeight = tall),
                    )
                    // 外层仍报原高度：列表底部贴着导航栏不动
                    layout(placeable.width, if (c.hasBoundedHeight) c.maxHeight else placeable.height) {
                        placeable.place(0, -up)
                    }
                }
                .nestedScroll(collapseConnection)
                // 浮层开着时把背板真模糊掉（API 31+；更老机型由卡片自带三层纸兜底）
                .backdropBlur(headerMenu),
            beyondViewportPageCount = 0,
            key = { cats[it] },
        ) { page ->
            val cat = cats[page]
            val rows = ui.rowsByChannel[cat].orEmpty()
            if (rows.isEmpty()) {
                // 空态/骨架不是 LazyColumn，吃不到 contentPadding —— 单独让出页眉那一条
                Box(Modifier.fillMaxSize().padding(top = listTopPad)) {
                    if (ui.loading && ui.items.isEmpty()) {
                        SkeletonList()
                    } else {
                        EmptyChannel(ui = ui, channel = cat, vm = vm)
                    }
                }
            } else {
                FeedPage(
                    rows = rows,
                    category = cat,
                    today = ui.today,
                    onOpen = vm::open,
                    onLongClick = { item, rect -> quickItem = item; quickAnchor = rect },
                    onToggleGroup = vm::toggleGroup,
                    onLoadMore = { vm.loadMore(cat) },
                    // 筛选签名：换筛选/搜索/密度就回顶部（新内容），只换频道不回顶部（同级回退）
                    resetKey = "${ui.query}|${ui.onlyUnread}|${ui.starredOnly}|${ui.sourceFilter}|${ui.compactByChannel[cat]}",
                    listStateSlot = listStateSlot,
                    topPadding = listTopPad,
                    flashKey = flashKey.value,
                    onFlashDone = { flashKey.value = null },
                )
            }
        }

        // 页眉浮层：叠在列表之上，自带纸底（内容从它下面滚过）。收满时上半块不参与组合，
        // 免得一层看不见的点击热区压在列表上；headerPx 记的高度不会丢，列表预留位置照旧。
        // 2026-12-11 第二稿：频道行（全部/竞赛/证书…）不参与收纳 —— 它收起来等于把导航藏了，
        // 所以页眉拆成「可收纳的上半块」和「钉在下面的频道块」，只有上半块跟着手指走。
        // 不动的裁剪框：页眉上滑时在正文区顶边被裁掉，不会画到状态栏上
        Box(Modifier.align(Alignment.TopStart).fillMaxWidth().clipToBounds()) {
        Column(Modifier.fillMaxWidth().background(t.paper)) {
        // 可收纳块：按手指位移整体上移，露出来的高度就是「页眉还剩多少」。
        // 高度在 layout 期算，不进组合 —— 拖动每帧只重排这一块，不重组内容。
        // 收满就整块退出组合：只退这块，下面的频道块必须一直在。
        if (headerOn) {
        Column(
                Modifier
                    .fillMaxWidth()
                    .layout { measurable, c ->
                        val p = measurable.measure(Constraints(maxWidth = c.maxWidth))
                        val full = p.height
                        if (full > 0) headerPx.intValue = full
                        val h = (full - headerShift.floatValue.toInt()).coerceAtLeast(0)
                        layout(p.width, h) { p.place(0, h - full) }
                    }
                    .clipToBounds(),
            ) {
                // 标题行：一行「资讯 + 状态 + 放大镜 + ⋯」。除动作名外不写任何说明性文字。
                Row(
                    Modifier.fillMaxWidth().height(FeedTitleRowHeight).padding(start = Space.l),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("资讯", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = t.ink)
                    Box(
                        Modifier.weight(1f).padding(start = Space.s),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Text(
                            headerStatus,
                            fontSize = 11.5.sp,
                            color = t.inkFaint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        Modifier
                            .width(48.dp)
                            .height(FeedTitleRowHeight)
                            // 开关：开着时再点一次就收起来（旧版只会打开，关不掉）
                            .clickable(onClickLabel = "搜索") { searchOpen = !searchOpen },
                        contentAlignment = Alignment.Center,
                    ) {
                        // 筛选在身 / 搜索开着 → 图标亮起，不靠文字告诉用户
                        val lensOn = wantSearch || ui.hasFilter
                        Icon(
                            Icons.Outlined.Search,
                            contentDescription = null,
                            tint = if (lensOn) primaryInk() else t.inkSoft,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Box(
                        Modifier
                            .width(48.dp)
                            .height(FeedTitleRowHeight)
                            .onGloballyPositioned { moreAnchor = it.boundsInRoot() }
                            .clickable(onClickLabel = "更多操作") { headerMenu = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("⋯", fontSize = 14.sp, color = t.inkSoft, letterSpacing = 0.4.sp)
                    }
                }
                Box(Modifier.fillMaxWidth().height(Stroke.hairline).background(t.inkFaint.copy(alpha = InkLevel.scaledAlpha(ruleLv, 0.90f))))

                if (wantSearch) {
                    SearchRow(
                        query = ui.query,
                        onlyUnread = ui.onlyUnread,
                        starredOnly = ui.starredOnly,
                        hasFilter = ui.hasFilter,
                        focusRequester = searchFocus,
                        onQuery = vm::setQuery,
                        onToggleUnread = vm::toggleOnlyUnread,
                        onToggleStarred = vm::toggleStarredOnly,
                        onClear = { vm.clearFilter(); searchOpen = false },
                    )
                }

                // 待办层：竞赛截止跑马灯（只在「全部」频道 + 有未截止竞赛时出现；点当前这条进正文）
                if (currentCat == "全部") {
                    DeadlineTicker(
                        items = ui.urgentCompetitions,
                        today = ui.today,
                        onOpenItem = vm::open,
                    )
                }

                // 刷新失败行：口径统一走 CampusNetworkHint（网络 / 服务端 / 解析，各说各的）
                ui.banner?.takeIf { it.failed.isNotEmpty() || it.skipped.isNotEmpty() }?.let { b ->
                    RefreshFailLine(
                        banner = b,
                        onDetail = { failDetail = true },
                        onWebVpn = { openUrl(WEBVPN_URL) },
                    )
                }

                // 分流层：频道筛选文字行（账页式，36dp，选中项下 2dp 短横线）
                }
                }
                // 频道块：不参与收纳。频道行是这个页面的主导航，收起来等于把导航藏了。
                // 它钉在可收纳块下面，随可收纳块的收缩顶到正文区顶部。
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(t.paper)
                        .onSizeChanged { fixedPx.intValue = it.height },
                ) {
                ChannelFilterRow(
                    cats = cats,
                    currentPage = pagerState.currentPage,
                    onSelect = { scope.launch { pagerState.animateScrollToPage(it) } },
                )

                // 来源筛选条（主人 2026-12-04 定：也要能从列表页直接进）。
                // 详情页点来源名跳回来时挂上；这里再点一次是撤掉。
                if (ui.sourceFilter.isNotBlank()) {
                    SourceFilterBar(
                        source = ui.sourceFilter,
                        count = ui.sourceCountOf(ui.sourceFilter),
                        onClear = vm::clearSource,
                    )
                }

                // 下拉刷新槽：挂在页眉下沿，待机时高度为 0，等于不存在。
                // 球垂着跟手长出来，过阈值（或已悬停/抓取中）才摆起来。
                PullSlot(
                    // 高度与 armed 都以供给器传下去：pull.floatValue 每帧被 onPostScroll 写，
                    // 在这里（页眉 Column 的组合作用域）读会让整个页眉每帧重组。
                    // 改成在 PullSlot 内部的 Layout 期 / derivedStateOf 里读，重组被关在槽里。
                    heightPx = { pull.floatValue },
                    // armed 来自判定器（拉满并驻留够了），不是「槽到阈值」——
                    // 这样球只在「真的要刷了」的时候才落笔尖
                    armedPx = { pullArmed || pullHold || ui.loading },
                    fetching = pullHold || ui.loading,
                    result = pullResult,
                    reduced = LocalReducedMotion.current,
                    total = ui.syncTotal,
                    done = ui.syncDone,
                    current = ui.syncCurrent,
                    segs = ui.syncSegs,
                )
                }
            }
        }

        // 撤销条：列表底部、导航之上（5s 自动消失）
        ui.undo?.let { u ->
            UndoBar(
                label = u.label,
                onUndo = vm::undoRead,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        // 长按卡片菜单：按 key 取**最新**条目渲染（评审 B14），
        // 菜单打开期间刷新/别处改状态不会用旧快照
        quickItem?.let { snap ->
            val item = ui.items.firstOrNull { it.key == snap.key } ?: snap
            AnchoredCardOverlay(
                anchor = quickAnchor,
                accent = t.ink,
                onDismiss = { quickItem = null; quickAnchor = null },
            ) {
                QuickActionsCard(
                    item = item,
                    onSetRead = { vm.setRead(item.key, it) },
                    onToggleStar = { vm.toggleStar(item.key); flashKey.value = item.key },
                    onDismiss = { quickItem = null; quickAnchor = null },
                )
            }
        }

        // 页头⋯菜单：锚定卡片（从按钮下方长出、折角指回去、点空白或返回键关）
        if (headerMenu) {
            AnchoredCardOverlay(
                anchor = moreAnchor,
                accent = t.primary,
                onDismiss = { headerMenu = false },
            ) {
                HeaderMenu(
                    ui = ui,
                    category = currentCat,
                    onRefresh = { vm.refresh(); headerMenu = false },
                    onChannelRead = { vm.markChannelRead(currentCat); headerMenu = false },
                    onAllRead = { confirmAllRead = true; headerMenu = false },
                    onToggleDensity = {
                        vm.setCompact(currentCat, !ui.compactOf(currentCat)); headerMenu = false
                    },
                    onFailDetail = { failDetail = true; headerMenu = false },
                    onToggleUnread = { vm.toggleOnlyUnread(); headerMenu = false },
                    onToggleStarred = { vm.toggleStarredOnly(); headerMenu = false },
                    onOpenSource = { openUrl(it); headerMenu = false },
                )
            }
        }

        if (failDetail) {
            AnchoredCardOverlay(
                anchor = moreAnchor,
                accent = t.brick,
                onDismiss = { failDetail = false },
                maxHeight = 420.dp,
                solid = true,
            ) {
                FailDetailCard(failed = ui.banner?.failed.orEmpty())
            }
        }

        if (confirmAllRead) {
            AlertDialog(
                onDismissRequest = { confirmAllRead = false },
                title = { Text("全部标为已读？", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "${ui.unread} 条未读的红点会消失，收藏和正文缓存不受影响。",
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        color = t.inkSoft,
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        confirmAllRead = false
                        vm.markChannelRead(null)
                    }) { Text("全部已读", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = t.primary) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmAllRead = false }) {
                        Text("取消", fontSize = 14.sp, color = t.inkSoft)
                    }
                },
                containerColor = t.card,
            )
        }
    }
}

// ── 搜索行 / 文字动作 ─────────────────────────────────────

/** 小号文字动作按钮：纯文字、48dp 触区，不画任何盒子与胶囊（账页 v3 的「容器框退场」）。 */
@Composable
private fun TextAction(
    label: String,
    color: Color,
    onClickLabel: String? = null,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .height(48.dp)
            .clickable(onClickLabel = onClickLabel, onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}

@Composable
private fun SearchRow(
    query: String,
    onlyUnread: Boolean,
    starredOnly: Boolean,
    hasFilter: Boolean,
    focusRequester: FocusRequester,
    onQuery: (String) -> Unit,
    onToggleUnread: () -> Unit,
    onToggleStarred: () -> Unit,
    onClear: () -> Unit,
) {
    val t = InkTokens.current
    val accent = primaryInk()
    val ruleLv = InkLevel.current.rule
    val focus = LocalFocusManager.current
    // 聚焦状态由 BasicTextField 的 InteractionSource 给出 —— 不额外加 state，避免与真实焦点脱节
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()

    // 下划线展开：0 → 1，从中间向两侧长出去（180ms）。
    // 用 Animatable 而不是 animateFloatAsState：需要能"打断重来"（快速点进点出时不跳）
    val lineGrow = remember { Animatable(0f) }
    LaunchedEffect(focused) {
        lineGrow.animateTo(
            targetValue = if (focused) 1f else 0f,
            animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        )
    }
    // 放大镜：聚焦时轻微放大 + 转一点；同样用 Animatable 便于打断
    val lensZoom = remember { Animatable(0f) }
    LaunchedEffect(focused) {
        lensZoom.animateTo(
            targetValue = if (focused) 1f else 0f,
            animationSpec = tween(durationMillis = 150),
        )
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .padding(start = Space.l, end = Space.l, top = Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 放大镜：内置矢量图标，聚焦时放大 1.08 + 转 8°
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = if (focused || query.isNotEmpty()) t.inkSoft else t.inkFaint,
                modifier = Modifier
                    .size(18.dp)
                    .graphicsLayer {
                        val z = 1f + 0.08f * lensZoom.value
                        scaleX = z
                        scaleY = z
                        rotationZ = 8f * lensZoom.value
                    },
            )
            Spacer(Modifier.width(8.dp))
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                // 光标与占位文字必须**同字号同行高**，否则 caret 会偏上/偏下几个像素
                textStyle = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, color = t.ink),
                cursorBrush = SolidColor(accent),
                interactionSource = interaction,
                modifier = Modifier.weight(1f).focusRequester(focusRequester),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                "搜标题 / 关键词",
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                color = t.inkFaint,
                            )
                        }
                        inner()
                    }
                },
            )
            if (query.isNotEmpty()) {
                Box(
                    Modifier.size(40.dp).clickable(onClickLabel = "清空搜索词") { onQuery("") },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = null,
                        tint = t.inkFaint,
                        modifier = Modifier.size(15.dp),
                    )
                }
            } else {
                Spacer(Modifier.width(4.dp))
            }
            // 未读 / 收藏：**常驻矢量图标按钮**（不再动态消失），选中填实 + 主色
            FilterIconButton(
                selected = onlyUnread,
                contentDesc = if (onlyUnread) "显示全部" else "只看未读",
                tint = accent,
                onClick = onToggleUnread,
            ) {
                Icon(
                    imageVector = if (onlyUnread) AppIcons.MarkEmailUnreadFilled else AppIcons.MarkEmailUnread,
                    contentDescription = null,
                    tint = if (onlyUnread) accent else t.inkSoft,
                    modifier = Modifier.size(19.dp),
                )
            }
            FilterIconButton(
                selected = starredOnly,
                contentDesc = if (starredOnly) "显示全部" else "只看收藏",
                tint = t.amber,
                onClick = onToggleStarred,
            ) {
                Icon(
                    imageVector = if (starredOnly) Icons.Filled.Star else AppIcons.StarBorder,
                    contentDescription = null,
                    tint = if (starredOnly) t.amber else t.inkSoft,
                    modifier = Modifier.size(19.dp),
                )
            }
            // 不额外放"清空筛选"图标：× 已能清词，未读/收藏再点一次即取消筛选。
            // 多一个漏斗只会让人犹豫该点哪个。
        }

        // 下划线：未激活是 1dp 的 rule；激活时主色从中间向两侧展开盖上去
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.l)
                .height(1.dp),
        ) {
            Box(Modifier.fillMaxSize().background(t.rule.copy(alpha = InkLevel.scaledAlpha(ruleLv, 0.90f))))
            Box(
                Modifier
                    .align(Alignment.Center)
                    .fillMaxHeight()
                    .fillMaxWidth(lineGrow.value)
                    .background(accent),
            )
        }
        Spacer(Modifier.height(6.dp))
    }
}

/**
 * 方形图标按钮（48dp 触区、无背景）。
 *
 * 三个筛选按钮共用：图标本身就是状态（填实=选中），不另加文字说明。
 */
@Composable
private fun FilterIconButton(
    selected: Boolean,
    contentDesc: String,
    tint: Color,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier
            .size(44.dp)
            .clickable(onClickLabel = contentDesc, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

// ── 截止行 / 刷新失败行 ─────────────────────────────────

/**
 * 竞赛截止跑马灯（主人 2026-12-04 定）：一行 34dp，不起框、不铺色带，坐在纸底上。
 *
 * 左边倒计时固定不滚；中间标题从右缘外滚到左缘外（每条 7s 线性）；
 * 一条滚完，连倒计时一起跳下一条。点当前正在滚的这条进正文，不跳竞赛频道总页。
 * 收所有未截止竞赛（已按截止日升序）；一条都没有时整行不出现。
 */
@Composable
private fun DeadlineTicker(
    items: List<FeedItem>,
    today: java.time.LocalDate,
    onOpenItem: (FeedItem) -> Unit,
) {
    if (items.isEmpty()) return
    val t = InkTokens.current
    val reduced = LocalReducedMotion.current
    val ruleLv = InkLevel.current.rule
    val n = items.size

    // 一条标题滚完 = 换下一条；整个轮播周期 = 条数 × 7s
    val cycle = rememberInfiniteTransition(label = "deadlineTicker")
    // 注意不能写 val pos by ...：那会把每帧的值读进组合期，整个 Row（倒计时 Text +
    // 标题字符串拼接 + clickable 标签）每帧重组。改成只读 State，位移在 offset { } 里现算。
    val pos = cycle.animateFloat(
        initialValue = 0f,
        targetValue = n.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = TickerSpanMs * n, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "deadlineTickerPos",
    )
    // 「减少动画」时停滚，静态显示最近截止那条（items 已按 deadline 升序）。
    // 换条才失效：idx 变了才重组，条内滚动的帧不重组。
    val idx by remember(reduced, n, items) {
        derivedStateOf { if (reduced) 0 else pos.value.toInt().coerceIn(0, n - 1) }
    }
    val item = items[idx]
    val dl = FeedRows.deadlineLabel(item, today)

    var laneW by remember { mutableIntStateOf(0) }
    var titleW by remember { mutableIntStateOf(0) }

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(TickerHeight)
                .clickable(onClickLabel = "打开 " + item.title) { onOpenItem(item) }
                .padding(horizontal = Space.l),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 倒计时：固定不滚，衬线等宽；剩 3 天内 brick / 7 天内 amber / 更远 inkFaint
            Text(
                dl?.text ?: "时间待定",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = when (dl?.tone) {
                    DeadlineTone.HOT -> t.brick
                    DeadlineTone.WARM -> t.amber
                    else -> t.inkFaint
                },
                maxLines = 1,
                style = LedgerTnum,
            )
            Spacer(Modifier.width(10.dp))
            // 标题泳道：滚出右缘 → 滚出左缘
            Box(
                Modifier
                    .weight(1f)
                    .height(TickerHeight)
                    .clipToBounds()
                    .onSizeChanged { laneW = it.width },
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .wrapContentWidth(Alignment.Start, unbounded = true)
                        // frac 在这里现算：这是 Draw/Layout 期，读 pos.value 不触发重组
                        .offset {
                            val p = pos.value
                            val i = if (reduced) 0 else p.toInt().coerceIn(0, n - 1)
                            val frac = if (reduced) 0f else (p - i).coerceIn(0f, 1f)
                            IntOffset((laneW - frac * (laneW + titleW)).roundToInt(), 0)
                        }
                        .onSizeChanged { titleW = it.width },
                ) {
                    Text(
                        item.title,
                        fontSize = 13.5.sp,
                        color = t.ink,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Visible,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            // 右向三角：这一行能点进去
            Canvas(Modifier.size(width = 4.dp, height = 6.dp)) {
                val p = androidx.compose.ui.graphics.Path()
                p.moveTo(0f, 0f)
                p.lineTo(size.width, size.height / 2f)
                p.lineTo(0f, size.height)
                p.close()
                drawPath(p, t.inkFaint)
            }
        }
        // 与列表之间只留一条 1dp 细线，不铺色带、不起框
        Box(
            Modifier
                .fillMaxWidth()
                .height(Stroke.hairline)
                .background(t.outline.copy(alpha = InkLevel.scaledAlpha(ruleLv, 0.32f))),
        )
    }
}

/**
 * 下拉刷新槽（主人 2026-12-06 定）：待机时高度为 0，等于不存在。
 *
 * 条里两行：上行「7 / 19 · 学生处」逐位滚动的数字 + 当前源名，下行是**被笔尖描出来的线**。
 * 拉满 80dp 笔尖才落下（之前只有刻线、没有笔尖）；落定后笔尖向上淡出，线保留一拍再让位给文案。
 */
@Composable
private fun PullSlot(
    heightPx: () -> Float,
    armedPx: () -> Boolean,
    fetching: Boolean,
    result: FeedBanner?,
    reduced: Boolean,
    total: Int,
    done: Int,
    current: String,
    segs: List<SyncSeg>,
) {
    val t = InkTokens.current
    // armed 每帧都可能变，但它只决定笔尖要不要落下来 —— 用 derivedStateOf 收窄成布尔，
    // false→true / true→false 才触发重组，其余帧只走重绘
    val armed by remember(armedPx) { derivedStateOf { armedPx() } }
    val text: String? = remember(result) {
        val b = result ?: return@remember null
        pullResultText(b)
    }
    // 同拍：数字滚动与笔尖摆动共用一个周期，中段最快（主人 2026-12-06）。
    // 周期按进度**分 5 档量化**而不是逐帧连续变化：tween 的 durationMillis 一变，
    // animateFloatAsState / animateFloat 就会重启，正在滚的数字和笔尖会断档
    // （2026-12-06 性能审计第 4 条）。量化后整个下拉过程只换 5 次 spec。
    val p = if (total > 0) done.toFloat() / total else 0f
    val bucket = (p * 4f).toInt().coerceIn(0, 4)
    val periodMs = 1200 - 150 * bucket

    Column(
        Modifier
            .fillMaxWidth()
            // 槽高在 Layout 期读：下拉每一帧只重排这一处，不重组页眉。
            // clipToBounds 也挪进来，保证高度为 0 时内容真的不画。
            .layout { measurable, constraints ->
                val h = heightPx().roundToInt()
                val c = constraints.copy(minHeight = h, maxHeight = h)
                val p = measurable.measure(c)
                layout(p.width, p.height) { p.place(0, 0) }
            }
            .clipToBounds()
            .padding(horizontal = Space.l)
            // 槽可以是三分之一屏高，文字贴底才不会悬在槽正中、离内容很远（2026-12-06 第三版）
            .padding(bottom = 14.dp),
        verticalArrangement = Arrangement.Bottom,
    ) {
        if (text != null) {
            Text(
                text,
                fontSize = 12.sp,
                color = t.inkSoft,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else if (!fetching) {
            // 还在拉、还没开始抓：说的是「现在该干什么」，不是「正在抓取…」
            // （2026-12-06 第二版：过线之前说下拉刷新，过线之后说松开刷新 —— 和 QQ、iOS 同口径）
            Text(
                if (armed) "松开刷新" else "下拉刷新",
                fontSize = 11.5.sp,
                color = if (armed) t.brick else t.inkSoft,
                fontWeight = if (armed) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
            )
        } else if (total == 0) {
            // 本轮一个源都不用抓（TTL 全部命中 / 校外无源）：没有进度可言，只说正在做什么
            Text("正在抓取…", fontSize = 12.sp, color = t.inkSoft, maxLines = 1)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Odometer(done = done, total = total, periodMs = periodMs, reduced = reduced)
                if (current.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        current,
                        fontSize = 11.5.sp,
                        color = t.inkSoft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        // 抓取中 / 有结果才画源进度条：纯下拉时 total 还是 0，rail 会退化成一个孤零零的短划
        //（2026-12-06 第三版真机发现）。下拉阶段只说「下拉 / 松开刷新」就够了。
        if (fetching || text != null) {
            Spacer(Modifier.height(9.dp))
            SourceRail(
                total = total,
                done = done,
                segs = segs,
                nibOn = text == null && (armed || fetching),
                reduced = reduced,
                periodMs = periodMs,
            )
        }
    }
}

/** 逐位滚动的进度数字：「7 / 19」。位宽固定，滚动时长 = 周期的一半。 */
@Composable
private fun Odometer(done: Int, total: Int, periodMs: Int, reduced: Boolean) {
    val t = InkTokens.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        done.toString().forEachIndexed { i, ch ->
            key(i) {
                if (!ch.isDigit()) {
                    Text(ch.toString(), fontSize = 12.sp, fontFamily = NumericFont, color = t.ink)
                } else {
                    val v by animateFloatAsState(
                        targetValue = (ch - '0').toFloat(),
                        animationSpec = tween(
                            durationMillis = if (reduced) 0 else periodMs / 2,
                            easing = FastOutSlowInEasing,
                        ),
                        label = "odoDigit",
                    )
                    Box(Modifier.width(8.dp).height(16.dp).clipToBounds()) {
                        Column(
                            Modifier.offset { IntOffset(0, (-v * 16.dp.roundToPx()).roundToInt()) },
                        ) {
                            for (d in 0..9) {
                                Text(
                                    d.toString(),
                                    fontSize = 12.sp,
                                    fontFamily = NumericFont,
                                    fontWeight = FontWeight.Bold,
                                    color = t.ink,
                                    modifier = Modifier.height(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        Text(
            " / " + total,
            fontSize = 12.sp,
            fontFamily = NumericFont,
            color = t.inkFaint,
        )
    }
}

/**
 * 描线轨道（主人 2026-12-06 定）：一条被笔尖连续描出来的线。
 *
 * · 段数 = min(本轮源数, 30)；超过 30 个源时线头按 done/total 比例落，数字仍显示真实总数。
 * · 段间 3dp 缺口当刻度；段内线性生长；当前段 clay 浅印。
 * · **失败段留 brick 短划**（不是灰、不是墨）—— 灰读起来像「还没轮到」，会误导。
 */
@Composable
private fun SourceRail(
    total: Int,
    done: Int,
    segs: List<SyncSeg>,
    nibOn: Boolean,
    reduced: Boolean,
    periodMs: Int,
) {
    val t = InkTokens.current
    val segments = total.coerceIn(1, 30)
    val segW = 8.dp
    val gap = 3.dp
    val railW = segW * segments + gap * (segments - 1)
    val headFrac = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
    // 失败段的 brick 短划共用一个 PathEffect：原来每个失败段都新建一个
    //（2026-12-06 性能审计第 5 条，全失败那帧是 21 个）。
    val density = LocalDensity.current
    val dashEffect = remember(density) {
        with(density) { PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx())) }
    }

    Box(Modifier.width(railW).height(22.dp)) {
        Row(
            Modifier.align(Alignment.BottomStart),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            for (j in 0 until segments) {
                val lo = (j * total / segments).coerceAtMost(segs.size)
                val hi = (((j + 1) * total) / segments).coerceAtLeast(lo + 1).coerceAtMost(segs.size)
                val slice = if (lo < hi) segs.subList(lo, hi) else emptyList()
                val bad = slice.any { it == SyncSeg.FAIL }
                val fill = if (slice.isEmpty()) 0f else slice.count { it != SyncSeg.PENDING }.toFloat() / slice.size
                Box(
                    Modifier
                        .width(segW)
                        .height(2.dp)
                        .background(t.outline.copy(alpha = 0.30f)),
                ) {
                    when {
                        bad -> Canvas(Modifier.fillMaxSize()) {
                            drawLine(
                                color = t.brick,
                                start = Offset(0f, size.height / 2f),
                                end = Offset(size.width, size.height / 2f),
                                strokeWidth = size.height,
                                pathEffect = dashEffect,
                            )
                        }
                        fill >= 1f -> Box(Modifier.fillMaxSize().background(t.ink))
                        fill > 0f -> Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(fill)
                                .background(primaryInk()),
                        )
                    }
                }
            }
        }
        RailNib(
            x = railW * headFrac - 1.dp,
            periodMs = periodMs,
            reduced = reduced,
            visible = nibOn,
        )
    }
}

/**
 * 笔尖：2dp 竖线 + 底端墨点，绕底端摆 ±11°（不平移 —— 读成「笔在摇」而不是「有东西来回走」）。
 * 永远压在线头正上方；落定时向上淡出，不硬删。
 */
@Composable
private fun RailNib(x: Dp, periodMs: Int, reduced: Boolean, visible: Boolean) {
    val t = InkTokens.current
    val fade = animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(240),
        label = "railNibFade",
    )
    // 隐藏后只留 240ms 淡出；淡出结束即停表，减弱动效时完全不创建无限动画。
    // fade 的读取只影响这 240ms 的局部重组，持续摆动仍只走 graphicsLayer。
    val phase = if (!reduced && (visible || fade.value > 0f)) {
        val cycle = rememberInfiniteTransition(label = "railNib")
        cycle.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = periodMs, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "railNibPhase",
        )
    } else {
        null
    }
    Box(
        Modifier
            .offset(x = x, y = (-3).dp)
            // 待机/减弱动效时不创建动画；旋转与淡出读取下沉到图层期。
            .graphicsLayer {
                val a = fade.value
                rotationZ = if (phase == null) 0f else 11f * kotlin.math.sin(phase.value * 2f * kotlin.math.PI.toFloat())
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                alpha = a
                translationY = -6.dp.toPx() * (1f - a)
            },
    ) {
        Box(
            Modifier
                .width(2.dp)
                .height(16.dp)
                .background(primaryInk(), RoundedCornerShape(topStart = 1.dp, topEnd = 1.dp)),
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .offset(y = 3.dp)
                .size(6.dp)
                .background(t.ink, androidx.compose.foundation.shape.CircleShape)
                .border(1.5.dp, t.paper, androidx.compose.foundation.shape.CircleShape),
        )
    }
}


/** 刷新失败行：只有部分/全部源失败才出现。口径统一走 [CampusNetworkHint]（图 + 一句），右端「详情」。 */
@Composable
private fun RefreshFailLine(
    banner: FeedBanner,
    onDetail: () -> Unit,
    onWebVpn: () -> Unit,
) {
    val t = InkTokens.current
    val failed = banner.failed
    val skipped = banner.skipped
    if (failed.isEmpty() && skipped.isEmpty()) return

    Column(Modifier.fillMaxWidth()) {
        if (failed.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 26.dp)
                    .padding(start = Space.l, end = Space.l),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 三句口径：超时/连不上 → Unreachable；HTTP 4xx/5xx → ServerError；解析不出 → Parse
                CampusNetworkHint(
                    failure = netFailureOf(failed.first().error),
                    modifier = Modifier.weight(1f),
                    compact = true,
                )
                Text(
                    "详情",
                    fontSize = 11.5.sp,
                    color = t.inkSoft,
                    modifier = Modifier.clickable(onClickLabel = "失败详情", onClick = onDetail).padding(start = Space.m),
                )
            }
        }
        // 校内源「没路」与「出错」是两件事：这里只说事实 + 给一条能走的路
        if (skipped.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 26.dp)
                    .padding(start = Space.l, end = Space.l),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CampusNetworkHint(
                    failure = NetFailure.Unreachable,
                    modifier = Modifier.weight(1f),
                    compact = true,
                )
                Text(
                    "WebVPN",
                    fontSize = 11.5.sp,
                    color = t.inkSoft,
                    modifier = Modifier
                        .clickable(onClickLabel = "打开学校 WebVPN", onClick = onWebVpn)
                        .padding(start = Space.m),
                )
            }
        }
    }
}

// ── 频道筛选文字行 ───────────────────────────────────────

/** 频道筛选：账页式一行 11.5sp 文字。选中项文字 + 2dp 短横线吃该频道语义强调色，未选中 inkSoft。 */
@Composable
private fun ChannelFilterRow(
    cats: List<String>,
    currentPage: Int,
    onSelect: (Int) -> Unit,
) {
    val t = InkTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(36.dp)
            // 与正文左沿对齐：保留页边槽 LedgerGutter 缩进 + 日期间隙 LedgerGutterGap
            .padding(start = Space.l + LedgerGutter + LedgerGutterGap, end = Space.l),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        cats.forEachIndexed { i, c ->
            val selected = currentPage == i
            // 选中项：文字与短横线都吃频道强调色（色系语义见 ui/theme/FeedChannelColors.kt）
            val accent = if (selected) feedChannelInk(c) else t.inkSoft
            // 36dp 整行触区；Column 恒定高度（文字 + 2dp 间隙 + 2dp 线），切页时文字不跳
            Box(
                Modifier.height(36.dp).clickable(onClickLabel = "切到$c 频道") { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        c,
                        fontSize = 11.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = accent,
                    )
                    Spacer(Modifier.height(2.dp))
                    Box(
                        Modifier
                            .width(16.dp)
                            .height(2.dp)
                            .background(if (selected) accent else Color.Transparent),
                    )
                }
            }
        }
    }
}

/**
 * 来源筛选条：挂在页眉里、频道筛选行下面。
 *
 * 形态：一行，「来源」小字 + 来源名 + 条数 + 右侧 ×。× 就是撤销的形态，不写「点击取消筛选」。
 * 出现条件是「筛选在身」—— 没有任何筛选时不占位（不给用户看一个空壳）。
 */
@Composable
private fun SourceFilterBar(source: String, count: Int, onClear: () -> Unit) {
    val t = InkTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(36.dp)
            .padding(start = Space.l + LedgerGutter + LedgerGutterGap, end = Space.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("来源", fontSize = 10.5.sp, color = t.inkFaint)
        Spacer(Modifier.width(Space.s))
        Text(source, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = t.ink)
        Spacer(Modifier.width(Space.s))
        Text("$count 条", fontSize = 11.sp, fontFamily = NumericFont, color = t.inkFaint)
        Spacer(Modifier.weight(1f))
        Box(
            Modifier
                .width(40.dp)
                .height(36.dp)
                .clickable(onClickLabel = "撤掉来源筛选", onClick = onClear),
            contentAlignment = Alignment.Center,
        ) {
            Text("×", fontSize = 15.sp, color = t.inkSoft)
        }
    }
}

// ── 列表页（派生行只读）──────────────────────────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FeedPage(
    rows: List<FeedRow>,
    category: String,
    today: java.time.LocalDate,
    onOpen: (FeedItem) -> Unit,
    onLongClick: (FeedItem, Rect?) -> Unit,
    onToggleGroup: (String) -> Unit,
    onLoadMore: () -> Unit,
    resetKey: String,
    listStateSlot: MutableState<LazyListState?>,
    topPadding: Dp,
    flashKey: String?,
    onFlashDone: () -> Unit,
) {
    // 票 26：saveable + 频道页 key，进详情返回原位；换筛选由 resetKey 触发回顶部
    val listState = rememberListScrollState(resetKey)

    // 把自己的 LazyListState 上报给页头（页眉按需隐藏读它）。
    // dispose 时只有槽里还是自己才清空：beyondViewportPageCount=0 只挂当前页，
    // 切页瞬间旧页 onDispose 若直接置空，会把新页刚上报的 state 抹掉。
    DisposableEffect(listState, listStateSlot) {
        listStateSlot.value = listState
        onDispose {
            if (listStateSlot.value === listState) listStateSlot.value = null
        }
    }

    // 分页触发（评审 B13）：对**索引值**响应而非布尔边沿，
    // 「还有更多」纳入判定 —— 到底不空调，短列表全可见首帧后即触发
    val footer = rows.lastOrNull() as? FeedRow.Footer
    val hasMore = footer != null && footer.shown < footer.total
    val lastVisible by remember {
        derivedStateOf { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
    }
    LaunchedEffect(lastVisible, rows.size, hasMore) {
        if (hasMore && FeedRows.shouldLoadMore(lastVisible, rows.size, footer!!.shown, footer.total)) {
            onLoadMore()
        }
    }

    // 账页 v3 的间距不走全局 spacedBy：条目间距 18dp 由 LedgerRow 内部的 9+1px+9 承担，
    // 组间 28dp + 短横线由「group-gap」插页承担 —— 这样最后一条之后才不拖一条多余分隔线。
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        // top 由页眉浮层量出来的高度决定（m31 A1）：页眉收起时这个值不变 —— 内容不跟着动
        contentPadding = PaddingValues(start = Space.l, end = Space.l, top = topPadding, bottom = Space.xxl),
    ) {
        rows.forEachIndexed { index, row ->
            when (row) {
                is FeedRow.Header -> {
                    // 组间边界：上一组末尾之后放 28dp 留白 + 56dp 短横线（缩进到正文左沿）
                    if (index > 0) {
                        item(key = "gap:${row.rowKey}", contentType = "group-gap") {
                            Column(Modifier.fillMaxWidth()) {
                                Spacer(Modifier.height(14.dp))
                                LedgerGroupBreak()
                                Spacer(Modifier.height(14.dp))
                            }
                        }
                    }
                    stickyHeader(key = row.rowKey, contentType = "header") {
                        LedgerGroupTitle(
                            label = row.label,
                            count = row.count,
                            collapsible = row.collapsible,
                            collapsed = row.collapsed,
                            onToggle = if (row.collapsible) ({ onToggleGroup(row.label) }) else null,
                        )
                    }
                }
                is FeedRow.Card -> item(key = row.rowKey, contentType = "entry") {
                    // 记下这一行在根坐标里的位置，长按菜单用它当锚点。
                    // 用不参与订阅的 holder 而不是 `by mutableStateOf`：原来滚动时
                    // onGloballyPositioned 每帧写一次 State，这一行就重组一次
                    //（2026-12-06 性能审计第 7 条）。holder 只在长按那一刻读一次。
                    val anchor = remember { RowAnchor() }
                    // 组内最后一条之后不加分隔线（修正 B）：下一条是组头/分页脚/列表尾都算
                    val lastInGroup = index + 1 >= rows.size ||
                        rows[index + 1] is FeedRow.Header ||
                        rows[index + 1] is FeedRow.Footer
                    // 收藏三拍的第三拍：该行底色闪一下（4% 主色，120ms 淡回纸色）
                    FlashRow(
                        flash = flashKey != null && flashKey == row.item.key,
                        onDone = onFlashDone,
                        modifier = Modifier.onGloballyPositioned { anchor.rect = it.boundsInRoot() },
                    ) {
                        LedgerRow(
                            item = row.item,
                            today = today,
                            compact = row.compact,
                            lastInGroup = lastInGroup,
                            onClick = { onOpen(row.item) },
                            onLongClick = { onLongClick(row.item, anchor.rect) },
                        )
                    }
                }
                is FeedRow.Footer -> item(key = row.rowKey, contentType = "footer") {
                    FeedPageFooter(shown = row.shown, total = row.total)
                }
            }
        }
    }
}

/**
 * 行锚点：长按菜单要用的根坐标矩形。
 *
 * 故意**不用** `MutableState` —— 滚动时 `onGloballyPositioned` 每帧都会回调，
 * 写 State 等于让这一行每帧重组一次（2026-12-06 性能审计第 7 条）。
 * 只在长按那一刻读一次，普通字段足够。
 */
private class RowAnchor {
    var rect: Rect? = null
}

@Composable
private fun FeedPageFooter(shown: Int, total: Int) {
    val t = InkTokens.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            if (shown < total) "已显示 $shown/$total" else "已到底 · 共 $total 条",
            fontSize = 11.sp,
            lineHeight = 16.sp,
            color = t.inkFaint,
        )
    }
}

// 标准卡 / 紧凑卡 / 组头 / 分页脚 / 收藏标已随账页 v3 移除 —— 条目改为 LedgerRow「行」，
// 组头改 LedgerGroupTitle，分页脚改 FeedPageFooter。渲染入口见上方 FeedPage。

// ── 骨架 / 空态 ───────────────────────────────────────────

/** 静态骨架（红线：无 shimmer 无渐变）：纯色条模拟「行」，不画卡框 */
@Composable
private fun SkeletonList() {
    val t = InkTokens.current
    Column(
        Modifier.fillMaxSize().padding(Space.l),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(
            modifier = Modifier.align(Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InkTinyLoader()
            Spacer(Modifier.width(8.dp))
            Text("正在抓取…", fontSize = 12.sp, color = t.inkFaint)
        }
        repeat(3) {
            Column(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth(0.72f).height(16.dp).background(t.rule))
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(12.dp).background(t.rule.copy(alpha = 0.7f)))
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth(0.56f).height(12.dp).background(t.rule.copy(alpha = 0.7f)))
            }
        }
    }
}

@Composable
private fun EmptyChannel(ui: FeedUiState, channel: String, vm: FeedViewModel) {
    val t = InkTokens.current
    // 空态分支表（规格 §9.2）：按真实状态选字块/文案/动作
    val total = ui.totalOf(channel)
    val unread = ui.unreadOf(channel)
    val branch = when {
        ui.query.isNotBlank() -> EmptyBranch("无", "没有符合条件的资讯", "", "清空筛选")
        // 收藏空态也用书签图标（与详情顶栏、列表三拍同一个符号）
        ui.starredOnly && ui.items.none { it.starred } ->
            EmptyBranch("", "还没有收藏", "", "看全部", AppIcons.BookmarkOutline)
        ui.onlyUnread && unread == 0 && total > 0 -> EmptyBranch("完", "都读完了", "「$channel」共 $total 条已读", "看全部")
        // 首次无缓存且上次刷新全失败：给可操作的重试（规格 §9.2），失败原因走统一口径
        total == 0 && ui.banner?.tone == FeedBanner.Tone.FAIL ->
            EmptyBranch(
                "空",
                "还没有内容",
                campusNetworkLine(netFailureOf(ui.banner?.failed?.firstOrNull()?.error)),
                "刷新",
            )
        total == 0 -> EmptyBranch("空", if (channel == "全部") "还没有内容" else "「$channel」暂时没有内容", "", null)
        else -> EmptyBranch("空", "没有符合条件的资讯", "", "清空筛选")
    }
    Box(Modifier.fillMaxSize().padding(Space.l), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.padding(top = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (branch.icon != null) {
                Icon(
                    branch.icon,
                    contentDescription = null,
                    tint = t.inkFaint,
                    modifier = Modifier.size(19.dp),
                )
            } else {
                Text(branch.glyph, fontSize = 13.sp, color = t.inkFaint)
            }
            Spacer(Modifier.height(Space.m))
            Text(branch.title, fontSize = 13.sp, color = t.inkSoft, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(Space.xs))
            if (branch.sub.isNotEmpty()) {
                Text(branch.sub, fontSize = 11.sp, color = t.inkFaint)
            }
            if (branch.action != null) {
                Spacer(Modifier.height(Space.m))
                TextAction(
                    branch.action,
                    primaryInk(),
                    onClickLabel = branch.action,
                ) {
                    when (branch.action) {
                        "清空筛选" -> vm.clearFilter()
                        "刷新" -> vm.refresh()
                        "看全部" -> {
                            if (ui.onlyUnread) vm.toggleOnlyUnread()
                            if (ui.starredOnly) vm.toggleStarredOnly()
                        }
                    }
                }
            }
        }
    }
}

private data class EmptyBranch(
    val glyph: String,
    val title: String,
    val sub: String,
    val action: String?,
    val icon: ImageVector? = null,
)

// ── 撤销条 ────────────────────────────────────────────────

@Composable
private fun UndoBar(label: String, onUndo: () -> Unit, modifier: Modifier = Modifier) {
    val t = InkTokens.current
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Space.l, vertical = Space.s)
            .height(Space.minTouch)
            .background(if (t.isDark) t.cardAlt else Soil.n900),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(Space.m))
        Text(
            label,
            fontSize = 12.sp,
            color = if (t.isDark) t.ink else t.paper,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            "撤销",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = if (t.isDark) t.primary else cn.dkarbon.enroute.ui.theme.Machine.n200,
            modifier = Modifier.clickable(onClick = onUndo).padding(Space.m),
        )
    }
}

// ── 浮层：长按卡片 / 页头菜单 / 失败明细 ──────────────────

/** 底部浮层通用骨架：scrim + 1.5dp 边 + 顶部色条 + 180ms 滑入（CourseQuick 范式） */
/** 菜单动作行：序号 + 动作名 + 一句副文案（≥48dp 触区） */
@Composable
private fun MenuRow(
    index: String,
    title: String,
    sub: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val t = InkTokens.current
    // 没有 sub 时把纵向留白加大一点，避免菜单显得局促 —— 不靠"补一句说明"来填空
    val vPad = if (sub == null) Space.l else Space.m
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = Space.l, vertical = vPad),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(index, fontSize = 9.sp, fontFamily = NumericFont, color = t.inkFaint)
            Spacer(Modifier.width(Space.m))
            Text(
                title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = if (enabled) t.ink else t.inkFaint,
            )
        }
        // sub 只留"事实"（如目标域名），不留操作说明
        if (sub != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                sub,
                fontSize = 9.5.sp,
                lineHeight = 13.sp,
                color = t.inkFaint,
                maxLines = 1,
                modifier = Modifier.padding(start = 27.dp),
            )
        }
    }
    Box(Modifier.fillMaxWidth().height(Stroke.hairline).background(t.rule))
}

@Composable
private fun ColumnScope.QuickActionsCard(
    item: FeedItem,
    onSetRead: (Boolean) -> Unit,
    onToggleStar: () -> Unit,
    onDismiss: () -> Unit,
) {
    val t = InkTokens.current
    val ctx = LocalContext.current
    val cb = LocalClipboardManager.current
    val unread = item.readAt == null
    var copied by remember { mutableStateOf(false) }

    Row(Modifier.padding(start = Space.l, end = Space.l, top = Space.m, bottom = Space.s)) {
            Box(
                Modifier
                    .size(32.dp)
                    .background(Color.Transparent)
                    .border(Stroke.hairline, t.outline),
                contentAlignment = Alignment.Center,
            ) { Text(item.category.take(2), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = t.inkSoft) }
            Spacer(Modifier.width(Space.m))
            Column(Modifier.weight(1f)) {
                Text(
                    item.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = t.ink,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "${item.sourceName} · ${shortDate(item.publishedAt)} · ${if (unread) "未读" else "已读"}",
                    fontSize = 9.5.sp,
                    color = t.inkFaint,
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(Stroke.hairline).background(t.rule))
        MenuRow(
            "01",
            if (unread) "标为已读" else "标为未读",
        ) { onSetRead(unread); onDismiss() }
        MenuRow(
            "02",
            if (item.starred) "取消收藏" else "收藏",
        ) { onToggleStar(); onDismiss() }
        MenuRow(
            "03",
            if (copied) "已复制" else "复制标题",
        ) {
            val text = buildString {
                append(item.title)
                append("｜").append(item.sourceName)
                if (item.category == "竞赛" && item.deadline.isNotBlank()) append("｜报名截止 ").append(item.deadline)
                append("｜").append(item.url.ifBlank { item.urlAlt })
            }
            cb.setText(AnnotatedString(text))
            copied = true
        }
        // 唯一带 sub 的一项：sub 是**目标域名**，属事实信息，不是操作说明
        MenuRow("04", "浏览器打开", hostOf(item.url.ifBlank { item.urlAlt })) {
            openWebUrl(ctx, item.url.ifBlank { item.urlAlt })
            onDismiss()
        }
}

@Composable
private fun HeaderMenu(
    ui: FeedUiState,
    category: String,
    onRefresh: () -> Unit,
    onChannelRead: () -> Unit,
    onAllRead: () -> Unit,
    onToggleDensity: () -> Unit,
    onFailDetail: () -> Unit,
    onToggleUnread: () -> Unit,
    onToggleStarred: () -> Unit,
    onOpenSource: (String) -> Unit,
) {
    val t = InkTokens.current
    val chUnread = ui.unreadOf(category)
    val failed = ui.banner?.failed.orEmpty()
    val starred = ui.items.count { it.starred }

    Column(Modifier.padding(start = Space.l, end = Space.l, top = Space.m, bottom = Space.s)) {
        Text("资讯操作", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = t.ink)
        Spacer(Modifier.height(2.dp))
        Text("$category · $chUnread 未读", fontSize = 9.5.sp, color = t.inkFaint, fontFamily = NumericFont)
    }

    // 筛子：收藏 / 未读（主人 2026-11-20：「操作也可以筛选收藏和未读」）
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.xs),
        horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        FilterCell("收藏", starred, ui.starredOnly, t.primary, onClick = onToggleStarred, modifier = Modifier.weight(1f))
        FilterCell("未读", ui.unread, ui.onlyUnread, t.primary, onClick = onToggleUnread, modifier = Modifier.weight(1f))
    }
    Spacer(Modifier.height(Space.xs))

    Box(Modifier.fillMaxWidth().height(Stroke.hairline).background(t.rule))
    // 动作组：刷新 / 已读 / 密度 / 失败详情（m31 A2：页眉只剩「放大镜 + ⋯」，能力全在这里）
    MenuRow("01", "刷新", "重新抓取全部频道，旧数据可见") { onRefresh() }
    MenuRow("02", "本频道全部已读", "将「$category」的 $chUnread 条未读标为已读", enabled = chUnread > 0) {
        onChannelRead()
    }
    MenuRow("03", "全部频道全部已读", "共 ${ui.unread} 条未读，收藏不受影响", enabled = ui.unread > 0) {
        onAllRead()
    }
    MenuRow(
        "04",
        "密度：${if (ui.compactOf(category)) "紧凑" else "标准"}",
        "只影响「$category」",
    ) { onToggleDensity() }
    if (failed.isNotEmpty()) {
        MenuRow("05", "刷新失败详情", "${failed.size} 个源失败") { onFailDetail() }
    }

    // ── 来源组：预设站点 + 最近一次抓取状态，末项是新增来源的出口 ──
    // 卡内只留一层滚动（外层 AnchoredCardOverlay 的 verticalScroll）—— 嵌套两层竖滚会互相抢手势
    Spacer(Modifier.height(Space.m))
    Box(Modifier.fillMaxWidth().height(Stroke.hairline).background(t.rule))
    Text(
        "来源",
        fontSize = 9.5.sp,
        color = t.inkFaint,
        modifier = Modifier.padding(start = Space.l, top = Space.m, bottom = Space.xs),
    )
    FeedSources.ALL.forEach { s ->
        MenuRow("", s.name, ui.sourceStatus(s.key)) {
            onOpenSource(s.listUrl)
        }
    }
    MenuRow("", "想加别的网站？") { onOpenSource(NEW_SOURCE_URL) }
}

/** 卡片顶部的筛选格：名字 + 数量，选中时左缘 3dp 强调条（不写「已选中」） */
@Composable
private fun FilterCell(
    label: String,
    count: Int,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    val shape = RoundedCornerShape(3.dp)
    Row(
        modifier
            .height(Space.minTouch)
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.10f) else Color.Transparent)
            .border(Stroke.hairline, if (selected) accent.copy(alpha = 0.55f) else t.outline.copy(alpha = 0.5f), shape)
            .clickable(onClickLabel = label, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(18.dp)
                .background(if (selected) accent else Color.Transparent),
        )
        Spacer(Modifier.width(Space.m))
        Text(label, fontSize = 13.sp, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal, color = t.ink)
        Spacer(Modifier.weight(1f))
        Text("$count", fontSize = 11.sp, fontFamily = NumericFont, color = if (selected) accent else t.inkFaint)
        Spacer(Modifier.width(Space.m))
    }
}

@Composable
private fun ColumnScope.FailDetailCard(failed: List<SourceResult>) {
    val t = InkTokens.current
    Column(Modifier.padding(start = Space.l, end = Space.l, top = Space.m, bottom = Space.s)) {
        Text("刷新失败详情", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = t.ink)
        Spacer(Modifier.height(2.dp))
        Text("${failed.size} 个源失败 · 其余源正常", fontSize = 9.5.sp, color = t.inkFaint)
    }
    Box(Modifier.fillMaxWidth().height(Stroke.hairline).background(t.rule))
    Column {
        if (failed.isEmpty()) {
            Text(
                "这一次没有源失败。",
                fontSize = 11.5.sp,
                color = t.inkFaint,
                modifier = Modifier.padding(horizontal = Space.l, vertical = Space.m),
            )
        }
        failed.forEach { f ->
                val name = cn.dkarbon.enroute.data.feed.FeedSources.byKey(f.sourceKey)?.name ?: f.sourceKey
                Column(Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s)) {
                    Text(name, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = t.ink)
                    Text(
                        campusNetworkLine(netFailureOf(f.error)),
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = t.brick,
                    )
                }
                Box(Modifier.fillMaxWidth().height(Stroke.hairline).background(t.rule))
        }
    }
}

// ── 详情 ──────────────────────────────────────────────────

/**
 * 详情页：身份行 → 大标题 → 截止信息（竞赛）→ 通栏线 → 正文 → 附件 → 链接 → 原文。
 * 缓存命中首帧即内容；未命中出静态骨架；失败出 [重试][浏览器打开]。
 * 顶栏「藏」开关接上收藏。
 */
@Composable
private fun FeedDetailView(
    detail: FeedDetailState,
    vm: FeedViewModel,
    onBack: () -> Unit,
    onStarred: (String) -> Unit,
    onOpenLocal: (File, String, String) -> Unit,
) {
    val t = InkTokens.current
    val ctx = LocalContext.current
    val ruleLv = InkLevel.current.rule
    val item = detail.item ?: return
    val today = remember { java.time.LocalDate.now() }
    val dl = remember(item.deadline, item.category, today) {
        if (item.category == "竞赛") FeedRows.deadlineLabel(item, today) else null
    }

    val openUrl: (String) -> Unit = { u -> openWebUrl(ctx, u) }
    val cb = LocalClipboardManager.current
    val pageUrl = item.url.ifBlank { item.urlAlt }

    DetailScaffold(
        backLabel = "资讯",
        // 底纹定案（主人 2026-12-04）：CROSS 十在 390dp 屏上同时露 13 列、重复感明显；
        // EDGE 压边零笔触，四边向内压暗 + 上沿一线亮边，把纸压进凹槽，密排正文下最稳。
        tex = PaperTex.EDGE,
        onBack = onBack,
        actions = {
            // 收藏开关：书签图标（实心=已收藏）+ 三拍反馈，不再用「藏」字
            BookmarkToggle(
                starred = item.starred,
                onToggle = { onStarred(item.key) },
                size = 17.dp,
                touch = 40.dp,
            )
            Spacer(Modifier.width(Space.xs))
            TextButton(onClick = { openUrl(item.url.ifBlank { item.urlAlt }) }) {
                // 主色文字 ≥14sp/700（规格 §2 对比裁定）
                Text("浏览器打开", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = t.primary)
            }
        },
    ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 账页 v3 去框：分类名排成来源上方的小字，不再用色块徽章
                Column {
                    // 分类名：点它关详情回列表并切到该频道。右向小三角就是「可点」的形态，不写说明文字。
                    Row(
                        Modifier
                            .heightIn(min = 20.dp)
                            .clickable { vm.setFilter(item.category); vm.closeDetail() },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(item.category, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = t.inkSoft)
                        Spacer(Modifier.width(4.dp))
                        Box(
                            Modifier
                                .size(width = 4.dp, height = 6.dp)
                                .drawBehind {
                                    val tri = androidx.compose.ui.graphics.Path()
                                    tri.moveTo(0f, 0f)
                                    tri.lineTo(size.width, size.height / 2f)
                                    tri.lineTo(0f, size.height)
                                    tri.close()
                                    drawPath(tri, t.inkSoft)
                                },
                        )
                    }
                    Spacer(Modifier.height(1.dp))
                    // 来源名：点它关详情回列表并按来源筛选（虚线下划线 = 可点）
                    Text(
                        item.sourceName,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = t.ink,
                        modifier = Modifier
                            .dashUnderline(t.rule)
                            .clickable { vm.setSource(item.sourceName); vm.closeDetail() },
                    )
                }
                Spacer(Modifier.weight(1f))
                // 日期：点它复制 yyyy-MM-dd；拿不到日期时不可点（不编）
                Text(
                    item.publishedAt.ifBlank { "日期未标注" },
                    fontSize = 9.5.sp,
                    color = t.inkFaint,
                    fontFamily = NumericFont,
                    modifier = if (item.publishedAt.isBlank()) Modifier else Modifier
                        .dashUnderline(t.rule)
                        .clickable { cb.setText(AnnotatedString(item.publishedAt)) },
                )
            }

            Spacer(Modifier.height(Space.m))
            // 长按复制「标题｜来源｜链接」。用 pointerInput 只接长按 —— 不挂 clickable，
            // 否则标题会多出一个点了没反应的点击热区（可点性要靠形态表达，不能骗人）。
            Text(
                item.title,
                fontSize = 20.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.ExtraBold,
                color = t.ink,
                modifier = Modifier.pointerInput(item.key) {
                    detectTapGestures(
                        onLongPress = {
                            cb.setText(
                                AnnotatedString(
                                    buildString {
                                        append(item.title)
                                        append("｜").append(item.sourceName)
                                        if (item.category == "竞赛" && item.deadline.isNotBlank()) {
                                            append("｜报名截止 ").append(item.deadline)
                                        }
                                        append("｜").append(pageUrl)
                                    },
                                ),
                            )
                        },
                    )
                },
            )

            // 竞赛结构化信息：报名窗口 / 比赛窗口 / 主办方 / 平台状态（有就显示，没有不编）
            if (item.category == "竞赛") {
                val facts = buildList {
                    if (item.regStart.isNotBlank()) add("报名开始：${item.regStart}")
                    if (item.deadline.isNotBlank()) {
                        val d = FeedRows.daysLeft(item.deadline, today)
                        add(
                            if (d != null && d < 0) "报名已于 ${item.deadline} 截止"
                            else "报名截止：${item.deadline}" + (d?.let { "（剩 $it 天）" } ?: ""),
                        )
                    }
                    if (item.regStart.isNotBlank() && item.contestStart.isNotBlank()) {
                        add("比赛时间：${item.contestStart} 至 ${item.contestEnd.ifBlank { "未标注" }}")
                    }
                    if (item.organizer.isNotBlank()) add("主办方：${item.organizer}")
                    if (item.platformState.isNotBlank()) add("平台状态：${item.platformState}")
                }
                if (facts.isNotEmpty()) {
                    Spacer(Modifier.height(Space.s))
                    // 账页 v3 去框：竞赛结构化事实改成纯文字列，不再衬色块底
                    Column(
                        Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(Space.xs),
                    ) {
                        facts.forEach { f ->
                            // 截止行才吃色阶；「报名开始」等普通事实行用二级文字
                            val isDeadlineLine = f.startsWith("报名截止") || f.startsWith("报名已于")
                            Text(
                                f,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                fontWeight = if (isDeadlineLine && dl?.tone == DeadlineTone.HOT) FontWeight.Bold else FontWeight.Normal,
                                fontFamily = NumericFont,
                                color = if (isDeadlineLine) {
                                    when (dl?.tone) {
                                        DeadlineTone.HOT -> t.brick
                                        DeadlineTone.WARM -> t.amber
                                        else -> t.inkSoft
                                    }
                                } else t.inkSoft,
                            )
                        }
                    }
                    // 有报名截止日就能进系统日历（主人 2026-12-04 定）。只填结构化字段，
                    // 标题/链接照抄，不代用户选提醒时间 —— ACTION_INSERT 打开的是系统日历的新建页。
                    if (item.deadline.isNotBlank()) {
                        Spacer(Modifier.height(Space.s))
                        Box(
                            Modifier
                                .height(Space.minTouch)
                                .clickable {
                                    runCatching {
                                        val begin = java.time.LocalDate.parse(item.deadline)
                                            .atTime(9, 0)
                                            .atZone(java.time.ZoneId.systemDefault())
                                            .toInstant()
                                            .toEpochMilli()
                                        ctx.startActivity(
                                            Intent(Intent.ACTION_INSERT).apply {
                                                data = CalendarContract.Events.CONTENT_URI
                                                putExtra(CalendarContract.Events.TITLE, item.title)
                                                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                                                putExtra(
                                                    CalendarContract.EXTRA_EVENT_END_TIME,
                                                    begin + 60 * 60 * 1000L,
                                                )
                                                putExtra(CalendarContract.Events.DESCRIPTION, pageUrl)
                                                putExtra(CalendarContract.Events.EVENT_LOCATION, item.organizer)
                                            },
                                        )
                                    }
                                }
                                .padding(end = Space.l),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Text("加入日历", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = t.primary)
                        }
                    }
                }
            }

            Spacer(Modifier.height(Space.m))
            Box(Modifier.fillMaxWidth().height(Stroke.emphasis).background(t.ink))
            Spacer(Modifier.height(Space.l))

            val payload = detail.payload
            // 小文件自动预取：只挑前 2 个「能预览 + 闸门放行」的附件。
            // 真正的下载在 AttachmentRow 里按网络是否计费决定（Wi-Fi 才自动）。
            val autoUrls = remember(payload.attachments) {
                payload.attachments
                    .filter { isPreviewableName(it.text) && attachBrowserReason(it.url) == null }
                    .take(2)
                    .map { it.url }
                    .toSet()
            }
            if (detail.loading) {
                // 静态骨架：3 根条 + 真实状态文案（无 shimmer）
                Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
                    Box(Modifier.fillMaxWidth().height(12.dp).background(t.rule))
                    Box(Modifier.fillMaxWidth().height(12.dp).background(t.rule))
                    Box(Modifier.fillMaxWidth(0.64f).height(12.dp).background(t.rule))
                }
                Spacer(Modifier.height(Space.m))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    InkTinyLoader()
                    Spacer(Modifier.width(8.dp))
                    Text("正在读取正文…", fontSize = 12.sp, color = t.inkFaint)
                }
            } else {
                // ── 正文：有 blocks 走原位渲染（链接在句子里、附件行在段落间），没有就退回纯文本段落 ──
                val blocks = payload.blocks
                if (blocks.isNotEmpty()) {
                    // 长按可选中复制（Compose 原生选择手柄）；点链接仍然跳转
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            blocks.forEach { b ->
                                when (b.kind) {
                                    BodyBlock.Kind.PARA -> BodyParagraph(b, onOpen = openUrl)
                                    BodyBlock.Kind.ATTACH -> b.link?.let { a ->
                                        val label = a.text.ifBlank { b.text }
                                        AttachmentRow(
                                            name = label,
                                            url = a.url,
                                            host = hostOf(a.url),
                                            browserReason = attachBrowserReason(a.url),
                                            autoDownload = a.url in autoUrls,
                                            onBrowser = { openUrl(a.url) },
                                            onPreview = { f -> onOpenLocal(f, label, a.url) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else if (payload.text.isNotBlank()) {
                    val paras = remember(payload.text) {
                        payload.text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
                    }
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            paras.forEach { p ->
                                // 阅读参数：正文 16sp、行高 28sp（1.75，中文长读舒适带）；
                                // 站方没写 <a> 的裸 URL 也自动识别成可点
                                Text(
                                    remember(p, t.primary) {
                                        bodyAnnotated(p, emptyList(), t.primary, openUrl)
                                    },
                                    fontSize = 16.sp,
                                    lineHeight = 28.sp,
                                    color = t.ink,
                                )
                            }
                        }
                    }
                } else {
                    // 真的什么都没有才报失败。
                    // 正文纯图 / 正文是 PDF / 只挂附件的公告：文字是空的，但内容就在下面，
                    // 以前这里会先报一句「内容解析不了」再摆附件卡 —— 等于自己说自己坏了（2026-12-11）。
                    if (!payload.hasUsableContent) {
                        // 取不到分两种：站点不在允许抓取的名单里，与真的解析不出来。
                        // 前者是设计如此，说成「站点改版了」会让人以为 App 坏了。
                        val blocked = remember(item.url) { FeedGuard.check(item.url) != null }
                        CampusNetworkHint(failure = if (blocked) NetFailure.Blocked else NetFailure.Parse)
                    }
                }

                if (!payload.hasUsableContent) {
                    Spacer(Modifier.height(Space.m))
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                        Box(
                            Modifier.height(48.dp)
                                .clickable(onClick = vm::retryDetail).padding(horizontal = Space.m),
                            contentAlignment = Alignment.Center,
                        ) { Text("重试", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = t.primary) }
                        Box(
                            Modifier.height(48.dp)
                                .clickable { openUrl(item.url.ifBlank { item.urlAlt }) }.padding(horizontal = Space.m),
                            contentAlignment = Alignment.Center,
                        ) { Text("浏览器打开", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = t.primary) }
                    }
                }

                // ── 正文插图：实测正文图都在 /__local/ 等正文域，模板图已在解析层滤掉 ──
                if (payload.images.isNotEmpty()) {
                    Spacer(Modifier.height(Space.l))
                    FeedImageList(urls = payload.images.map { it.url })
                    // 解析器按上限截过（8 张）才说「前 N 张」——不猜网站总共有多少图
                    if (payload.images.size >= FeedParser.MAX_BODY_IMAGES) {
                        TruncationTail("前 ${payload.images.size} 张")
                    }
                }

                // ── 正文本身是 PDF（学生处 xsc 实测：正文只有「请安装 PDF 阅读器」）──
                if (payload.pdfUrl.isNotBlank()) {
                    Spacer(Modifier.height(Space.l))
                    FeedPdfCard(
                        url = payload.pdfUrl,
                        onBrowser = { openUrl(payload.pdfUrl) },
                        onPreview = { f -> onOpenLocal(f, "正文 PDF", payload.pdfUrl) },
                    )
                }

                // ── 附件汇总：正文里已经原位画过的不再重复；只补解析器没提升成独立行的 ──
                val inFlow = remember(payload) {
                    blocks.filter { it.kind == BodyBlock.Kind.ATTACH }.mapNotNull { it.link?.url }.toSet()
                }
                val tailAtt = payload.attachments.filter { it.url !in inFlow }
                if (tailAtt.isNotEmpty()) {
                    Spacer(Modifier.height(Space.xxl))
                    SectionLabel("附件 ${tailAtt.size}")
                    tailAtt.forEach { a ->
                        val label = a.text.ifBlank { "附件" }
                        AttachmentRow(
                            name = label,
                            url = a.url,
                            host = hostOf(a.url),
                            browserReason = attachBrowserReason(a.url),
                            autoDownload = a.url in autoUrls,
                            onBrowser = { openUrl(a.url) },
                            onPreview = { f -> onOpenLocal(f, label, a.url) },
                        )
                    }
                    if (payload.attachments.size >= FeedParser.MAX_BODY_ATTACHMENTS) {
                        TruncationTail("前 ${payload.attachments.size} 条")
                    }
                }

                // ── 文中链接汇总：原位已画过的不重复 ──
                val inFlowLinks = remember(payload) {
                    blocks.flatMap { it.spans }.map { it.url }.toSet()
                }
                val tailLinks = payload.links.filter { it.url !in inFlowLinks }
                if (tailLinks.isNotEmpty()) {
                    Spacer(Modifier.height(Space.xl))
                    SectionLabel("文中链接 ${tailLinks.size}")
                    Spacer(Modifier.height(Space.s))
                    // 截断时尾部渐隐（形态暗示「后面还有」），再补一行计数。
                    // 附件行不做渐隐：文件名就是信息本体，遮住半行等于丢内容。
                    FadeBottom(enabled = payload.links.size >= FeedParser.MAX_BODY_LINKS) {
                        Column {
                            tailLinks.forEach { l ->
                                Row(
                                    Modifier.fillMaxWidth().clickable { openUrl(l.url) }.padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Box(Modifier.padding(top = 6.dp).size(4.dp).background(t.inkFaint))
                                    Spacer(Modifier.width(Space.s))
                                    Text(
                                        l.text,
                                        fontSize = 12.sp,
                                        lineHeight = 18.sp,
                                        color = t.slate,
                                        maxLines = 2,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                    if (payload.links.size >= FeedParser.MAX_BODY_LINKS) {
                        TruncationTail("前 ${payload.links.size} 条")
                    }
                }

                Spacer(Modifier.height(Space.xxl))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            drawLine(t.rule.copy(alpha = InkLevel.scaledAlpha(ruleLv, 0.80f)), Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = Stroke.hairline.toPx())
                        }
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 域名：点它复制原文链接（虚线下划线 = 可点）；右侧「查看原文」才是打开
                    Text(
                        hostOf(pageUrl),
                        fontSize = 10.5.sp,
                        color = t.inkFaint,
                        fontFamily = NumericFont,
                        maxLines = 1,
                        modifier = Modifier
                            .weight(1f)
                            .dashUnderline(t.rule)
                            .clickable { cb.setText(AnnotatedString(pageUrl)) },
                    )
                    Box(
                        Modifier
                            .height(Space.minTouch)
                            .clickable { openUrl(pageUrl) }
                            .padding(start = Space.m),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("查看原文 →", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = t.primary)
                    }
                }
            }
        Spacer(Modifier.height(Space.s))
    }
}

/** 段落：16sp / 1.75 行高；文中链接松针色 + 细下划线，点哪跳哪 */
@Composable
private fun BodyParagraph(block: BodyBlock, onOpen: (String) -> Unit) {
    val t = InkTokens.current
    val annotated = remember(block, t.primary) {
        bodyAnnotated(block.text, block.spans, t.primary, onOpen)
    }
    Text(
        annotated,
        fontSize = 16.sp,
        lineHeight = 28.sp,
        color = t.ink,
    )
}

/**
 * 拼正文的 AnnotatedString：先放解析器给的 span，再自动识别裸 URL。
 *
 * 裸 URL 的识别规则在 [BodyLinkify]（纯函数，有单测）：只认 http/https，末尾标点不算地址。
 * 与已有 span 重叠的裸 URL 不重复挂链接；长按选择由外层 [SelectionContainer] 提供。
 */
private fun bodyAnnotated(
    text: String,
    spans: List<BodySpan>,
    linkColor: Color,
    onOpen: (String) -> Unit,
): AnnotatedString = buildAnnotatedString {
    append(text)

    fun link(start: Int, end: Int, url: String) {
        if (start < 0 || end > text.length || start >= end) return
        addStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline), start, end)
        addLink(
            LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = linkColor)), { onOpen(url) }),
            start,
            end,
        )
    }

    spans.forEach { s ->
        link(s.start.coerceIn(0, text.length), s.end.coerceIn(0, text.length), s.url)
    }

    for (r in BodyLinkify.bareUrls(text)) {
        val start = r.first
        val end = r.last + 1
        if (spans.any { start < it.end && end > it.start }) continue
        link(start, end, text.substring(start, end))
    }
}

/**
 * 附件行：无底无边，只用上下横线隔开；文件名松针色——那就是可点的标识。
 *
 * 第一次点展开第二层（类型 / 域名 / 「浏览器打开」），再点收起。
 * 「大小」**拿不到就不显示**：校内附件 100% 走 `/system/_content/download.jsp?…`，
 * 那是验证码附件（返回的是 3805 字节的 HTML 验证码页），
 * 不是文件本身 —— 拿 HEAD 去问 Content-Length 只会拿到验证码页的长度，编出来就是假数据。
 * 「类型」从文件名后缀推（文件名是站方给的，不是我们猜的）；后缀认不出也不显示。
 */
@Composable
private fun AttachmentRow(
    name: String,
    url: String,
    host: String,
    /** 非空 = 只能交给浏览器，值是副行里的原因；null = 可下载到本地 */
    browserReason: String?,
    /** 是否允许小文件自动预取（调用方只给前几个可预览的附件） */
    autoDownload: Boolean,
    onBrowser: () -> Unit,
    onPreview: (File) -> Unit,
) {
    val t = InkTokens.current
    val ruleLv = InkLevel.current.rule
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dl = rememberFileDownload(url)
    var expanded by remember(name, url) { mutableStateOf(false) }
    val previewable = isPreviewableName(name)
    // 小文件自动预取：只在**非计费网络**下试一把，2 MB 封顶；
    // 失败不报错，用户点一下仍可手动下（20 MB 上限）。
    LaunchedEffect(autoDownload, url, browserReason) {
        if (autoDownload && browserReason == null && previewable && dl.file == null && !isMetered(ctx)) {
            dl.autoDownload()
        }
    }
    // 第二行只在真拿到主机名时出现。附件名本身不是 URL，拿它 Uri.parse 得到空 host，
    // 早先退回原串，于是把文件名重复印了一遍（2026-12-03 真机：「PDF 文件！」/「PDF 文件」）。
    val kind = attachKindOf(name)
    // 文件类型进副行：名字再长也会被截，唯独后缀先掉 ——「名单.xls」被截成「…名单」
    // 就分不出是表格还是照片（2026-12-05 真机）。类型独立于名字存在，截不到它。
    val sub = when {
        dl.downloading -> "正在下载…"
        dl.failed -> "下载失败 · 可用浏览器打开"
        dl.file != null -> if (kind.isNotBlank()) "已下载 · $kind" else "已下载"
        browserReason != null -> browserReason
        kind.isNotBlank() && host.isNotBlank() -> "$kind · $host"
        else -> host
    }
    Column(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                val w = Stroke.hairline.toPx()
                val ln = t.rule.copy(alpha = InkLevel.scaledAlpha(ruleLv, 0.80f))
                drawLine(ln, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = w)
                drawLine(ln, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = w)
            }
            .clickable { expanded = !expanded }
            .padding(vertical = Space.s),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            // 类型图标：族系底框是折角文档，内部符号各不相同，颜色只当第二线索。
            // 20dp —— 缩放实测 14dp 是分水岭，再小只剩颜色能分（见 AppIcons 附件段注释）。
            Icon(
                attachIconOf(name),
                contentDescription = null,
                tint = attachInk(kind, t),
                modifier = Modifier.size(20.dp).padding(top = 1.dp),
            )
            Spacer(Modifier.width(Space.s))
            Column(Modifier.weight(1f)) {
                // 文件名给两行：单行时「第一届辽宁省大学生数智财经大数据分析与…名单」会被连后缀一起截掉，
                // 前半截一样、后半截才是能分辨的那部分（2026-12-05 真机）。
                Text(
                    name,
                    fontSize = 14.5.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (sub.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        sub,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = t.inkFaint,
                        fontFamily = NumericFont,
                    )
                }
            }
            // 行尾符号：能下的画 ↓，下好了画 ›，只能浏览器的画 ↗。
            // 原先一律 ↓，与「点开是浏览器」对不上（2026-12-13）。
            Text(
                when {
                    browserReason != null -> "↗"
                    dl.file != null -> "›"
                    else -> "↓"
                },
                fontSize = 13.sp,
                color = t.primary,
                modifier = Modifier.padding(start = Space.xs, top = 2.dp),
            )
        }
        // 第二层：动作出口。类型与域名已经印在副行上，不再重复；
        // 只有被浏览器挡住时副行让位给原因，才在这里把类型和域名补回来。
        if (expanded) {
            Spacer(Modifier.height(Space.xs))
            Column(verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
                if (browserReason != null) {
                    if (kind.isNotBlank()) {
                        Text("类型  $kind", fontSize = 11.sp, lineHeight = 15.sp, color = t.inkSoft, fontFamily = NumericFont)
                    }
                    if (host.isNotBlank()) {
                        Text("域名  $host", fontSize = 11.sp, lineHeight = 15.sp, color = t.inkFaint, fontFamily = NumericFont)
                    }
                }
                // 动作放在第二层：行本身只负责展开 / 收起，不让「点两下才开」变成猜谜
                Box(
                    Modifier
                        .height(Space.minTouch)
                        .clickable(enabled = !dl.downloading) {
                            if (browserReason != null) {
                                onBrowser()
                            } else {
                                val local = dl.file
                                if (local != null) {
                                    onPreview(local)
                                } else {
                                    // 下完直接打开：用户点的是「这个附件」，不是「下载」
                                    scope.launch {
                                        dl.download()?.let { onPreview(it) }
                                    }
                                }
                            }
                        },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        when {
                            browserReason != null -> "浏览器打开"
                            dl.downloading -> "正在下载…"
                            dl.file != null -> if (previewable) "预览" else "打开"
                            dl.failed -> "重试下载"
                            else -> if (previewable) "下载并预览" else "下载并打开"
                        },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = t.primary,
                    )
                }
            }
        }
    }
}

/**
 * 附件只能交给浏览器打开的原因；null = 可以下载到本地。
 *
 * 两种原因分开写，因为对用户来说是两件事：
 *  · `download.jsp` 实测返回图形验证码页（不是文件），只能人去浏览器里过；
 *  · 其它被 `FeedGuard` 拦下的地址（站外主机 / 非 http 协议）本就不该由 App 去取。
 */
private fun attachBrowserReason(url: String): String? = when {
    needsBrowser(url) -> "需在浏览器过验证码后下载"
    FeedGuard.check(url) != null -> "需在浏览器打开"
    else -> null
}

/** 这些后缀能软件内预览（PDF / 图片 / 文本）；其余交系统查看器 */
private fun isPreviewableName(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in
        setOf("pdf", "jpg", "jpeg", "png", "gif", "webp", "txt", "csv")

/** 当前是不是计费网络（移动数据）。探测不了就当计费，宁可不自动下。 */
private fun isMetered(ctx: android.content.Context): Boolean = runCatching {
    ctx.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true
}.getOrDefault(true)

/**
 * 附件类型：只从**文件名后缀**推，站方给什么就认什么；认不出返回空串（界面那一项就不出）。
 *
 * 校内 VSB 附件名实测都带后缀（`xxx.pdf` / `xxx.docx` / `xxx.xlsx` / `xxx.zip`），
 * 但 `download.jsp` 形式的附件有时只给「附件1」「2026年名单」这种名字 —— 那就不显示类型。
 */
private fun attachKindOf(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    if (ext.isBlank() || ext.length > 6) return ""
    return when (ext) {
        "pdf" -> "PDF 文档"
        "doc", "docx" -> "Word 文档"
        "xls", "xlsx" -> "Excel 表格"
        "ppt", "pptx" -> "PowerPoint 演示"
        "zip", "rar", "7z" -> "压缩包"
        "jpg", "jpeg", "png", "gif", "bmp", "webp" -> "图片"
        "txt" -> "纯文本"
        "csv" -> "CSV 表格"
        else -> ""
    }
}

/** 附件类型 → 图标。族系底框是同一个折角文档，差别全在内部符号（见 AppIcons 附件段注释）。 */
private fun attachIconOf(name: String): ImageVector = when (attachKindOf(name)) {
    "PDF 文档" -> AppIcons.AttachPdf
    "Word 文档" -> AppIcons.AttachDoc
    "Excel 表格", "CSV 表格" -> AppIcons.AttachSheet
    "PowerPoint 演示" -> AppIcons.AttachSlides
    "图片" -> AppIcons.AttachImage
    "压缩包" -> AppIcons.AttachArchive
    "纯文本" -> AppIcons.AttachText
    else -> AppIcons.AttachUnknown
}

/**
 * 附件类型 → 颜色。全部取自仓库已有 token，不新调色；认不出的后缀用 [InkTokenSet.rule]（不上色）。
 *
 * 色相落点与现成设计一致（SharePoint type-badge：PDF 红 / Word 蓝 / Excel 绿 / PPT 橙），
 * 只是换成自己的低饱和墨洗色板，保证和课表、账页放在一起不跳。
 * 颜色是第二线索：每一类的内部符号都不同，缩到 14dp 以下才靠颜色分。
 */
private fun attachInk(kind: String, t: InkTokenSet): Color = when (kind) {
    "PDF 文档" -> if (t.isDark) Ledger.BrickDark else Ledger.Brick
    "Word 文档" -> if (t.isDark) Ledger.IndigoDark else Ledger.Indigo
    "Excel 表格", "CSV 表格" -> if (t.isDark) Ledger.PineDark else Ledger.Pine
    "PowerPoint 演示" -> if (t.isDark) Ledger.ClayDark else Ledger.Clay
    "图片" -> t.olive
    "压缩包" -> t.slate
    "纯文本" -> t.amber
    else -> t.rule
}

/** 虚线下划线：可点的形态标记（不写「点击可复制」这类说明书文字）。 */
private fun Modifier.dashUnderline(color: Color): Modifier = composed {
    // PathEffect 只跟密度有关；原来每帧 drawBehind 都新建一个
    //（2026-12-06 性能审计第 6 条）。
    val density = LocalDensity.current
    val effect = remember(density) {
        with(density) { PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()), 0f) }
    }
    this.drawBehind {
        val y = size.height
        drawLine(
            color = color,
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = 1.dp.toPx(),
            pathEffect = effect,
        )
    }
}

/**
 * 挂图形验证码的附件地址 → 只能交浏览器。
 *
 * 只认 VSB 的 `download.jsp`：2026-12-05 实测 `jwc.syau.edu.cn/system/_content/download.jsp`
 * 返回 3789 字节的 text/html 验证码页。竞赛平台的 `articledownload` 同批实测是直下真文件
 * （image/jpeg 298673 字节、application/vnd.ms-excel 52736 字节），不再判死。
 */
private fun needsBrowser(url: String): Boolean = url.contains("download.jsp", true)

@Composable
private fun SectionLabel(text: String) {
    val t = InkTokens.current
    val ruleLv = InkLevel.current.rule
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, color = t.inkSoft)
        Spacer(Modifier.width(Space.s))
        Box(Modifier.weight(1f).height(Stroke.hairline).background(t.rule.copy(alpha = InkLevel.scaledAlpha(ruleLv, 0.35f))))
    }
}

/**
 * 数量上限截断的尾巴（主人 2026-12-13 定：尾部渐隐 + 一行计数）。
 *
 * 只在解析器真的截到上限时才出现；文案只说事实（「前 20 条」），不写「点击查看更多」，
 * 也不猜网站总共有多少。短横线与分节标题同一套语言。
 */
@Composable
private fun TruncationTail(label: String) {
    val t = InkTokens.current
    val ruleLv = InkLevel.current.rule
    Row(
        Modifier.fillMaxWidth().padding(top = Space.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        Box(
            Modifier
                .width(18.dp)
                .height(Stroke.hairline)
                .background(t.rule.copy(alpha = InkLevel.scaledAlpha(ruleLv, 0.55f))),
        )
        Text(label, fontSize = 10.5.sp, color = t.inkFaint, fontFamily = NumericFont)
    }
}

/**
 * 尾部渐隐：用纸色把最后一段吞掉，形态上就是「后面还有」。
 *
 * 只给**文字列表**用（文中链接）。附件行不做渐隐 —— 文件名就是信息本体，
 * 遮住半行等于丢内容；图片同理，长截图底部常是表格数据。
 */
@Composable
private fun FadeBottom(enabled: Boolean, content: @Composable () -> Unit) {
    val t = InkTokens.current
    Box {
        content()
        if (enabled) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(26.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, t.paper))),
            )
        }
    }
}

// ── 小工具 ────────────────────────────────────────────────

/**
 * 正文插图：按宽度铺满、高度按原图比例算，多张竖排。
 *
 * 三条来自 2026-11-21 实测的处理：
 *  · **不裁切**（ContentScale.FillWidth 而不是 Crop）—— 通知里的图常是表格截图/名单，
 *    裁掉两边就等于丢信息；
 *  · **长截图不设高度上限**（服务外包大赛那条 873×3780，等比到屏宽约 1500dp 高），
 *    外层是 DetailScaffold 的滚动容器，让它自然撑开；
 *  · tzb 那种写死 style="width:600px;height:338px" 的内联尺寸已在解析层丢弃，
 *    这里只认原图宽高比。
 */
@Composable
private fun FeedImageList(urls: List<String>) {
    val ctx = LocalContext.current
    val t = InkTokens.current
    var files by remember(urls) { mutableStateOf<List<File>>(emptyList()) }

    LaunchedEffect(urls) {
        val done = withContext(Dispatchers.IO) {
            runCatching { FeedImages.ensure(ctx, urls) }.getOrElse { emptyList() }
        }
        files = done
    }

    if (files.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
            files.forEach { f -> FeedImage(f) }
        }
    } else if (urls.isNotEmpty()) {
        // 图没下满时不解释太多：文字已经在上面，图是补充
        Text("正文有 " + urls.size + " 张图，暂未取下", fontSize = 11.sp, color = t.inkFaint)
    }
}

@Composable
private fun FeedImage(file: File) {
    var bitmap by remember(file.path) { mutableStateOf<ImageBitmap?>(null) }
    // 目标宽度取屏宽量级：2976 宽的原图按 1080 采样是 1/4 边长、1/16 内存，
    // 长截图（873×3780）也照同样口径缩，不再把整张原图读进内存（2026-12-11）。
    val density = LocalDensity.current
    val targetPx = with(density) { 360.dp.toPx() }.toInt()
    LaunchedEffect(file.path, targetPx) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                val sample = FeedImages.sampleSizeFor(bounds.outWidth, bounds.outHeight, targetPx)
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(file.path, opts)?.asImageBitmap()
            }.getOrNull()
        }
    }
    val img = bitmap ?: return
    Image(
        bitmap = img,
        contentDescription = null,
        // FillWidth：长截图等比铺满，不裁、不留白边
        contentScale = ContentScale.FillWidth,
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * 正文就是一份 PDF 时（学生处 xsc 实测：正文 0 字，只有「请安装 PDF 阅读器」）。
 *
 * 不内嵌渲染：Android WebView 不带 PDF 插件，iframe src=.pdf 会白屏；
 * 引 PdfRenderer 又要自己拼每页位图，收益不抵成本。
 * 这里如实说「这是 PDF」，给一键交给系统查看器 —— 直链实测无需 Referer/Cookie。
 */
@Composable
private fun FeedPdfCard(
    url: String,
    onBrowser: () -> Unit,
    onPreview: (File) -> Unit,
) {
    val t = InkTokens.current
    val scope = rememberCoroutineScope()
    val dl = rememberFileDownload(url)
    val reason = remember(url) { attachBrowserReason(url) }
    Column(
        Modifier
            .fillMaxWidth()
            .background(t.cardAlt)
            .border(Stroke.hairline, t.outline)
            .clickable(enabled = !dl.downloading) {
                if (reason != null) {
                    onBrowser()
                } else {
                    val local = dl.file
                    if (local != null) {
                        onPreview(local)
                    } else {
                        scope.launch { dl.download()?.let { onPreview(it) } }
                    }
                }
            }
            .padding(Space.m),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("这份公告是 PDF", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = t.ink)
        Text(
            "正文没有文字版，内容在文件里。",
            fontSize = 11.sp,
            lineHeight = 17.sp,
            color = t.inkSoft,
        )
        Text(hostOf(url), fontSize = 9.5.sp, color = t.inkFaint, fontFamily = NumericFont)
        Text(
            when {
                dl.downloading -> "正在下载…"
                dl.failed -> "下载失败 · 重试"
                reason != null -> "浏览器打开"
                dl.file != null -> "打开"
                else -> "下载后预览"
            },
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = t.primary,
        )
    }
}

private fun sanitizeSummary(s: String): String =
    s.replace("id=\"vsb_content\">", "").trim()

private fun shortDate(d: String): String =
    if (d.length >= 10) d.substring(5) else d.ifBlank { "—" }

private fun hostOf(url: String): String =
    runCatching { Uri.parse(url).host ?: url }.getOrDefault(url)

// ── 失败口径 / 来源状态 / 收藏三拍 ─────────────────────────

/**
 * 仓库层只给一句 error 字符串（`HTTP 502` / `解析出 0 条（页面结构可能变了）` / 异常 message）。
 * 出口统一成三档：HTTP 4xx-5xx → [NetFailure.ServerError]；解析不出来 → [NetFailure.Parse]；
 * 其余（超时 / 连不上 / 证书）→ [NetFailure.Unreachable]。
 */
private fun netFailureOf(err: String?): NetFailure {
    val s = err.orEmpty()
    if (s.isBlank()) return NetFailure.Unreachable
    // 闸门拦下 / 解压失败：既不是「没连网」，也不是「站点改版」
    if (s.contains("拦下")) return NetFailure.Blocked
    if (s.contains("解压") || s.contains("编码")) return NetFailure.ServerError
    if (s.contains("HTTP", ignoreCase = true)) {
        val code = Regex("\\d{3}").find(s)?.value?.toIntOrNull()
        return if (code != null && code >= 400) NetFailure.ServerError else NetFailure.Unreachable
    }
    if (s.contains("解析") || s.contains("0 条")) return NetFailure.Parse
    return NetFailure.Unreachable
}

/** 系统「减少动画」判据：Animator / Transition 时长倍率为 0 视为开启（Compose 无原生等价物）。 */
@Composable
private fun rememberReducedMotion(): Boolean {
    val ctx = LocalContext.current
    val reduced = remember { mutableStateOf(animatorsOff(ctx)) }
    DisposableEffect(ctx) {
        val obs = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                reduced.value = animatorsOff(ctx)
            }
        }
        listOf(
            Settings.Global.ANIMATOR_DURATION_SCALE,
            Settings.Global.TRANSITION_ANIMATION_SCALE,
        ).forEach { ctx.contentResolver.registerContentObserver(Settings.Global.getUriFor(it), false, obs) }
        onDispose { ctx.contentResolver.unregisterContentObserver(obs) }
    }
    return reduced.value
}

private fun animatorsOff(ctx: android.content.Context): Boolean {
    fun scale(key: String) = Settings.Global.getFloat(ctx.contentResolver, key, 1f)
    return scale(Settings.Global.ANIMATOR_DURATION_SCALE) == 0f ||
        scale(Settings.Global.TRANSITION_ANIMATION_SCALE) == 0f
}

/**
 * 收藏三拍之第三拍：该行底色 4% 主色闪 120ms，再用 180ms 淡回纸底。
 * 只有这次真正点了收藏的那一行触发一次；动画走完回调清 key。
 */
@Composable
private fun FlashRow(
    flash: Boolean,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val t = InkTokens.current
    val reduced = LocalReducedMotion.current
    val a = remember { Animatable(0f) }
    LaunchedEffect(flash, reduced) {
        if (!flash) return@LaunchedEffect
        if (reduced) {
            onDone()
            return@LaunchedEffect
        }
        a.snapTo(1f)
        delay(120)
        a.animateTo(0f, tween(180))
        onDone()
    }
    // 底色在 draw 阶段读动画值：闪的 300ms 里不重组行内容
    Box(
        modifier
            .fillMaxWidth()
            .drawBehind { drawRect(t.primary.copy(alpha = 0.04f * a.value)) },
    ) {
        content()
    }
}

/**
 * 收藏开关：书签轮廓 / 实心两态，点击三拍 ——
 * ① 图标 1 → 1.28 → 1（spring，damping 0.45，回弹一次）
 * ② 一圈描边环 8dp → 26dp 淡出（180ms）
 * ③ 行底色闪一下（交给 [FlashRow]）
 * 系统开了「减少动画」时只换图标，不动效。
 */
@Composable
private fun BookmarkToggle(
    starred: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 19.dp,
    touch: Dp = 44.dp,
) {
    val t = InkTokens.current
    val reduced = LocalReducedMotion.current
    val scale = remember { Animatable(1f) }
    val ring = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    Box(
        modifier
            .size(touch)
            .clickable(onClickLabel = if (starred) "取消收藏" else "收藏") {
                onToggle()
                if (!reduced) {
                    scope.launch {
                        scale.snapTo(1f)
                        scale.animateTo(
                            1.28f,
                            spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow),
                        )
                        scale.animateTo(
                            1f,
                            spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow),
                        )
                    }
                    scope.launch {
                        ring.snapTo(0f)
                        ring.animateTo(1f, tween(180))
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // 第二拍：一圈描边 8dp → 26dp 淡出。半径与透明度都在 draw 阶段读 —— 全程不重组
        Box(
            Modifier
                .size(40.dp)
                .drawBehind {
                    if (!reduced && ring.value > 0f && ring.value < 1f) {
                        val radius1 = (8.dp + (26.dp - 8.dp) * ring.value).toPx() / 2f
                        drawCircle(
                            color = t.primary.copy(alpha = 0.55f * (1f - ring.value)),
                            radius = radius1,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx()),
                        )
                    }
                },
        )
        Icon(
            imageVector = if (starred) AppIcons.BookmarkFilled else AppIcons.BookmarkOutline,
            contentDescription = null,
            tint = if (starred) t.primary else t.inkFaint,
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                },
        )
    }
}
