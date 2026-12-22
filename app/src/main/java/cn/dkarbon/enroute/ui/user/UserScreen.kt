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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.BuildConfig
import cn.dkarbon.enroute.data.SessionState
import cn.dkarbon.enroute.ui.AppState
import cn.dkarbon.enroute.ui.SessionText
import cn.dkarbon.enroute.ui.TimetableViewModel
import cn.dkarbon.enroute.ui.academic.ExamScreen
import cn.dkarbon.enroute.ui.academic.ScoreScreen
import cn.dkarbon.enroute.ui.debug.DebugScreen
import cn.dkarbon.enroute.ui.home.HomeFootNote
import cn.dkarbon.enroute.ui.home.HomeModel
import cn.dkarbon.enroute.ui.insights.CourseOfferingsScreen
import cn.dkarbon.enroute.ui.insights.ScoreInsightsScreen
import cn.dkarbon.enroute.ui.settings.SettingsScreen
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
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
}

/**
 * 用户页 —— 「我的」是一张案头：
 *
 * - 根页只留身份凭证、学业结果（考试 / 成绩 / 培养方案）、课表与教学索引、校园与本机、页脚；
 * - 六件教学查询工具收进二级页「课表与教学」，两枚标签（课表查询 / 教学资源）各三项；
 * - 教务状态挂在页眉状态行，刷新与齿轮在行尾；校园网带着自己的独立登录态；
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
    BackHandler(enabled = stack.size > 1) { stack.removeAt(stack.lastIndex) }
    val current = stack.last()

    // 根节点据此收起底部导航：身份卡与学院行是二级页，不再和底栏抢同一块玻璃。
    LaunchedEffect(current != UserPage.Root) { onSubpageChange(current != UserPage.Root) }

    // 弹窗「立即更新」→ 切到设置页（文档 §3.4 方案 A）。只负责压栈；
    // 自动下载由 UpdateSection 消费 UpdateCenter.downloadRequest。
    LaunchedEffect(openSettingsForUpdate) {
        if (openSettingsForUpdate) {
            if (stack.last() != UserPage.Settings) stack.add(UserPage.Settings)
            onOpenSettingsForUpdateConsumed()
        }
    }

    // 票 26：子页栈本身已经 saveable（A6），但**页内滚动位置**要靠 SaveableStateHolder 才留得住。
    val pageStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()

    Column(Modifier.fillMaxSize()) {
        if (current != UserPage.Root) {
            // 课表详情页的标题是「哪门课 / 哪个班」，由 VM 在打开时定下来；
            // 其余页用枚举里的固定标题。
            val headerTitle = if (current == UserPage.CatalogSchedule && ui.catalogTitle.isNotBlank()) {
                ui.catalogTitle
            } else {
                current.title
            }
            SubHeader(headerTitle, onBack = { stack.removeAt(stack.lastIndex) })
        }
        Box(Modifier.weight(1f)) {
            pageStates.SaveableStateProvider("user:${current.name}") {
                when (current) {
                    UserPage.Root -> UserRoot(
                        ui = ui,
                        vm = vm,
                        onOpenSettings = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开设置")
                            stack.add(UserPage.Settings)
                        },
                        onOpenTeaching = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开课表与教学")
                            stack.add(UserPage.Teaching)
                        },
                        onOpenExam = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开考试安排")
                            stack.add(UserPage.Exam)
                        },
                        onOpenScore = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开成绩查询")
                            stack.add(UserPage.Score)
                        },
                        onOpenCurriculum = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开培养方案")
                            stack.add(UserPage.Curriculum)
                        },
                        onOpenSyllabus = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开课程大纲")
                            stack.add(UserPage.Syllabus)
                        },
                        onOpenHistory = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开历年课表")
                            stack.add(UserPage.History)
                        },
                        onOpenMap = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开校园地图")
                            stack.add(UserPage.CampusMap)
                        },
                        onOpenCustom = { vm.openCustomCourses(); stack.add(UserPage.CustomCourses) },
                        onOpenRooms = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开空闲教室")
                            stack.add(UserPage.Rooms)
                        },
                        onOpenSrun = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开网费")
                            stack.add(UserPage.Srun)
                        },
                        onOpenLibrary = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开图书馆座位")
                            stack.add(UserPage.Library)
                        },
                        onOpenTeacher = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开查教师")
                            stack.add(UserPage.Teacher)
                        },
                        onOpenCourseCatalog = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开课程课表")
                            stack.add(UserPage.CourseCatalog)
                        },
                        onOpenClassCatalog = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开班级课表")
                            stack.add(UserPage.ClassCatalog)
                        },
                        onOpenAbout = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开关于")
                            stack.add(UserPage.About)
                        },
                        onOpenLogin = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开登录")
                            stack.add(UserPage.Login)
                        },
                    )
                    UserPage.Teaching -> TeachingScreen(
                        onOpenCourses = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开课程课表")
                            stack.add(UserPage.CourseCatalog)
                        },
                        onOpenClass = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开班级课表")
                            stack.add(UserPage.ClassCatalog)
                        },
                        onOpenHistory = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开历年课表")
                            stack.add(UserPage.History)
                        },
                        onOpenSyllabus = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开课程大纲")
                            stack.add(UserPage.Syllabus)
                        },
                        onOpenTeacher = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开查教师")
                            stack.add(UserPage.Teacher)
                        },
                        onOpenRooms = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开空闲教室")
                            stack.add(UserPage.Rooms)
                        },
                        onOpenOfferings = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开全校开课")
                            stack.add(UserPage.Offerings)
                        },
                    )
                    UserPage.Exam -> ExamScreen(ui = ui, vm = vm, onOpenDetail = onOpenExamDetail)
                    UserPage.Score -> ScoreScreen(
                        ui = ui,
                        vm = vm,
                        onOpenInsights = {
                            cn.dkarbon.enroute.data.DebugLog.ui("打开成绩细读")
                            stack.add(UserPage.ScoreInsights)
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
                    UserPage.Library -> LibrarySeatsPage()
                    UserPage.Teacher -> cn.dkarbon.enroute.ui.home.TeacherScreen(
                        ui = ui,
                        vm = vm,
                        // 点某位老师 → 压一页「教师详情」（票 08 要求：独立页面，不是浮层）
                        onOpenTeacher = { hit ->
                            vm.openTeacherDetail(hit)
                            stack.add(UserPage.TeacherDetail)
                        },
                    )
                    UserPage.TeacherDetail -> cn.dkarbon.enroute.ui.home.TeacherDetailScreen(ui = ui, vm = vm)
                    UserPage.CourseCatalog -> cn.dkarbon.enroute.ui.home.CourseCatalogScreen(
                        ui = ui,
                        vm = vm,
                        onOpen = { stack.add(UserPage.CatalogSchedule) },
                    )
                    UserPage.ClassCatalog -> cn.dkarbon.enroute.ui.home.ClassCatalogScreen(
                        ui = ui,
                        vm = vm,
                        onOpen = { stack.add(UserPage.CatalogSchedule) },
                    )
                    UserPage.CatalogSchedule -> cn.dkarbon.enroute.ui.home.CatalogScheduleScreen(ui = ui, vm = vm)
                    UserPage.CardSettings -> cn.dkarbon.enroute.ui.settings.CourseCardSettingsScreen(ui = ui, vm = vm)
                    UserPage.Settings -> {
                        // 进设置页先把本机凭据状态读准（票 14）
                        LaunchedEffect(Unit) { vm.refreshCredStatus() }
                        SettingsScreen(
                            ui = ui,
                            vm = vm,
                            onOpenCardSettings = {
                                cn.dkarbon.enroute.data.DebugLog.ui("打开课程表卡片设置")
                                stack.add(UserPage.CardSettings)
                            },
                            onOpenDebug = {
                                cn.dkarbon.enroute.data.DebugLog.ui("打开调试日志")
                                stack.add(UserPage.Debug)
                            },
                            onOpenAbout = {
                                cn.dkarbon.enroute.data.DebugLog.ui("从设置打开关于")
                                stack.add(UserPage.About)
                            },
                        )
                    }
                    UserPage.About -> cn.dkarbon.enroute.ui.about.AboutScreen()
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
                        onDone = { stack.removeAt(stack.lastIndex) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SubHeader(title: String, onBack: () -> Unit) {
    val t = InkTokens.current
    Row(
        Modifier.fillMaxWidth().padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = "返回",
                modifier = Modifier.size(22.dp),
                tint = t.inkSoft,
            )
        }
        Text(title, fontSize = 15.sp, color = t.ink, fontWeight = FontWeight.Medium)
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

    val active = ui.sessionState == SessionState.Active
    val status = MyPageModel.deskStatus(ui.sessionState, ui.homeLoading, ui.cacheUpdatedLabel)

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
                .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 16.dp),
        ) {
            UserIdentityCard(
                state = ui.sessionState,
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
                        value = "查看",
                        missing = false,
                        onClick = onOpenCurriculum,
                    ),
                ),
                expanded = identityExpanded,
                onToggle = { identityExpanded = !identityExpanded },
                onLogin = onOpenLogin,
            )
            if (ui.homeMsg.isNotBlank()) HomeFootNote(ui.homeMsg)

            DeskGroup(
                title = "学业",
                rows = listOf(
                    DeskAction(
                        title = "考试安排",
                        badge = MyPageModel.examRowBadge(ui.sessionState, ui.exams.size, ui.examsLoading),
                        onClick = onOpenExam,
                    ),
                    DeskAction(
                        title = "成绩查询",
                        badge = MyPageModel.scoreRowBadge(ui.sessionState, ui.scores.size, ui.scoresLoading),
                        onClick = onOpenScore,
                    ),
                    DeskAction(title = "培养方案", onClick = onOpenCurriculum),
                ),
            )

            DeskIndexRow(title = "课表与教学", onClick = onOpenTeaching)

            DeskGroup(
                title = "校园",
                rows = listOf(
                    DeskAction(title = "图书馆座位", onClick = onOpenLibrary),
                    DeskAction(title = "校园地图", onClick = onOpenMap),
                    DeskAction(
                        title = "校园网费",
                        badge = MyPageModel.srunBadge(ui.srunLoggedIn, srunBalance),
                        onClick = onOpenSrun,
                    ),
                ),
            )

            DeskGroup(
                title = "本机",
                rows = listOf(
                    DeskAction(title = "自定义课程", badge = customBadge, onClick = onOpenCustom),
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
                    Text(
                        text = "沈农在途 · ${BuildConfig.VERSION_NAME}",
                        color = t.inkFaint,
                        fontFamily = NumericFont,
                        fontSize = 9.5.sp,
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
            .padding(start = 19.dp, end = 12.dp, top = 2.dp)
            .height(46.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "我的",
            color = t.ink,
            fontFamily = DeskSerifFont,
            fontSize = 27.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.06.em,
            maxLines = 1,
        )
        Spacer(Modifier.width(8.dp))
        Row(
            modifier = Modifier.weight(1f).padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusDot(status.dot)
            Spacer(Modifier.width(5.dp))
            Text(
                text = status.main,
                color = t.inkSoft,
                fontSize = 10.4.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (status.sub.isNotBlank()) {
                Text(
                    text = "·",
                    color = t.inkFaint.copy(alpha = 0.55f),
                    fontSize = 10.4.sp,
                    modifier = Modifier.padding(horizontal = 3.dp),
                )
                Text(
                    text = status.sub,
                    color = t.inkFaint,
                    fontSize = 10.4.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        DeskIconButton(onClick = onRefresh) {
            RefreshGlyph(spinning = refreshing)
        }
        Spacer(Modifier.width(2.dp))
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
        MyPageModel.DeskDot.On -> Box(Modifier.size(5.dp).clip(CircleShape).background(t.brick))
        MyPageModel.DeskDot.Off -> Box(
            Modifier.size(5.dp).clip(CircleShape).background(t.inkFaint.copy(alpha = 0.55f)),
        )
        MyPageModel.DeskDot.Warn -> Box(
            Modifier.size(6.dp).clip(CircleShape).border(1.4.dp, t.brick, CircleShape),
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

/** 页眉图标按钮：36dp 的透明圆，按下缩一点并垫一层 cardAlt，没有水波纹。 */
@Composable
private fun DeskIconButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    val t = InkTokens.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.92f else 1f, label = "deskIconPress")
    Box(
        modifier = Modifier
            .size(36.dp)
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
    // 标签与内容共用一个可保存的 PagerState：点标签滚动到对应页，手势拖动也会同步标签。
    val pager = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        DeskTabs(
            selected = pager.currentPage,
            indicatorPosition = pager.currentPage + pager.currentPageOffsetFraction,
            isScrolling = pager.isScrollInProgress,
            onSelect = { page -> scope.launch { pager.animateScrollToPage(page) } },
        )
        HorizontalPager(
            state = pager,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { which ->
            val t = InkTokens.current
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
                    .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 24.dp),
            ) {
                tools.forEachIndexed { index, tool ->
                    if (index > 0) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 3.dp)
                                .height(1.dp)
                                .background(t.rule.copy(alpha = 0.25f)),
                        )
                    }
                    TeachingToolRow(
                        number = (index + 1).toString().padStart(2, '0'),
                        label = tool.first,
                        onClick = tool.second,
                    )
                }
            }
        }
    }
}

@Composable
private fun DeskTabs(
    selected: Int,
    indicatorPosition: Float,
    isScrolling: Boolean,
    onSelect: (Int) -> Unit,
) {
    val t = InkTokens.current
    val target = indicatorPosition.coerceIn(0f, 1f)
    val animatedSlide by animateFloatAsState(
        targetValue = target,
        animationSpec = tween(300, easing = FastOutSlowInEasing),
        label = "deskTabSlide",
    )
    // 手指拖动或翻页动画进行时直接跟位置，避免下划线追着动画慢半拍；静止后仍保留缓动。
    val slide = if (isScrolling) target else animatedSlide
    var fullWidth by remember { mutableIntStateOf(0) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 22.dp, top = 4.dp)
            .height(45.dp)
            .onSizeChanged { fullWidth = it.width },
    ) {
        Row(Modifier.fillMaxSize()) {
            DeskTabLabel("课表查询", selected = selected == 0, onClick = { onSelect(0) })
            DeskTabLabel("教学资源", selected = selected == 1, onClick = { onSelect(1) })
        }
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .height(1.dp)
                .background(t.rule.copy(alpha = 0.25f)),
        )
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.5f)
                .height(2.5.dp)
                .graphicsLayer { translationX = slide * fullWidth / 2f }
                .background(t.brick),
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.DeskTabLabel(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val t = InkTokens.current
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) t.ink else t.inkFaint,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            letterSpacing = 0.06.em,
            maxLines = 1,
        )
    }
}

@Composable
private fun TeachingToolRow(number: String, label: String, onClick: () -> Unit) {
    val t = InkTokens.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(61.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (pressed) t.cardAlt else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(start = 3.dp, end = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = number,
            color = t.brick,
            fontFamily = NumericFont,
            fontSize = 10.5.sp,
            letterSpacing = 0.04.em,
            modifier = Modifier.width(24.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            color = t.ink,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.04.em,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = DeskGlyphs.ChevronRight,
            contentDescription = null,
            tint = t.inkFaint,
            modifier = Modifier.size(15.dp),
        )
    }
}
