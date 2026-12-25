package cn.dkarbon.enroute.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * URP 课程在线大纲 + 培养方案完成情况全量子页解析器（2026-12-24 新账号实测锁 schema）。
 *
 * 纯 Kotlin + kotlinx.serialization，不依赖 Android 类，JVM 单测直接跑脱敏夹具。
 * 脱敏样本位置：`docs/_probe/urp_2026-12-24/`，测试资源副本 `app/src/test/resources/urp_2026_12_24/`。
 *
 * 实测日期：2026-12-24（已完成教学评估的测试账号登录态）。
 * 接口实测记录与请求形态：见 `docs/URP-课程大纲与培养方案完成情况实测-2026-12-24.md`。
 *
 * ## 三条铁律
 * 1. **数据诚实**：解析不出的字段保持 null / 空串，界面显示「暂缺 / —」，绝不拿相近字段冒充；
 *    「课程属性」（必修/限修/选修，`coursePropertiesName`）与「课程类别」分字段保存，绝不互相填。
 * 2. **只读教务**：这里只解析 GET/POST 只读查询响应，不发起任何选课/退课/报名/评教写请求。
 * 3. **诚实区分「无大纲」与「解析失败」**：
 *    - 大纲正文含「当前课程尚未填写教学大纲」→ [SyllabusContentState.MISSING_ON_SERVER]（教务明确没填，不谎报网络错误）；
 *    - 连「教学大纲查看」容器都不认得 → 返回 null（可能登录失效/页面改版）。
 */

// ═══════════════════════════════════════════════════════════════════
// 一、课程在线教学大纲（syllabus_show HTML 片段）
// ═══════════════════════════════════════════════════════════════════

@Serializable
enum class SyllabusContentState {
    /** 解析出大纲正文（至少一个有效章节块） */
    READY,
    /** 教务页面明确提示「当前课程尚未填写教学大纲」 */
    MISSING_ON_SERVER,
}

@Serializable
data class SyllabusInfoRow(
    val label: String,
    val value: String,
)

@Serializable
data class SyllabusTableBlock(
    val title: String = "",
    val headers: List<String> = emptyList(),
    val rows: List<List<String>> = emptyList(),
)

/**
 * 一个 `<h4>` 小节及其自己的正文与表格（2026-12-25 按缓存需求补全，原字段保持兼容）。
 *
 * 线上大纲各模板小节名不完全相同，所以标题**原样保留**；text 只放该小节里非表格的文字，
 * 表格单独放 [tables]，不把表头和数据混成一段猜出来的话。
 */
@Serializable
data class UrpSyllabusSection(
    val title: String = "",
    val text: String = "",
    val tables: List<SyllabusTableBlock> = emptyList(),
)

@Serializable
data class UrpOnlineSyllabus(
    val state: SyllabusContentState,
    val gradeLabel: String? = null,
    /** 按页面 `<h4>` 顺序保留的区块标题（各版本大纲模板小节名略有不同，如实保留） */
    val sectionTitles: List<String> = emptyList(),
    val introText: String = "",
    val purposeText: String = "",
    val infoRows: List<SyllabusInfoRow> = emptyList(),
    val tables: List<SyllabusTableBlock> = emptyList(),
    /** 按 `<h4>` 分节后的完整结构化内容（缓存与渲染用） */
    val sections: List<UrpSyllabusSection> = emptyList(),
) {
    val isEmptyContent: Boolean get() = state == SyllabusContentState.MISSING_ON_SERVER
}

object UrpOnlineSyllabusParser {
    private val h4Re = Regex("""<h4\b[^>]*>([\s\S]*?)</h4>""", RegexOption.IGNORE_CASE)
    private val infoRowRe = Regex("""<div\s+class="profile-info-row"[^>]*>([\s\S]*?)</div>\s*</div>""", RegexOption.IGNORE_CASE)
    private val infoNameRe = Regex("""class="profile-info-name"[^>]*>([\s\S]*?)</div>""", RegexOption.IGNORE_CASE)
    private val infoValRe = Regex("""class="profile-info-value"[^>]*>([\s\S]*?)</div>""", RegexOption.IGNORE_CASE)
    private val tableRe = Regex("""<table\b[^>]*>([\s\S]*?)</table>""", RegexOption.IGNORE_CASE)
    private val trRe = Regex("""<tr\b[^>]*>([\s\S]*?)</tr>""", RegexOption.IGNORE_CASE)
    private val cellRe = Regex("""<t[dh]\b[^>]*>([\s\S]*?)</t[dh]>""", RegexOption.IGNORE_CASE)
    private val tagRe = Regex("""<[^>]*>""")

    internal fun plain(raw: String): String =
        tagRe.replace(raw, " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&ldquo;", "“")
            .replace("&rdquo;", "”")
            .replace(Regex("""[ \t\r\f]+"""), " ")
            .replace(Regex(""" *\n *"""), "\n")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()

    private fun flat(raw: String): String = plain(raw).replace('\n', ' ').replace(Regex("""\s+"""), " ").trim()

    /**
     * 解析 `GET /student/courseSelect/calendarSemesterCurriculum/syllabus_show?kch=<课程号>&lx=<dg|ywdg>`。
     *
     * @return 不认识「教学大纲查看」容器时返回 null；明确无大纲时返回 [SyllabusContentState.MISSING_ON_SERVER]。
     */
    fun parse(html: String): UrpOnlineSyllabus? {
        if (!html.contains("教学大纲查看")) return null
        val isMissing = html.contains("当前课程尚未填写教学大纲")
        if (isMissing) return UrpOnlineSyllabus(state = SyllabusContentState.MISSING_ON_SERVER)

        val h4s = h4Re.findAll(html).map { flat(it.groupValues[1]) }.filter { it.isNotEmpty() }.toList()
        if (h4s.isEmpty()) return null

        // 每个 h4 到下一个 h4 之间是一个小节块（取最后一段 modal-content 内的 h4，避开菜单壳）
        val matches = h4Re.findAll(html).toList()
        var grade: String? = null
        var intro = ""
        var purpose = ""
        val infoRows = mutableListOf<SyllabusInfoRow>()
        val tables = mutableListOf<SyllabusTableBlock>()
        val sectionsOut = mutableListOf<UrpSyllabusSection>()

        matches.forEachIndexed { i, m ->
            val end = matches.getOrNull(i + 1)?.range?.first ?: html.length
            val seg = html.substring(m.range.last + 1, end)
            val title = flat(m.groupValues[1])
            var sectionText = ""
            when {
                title.contains("大纲年级") -> {
                    val row = infoRowRe.findAll(seg).firstNotNullOfOrNull { r ->
                        val n = infoNameRe.find(r.value)?.let { flat(it.groupValues[1]) }
                        val v = infoValRe.find(r.value)?.let { flat(it.groupValues[1]) }
                        if (v.isNullOrBlank()) null else v
                    } ?: Regex("""(\d{4}级)""").find(flat(seg))?.groupValues?.get(1)
                    if (!row.isNullOrBlank()) grade = row
                    // 年级是结构化字段，不重复塞进小节正文
                    sectionText = ""
                }
                title.contains("简介") || title.contains("课程描述") -> {
                    val divText = seg.replace(tableRe, " ")
                        .replace(Regex("""<div class="profile-user-info[\s\S]*?profile-info-value">[\s\S]*?</div>\s*</div>\s*</div>"""), " ")
                    // 去掉外层空包装 div 后的纯文本块
                    val clean = plain(divText).replace(Regex("""^\s+"""), "").trim()
                    if (clean.isNotEmpty() && intro.isEmpty()) intro = clean
                    sectionText = clean
                }
                title.contains("教学目的") || title.contains("课程理念") -> {
                    val clean = plain(seg.replace(tableRe, " ")).trim()
                    if (purpose.isEmpty() && clean.isNotEmpty()) purpose = clean
                    sectionText = clean
                }
                // 目标×章节矩阵的表格由前端脚本填充，夹在段落里的 jQuery 代码不是正文
                title.contains("矩阵") -> sectionText = ""
                else -> sectionText = plain(seg.replace(tableRe, " ")).trim()
            }

            // 基本信息键值对（profile-info-row）
            infoRowRe.findAll(seg).forEach { rm ->
                val k = infoNameRe.find(rm.value)?.let { flat(it.groupValues[1]) }.orEmpty()
                val v = infoValRe.find(rm.value)?.let { flat(it.groupValues[1]) }.orEmpty()
                if (k.isNotBlank() && v.isNotBlank() && k != "大纲年级") infoRows.add(SyllabusInfoRow(k, v))
            }

            // 表格：空 tbody（只有表头一行数据）的表保留表头但 rows 为空（如实表达教务没填教材明细表）
            val segTables = mutableListOf<SyllabusTableBlock>()
            tableRe.findAll(seg).forEach { tm ->
                val rows = trRe.findAll(tm.groupValues[1]).map { tr ->
                    cellRe.findAll(tr.groupValues[1]).map { flat(it.groupValues[1]) }.toList()
                }.toList()
                if (rows.isNotEmpty()) {
                    val headers = rows.first()
                    val body = rows.drop(1).filter { r -> r.any { it.isNotBlank() } }
                    val block = SyllabusTableBlock(title = title, headers = headers, rows = body)
                    tables.add(block)
                    segTables.add(block)
                }
            }
            sectionsOut.add(UrpSyllabusSection(title = title, text = sectionText, tables = segTables.toList()))
        }

        val state = SyllabusContentState.READY
        return UrpOnlineSyllabus(
            state = state,
            gradeLabel = grade,
            sectionTitles = h4s,
            introText = intro,
            purposeText = purpose,
            infoRows = infoRows,
            tables = tables,
            sections = sectionsOut,
        )
    }
}

// ═══════════════════════════════════════════════════════════════════
// 二、培养方案完成情况：zNodes 课组树（#two）+ 学期表（#three）+ 全量计划
// ═══════════════════════════════════════════════════════════════════

enum class PlanNodeKind {
    /** flagType != "kch" 的课组/分类节点（含 flagType 001/002/005 等，不硬猜编码含义） */
    GROUP,
    /** flagType == "kch" 的课程叶节点 */
    COURSE,
}

enum class CourseCompletionStatus {
    /** 图标 fa-smile-o green：已修读及格 */
    PASSED,
    /** 图标 fa-frown-o red：已修读未及格 */
    FAILED,
    /** 图标 fa-meh-o light-grey：尚未修读 */
    NOT_TAKEN,
    /** 无法从 name 判定图标或格式时不猜 */
    UNKNOWN,
}

data class PlanGroupNode(
    val id: String,
    val pId: String,
    val flagId: String,
    val flagType: String,
    val name: String,
    /** 最低修读学分（zsxf，或 name 文本里的「最低修读学分:X」；缺失为 null） */
    val minCredits: String? = null,
    /** 通过学分（yxxf，或 name 文本「通过学分:X」） */
    val passedCredits: String? = null,
    val takenCourseCount: String? = null,
    val passedCourseCount: String? = null,
    val failedCourseCount: String? = null,
    val missingRequiredCount: String? = null,
    /** sfwc 原值（"是" / "否" / 空串保持原样） */
    val completedFlag: String? = null,
)

data class PlanCourseLeaf(
    val id: String,
    val pId: String,
    /** flagId（实测 197 门全部为课程号） */
    val courseNo: String,
    val courseName: String,
    val creditText: String? = null,
    /** 方括号里的学年学期原值，如 `2024-2025学年春` */
    val termLabel: String? = null,
    /** 课程属性：必修课 / 限修课 / 选修课（圆括号前半段；不拿类别冒充） */
    val courseAttribute: String? = null,
    /** 成绩原文（数字或等级字，如 "70.0"、"优"；没有则 null） */
    val scoreText: String? = null,
    /** 成绩日期原样 8 位数字（如 20250701），不拼成猜测的日期格式 */
    val scoreDateRaw: String? = null,
    val status: CourseCompletionStatus = CourseCompletionStatus.UNKNOWN,
)

data class PlanCourseTree(
    val groups: List<PlanGroupNode> = emptyList(),
    val leaves: List<PlanCourseLeaf> = emptyList(),
)

object UrpPlanCompletionTreeParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // 叶节点实测格式：[课程号]课程名[学分,学年学期](属性,成绩(日期))
    // 注意课程名本身可能含中文括号（如「形势与政策Ⅴ」或「毛泽东思想和中国特色社会主义理论体系概论」），
    // 因此课程号取首个 [...]，学分/学期取紧跟的 [...]，尾括号用最后一对 (...) 解析。
    private val leafHeadRe = Regex("""^\[([^\]]*)\]([^\[]+)\[([^\]]*)\](.*)$""")
    private val tailParenRe = Regex("""^\((.*)\)$""")
    private val dateAtEndRe = Regex("""^(.*?)\((\d{8})\)$""")
    private val groupNumRe = { key: String, s: String ->
        Regex("""$key:([^,()]+)""").find(s)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun parseZNodesJson(nodesText: String): PlanCourseTree {
        val arr = runCatching { json.parseToJsonElement(nodesText) as? JsonArray }.getOrNull()
            ?: return PlanCourseTree()
        val groups = mutableListOf<PlanGroupNode>()
        val leaves = mutableListOf<PlanCourseLeaf>()

        arr.forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            fun str(k: String): String = (o[k] as? JsonPrimitive)?.content.orEmpty()
            val flagType = str("flagType")
            val rawName = str("name")
            val plainName = UrpOnlineSyllabusParser.plain(rawName).replace(Regex("""\s+"""), " ").trim()

            if (flagType != "kch") {
                groups.add(
                    PlanGroupNode(
                        id = str("id"),
                        pId = str("pId"),
                        flagId = str("flagId"),
                        flagType = flagType,
                        name = plainName,
                        minCredits = groupNumRe("最低修读学分", plainName) ?: str("zsxf").takeIf { it.isNotBlank() },
                        passedCredits = groupNumRe("通过学分", plainName) ?: str("yxxf").takeIf { it.isNotBlank() },
                        takenCourseCount = groupNumRe("已修课程门数", plainName),
                        passedCourseCount = groupNumRe("已及格课程门数", plainName),
                        failedCourseCount = groupNumRe("未及格课程门数", plainName),
                        missingRequiredCount = groupNumRe("必修课未修读", plainName),
                        completedFlag = str("sfwc").ifBlank { null },
                    ),
                )
            } else {
                val icon = when {
                    rawName.contains("fa-smile-o") -> CourseCompletionStatus.PASSED
                    rawName.contains("fa-frown-o") -> CourseCompletionStatus.FAILED
                    rawName.contains("fa-meh-o") -> CourseCompletionStatus.NOT_TAKEN
                    else -> CourseCompletionStatus.UNKNOWN
                }
                val hm = leafHeadRe.find(plainName)
                val courseNo = hm?.groupValues?.get(1)?.takeIf { it.isNotBlank() } ?: str("flagId")
                val courseName = hm?.groupValues?.get(2)?.trim().orEmpty()
                val bracket2 = hm?.groupValues?.get(3).orEmpty()
                val b2parts = bracket2.split(",", limit = 2).map { it.trim() }
                val credit = b2parts.getOrNull(0)?.takeIf { it.isNotBlank() }
                val term = b2parts.getOrNull(1)?.takeIf { it.isNotBlank() }

                var attr: String? = null
                var score: String? = null
                var dateRaw: String? = null
                val rest = hm?.groupValues?.get(4).orEmpty().trim()
                val tp = tailParenRe.find(rest)?.groupValues?.get(1)
                if (tp != null) {
                    // 最后一个 '(' 之前是属性，之后可能是「成绩(日期)」
                    val cut = tp.indexOf(',')
                    if (cut >= 0) {
                        attr = tp.substring(0, cut).trim().takeIf { it.isNotBlank() }
                        val scorePart = tp.substring(cut + 1).trim()
                        val dm = dateAtEndRe.find(scorePart)
                        if (dm != null) {
                            score = dm.groupValues[1].trim().takeIf { it.isNotBlank() }
                            dateRaw = dm.groupValues[2]
                        } else {
                            score = scorePart.takeIf { it.isNotBlank() && it != "暂未修读" }
                        }
                    } else if (tp.isNotBlank()) {
                        attr = tp.trim()
                    }
                }

                leaves.add(
                    PlanCourseLeaf(
                        id = str("id"),
                        pId = str("pId"),
                        courseNo = courseNo,
                        courseName = courseName,
                        creditText = credit,
                        termLabel = term,
                        courseAttribute = attr,
                        scoreText = score,
                        scoreDateRaw = dateRaw,
                        status = icon,
                    ),
                )
            }
        }
        return PlanCourseTree(groups = groups, leaves = leaves)
    }

    /**
     * 从完整 `planCompletion/index` HTML 中提取内嵌的 `var zNodes = [...]` 并解析。
     * 找不到 zNodes 时返回 null（区别于「解析出 0 个节点」）。
     */
    fun parseFromHtml(html: String): PlanCourseTree? {
        val m = Regex("""var\s+zNodes\s*=\s*(\[[\s\S]*?\])\s*;""").find(html) ?: return null
        return parseZNodesJson(m.groupValues[1])
    }
}

// ═══════════════════════════════════════════════════════════════════
// 三、指导性教学计划全量课程（showMode=all，含「暂未修读」课程）
// ═══════════════════════════════════════════════════════════════════

data class InstructionPlanCourse(
    val courseNo: String,
    val courseName: String,
    val credit: String? = null,
    val courseAttribute: String? = null,
    val gradeName: String? = null,
    /** 原始分数：优先 wclyscj（该接口实测 cj 存的是成绩或字符串「暂未修读」），没有则取数值 cj */
    val scoreText: String? = null,
    val isNotTaken: Boolean = false,
    val academicYearCode: String? = null,
    val termName: String? = null,
    val planName: String? = null,
)

object UrpInstructionPlanFullParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(body: String): List<InstructionPlanCourse>? {
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
        val list = root["list"] as? JsonArray ?: return null
        val out = mutableListOf<InstructionPlanCourse>()
        list.forEach { grp ->
            val go = grp as? JsonObject ?: return@forEach
            val arr = go["cjList"] as? JsonArray ?: return@forEach
            arr.forEach { el ->
                val o = el as? JsonObject ?: return@forEach
                fun str(k: String): String? =
                    (o[k] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
                val idObj = o["id"] as? JsonObject
                fun idStr(k: String): String? =
                    idObj?.get(k)?.let { (it as? JsonPrimitive)?.content?.takeIf { s -> s.isNotBlank() } }
                val cno = idStr("courseNumber") ?: str("courseNo") ?: return@forEach
                val cj = str("cj")
                val wc = str("wclyscj")
                val grade = str("gradeName")
                val notTaken = grade == "暂未修读" || cj == "暂未修读" || (scoreOrNull(wc) == null && scoreOrNull(cj) == null)
                out.add(
                    InstructionPlanCourse(
                        courseNo = cno,
                        courseName = str("courseName").orEmpty(),
                        credit = str("credit"),
                        courseAttribute = str("courseAttributeName"),
                        gradeName = grade,
                        scoreText = if (!notTaken) (scoreOrNull(wc) ?: scoreOrNull(cj)) else null,
                        isNotTaken = notTaken,
                        academicYearCode = str("academicYearCode"),
                        termName = str("termName"),
                        planName = str("planName"),
                    ),
                )
            }
        }
        return out
    }

    private fun scoreOrNull(s: String?): String? =
        s?.takeIf { it.isNotBlank() && it != "暂未修读" }
}
