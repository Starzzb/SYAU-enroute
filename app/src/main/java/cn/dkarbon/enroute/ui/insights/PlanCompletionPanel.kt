package cn.dkarbon.enroute.ui.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.data.PlanCompletion
import cn.dkarbon.enroute.data.PlanTermProgress
import cn.dkarbon.enroute.ui.AppState
import cn.dkarbon.enroute.ui.PlanInsightSlot
import cn.dkarbon.enroute.ui.TimetableViewModel
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont

/**
 * 培养方案 · 完成情况（远程只读）。
 * 进标签才请求；汇总、课组、学期进度各用教务返回的原始口径，缺项写「暂缺」。
 */
@Composable
internal fun PlanCompletionPanel(
    ui: AppState,
    vm: TimetableViewModel,
    modifier: Modifier = Modifier,
) {
    val slot = ui.insights.plan
    when {
        slot.data == null && slot.loading -> {
            Box(modifier.fillMaxSize()) {
                InsightLoading(
                    text = "正在读取培养完成情况…",
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }

        slot.data == null -> {
            val neverFetched = slot.fetchedAt == 0L && slot.msg.isBlank()
            Box(modifier.fillMaxSize()) {
                InsightProblem(
                    title = if (neverFetched) "读取培养完成情况" else "没读到完成情况",
                    reason = if (neverFetched) {
                        "完成情况只在手动读取时访问教务。切换页面不会自动发起请求。"
                    } else {
                        slot.msg.ifBlank { "这次没有拿到教务返回的内容。" }
                    },
                    onRetry = { vm.refreshPlanCompletion() },
                    retryLabel = if (neverFetched) "读取" else "重新读取",
                )
            }
        }

        else -> PlanCompletionBody(
            slot = slot,
            data = slot.data,
            onRefresh = { vm.refreshPlanCompletion() },
            modifier = modifier,
        )
    }
}

@Composable
private fun PlanCompletionBody(
    slot: PlanInsightSlot,
    data: PlanCompletion,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            InsightRefreshAction(loading = slot.loading, onClick = onRefresh)
        }
        if (slot.msg.isNotBlank()) {
            InsightNotice(text = slot.msg, modifier = Modifier.padding(bottom = 8.dp))
        }
        PlanHero(t, data)
        PlanSectionHead(t, "方案总量", "教务汇总字段")
        PlanMetricGrid(t, data)
        PlanSectionHead(t, "课组完成", "不反推未修门数")
        PlanGroupStrip(t, data)
        data.lowestPendingGroupProgressPercent?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            Row(
                modifier = Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("未完成课组的最低进度", fontSize = 10.5.sp, color = t.inkFaint)
                Spacer(Modifier.width(5.dp))
                val shown = percentDisplay(raw) ?: InsightMissing
                Text(
                    text = shown,
                    fontSize = if (shown == InsightMissing) 10.5.sp else 11.sp,
                    fontFamily = if (shown == InsightMissing) null else NumericFont,
                    fontWeight = if (shown == InsightMissing) FontWeight.Normal else FontWeight.Medium,
                    color = if (shown == InsightMissing) t.inkFaint else t.inkSoft,
                )
            }
        }
        PlanSectionHead(t, "学期进度", "按教务原顺序 · ${data.terms.size} 条")
        if (data.terms.isEmpty()) {
            Text(
                text = "教务没有返回学期进度明细，这里不补空表。",
                modifier = Modifier.padding(vertical = 12.dp),
                fontSize = 10.6.sp,
                lineHeight = 17.sp,
                color = t.inkFaint,
            )
        } else {
            data.terms.forEach { term -> PlanTermRow(t, term) }
        }
        Text(
            text = "以上均为学校接口已返回的统计口径；缺项显示「暂缺」，不由成绩或课表另行推算。",
            modifier = Modifier.padding(top = 13.dp, bottom = 30.dp),
            fontSize = 9.6.sp,
            lineHeight = 16.5.sp,
            color = t.inkFaint,
        )
    }
}

@Composable
private fun PlanHero(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, data: PlanCompletion) {
    // passDetail 是「及格 56 门，未及格 0 门」这类文字，不是百分比，不能拿来当大号及格率。
    val rate = planPassRate(data)
    val detail = planPassNote(data)
    val shape = RoundedCornerShape(2.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(t.card)
            .border(1.dp, t.rule.copy(alpha = 0.6f), shape)
            .drawBehind {
                drawLine(
                    color = t.brick,
                    start = Offset(1.5.dp.toPx(), 0f),
                    end = Offset(1.5.dp.toPx(), size.height),
                    strokeWidth = 3.dp.toPx(),
                )
            }
            .padding(start = 16.dp, end = 15.dp, top = 15.dp, bottom = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(Modifier.weight(1f)) {
                if (rate == InsightMissing) {
                    Text(
                        text = rate,
                        fontSize = 22.sp,
                        lineHeight = 28.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.03.em,
                        color = t.inkFaint,
                    )
                } else {
                    val number = rate.removeSuffix("%")
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = number,
                            fontSize = 38.sp,
                            lineHeight = 38.sp,
                            fontFamily = NumericFont,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.055).em,
                            color = t.ink,
                        )
                        if (rate.endsWith("%")) {
                            Text(
                                text = "%",
                                modifier = Modifier.padding(start = 2.dp, bottom = 1.dp),
                                fontSize = 16.sp,
                                lineHeight = 18.sp,
                                fontFamily = NumericFont,
                                fontWeight = FontWeight.Medium,
                                color = t.inkSoft,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "及格率 · 教务给出的汇总",
                    fontSize = 11.sp,
                    letterSpacing = 0.02.em,
                    color = t.inkFaint,
                )
                if (detail.isNotEmpty()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = detail,
                        fontSize = 10.2.sp,
                        lineHeight = 15.sp,
                        color = t.inkSoft,
                    )
                }
            }
            Column(
                modifier = Modifier.padding(start = 10.dp, bottom = 1.dp),
                horizontalAlignment = Alignment.End,
            ) {
                Text(
                    text = "${data.terms.size} 个学期",
                    fontSize = 12.sp,
                    fontFamily = NumericFont,
                    fontWeight = FontWeight.Medium,
                    color = t.inkSoft,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (data.terms.isEmpty()) "未返回进度明细" else "有学期进度记录",
                    fontSize = 10.sp,
                    color = t.inkFaint,
                )
            }
        }
    }
}

@Composable
private fun PlanSectionHead(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, title: String, trailing: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 20.dp, bottom = 8.dp, start = 1.dp, end = 1.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.11.em,
            color = t.ink,
        )
        Text(
            text = trailing,
            fontSize = 9.5.sp,
            fontFamily = NumericFont,
            color = t.inkFaint,
            maxLines = 1,
        )
    }
}

@Composable
private fun PlanMetricGrid(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, data: PlanCompletion) {
    val shape = RoundedCornerShape(2.dp)
    val rate = planPassRate(data)
    val cells = listOf(
        "总门数" to insightValue(data.totalCourseCount),
        "总学分" to insightValue(data.totalCredits),
        "总课时" to insightValue(data.totalHours),
        "方案内修读课程" to insightValue(data.inPlanCourseCount),
        "方案外修读课程" to insightValue(data.outPlanCourseCount),
        "及格率" to rate,
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(t.card)
            .border(1.dp, t.rule.copy(alpha = 0.48f), shape),
    ) {
        cells.chunked(3).forEachIndexed { rowIndex, row ->
            if (rowIndex > 0) InsightRule(color = t.rule.copy(alpha = 0.35f))
            Row(Modifier.fillMaxWidth()) {
                row.forEachIndexed { col, (label, raw) ->
                    Box(
                        Modifier
                            .weight(1f)
                            .drawBehind {
                                if (col < 2) {
                                    drawLine(
                                        color = t.rule.copy(alpha = 0.32f),
                                        start = Offset(size.width - 0.5.dp.toPx(), 0f),
                                        end = Offset(size.width - 0.5.dp.toPx(), size.height),
                                        strokeWidth = 1.dp.toPx(),
                                    )
                                }
                            },
                    ) {
                        PlanMetricCell(t, label, raw)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlanMetricCell(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, label: String, raw: String) {
    val missing = raw.isBlank() || raw == InsightMissing || raw == "—"
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .padding(start = 10.dp, end = 8.dp, top = 10.dp, bottom = 9.dp),
    ) {
        Text(
            text = label,
            fontSize = 9.8.sp,
            lineHeight = 13.sp,
            color = t.inkFaint,
            maxLines = 1,
            softWrap = false,
        )
        Spacer(Modifier.height(5.dp))
        if (missing) {
            Text(
                text = InsightMissing,
                fontSize = 12.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.03.em,
                color = t.inkFaint,
                maxLines = 1,
            )
        } else {
            Text(
                text = raw,
                fontSize = 17.sp,
                lineHeight = 21.sp,
                fontFamily = NumericFont,
                fontWeight = FontWeight.Medium,
                letterSpacing = (-0.025).em,
                color = t.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PlanGroupStrip(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, data: PlanCompletion) {
    val shape = RoundedCornerShape(2.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(t.card)
            .border(1.dp, t.rule.copy(alpha = 0.48f), shape),
    ) {
        PlanGroupCell(
            t = t,
            label = "已完成修读课组",
            raw = insightValue(data.completedGroupCount),
            color = t.ink,
            modifier = Modifier.weight(1f),
            divider = true,
        )
        PlanGroupCell(
            t = t,
            label = "未完成修读课组",
            raw = insightValue(data.pendingGroupCount),
            color = if (percentIsPositive(data.pendingGroupCount)) t.brick else t.inkFaint,
            modifier = Modifier.weight(1f),
            divider = false,
        )
    }
}

@Composable
private fun PlanGroupCell(
    t: cn.dkarbon.enroute.ui.theme.InkTokenSet,
    label: String,
    raw: String,
    color: Color,
    modifier: Modifier = Modifier,
    divider: Boolean,
) {
    val missing = raw == InsightMissing
    Column(
        modifier = modifier
            .drawBehind {
                if (divider) {
                    drawLine(
                        color = t.rule.copy(alpha = 0.32f),
                        start = Offset(size.width - 0.5.dp.toPx(), 0f),
                        end = Offset(size.width - 0.5.dp.toPx(), size.height),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
            }
            .padding(start = 13.dp, end = 10.dp, top = 11.dp, bottom = 10.dp),
    ) {
        Text(label, fontSize = 10.sp, lineHeight = 14.sp, color = t.inkFaint, maxLines = 1)
        Spacer(Modifier.height(3.dp))
        Text(
            text = if (missing) InsightMissing else raw,
            fontSize = if (missing) 12.sp else 20.sp,
            lineHeight = 24.sp,
            fontFamily = if (missing) null else NumericFont,
            fontWeight = if (missing) FontWeight.Medium else FontWeight.Medium,
            color = if (missing) t.inkFaint else color,
            maxLines = 1,
        )
    }
}

@Composable
private fun PlanTermRow(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, term: PlanTermProgress) {
    val rateText = percentDisplay(term.creditCompletionRate)
    val fraction = percentFraction(term.creditCompletionRate)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                drawLine(
                    color = t.rule.copy(alpha = 0.25f),
                    start = Offset(0f, size.height - 0.5.dp.toPx()),
                    end = Offset(size.width, size.height - 0.5.dp.toPx()),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            .padding(start = 1.dp, end = 1.dp, top = 13.dp, bottom = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = term.termLabel,
                modifier = Modifier.weight(1f),
                fontSize = 13.sp,
                lineHeight = 19.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.02.em,
                color = t.ink,
            )
            if (rateText == null) {
                Text(
                    text = "完成率暂缺",
                    modifier = Modifier.padding(start = 8.dp, top = 1.dp),
                    fontSize = 10.5.sp,
                    lineHeight = 16.sp,
                    color = t.inkFaint,
                    maxLines = 1,
                )
            } else {
                Text(
                    text = "学分完成率 $rateText",
                    modifier = Modifier.padding(start = 8.dp, top = 1.dp),
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    fontFamily = NumericFont,
                    fontWeight = FontWeight.Medium,
                    color = t.olive,
                    maxLines = 1,
                )
            }
        }
        if (fraction != null) {
            Spacer(Modifier.height(9.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .clip(RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp))
                    .background(t.rule.copy(alpha = 0.24f)),
            ) {
                if (fraction > 0f) {
                    Box(
                        Modifier
                            .fillMaxWidth(fraction)
                            .fillMaxHeight()
                            .background(t.olive),
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TermFact(t, "最低学分", term.minimumCredits, Modifier.weight(1f))
            TermFact(t, "已修学分", term.earnedCredits, Modifier.weight(1f))
            TermFact(t, "已修学时", term.earnedHours, Modifier.weight(1f))
            TermFact(
                t = t,
                label = "及格 / 未及格",
                raw = passFailPair(term.passedCourseCount, term.failedCourseCount),
                modifier = Modifier.weight(1f),
                alreadyCounted = false,
            )
        }
    }
}

@Composable
private fun TermFact(
    t: cn.dkarbon.enroute.ui.theme.InkTokenSet,
    label: String,
    raw: String?,
    modifier: Modifier = Modifier,
    alreadyCounted: Boolean = true,
) {
    val shown = if (alreadyCounted) insightValue(raw) else raw?.ifBlank { InsightMissing } ?: InsightMissing
    val missing = shown == InsightMissing
    Column(modifier) {
        Text(
            text = label,
            fontSize = 9.sp,
            lineHeight = 13.sp,
            color = t.inkFaint,
            maxLines = 1,
            softWrap = false,
        )
        Spacer(Modifier.height(1.dp))
        Text(
            text = shown,
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            fontFamily = if (missing) null else NumericFont,
            fontWeight = if (missing) FontWeight.Normal else FontWeight.Medium,
            color = if (missing) t.inkFaint else t.inkSoft,
            maxLines = 1,
        )
    }
}
