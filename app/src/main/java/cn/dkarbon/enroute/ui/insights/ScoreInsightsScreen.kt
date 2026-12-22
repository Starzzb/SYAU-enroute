package cn.dkarbon.enroute.ui.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.data.RichScoreCourse
import cn.dkarbon.enroute.data.RichScoreGroup
import cn.dkarbon.enroute.data.RichScores
import cn.dkarbon.enroute.data.ScoreInsightKind
import cn.dkarbon.enroute.ui.AppState
import cn.dkarbon.enroute.ui.ScoreInsightSlot
import cn.dkarbon.enroute.ui.TimetableViewModel
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.theme.Space

private val scoreKinds = arrayOf(
    ScoreInsightKind.ThisTerm,
    ScoreInsightKind.CourseProperty,
    ScoreInsightKind.Scheme,
    ScoreInsightKind.Unpassed,
)

private fun kindLabel(kind: ScoreInsightKind): String = when (kind) {
    ScoreInsightKind.ThisTerm -> "本学期"
    ScoreInsightKind.CourseProperty -> "课程性质"
    ScoreInsightKind.Scheme -> "方案分组"
    ScoreInsightKind.Unpassed -> "不及格"
}

/**
 * 成绩细读：四个只读分支各自缓存，切换只重画当前分支。
 * 合法空结果、加载中、读取失败是三个不同界面，不把「没读到」写成「没有成绩」。
 */
@Composable
fun ScoreInsightsScreen(
    ui: AppState,
    vm: TimetableViewModel,
    modifier: Modifier = Modifier,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val safeTab = tab.coerceIn(0, scoreKinds.lastIndex)
    val kind = scoreKinds[safeTab]
    Column(modifier.fillMaxSize()) {
        InsightTabs(
            labels = scoreKinds.map(::kindLabel),
            selected = safeTab,
            onSelect = { tab = it },
            modifier = Modifier.padding(horizontal = 18.dp),
        )
        val slot = ui.insights.scores[kind]
        when {
            slot != null && slot.loading && slot.data == null -> {
                InsightLoading(
                    text = if (kind == ScoreInsightKind.Unpassed) "正在读取不及格记录…" else "正在读取成绩明细…",
                )
            }

            slot?.data == null -> {
                val neverFetched = slot == null || (slot.fetchedAt == 0L && slot.msg.isBlank())
                InsightProblem(
                    title = if (neverFetched) "读取成绩明细" else "没读到成绩明细",
                    reason = if (neverFetched) {
                        "成绩只在手动读取时访问教务。切换分类不会自动发起请求。"
                    } else {
                        slot.msg.ifBlank { "这次没有拿到教务返回的内容。" }
                    },
                    onRetry = { vm.loadScoreInsights(kind, force = true) },
                    retryLabel = if (neverFetched) "读取" else "重新读取",
                )
            }

            else -> {
                key(kind) {
                    ScoreInsightsBody(
                        kind = kind,
                        slot = slot,
                        onRefresh = { vm.loadScoreInsights(kind, force = true) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ScoreInsightsBody(
    kind: ScoreInsightKind,
    slot: ScoreInsightSlot,
    onRefresh: () -> Unit,
) {
    val data = slot.data ?: return
    val t = InkTokens.current
    val listState = rememberLazyListState()
    val totalRows = data.groups.sumOf { it.courses.size }
    val kicker = when (kind) {
        ScoreInsightKind.ThisTerm -> "本学期 · 尚未归档的课程"
        ScoreInsightKind.CourseProperty -> "课程性质 · 必修与选修"
        ScoreInsightKind.Scheme -> "培养方案 · 按课组归档"
        ScoreInsightKind.Unpassed -> "未及格 · 只读名单"
    }
    val detail = when (kind) {
        ScoreInsightKind.ThisTerm -> "当前学期教务已回传的每门成绩。"
        ScoreInsightKind.CourseProperty -> "按课程性质分组，组内保留教务给出的每门成绩与单科绩点。"
        ScoreInsightKind.Scheme -> "按培养方案课组汇总，适合核对每类课程的得分情况。"
        ScoreInsightKind.Unpassed -> "教务返回的未及格课程。这里只展示缺少学分的记录，不代表评优或预警。"
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        item(key = "intro") {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
            ) {
                Text(
                    text = kicker,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.11.em,
                    color = t.brick,
                )
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = kindLabel(kind),
                            fontSize = 21.sp,
                            lineHeight = 27.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.04.em,
                            color = t.ink,
                        )
                    }
                    Text(
                        text = "$totalRows 条记录",
                        fontSize = 11.sp,
                        fontFamily = NumericFont,
                        color = t.inkFaint,
                    )
                    Spacer(Modifier.width(7.dp))
                    InsightRefreshAction(loading = slot.loading, onClick = onRefresh)
                }
                Spacer(Modifier.height(5.dp))
                Text(
                    text = detail,
                    modifier = Modifier.padding(end = 6.dp),
                    fontSize = 11.4.sp,
                    lineHeight = 18.sp,
                    color = t.inkSoft,
                )
            }
        }
        if (slot.msg.isNotBlank()) {
            item(key = "notice") {
                InsightNotice(
                    text = slot.msg,
                    modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 8.dp),
                )
            }
        }
        if (totalRows == 0 || data.groups.isEmpty()) {
            item(key = "empty") {
                when (kind) {
                    ScoreInsightKind.Unpassed -> InsightEmpty(
                        title = "没有未及格记录",
                        detail = "教务正常返回了空名单，不是没有读到。\n有未及格课程时会按类别列在这里。",
                        positive = true,
                    )

                    ScoreInsightKind.ThisTerm -> InsightEmpty(
                        title = "这学期还没有成绩记录",
                        detail = "教务正常返回了空结果，出分之后会显示在这里。",
                    )

                    else -> InsightEmpty(
                        title = "这个分组还没有成绩记录",
                        detail = "教务正常返回了空列表。已出分的课程会在下一次读取时出现。",
                    )
                }
            }
        } else {
            itemsIndexed(
                items = data.groups.filter { it.courses.isNotEmpty() },
                key = { index, group -> "${kind.name}:$index:${group.title}" },
            ) { index, group ->
                ScoreGroupBlock(
                    kind = kind,
                    index = index,
                    group = group,
                    modifier = Modifier.padding(horizontal = 18.dp),
                )
            }
            item(key = "note") {
                InsightMethodNote(
                    title = "口径",
                    detail = methodDetail(kind),
                    modifier = Modifier.padding(horizontal = 18.dp),
                )
            }
        }
    }
}

private fun methodDetail(kind: ScoreInsightKind): String = when (kind) {
    ScoreInsightKind.ThisTerm ->
        "总评为空时只显示教务给出的状态，不按 0 分算；单科绩点为空时保留空白，不推断。"

    ScoreInsightKind.CourseProperty, ScoreInsightKind.Scheme, ScoreInsightKind.Unpassed ->
        "单科绩点只在教务给出分数时显示；这里的记录不汇总成平均绩点，也不据此推算专业排名。"
}

@Composable
private fun ScoreGroupBlock(
    kind: ScoreInsightKind,
    index: Int,
    group: RichScoreGroup,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    val count = group.courses.size
    val countLabel = group.courseCount?.let { " $it 门" } ?: " $count 门"
    Column(modifier.fillMaxWidth()) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            if (kind != ScoreInsightKind.ThisTerm) {
                Text(
                    text = (index + 1).toString().padStart(2, '0'),
                    modifier = Modifier.padding(end = 8.dp, bottom = 1.dp),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.08.em,
                    color = t.brick,
                    fontFamily = NumericFont,
                )
            }
            Text(
                text = insightClean(group.title).ifEmpty { kindLabel(kind) },
                modifier = Modifier.weight(1f),
                fontSize = 15.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.035.em,
                color = t.ink,
            )
            Text(
                text = if (kind == ScoreInsightKind.ThisTerm) "$count 条" else insightClean(countLabel),
                modifier = Modifier.padding(start = 8.dp, bottom = 1.dp),
                fontSize = 10.4.sp,
                color = t.inkFaint,
            )
        }
        if (kind != ScoreInsightKind.ThisTerm) {
            val meta = groupMeta(kind, group)
            if (meta.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = meta,
                    fontSize = 10.4.sp,
                    lineHeight = 16.sp,
                    color = t.inkFaint,
                )
            }
        }
        Spacer(Modifier.height(9.dp))
        InsightRule(color = t.ink.copy(alpha = 0.72f), height = 1.dp)
        group.courses.forEach { course ->
            ScoreCourseRow(kind, course)
        }
    }
}

private fun groupMeta(kind: ScoreInsightKind, group: RichScoreGroup): String {
    if (kind == ScoreInsightKind.ThisTerm) return ""
    val parts = ArrayList<String>(6)
    when (kind) {
        ScoreInsightKind.Unpassed -> {
            parts += "未及格 ${insightValue(group.failedCourseCount)} 门"
            insightClean(group.totalCredits).takeIf { it.isNotEmpty() }?.let { parts += "涉及 $it 学分" }
            insightClean(group.totalHours).takeIf { it.isNotEmpty() }?.let { parts += "$it 课时" }
        }

        else -> {
            val total = insightClean(group.totalCredits)
            val earned = insightClean(group.earnedCredits)
            if (total.isNotEmpty() || earned.isNotEmpty()) {
                parts += "已修 ${earned.ifEmpty { "—" }} / 应修 ${total.ifEmpty { "—" }} 学分"
            }
            val passed = insightClean(group.passedCourseCount)
            val failed = insightClean(group.failedCourseCount)
            if (passed.isNotEmpty() || failed.isNotEmpty()) {
                parts += "及格 ${passed.ifEmpty { "—" }} · 未及格 ${failed.ifEmpty { "—" }}"
            }
            insightClean(group.totalHours).takeIf { it.isNotEmpty() }?.let { parts += "$it 课时" }
        }
    }
    return parts.joinToString(" · ")
}

@Composable
private fun ScoreCourseRow(kind: ScoreInsightKind, course: RichScoreCourse) {
    val t = InkTokens.current
    val reading = scoreReading(course)
    val rowShape = RoundedCornerShape(6.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .drawBehind {
                drawLine(
                    color = t.rule.copy(alpha = 0.24f),
                    start = Offset(0f, size.height - 0.5.dp.toPx()),
                    end = Offset(size.width, size.height - 0.5f * density),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = course.name.ifBlank { "未命名课程" },
                fontSize = 13.8.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.015.em,
                color = t.ink,
            )
            val bits = ArrayList<String>(5)
            insightClean(course.courseNo).takeIf { it.isNotEmpty() }?.let { bits += "课程号 $it" }
            creditTag(course.credit)?.let { bits += it }
            insightClean(course.category).takeIf { it.isNotEmpty() }?.let { bits += it }
            insightClean(course.examType).takeIf { it.isNotEmpty() }?.let { bits += it }
            if (bits.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = bits.joinToString(" · "),
                    fontSize = 9.9.sp,
                    lineHeight = 14.5.sp,
                    color = t.inkFaint,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (kind == ScoreInsightKind.Unpassed) {
                val extra = listOfNotNull(
                    insightClean(course.term).takeIf { it.isNotEmpty() }?.let { "学期 $it" },
                    insightClean(course.sequence).takeIf { it.isNotEmpty() }?.let { "课序号 $it" },
                )
                if (extra.isNotEmpty()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = extra.joinToString(" · "),
                        fontSize = 9.6.sp,
                        color = t.inkFaint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(
            modifier = Modifier.widthIn(max = 108.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.Center,
        ) {
            val scoreColor = when {
                reading.failed -> t.brick
                reading.pending -> t.inkFaint
                else -> t.ink
            }
            Text(
                text = reading.value,
                fontSize = if (reading.numeric) 19.sp else 13.2.sp,
                lineHeight = if (reading.numeric) 23.sp else 19.sp,
                fontFamily = if (reading.numeric) NumericFont else null,
                fontWeight = if (reading.numeric) FontWeight.SemiBold else FontWeight.Medium,
                letterSpacing = if (reading.numeric) (-0.025).em else 0.025.em,
                color = scoreColor,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val gp = insightClean(course.gradePoint)
            if (kind != ScoreInsightKind.Unpassed && !reading.pending && gp.isNotEmpty()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "绩点 $gp",
                    fontSize = 9.2.sp,
                    fontFamily = NumericFont,
                    color = t.inkFaint,
                    maxLines = 1,
                )
            } else if (kind != ScoreInsightKind.Unpassed && !reading.pending) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "绩点未给",
                    fontSize = 9.2.sp,
                    color = t.inkFaint,
                    maxLines = 1,
                )
            }
        }
    }
}
