package cn.dkarbon.enroute.ui.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.data.RichScoreGroup
import cn.dkarbon.enroute.data.ScoreInsightKind
import cn.dkarbon.enroute.ui.AppState
import cn.dkarbon.enroute.ui.TimetableViewModel
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import java.util.Locale

private val scoreKinds = arrayOf(
    ScoreInsightKind.ThisTerm,
    ScoreInsightKind.CourseProperty,
    ScoreInsightKind.Scheme,
    ScoreInsightKind.Unpassed,
)

private fun kindLabel(kind: ScoreInsightKind): String = when (kind) {
    ScoreInsightKind.ThisTerm -> "本学期"
    ScoreInsightKind.CourseProperty -> "课程性质"
    ScoreInsightKind.Scheme -> "培养方案"
    ScoreInsightKind.Unpassed -> "未及格"
}

/**
 * 成绩细读（2026-12-24 对齐原型 `scoreInsightsScreen`）：
 * 顶部「按学期 / 按全部」胶囊切换 → 2×2 指标大卡 → 柱状图卡（学期均分 / 分数段分布）→ 明细 kv 卡；
 * 下方「教务专项名单」折叠区保留原有本学期 / 课程性质 / 方案 / 未及格接口读取与分组明细。
 *
 * 图表只基于本机已载入的真实成绩计算，无成绩不画假柱；绩点读不到写「—」。
 */
@Composable
fun ScoreInsightsScreen(
    ui: AppState,
    vm: TimetableViewModel,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    var modeIndex by rememberSaveable { mutableIntStateOf(0) }
    var byTerm = modeIndex == 0
    var specialOpen by rememberSaveable { mutableStateOf(false) }
    var specialTab by rememberSaveable { mutableIntStateOf(0) }

    val scores = ui.scores
    val numeric = remember(scores) { scores.mapNotNull { it.scoreValue } }
    val avg = remember(scores) {
        val st = cn.dkarbon.enroute.ui.academic.ScoreRows.termStats(scores)
        st.weighted ?: st.average
    }
    val gpa = ui.scoreStats.weightedGpa
    val maxScore = numeric.maxOrNull()
    val minScore = numeric.minOrNull()

    val termAvgs = remember(scores) {
        scores.groupBy { it.term.ifBlank { "学期未标注" } }
            .toList()
            .sortedWith { a, b ->
                val ka = cn.dkarbon.enroute.ui.academic.ScoreRows.termSortKey(a.first)?.first ?: 0
                val kb = cn.dkarbon.enroute.ui.academic.ScoreRows.termSortKey(b.first)?.first ?: 0
                ka.compareTo(kb)
            }
            .mapNotNull { (term, list) ->
                val st = cn.dkarbon.enroute.ui.academic.ScoreRows.termStats(list)
                val v = st.weighted ?: st.average
                v?.let { Triple(term, it, list.size) }
            }
    }
    val bands = remember(numeric) {
        val arr = intArrayOf(0, 0, 0, 0, 0)
        numeric.forEach { n ->
            when {
                n >= 90 -> arr[0]++
                n >= 80 -> arr[1]++
                n >= 70 -> arr[2]++
                n >= 60 -> arr[3]++
                else -> arr[4]++
            }
        }
        listOf("90-100", "80-89", "70-79", "60-69", "<60").zip(arr.toList())
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "mode-chips") {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("按学期", "按全部").forEachIndexed { idx, label ->
                    val on = idx == modeIndex
                    Box(
                        Modifier.clip(RoundedCornerShape(50))
                            .background(if (on) t.ink else t.key)
                            .clickable { modeIndex = idx }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(label, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) t.paper else t.inkSoft)
                    }
                }
            }
        }

        item(key = "grid") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InsightMetricCard("加权平均分", avg?.let { String.format(Locale.US, "%.1f", it) } ?: "—", Modifier.weight(1f))
                    InsightMetricCard("平均学分绩点", gpa?.let { String.format(Locale.US, "%.2f", it) } ?: "—", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InsightMetricCard("最高分", maxScore?.let { String.format(Locale.US, "%.0f", it) } ?: "—", Modifier.weight(1f))
                    InsightMetricCard("最低分", minScore?.let { String.format(Locale.US, "%.0f", it) } ?: "—", Modifier.weight(1f))
                }
            }
        }

        item(key = "sec-chart") { InsightSecTitle(if (byTerm) "各学期加权平均分" else "成绩分数段分布") }

        item(key = "chart") {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(t.key).padding(14.dp)) {
                if (byTerm) {
                    if (termAvgs.isEmpty()) {
                        Text("暂无可计算的成绩数据", fontSize = 12.sp, color = t.inkFaint)
                    } else {
                        val barMax = 100.0
                        Row(
                            Modifier.fillMaxWidth().height(128.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            termAvgs.forEachIndexed { i, (_, v, _) ->
                                Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                                    Text(String.format(Locale.US, "%.1f", v), fontSize = 10.sp, fontFamily = NumericFont, color = t.ink)
                                    Spacer(Modifier.height(4.dp))
                                    val h = (v / barMax * 76.0).coerceAtLeast(4.0).dp
                                    Box(Modifier.width(22.dp).height(h).clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp)).background(if (i == termAvgs.lastIndex) t.primary else t.inkSoft.copy(alpha = 0.45f)))
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            termAvgs.forEach { (term, _, _) ->
                                Text(
                                    term.take(9).removePrefix("20").replace("-", "/"),
                                    fontSize = 9.sp, color = t.inkFaint, textAlign = TextAlign.Center, maxLines = 1,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                } else {
                    if (numeric.isEmpty()) {
                        Text("暂无数值分数（等级制课程不计入分段）", fontSize = 12.sp, color = t.inkFaint)
                    } else {
                        val maxBand = bands.maxOf { it.second }.coerceAtLeast(1)
                        Row(
                            Modifier.fillMaxWidth().height(128.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            bands.forEach { (label, cnt) ->
                                Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                                    Text("$cnt", fontSize = 11.sp, fontFamily = NumericFont, color = t.ink)
                                    Spacer(Modifier.height(4.dp))
                                    val h = (cnt.toDouble() / maxBand * 76.0).coerceAtLeast(4.0).dp
                                    Box(Modifier.width(26.dp).height(h).clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp)).background(t.primary.copy(alpha = if (label == "<60" && cnt > 0) 1f else 0.85f)))
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            bands.forEach { (label, _) ->
                                Text(label, fontSize = 10.sp, color = t.inkFaint, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        item(key = "sec-detail") { InsightSecTitle(if (byTerm) "学期概览" else "分数段明细") }
        item(key = "detail-list") {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(t.key).padding(horizontal = 14.dp, vertical = 4.dp)) {
                if (byTerm) {
                    if (termAvgs.isEmpty()) Text("暂缺", fontSize = 12.sp, color = t.inkFaint, modifier = Modifier.padding(vertical = 12.dp))
                    termAvgs.forEach { (term, v, cnt) ->
                        InsightKv(term, "加权平均分 ${String.format(Locale.US, "%.1f", v)} · $cnt 门")
                    }
                } else {
                    val totalN = numeric.size.coerceAtLeast(1)
                    bands.forEach { (label, cnt) ->
                        val pct = if (numeric.isEmpty()) null else cnt * 100.0 / totalN
                        InsightKv(label, if (pct != null) "$cnt 门 · ${String.format(Locale.US, "%.0f", pct)}%" else "—")
                    }
                }
            }
        }

        // ── 保留原有教务专项接口入口（不自动联网，点了才读）──
        item(key = "special-head") {
            Row(
                Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(11.dp)).background(t.key)
                    .clickable { specialOpen = !specialOpen }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("教务专项名单（本学期 / 性质 / 课组 / 未及格）", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.ink, modifier = Modifier.weight(1f))
                Text(if (specialOpen) "收起" else "展开", fontSize = 11.sp, color = t.inkFaint)
            }
        }
        if (specialOpen) {
            item(key = "special-chips") {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    scoreKinds.forEachIndexed { idx, k ->
                        val on = idx == specialTab
                        Box(
                            Modifier.clip(RoundedCornerShape(50)).background(if (on) t.ink else t.key)
                                .clickable {
                                    specialTab = idx
                                    vm.loadScoreInsights(k, force = false)
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        ) {
                            Text(kindLabel(k), fontSize = 11.5.sp, color = if (on) t.paper else t.inkSoft)
                        }
                    }
                }
            }
            val kind = scoreKinds[specialTab.coerceIn(0, scoreKinds.lastIndex)]
            val slot = ui.insights.scores[kind]
            item(key = "special-body") {
                when {
                    slot?.loading == true && slot.data == null -> InsightLoading("正在读取${kindLabel(kind)}…")
                    slot?.data == null -> InsightProblem(
                        title = "读取${kindLabel(kind)}明细",
                        reason = slot?.msg?.ifBlank { "只在你点「读取」时访问教务。" } ?: "只在你点「读取」时访问教务。",
                        onRetry = { vm.loadScoreInsights(kind, force = true) },
                        retryLabel = "读取",
                    )
                    slot.data.groups.isEmpty() || slot.data.groups.sumOf { it.courses.size } == 0 -> {
                        Text(if (kind == ScoreInsightKind.Unpassed) "没有未及格记录" else "这个分组暂无成绩记录",
                            fontSize = 12.sp, color = t.inkSoft, modifier = Modifier.padding(vertical = 10.dp))
                    }
                    else -> {
                        slot.data.groups.filter { it.courses.isNotEmpty() }.forEach { group ->
                            ScoreGroupBlock(kind = kind, index = 0, group = group, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InsightMetricCard(label: String, value: String, modifier: Modifier = Modifier) {
    val t = InkTokens.current
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(t.key).padding(horizontal = 14.dp, vertical = 13.dp)) {
        Text(label, fontSize = 11.sp, color = t.inkFaint)
        Spacer(Modifier.height(6.dp))
        Text(value, fontSize = 26.sp, fontWeight = FontWeight.Bold, fontFamily = NumericFont, color = if (value == "—") t.inkFaint else t.ink)
    }
}

@Composable
private fun InsightSecTitle(text: String) {
    Text(text, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = InkTokens.current.ink, modifier = Modifier.padding(start = 2.dp, top = 8.dp))
}

@Composable
private fun InsightKv(k: String, v: String) {
    val t = InkTokens.current
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(k, fontSize = 12.sp, color = t.inkSoft, modifier = Modifier.weight(1f))
        Text(v, fontSize = 11.5.sp, fontFamily = NumericFont, color = t.ink)
    }
}

@Composable
private fun ScoreGroupBlock(
    kind: ScoreInsightKind,
    index: Int,
    group: RichScoreGroup,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(t.key).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(group.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.ink, modifier = Modifier.weight(1f))
            Text(groupMeta(kind, group), fontSize = 10.5.sp, fontFamily = NumericFont, color = t.inkFaint)
        }
        group.courses.forEach { c ->
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c.name, fontSize = 12.5.sp, color = t.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = listOf(c.category.orEmpty(), c.credit?.let { "${it}学分" }.orEmpty()).filter { it.isNotBlank() }.joinToString(" · ")
                    if (sub.isNotBlank()) Text(sub, fontSize = 10.sp, color = t.inkFaint)
                }
                Text(c.score ?: c.status ?: "—", fontSize = 15.sp, fontWeight = FontWeight.Bold, fontFamily = NumericFont, color = t.ink)
                val gp = c.gradePoint
                if (!gp.isNullOrBlank()) {
                    Spacer(Modifier.width(10.dp))
                    Text("绩点 $gp", fontSize = 10.sp, color = t.inkFaint)
                }
            }
        }
    }
}

private fun groupMeta(kind: ScoreInsightKind, group: RichScoreGroup): String {
    val parts = listOfNotNull(
        group.courseCount?.let { "$it 门" },
        group.earnedCredits?.let { "得 $it 学分" },
    )
    return if (parts.isEmpty()) "" else parts.joinToString(" · ")
}
