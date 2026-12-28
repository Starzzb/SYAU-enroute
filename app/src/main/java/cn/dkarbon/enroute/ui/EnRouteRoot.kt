package cn.dkarbon.enroute.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import cn.dkarbon.enroute.BuildConfig
import cn.dkarbon.enroute.data.ExamItem
import cn.dkarbon.enroute.data.UpdateCenter
import cn.dkarbon.enroute.data.UpdateDialogPolicy
import cn.dkarbon.enroute.data.UpdateInfo
import cn.dkarbon.enroute.data.UpdateVersions
import cn.dkarbon.enroute.ui.academic.ExamDetailPage
import cn.dkarbon.enroute.ui.curriculum.SyllabusSheet
import cn.dkarbon.enroute.ui.feed.FeedDetailHost
import cn.dkarbon.enroute.ui.feed.FeedDetailState
import cn.dkarbon.enroute.ui.feed.FeedScreen
import cn.dkarbon.enroute.ui.feed.FeedViewModel
import cn.dkarbon.enroute.ui.kit.InkNavBar
import cn.dkarbon.enroute.ui.motion.EnrMotionSpec
import cn.dkarbon.enroute.ui.motion.enrFadeRiseTransform
import cn.dkarbon.enroute.ui.motion.enrPaperPushTransform
import cn.dkarbon.enroute.ui.motion.enrPaperUnrollTransform
import cn.dkarbon.enroute.ui.motion.rememberEnrReducedMotion
import cn.dkarbon.enroute.ui.settings.UpdateDialog
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.timetable.TimetableScreen
import cn.dkarbon.enroute.ui.user.UserScreen
import kotlinx.coroutines.delay

private const val FIRST_FRAME_SETTLE_MS = 500L
private val NAV_BAR_RESERVE_DP = 70

/**
 * 主壳（2026-12-28 引入官方 `androidx.navigation:navigation-compose`）：
 * - 根级由官方 [NavHost] 承载五个目的地：课表 / 资讯 / 我的 三个顶层 Tab + 资讯正文 / 考试详情 / 课程大纲；
 * - **转场分配**（主人定稿）：
 *   - 底部三栏 Tab → **A 纸页平推**（按 tab 索引判断左右方向，旧页左退 24% + 新页全宽推入）；
 *   - 资讯正文进入/返回 → **C 展卷揭幕**（自上而下展卷，返回向上收拢）；
 *   - 大纲正文、考试详情 → **A 纸页平推**（进场退场对称，修掉旧 DetailScaffold「入有出无」）；
 * - **退场内容不丢**：详情正文在 Nav 退场动画播放期间持有组合期快照，`onDispose`（真正离开组合树）时才清 VM 数据，
 *   彻底避免「点返回 → 内容瞬间变空 → 空壳收卷」的假退场。
 * - 底栏 `InkNavBar` 在 `NavHost` 外常驻，进出详情只显隐不随内容横滑；选中态跟 `NavController` 当前路由同步。
 */
@Composable
fun EnRouteRoot(ui: AppState, vm: TimetableViewModel) {
    val t = InkTokens.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute: String? = backStackEntry?.destination?.route

    val feedVm: FeedViewModel = viewModel()
    val feedUi by feedVm.ui.collectAsStateWithLifecycle()
    val feedDetail by feedVm.detail.collectAsStateWithLifecycle()
    val reducedMotion = rememberEnrReducedMotion()

    // 记住最近所在的顶层 Tab：进详情隐底栏时保持高亮不丢，返回时原位落回
    var lastTopTab by remember { mutableIntStateOf(0) }
    LaunchedEffect(currentRoute) {
        val idx = RootRoutes.tabIndexOf(currentRoute)
        if (idx >= 0) lastTopTab = idx
    }

    // 根级考试详情快照（组合期内不依赖外部清空时机，保证退场内容完整）
    var examDetail by remember { mutableStateOf<Pair<ExamItem, Boolean>?>(null) }

    // ── 业务打开请求 → 官方 NavHost 路由同步（所有现有 openSyllabus / openExam / feedVm.open 入口零改动接入） ──
    LaunchedEffect(ui.syllabusOpenId, currentRoute) {
        if (ui.syllabusOpenId.isNotBlank() && currentRoute != RootRoutes.SYLLABUS) {
            navController.navigate(RootRoutes.SYLLABUS) { launchSingleTop = true }
        }
    }
    LaunchedEffect(examDetail, currentRoute) {
        if (examDetail != null && currentRoute != RootRoutes.EXAM_DETAIL) {
            navController.navigate(RootRoutes.EXAM_DETAIL) { launchSingleTop = true }
        }
    }
    LaunchedEffect(feedDetail.item?.key, currentRoute) {
        if (feedDetail.item != null && currentRoute != RootRoutes.FEED_ARTICLE) {
            navController.navigate(RootRoutes.FEED_ARTICLE) { launchSingleTop = true }
        }
    }

    // ── 外部主动清理 VM 详情状态（如点频道标签跳走）→ 同步 pop 对应 Nav 页面 ──
    LaunchedEffect(ui.syllabusOpenId.isBlank(), currentRoute) {
        if (ui.syllabusOpenId.isBlank() && currentRoute == RootRoutes.SYLLABUS) {
            navController.popBackStack(RootRoutes.SYLLABUS, inclusive = true)
        }
    }
    LaunchedEffect(feedDetail.item == null, currentRoute) {
        if (feedDetail.item == null && currentRoute == RootRoutes.FEED_ARTICLE) {
            navController.popBackStack(RootRoutes.FEED_ARTICLE, inclusive = true)
        }
    }

    // 更新提醒（仅课表 tab 且无其它弹层）
    val ctx = LocalContext.current
    val updateCenter = remember { UpdateCenter(ctx.applicationContext) }
    val available by UpdateCenter.available.collectAsStateWithLifecycle()
    val downloadState by UpdateCenter.downloadState.collectAsStateWithLifecycle()
    val installPendingApk = cn.dkarbon.enroute.ui.update.rememberInstallWithPermission(updateCenter)
    var dialogInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var openSettingsForUpdate by remember { mutableStateOf(false) }
    var userSubpage by remember { mutableStateOf(false) }

    LaunchedEffect(available, lastTopTab, ui.syllabusOpenId, ui.credPromptVisible) {
        val info = available ?: return@LaunchedEffect
        if (!UpdateDialogPolicy.shouldShow(info, updateCenter.dismissedCode())) return@LaunchedEffect
        if (lastTopTab != 0 || ui.syllabusOpenId.isNotBlank() || ui.credPromptVisible) return@LaunchedEffect
        withFrameNanos { }
        delay(FIRST_FRAME_SETTLE_MS)
        if (lastTopTab != 0 || ui.syllabusOpenId.isNotBlank() || ui.credPromptVisible) return@LaunchedEffect
        dialogInfo = info
    }

    // 回到前台：资讯距上次成功刷新 >30 分钟 → 静默刷新；跨天重算日期基准
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) feedVm.refreshIfStale()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 课表卡片配置（m39 / m41）：CompositionLocal 提供，绝不改全局单例
    val ttSlots = cn.dkarbon.enroute.ui.timetable.TtPresets.resolve(
        ui.ttPreset,
        cn.dkarbon.enroute.ui.timetable.TtOverrides(
            shape = ui.ttOvShape,
            decor = ui.ttOvDecor,
            meta = ui.ttOvMeta,
            badge = ui.ttOvBadge,
            erosion = ui.ttOvErosion,
            motion = ui.ttOvMotion,
            tone = ui.ttOvTone,
            header = ui.ttOvHeader,
            grid = ui.ttOvGrid,
            backdrop = ui.ttOvBackdrop,
            bgMotion = ui.ttOvBgMotion,
            tess = ui.ttOvTess,
            tessMode = ui.ttOvTessMode,
            trail = ui.ttOvTrail,
            density = ui.ttOvDensity,
            tex = ui.ttOvTex,
        ),
    )
    val cardConfig = cn.dkarbon.enroute.ui.timetable.TtCardConfig(
        layout = ui.ttCardLayout,
        slots = ttSlots,
        preset = ui.ttPreset,
        tint = ui.ttCardTint,
        spine = ttSlots.decor == 1,
        erode = ttSlots.erosion != 0,
        ghost = ui.ttCardGhost,
        food = ui.ttCardFood,
        nowRing = ui.ttCardNowRing,
        paperTint = ui.ttCardPaperTint,
    )

    // 顶层三栏根页底部避让：常驻留出底栏高度（约 68dp）的底部间距，切进二级页时内容高度**完全不变**，
    // 由底栏自己淡出走位，从根源消灭「进子页整页向下弹飞再回位」。
    val reserveBottomForNav = RootRoutes.isTopLevel(currentRoute) &&
        !ui.ttDrawerOpen && !(currentRoute == RootRoutes.USER && userSubpage)

    CompositionLocalProvider(
        cn.dkarbon.enroute.ui.timetable.LocalTtCardConfig provides cardConfig,
    ) {
        // 关键修复（2026-12-28 主人反馈「我的页进子页右滑后整页向下弹飞再回位」）：
        // 原 Scaffold.bottomBar 用 AnimatedVisibility(slideOutVertically) 在退出时逐帧收缩底栏高度，
        // 导致 Scaffold 传给内容区的 inner bottom padding 每帧变化 → 内容容器高度在横滑途中不断被撑大再弹回，
        // 叠加 UserScreen AnimatedContent 的高度插值就表现为整页向下弹跳。
        // 现在改为：内容层 NavHost 永远铺满固定全屏高度（底栏绝不改变内容容器尺寸）；
        // 底栏 InkNavBar 悬浮在内容层之上只做 alpha 淡入淡出，隐藏后完全不响应点击。
        Box(Modifier.fillMaxSize().background(t.paper)) {
            Box(
                Modifier.fillMaxSize().background(t.paper)
                    .statusBarsPadding(),
            ) {
                NavHost(
                    navController = navController,
                    startDestination = RootRoutes.TIMETABLE,
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopStart,
                    enterTransition = { rootEnterTransition(initialState.destination.route, targetState.destination.route, isPop = false, reducedMotion) },
                    exitTransition = { rootExitTransition(initialState.destination.route, targetState.destination.route, isPop = false, reducedMotion) },
                    popEnterTransition = { rootEnterTransition(initialState.destination.route, targetState.destination.route, isPop = true, reducedMotion) },
                    popExitTransition = { rootExitTransition(initialState.destination.route, targetState.destination.route, isPop = true, reducedMotion) },
                ) {
                    composable(RootRoutes.TIMETABLE) {
                        Box(Modifier.fillMaxSize().padding(bottom = if (reserveBottomForNav) NAV_BAR_RESERVE_DP.dp else 0.dp)) {
                            TimetableScreen(ui = ui, vm = vm)
                        }
                    }
                    composable(RootRoutes.FEED) {
                        Box(Modifier.fillMaxSize().padding(bottom = if (reserveBottomForNav) NAV_BAR_RESERVE_DP.dp else 0.dp)) {
                            FeedScreen(ui = feedUi, vm = feedVm, externalDetailHost = true)
                        }
                    }
                    composable(RootRoutes.USER) {
                        UserScreen(
                            ui = ui,
                            vm = vm,
                            openSettingsForUpdate = openSettingsForUpdate,
                            onOpenSettingsForUpdateConsumed = { openSettingsForUpdate = false },
                            onOpenExamDetail = { exam, raw -> examDetail = exam to raw },
                            onSubpageChange = { userSubpage = it },
                            bottomNavVisible = reserveBottomForNav,
                        )
                    }

                    // ── 资讯正文（C 展卷揭幕）：退场动画期间持有快照，离场再 closeDetail ──
                    composable(RootRoutes.FEED_ARTICLE) {
                        val snapDetail = rememberFeedDetailSnapshot(feedDetail)
                        Box(Modifier.fillMaxSize()) {
                            if (snapDetail.item != null) {
                                FeedDetailHost(
                                    detail = snapDetail,
                                    vm = feedVm,
                                    onBack = { navController.popBackStack() },
                                    animateEntrance = false,
                                )
                            }
                        }
                        DisposableEffect(Unit) {
                            onDispose {
                                // 真正离场后清理 VM 详情（若期间没开新详情）
                                if (vmActiveDetailKey(feedVm, snapDetail.item?.key)) {
                                    feedVm.closeDetail()
                                }
                            }
                        }
                    }

                    // ── 考试详情（A 纸页平推）：快照由 Pair 直接持有，onDispose 清理外部句柄 ──
                    composable(RootRoutes.EXAM_DETAIL) {
                        val held = remember { examDetail }
                        if (held != null) {
                            ExamDetailPage(
                                t = t,
                                exam = held.first,
                                showRawFirst = held.second,
                                onBack = { navController.popBackStack() },
                                animateEntrance = false,
                            )
                        }
                        DisposableEffect(Unit) {
                            onDispose { examDetail = null }
                        }
                    }

                    // ── 课程大纲（A 纸页平推）：ui.syllabus* 在 onDispose 才真正清空 ──
                    composable(RootRoutes.SYLLABUS) {
                        SyllabusSheet(ui = ui, vm = vm, animateEntrance = false)
                        DisposableEffect(Unit) {
                            onDispose {
                                if (ui.syllabusOpenId.isNotBlank()) vm.closeSyllabus()
                            }
                        }
                    }
                }

                // ── 根级全局浮层（盖在所有 Nav 页之上，不随转场位移） ──
                if (ui.credPromptVisible) {
                    cn.dkarbon.enroute.ui.user.KeepLoginPrompt(vm = vm)
                }
                if (ui.credUpdateVisible) {
                    cn.dkarbon.enroute.ui.auth.CredentialUpdateDialog(
                        vm = vm,
                        busy = ui.credUpdateBusy,
                        message = ui.credUpdateMsg,
                    )
                }
                dialogInfo?.let { info ->
                    UpdateDialog(
                        info = info,
                        fromCode = BuildConfig.VERSION_CODE.toLong(),
                        mandatory = UpdateVersions.isMandatory(info, BuildConfig.VERSION_CODE.toLong()),
                        onUpdateNow = {
                            dialogInfo = null
                            updateCenter.startDownload(info)
                        },
                        onGotIt = { dialogInfo = null },
                        onDismissVersion = {
                            updateCenter.dismissVersion(info.versionCode)
                            dialogInfo = null
                        },
                    )
                }
            if (downloadState !is UpdateCenter.DownloadState.Idle) {
                cn.dkarbon.enroute.ui.update.BlockingDownloadSheet(
                    state = downloadState,
                    onInstall = { apk -> installPendingApk(apk) },
                    onRetry = {
                        (downloadState as? UpdateCenter.DownloadState.Failed)?.let {
                            updateCenter.startDownload(it.info)
                        }
                    },
                    onLater = { updateCenter.resetDownload() },
                )
            }
            }
            // 底栏悬浮层（不参与内容区高度测量，只用 alpha 淡入淡出；隐藏时禁点）
            val barAlpha by androidx.compose.animation.core.animateFloatAsState(
                targetValue = if (reserveBottomForNav) 1f else 0f,
                animationSpec = tween(if (reserveBottomForNav) 180 else 150),
                label = "rootBottomBarAlpha",
            )
            if (barAlpha > 0.01f) {
                InkNavBar(
                    selected = RootRoutes.tabIndexOf(currentRoute).takeIf { it >= 0 } ?: lastTopTab,
                    unread = if (RootRoutes.tabIndexOf(currentRoute) == 1) 0 else feedUi.unread,
                    onSelect = { targetTab ->
                        if (!reserveBottomForNav) return@InkNavBar
                        val targetRoute = RootRoutes.routeOfTab(targetTab)
                        if (targetRoute != currentRoute) {
                            navigateTopTab(navController, targetRoute)
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .graphicsLayer { alpha = barAlpha },
                )
            }
        }
    }
}

/** 顶层 Tab 导航：标准 `saveState/restoreState` 保留各栏滚动位置，`launchSingleTop` 防叠实例。 */
private fun navigateTopTab(navController: NavHostController, targetRoute: String) {
    val startId = navController.graph.startDestinationId
    navController.navigate(targetRoute) {
        popUpTo(startId) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

private fun vmActiveDetailKey(vm: FeedViewModel, closingKey: String?): Boolean =
    closingKey != null && vm.detail.value.item?.key == closingKey

/**
 * 在 Nav 目的地组合期间持续跟踪最新 detail；一旦开始退场（item 已变 null 或目的地不再 RESUMED），
 * 冻结最后一次非空快照直到动画结束销毁。
 */
@Composable
private fun rememberFeedDetailSnapshot(latest: FeedDetailState): FeedDetailState {
    val holder = remember { mutableStateOf(latest) }
    if (latest.item != null) holder.value = latest
    return holder.value
}

// ───────────────────────── 根 NavHost 转场分流 ─────────────────────────

/** NavHost 各槽位只取 ContentTransform 的 enter / exit 半区（官方 NavHost 签名要求）。 */
internal fun rootEnterTransition(fromRoute: String?, toRoute: String?, isPop: Boolean, reduced: Boolean): EnterTransition =
    rootContentTransform(fromRoute, toRoute, isPop, reduced).targetContentEnter

internal fun rootExitTransition(fromRoute: String?, toRoute: String?, isPop: Boolean, reduced: Boolean): ExitTransition =
    rootContentTransform(fromRoute, toRoute, isPop, reduced).initialContentExit

private fun rootContentTransform(fromRoute: String?, toRoute: String?, isPop: Boolean, reduced: Boolean): androidx.compose.animation.ContentTransform {
    val fromIdx = RootRoutes.tabIndexOf(fromRoute)
    val toIdx = RootRoutes.tabIndexOf(toRoute)
    if (fromIdx >= 0 && toIdx >= 0 && fromRoute != toRoute) {
        return enrPaperPushTransform(forward = EnrMotionSpec.isForwardTab(fromIdx, toIdx), reducedMotion = reduced, tabMode = true)
    }
    if (toRoute == RootRoutes.FEED_ARTICLE || fromRoute == RootRoutes.FEED_ARTICLE) {
        // 资讯正文进出：保守纯淡入淡出（不展卷、不裁切、不位移）
        return cn.dkarbon.enroute.ui.motion.enrConservativeFadeTransform(reducedMotion = reduced)
    }
    if (toRoute == RootRoutes.SYLLABUS || fromRoute == RootRoutes.SYLLABUS ||
        toRoute == RootRoutes.EXAM_DETAIL || fromRoute == RootRoutes.EXAM_DETAIL
    ) {
        val forward = toRoute == RootRoutes.SYLLABUS || toRoute == RootRoutes.EXAM_DETAIL
        return enrPaperPushTransform(forward = forward, reducedMotion = reduced)
    }
    return enrFadeRiseTransform(reduced)
}
