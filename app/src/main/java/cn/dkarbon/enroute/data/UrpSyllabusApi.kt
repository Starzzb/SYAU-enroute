package cn.dkarbon.enroute.data

import cn.dkarbon.enroute.data.curriculum.SyllabusCourseRef
import cn.dkarbon.enroute.data.curriculum.normalizeSyllabusCourseNo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder

/**
 * 课程在线大纲 + 全量指导性教学计划的只读抓取（2026-12-25 落地）。
 *
 * 全部复用既有会话请求栈：
 * - [UrpHomeApi.get] / [UrpHomeApi.postForm]：统一走 [UrpHeaders]、[UrpThrottle]、cookie、
 *   超时（连接 12s / 读取 20s）与跳转识别；返回非 2xx / 登录页 / 无权限页会抛既有异常，
 *   由 `TimetableViewModel.withRenew` 决定是否用只读请求重放一次。
 * - `syllabus_show` 实测请求形态（2026-12-24，见 docs/URP-课程大纲与培养方案完成情况实测-2026-12-24.md）：
 *   `GET /student/courseSelect/calendarSemesterCurriculum/syllabus_show?kch=<课程号>&lx=<dg|ywdg>`，
 *   网页端 `toClickInfo` 直接 `modal.remote` 这个 URL；**该 URL 没有一次性 token**，不要凭空造一个。
 * - `instructionPlanQuery` 才有一次性 token：先 GET 页面，用 [UrpHomeApi.PLAN_TOKEN_RE] /
 *   [UrpHomeApi.PLAN_FAJHH_RE] 抠 `token` 与 `fajhh`，再 POST callback（`showMode=all` 才包含暂未修读）。
 *
 * 只读纪律：这里只发 GET 页面与 `instructionPlanQuery` 只读查询 POST；不碰选课/退课/评教/保存。
 */
object UrpSyllabusApi {

    const val LANG_DG = "dg"
    const val LANG_YW = "ywdg"

    const val SYLLABUS_SHOW = "/student/courseSelect/calendarSemesterCurriculum/syllabus_show"

    internal fun syllabusPath(kch: String, lang: String): String {
        val lx = if (lang == LANG_YW) LANG_YW else LANG_DG
        return "$SYLLABUS_SHOW?kch=" + enc(kch) + "&lx=" + enc(lx)
    }

    internal fun instructionPlanCallbackPath(token: String): String =
        "/student/integratedQuery/instructionPlanQuery/$token/detail/callback"

    /**
     * 拉单门大纲的原始 HTML 片段。
     *
     * @throws SessionExpiredException 登录态失效/被 302 回登录页
     * @throws UrpHttpException 非 2xx
     * @throws java.io.IOException 超时/断网/不在校园网
     */
    suspend fun fetchSyllabusHtml(session: UrpClient.Session, kch: String, lang: String): String =
        withContext(Dispatchers.IO) {
            UrpHomeApi.get(syllabusPath(kch, lang), session)
        }

    /**
     * 拉并解析单门大纲。
     * @return `null` = 返回页面连「教学大纲查看」容器 / h4 小节都认不出（页面改版或登录壳），
     *   由调用方如实标失败，不猜正文。
     */
    suspend fun fetchSyllabusParsed(
        session: UrpClient.Session,
        kch: String,
        lang: String,
    ): UrpOnlineSyllabus? = withContext(Dispatchers.IO) {
        UrpOnlineSyllabusParser.parse(fetchSyllabusHtml(session, kch, lang))
    }

    /**
     * 指导性教学计划**全量**课程（`showMode=all`，含「暂未修读」）。
     *
     * @return `null` = 页面里没抠到 token / 方案号，或 callback 不再是已知 JSON schema；
     *   绝不回落成空列表再写进缓存。
     */
    suspend fun fetchInstructionPlanAll(session: UrpClient.Session): List<InstructionPlanCourse>? =
        withContext(Dispatchers.IO) {
            val html = UrpHomeApi.get(UrpHomeApi.PLAN_INDEX, session)
            val token = UrpHomeApi.PLAN_TOKEN_RE.find(html)?.groupValues?.get(1) ?: return@withContext null
            val fajhh = UrpHomeApi.PLAN_FAJHH_RE.find(html)?.groupValues?.get(1) ?: return@withContext null
            val body = UrpHomeApi.postForm(
                instructionPlanCallbackPath(token),
                listOf("fajhh" to fajhh, "showMode" to "all"),
                session,
            )
            UrpInstructionPlanFullParser.parse(body)
        }

    /**
     * 本学期课表的课程号（只用于后台大纲同步的课程集合；不写课表文件、不动界面）。
     * 仅取 `Course.courseNo / name`，按课程号去重。
     */
    suspend fun fetchCurrentScheduleCourses(session: UrpClient.Session): List<SyllabusCourseRef> =
        withContext(Dispatchers.IO) {
            val raw = UrpClient.fetchSchedule(session)
            val tt = UrpClient.parseSchedule(raw)
            tt.courses.mapNotNull { c ->
                val no = normalizeSyllabusCourseNo(c.courseNo)
                if (no.isBlank()) null else SyllabusCourseRef(courseNo = no, name = c.name)
            }.distinctBy { it.courseNo }
        }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")
}
