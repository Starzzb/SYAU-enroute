package cn.dkarbon.enroute.ui.academic

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.data.ScoreItem
import cn.dkarbon.enroute.data.SessionState
import cn.dkarbon.enroute.ui.AppState
import cn.dkarbon.enroute.ui.TimetableViewModel
import cn.dkarbon.enroute.ui.theme.InkTokenSet
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.user.DeskGlyphs
import androidx.compose.material3.Icon

/**
 * 成绩查询（2026-12-24 对齐 HTML 原型 `scoreScreen`）：
 * 评教提示 → 加权均分大卡 `.bigcard`（百分制加权进度条 + 右侧平均学分绩点，无源显示 —）→
 * 四格 `.minis`（已获学分 / 课程门数 / 最高分 / 不及格）→ 「成绩细读」入口 →
 * 学期筛选胶囊 → 只看不及格胶囊 → 学期标题 `.term` + `.scoreline` 列表。
 *
 * 数据诚实：教务没给绩点就不显示绩点数字（显示「—」）；均分只在全百分制且学分齐全时算。
 */
@Composable
fun ScoreScreen(
    ui: AppState,
    vm: TimetableViewModel,
    modifier: Modifier = Modifier,
    onOpenInsights: () -> Unit = {},
) {
    val t = InkTokens.current
    val canRenew = ui.sessionState != SessionState.None
    LaunchedEffect(canRenew) { if (canRenew) vm.refreshScoresIfStale() }

    var onlyFailed by rememberSaveable { mutableStateOf(false) }
    var selectedTerm by rememberSaveable { mutableStateOf("全部学期") }
    var detail by remember { mutableStateOf<ScoreItem?>(null) }
    var showDiag by remember { mutableStateOf(false) }

    val terms = remember(ui.scores) { ScoreRows.sortTerms(ui.scores.map { it.term.ifBlank { "学期未标注" } }).asReversed() }
    val activeTerm = if (selectedTerm == "全部学期" || selectedTerm in terms) selectedTerm else "全部学期"

    val termFiltered = remember(ui.scores, activeTerm) {
        if (activeTerm == "全部学期") ui.scores else ui.scores.filter { it.term.ifBlank { "学期未标注" } == activeTerm }
    }
    val shown = remember(termFiltered, onlyFailed) {
        if (onlyFailed) termFiltered.filter { it.failed } else termFiltered
    }
    val allStats = remember(ui.scores) { ScoreRows.termStats(ui.scores) }
    val grouped = remember(shown) {
        shown.groupBy { it.term.ifBlank { "学期未标注" } }
            .toList()
            .sortedByDescending { ScoreRows.termSortKey(it.first)?.first ?: 0 }
            .map { (term, list) -> Triple(term, list, ScoreRows.termStats(list)) }
    }
    val weightedGpa = ui.scoreStats.weightedGpa
    val earnedCredits = remember(ui.scores) {
        ui.scores.filter { !it.failed }.mapNotNull { it.creditValue }.let { vals ->
            if (vals.isEmpty()) null else vals.sum()
        }
    }
    val numericScores = remember(ui.scores) { ui.scores.mapNotNull { it.scoreValue } }
    val failedCount = remember(ui.scores) { ui.scores.count { it.failed } }

    Column(modifier.fillMaxSize()) {
        if (ui.scores.isEmpty()) {
            Column(Modifier.padding(16.dp)) {
                ScoreTopRow("成绩查询", loading = ui.scoresLoading, onRefresh = { vm.refreshScores() })
            }
            AcademicProblem(
                t = t,
                title = "成绩没读出来",
                reason = ui.scoresMsg,
                loggedIn = ui.loggedIn,
                onRetry = { vm.refreshScores() },
                onDiagnose = { showDiag = true },
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
            ) {
                item(key = "top") {
                    ScoreTopRow("成绩查询", loading = ui.scoresLoading, onRefresh = { vm.refreshScores() })
                }
                if (ui.scoresMsg.isNotBlank() && !ui.scoresMsg.startsWith("✅")) {
                    item(key = "eval-notice") {
                        val isEval = ui.scoresMsg.contains("评估") || ui.homeEvalBlocked
                        Box(
                            Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(t.brick.copy(alpha = if (t.isDark) 0.12f else 0.075f))
                                .padding(horizontal = 13.dp, vertical = 11.dp),
                        ) {
                            Text(
                                ui.scoresMsg,
                                fontSize = 12.2.sp,
                                lineHeight = 19.sp,
                                color = t.inkSoft,
                            )
                        }
                    }
                }

                // ── .bigcard 加权均分大卡 ──
                item(key = "bigcard") {
                    ScoreBigCard(t = t, weighted = allStats.weighted, average = allStats.average, gpa = weightedGpa)
                }

                // ── .minis 四格读数 ──
                item(key = "minis") {
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ScoreMini(t, "已获学分", earnedCredits?.let { fmtScoreNum(it) } ?: "—", Modifier.weight(1f))
                        ScoreMini(t, "课程门数", "${ui.scores.size}", Modifier.weight(1f))
                        ScoreMini(t, "最高分", numericScores.maxOrNull()?.let { fmtScoreNum(it) } ?: "—", Modifier.weight(1f))
                        ScoreMini(t, "不及格", "${failedCount} 门", Modifier.weight(1f), alert = failedCount > 0)
                    }
                }

                // ── 成绩细读入口 ──
                item(key = "insights-btn") {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.fillMaxWidth().height(44.dp)
                            .clip(RoundedCornerShape(10.dp)).background(t.key)
                            .clickable(onClick = onOpenInsights)
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("成绩细读 · 学期对比与分数段", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.ink, modifier = Modifier.weight(1f))
                        Icon(DeskGlyphs.ChevronRight, contentDescription = null, tint = t.inkFaint, modifier = Modifier.size(14.dp))
                    }
                }

                // ── 学期筛选 chips（横向可滑胶囊）──
                item(key = "term-chips") {
                    LazyRow(
                        Modifier.fillMaxWidth().padding(top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(listOf("全部学期") + terms, key = { "tc-$it" }) { term ->
                            ScoreChip(label = term, on = activeTerm == term, onClick = { selectedTerm = term })
                        }
                    }
                }
                item(key = "fail-chip") {
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp)) {
                        ScoreChip(label = "只看不及格", on = onlyFailed, onClick = { onlyFailed = !onlyFailed })
                        Spacer(Modifier.weight(1f))
                        Text(
                            "${shown.size} 条记录",
                            fontSize = 11.sp,
                            color = t.inkFaint,
                            modifier = Modifier.padding(top = 7.dp),
                        )
                    }
                }

                if (shown.isEmpty()) {
                    item(key = "empty-filter") {
                        Column(Modifier.fillMaxWidth().padding(vertical = 24.dp)) {
                            Text("没有符合条件的成绩", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.ink)
                            Spacer(Modifier.height(8.dp))
                            SheetAction(t = t, label = "显示全部", primary = false, onClick = { onlyFailed = false; selectedTerm = "全部学期" })
                        }
                    }
                }
                grouped.forEach { (term, list, st) ->
                    item(key = "th-$term") {
                        ScoreTermLabel(
                            term = term,
                            sub = buildString {
                                append("${list.size} 门")
                                ScoreRows.fmt(st.credits)?.let { append(" · $it 学分") }
                            },
                        )
                    }
                    items(list, key = { s -> "sc-" + s.code + s.name + s.term + s.raw.hashCode() }) { s ->
                        ScoreLineRow(t = t, score = s, onClick = { detail = s })
                    }
                }
                item(key = "foot-note") {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "成绩以教务系统为准；均分只在整组都是百分制且学分齐全时计算，不自行推算绩点。",
                        fontSize = 11.3.sp,
                        lineHeight = 17.5.sp,
                        color = t.inkFaint,
                    )
                }
            }
        }
    }

    detail?.let { s ->
        ScoreDetailSheet(t = t, score = s, onDismiss = { detail = null })
    }
    if (showDiag) {
        DiagnoseSheet(t = t, ui = ui, vm = vm, onDismiss = { showDiag = false })
    }
}

@Composable
private fun ScoreTopRow(title: String, loading: Boolean, onRefresh: () -> Unit) {
    val t = InkTokens.current
    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (loading) "$title · 刷新中…" else title, fontSize = 12.sp, color = t.inkFaint, modifier = Modifier.weight(1f))
        Box(
            Modifier.clip(RoundedCornerShape(8.dp)).background(t.key).clickable(onClick = onRefresh)
                .padding(horizontal = 12.dp, vertical = 7.dp),
        ) { Text("刷新", fontSize = 12.sp, color = t.ink) }
    }
}

@Composable
private fun ScoreBigCard(t: InkTokenSet, weighted: Double?, average: Double?, gpa: Double?) {
    val shownVal = weighted ?: average
    Column(
        Modifier.fillMaxWidth().padding(top = 4.dp)
            .clip(RoundedCornerShape(13.dp)).background(t.key)
            .padding(horizontal = 15.dp, vertical = 14.dp),
    ) {
        Text("加权平均分 · 全部学期", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = t.inkFaint)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                shownVal?.let { String.format(java.util.Locale.US, "%.1f", it) } ?: "—",
                fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, fontFamily = NumericFont,
                color = t.ink,
            )
            if (shownVal != null) {
                Text(" / 100", fontSize = 12.sp, fontFamily = NumericFont, color = t.inkFaint, modifier = Modifier.padding(bottom = 4.dp, start = 2.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(t.paper)) {
            if (shownVal != null) {
                val frac = (shownVal / 100.0).coerceIn(0.0, 1.0).toFloat()
                Box(Modifier.fillMaxWidth(frac).fillMaxSize().clip(RoundedCornerShape(50)).background(t.primary))
            }
        }
        Spacer(Modifier.height(7.dp))
        Row(Modifier.fillMaxWidth()) {
            Text(if (weighted != null) "百分制加权" else if (average != null) "算术平均分（未含学分权重）" else "含等级制或未齐学分，均分暂缺",
                fontSize = 10.5.sp, color = t.inkFaint, modifier = Modifier.weight(1f))
            Text(
                "平均学分绩点 ${gpa?.let { String.format(java.util.Locale.US, "%.2f", it) } ?: "—"}",
                fontSize = 10.5.sp, color = t.inkSoft,
            )
        }
    }
}

@Composable
private fun ScoreMini(t: InkTokenSet, label: String, value: String, modifier: Modifier, alert: Boolean = false) {
    Column(
        modifier.clip(RoundedCornerShape(11.dp)).background(t.key).padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        Text(label, fontSize = 10.5.sp, color = t.inkFaint, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Text(value, fontSize = 16.sp, fontWeight = FontWeight.Bold, fontFamily = NumericFont, color = if (alert) t.brick else t.ink, maxLines = 1)
    }
}

@Composable
private fun ScoreChip(label: String, on: Boolean, onClick: () -> Unit) {
    val t = InkTokens.current
    Box(
        Modifier.height(30.dp).clip(RoundedCornerShape(50))
            .background(if (on) t.ink else t.key)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 11.5.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) t.paper else t.inkSoft)
    }
}

@Composable
private fun ScoreTermLabel(term: String, sub: String) {
    val t = InkTokens.current
    Row(Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 16.dp, bottom = 2.dp), verticalAlignment = Alignment.Bottom) {
        Text(term, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = t.ink, modifier = Modifier.weight(1f))
        Text(sub, fontSize = 10.5.sp, color = t.inkFaint)
    }
}

/** 原型 `.scoreline`：左课名+属性学分，右分数（不及格砖红），点行开详情 */
@Composable
private fun ScoreLineRow(t: InkTokenSet, score: ScoreItem, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                score.name.ifBlank { "（未命名课程）" },
                fontSize = 14.2.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = t.ink,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                buildString {
                    if (score.category.isNotBlank()) append(score.category)
                    if (score.credit.isNotBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append("${score.credit} 学分")
                    }
                    if (isBlank()) append("—")
                },
                fontSize = 11.sp, color = t.inkFaint, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            score.score.ifBlank { score.grade.ifBlank { "—" } },
            fontSize = if (score.score.isNotBlank()) 20.sp else 13.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = if (score.score.isNotBlank()) NumericFont else null,
            color = if (score.failed) t.brick else t.ink,
        )
    }
}

private fun fmtScoreNum(v: Double): String = ScoreRows.fmt(v)?.let { it.removeSuffix(".0") } ?: "—"
