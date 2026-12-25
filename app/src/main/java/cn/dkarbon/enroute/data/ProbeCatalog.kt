package cn.dkarbon.enroute.data

/**
 * 接口诊断要探的 17 个请求 —— 一条一个请求，一条对应一把锁。
 *
 * 为什么是这 17 条：只探「App 真的依赖 / 已实测确认只读」的接口。凡是 `data/` 层为了页面
 * 能跑起来必须请求到的地址，都在这里；教务里我们从不调用（选课、退课、
 * 报名、评教）的入口不探。
 *
 * 地址与实测口径见 `docs/URP-学生端接口清单.md`（2026-11-14 取样）；
 * 2026-12-24 新增的 3 条只读接口（培养完成情况 / 全量指导性教学计划 / 在线大纲）
 * 见 `docs/URP-课程大纲与培养方案完成情况实测-2026-12-24.md`：
 * - `planCompletion.index`：GET，服务端渲染 HTML（未评教会返回无权访问页）；
 * - `plan.all`：POST 查询表单 `fajhh=<方案计划号>&showMode=all`（**只读查询**，不保存任何内容），
 *   复用 `plan.index` 页面里抠出的 token 与方案号；旧的 `plan.detail`（`showMode=enrolled`）保留；
 * - `syllabus.show`：GET，固定课程号 `901040302` 的 HTML 大纲样本（`dgFlag` 为「（无）」时
 *   服务端仍返回该课真实大纲；需有效 URP 会话，不写库）。
 *
 * [expectJson] 为 false 的是**服务端渲染 HTML / 页面片段**（学籍、两份课表、考试页、成绩首页、
 * 培养方案页、培养完成情况、在线大纲、空闲教室），本来就不返回 JSON，不能拿 JSON 当通过标准。
 * 其余为 JSON 数据口（含 `plan.detail` / `plan.all` 两个 POST 只读查询）。
 */
data class ProbeSpec(
    val id: String,
    val label: String,
    /** 展示用地址；含 `<token>` 的是运行时才拿得到的路径 */
    val path: String,
    val expectJson: Boolean,
)

object ProbeCatalog {

    /** 运行时才确定的路径片段占位符 */
    const val TOKEN = "<token>"

    /**
     * 顺序即探测顺序，不能随便调：带 [TOKEN] 的几条依赖前面某条先拿到 token。
     * 相邻两层：成绩首页 → 成绩数据 / 全部及格；培养方案页 → 方案明细（已修读 / 全部）。
     */
    val specs: List<ProbeSpec> = listOf(
        ProbeSpec("roll.info", "学籍信息", "/student/rollManagement/rollInfo/index", false),
        ProbeSpec("timetable.now", "本学期课表", "/student/courseSelect/thisSemesterCurriculum/index", false),
        ProbeSpec("timetable.history", "历年课表", "/student/courseSelect/calendarSemesterCurriculum/index", false),
        ProbeSpec("exam.index", "考试页", "/student/examinationManagement/examPlan/index", false),
        ProbeSpec("exam.detail", "考试明细", "/student/examinationManagement/examPlan/detail", true),
        ProbeSpec("score.index", "成绩首页", "/student/integratedQuery/scoreQuery/allTermScores/index", false),
        ProbeSpec(
            "score.data", "成绩数据",
            "/student/integratedQuery/scoreQuery/$TOKEN/allTermScores/data", true,
        ),
        ProbeSpec(
            "score.pass", "全部及格成绩",
            "/student/integratedQuery/scoreQuery/$TOKEN/allPassingScores/callback", true,
        ),
        ProbeSpec(
            "plan.index", "培养方案页",
            "/student/integratedQuery/instructionPlanQuery/detail/index", false,
        ),
        ProbeSpec(
            "plan.detail", "培养方案明细（已修读）",
            "/student/integratedQuery/instructionPlanQuery/$TOKEN/detail/callback", true,
        ),
        ProbeSpec(
            "plan.all", "培养方案明细（全部·含未修）",
            "/student/integratedQuery/instructionPlanQuery/$TOKEN/detail/callback", true,
        ),
        ProbeSpec(
            "planCompletion.index", "培养方案完成情况",
            "/student/integratedQuery/planCompletion/index", false,
        ),
        ProbeSpec(
            "syllabus.show", "在线课程大纲（只读样本）",
            "/student/courseSelect/calendarSemesterCurriculum/syllabus_show?kch=901040302&lx=dg", false,
        ),
        ProbeSpec(
            "teacher.search", "教师课表检索",
            "/student/teachingResources/teacherCurriculum/search", true,
        ),
        ProbeSpec(
            "room.campus", "教室·校区",
            "/student/teachingResources/freeClassroom/queryCodeCampusList", true,
        ),
        ProbeSpec(
            "room.building", "教室·楼栋",
            "/student/teachingResources/freeClassroom/queryCodeTeaBuildingList?&xqh=001", true,
        ),
        ProbeSpec(
            "room.free", "空闲教室",
            "/student/teachingResources/freeClassroom/today/11?dayplus=0", false,
        ),
    )

    /** 这一条算不算通过。HTML 接口只要求「200 且有内容」 */
    fun ok(spec: ProbeSpec, r: ProbeResult): Boolean {
        if (r.status !in 200..299) return false
        return if (spec.expectJson) r.looksLikeJson else r.bytes > 0
    }

    /**
     * 服务器**明确拒绝**这次请求（403 / 412 / 429）。
     *
     * 与「连不上」「没登录」是三种完全不同的事，界面必须分开说，
     * 不能笼统写成「失败」——那等于把"对方说了不"和"我们没问到"混成一锅。
     */
    fun refused(status: Int): Boolean = status == 403 || status == 412 || status == 429

    /** 行内那行小字：「200 · 1.2 KB」/「— · 超时」 */
    fun metaLine(r: ProbeResult?): String {
        if (r == null) return "…"
        if (r.status <= 0) return "— · 失败"
        // 3xx 是教务把人踢回登录页：不是接口坏了，是没带有效会话。
        // 报「0 B」等于什么都没说，报「未登录」才是实话。
        if (r.status in 300..399) return "${r.status} · 未登录"
        return "${r.status} · ${formatBytes(r.bytes)}"
    }

    fun formatBytes(n: Int): String = when {
        n <= 0 -> "0 B"
        n < 1024 -> "$n B"
        n < 1024 * 10 -> String.format(java.util.Locale.US, "%.1f KB", n / 1024.0)
        else -> "${n / 1024} KB"
    }
}

