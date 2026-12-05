package cn.dkarbon.enroute.ui.ledger

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.data.feed.FeedItem
import cn.dkarbon.enroute.ui.feed.DeadlineTone
import cn.dkarbon.enroute.ui.feed.FeedRows
import cn.dkarbon.enroute.ui.theme.InkLevel
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.SerifFont
import cn.dkarbon.enroute.ui.theme.Space
import cn.dkarbon.enroute.ui.theme.feedChannelInk
import java.time.LocalDate

/**
 * 账页 v3 的展示件（只服务这套主题，不做通用化）。
 *
 * 设计来源：`docs/设计-账页v3-方案.md` §1.1 骨架图 + 批 1 修正：
 *   · 资讯流页边槽放**日期**（11-11）不放行号 —— 行号留给「我的」和设置目录；
 *   · 相邻条目之间加 1px 极淡分隔线（inkFaint 再降 alpha 到 0.5），缩进到正文左沿，
 *     组内最后一条之后不加。
 *
 * 这里的行是「排版语言」：层级只用位置 / 字号 / 字重 / 留白 / 颜色三档（ink / inkSoft / inkFaint），
 * 不画 Card、不画描边盒子、不画圆角阴影。
 */

/** 页边槽宽：放「11-11」这类 5 字符日期（10.5sp 衬线等宽），右对齐。行号「01」只需 22dp，日期要更宽。 */
val LedgerGutter = 34.dp

/**
 * 页边槽与正文之间的间隔（2026-11-15 加宽：真机日期「11-13」与标题贴死）。
 * 槽宽同步扩到 [LedgerGutter] + [LedgerGutterGap]，保证 10.5sp 日期仍单行不折行。
 */
val LedgerGutterGap = 10.dp

/** 账页数字：衬线 + tnum（等宽数字对齐）。正文仍用系统黑体，只有数字走衬线。 */
val LedgerTnum = TextStyle(fontFamily = SerifFont, fontFeatureSettings = "tnum")

/** 页眉日期「11-11」与空日期的占位：解析不到就显示「—」，绝不编日期。 */
internal fun ledgerDate(d: String): String =
    if (d.length >= 10) d.substring(5) else d.ifBlank { "—" }

/**
 * 整行按压态：行底色 +2% 墨（方案 §3 触区口径），无水波纹无胶囊。
 * 无卡之后热区靠整行承载，按压反馈要轻 —— 2% 是「知道点到了」的最低可感值。
 *
 * 2026-12-06 性能审计第 9 条：按压态原来用 `collectIsPressedAsState()` 在**组合期**读，
 * 每次按下/抬起都让整行重组一遍（账页一行里有课名、教室、时间、标记好几层）。
 * 改成在 `drawBehind` 里直接读 `interaction` 的当前值 —— 按压只重绘这一行的底色，
 * 一个 Composable 都不重组。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.ledgerPress(
    ink: Color,
    onClickLabel: String? = null,
    onLongClickLabel: String? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    // 注意是 State<Boolean> 而不是 `by` 出来的值：下面只在 drawBehind 里读 `.value`，
    // 属于绘制期读取 → 按压变化只让这一行重绘，不触发任何重组。
    val pressed = interaction.collectIsPressedAsState()
    val pressInk = remember(ink) { ink.copy(alpha = 0.02f) }
    return this
        .drawBehind { if (pressed.value) drawRect(pressInk) }
        .then(
            if (onLongClick != null) {
                Modifier.combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    onClickLabel = onClickLabel,
                    onLongClickLabel = onLongClickLabel,
                    onClick = onClick,
                    onLongClick = onLongClick,
                )
            } else {
                Modifier.clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClickLabel = onClickLabel,
                    onClick = onClick,
                )
            },
        )
}

/**
 * 常驻页眉：章节名 15sp/700 + 状态 11.5sp + 右侧「查」块 + 1dp 页眉线。
 * [onMore] 非空时在「查」左侧补一个「⋯」入口（密度切换/全部已读等旧功能的家）。
 */
@Composable
fun LedgerHeader(
    title: String,
    status: String,
    onSearch: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    onMore: (() -> Unit)? = null,
    /**
     * 把「⋯」按钮在根坐标里的矩形交出去。锚定浮层（`AnchoredCardOverlay`）靠它把卡片
     * 摆在按钮正下方、折角指回按钮 —— 浮层从哪来、点哪里回去，靠形态而不是文字。
     */
    onMoreAnchor: ((androidx.compose.ui.geometry.Rect) -> Unit)? = null,
) {
    val t = InkTokens.current
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = Space.l, end = Space.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = t.ink)
            Spacer(Modifier.weight(1f))
            Text(
                status,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                color = t.inkFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // 状态是页眉的定位注，给它一个上限宽，别把右侧入口挤掉
                modifier = Modifier.widthIn(max = 164.dp),
            )
            if (onMore != null) {
                Box(
                    Modifier
                        .size(48.dp)
                        .then(
                            if (onMoreAnchor != null) {
                                Modifier.onGloballyPositioned { onMoreAnchor(it.boundsInRoot()) }
                            } else {
                                Modifier
                            },
                        )
                        .clickable(onClickLabel = "更多操作", onClick = onMore),
                    contentAlignment = Alignment.Center,
                ) { Text("⋯", fontSize = 14.sp, color = t.inkSoft) }
            }
            if (onSearch != null) {
                Box(
                    Modifier.size(48.dp).clickable(onClickLabel = "搜索", onClick = onSearch),
                    contentAlignment = Alignment.Center,
                ) { Text("查", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.inkSoft) }
            }
        }
        // 页眉线用 inkFaint：夜里不发亮（方案 §3 深色口径）；浓度跟格线档位走（条目线 ×.90）
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(t.inkFaint.copy(alpha = InkLevel.scaledAlpha(InkLevel.current.rule, 0.90f))),
        )
    }
}

/**
 * 栏目名 11.5sp/500 + 短横线（导引线）+ 右端组条数。
 * 竞赛组可折叠：点击整行切换，收起时右侧箭头变「▸」。
 */
@Composable
fun LedgerGroupTitle(
    label: String,
    count: Int,
    collapsible: Boolean,
    collapsed: Boolean,
    modifier: Modifier = Modifier,
    onToggle: (() -> Unit)? = null,
) {
    val t = InkTokens.current
    Row(
        modifier
            .fillMaxWidth()
            // 吸顶时要把下面滚动上来的条目盖住，这里必须垫一层纸底（不是视觉容器框）
            .background(t.paper)
            .heightIn(min = 28.dp)
            .then(
                if (onToggle != null) {
                    Modifier.clickable(onClickLabel = "展开或折叠 $label", onClick = onToggle)
                } else {
                    Modifier
                },
            )
            .padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = t.inkSoft)
        Spacer(Modifier.width(8.dp))
        // 短横线：栏目名与条数之间的导引线，细且淡 —— 再淡一点就看不见，再重一点就成了表格线
        Box(
            Modifier
                .weight(1f)
                .height(1.dp)
                .background(t.inkFaint.copy(alpha = InkLevel.scaledAlpha(InkLevel.current.rule, 0.35f))),
        )
        Spacer(Modifier.width(8.dp))
        Text(count.toString(), fontSize = 11.5.sp, color = t.inkFaint, style = LedgerTnum)
        if (collapsible) {
            Spacer(Modifier.width(6.dp))
            Text(if (collapsed) "▸" else "▾", fontSize = 11.5.sp, color = t.inkFaint)
        }
    }
}

/**
 * 组间短横线：56dp 长、缩进到正文左沿（页边槽不画线）。
 * 与条目间的细分隔线不同：这条是「上一章结束」的标记，和 28dp 留白一起用。
 */
@Composable
fun LedgerGroupBreak(modifier: Modifier = Modifier) {
    val t = InkTokens.current
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.width(LedgerGutter + LedgerGutterGap))
        Box(
            Modifier
                .width(56.dp)
                .height(1.dp)
                .background(t.inkFaint.copy(alpha = InkLevel.scaledAlpha(InkLevel.current.rule, 0.50f))),
        )
    }
}

/**
 * 资讯条目行：页边槽日期 + 标题 17sp/600 + 摘要 13sp/22sp（最多 2 行）+ 元信息 11.5sp/16sp。
 *
 * 为什么摘要颜色用 inkSoft 而不是 inkFaint：摘要 13sp 是「第二正文」，inkFaint 在纸底只有 5.36:1，
 * 长句会累；inkSoft（8.73:1）读起来才不眯眼。元信息才是 inkFaint 的定位注。
 * 元信息里的**分类标签**例外：用频道语义强调色 [feedChannelInk]，其余（截止/平台状态/日期）仍 inkFaint。
 *
 * 已读条目整行退一档：标题 ink→inkFaint 且 SemiBold→Normal、摘要 inkSoft→inkFaint、分类标签退成 inkFaint；
 * 竞赛倒计时不褪色（剩 2 天是事实，不是状态）。
 *
 * @param compact 密度切换（原「紧凑卡」）：true 时只显示标题 + 元信息，摘要退场。
 * @param lastInGroup 组内最后一条之后不画分隔线（修正 B）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LedgerRow(
    item: FeedItem,
    today: LocalDate,
    compact: Boolean,
    lastInGroup: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    val lv = InkLevel.current.rule
    val haptic = LocalHapticFeedback.current
    val unread = item.readAt == null
    val title = if (item.titleTruncated) item.title.trimEnd('.', '…') + "…" else item.title
    val summary = item.summary.replace("id=\"vsb_content\">", "").trim()
    val dl = if (item.category == "竞赛") FeedRows.deadlineLabel(item, today) else null

    // 行体与分隔线分开两层：线要按「整行宽」算，画在内容 Column 里就会缩到正文栏里
    // （真机上看就是一条只到一半的短线）。
    Column(modifier.fillMaxWidth()) {
    Row(
        Modifier
            .fillMaxWidth()
            .ledgerPress(
                ink = t.ink,
                onClickLabel = "打开 ${item.title}",
                onLongClickLabel = "${item.title} 更多操作",
                onClick = onClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                },
            ),
        verticalAlignment = Alignment.Top,
    ) {
        // 页边槽：日期右对齐、衬线等宽（修正 A：资讯流不放行号）
        // 修正（2026-11-15）：日期与标题贴死，加 end=LedgerGutterGap 间隔；槽宽同步 +gap，
        // 保证 10.5sp 日期仍按原 34dp 排版宽单行排布、不折行。
        Box(
            Modifier.width(LedgerGutter + LedgerGutterGap).padding(top = 5.dp, end = LedgerGutterGap),
            contentAlignment = Alignment.TopEnd,
        ) {
            Text(
                ledgerDate(item.publishedAt),
                fontSize = 10.5.sp,
                lineHeight = 16.sp,
                color = t.inkFaint,
                style = LedgerTnum,
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 17.sp,
                lineHeight = 26.sp,
                fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                // 已读退后：不靠红点，靠标题颜色从 ink 降到 inkFaint + 字重退一档。
                // 原来降到 inkSoft —— 那正是摘要的颜色，已读标题和摘要同级、层级塌了。
                color = if (unread) t.ink else t.inkFaint,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!compact && summary.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    summary.take(100),
                    fontSize = 13.sp,
                    lineHeight = 22.sp,
                    color = if (unread) t.inkSoft else t.inkFaint,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.category,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = if (unread) feedChannelInk(item.category) else t.inkFaint,
                )
                if (dl != null) {
                    Text(" · ", fontSize = 11.5.sp, lineHeight = 16.sp, color = t.inkFaint)
                    Text(
                        dl.text,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = when (dl.tone) {
                            DeadlineTone.HOT -> t.brick
                            DeadlineTone.WARM -> t.amber
                            DeadlineTone.DEAD -> t.inkFaint
                        },
                        style = LedgerTnum,
                    )
                }
                if (item.platformState.isNotBlank()) {
                    Text(" · ", fontSize = 11.5.sp, lineHeight = 16.sp, color = t.inkFaint)
                    Text(item.platformState, fontSize = 11.5.sp, lineHeight = 16.sp, color = t.inkFaint)
                }
                Spacer(Modifier.weight(1f))
                if (item.starred) {
                    Text("藏", fontSize = 11.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, color = t.amber)
                }
            }
        }
    }
    if (!lastInGroup) {
        Spacer(Modifier.height(11.dp))
        // 条目边界（m35）：一条实线 + 线下一段灰晕。只画线不管「模糊」，条目之间看着
        // 还是一排字；灰晕把上一则收进纸里，下一则才干净地开始。缩进到正文左沿。
        Box(
            Modifier
                .fillMaxWidth()
                .padding(start = LedgerGutter + LedgerGutterGap)
                .height(InkLevel.ruleWidth(lv).dp)
                .background(
                    (if (InkLevel.usesInkFaint(lv)) t.inkFaint else t.outline)
                        .copy(alpha = InkLevel.ruleAlpha(lv)),
                ),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .padding(start = LedgerGutter + LedgerGutterGap)
                .height(8.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            t.outline.copy(alpha = InkLevel.scaledAlpha(lv, 0.10f)),
                            Color.Transparent,
                        ),
                    ),
                ),
        )
        Spacer(Modifier.height(9.dp))
    }
    }
}

/** 页脚入口（纯文字，无图标无胶囊）。 */
data class LedgerNavEntry(val label: String, val selected: Boolean, val onClick: () -> Unit)

/**
 * 页脚：1dp 线 + 纯文字三入口（48dp 触区）+ 右侧 folio。
 * 资讯页本批不挂它 —— 底部导航在 EnRouteRoot（ui/ 包，不在本批允许改动范围），
 * 这里先把件备好，等壳换骨架时直接用。
 */