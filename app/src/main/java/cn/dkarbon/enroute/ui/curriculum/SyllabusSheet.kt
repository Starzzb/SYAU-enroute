package cn.dkarbon.enroute.ui.curriculum

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.data.SyllabusContentState
import cn.dkarbon.enroute.data.SyllabusTableBlock
import cn.dkarbon.enroute.data.UrpOnlineSyllabus
import cn.dkarbon.enroute.data.UrpSyllabusSection
import cn.dkarbon.enroute.data.curriculum.SyllabusCacheLabels
import cn.dkarbon.enroute.data.curriculum.SyllabusCacheState
import cn.dkarbon.enroute.ui.AppState
import cn.dkarbon.enroute.ui.TimetableViewModel
import cn.dkarbon.enroute.ui.kit.DetailFieldRow
import cn.dkarbon.enroute.ui.kit.DetailScaffold
import cn.dkarbon.enroute.ui.kit.DetailSection
import cn.dkarbon.enroute.ui.kit.InkTinyLoader
import cn.dkarbon.enroute.ui.kit.PaperTex
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont

/**
 * 课程大纲浮层（2026-12-25 起在线按需缓存版）。
 *
 * 三处入口共用：课表/历年课表课程详情、培养方案课程行、我的已缓存大纲列表。
 * 挂在 `EnRouteRoot` 根 Box 上，由 `AppState.syllabusOpenId` 控制显隐，入口只调
 * `vm.openSyllabus(code, name)`（默认中文大纲）。
 *
 * 纪律：
 * - 只渲染**这门课自己在教务 syllabus_show 的正文**，不拿内置旧资产、别课内容顶替；
 * - 未缓存/下载中 → 显示读取/下载中；失败 → 明确失败 + 重试；
 * - 教务明确未填写 → 明确空态（英文不拿中文冒充）；
 * - 刷新失败但本机有旧正文 → 继续显示旧正文，顶部如实提示本次刷新失败；
 * - 大纲 HTML 不含课程名/课程号，标题与课程号用打开时传入/缓存里的元数据。
 */
@Composable
fun SyllabusSheet(ui: AppState, vm: TimetableViewModel, animateEntrance: Boolean = true) {
    val t = InkTokens.current
    if (ui.syllabusOpenId.isBlank()) return

    val detail = ui.syllabusDetail
    val lang = ui.syllabusOpenLang
    val langText = SyllabusCacheLabels.langLabel(lang)
    val title = ui.syllabusOpenName.ifBlank { "课程大纲" }
    val now = System.currentTimeMillis()
    val stamp = cn.dkarbon.enroute.data.CachePolicy.ageStamp(now, ui.syllabusDetailFetchedAt)
    val meta = listOfNotNull(
        ui.syllabusOpenKch.takeIf { it.isNotBlank() },
        langText,
        detail?.gradeLabel?.takeIf { it.isNotBlank() }?.let { "大纲年级 $it" },
    ).joinToString(" · ")
    val state = ui.syllabusDetailState

    DetailScaffold(
        backLabel = "课程大纲",
        tex = PaperTex.WEAVE,
        onBack = { vm.closeSyllabus() },
        animateEntrance = animateEntrance,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("课程大纲", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = t.inkSoft)
            Spacer(Modifier.weight(1f))
            Text(
                if (stamp.isNotBlank() && !ui.syllabusDetailLoading) "本机缓存 · $stamp" else "教务在线大纲",
                fontSize = 9.5.sp,
                fontFamily = NumericFont,
                color = t.inkFaint,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(title, fontSize = 19.sp, lineHeight = 27.sp, fontWeight = FontWeight.ExtraBold, color = t.ink)
        if (meta.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                meta,
                fontSize = 9.5.sp,
                letterSpacing = 0.04.em,
                fontFamily = NumericFont,
                color = t.inkFaint,
            )
        }
        Spacer(Modifier.height(10.dp))
        LanguageSegment(lang) { picked -> vm.switchSyllabusLang(picked) }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(t.ink))

        when {
            ui.syllabusDetailLoading -> Row(
                Modifier.fillMaxWidth().padding(top = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InkTinyLoader()
                Spacer(Modifier.width(8.dp))
                Text(
                    ui.syllabusDetailMsg.ifBlank { "正在读取大纲…" },
                    fontSize = 11.5.sp, color = t.inkSoft,
                )
            }

            state == SyllabusCacheState.READY &&
                detail != null &&
                detail.state == SyllabusContentState.READY -> OnlineSyllabusBody(detail, ui.syllabusDetailMsg)

            state == SyllabusCacheState.MISSING_ON_SERVER -> MissingOnServerBox(
                lang = lang,
                message = ui.syllabusDetailMsg,
                onRetry = { vm.retrySyllabus() },
            )

            else -> FailedOrNotCachedBox(
                failed = state == SyllabusCacheState.FAILED,
                message = ui.syllabusDetailMsg,
                onRetry = { vm.retrySyllabus() },
            )
        }

        if (!ui.syllabusDetailLoading &&
            (state == SyllabusCacheState.READY || state == SyllabusCacheState.MISSING_ON_SERVER)
        ) {
            Spacer(Modifier.height(18.dp))
            val source = SyllabusCacheLabels.sourceLabel(ui.syllabusDetailSource)
            val whenText = if (stamp.isNotBlank()) " · 本机缓存于 $stamp" else ""
            Text(
                "来源：$source$whenText · 仅本机缓存本人课程，不内置全校大纲",
                fontSize = 9.sp,
                lineHeight = 14.sp,
                color = t.inkFaint,
            )
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun LanguageSegment(lang: String, onPick: (String) -> Unit) {
    val t = InkTokens.current
    Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
        listOf("dg" to "中文大纲", "ywdg" to "英文大纲").forEach { (key, label) ->
            val on = lang == key
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (on) t.ink else t.key)
                    .clickable { if (!on) onPick(key) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    fontSize = 10.5.sp,
                    color = if (on) t.paper else t.inkSoft,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
        if (lang == "ywdg") {
            Text(
                "按需缓存",
                fontSize = 9.sp,
                color = t.inkFaint,
                modifier = Modifier.padding(top = 5.dp),
            )
        }
    }
}

@Composable
private fun MissingOnServerBox(lang: String, message: String, onRetry: () -> Unit) {
    val t = InkTokens.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .background(t.cardAlt)
            .border(cn.dkarbon.enroute.ui.theme.Stroke.hairline, t.outline)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Text(
            "当前课程尚未填写教学大纲",
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = t.ink,
        )
        Spacer(Modifier.height(5.dp))
        Text(
            message.ifBlank {
                if (lang == "ywdg") "英文教学大纲未在教务系统填写，不拿中文大纲冒充。"
                else "教务系统暂未填写中文教学大纲，不猜测、不编造正文。"
            },
            fontSize = 11.5.sp,
            lineHeight = 18.sp,
            color = t.inkSoft,
        )
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onRetry) {
            Text("重新检查", fontSize = 11.5.sp, color = t.primary, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun FailedOrNotCachedBox(failed: Boolean, message: String, onRetry: () -> Unit) {
    val t = InkTokens.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .background(t.cardAlt)
            .border(cn.dkarbon.enroute.ui.theme.Stroke.hairline, t.outline)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Text(
            if (failed) "大纲下载失败" else "本机尚未缓存这门大纲",
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = t.ink,
        )
        Spacer(Modifier.height(5.dp))
        Text(
            message.ifBlank { "联网同步后自动下载到本机，不使用安装包内置资产。" },
            fontSize = 11.5.sp,
            lineHeight = 18.sp,
            color = t.inkSoft,
        )
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onRetry) {
            Text(
                if (failed) "重试下载" else "立即下载到本机",
                fontSize = 11.5.sp, color = t.primary, fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun OnlineSyllabusBody(s: UrpOnlineSyllabus, msg: String) {
    val t = InkTokens.current
    if (msg.isNotBlank()) {
        Text(
            msg,
            fontSize = 11.sp,
            lineHeight = 17.sp,
            color = t.inkSoft,
            modifier = Modifier.padding(top = 12.dp),
        )
    }

    if (s.infoRows.isNotEmpty()) {
        DetailSection("课程信息") {
            s.infoRows.forEach { row -> DetailFieldRow(row.label, row.value, valueMono = false) }
        }
    }

    val sections = remember(s) { normalizedSections(s) }
    sections.forEach { sec ->
        DetailSection(sec.title) {
            if (sec.text.isNotBlank()) {
                Text(
                    sec.text,
                    fontSize = 12.sp,
                    lineHeight = 20.sp,
                    color = t.inkSoft,
                )
            }
            sec.tables.forEach { tbl ->
                if (sec.text.isNotBlank()) Spacer(Modifier.height(6.dp))
                OnlineTable(tbl)
            }
            if (sec.text.isBlank() && sec.tables.isEmpty()) {
                Text("原文这一节为空", fontSize = 10.5.sp, color = t.inkFaint)
            }
        }
    }
}

/** 兼容旧缓存/解析结果：没有分节时用标题+简介/教学目的+表格拼回；不编任何文字 */
private fun normalizedSections(s: UrpOnlineSyllabus): List<UrpSyllabusSection> {
    if (s.sections.isNotEmpty()) return s.sections
    val byTitle = s.tables.groupBy { it.title }
    return s.sectionTitles.map { title ->
        val text = when {
            title.contains("简介") || title.contains("课程描述") -> s.introText
            title.contains("教学目的") || title.contains("课程理念") -> s.purposeText
            else -> ""
        }
        UrpSyllabusSection(title = title, text = text, tables = byTitle[title].orEmpty())
    }
}

@Composable
private fun OnlineTable(tbl: SyllabusTableBlock) {
    val t = InkTokens.current
    if (tbl.headers.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            Column {
                Row {
                    tbl.headers.forEachIndexed { j, h -> TableCell(h, header = true, first = j == 0) }
                }
                tbl.rows.forEach { row ->
                    Row {
                        tbl.headers.indices.forEach { j ->
                            TableCell(row.getOrNull(j).orEmpty(), header = false, first = j == 0)
                        }
                    }
                }
            }
        }
        if (tbl.rows.isEmpty()) {
            Spacer(Modifier.height(3.dp))
            Text("原表只有表头，教务未填写明细", fontSize = 9.sp, color = t.inkFaint)
        }
    }
}

@Composable
private fun TableCell(text: String, header: Boolean, first: Boolean) {
    val t = InkTokens.current
    Box(
        Modifier
            .width(if (first) 132.dp else 104.dp)
            .heightIn(min = 26.dp)
            .background(if (header) t.cardAlt else t.card)
            .border(cn.dkarbon.enroute.ui.theme.Stroke.hairline, t.outline)
            .padding(horizontal = 3.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = if (header) 9.sp else 8.5.sp,
            lineHeight = 12.sp,
            color = if (header) t.ink else t.inkSoft,
            fontWeight = if (header) FontWeight.Bold else FontWeight.Normal,
            fontFamily = if (!header && !first) NumericFont else null,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}
