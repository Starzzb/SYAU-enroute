package cn.dkarbon.enroute.ui.curriculum

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.data.curriculum.CurriculumCourse
import cn.dkarbon.enroute.data.curriculum.CurriculumMeta
import cn.dkarbon.enroute.data.curriculum.CurriculumParse
import cn.dkarbon.enroute.data.curriculum.CurriculumPlan
import cn.dkarbon.enroute.ui.AppState
import cn.dkarbon.enroute.ui.TimetableViewModel
import cn.dkarbon.enroute.ui.insights.PlanCompletionPanel
import cn.dkarbon.enroute.ui.kit.InkTabStrip
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.theme.Space
import cn.dkarbon.enroute.ui.theme.Stroke

/**
 * 培养方案页（票 09）—— 数据来自**内置资产**，全程离线。
 *
 * 三段式：身份头（年级 + 专业，可切换）→ 四个分区（介绍 / 目标与要求 / 学分结构 / 课程设置）→ 来源脚注。
 *
 * ⚠️ 信用纪律（原文出处：资产里的 `学分结构表`；说明见 `docs/设计-资产瘦身-m38.md`）：**学分只认「学分结构表」**。
 * 课程行求和会虚高（实测 82 份有总学分行方案的求和全部高于总学分，最多高 52 学分），
 * 所以这一页**不显示任何课程学分合计**，学分结构表缺行时显示「暂缺」而不是推算值。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CurriculumScreen(ui: AppState, vm: TimetableViewModel) {
    val t = InkTokens.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var pickingMajor by remember { mutableStateOf(false) }
    var completionOpen by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (ui.planIndex == null && !ui.planLoading) vm.openCurriculum()
    }

    if (completionOpen) {
        androidx.activity.compose.BackHandler { completionOpen = false }
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(52.dp).padding(start = 4.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(46.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                        .clickable { completionOpen = false },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("‹", fontSize = 26.sp, color = t.inkSoft)
                }
                Text("培养完成情况", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = t.ink)
            }
            PlanCompletionPanel(ui = ui, vm = vm, modifier = Modifier.fillMaxSize())
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "version-bar") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                    val years = ui.planIndex?.years.orEmpty()
                    if (years.isNotEmpty()) {
                        items(years, key = { it }) { y -> Chip("$y 版", selected = y == ui.planYear, onClick = { vm.selectPlanYear(y) }) }
                    } else {
                        item { Chip(ui.planYear.ifBlank { "培养方案" } + " 版", selected = true, onClick = {}) }
                    }
                }
                Box(
                    Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).background(t.key)
                        .clickable { pickingMajor = !pickingMajor }.padding(horizontal = 11.dp, vertical = 7.dp),
                ) {
                    Text(if (pickingMajor) "收起" else "换专业", fontSize = 11.5.sp, color = t.ink)
                }
            }
        }
        if (ui.planEntries.size > 1) {
            item(key = "major-types") {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ui.planEntries.forEach { e ->
                        Chip(e.type.ifBlank { e.id }, selected = e.id == ui.planEntryId, onClick = { vm.selectPlanMajor(e.id) })
                    }
                }
            }
        }
        if (pickingMajor) {
            item(key = "major-picker") {
                val majors = ui.planIndex?.majors(ui.planYear).orEmpty()
                Column(
                    Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .background(t.key).padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    majors.forEach { m ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                val entry = ui.planIndex?.entries(ui.planYear)?.firstOrNull { it.major == m }
                                if (entry != null) { vm.selectPlanMajor(entry.id); pickingMajor = false }
                            }.padding(vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(m, fontSize = 12.5.sp, color = if (m == ui.planMajor) t.ink else t.inkSoft,
                                fontWeight = if (m == ui.planMajor) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
                            if (m == ui.planMajor) Text("当前", fontSize = 10.sp, color = t.brick)
                        }
                    }
                }
            }
        }

        item(key = "plan-name") {
            val plan = ui.plan
            val titleMajor = plan?.major?.ifBlank { ui.planMajor } ?: ui.planMajor
            Text(
                titleMajor.ifBlank { "培养方案" } + if (titleMajor.isNotBlank()) "专业培养方案" else "",
                fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, color = t.ink,
                modifier = Modifier.padding(top = 6.dp),
            )
            val sub = listOf(
                "${ui.planYear}版",
                ui.plan?.type.orEmpty(),
                plan?.duration?.let { Regex("(\\d+)\\s*年").find(it)?.value?.let { y -> "学制 $y" } }.orEmpty(),
                plan?.degree?.takeIf { it.isNotBlank() }?.let { "授予 $it" } ?: "",
            ).filter { it.isNotBlank() }.joinToString(" · ")
            if (sub.isNotBlank()) {
                Text(sub, fontSize = 11.5.sp, color = t.inkSoft, modifier = Modifier.padding(top = 3.dp))
            }
        }

        val plan = ui.plan
        when {
            ui.planLoading -> item(key = "loading") { CenterHint("正在读培养方案…") }
            plan == null -> item(key = "missing") { CenterHint(ui.planMsg.ifBlank { "没读到培养方案。安装包可能不完整，或这一年的资产缺失" }) }
            else -> {
                if (ui.planMsg.isNotBlank()) item(key = "msg") { Note(ui.planMsg) }
                item(key = "credit-hero") { PlanCreditHero(ui = ui, plan = plan) }

                item(key = "mod-head") {
                    Row(Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
                        Text("课程模块要求", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = t.ink, modifier = Modifier.weight(1f))
                        Text("必修 / 选修学分", fontSize = 10.5.sp, color = t.inkFaint)
                    }
                }
                val moduleRows = extractModuleRows(plan.creditTable)
                if (moduleRows.isNotEmpty()) {
                    item(key = "mod-table") {
                        Column(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).background(t.key)) {
                            moduleRows.forEachIndexed { i, r ->
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(r.name, fontSize = 12.5.sp, color = t.ink, modifier = Modifier.weight(1.4f), maxLines = 2)
                                    Text(r.required.ifBlank { "—" }, fontSize = 13.sp, fontFamily = NumericFont, color = t.ink, modifier = Modifier.weight(0.8f), textAlign = TextAlign.End)
                                    Text(r.elective.ifBlank { "—" }, fontSize = 12.sp, fontFamily = NumericFont, color = t.inkSoft, modifier = Modifier.weight(0.8f), textAlign = TextAlign.End)
                                }
                                if (i < moduleRows.lastIndex) {
                                    Box(Modifier.fillMaxWidth().height(0.75.dp).background(t.rule.copy(alpha = 0.22f)))
                                }
                            }
                        }
                    }
                } else {
                    item(key = "mod-missing") { Note("学分结构表暂缺（不推算课程行学分合计）") }
                }

                item(key = "to-completion") {
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier.fillMaxWidth().height(46.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                            .background(t.primary).clickable { completionOpen = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("培养方案完成情况 · 查看课组与未修明细", fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            color = if (t.isDark) androidx.compose.ui.graphics.Color(0xFF121413) else androidx.compose.ui.graphics.Color.White)
                    }
                }

                if (plan.goals.isNotBlank() || plan.intro.isNotBlank() || plan.goalList.isNotEmpty()) {
                    item(key = "sec-goal") { ProtoSectionLabel("培养目标") }
                    item(key = "goal-card") {
                        Column(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).background(t.key).padding(horizontal = 14.dp, vertical = 12.dp)) {
                            Text(plan.goals.ifBlank { plan.intro }, fontSize = 12.sp, lineHeight = 20.sp, color = t.inkSoft)
                            plan.goalList.forEach { g ->
                                Text(if (g.no.isNotBlank()) "${g.no}. ${g.content}" else g.content,
                                    fontSize = 11.5.sp, lineHeight = 18.sp, color = t.inkSoft, modifier = Modifier.padding(top = 5.dp))
                            }
                        }
                    }
                }

                val coreList = plan.coreCourses.split("、", "，", ",", ";", "；", " ").map { it.trim() }.filter { it.isNotBlank() }
                if (coreList.isNotEmpty()) {
                    item(key = "sec-core") { ProtoSectionLabel("主干课程") }
                    item(key = "core-chips") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            coreList.forEach { c -> CoreCourseChip(c) }
                        }
                    }
                }

                if (plan.requirementList.isNotEmpty() || plan.requirements.isNotBlank()) {
                    item(key = "sec-req") { ProtoSectionLabel("毕业要求") }
                    if (plan.requirementList.isNotEmpty()) {
                        items(plan.requirementList, key = { "rq-" + it.no + it.text.take(10) }) { r -> RequirementBlock(r) }
                    } else {
                        item(key = "req-txt") { SectionCard("毕业要求", plan.requirements) }
                    }
                }

                item(key = "sec-courses") { ProtoSectionLabel("课程设置（点课程看大纲）") }
                if (plan.courses.isEmpty()) {
                    item(key = "no-courses") { Note("这份方案里没提取到课程行（原文该节可能是表格图片）") }
                }
                CurriculumParse.coursesByTerm(plan).forEach { (term, list) ->
                    item(key = "term-$term") {
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(CurriculumParse.termLabel(term), fontSize = 12.5.sp, color = t.ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Text("${list.size} 门", fontSize = 10.5.sp, color = t.inkFaint, fontFamily = NumericFont)
                        }
                    }
                    items(list, key = { term + "|" + it.code + "|" + it.name }) { c ->
                        CourseRow(c) {
                            val kch = cn.dkarbon.enroute.data.curriculum.normalizeSyllabusCourseNo(c.code)
                            cn.dkarbon.enroute.data.telemetry.Telemetry.record(
                                "plan.course_tap",
                                mapOf(
                                    "has_syllabus" to ui.syllabusCache.any {
                                        it.lang == "dg" && it.kch == kch && it.state ==
                                            cn.dkarbon.enroute.data.curriculum.SyllabusCacheState.READY
                                    }.toString(),
                                ),
                            )
                            vm.openSyllabus(c.code, c.name)
                        }
                    }
                }

                item(key = "src") {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        CurriculumMeta.sourceLine(ctx, ui.planYear, plan),
                        fontSize = 11.sp, lineHeight = 16.sp, color = t.inkFaint,
                    )
                }
            }
        }
    }
}

private class ModuleCreditRow(val name: String, val required: String, val elective: String)

/** 从学分结构表提取「环节 / 平台」行的必修与选修学分（只取原表数字列，不编已修/待修） */
private fun extractModuleRows(table: List<List<String>>): List<ModuleCreditRow> {
    if (table.isEmpty()) return emptyList()
    val headerRows = leadingHeaderRows(table)
    return table.drop(headerRows).mapNotNull { row ->
        val name = row.firstOrNull()?.trim().orEmpty()
        val sub = row.getOrNull(1)?.trim().orEmpty()
        val label = name.ifBlank { sub }
        if (label.isBlank() || label.contains("合计") || label.contains("总学分")) return@mapNotNull null
        val req = row.getOrNull(3)?.trim().orEmpty()
        val elParts = (4 until row.size).map { row[it].trim() }.filter { it.isNotEmpty() && it != "—" && it != "——" && it.all { c -> c.isDigit() || c == '.' || c == ' ' || c == '/' } }
        val el = elParts.joinToString(" / ")
        ModuleCreditRow(label.take(14), req, el)
    }.take(12)
}

@Composable
private fun PlanCreditHero(ui: AppState, plan: CurriculumPlan) {
    val t = InkTokens.current
    val minStr = CurriculumParse.minCredits(plan)
    val req = ui.credit.requiredXf.takeIf { it > 0 } ?: minStr.toDoubleOrNull()
    val earned = ui.credit.earnedXf.takeIf { ui.credit.requiredXf > 0 || ui.credit.earnedXf > 0 }
    val pct = req?.takeIf { it > 0 }?.let { r -> earned?.let { e -> (e / r * 100.0).coerceIn(0.0, 100.0) } }
    Column(
        Modifier.fillMaxWidth().padding(top = 4.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(13.dp)).background(t.key)
            .padding(horizontal = 15.dp, vertical = 14.dp),
    ) {
        Text("方案要求最低学分（学分结构表）", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = t.inkFaint)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(minStr.ifBlank { req?.let { HomeTrim(it) } } ?: "—",
                fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, fontFamily = NumericFont, color = t.ink)
            Text(" 学分", fontSize = 12.sp, color = t.inkFaint, modifier = Modifier.padding(bottom = 4.dp))
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(4.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(50)).background(t.paper)) {
            if (pct != null) {
                Box(Modifier.fillMaxWidth((pct / 100.0).toFloat()).fillMaxSize().clip(androidx.compose.foundation.shape.RoundedCornerShape(50)).background(t.primary))
            }
        }
        Spacer(Modifier.height(7.dp))
        Row(Modifier.fillMaxWidth()) {
            Text(
                if (earned != null) "已得 ${HomeTrim(earned)} 学分" + (ui.credit.passedCount.takeIf { it > 0 }?.let { " · 通过 $it 门" } ?: "")
                else "已得学分未载入（评教未完成或未同步）",
                fontSize = 10.5.sp, color = t.inkFaint, modifier = Modifier.weight(1f),
            )
            if (pct != null) Text("完成 ${pct.toInt()}%", fontSize = 10.5.sp, color = t.inkSoft)
        }
    }
}

private fun HomeTrim(v: Double): String = if (v % 1.0 == 0.0) v.toInt().toString() else v.toString().removeTrailingZero()

private fun String.removeTrailingZero(): String = this.removeSuffix(".0")

@Composable
private fun ProtoSectionLabel(text: String) {
    val t = InkTokens.current
    Text(text, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = t.ink, modifier = Modifier.padding(start = 2.dp, top = 12.dp, bottom = 2.dp))
}

@Composable
private fun CoreCourseChip(label: String) {
    val t = InkTokens.current
    Box(Modifier.background(t.key, androidx.compose.foundation.shape.RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 7.dp)) {
        Text(label, fontSize = 11.5.sp, color = t.inkSoft, maxLines = 1)
    }
}


// ── 各区内容（LazyListScope 扩展，保持主函数短）────────────────

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val t = InkTokens.current
    Box(
        Modifier
            .heightIn(min = 32.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
            .background(if (selected) t.ink else t.key)
            .clickable(onClick = onClick)
            .padding(horizontal = Space.m, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 11.5.sp,
            color = if (selected) t.paper else t.inkSoft,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

@Composable
private fun CenterHint(text: String) {
    Box(Modifier.fillMaxSize().padding(Space.xxl), contentAlignment = Alignment.Center) {
        Text(
            text,
            fontSize = 12.sp,
            lineHeight = 19.sp,
            color = InkTokens.current.inkSoft,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun SectionCard(title: String, body: String) {
    val t = InkTokens.current
    Column(
        Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).background(t.key)
            .padding(horizontal = Space.m, vertical = Space.s),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, fontSize = 12.sp, color = t.ink, fontWeight = FontWeight.Bold)
        Text(body, fontSize = 11.sp, lineHeight = 18.sp, color = t.inkSoft)
    }
}

@Composable
private fun Bullet(text: String) {
    val t = InkTokens.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text("·", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.width(10.dp))
        Text(text, fontSize = 11.sp, lineHeight = 18.sp, color = t.inkSoft, modifier = Modifier.weight(1f))
    }
}

/** 一条毕业要求：编号 + 正文 + 指标点（1.1 / 1.2 …） */
@Composable
private fun RequirementBlock(r: cn.dkarbon.enroute.data.curriculum.PlanRequirement) {
    val t = InkTokens.current
    Column(
        Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).background(t.key)
            .padding(horizontal = Space.m, vertical = Space.s),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            if (r.no.isNotBlank()) "要求 ${r.no}" else "要求",
            fontSize = 11.sp,
            color = t.ink,
            fontWeight = FontWeight.Bold,
        )
        Text(r.text, fontSize = 11.sp, lineHeight = 18.sp, color = t.inkSoft)
        r.indicators.forEach { p ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Text(
                    (p.no.ifBlank { "指标" }),
                    fontSize = 9.5.sp,
                    color = t.inkFaint,
                    fontFamily = NumericFont,
                    modifier = Modifier.width(38.dp),
                )
                Text(
                    p.content,
                    fontSize = 10.5.sp,
                    lineHeight = 16.sp,
                    color = t.inkFaint,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    val t = InkTokens.current
    Text(
        text,
        fontSize = 10.5.sp,
        lineHeight = 16.sp,
        color = t.inkSoft,
        modifier = Modifier.fillMaxWidth().background(t.cardAlt)
            .border(Stroke.hairline, t.outline)
            .padding(horizontal = Space.s, vertical = 8.dp),
    )
}

/**
 * 表格渲染入口：
 * - 学分结构表（5 个逻辑列）→ [CreditStructureTable]，按屏宽比例分配，不横向滚动；
 * - 其余表（各学期学分分配表等 8/10/12 列）→ [RawTable]，保留横向滚动。
 */
@Composable
private fun TableBlock(title: String, rows: List<List<String>>) {
    val t = InkTokens.current
    val cols = rows.maxOfOrNull { it.size } ?: 0
    if (rows.isEmpty() || cols <= 0) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, fontSize = 12.sp, color = t.ink, fontWeight = FontWeight.Bold)
        if (isCreditStructure(rows)) CreditStructureTable(rows) else RawTable(rows)
    }
}

/** 学分结构表：首行 `教育环节 / 课程平台 / 各平台课程性质 / 必修课 / 选修课` */
private fun isCreditStructure(rows: List<List<String>>): Boolean {
    val head = rows.firstOrNull() ?: return false
    return head.size >= 5 && head[0] == "教育环节" &&
        head.any { it == "必修课" } && head.any { it == "选修课" }
}

/**
 * 学分结构表：多层表头压平为单行短标签，5 列按比例分配屏宽，始终适配屏宽。
 *
 * 原始表是 6/7 列（「选修课」下再分「限制性选修课 / 非限制性选修课」，部分年份还有一列合并备注），
 * 这里把第 4、5 列并进「选修」一列，子类全称带进该列数据单元格里换行显示；
 * 表头为空的合并备注列（第 6 列长说明）直接删掉，不进「选修」列。
 */
@Composable
private fun CreditStructureTable(rows: List<List<String>>) {
    val cols = rows.maxOfOrNull { it.size } ?: 0
    val headerRows = leadingHeaderRows(rows)
    val subNames = creditSubNames(rows, cols, headerRows)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            CREDIT_HEADER.forEachIndexed { j, label ->
                CreditCell(label, CREDIT_WEIGHTS[j], isHeader = true, right = j == 3)
            }
        }
        for (i in headerRows until rows.size) {
            Row(Modifier.fillMaxWidth()) {
                for (j in 0..3) {
                    CreditCell(
                        creditCell(rows[i], j),
                        CREDIT_WEIGHTS[j],
                        isHeader = false,
                        right = j == 3,
                    )
                }
                CreditCell(
                    mergeElective(rows[i], cols, subNames),
                    CREDIT_WEIGHTS[4],
                    isHeader = false,
                    right = false,
                )
            }
        }
    }
}

private val CREDIT_HEADER = listOf("教育环节", "课程平台", "课程性质", "必修", "选修")
/**
 * 5 个逻辑列的屏宽权重（合计 4.95）。
 *
 * 2026-11-15 真机二次校准：初版 1.05/1.0/1.5/0.62/0.78 把「选修」列压到 56dp 左右，
 * 「限制性选修课（限修课）」被截成「限修课…」。观察真机实际内容宽度后重分：
 *   · 课程性质最长 7 字（专业限修课（专业方向课）换行两行即可）→ 1.5 → 1.35
 *   · 必修列只需放「27.5」这类 4 字符数字 → 0.62 → 0.50
 *   · 把省下的宽度全部给选修列（它有「限制性选修课（限修课）/非限制性选修课 通识选修课」这种长名）→ 0.78 → 1.15
 */
private val CREDIT_WEIGHTS = listOf(1.0f, 0.95f, 1.35f, 0.50f, 1.15f)

/** 第 4 列起的选修子类名（取自末行表头），用于把长名带进数据单元格 */
private fun creditSubNames(rows: List<List<String>>, cols: Int, headerRows: Int): List<String> {
    val head = rows.getOrNull(headerRows - 1) ?: return emptyList()
    return (4 until cols).map { s -> head.getOrElse(s) { "" }.trim() }
}

/** 空值仍是「——」，数据诚实（不改 0、不留空白） */
private fun creditCell(row: List<String>, j: Int): String {
    val v = row.getOrElse(j) { "" }.trim()
    return if (v.isEmpty()) "——" else v
}

/** 选修列：合并第 4、5 列选修子列，子类全称带进单元格；表头为空的合并备注列（长说明）删掉；全空时显示「——」 */
private fun mergeElective(row: List<String>, cols: Int, subNames: List<String>): String {
    val parts = mutableListOf<String>()
    for (s in 4 until cols) {
        val v = row.getOrElse(s) { "" }.trim()
        if (v.isEmpty() || v == "—" || v == "——") continue
        val name = subNames.getOrNull(s - 4).orEmpty().trim()
        if (name.isEmpty()) continue // 表头为空的合并备注列：长说明删掉，不进选修列
        parts += "$name $v"
    }
    return if (parts.isEmpty()) "——" else parts.joinToString("\n")
}

/** 学分结构表单元格：按 weight 分配屏宽，数字列右对齐、文字列左对齐，长文最多 3 行 */
@Composable
private fun RowScope.CreditCell(
    text: String,
    weight: Float,
    isHeader: Boolean,
    right: Boolean,
) {
    val t = InkTokens.current
    Box(
        Modifier
            .weight(weight)
            .heightIn(min = 30.dp)
            .background(if (isHeader) t.cardAlt else t.card)
            .border(Stroke.hairline, t.outline)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = 9.sp,
            lineHeight = 13.sp,
            color = if (isHeader) t.ink else t.inkSoft,
            fontWeight = if (isHeader) FontWeight.Bold else FontWeight.Normal,
            textAlign = if (right) TextAlign.End else TextAlign.Start,
            maxLines = if (isHeader) 1 else 3,
            overflow = TextOverflow.Ellipsis,
            softWrap = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * 原表渲染：保留行列，横向可滚（表头随表一起滚）。用于各学期学分分配表等 >5 列的表。
 *
 * 表格类硬要求（票 09 复审）：
 * 1. 列宽固定（同一个 `j → 列宽` 映射同时用于表头与数据，不会写两套）
 * 2. 单元格可换行，长文最多 3 行再省略（表头放宽到 4 行，防止长表头被吃）
 * 3. 数字列右对齐、文字列左对齐
 * 4. 空值原样（空格子=原表为空，绝不填 0）
 */
@Composable
private fun RawTable(rows: List<List<String>>) {
    val t = InkTokens.current
    val cols = rows.maxOfOrNull { it.size } ?: 0
    val headerRows = leadingHeaderRows(rows)
    val numeric = BooleanArray(cols) { j -> isNumericColumn(rows, headerRows, j) }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            Column {
                rows.forEachIndexed { i, row ->
                    Row {
                        for (j in 0 until cols) {
                            val cell = row.getOrElse(j) { "" }.trim()
                            val isHeader = i < headerRows
                            val right = numeric[j]
                            Box(
                                Modifier
                                    .width(columnWidth(j, right))
                                    .heightIn(min = 30.dp)
                                    .background(if (isHeader) t.cardAlt else t.card)
                                    .border(Stroke.hairline, t.outline)
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    cell,
                                    fontSize = 9.sp,
                                    lineHeight = 13.sp,
                                    color = if (isHeader) t.ink else t.inkSoft,
                                    fontWeight = if (isHeader) FontWeight.Bold else FontWeight.Normal,
                                    textAlign = if (right) TextAlign.End else TextAlign.Start,
                                    maxLines = if (isHeader) 4 else 3,
                                    overflow = TextOverflow.Ellipsis,
                                    softWrap = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
        Text(
            "表头按原文照排；空格子=原表为空",
            fontSize = 9.sp,
            color = t.inkFaint,
        )
    }
}

/** 表头行数：以「教育环节 / 学期」开头，或首格为空的续行；碰到第一行数据就停 */
private fun leadingHeaderRows(rows: List<List<String>>): Int {
    var n = 0
    for (row in rows) {
        val first = row.firstOrNull()?.trim().orEmpty()
        if (first.isEmpty() || first == "教育环节" || first == "学期") n++ else break
    }
    return n.coerceAtLeast(1)
}

/** 这一列是不是数字列：表头以下所有非空单元格都是数字 / 百分比 / 破折号 */
private fun isNumericColumn(rows: List<List<String>>, headerRows: Int, j: Int): Boolean {
    var seen = false
    for (i in headerRows until rows.size) {
        val c = rows[i].getOrElse(j) { "" }.trim()
        if (c.isEmpty() || c == "—" || c == "——") continue
        seen = true
        if (!CELL_NUMBER.matches(c)) return false
    }
    return seen
}

/** 列宽：首列放标签、数字列窄、其余文字列中等 —— 全部固定宽，长文换行不撑列 */
private fun columnWidth(j: Int, numeric: Boolean): Dp = when {
    numeric -> 56.dp
    j == 0 -> 88.dp
    else -> 72.dp
}

private val CELL_NUMBER = Regex("""^\d+(\.\d+)?%?$""")

/** 课程行：`课程代码 · 课程名` / `学分 · 学时 · 性质`；点击查大纲（票 10 入口） */
@Composable
private fun CourseRow(c: CurriculumCourse, onClick: () -> Unit) {
    val t = InkTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
            .background(t.key)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(c.name, fontSize = 12.5.sp, color = t.ink, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = listOf(c.credit.takeIf { it.isNotBlank() }?.let { "$it 学分" }.orEmpty(), c.code).filter { it.isNotBlank() }.joinToString(" · ")
            if (sub.isNotBlank()) Text(sub, fontSize = 10.sp, color = t.inkFaint, fontFamily = NumericFont)
        }
    }
}
