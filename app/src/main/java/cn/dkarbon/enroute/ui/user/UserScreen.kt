package cn.dkarbon.enroute.ui.user

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import cn.dkarbon.enroute.R
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.BuildConfig
import cn.dkarbon.enroute.data.SessionState
import cn.dkarbon.enroute.data.UrpLinks
import cn.dkarbon.enroute.ui.AppState
import cn.dkarbon.enroute.ui.SessionText
import cn.dkarbon.enroute.ui.TimetableViewModel
import cn.dkarbon.enroute.ui.academic.ExamScreen
import cn.dkarbon.enroute.ui.academic.ScoreScreen
import cn.dkarbon.enroute.ui.common.openWebUrl
import cn.dkarbon.enroute.ui.debug.DebugScreen
import cn.dkarbon.enroute.ui.home.HomeFootNote
import cn.dkarbon.enroute.ui.home.HomeModel
import cn.dkarbon.enroute.ui.insights.CourseOfferingsScreen
import cn.dkarbon.enroute.ui.insights.ScoreInsightsScreen
import cn.dkarbon.enroute.ui.kit.InkTabStrip
import cn.dkarbon.enroute.ui.settings.SettingsScreen
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.theme.SerifFont
import cn.dkarbon.enroute.ui.widget.FootWoodfish
import kotlinx.coroutines.launch

/** 用户页下的子页面（用一个小栈做导航，系统返回键直接可用） */
private enum class UserPage(val title: String) {
    Root("我的"),
    Teaching("课表与教学"),
    Exam("考试安排"),
    Score("成绩查询"),
    ScoreInsights("成绩细读"),
    Curriculum("培养方案"),
    Offerings("全校开课"),
    Syllabus("课程大纲"),
    History("历年课表"),
    CampusMap("校园地图"),
    CustomCourses("自定义课程"),
    Rooms("空闲教室"),
    Teacher("查教师"),
    TeacherDetail("教师详情"),
    CourseCatalog("课程课表"),
    ClassCatalog("班级课表"),
    CatalogSchedule("课表"),
    Settings("设置"),
    CardSettings("课程表卡片"),
    About("关于"),
    Debug("调试日志"),
    Login("登录"),
    Srun("网费"),
    Library("图书馆座位"),
    TimedSeat("定时抢座"),
}

/**
 * 用户页 —— 「我的」是一张案头：
 *
 * - 根页只留身份凭证、一排常用功能按钮（考试 / 成绩 / 课表与教学 / 图书馆 / 地图 / 网费）、
 *   一条「其它」紧凑列表（培养方案 / 自定义课程）与页脚；
 * - 六件教学查询工具收进二级页「课表与教学」，两枚标签（课表查询 / 教学资源）各三项；
 * - 页首只留一条紧凑工具带：页名、状态小字、刷新与齿轮；正文另从下方纸面开始；
 * - 校园网带着自己的独立登录态；
 * - 其它子页仍走本页的小栈，返回键逐层弹出；二级页时根部隐藏底部导航。
 */
@Composable
fun UserScreen(
    ui: AppState,
    vm: TimetableViewModel,
    openSettingsForUpdate: Boolean = false,
    onOpenSettingsForUpdateConsumed: () -> Unit = {},
    // 考试详情交根节点渲染（m36）：这里只上报「要开哪一场」
    onOpenExamDetail: (cn.dkarbon.enroute.data.ExamItem, Boolean) -> Unit = { _, _ -> },
    onSubpageChange: (Boolean) -> Unit = {},
    /** 根层是否悬浮显示底部导航：为 true 时 Root 内容底部预留避让，但 AnimatedContent 容器尺寸永不改变。 */
    bottomNavVisible: Boolean = false,
) {
    // A6：用 rememberSaveable 保住子页栈 —— 切到资讯再回来，仍停在原页面（返回键行为不变）
    val stack = androidx.compose.runtime.saveable.rememberSaveable(
        saver = androidx.compose.runtime.saveable.listSaver<androidx.compose.runtime.snapshots.SnapshotStateList<UserPage>, String>(
            save = { list -> list.map { it.name } },
            restore = { names ->
                mutableStateListOf(*names.map { UserPage.valueOf(it) }.toTypedArray())
            },
        ),
    ) { mutableStateListOf(UserPage.Root) }
    val current = stack.last()
    // 显式记录 push / pop 方向（不依赖 UserPage.ordinal 猜），供 220ms 方向滑入+淡入使用
    var forwardNav by androidx.compose.runtime.remember { mutableStateOf(true) }
    var aboutVisitToken by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val pushPage: (UserPage) -> Unit = { p ->
        forwardNav = true
        // 「关于」页按主人要求「每次进去都是新的，刷新页面不继承」：
        // 每次压栈进关于页都递增 token 并换新 key，彻底不走 SaveableStateProvider 恢复旧滚动/折叠/星图。
        if (p == UserPage.About) aboutVisitToken++
        stack.add(p)
    }
    val popPage: () -> Unit = { if (stack.size > 1) { forwardNav = false; stack.removeAt(stack.lastIndex) } }
    BackHandler(enabled = stack.size > 1) { popPage() }

    // 根节点据此收起底部导航：身份卡与学院行是二级页，不再和底栏抢同一块玻璃。
    LaunchedEffect(current != UserPage.Root) { onSubpageChange(current != UserPage.Root) }

    // 弹窗「立即更新」→ 切到设置页（文档 §3.4 方案 A）。只负责压栈；
    // 自动下载由 UpdateSection 消费 UpdateCenter.downloadRequest。
    LaunchedEffect(openSettingsForUpdate) {
        if (openSettingsForUpdate) {
            if (stack.last() != UserPage.Settings) pushPage(UserPage.Settings)
            onOpenSettingsForUpdateConsumed()
        }
    }

    // 票 26：子页栈本身已经 saveable（A6），但**页内滚动位置**要靠 SaveableStateHolder 才留得住。
    val pageStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()

    val reducedMotion = cn.dkarbon.enroute.ui.motion.rememberEnrReducedMotion()
    androidx.compose.animation.AnimatedContent(
        targetState = current,
        modifier = Modifier.fillMaxSize().background(InkTokens.current.paper),
        contentAlignment = Alignment.TopStart,
        transitionSpec = {
            // A 纸页平推（对齐主人定稿的 320ms FastOutSlowIn）：
            // 禁用尺寸插值（SizeTransform(clip = true) 尺寸恒为全屏），绝不因新旧页高度差向下弹飞。
            val reduced = reducedMotion
            if (reduced) {
                androidx.compose.animation.ContentTransform(androidx.compose.animation.EnterTransition.None, androidx.compose.animation.ExitTransition.None)
            } else {
                val slideSpec = tween<androidx.compose.ui.unit.IntOffset>(320, easing = androidx.compose.animation.core.CubicBezierEasing(0.4f, 0f, 0.2f, 1f))
                if (forwardNav) {
                    val ct = (slideIntoContainer(SlideDirection.Start, slideSpec) + androidx.compose.animation.fadeIn(tween(180))).togetherWith(
                        slideOutOfContainer(SlideDirection.Start, slideSpec) { (it * 0.24f).toInt() } + androidx.compose.animation.fadeOut(tween(260)),
                    ).using(sizeTransform = SizeTransform(clip = true))
                    ct.apply { targetContentZIndex = 1f }
                } else {
                    val ct = (slideIntoContainer(SlideDirection.End, slideSpec) { (it * 0.24f).toInt() } + androidx.compose.animation.fadeIn(tween(200))).togetherWith(
                        slideOutOfContainer(SlideDirection.End, slideSpec) + androidx.compose.animation.fadeOut(tween(260)),
                    ).using(sizeTransform = SizeTransform(clip = true))
                    ct.apply { targetContentZIndex = -1f }
                }
            }
        },
        label = "userSubpageSlide",
    ) { targetPage ->
        val body: @Composable () -> Unit = {
            // Root 底部常驻 70dp 避让底栏（子页不需要避让因为悬浮底栏已隐藏），所有页都在同一全高 Column 中测量
            Column(
                Modifier.fillMaxSize().background(InkTokens.current.paper)
                    .then(if (targetPage == UserPage.Root) Modifier.padding(bottom = 70.dp) else Modifier),
            ) {
                if (targetPage != UserPage.Root && targetPage != UserPage.Settings && targetPage != UserPage.CardSettings) {
                    val headerTitle = if (targetPage == UserPage.CatalogSchedule && ui.catalogTitle.isNotBlank()) {
                        ui.catalogTitle
                    } else {
                        targetPage.title
                    }
                    SubHeader(headerTitle, onBack = popPage)
                }
                Box(Modifier.weight(1f)) {
                    when (targetPage) {
                    UserPage.Root -> UserRoot(
                        ui = ui,
                        vm = vm,
                        onOpenSettings = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开设置")
                            pushPage(UserPage.Settings)
                        },
                        onOpenTeaching = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开课表与教学")
                            pushPage(UserPage.Teaching)
                        },
                        onOpenExam = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开考试安排")
                            pushPage(UserPage.Exam)
                        },
                        onOpenScore = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开成绩查询")
                            pushPage(UserPage.Score)
                        },
                        onOpenCurriculum = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开培养方案")
                            pushPage(UserPage.Curriculum)
                        },
                        onOpenSyllabus = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开课程大纲")
                            pushPage(UserPage.Syllabus)
                        },
                        onOpenHistory = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开历年课表")
                            pushPage(UserPage.History)
                        },
                        onOpenMap = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开校园地图")
                            pushPage(UserPage.CampusMap)
                        },
                        onOpenCustom = { vm.openCustomCourses(); pushPage(UserPage.CustomCourses) },
                        onOpenRooms = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开空闲教室")
                            pushPage(UserPage.Rooms)
                        },
                        onOpenSrun = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开网费")
                            pushPage(UserPage.Srun)
                        },
                        onOpenLibrary = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开图书馆座位")
                            pushPage(UserPage.Library)
                        },
                        onOpenTeacher = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开查教师")
                            pushPage(UserPage.Teacher)
                        },
                        onOpenCourseCatalog = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开课程课表")
                            pushPage(UserPage.CourseCatalog)
                        },
                        onOpenClassCatalog = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开班级课表")
                            pushPage(UserPage.ClassCatalog)
                        },
                        onOpenAbout = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开关于")
                            pushPage(UserPage.About)
                        },
                        onOpenLogin = {
                            if (ui.sessionState == SessionState.Expired) {
                                cn.dkarbon.enroute.data.DebugLog.ui("尝试用本机加密凭据续期")
                                vm.retryRenewalOrManual {
                                    cn.dkarbon.enroute.data.DebugLog.ui("打开登录")
                                    pushPage(UserPage.Login)
                                }
                            } else {
                                cn.dkarbon.enroute.data.DebugLog.ui("打开登录")
                                pushPage(UserPage.Login)
                            }
                        },
                    )
                    UserPage.Teaching -> TeachingScreen(
                        onOpenCourses = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开课程课表")
                            pushPage(UserPage.CourseCatalog)
                        },
                        onOpenClass = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开班级课表")
                            pushPage(UserPage.ClassCatalog)
                        },
                        onOpenHistory = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开历年课表")
                            pushPage(UserPage.History)
                        },
                        onOpenSyllabus = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开课程大纲")
                            pushPage(UserPage.Syllabus)
                        },
                        onOpenTeacher = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开查教师")
                            pushPage(UserPage.Teacher)
                        },
                        onOpenRooms = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开空闲教室")
                            pushPage(UserPage.Rooms)
                        },
                        onOpenOfferings = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开全校开课")
                            pushPage(UserPage.Offerings)
                        },
                    )
                    UserPage.Exam -> ExamScreen(ui = ui, vm = vm, onOpenDetail = onOpenExamDetail)
                    UserPage.Score -> ScoreScreen(
                        ui = ui,
                        vm = vm,
                        onOpenInsights = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开成绩细读")
                            pushPage(UserPage.ScoreInsights)
                        },
                    )
                    UserPage.ScoreInsights -> ScoreInsightsScreen(ui = ui, vm = vm)
                    UserPage.Curriculum -> cn.dkarbon.enroute.ui.curriculum.CurriculumScreen(ui = ui, vm = vm)
                    UserPage.Offerings -> CourseOfferingsScreen(ui = ui, vm = vm)
                    UserPage.Syllabus -> cn.dkarbon.enroute.ui.curriculum.SyllabusSearchScreen(ui = ui, vm = vm)
                    UserPage.History -> cn.dkarbon.enroute.ui.timetable.HistoryTimetableScreen(ui = ui, vm = vm)
                    UserPage.CampusMap -> cn.dkarbon.enroute.ui.map.CampusMapScreen(ui = ui, vm = vm)
                    UserPage.CustomCourses -> cn.dkarbon.enroute.ui.custom.CustomCourseScreen(ui = ui, vm = vm)
                    UserPage.Rooms -> cn.dkarbon.enroute.ui.home.RoomsScreen(ui = ui, vm = vm)
                    UserPage.Srun -> cn.dkarbon.enroute.ui.srun.SrunScreen(ui = ui, vm = vm)
                    UserPage.Library -> LibrarySeatsPage(
                        onOpenTimedSeat = { pushPage(UserPage.TimedSeat) },
                    )
                    UserPage.TimedSeat -> {
                        val libVm: LibrarySeatsViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
                        LaunchedEffect(Unit) {
                            libVm.enter()
                            libVm.openTimedSeat()
                        }
                        androidx.compose.runtime.DisposableEffect(Unit) {
                            onDispose { libVm.closeTimedSeat() }
                        }
                        val libUi by libVm.ui.collectAsStateWithLifecycle()
                        TimedSeatPage(
                            ui = libUi,
                            vm = libVm,
                            onOpenReservations = {
                                if (stack.lastOrNull() == UserPage.TimedSeat) popPage()
                                libVm.selectTab(LibraryTab.Reservations)
                                libVm.loadReservations()
                            },
                        )
                    }
                    UserPage.Teacher -> cn.dkarbon.enroute.ui.home.TeacherScreen(
                        ui = ui,
                        vm = vm,
                        // 点某位老师 → 压一页「教师详情」（票 08 要求：独立页面，不是浮层）
                        onOpenTeacher = { hit ->
                            vm.openTeacherDetail(hit)
                            pushPage(UserPage.TeacherDetail)
                        },
                    )
                    UserPage.TeacherDetail -> cn.dkarbon.enroute.ui.home.TeacherDetailScreen(ui = ui, vm = vm)
                    UserPage.CourseCatalog -> cn.dkarbon.enroute.ui.home.CourseCatalogScreen(
                        ui = ui,
                        vm = vm,
                        onOpen = { pushPage(UserPage.CatalogSchedule) },
                    )
                    UserPage.ClassCatalog -> cn.dkarbon.enroute.ui.home.ClassCatalogScreen(
                        ui = ui,
                        vm = vm,
                        onOpen = { pushPage(UserPage.CatalogSchedule) },
                    )
                    UserPage.CatalogSchedule -> cn.dkarbon.enroute.ui.home.CatalogScheduleScreen(ui = ui, vm = vm)
                    UserPage.CardSettings -> cn.dkarbon.enroute.ui.settings.CourseCardSettingsScreen(ui = ui, vm = vm, onBack = { popPage() })
                    UserPage.Settings -> {
                        // 进设置页先把本机凭据状态读准（票 14）
                        LaunchedEffect(Unit) { vm.refreshCredStatus() }
                        SettingsScreen(
                            ui = ui,
                            vm = vm,
                            onBack = { popPage() },
                            onOpenCardSettings = {
                                cn.dkarbon.enroute.data.DebugLog.ui("打开课程表卡片设置")
                                pushPage(UserPage.CardSettings)
                            },
                            onOpenDebug = {
                                cn.dkarbon.enroute.data.DebugLog.ui("打开调试日志")
                                pushPage(UserPage.Debug)
                            },
                            onOpenAbout = {
                                cn.dkarbon.enroute.data.DebugLog.ui("从设置打开关于")
                                pushPage(UserPage.About)
                            },
                        )
                    }
                    UserPage.About -> androidx.compose.runtime.key("about_visit_$aboutVisitToken") {
                        cn.dkarbon.enroute.ui.about.AboutScreen()
                    }
                    UserPage.Debug -> DebugScreen(
                        onSelftest = { vm.runCryptoSelfTest() },
                        ui = ui,
                        onClearHistory = { vm.clearDebugHistory() },
                        exportAllName = { vm.exportAllDebugFileName() },
                        exportAllText = { vm.exportAllDebugText() },
                    )
                    UserPage.Login -> LoginScreen(
                        vm = vm,
                        sessionState = ui.sessionState,
                        onDone = {
                            // The login callback can arrive after the user navigated back.
                            if (stack.lastOrNull() == UserPage.Login) popPage()
                        },
                    )
                    }
                }
            }
        }
        if (targetPage == UserPage.About) body() else pageStates.SaveableStateProvider("user:${targetPage.name}") { body() }
    }
}

private fun profileDetails(p: cn.dkarbon.enroute.data.UrpHomeApi.StudentProfile): List<Pair<String, String>> {
    fun orDash(v: String) = v.ifBlank { "—" }
    val status = p.of("学籍状态", "学籍", "在校状态", "学籍状态备注")
    return listOf(
        "学院" to orDash(p.college),
        "专业" to orDash(p.major),
        "年级" to orDash(p.grade),
        "学号" to orDash(p.studentNo),
        "培养层次" to orDash(p.level),
        "学籍状态" to orDash(status),
    )
}

@Composable
private fun SubHeader(title: String, onBack: () -> Unit) {
    val t = InkTokens.current
    Row(
        Modifier.fillMaxWidth().height(52.dp).padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(46.dp)
                .clip(CircleShape)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = "返回",
                modifier = Modifier.size(22.dp),
                tint = t.inkSoft,
            )
        }
        Spacer(Modifier.width(4.dp))
        Text(title, fontSize = 15.5.sp, color = t.ink, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp)
    }
}

// ────────────────────────── 案头 · 根页 ──────────────────────────

@Composable
private fun UserRoot(
    ui: AppState,
    vm: TimetableViewModel,
    onOpenSettings: () -> Unit,
    onOpenTeaching: () -> Unit,
    onOpenExam: () -> Unit,
    onOpenScore: () -> Unit,
    onOpenCurriculum: () -> Unit,
    onOpenSyllabus: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenMap: () -> Unit,
    onOpenCustom: () -> Unit,
    onOpenRooms: () -> Unit,
    onOpenSrun: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenTeacher: () -> Unit,
    onOpenCourseCatalog: () -> Unit,
    onOpenClassCatalog: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenLogin: () -> Unit,
) {
    val t = InkTokens.current
    val ctx = LocalContext.current
    // 身份卡回到可折叠打开的旧样式：切到资讯再回来，展开/收起状态不丢。
    var identityExpanded by rememberSaveable { mutableStateOf(false) }
    var evalNoticeDismissed by rememberSaveable { mutableStateOf(false) }

    val active = ui.sessionState == SessionState.Active
    val status = MyPageModel.deskStatus(ui.sessionState, ui.homeLoading, ui.cacheUpdatedLabel)

    // 身份/进度先读缓存；仅空缺或过期块自动补抓。顶部按钮仍可强制刷新全部。
    // Expired 但本机留有凭据时也尝试静默续期；None 没有可复用的登录态，不空打网络。
    val canRenew = ui.sessionState != SessionState.None
    LaunchedEffect(canRenew) { if (canRenew) vm.refreshHomeIfStale() }

    // 身份凭证只读真字段；读不到一律「暂缺」/「—」，不补 0、不造排名。
    val name = ui.profile.name.ifBlank { ui.userName }
        .ifBlank { SessionText.fallbackName(ui.sessionState) }
    val identitySub = SessionText.identitySubtitle(
        state = ui.sessionState,
        profileSubtitle = HomeModel.profileSubtitle(ui.profile),
        loading = ui.homeLoading,
        checkMsg = ui.sessionCheckMsg,
    )
    val gpa = ui.scoreStats.weightedGpa?.let { String.format(java.util.Locale.US, "%.2f", it) }.orEmpty()
    val creditHasData = ui.credit.earnedXf > 0.0 || ui.credit.requiredXf > 0.0

    val srunBalance = ui.srunHome?.devices?.firstOrNull { it.balance.isNotBlank() }?.balance
        ?: ui.srunHome?.products?.firstOrNull { it.balance.isNotBlank() }?.balance
        ?: ""
    val customBadge = if (ui.customCourses.isNotEmpty()) "${ui.customCourses.size} 门" else ""

    Column(Modifier.fillMaxSize()) {
        DeskHeader(
            status = status,
            refreshing = active && ui.homeLoading,
            onRefresh = {
                when {
                    !active -> Toast.makeText(ctx, "先登录教务", Toast.LENGTH_SHORT).show()
                    ui.homeLoading -> Toast.makeText(ctx, "正在读取中…", Toast.LENGTH_SHORT).show()
                    else -> vm.refreshHome()
                }
            },
            onSettings = onOpenSettings,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 9.dp, bottom = 16.dp),
        ) {
            UserIdentityCard(
                state = ui.sessionState,
                restoring = !ui.localRestoreDone,
                name = name,
                studentNo = ui.profile.studentNo.ifBlank {
                    MyPageModel.sessionPremiseLabel(ui.sessionState)
                },
                subtitle = identitySub,
                cells = listOf(
                    UserStatCell(
                        label = "加权绩点",
                        value = gpa,
                        missing = ui.scoreStats.weightedGpa == null,
                        onClick = onOpenScore,
                    ),
                    UserStatCell(
                        label = "已修学分",
                        value = if (creditHasData) HomeModel.trimNum(ui.credit.earnedXf) else "",
                        missing = !creditHasData,
                        onClick = onOpenCurriculum,
                    ),
                    UserStatCell(label = "排名", value = "", missing = true, onClick = onOpenScore),
                    UserStatCell(
                        label = "培养方案",
                        value = MyPageModel.planPercentLabel(ui.credit),
                        missing = ui.credit.percent == null,
                    ),
                ),
                details = profileDetails(ui.profile),
                expanded = identityExpanded,
                onToggle = { identityExpanded = !identityExpanded },
                onLogin = onOpenLogin,
            )
            // 未登录/过期的状态与下一步已写在登录门禁卡里；页脚的同一句不再重复占一行。
            if (active && ui.homeMsg.isNotBlank()) HomeFootNote(ui.homeMsg)
            if (active && ui.homeEvalBlocked && !evalNoticeDismissed) {
                DeskEvalNotice(
                    text = "学分进度与成绩统计被教务拦下了：本学期教学评估还没完成，" +
                        "教务不放这两项。评完再回来点一次刷新就好。",
                    onOpenEvaluation = {
                        openWebUrl(ctx, UrpLinks.EVALUATION)
                    },
                    onDismiss = { evalNoticeDismissed = true },
                )
            }

            DeskGroupLabel("常用")
            DeskTileGrid(
                actions = listOf(
                    DeskTileAction(
                        title = "考试安排",
                        icon = DeskGlyphs.Exam,
                        badge = if (active) MyPageModel.examBadge(ui.exams.size, ui.examsLoading).let { if (it.isBlank()) "" else (if (ui.examsLoading) it else "$it 待考") } else "未登录",
                        onClick = onOpenExam,
                    ),
                    DeskTileAction(
                        title = "成绩查询",
                        icon = DeskGlyphs.Score,
                        badge = if (active) (if (ui.scoresLoading) "读取中" else "已载入 ${ui.scores.size} 门") else "未登录",
                        onClick = onOpenScore,
                    ),
                    DeskTileAction(
                        title = "课表与教学",
                        icon = DeskGlyphs.Timetable,
                        badge = "课程 · 教室 · 教师",
                        onClick = onOpenTeaching,
                    ),
                    DeskTileAction(
                        title = "图书馆座位",
                        icon = DeskGlyphs.Library,
                        onClick = onOpenLibrary,
                    ),
                    DeskTileAction(
                        title = "校园地图",
                        icon = DeskGlyphs.MapPin,
                        onClick = onOpenMap,
                    ),
                    DeskTileAction(
                        title = "校园网费",
                        icon = DeskGlyphs.Wifi,
                        badge = MyPageModel.srunBadge(ui.srunLoggedIn, srunBalance),
                        onClick = onOpenSrun,
                    ),
                ),
            )

            // 冷门的入口一个不少，只是排在按钮后面。
            DeskMoreList(
                title = "其它",
                rows = listOf(
                    DeskAction(
                        title = "培养方案",
                        badge = MyPageModel.planPercentLabel(ui.credit).let { "完成 $it" },
                        onClick = onOpenCurriculum,
                    ),
                    DeskAction(title = "自定义课程", badge = "${ui.customCourses.size} 门", onClick = onOpenCustom),
                ),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, start = 2.dp, end = 2.dp)
                    .height(40.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val versionInteraction = remember { MutableInteractionSource() }
                val versionPressed by versionInteraction.collectIsPressedAsState()
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = 2.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (versionPressed) t.cardAlt else Color.Transparent)
                        .clickable(
                            interactionSource = versionInteraction,
                            indication = null,
                            onClick = onOpenAbout,
                        )
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 黑白应用图标（无边框）在前，版本号在后；整行一步点进「关于」页
                    Icon(
                        painter = androidx.compose.ui.res.painterResource(R.drawable.ic_bird_mono_ink),
                        contentDescription = "青途图标",
                        tint = t.ink,
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(Modifier.size(7.dp))
                    Text(
                        text = "${BuildConfig.VERSION_NAME} · ${BuildConfig.VERSION_CODE}",
                        color = t.inkFaint,
                        fontSize = 10.5.sp,
                        letterSpacing = 0.06.em,
                        maxLines = 1,
                    )
                    Spacer(Modifier.size(4.dp))
                    Icon(
                        imageVector = DeskGlyphs.ChevronRight,
                        contentDescription = "关于",
                        tint = t.inkFaint,
                        modifier = Modifier.size(11.dp),
                    )
                }
                FootWoodfish(studentNo = if (active) ui.profile.studentNo else "")
            }
        }
    }
}

@Composable
private fun DeskHeader(
    status: MyPageModel.DeskStatus,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onSettings: () -> Unit,
) {
    val t = InkTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp)
            .height(54.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "我的",
            color = t.ink,
            fontFamily = SerifFont,
            fontSize = 17.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.2.sp,
            maxLines = 1,
        )
        Spacer(Modifier.width(11.dp))
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusDot(status.dot)
            Spacer(Modifier.width(4.dp))
            Text(
                text = status.main,
                color = t.inkSoft,
                fontSize = 10.2.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (status.sub.isNotBlank()) {
                Text(
                    text = "·",
                    color = t.inkFaint.copy(alpha = 0.55f),
                    fontSize = 10.2.sp,
                    lineHeight = 15.sp,
                    modifier = Modifier.padding(horizontal = 2.dp),
                )
                Text(
                    text = status.sub,
                    color = t.inkFaint,
                    fontSize = 10.2.sp,
                    lineHeight = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        DeskIconButton(onClick = onRefresh) {
            RefreshGlyph(spinning = refreshing)
        }
        DeskIconButton(onClick = onSettings) {
            Icon(
                imageVector = DeskGlyphs.Settings,
                contentDescription = "设置",
                tint = t.inkSoft,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun StatusDot(dot: MyPageModel.DeskDot) {
    val t = InkTokens.current
    when (dot) {
        MyPageModel.DeskDot.On -> Box(Modifier.size(6.dp).clip(CircleShape).background(t.olive))
        MyPageModel.DeskDot.Off -> Box(
            Modifier.size(6.dp).clip(CircleShape).background(if (t.isDark) t.inkFaint else Color(0xFFC3C6BE)),
        )
        MyPageModel.DeskDot.Warn -> Box(
            Modifier.size(6.dp).clip(CircleShape).background(t.brick),
        )
        MyPageModel.DeskDot.Busy -> {
            val pulse by rememberInfiniteTransition(label = "deskBusy")
                .animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(520), RepeatMode.Reverse),
                    label = "deskBusyPulse",
                )
            Box(
                Modifier
                    .size(5.dp)
                    .graphicsLayer {
                        val s = 0.86f + 0.28f * pulse
                        scaleX = s
                        scaleY = s
                    }
                    .clip(CircleShape)
                    .background(t.brick.copy(alpha = 0.30f + 0.70f * pulse)),
            )
        }
    }
}

@Composable
private fun RefreshGlyph(spinning: Boolean) {
    val t = InkTokens.current
    if (spinning) {
        val angle by rememberInfiniteTransition(label = "deskRefresh")
            .animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
                label = "deskRefreshAngle",
            )
        Icon(
            imageVector = DeskGlyphs.Refresh,
            contentDescription = "正在刷新",
            tint = t.inkSoft,
            modifier = Modifier
                .size(18.dp)
                .graphicsLayer { rotationZ = angle },
        )
    } else {
        Icon(
            imageVector = DeskGlyphs.Refresh,
            contentDescription = "刷新",
            tint = t.inkSoft,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** 工具带图标按钮：48dp 热区、透明圆，按下缩一点并垫一层 cardAlt，没有水波纹。 */
@Composable
private fun DeskIconButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    val t = InkTokens.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.92f else 1f, label = "deskIconPress")
    Box(
        modifier = Modifier
            .size(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(if (pressed) t.cardAlt else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

// ────────────────────────── 二级页 · 课表与教学 ──────────────────────────

@Composable
private fun TeachingScreen(
    onOpenCourses: () -> Unit,
    onOpenClass: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSyllabus: () -> Unit,
    onOpenTeacher: () -> Unit,
    onOpenRooms: () -> Unit,
    onOpenOfferings: () -> Unit,
) {
    val t = InkTokens.current
    val pager = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        DeskTabs(
            selected = pager.currentPage,
            onSelect = { page -> scope.launch { pager.animateScrollToPage(page) } },
        )
        HorizontalPager(
            state = pager,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { which ->
            val tools: List<Pair<String, () -> Unit>> = if (which == 0) {
                listOf(
                    "课程课表" to onOpenCourses,
                    "班级课表" to onOpenClass,
                    "历年课表" to onOpenHistory,
                    "全校开课" to onOpenOfferings,
                )
            } else {
                listOf(
                    "课程大纲" to onOpenSyllabus,
                    "查教师" to onOpenTeacher,
                    "空闲教室" to onOpenRooms,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            ) {
                Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    tools.forEachIndexed { index, tool ->
                        TeachingToolRow(
                            number = (index + 1).toString().padStart(2, '0'),
                            label = tool.first,
                            onClick = tool.second,
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = if (which == 0) "课表查询只读取教务公开的班级与课程课表，不会缓存他人课表。"
                           else "教学资源包括课程大纲、教师信息与空闲教室。",
                    fontSize = 11.3.sp,
                    lineHeight = 17.5.sp,
                    color = t.inkFaint,
                )
            }
        }
    }
}

@Composable
private fun DeskTabs(
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    val t = InkTokens.current
    val labels = listOf("课表查询", "教学资源")
    Row(
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(28.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { onSelect(index) },
            ) {
                Text(
                    text = label,
                    fontSize = if (active) 15.5.sp else 14.5.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (active) t.ink else t.inkFaint,
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 6.dp),
                )
                Box(
                    Modifier
                        .width(28.dp)
                        .height(2.5.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (active) t.brick else Color.Transparent),
                )
            }
        }
    }
}

@Composable
private fun TeachingToolRow(number: String, label: String, onClick: () -> Unit) {
    val t = InkTokens.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(11.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(shape)
            .background(if (pressed) t.keyPress else t.key, shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = number,
            color = t.brick,
            fontFamily = NumericFont,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(28.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            color = t.ink,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.4.sp,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = DeskGlyphs.ChevronRight,
            contentDescription = null,
            tint = t.inkFaint,
            modifier = Modifier.size(14.dp),
        )
    }
}
