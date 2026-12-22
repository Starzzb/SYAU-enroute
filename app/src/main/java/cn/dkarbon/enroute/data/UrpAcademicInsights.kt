package cn.dkarbon.enroute.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 教务返回了新页面，但不再是 App 认识的结构。界面应说明改版/缺项，不能当成空数据。 */
class UrpSchemaException(message: String) : Exception(message)

// ── 培养方案完成情况 ────────────────────────────────────────────────────────
//
// 入口：GET /student/integratedQuery/planCompletion/index（2026-12-20 登录态实测）
// 服务端直出 HTML。汇总在 .infobox，学期表在唯一 <table>；不自行用成绩推算规则。

data class PlanCompletion(
    val totalCourseCount: String? = null,
    val totalCredits: String? = null,
    val totalHours: String? = null,
    val inPlanCourseCount: String? = null,
    val outPlanCourseCount: String? = null,
    val passRatePercent: String? = null,
    val passDetail: String? = null,
    val completedGroupCount: String? = null,
    val pendingGroupCount: String? = null,
    val lowestPendingGroupProgressPercent: String? = null,
    val terms: List<PlanTermProgress> = emptyList(),
    val hasTermTable: Boolean = false,
)

data class PlanTermProgress(
    val termLabel: String,
    val minimumCredits: String?,
    val earnedCredits: String?,
    val earnedHours: String?,
    val passedCourseCount: String?,
    val failedCourseCount: String?,
    val creditCompletionRate: String?,
)

object UrpPlanCompletionParser {
    private val cardStart = Regex("""<div\s+class="infobox\s[^"]*"[^>]*>""", RegexOption.IGNORE_CASE)
    private val numberRe = Regex(
        """class="infobox-data-number"[^>]*>(.*?)</span>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val contentRe = Regex(
        """class="infobox-content"[^>]*>(.*?)</div>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val textRe = Regex(
        """class="infobox-text"[^>]*>(.*?)</span>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val percentRe = Regex("""data-percent="([^"]*)"""", RegexOption.IGNORE_CASE)
    private val tableRe = Regex("""<table\b[^>]*>[\s\S]*?</table>""", RegexOption.IGNORE_CASE)
    private val rowRe = Regex("""<tr\b[^>]*>[\s\S]*?</tr>""", RegexOption.IGNORE_CASE)
    private val cellRe = Regex("""<t[dh]\b[^>]*>[\s\S]*?</t[dh]>""", RegexOption.IGNORE_CASE)

    private fun plain(html: String): String =
        html.replace(Regex("""<[^>]*>"""), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun cells(rowHtml: String): List<String> =
        cellRe.findAll(rowHtml).map { plain(it.value) }.toList()

    /** 整页不认得核心汇总时返回 null；认得但个别指标缺失则保留 null，由界面显示「暂缺」。 */
    fun parse(html: String): PlanCompletion? {
        val starts = cardStart.findAll(html).map { it.range.first }.toList()
        if (starts.isEmpty()) return null
        val numbers = linkedMapOf<String, String>()
        val texts = linkedMapOf<String, String>()
        val percents = linkedMapOf<String, String>()
        starts.forEachIndexed { i, start ->
            val end = starts.getOrNull(i + 1) ?: (start + 6000).coerceAtMost(html.length)
            val segment = html.substring(start, end)
            val content = contentRe.findAll(segment).map { plain(it.groupValues[1]) }
                .filter { it.isNotBlank() }.joinToString("")
                .replace(Regex("""\s+"""), "")
            if (content.isBlank()) return@forEachIndexed
            val number = numberRe.find(segment)?.groupValues?.get(1)?.let(::plain)?.takeIf { it.isNotBlank() }
            val caption = textRe.find(segment)?.groupValues?.get(1)?.let(::plain)?.takeIf { it.isNotBlank() }
            val percent = percentRe.find(segment)?.groupValues?.get(1)?.let(::plain)?.takeIf { it.isNotBlank() }
            if (number != null) numbers[content] = number
            else {
                if (caption != null) texts[caption] = content
                else if (percent != null) texts[content] = percent
                if (percent != null) percents[caption ?: content] = percent
            }
        }
        // 至少认得总量卡片，才把页面当成「培养方案完成情况」；否则是改版或错误页。
        if ("总学分" !in numbers || "总门数" !in numbers) return null

        val tableHtml = tableRe.findAll(html).map { it.value }.firstOrNull { it.contains("学期学年") }
        val rows = tableHtml?.let { tb -> rowRe.findAll(tb).map { cells(it.value) }.toList() }.orEmpty()
        val header = rows.firstOrNull { r -> r.any { it.contains("学期学年") } }
        val hasTermTable = header != null
        val terms = if (header == null) emptyList() else {
            fun idx(vararg keys: String): Int? = keys.firstNotNullOfOrNull { key ->
                header.indexOfFirst { it.contains(key) }.takeIf { it >= 0 }
            }
            val iTerm = idx("学期学年")
            val iMin = idx("要求最低学分")
            val iEarned = idx("已修读学分")
            val iHours = idx("已修读学时")
            val iPass = idx("已及格门数")
            val iFail = idx("未及格门数")
            val iRate = idx("学分完成率")
            rows.dropWhile { it !== header }.drop(1).mapNotNull { r ->
                val term = iTerm?.let { r.getOrNull(it) }?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                fun at(i: Int?): String? = i?.let { r.getOrNull(it) }?.takeIf { it.isNotBlank() }
                PlanTermProgress(
                    termLabel = term,
                    minimumCredits = at(iMin),
                    earnedCredits = at(iEarned),
                    earnedHours = at(iHours),
                    passedCourseCount = at(iPass),
                    failedCourseCount = at(iFail),
                    creditCompletionRate = at(iRate),
                )
            }
        }
        return PlanCompletion(
            totalCourseCount = numbers["总门数"],
            totalCredits = numbers["总学分"],
            totalHours = numbers["总课时"],
            inPlanCourseCount = numbers["方案内修读课程门数"],
            outPlanCourseCount = numbers["方案外修读课程门数"],
            passRatePercent = percents["及格率"] ?: texts["及格率"]?.removeSuffix("%"),
            passDetail = texts["及格率"],
            completedGroupCount = numbers["完成修读课组个数"],
            pendingGroupCount = numbers["未完成修读课组个数"],
            lowestPendingGroupProgressPercent = percents["未完成课组最低进度百分比"],
            terms = terms,
            hasTermTable = hasTermTable,
        )
    }
}

// ── 细分成绩 ────────────────────────────────────────────────────────────────
//
// 各分支 index 内嵌一次性 token，须分别从自己的页面抠，不能拿 allTermScores 的 token 复用
//（2026-12-20 实测复用会被回调判成「非法请求」）。
// 本学期：GET .../scoreQuery/<t>/thisTermScores/data
// 课程性质：GET .../<t>/coursePropertyScores/callback
// 培养方案：GET .../<t>/schemeScores/callback
// 不及格：GET index 后 POST .../<t>/unpassedScores/callback（XHR、空表单）

enum class ScoreInsightKind(val branch: String, val leaf: String, val post: Boolean = false) {
    ThisTerm("thisTermScores", "data"),
    CourseProperty("coursePropertyScores", "callback"),
    Scheme("schemeScores", "callback"),
    Unpassed("unpassedScores", "callback", post = true),
}

data class RichScoreCourse(
    val name: String,
    val courseNo: String? = null,
    val sequence: String? = null,
    val credit: String? = null,
    val score: String? = null,
    val gradePoint: String? = null,
    val grade: String? = null,
    val category: String? = null,
    val term: String? = null,
    /** 仅本学期视图：尚未录入 / 暂存 等，不把缺成绩写成 0 分。 */
    val status: String? = null,
    val examType: String? = null,
)

data class RichScoreGroup(
    val title: String,
    val totalCredits: String? = null,
    val earnedCredits: String? = null,
    val totalHours: String? = null,
    val passedCourseCount: String? = null,
    val failedCourseCount: String? = null,
    val courseCount: String? = null,
    val courses: List<RichScoreCourse> = emptyList(),
)

data class RichScores(
    val kind: ScoreInsightKind,
    val groups: List<RichScoreGroup>,
)

object UrpScoreInsightsParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun text(o: JsonObject?, key: String): String? {
        val p = o?.get(key) as? JsonPrimitive ?: return null
        if (p is kotlinx.serialization.json.JsonNull) return null
        return p.content.trim().takeIf { it.isNotEmpty() && it != "null" }
    }

    private fun obj(e: JsonElement?): JsonObject? = e as? JsonObject
    private fun arr(e: JsonElement?): JsonArray? = e as? JsonArray

    private fun termLabel(year: String?, term: String?): String? =
        listOfNotNull(year?.takeIf { it.isNotBlank() }, term?.takeIf { it.isNotBlank() })
            .joinToString(" ").takeIf { it.isNotBlank() }

    private fun parseCjList(list: JsonArray?): List<RichScoreCourse>? {
        if (list == null) return null
        val out = ArrayList<RichScoreCourse>(list.size)
        for (e in list) {
            val o = obj(e) ?: return null
            val id = obj(o["id"])
            val name = text(o, "courseName") ?: return null
            val score = text(o, "cj")
            out += RichScoreCourse(
                name = name,
                courseNo = text(id, "courseNumber") ?: text(o, "kch"),
                sequence = text(id, "coureSequenceNumber") ?: text(o, "kxh"),
                credit = text(o, "credit") ?: text(o, "xf"),
                score = score,
                // 未出分时教务可能把 GPA 占位成 0；只有确有成绩才透出绩点。
                gradePoint = if (score != null) text(o, "gradePointScore") else null,
                grade = text(o, "gradeName"),
                category = text(o, "courseAttributeName") ?: text(o, "coursePropertyName"),
                term = termLabel(text(o, "academicYearCode") ?: text(o, "termCode"), text(o, "termName")),
                examType = text(o, "examTypeName") ?: text(o, "kslxmc"),
            )
        }
        return out
    }

    private fun parseGroups(root: JsonObject): List<RichScoreGroup>? {
        val lnList = arr(root["lnList"]) ?: return null
        val out = ArrayList<RichScoreGroup>(lnList.size)
        for (e in lnList) {
            val g = obj(e) ?: return null
            val courses = parseCjList(arr(g["cjList"])) ?: return null
            val title = text(g, "cjlx").orEmpty()
            if (title.isBlank() && courses.isEmpty()) continue // 学校无不及格时的空占位组
            out += RichScoreGroup(
                title = title.ifBlank { "未标注类别" },
                totalCredits = text(g, "zxf"),
                earnedCredits = text(g, "yxxf"),
                totalHours = text(g, "zxs"),
                passedCourseCount = text(g, "tgms"),
                failedCourseCount = text(g, "wtgms"),
                courseCount = text(g, "zms"),
                courses = courses,
            )
        }
        return out
    }

    private fun parseThisTerm(root: JsonElement): List<RichScoreGroup>? {
        val blocks: List<JsonObject> = when (root) {
            is JsonArray -> root.map { obj(it) ?: return null }
            is JsonObject -> {
                if (root.containsKey("list")) listOf(root)
                else root.values.map { obj(it) ?: return null }
            }
            else -> return null
        }
        if (blocks.isEmpty()) return null
        val courses = ArrayList<RichScoreCourse>()
        for (block in blocks) {
            val list = arr(block["list"]) ?: return null
            for (e in list) {
                val o = obj(e) ?: return null
                val name = text(o, "courseName") ?: return null
                val id = obj(o["id"])
                val score = text(o, "courseScore")
                courses += RichScoreCourse(
                    name = name,
                    courseNo = text(id, "courseNumber"),
                    sequence = text(id, "coureSequenceNumber"),
                    credit = text(o, "credit"),
                    score = score,
                    gradePoint = if (score != null) text(o, "gradePoint") else null,
                    grade = text(o, "levelName"),
                    category = text(o, "coursePropertyName"),
                    term = termLabel(text(o, "termCode"), text(o, "termName")),
                    status = text(o, "inputStatusExplain"),
                    examType = text(o, "examTypeName"),
                )
            }
        }
        return listOf(RichScoreGroup(title = "", courses = courses))
    }

    /** 根对象不含 lnList / list 或记录缺关键字段时返回 null，避免把改版当空结果。 */
    fun parse(raw: String, kind: ScoreInsightKind): RichScores? {
        val root = runCatching { json.parseToJsonElement(raw) }.getOrNull() ?: return null
        val groups = if (kind == ScoreInsightKind.ThisTerm) {
            parseThisTerm(root)
        } else {
            parseGroups(root as? JsonObject ?: return null)
        } ?: return null
        return RichScores(kind, groups)
    }
}

object UrpAcademicInsightsApi {
    private const val PLAN_COMPLETION = "/student/integratedQuery/planCompletion/index"
    private const val SCORE_ROOT = "/student/integratedQuery/scoreQuery"

    internal fun scoreToken(indexHtml: String, branch: String): String? =
        Regex("""scoreQuery/([A-Za-z0-9]{8,16})/$branch/""").find(indexHtml)?.groupValues?.get(1)

    suspend fun fetchPlanCompletion(session: UrpClient.Session): PlanCompletion = withContext(Dispatchers.IO) {
        val html = UrpHomeApi.get(PLAN_COMPLETION, session)
        UrpPlanCompletionParser.parse(html)
            ?: throw UrpSchemaException("培养方案完成情况页面结构不符合预期（可能已改版）")
    }

    suspend fun fetchScores(kind: ScoreInsightKind, session: UrpClient.Session): RichScores =
        withContext(Dispatchers.IO) {
            val index = UrpHomeApi.get("$SCORE_ROOT/${kind.branch}/index", session)
            val token = scoreToken(index, kind.branch)
                ?: throw UrpSchemaException("成绩页没有给出${kind.branch}分支的入口（可能已改版）")
            val path = "$SCORE_ROOT/$token/${kind.branch}/${kind.leaf}"
            val raw = if (kind.post) UrpHomeApi.postForm(path, emptyList(), session)
            else UrpHomeApi.get(path, session)
            UrpScoreInsightsParser.parse(raw, kind)
                ?: throw UrpSchemaException("教务返回的成绩内容无法识别（可能已改版）")
        }
}
