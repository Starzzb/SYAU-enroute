package cn.dkarbon.enroute.ui

import cn.dkarbon.enroute.data.ExamItem
import cn.dkarbon.enroute.data.HistorySemesters
import cn.dkarbon.enroute.data.ProbeResult
import cn.dkarbon.enroute.data.ScoreItem
import cn.dkarbon.enroute.data.SessionState
import cn.dkarbon.enroute.data.Timetable
import cn.dkarbon.enroute.data.UrpOnlineSyllabus
import cn.dkarbon.enroute.data.UrpHomeApi.BuildingOption
import cn.dkarbon.enroute.data.UrpHomeApi.ClassHit
import cn.dkarbon.enroute.data.UrpHomeApi.CourseHit
import cn.dkarbon.enroute.data.UrpHomeApi.CampusOption
import cn.dkarbon.enroute.data.UrpHomeApi.ClassroomInfo
import cn.dkarbon.enroute.data.UrpHomeApi.CreditProgress
import cn.dkarbon.enroute.data.UrpHomeApi.FreeRooms
import cn.dkarbon.enroute.data.UrpHomeApi.ScoreStats
import cn.dkarbon.enroute.data.UrpHomeApi.StudentProfile
import cn.dkarbon.enroute.data.UrpHomeApi.TeacherHit
import cn.dkarbon.enroute.data.UrpHomeApi.TeacherSchedule
import cn.dkarbon.enroute.data.curriculum.CurriculumPlan
import cn.dkarbon.enroute.data.curriculum.PlanIndex
import cn.dkarbon.enroute.data.curriculum.PlanIndexEntry
import cn.dkarbon.enroute.data.curriculum.SyllabusCacheMeta
import cn.dkarbon.enroute.data.curriculum.SyllabusCacheState
import cn.dkarbon.enroute.data.faculty.FacultyInfo
import cn.dkarbon.enroute.data.map.MapEdits
import cn.dkarbon.enroute.data.map.MapPackage

/**
 * 界面状态（单一来源）。
 *
 * 名字特意保持 `AppState` 而不是 `UiState`：这个 App 只有课表一件事，
 * 考试/成绩是它的延伸，全部往这里加字段，不要搞多个 state 流互相打架。
 */
data class AppState(
    // ── 课表 ──
    val timetable: Timetable? = null,
    /**
     * 冷启动「本机课表 + 本机登录态」磁盘恢复是否已完成（2026-12-25 修首帧闪现登录页）。
     *
     * ViewModel 构造完成到 `store.load()` / `sessionStore.restore()` 读完之间有一段异步空窗；
     * 若直接拿默认值 `timetable=null` + `sessionState=None` 渲染，会先画登录表单/登录门禁卡，
     * 几百毫秒后数据恢复出来又切回课表/个人卡（用户看到的「第一下闪登录页」）。
     * 恢复完成前界面只画同尺寸素底占位，恢复结束再按真实状态决定显示课表还是登录。
     */
    val localRestoreDone: Boolean = false,
    val timetableLoading: Boolean = false,
    /** 导入/抓取的结果提示（显示在导入面板里，不弹窗） */
    val timetableMsg: String = "",
    /** 当前查看第几周；-1 = 用学期起止日估算 */
    val timetableWeek: Int = -1,

    // ── 会话（cookie 加密存档，冷启动恢复并验活；见 data/SessionStore）──
    /**
     * 登录态三态（票 04）：未登录 / 已登录（会话有效）/ 已登录但会话已过期。
     *
     * 以前这里是布尔 `loggedIn`，分不清「从没登录」和「登过但过期」，
     * 两种情况在界面上都是「暂缺」，学生只能靠重登碰运气。
     */
    val sessionState: SessionState = SessionState.None,
    /**
     * 恢复/验活的一句说明（空串 = 没什么要说的）。
     * 典型取值见 [cn.dkarbon.enroute.ui.SessionText]，只做展示，不参与任何判断。
     */
    val sessionCheckMsg: String = "",
    /** 登录用户姓名（从门户页「欢迎您，XXX」解析，可能为空） */
    val userName: String = "",

    // ── 静默续期（票 14）──
    /** 是否允许本机加密保存凭据（自动续期）；首次刷新前先按默认开启展示 */
    val credEnabled: Boolean = true,
    /** 设置页那一行状态（**不含任何凭据内容**） */
    val credStatus: String = "",
    /** Whether encrypted credential material currently exists on this device (not a validity claim). */
    val credSaved: Boolean = false,
    /** Verified credential update overlay; entered only on explicit user action. */
    val credUpdateVisible: Boolean = false,
    val credUpdateBusy: Boolean = false,
    val credUpdateMsg: String = "",
    /** 首次登录成功后的一次性说明卡 */
    val credPromptVisible: Boolean = false,
    /** 自动续期正在进行（SessionText 的「续期中…」） */
    val reloginRunning: Boolean = false,
    /** 续期结果一句话（成功不留痕，失败要说人话） */
    val reloginMsg: String = "",

    // ── 考试 ──
    val exams: List<ExamItem> = emptyList(),
    val examsLoading: Boolean = false,
    val examsMsg: String = "",
    /** 考试数据的上次成功抓取时刻（epoch ms；0 = 从没抓过，页顶据此标「数据取自 …」） */
    val examsFetchedAt: Long = 0L,

    // ── 成绩 ──
    val scores: List<ScoreItem> = emptyList(),
    val scoresLoading: Boolean = false,
    val scoresMsg: String = "",
    /** 成绩明细的上次成功抓取时刻（epoch ms；0 = 从没抓过） */
    val scoresFetchedAt: Long = 0L,

    // ── 诊断（仅 debug 面板用）──
    val probe: List<ProbeResult> = emptyList(),
    val probing: Boolean = false,
    val probeMsg: String = "",

    // ── 学业主页（2026-11-13 接入的四支接口）──
    /** 学籍身份（学号/姓名/院系/专业/层次…） */
    val profile: StudentProfile = StudentProfile(),
    /** 培养方案学分进度（学校端算好的需修/已得/门数） */
    val credit: CreditProgress = CreditProgress(),
    /** 成绩统计（按学校绩点加权 + 通过门数） */
    val scoreStats: ScoreStats = ScoreStats(),
    val homeLoading: Boolean = false,
    val homeMsg: String = "",
    /**
     * 教务整页「无权访问」门闩：true = 本学期教学评估没做完，学分进度 / 成绩统计拿不到。
     *
     * 2026-12-23 实测：这两个页面回 HTTP 200 + 一整页 `<title>无权访问</title>` 菜单壳，
     * 不是登录过期也不是网络故障。界面据此给「去浏览器完成教学评估」的出口，自动补抓不再白打。
     */
    val homeEvalBlocked: Boolean = false,
    /**
     * 「更新于：身份 3 天前 · 绩点 2 小时前」这类小字（票 24 的三档缓存）。
     *
     * 空串 = 本机还没有任何教务缓存（**不显示假时间**）。
     * 用途：显示的是缓存时，用户能一眼看出「这是多会儿的数据」——
     * 这正是「失败不覆盖旧值」那条纪律的配套：给旧数据，就必须标出它的年纪。
     */
    val cacheUpdatedLabel: String = "",
    /** 学分进度 + 绩点（每日档）的上次成功抓取时刻（epoch ms；0 = 从没抓过，页顶「数据取自 …」用） */
    val homeDailyFetchedAt: Long = 0L,

    // ── 空闲教室 ──
    val campuses: List<CampusOption> = emptyList(),
    val buildings: List<BuildingOption> = emptyList(),
    val freeRooms: FreeRooms = FreeRooms(
        issue = cn.dkarbon.enroute.data.UrpHomeApi.FreeRoomsIssue.NOT_QUERIED,
    ),
    val roomsLoading: Boolean = false,
    val roomsMsg: String = "",
    /** 当前选中的校区号（空 = 还没选/没拿到列表） */
    val roomsCampusNo: String = "",
    /** 当前选中的教学楼号 */
    val roomsBuildingNo: String = "",
    /** 校区/教学楼列表的上次成功抓取时刻（epoch ms；0 = 从没抓过，页顶据此标「数据取自 …」） */
    val roomsListsFetchedAt: Long = 0L,
    /** 当前查看的节次 1..12；0 表示"按现在时间自动取" */
    val roomsSession: Int = 0,
    /** 0 今天 / 1 明天 / 2 后天 */
    val roomsDayPlus: Int = 0,

    // ── 学业细览（2026-12-20 新增只读接口：培养完成 / 细分成绩 / 全校开课）──
    /** 与旧 [credit] / [scores] 各自独立；换账号、清数据时整份重置。 */
    val insights: AcademicInsightsState = AcademicInsightsState(),

    // ── 教室详情（票 03：从空闲教室下钻）──
    /** 打开中的教室房号；空串 = 浮层关着 */
    val roomDetailRoom: String = "",
    val roomDetailLoading: Boolean = false,
    /** 检索到的教室档案；null = 没查到（原因见 roomDetailMsg） */
    val roomDetailInfo: ClassroomInfo? = null,
    /** 一句话状态：查询中 / 没查到（含覆盖面）/ 会话失效… */
    val roomDetailMsg: String = "",
    /** 服务器说这个学期一共有多少间教室（交代检索覆盖面） */
    val roomDetailTotal: Int = 0,
    /** 这次实际翻了多少条 */
    val roomDetailScanned: Int = 0,

    // ── 查教师 ──
    val teachers: List<TeacherHit> = emptyList(),
    val teacherQuery: String = "",
    val teacherLoading: Boolean = false,
    val teacherMsg: String = "",

    // ── 教师详情（票 08：新开页，课表 + 官网公开资料）──
    /** 打开中的教师工号；空串 = 没打开详情页 */
    val teacherDetailNo: String = "",
    val teacherDetailName: String = "",
    val teacherDetailDept: String = "",
    val teacherDetailTitle: String = "",
    val teacherDetailSex: String = "",
    /** 详情页对应的学期号（`2026-2027-1-1`），显示与回执都用它 */
    val teacherDetailTerm: String = "",
    val teacherScheduleLoading: Boolean = false,
    /** TA 这学期的课表（空 = 没排课或没拿到，差别看 [teacherScheduleMsg]） */
    val teacherSchedule: TeacherSchedule = TeacherSchedule(),
    /** 课表块状态：`""` 正常 / 「这位老师本学期没排课」/ 登录态或网络提示 */
    val teacherScheduleMsg: String = "",
    val facultyLoading: Boolean = false,
    /** 官网公开资料（null = 没抓到，原因看 [facultyMsg]） */
    val facultyInfo: FacultyInfo? = null,
    val facultyMsg: String = "",
    /** 展示的是旧缓存（刷新失败，要标日期） */
    val facultyStale: Boolean = false,
    /** 官网同名候选原文地址（不替用户猜） */
    val facultyCandidates: List<String> = emptyList(),

    // ── 课程课表（教学资源 → 课程检索）──
    val courseQuery: String = "",
    val courseLoading: Boolean = false,
    /** 一句话状态：搜索中 / 没搜到 / 未登录… */
    val courseMsg: String = "",
    val courseHits: List<CourseHit> = emptyList(),
    /** 学期内一共多少门（服务器 totalCount，用来说明覆盖面） */
    val courseTotal: Int = 0,

    // ── 班级课表（教学资源 → 班级检索）──
    val classQuery: String = "",
    val classLoading: Boolean = false,
    val classMsg: String = "",
    val classHits: List<ClassHit> = emptyList(),
    val classTotal: Int = 0,

    // ── 课表详情（课程 / 班级共用一屏）──
    /** 详情页大标题（课名 / 班级名）；空串 = 没打开 */
    val catalogTitle: String = "",
    /** 副标题：课程号-序号 · 教师 / 学院 · 年级 —— 由 VM 拼好，UI 不再拼字符串 */
    val catalogSubtitle: String = "",
    val catalogLoading: Boolean = false,
    val catalogMsg: String = "",
    val catalogSchedule: TeacherSchedule = TeacherSchedule(),
    /** 打开的是哪一种（刷新时按它重发）：course / class */
    val catalogKind: String = "",
    /** 刷新用的键：课程 `学期|课程号|课序号`，班级 `方案号|班名` */
    val catalogKey: String = "",

    // ── 教室课表（空闲教室浮层内）──
    val roomScheduleLoading: Boolean = false,
    val roomSchedule: TeacherSchedule = TeacherSchedule(),
    val roomScheduleMsg: String = "",

    // ── 培养方案（票 09：内置资产，离线）──
    /** 资产索引（年份 → 专业条目） */
    val planIndex: PlanIndex? = null,
    /** 当前方案版本年份（`2024` / `2025`） */
    val planYear: String = "",
    /** 当前专业名 */
    val planMajor: String = "",
    /** 同一年同一专业可能有多条（普通班/实验班），这里是候选 */
    val planEntries: List<PlanIndexEntry> = emptyList(),
    /** 当前选中的条目（决定读哪个资产文件） */
    val planEntryId: String = "",
    /** 解析好的方案；null = 还没选/没读到 */
    val plan: CurriculumPlan? = null,
    val planLoading: Boolean = false,
    /** 一句话状态：加载中 / 没读到 / 定位不到专业请手动选 */
    val planMsg: String = "",

    // ── 课程大纲（2026-12-25 起在线按需缓存：只缓存本人课程）──
    /** 本机缓存索引（dg + ywdg；meta.json 的内存镜像） */
    val syllabusCache: List<SyllabusCacheMeta> = emptyList(),
    /** 搜索框内容（只在本机已缓存大纲里检索，不查内置全集） */
    val syllabusQuery: String = "",
    /** 过滤后的中文大纲列表（缓存页/搜索页共用） */
    val syllabusList: List<SyllabusCacheMeta> = emptyList(),
    val syllabusCacheLoading: Boolean = false,
    /** 缓存索引读取失败等提示；失败时保留旧列表（syllabusCache）不清空 */
    val syllabusCacheMsg: String = "",
    /** 后台批量同步（登录成功尾部触发，非阻塞） */
    val syllabusSyncRunning: Boolean = false,
    val syllabusSyncDone: Int = 0,
    val syllabusSyncTotal: Int = 0,
    /** 同步状态一句话：整理课程清单 / 正在下载 x/y / 已停止（可续传）/ 完成汇总 */
    val syllabusSyncMsg: String = "",
    /** 打开中的大纲（课程号；空 = 整页关着；「…」= 打开中尚未知课程号） */
    val syllabusOpenId: String = "",
    /** 当前打开大纲的课程号 / 课程名 / 语言（dg 或 ywdg） */
    val syllabusOpenKch: String = "",
    val syllabusOpenName: String = "",
    val syllabusOpenLang: String = "dg",
    /** 当前语言的大纲正文；只有 READY 时非空 */
    val syllabusDetail: UrpOnlineSyllabus? = null,
    /** 当前打开的大纲状态：READY / MISSING_ON_SERVER / FAILED / DOWNLOADING / NOT_CACHED */
    val syllabusDetailState: SyllabusCacheState = SyllabusCacheState.NOT_CACHED,
    val syllabusDetailLoading: Boolean = false,
    /** 一句话：正在读取/下载 / 教务未填写 / 下载失败 / 刷新失败但保留旧缓存 */
    val syllabusDetailMsg: String = "",
    /** 这份大纲成功取得或明确未填写的时间（epoch ms；0 = 没取到过） */
    val syllabusDetailFetchedAt: Long = 0L,
    /** 来源（`urp_syllabus_show`） */
    val syllabusDetailSource: String = "",

    // ── 历年课表（票 11）──
    /** 服务器给的学期候选（最近 5 个，含当前；不写死） */
    val historyTerms: List<HistorySemesters.Option> = emptyList(),
    /** 当前查看的学期号（`2024-2025-1-1`） */
    val historyPlanCode: String = "",
    val historyTimetable: Timetable? = null,
    val historyLoading: Boolean = false,
    /** 一句话状态：没登录 / 该学期没排课 / 网络失败 */
    val historyMsg: String = "",
    /** 这次是从本地缓存读出来的 */
    val historyFromCache: Boolean = false,
    /** 缓存抓取时间（ISO），界面标「抓于 MM-DD」 */
    val historyFetchedAt: String = "",

    // ── 校园地图（票 12）──
    /** 读进来的地图包（外部文件包优先，坏了回退内置） */
    val mapPackage: MapPackage? = null,
    val mapLoading: Boolean = false,
    /** 加载状态/回退提示（external 坏 → 回退内置时必须显示） */
    val mapMsg: String = "",
    /** 用户标注（edits.json 的内存镜像；改一次存一次） */
    val mapEdits: MapEdits = MapEdits(),
    /** 当前选中的要素 id；空 = 没选 */
    val mapSelectedId: String = "",
    /** 换图后在新版里找不到的标注 id（绝不静默丢弃） */
    val mapOrphans: List<String> = emptyList(),
    /** 服务器共享数据集缓存的 rev（每次拉新后 +变化触发界面刷新） */
    val mapDatasetRev: Long = 0L,
    /** 导出结果的一句话 */
    val mapExportMsg: String = "",
    val mapExportGeoJson: String = "",
    val mapExportCsv: String = "",
    val mapExportGeoName: String = "",
    val mapExportCsvName: String = "",

    // ── 设置 ──
    /** 主题模式：0 跟随系统 / 1 浅色 / 2 深色 */
    val themeMode: Int = 0,
    /** 视觉风格：0 硬朗农业 / 2 校报头版（1 学院纸本已下线，仅做老数据回落）；与 themeMode 正交 */
    val styleSet: Int = 0,
    /** 格线浓度档 0..7（默认 6 = 现状）；取值表见 InkLevel */
    val ruleLevel: Int = 6,
    /** 底纹浓度档 0..9（默认 6 = 现状）；取值表见 InkLevel */
    val texLevel: Int = 6,

    // ── 课表卡片（m39）──
    // 把 m34 拔掉入口后仍留在代码里的那两套课表主体接回设置页。
    // 全部默认 = 今天的行为，老用户升级视觉零变化。

    /** 版式：0 = 侵蚀纸卡 / 1 = 账页格 */
    val ttCardLayout: Int = 0,
    /** 底色来源：0 = 四色系 / 1 = 单墨 / 2 = 无色 */
    val ttCardTint: Int = 0,
    val ttCardSpine: Boolean = true,
    val ttCardErode: Boolean = true,
    val ttCardGhost: Boolean = true,
    val ttCardFood: Boolean = true,
    val ttCardNowRing: Boolean = true,
    /** 课表底纸色预设：0 默认 / 1 暖白 / 2 雾青 / 3 赭石 */
    val ttCardPaperTint: Int = 0,
    /**
     * 卡片设置页的抽屉是否开着。
     *
     * 抽屉要从底部升起、盖住的正是根布局的 tab bar —— 而 tab bar 属于外层 Scaffold，
     * 在页面自己的 Box 里叠多少层都压不过它。所以抽屉打开时让底栏让位（与大纲详情同一套做法），
     * 关掉再回来。只在卡片设置页里为 true。
     */
    val ttDrawerOpen: Boolean = false,
    // ── 课表槽位化（m41）──
    /** 选中的预设下标（默认 = 农事） */
    val ttPreset: Int = cn.dkarbon.enroute.ui.timetable.TtDefaultPresetIndex,
    /** 覆盖位：-1 跟随预设（顺序同 TtOverrides） */
    val ttOvShape: Int = -1,
    val ttOvDecor: Int = -1,
    val ttOvMeta: Int = -1,
    val ttOvBadge: Int = -1,
    val ttOvErosion: Int = -1,
    val ttOvMotion: Int = -1,
    val ttOvTone: Int = -1,
    val ttOvHeader: Int = -1,
    val ttOvGrid: Int = -1,
    val ttOvBackdrop: Int = -1,
    val ttOvBgMotion: Int = -1,
    /** 背景图形：0 不显示 / 1 超立方体 / 2 利萨茹结 / 3 环面纽结 / 4 莫比乌斯带 / 5 球面谐波 / 6 洛伦兹；-1 跟随预设 */
    val ttOvTess: Int = -1,
    /** 驱动方式：0 自播放 / 1 手势 / 2 反向双转 / 3 定格 / 4 正交投影 / 5 陀螺仪；-1 跟随预设 */
    val ttOvTessMode: Int = -1,
    /** 轨迹点：0 尾迹 / 1 尾迹+环 / 2 等距 / 3 无；-1 跟随预设 */
    val ttOvTrail: Int = -1,
    /** 浓淡：0 淡 / 1 中 / 2 浓；-1 跟随预设 */
    val ttOvDensity: Int = -1,
    /** 卡面质地（m64）：0 无 / 1 点阵 / 2 细格 / 3 斜纹 / 4 纸纤维；-1 跟随预设 */
    val ttOvTex: Int = -1,
    /** 已保存的外部预设码（空串 = 未保存） */
    val customTtPresetCode: String = "",
    /** 取色来源：0 固定农业色板 / 1 跟随壁纸取色（仅 Android 12+ 生效）/ 2 自定义配色 */
    val colorSource: Int = 0,
    /** 自定义配色的四个槽（票 25）：浅色/深色各自独立，0 = 该槽未设置 */
    val customPalette: cn.dkarbon.enroute.ui.theme.CustomPalette =
        cn.dkarbon.enroute.ui.theme.CustomPalette.NONE,

    // ── 调试日志（票 20）──
    /** 是否保存日志到本机（开关状态） */
    val debugFileEnabled: Boolean = true,
    /** 「已占用 412KB · 保留 7 天」 */
    val debugFileUsage: String = "",

    // ── 自定义课程（票 19）──
    /** 本机存的自定义课程（只存本机，不上传） */
    val customCourses: List<cn.dkarbon.enroute.data.custom.CustomCourse> = emptyList(),
    /** 正在编辑的那门（null = 不在编辑页） */
    val customEditing: cn.dkarbon.enroute.data.custom.CustomCourse? = null,
    /** 编辑页是否打开 */
    val customEditorOpen: Boolean = false,
    /** 编辑页/列表的一句话提示 */
    val customMsg: String = "",
    /** 上课提醒总开关（默认开） */
    val remindersEnabled: Boolean = true,

    /** 「清除所有数据」的结果说明（只在设置页显示一次） */
    val wipeMsg: String = "",

    /** 一次性提示（toast），消费后清空 */
    val toast: String? = null,

    // ── 网费（深澜，2026-12-01）──────────────────────────────
    //
    // 和教务那套完全独立：深澜用 `a.syau.edu.cn:8800` 的账号密码 + 验证码，
    // 不是 CAS。会话只活 26–31 分钟（实测），所以这里所有「有没有数据」
    // 的判断都要陪一个 `srunFetchedAt`，让用户看见数据是几时的。

    /** 是否已登录深澜（只表示本机有 cookie，不代表还有效） */
    val srunLoggedIn: Boolean = false,

    /** 登录状态一句话：未登录 / 登录中 / 已登录 / 登录已过期 */
    val srunLoginMsg: String = "",

    /** 登录中（取验证码 / 提交中） */
    val srunLoggingIn: Boolean = false,

    /**
     * 本机有可复用的凭据（与教务登录共用一套 `CredentialStore`）。
     *
     * 为 true 时登录卡只显示验证码输入 —— 学号密码不用再敲一遍。
     */
    val srunCredAvailable: Boolean = false,

    /** 正在用本机凭据自动登录（此时验证码输入框暂不可用） */
    val srunAutoLogging: Boolean = false,

    /**
     * 当前验证码图片（PNG 字节）。
     *
     * 深澜的验证码是**四位数字**，90×34，噪点很轻。这里不 OCR ——
     * 直接画给用户看，让用户手输。OCR 属于绕过，而这是正常登录流程的一部分。
     */
    val srunCaptcha: ByteArray? = null,

    /** 首页（用户信息 + 在线设备 + 产品）；null = 还没抓过 */
    val srunHome: cn.dkarbon.enroute.data.srun.SrunHome? = null,

    /** 结算清单（**流量在这里**）最近一页 */
    val srunSettlements: List<cn.dkarbon.enroute.data.srun.SrunSettlement> = emptyList(),

    /** 上网明细最近一页 */
    val srunDetails: List<cn.dkarbon.enroute.data.srun.SrunDetailLog> = emptyList(),

    /** 缴费记录最近一页 */
    val srunPayments: List<cn.dkarbon.enroute.data.srun.SrunPayment> = emptyList(),

    /** 认证失败日志 */
    val srunAuthLogs: List<cn.dkarbon.enroute.data.srun.SrunAuthLog> = emptyList(),

    /** 产品转移历史 */
    val srunProductChanges: List<cn.dkarbon.enroute.data.srun.SrunProductChange> = emptyList(),

    /** 多运营商绑定 */
    val srunCarriers: List<cn.dkarbon.enroute.data.srun.SrunCarrier> = emptyList(),

    /** MAC 绑定 */
    val srunMacBinds: List<cn.dkarbon.enroute.data.srun.SrunMacBind> = emptyList(),

    /** 无感知认证 */
    val srunMacAuths: List<cn.dkarbon.enroute.data.srun.SrunMacAuth> = emptyList(),

    /** 结算清单总条数（-1 = 没取到） */
    val srunSettleTotal: Int = -1,

    /** 上网明细总条数（-1 = 没取到） */
    val srunDetailTotal: Int = -1,

    val srunLoading: Boolean = false,

    /** 一句话状态：抓取失败的原因 / 会话已过期 */
    val srunMsg: String = "",

    /** 上次成功抓取时刻（epoch ms；0 = 从没抓过）。会话只活半小时，这个必须显示。 */
    val srunFetchedAt: Long = 0L,
    /** 上次成功读取的本机只读快照：退出登录后仍保留显示，重新登录成功会覆盖 */
    val srunSnapshot: cn.dkarbon.enroute.data.srun.SrunSnapshot? = null,

) {
    /**
     * 有可用的会话 = 已登录且没被判过期。
     *
     * 保留这个名字是为了不动考试/成绩/空闲教室等已在用的调用点；
     * 新代码请直接看 [sessionState]，别再用布尔（那就是票 04 要消灭的歧义）。
     */
    val loggedIn: Boolean get() = sessionState == SessionState.Active
}

