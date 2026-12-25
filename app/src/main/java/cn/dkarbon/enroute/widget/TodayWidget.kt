package cn.dkarbon.enroute.widget

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import cn.dkarbon.enroute.MainActivity
import cn.dkarbon.enroute.R
import cn.dkarbon.enroute.data.TimetableStore
import cn.dkarbon.enroute.ui.timetable.SchoolClock
import cn.dkarbon.enroute.ui.timetable.TermCalendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

/**
 * 4×2 课表小组件「霜青」。
 *
 * - 只读本机已缓存的课表、周次与当前时间；不登录、不联网，也不触发任何刷新请求。
 * - 课格为预渲染的半透明磨砂 PNG（细噪点、亮边、青瓷色晕），不是实时壁纸模糊。
 * - 显示规则全部在 [WidgetPlanner]，这里只负责把数据排成 Glance 界面。
 * - 课表/周次变化后由 [refresh] 主动重绘。
 */
class TodayWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val model = withContext(Dispatchers.IO) {
            val now = LocalDateTime.now()
            val timetable = runCatching { TimetableStore(context).load() }.getOrNull()
            val week = runCatching { TermCalendar(context).currentWeek() }.getOrNull()
            WidgetPlanner.build(
                timetable = timetable,
                now = now,
                week = week,
                summer = SchoolClock.isSummerTime(now.toLocalDate()),
            )
        }
        val dark = isNightMode(context)
        provideContent {
            FrostWidgetBody(model, dark, context, LocalSize.current.height.value)
        }
    }

    private fun isNightMode(context: Context): Boolean {
        val mode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mode == Configuration.UI_MODE_NIGHT_YES
    }
}

private data class FrostPalette(
    val fg: Color,
    val soft: Color,
    val faint: Color,
    /** 当前课格是三张里唯一的实心高亮，文字使用对应的反色。 */
    val onNow: Color,
    val onNowSoft: Color,
    val onNowFaint: Color,
)

private val LightPalette = FrostPalette(
    fg = Color(0xFF12363A),
    soft = Color(0xFF345A60),
    faint = Color(0xFF617F86),
    onNow = Color(0xFFF0FCFA),
    onNowSoft = Color(0xFFD0F3EF),
    onNowFaint = Color(0xFFB4E2DF),
)

private val DarkPalette = FrostPalette(
    fg = Color(0xFFEAF6F3),
    soft = Color(0xFFC0D8D8),
    faint = Color(0xFF91AFB6),
    onNow = Color(0xFF063438),
    onNowSoft = Color(0xFF0B4A4E),
    onNowFaint = Color(0xFF14575C),
)

/**
 * 桌面宿主的格子高度并不统一：OriginOS 的 5 列网格只给 4×2 约 107dp，
 * 旧机按 140dp 左右绘制。按 Glance 提供的实际高度收紧留白和字号，避免课格被宿主裁切。
 */
internal data class FrostMetrics(
    val compact: Boolean,
    val rootVertical: Int,
    val rootHorizontal: Int,
    val headerGap: Int,
    val daySize: Int,
    val pillHeight: Int,
    val cardVertical: Int,
    val cardHorizontal: Int,
    val cardGap: Int,
    val innerGap: Int,
    val nameSize: Int,
    val pinSize: Int,
    val tagWidth: Int,
    val tagVertical: Int,
    val markSize: Int,
)

internal fun frostMetricsForHeight(heightDp: Float): FrostMetrics = if (heightDp < 132f) {
    FrostMetrics(
        compact = true, rootVertical = 6, rootHorizontal = 12, headerGap = 3,
        daySize = 24, pillHeight = 22, cardVertical = 4, cardHorizontal = 5,
        cardGap = 4, innerGap = 2, nameSize = 11, pinSize = 7,
        tagWidth = 26, tagVertical = 1, markSize = 28,
    )
} else {
    FrostMetrics(
        compact = false, rootVertical = 14, rootHorizontal = 16, headerGap = 8,
        daySize = 30, pillHeight = 27, cardVertical = 8, cardHorizontal = 6,
        cardGap = 6, innerGap = 6, nameSize = 12, pinSize = 8,
        tagWidth = 28, tagVertical = 2, markSize = 34,
    )
}

@Composable
private fun FrostWidgetBody(model: WidgetModel, dark: Boolean, context: Context, heightDp: Float) {
    val p = if (dark) DarkPalette else LightPalette
    val theme = if (dark) "dark" else "light"
    val openApp = actionStartActivity(Intent(context, MainActivity::class.java))
    val m = frostMetricsForHeight(heightDp)

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(
                ImageProvider(frostRes("bg", theme)),
                contentScale = ContentScale.FillBounds,
            )
            .clickable(openApp)
            .padding(horizontal = m.rootHorizontal.dp, vertical = m.rootVertical.dp),
    ) {
        Header(model, p, theme, m)
        Spacer(GlanceModifier.height(m.headerGap.dp))
        if (model.state == WidgetState.Classes) {
            ClassesBody(model, p, theme, m)
        } else {
            EmptyBody(model, p, theme, m)
        }
    }
}

@Composable
private fun Header(model: WidgetModel, p: FrostPalette, theme: String, m: FrostMetrics) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = GlanceModifier.defaultWeight(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = model.dayLabel,
                style = TextStyle(
                    color = ColorProvider(p.fg),
                    fontSize = m.daySize.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Serif,
                ),
                maxLines = 1,
            )
            Spacer(GlanceModifier.width(9.dp))
            Column {
                Text(
                    text = model.monthWeekdayLabel,
                    style = TextStyle(
                        color = ColorProvider(p.fg),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.height(2.dp))
                Text(
                    text = model.weekLabel,
                    style = TextStyle(color = ColorProvider(p.soft), fontSize = 9.sp),
                    maxLines = 1,
                )
            }
        }
        Spacer(GlanceModifier.width(6.dp))
        Row(
            modifier = GlanceModifier
                .width(86.dp)
                .height(m.pillHeight.dp)
                .background(
                    ImageProvider(frostRes("pill", theme)),
                    contentScale = ContentScale.FillBounds,
                )
                .padding(horizontal = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val dot = if (model.accentDot) "dot_active" else "dot_hollow"
            Image(
                provider = ImageProvider(frostRes(dot, theme)),
                contentDescription = null,
                modifier = GlanceModifier.size(10.dp),
            )
            Spacer(GlanceModifier.width(5.dp))
            Text(
                text = model.countLabel,
                style = TextStyle(
                    color = ColorProvider(p.soft),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ColumnScope.ClassesBody(model: WidgetModel, p: FrostPalette, theme: String, m: FrostMetrics) {
    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .defaultWeight(),
    ) {
        model.visible.forEachIndexed { index, item ->
            if (index > 0) Spacer(GlanceModifier.width(m.cardGap.dp))
            ClassCard(
                item = item,
                isNow = model.currentVisibleIndex == index,
                p = p,
                theme = theme,
                m = m,
            )
        }
    }
}

@Composable
private fun RowScope.ClassCard(item: WidgetClass, isNow: Boolean, p: FrostPalette, theme: String, m: FrostMetrics) {
    val fill = if (isNow) "now" else "well"
    val text = if (isNow) p.onNow else p.fg
    val soft = if (isNow) p.onNowSoft else p.soft
    val faint = if (isNow) p.onNowFaint else p.faint
    val pin = if (isNow) "pin_now" else "pin_normal"

    Column(
        modifier = GlanceModifier
            .defaultWeight()
            .fillMaxHeight()
            .background(
                ImageProvider(frostRes(fill, theme)),
                contentScale = ContentScale.FillBounds,
            )
            .padding(horizontal = m.cardHorizontal.dp, vertical = m.cardVertical.dp),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                // 三列时当前课格要同时容纳此刻签；只保留开始时间，避免被压成省略号。
                text = if (isNow) item.startLabel else "${item.startLabel}–${item.endLabel}",
                modifier = GlanceModifier.defaultWeight(),
                style = TextStyle(
                    color = ColorProvider(soft),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
            )
            if (isNow) {
                Spacer(GlanceModifier.width(3.dp))
                Box(
                    modifier = GlanceModifier
                        .width(m.tagWidth.dp)
                        .background(
                            ImageProvider(frostRes("tag", theme)),
                            contentScale = ContentScale.FillBounds,
                        )
                        .padding(horizontal = 4.dp, vertical = m.tagVertical.dp),
                ) {
                    Text(
                        text = "此刻",
                        style = TextStyle(
                            color = ColorProvider(text),
                            fontSize = 7.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(GlanceModifier.height(m.innerGap.dp))
        Text(
            text = item.name,
            style = TextStyle(
                color = ColorProvider(text),
                fontSize = m.nameSize.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 2,
        )
        Spacer(GlanceModifier.defaultWeight())
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                provider = ImageProvider(frostRes(pin, theme)),
                contentDescription = null,
                modifier = GlanceModifier.size(m.pinSize.dp),
            )
            Spacer(GlanceModifier.width(3.dp))
            Text(
                text = item.room,
                modifier = GlanceModifier.defaultWeight(),
                style = TextStyle(color = ColorProvider(faint), fontSize = 9.sp),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ColumnScope.EmptyBody(model: WidgetModel, p: FrostPalette, theme: String, m: FrostMetrics) {
    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .defaultWeight()
            .background(
                ImageProvider(frostRes("panel", theme)),
                contentScale = ContentScale.FillBounds,
            )
            .padding(horizontal = if (m.compact) 10.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            provider = ImageProvider(frostRes("mark", theme)),
            contentDescription = null,
            modifier = GlanceModifier.size(m.markSize.dp),
        )
        Spacer(GlanceModifier.width(7.dp))
        Column {
            Text(
                text = model.bodyTitle,
                style = TextStyle(
                    color = ColorProvider(p.fg),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 1,
            )
            Spacer(GlanceModifier.height(2.dp))
            Text(
                text = model.bodySubtitle,
                style = TextStyle(color = ColorProvider(p.soft), fontSize = 9.sp),
                maxLines = 1,
            )
        }
    }
}

private fun frostRes(name: String, theme: String): Int = when (name) {
    "bg" -> if (theme == "dark") R.drawable.widget_frost_bg_dark else R.drawable.widget_frost_bg_light
    "well" -> if (theme == "dark") R.drawable.widget_frost_well_dark else R.drawable.widget_frost_well_light
    "now" -> if (theme == "dark") R.drawable.widget_frost_now_dark else R.drawable.widget_frost_now_light
    "panel" -> if (theme == "dark") R.drawable.widget_frost_panel_dark else R.drawable.widget_frost_panel_light
    "pill" -> if (theme == "dark") R.drawable.widget_frost_pill_dark else R.drawable.widget_frost_pill_light
    "tag" -> if (theme == "dark") R.drawable.widget_frost_tag_dark else R.drawable.widget_frost_tag_light
    "dot_active" -> if (theme == "dark") R.drawable.widget_frost_dot_active_dark else R.drawable.widget_frost_dot_active_light
    "dot_hollow" -> if (theme == "dark") R.drawable.widget_frost_dot_hollow_dark else R.drawable.widget_frost_dot_hollow_light
    "mark" -> if (theme == "dark") R.drawable.widget_frost_mark_dark else R.drawable.widget_frost_mark_light
    "pin_normal" -> if (theme == "dark") R.drawable.widget_frost_pin_normal_dark else R.drawable.widget_frost_pin_normal_light
    "pin_now" -> if (theme == "dark") R.drawable.widget_frost_pin_now_dark else R.drawable.widget_frost_pin_now_light
    else -> error("未知的小组件霜青素材：$name")
}

/** 课表、周次或主题变化后刷新所有已放置的小组件。 */
suspend fun refresh(context: Context) {
    runCatching { TodayWidget().updateAll(context) }
}

class TodayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodayWidget()
}
