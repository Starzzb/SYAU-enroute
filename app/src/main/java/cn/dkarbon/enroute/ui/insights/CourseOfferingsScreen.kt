package cn.dkarbon.enroute.ui.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.data.CourseOffering
import cn.dkarbon.enroute.data.CourseOfferingQuery
import cn.dkarbon.enroute.ui.AppState
import cn.dkarbon.enroute.ui.CourseOfferingsState
import cn.dkarbon.enroute.ui.TimetableViewModel
import cn.dkarbon.enroute.ui.home.HomeModel
import cn.dkarbon.enroute.ui.theme.InkTokenSet
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import kotlinx.coroutines.launch
import java.time.LocalDate

private val weekdayOptions = listOf(
    "" to "不限",
    "1" to "一",
    "2" to "二",
    "3" to "三",
    "4" to "四",
    "5" to "五",
    "6" to "六",
    "7" to "日",
)

/**
 * 全校开课只读查询：先给一页（20 条），底部手动翻页。
 * 查询条件只在点「查询」/键盘搜索时生效；输入中的文字不会自动发请求。
 */
@Composable
fun CourseOfferingsScreen(
    ui: AppState,
    vm: TimetableViewModel,
    modifier: Modifier = Modifier,
) {
    val state = ui.insights.courses
    val t = InkTokens.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var keyword by rememberSaveable { mutableStateOf("") }
    var teacher by rememberSaveable { mutableStateOf("") }
    var weekday by rememberSaveable { mutableStateOf("") }
    val termCode = HomeModel.currentTermCode(LocalDate.now(), ui.timetable?.term.orEmpty())

    val submit: () -> Unit = {
        if (!state.loading) {
            focus.clearFocus()
            scope.launch { listState.scrollToItem(0) }
            vm.searchOfferings(
                CourseOfferingQuery(
                    term = termCode,
                    keyword = keyword.trim(),
                    teacher = teacher.trim(),
                    weekday = weekday,
                ),
            )
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        item(key = "lookup") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, top = 5.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "本学期 · 全校开课",
                    modifier = Modifier.weight(1f),
                    fontSize = 10.sp,
                    color = t.inkFaint,
                )
                Text(
                    text = termCode.ifBlank { "学期待定" },
                    fontSize = 10.sp,
                    fontFamily = NumericFont,
                    color = t.inkSoft,
                    letterSpacing = 0.01.em,
                    maxLines = 1,
                )
            }
        }
        item(key = "form") {
            LookupBox(
                t = t,
                keyword = keyword,
                onKeyword = { keyword = it },
                teacher = teacher,
                onTeacher = { teacher = it },
                weekday = weekday,
                onWeekday = { weekday = it },
                loading = state.loading,
                focus = focus,
                onSubmit = submit,
                modifier = Modifier.padding(horizontal = 18.dp),
            )
        }
        when {
            state.loading && state.records.isEmpty() -> {
                item(key = "loading") {
                    InsightLoading(
                        text = "正在查询全校开课…",
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }

            state.records.isEmpty() && state.msg.isNotBlank() -> {
                item(key = "error") {
                    InsightProblem(
                        title = "没查到开课",
                        reason = state.msg,
                        onRetry = submit,
                        retryLabel = "重新查询",
                    )
                }
                item(key = "error-note") {
                    LookupReadOnlyNote(modifier = Modifier.padding(horizontal = 18.dp))
                }
            }

            state.records.isEmpty() && !state.loading && state.fetchedAt > 0L -> {
                item(key = "empty") {
                    InsightEmpty(
                        title = "没有符合条件的课程",
                        detail = "教务正常返回了 0 条。可以去掉星期或换一个更短的关键词再查。",
                        glyph = "0",
                    )
                }
                item(key = "empty-note") {
                    LookupReadOnlyNote(modifier = Modifier.padding(horizontal = 18.dp))
                }
            }

            state.records.isNotEmpty() -> {
                item(key = "result-head") {
                    ResultHead(state)
                }
                itemsIndexed(
                    items = state.records,
                    key = { index, item ->
                        "$index:${item.courseNo.orEmpty()}:${item.sequence.orEmpty()}"
                    },
                ) { index, offering ->
                    OfferingRow(
                        t = t,
                        offering = offering,
                        first = index == 0,
                        modifier = Modifier.padding(horizontal = 18.dp),
                    )
                }
                item(key = "more") {
                    OfferMoreFooter(
                        state = state,
                        onMore = { vm.loadMoreOfferings() },
                    )
                }
                item(key = "note") {
                    LookupReadOnlyNote(modifier = Modifier.padding(horizontal = 18.dp))
                }
            }
        }
    }
}

@Composable
private fun LookupBox(
    t: InkTokenSet,
    keyword: String,
    onKeyword: (String) -> Unit,
    teacher: String,
    onTeacher: (String) -> Unit,
    weekday: String,
    onWeekday: (String) -> Unit,
    loading: Boolean,
    focus: FocusManager,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(2.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(t.card)
            .border(1.dp, t.rule.copy(alpha = 0.62f), shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
        ) {
            LookupField(
                value = keyword,
                onValueChange = onKeyword,
                label = "课程名称 / 关键词",
                placeholder = "如：动物生物化学",
                onSearch = {
                    focus.clearFocus()
                    onSubmit()
                },
                modifier = Modifier
                    .weight(1.35f)
                    .padding(start = 11.dp, end = 11.dp, top = 8.dp, bottom = 9.dp),
            )
            Box(
                Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(t.rule.copy(alpha = 0.26f)),
            )
            LookupField(
                value = teacher,
                onValueChange = onTeacher,
                label = "教师",
                placeholder = "如：张明",
                onSearch = {
                    focus.clearFocus()
                    onSubmit()
                },
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 11.dp, end = 11.dp, top = 8.dp, bottom = 9.dp),
            )
        }
        InsightRule(color = t.rule.copy(alpha = 0.26f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 7.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                weekdayOptions.forEach { (value, label) ->
                    val on = value == weekday
                    Box(
                        modifier = Modifier
                            .height(26.dp)
                            .defaultMinSize(minWidth = 24.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (on) t.cardAlt else t.card)
                            .border(
                                1.dp,
                                if (on) t.ink else androidx.compose.ui.graphics.Color.Transparent,
                                RoundedCornerShape(4.dp),
                            )
                            .clickable { onWeekday(value) }
                            .padding(horizontal = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            fontSize = 10.5.sp,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                            color = if (on) t.ink else t.inkFaint,
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .height(30.dp)
                    .widthIn(min = 48.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (loading) t.ink.copy(alpha = 0.42f) else t.ink)
                    .clickable(enabled = !loading, onClick = onSubmit)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        color = t.paper,
                        strokeWidth = 1.5.dp,
                    )
                } else {
                    Text(
                        text = "查询",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.05.em,
                        color = t.paper,
                    )
                }
            }
        }
    }
}

@Composable
private fun LookupField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    Column(modifier) {
        Text(
            text = label,
            fontSize = 9.sp,
            lineHeight = 11.sp,
            letterSpacing = 0.08.em,
            color = t.inkFaint,
        )
        Spacer(Modifier.height(3.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .height(23.dp),
            singleLine = true,
            textStyle = TextStyle(
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Medium,
                color = t.ink,
            ),
            cursorBrush = SolidColor(t.brick),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            color = t.inkFaint.copy(alpha = 0.68f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            },
        )
    }
}

@Composable
private fun ResultHead(state: CourseOfferingsState) {
    val t = InkTokens.current
    val q = state.query
    val filtered = q != null && (
        q.keyword.isNotBlank() || q.teacher.isNotBlank() || q.weekday.isNotBlank()
        )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 19.dp, end = 19.dp, top = 14.dp, bottom = 5.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            text = "查询结果",
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.06.em,
            color = t.ink,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = if (filtered) "已筛选" else "本学期",
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = t.brick,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = "共 ${formatCount(state.total)} 门 · 已显示 ${state.records.size} 条",
            modifier = Modifier.padding(start = 8.dp),
            fontSize = 9.5.sp,
            fontFamily = NumericFont,
            color = t.inkFaint,
            maxLines = 1,
        )
    }
}

@Composable
private fun OfferingRow(
    t: InkTokenSet,
    offering: CourseOffering,
    first: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.Top) {
            Text(
                text = offering.name.ifBlank { "未命名课程" },
                modifier = Modifier.weight(1f),
                fontSize = 14.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.015.em,
                color = t.ink,
            )
            val credit = creditTag(offering.credits)
            if (credit != null) {
                Spacer(Modifier.width(8.dp))
                val tagShape = RoundedCornerShape(2.dp)
                Box(
                    Modifier
                        .clip(tagShape)
                        .border(1.dp, t.rule.copy(alpha = 0.58f), tagShape)
                        .padding(start = 5.dp, end = 5.dp, top = 2.dp, bottom = 1.dp),
                ) {
                    Text(
                        text = credit,
                        fontSize = 9.5.sp,
                        lineHeight = 13.5.sp,
                        fontFamily = NumericFont,
                        fontWeight = FontWeight.Medium,
                        color = t.inkSoft,
                        maxLines = 1,
                    )
                }
            }
        }
        val code = offeringCodeLine(offering)
        if (code.isNotEmpty()) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = code,
                fontSize = 9.2.sp,
                lineHeight = 14.7.sp,
                fontFamily = NumericFont,
                color = t.inkFaint,
                letterSpacing = 0.01.em,
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            FactLine(
                kind = FactIcon.Clock,
                text = meetingLabel(offering),
                modifier = Modifier.weight(1f),
            )
            FactLine(
                kind = FactIcon.Person,
                text = offering.teacher?.trim()?.takeIf { it.isNotEmpty() } ?: InsightMissing,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(5.dp))
        FactLine(kind = FactIcon.Pin, text = placeLabel(offering), modifier = Modifier.fillMaxWidth())
        val tags = listOf(offering.department, offering.category, offering.assessment)
            .mapNotNull { it?.trim()?.takeIf { s -> s.isNotEmpty() } }
        if (tags.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = tags.joinToString("  /  "),
                fontSize = 9.5.sp,
                lineHeight = 14.5.sp,
                color = t.inkFaint,
            )
        }
        Spacer(Modifier.height(12.dp))
        InsightRule(
            color = if (first) t.rule.copy(alpha = 0.6f) else t.rule.copy(alpha = 0.25f),
        )
    }
}

private enum class FactIcon { Clock, Person, Pin }

@Composable
private fun FactLine(
    kind: FactIcon,
    text: String,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    Row(modifier = modifier, verticalAlignment = Alignment.Top) {
        FactGlyph(
            kind = kind,
            color = t.inkFaint,
            modifier = Modifier.padding(top = 2.dp, end = 6.dp),
        )
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            fontSize = 10.8.sp,
            lineHeight = 16.8.sp,
            fontWeight = FontWeight.Medium,
            color = t.inkSoft,
        )
    }
}

@Composable
private fun FactGlyph(
    kind: FactIcon,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.size(12.dp)) {
        val s = size.minDimension
        val cx = size.width / 2f
        val cy = size.height / 2f
        val sw = 1.15.dp.toPx()
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (kind) {
            FactIcon.Clock -> {
                drawCircle(color, radius = s * 0.44f, center = Offset(cx, cy), style = stroke)
                drawLine(color, Offset(cx, cy), Offset(cx, cy - s * 0.23f), sw, StrokeCap.Round)
                drawLine(color, Offset(cx, cy), Offset(cx + s * 0.17f, cy + s * 0.11f), sw, StrokeCap.Round)
            }

            FactIcon.Person -> {
                drawCircle(color, radius = s * 0.18f, center = Offset(cx, cy - s * 0.20f), style = stroke)
                val p = Path().apply {
                    moveTo(cx - s * 0.37f, cy + s * 0.43f)
                    cubicTo(
                        cx - s * 0.31f, cy + s * 0.20f,
                        cx - s * 0.12f, cy + s * 0.14f,
                        cx, cy + s * 0.14f,
                    )
                    cubicTo(
                        cx + s * 0.12f, cy + s * 0.14f,
                        cx + s * 0.31f, cy + s * 0.20f,
                        cx + s * 0.37f, cy + s * 0.43f,
                    )
                }
                drawPath(p, color, style = stroke)
            }

            FactIcon.Pin -> {
                val p = Path().apply {
                    moveTo(cx, cy + s * 0.45f)
                    cubicTo(cx - s * 0.07f, cy + s * 0.32f, cx - s * 0.38f, cy + s * 0.14f, cx - s * 0.38f, cy - s * 0.04f)
                    cubicTo(cx - s * 0.38f, cy - s * 0.43f, cx + s * 0.38f, cy - s * 0.43f, cx + s * 0.38f, cy - s * 0.04f)
                    cubicTo(cx + s * 0.38f, cy + s * 0.14f, cx + s * 0.07f, cy + s * 0.32f, cx, cy + s * 0.45f)
                    close()
                }
                drawPath(p, color, style = stroke)
                drawCircle(color, radius = s * 0.14f, center = Offset(cx, cy - s * 0.08f), style = stroke)
            }
        }
    }
}

@Composable
private fun OfferMoreFooter(
    state: CourseOfferingsState,
    onMore: () -> Unit,
) {
    val t = InkTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 2.dp),
    ) {
        when {
            state.loadingMore -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 9.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        color = t.ink,
                        strokeWidth = 1.5.dp,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("正在加载下一页…", fontSize = 10.5.sp, color = t.inkFaint)
                }
            }

            state.msg.isNotBlank() -> {
                InsightNotice(
                    text = "${state.msg}；已显示的前 ${state.records.size} 条仍在下面",
                    modifier = Modifier.padding(bottom = 10.dp),
                )
                InsightSecondaryButton(
                    text = "重试加载下一页",
                    onClick = onMore,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            state.hasMore -> {
                val pageSize = state.pageSize.takeIf { it > 0 } ?: 20
                InsightSecondaryButton(
                    text = "加载下一页 · 每页 $pageSize 条",
                    onClick = onMore,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            else -> {
                Text(
                    text = "— 已展示当前条件下的 ${state.records.size} 条结果 —",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 3.dp, bottom = 2.dp),
                    fontSize = 9.5.sp,
                    fontFamily = NumericFont,
                    color = t.inkFaint,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    letterSpacing = 0.03.em,
                )
            }
        }
    }
}

@Composable
private fun LookupReadOnlyNote(modifier: Modifier = Modifier) {
    val t = InkTokens.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 14.dp),
    ) {
        InsightRule(color = t.rule.copy(alpha = 0.25f))
        Text(
            text = "全校开课只读查询，不提供选课、退课或占座。时间、地点、教师与考核方式均按排课记录原样显示；未排时间或地点时直接说明，不套用默认教室。",
            modifier = Modifier.padding(top = 10.dp),
            fontSize = 9.6.sp,
            lineHeight = 16.5.sp,
            color = t.inkFaint,
        )
    }
}
