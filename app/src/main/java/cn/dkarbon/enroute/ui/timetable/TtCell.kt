package cn.dkarbon.enroute.ui.timetable

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.PathEffect
import cn.dkarbon.enroute.data.Course
import cn.dkarbon.enroute.ui.theme.InkTokens

/**
 * 课表格子（m41）：七条轴叠出来的渲染器。
 *
 * 与 [ErodedCard] 的分工：
 *   · 侵蚀那一条轴直接复用 [ErodedCard]（它的咬痕是 2026-11-17 主人点名调过的，
 *     不重写）；本文件只决定「要不要侵蚀、侵蚀成什么样」。
 *   · 其余六轴（形状 / 装饰 / 字段 / 角标 / 底色 / 动效）在这里叠。
 *
 * 硬约束（主人 m38 原话，别实现时忘了）：
 *   1. **侵蚀只褪色，不删卡**；2. **课名永远在最上层**；3. 数据缺就「暂缺 / —」。
 */
@Composable
fun TtCourseCell(
    course: Course,
    progress: Float,
    slots: TtSlots,
    tint: Int,
    onClickLabel: String,
    modifier: Modifier = Modifier,
    ghost: Boolean = false,
    food: Boolean = false,
) {
    val t = InkTokens.current
    val key = course.courseNo.ifBlank { course.name }
    val fam = Tt.famOf(key)

    val wash = when (tint) {
        1 -> t.cardAlt
        2 -> Color.Transparent
        // 墨底（第 4 档）：固定深墨，不跟家族色 —— 「夜读」要的是整片暗下去
        3 -> if (t.isDark) Color(0xFF0F0D0B) else Color(0xFF2A241D)
        else -> Tt.washOf(fam, t.isDark)
    }
    // 墨底上家族色按深色模式那一档取（更亮），否则脊与描边糊在底色里看不见；
    // 「单墨」用中性墨色替代家族彩，选「单墨」时底色、书脊、描边、角标全部去彩。
    val spineColor = when (tint) {
        1 -> t.inkSoft
        else -> Tt.spineOf(fam, t.isDark || tint == 3)
    }

    // 动效：呼吸只改「覆盖层」的透明度，不动卡片底色 —— 关掉它必须是像素级还原。
    // 这里返回 State 而不是 Float：在组合阶段读 .value，这张卡连同 body 那棵子树每帧重组一次；
    // 把读取推迟到 drawBehind（绘制阶段），重组降到 0，只剩一层重绘。
    val breathe = if (slots.motion == 0) null else {
        val tr = rememberInfiniteTransition(label = "cell")
        tr.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(2400, easing = LinearEasing),
                RepeatMode.Reverse,
            ),
            label = "breathe",
        )
    }

    val shape = shapeOf(slots.shape)
    val outlineOnly = slots.shape == 2 || slots.tone == 2
    val erodeProgress = when (slots.erosion) {
        0 -> 0f
        3 -> progress * 0.6f
        else -> progress
    }

    // 色块（shape = 3）是实底：字必须换成纸白，否则深底深字读不出来。
    // 这是原型 .cell.sh3 的口径（background: accent; color: #FFFDF7）。
    // 色块（家族色实底）与墨底都要反白字
    val block = (slots.shape == 3 && tint != 1) || tint == 3
    val paperInk = Color(0xFFFFFDF7)
    val textMain = if (block) paperInk else t.ink
    val textSoft = if (block) paperInk.copy(alpha = 0.86f) else t.inkSoft
    val textFaint = if (block) paperInk.copy(alpha = 0.72f) else t.inkFaint

    val body: @Composable () -> Unit = {
        Row(Modifier.fillMaxSize()) {
            if (slots.decor == 1) {
                Box(Modifier.width(3.dp).fillMaxHeight().background(spineColor))
            }
            Column(
                Modifier
                    .fillMaxHeight()
                    .weight(1f)
                    .padding(
                        start = if (slots.decor == 1) 5.dp else 4.5.dp,
                        top = 3.dp,
                        end = if (slots.decor == 7) 5.dp else 2.dp,
                        bottom = 2.5.dp,
                    ),
                verticalArrangement = if (slots.meta == 2) Arrangement.SpaceBetween else Arrangement.Top,
            ) {
                when (slots.meta) {
                    // 三行：课名 / 地点 / 教师
                    0 -> Column {
                        Name(course.name, textMain)
                        if (course.roomShort.isNotBlank()) {
                            Spacer(Modifier.height(1.dp))
                            Line(CourseFacts.shortPlace(course.roomShort), 8.sp, 9.5.sp, textSoft)
                        }
                        if (course.teacher.isNotBlank()) Line(course.teacher, 7.5.sp, 9.sp, textFaint)
                    }
                    // 同行：课名 + 「地点 · 教师」挤一行
                    1 -> Column {
                        Name(course.name, textMain)
                        val sub = listOf(
                            CourseFacts.shortPlace(course.roomShort).takeIf { it.isNotBlank() } ?: "",
                            course.teacher.takeIf { it.isNotBlank() } ?: "",
                        ).filter { it.isNotEmpty() }.joinToString(" · ")
                        if (sub.isNotEmpty()) Line(sub, 7.5.sp, 9.sp, textSoft, maxLines = 1)
                    }
                    // 底栏：课名贴顶，地点教师贴底
                    2 -> {
                        Name(course.name, textMain)
                        Column {
                            if (course.roomShort.isNotBlank()) {
                                Line(CourseFacts.shortPlace(course.roomShort), 7.5.sp, 9.sp, textSoft, maxLines = 1)
                            }
                            if (course.teacher.isNotBlank()) Line(course.teacher, 7.sp, 8.5.sp, textFaint, maxLines = 1)
                        }
                    }
                    // 只课名
                    else -> Name(course.name, textMain, maxLines = 2)
                }
            }
        }
    }

    Box(modifier.fillMaxSize()) {
        // 底色 + 形状 + 底纹装饰（淡底/斜纹画在文字之下）
        Box(
            Modifier
                .fillMaxSize()
                .clip(shape)
                // 色块是实底（原型 .cell.sh3）：底色取本门课的主色，字已换成纸白；
                // 实底再叠描边会显得脏，所以这一档不描边。
                .background(
                    when {
                        // 只有色块拿家族色铺满；墨底走 wash 的深墨，不能被涂成亮色
                        slots.shape == 3 && slots.tone != 1 -> spineColor
                        slots.tone == 2 -> Color.Transparent
                        else -> wash
                    },
                )
                .then(
                    when {
                        outlineOnly -> Modifier.border(1.dp, spineColor, shape)
                        // 只有实色色块不描边；单墨 / 墨底 / 细线 / 无色都有明确边线
                        slots.shape == 3 && slots.tone == 0 -> Modifier
                        // 硬卡：边线拉满不透明，直角 + 实边才是「硬朗」
                        slots.shape == 5 -> Modifier.border(
                            2.dp,
                            spineColor.copy(alpha = if (t.isDark) 0.95f else 0.85f),
                            shape,
                        )
                        else -> Modifier.border(
                            0.75.dp,
                            spineColor.copy(alpha = if (t.isDark) 0.55f else 0.30f),
                            shape,
                        )
                    },
                )
                // 便签（shape = 1）：左侧一条虚线缝，和方卡的实线边一眼能分开
                .then(if (slots.shape == 1) Modifier.dashLeft(spineColor) else Modifier)
                // 票根（shape = 6）：左右两侧各咬一个半圆缺口 + 一条齿孔线
                .then(if (slots.shape == 6) Modifier.ticketEdges(t.paper, spineColor) else Modifier)
                .decorLayer(slots.decor, spineColor, t.isDark)
                // 卡面质地（m64）：满铺底纹，画在底色之上、文字之下，永不吃字
                .texLayer(slots.tex, spineColor, t.isDark)
                .then(if (slots.erosion == 2) Modifier.diagVeil(progress, spineColor) else Modifier),
        )

        // 侵蚀（上褪 / 整块淡）：复用 ErodedCard 抽出来的咬痕画法
        if (slots.erosion == 1 || slots.erosion == 3) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(shape)
                    .then(erosionBrush(erodeProgress)),
            ) { body() }
        } else {
            Box(Modifier.fillMaxSize()) { body() }
        }

        // 角标
        when (slots.badge) {
            1 -> Box(Modifier.matchParentSize().foldCorner(spineColor))
            2 -> Box(Modifier.matchParentSize().stripeBand(spineColor))
        }

        // 呼吸 / 褪色呼吸：画在正文之上的极薄雾层（不遮字、不裁卡），浓度提到肉眼可辨。
        // 褪色呼吸用纸色薄雾，呼吸用家族色薄雾，两者单帧也能看出差别。
        if (breathe != null) {
            Box(
                Modifier
                    .matchParentSize()
                    .clip(shape)
                    .drawBehind {
                        val col = if (TtPresets.motionUsesPaperVeil(slots.motion)) paperInk else spineColor
                        drawRect(col.copy(alpha = TtPresets.motionAlpha(slots.motion, breathe.value)))
                    },
            )
        }

        // 卡角小暗记（原型：右上小幽灵、右下食物图标，尺寸压小不抢课名）
        if (ghost) {
            GhostMark(
                form = GhostForm.of(key),
                color = if (block) paperInk else spineColor,
                size = 12.dp,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 1.5.dp, end = 2.dp),
                alpha = 0.85f,
            )
        }
        if (food) {
            FoodIcon(
                food = Food.of(key),
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 2.dp, bottom = 2.dp).size(13.dp),
                eaten = if (slots.erosion != 0) progress else 0f,
            )
        }
    }
}

/**
 * 底纹（backdrop 轴）：0 无 / 1 横线 / 2 田垄 / 3 复相 / 4 纯色 / 5 方格。
 *
 * **与卡片严格对齐（主人 2026-12-26 点名）**：所有纵向周期一律以「大节行顶」
 * （含本行之前的时段条：第 i 行顶 = `i*rowH + bandsThrough(i)*bandH`）为基准，不再从 `y=0` 硬叠。
 * 时段条区域（上午/下午/晚上那三条窄带）保持干净、不铺横线与田垄，避免底纹和时段条、
 * 行分隔线叠成「两条靠得很近的线」。
 * `drift` 非 0 时仍按行高整周期平移（偏移 1 个 rowH 回到原位），只动底纹、不动格线。
 */
fun DrawScope.drawTtBackdrop(
    style: Int,
    drift: Float,
    axisW: Float,
    colW: Float,
    rowH: Float,
    bandH: Float,
    rule: Color,
    band: Color,
) {
    if (style == 0 || rowH <= 1f) return
    val right = size.width
    val bottom = size.height
    val shift = drift * rowH
    val bRule = rule.copy(alpha = (rule.alpha * 2.6f).coerceAtMost(0.5f))
    val lessons = backdropRowSegments(rowH, bandH)

    when (style) {
        1 -> {
            // 横线：只画在每个大节行顶（与行分隔线同一 y）
            for ((top, _) in lessons) {
                val yy = top + shift
                if (yy in 0f..bottom) drawLine(bRule, Offset(axisW, yy), Offset(right, yy), 1.2.dp.toPx())
            }
        }
        2 -> {
            // 田垄：隔行铺色带，边界严格等于行顶/行底，绝不跨时段条
            lessons.forEachIndexed { idx, (top, hh) ->
                if (idx % 2 == 0) {
                    val y0 = (top + shift).coerceIn(0f, bottom)
                    val y1 = (top + shift + hh).coerceIn(0f, bottom)
                    if (y1 > y0) drawRect(band, Offset(axisW, y0), Size(right - axisW, y1 - y0))
                }
            }
        }
        3 -> {
            // 复相：行内 1/3、2/3 处各一条细线，严格落在该行内（含漂移回绕后的归属行）
            for ((top, hh) in lessons) {
                for (k in 1..2) {
                    val yy = top + shift + hh * (k / 3f)
                    if (yy in 0f..bottom) {
                        drawLine(bRule.copy(alpha = bRule.alpha * 0.52f), Offset(axisW, yy), Offset(right, yy), 0.7.dp.toPx())
                    }
                }
            }
        }
        4 -> {
            drawRect(band.copy(alpha = (band.alpha * 2.6f).coerceAtMost(0.5f)), Offset(axisW, 0f), Size(right - axisW, bottom))
        }
        5 -> {
            // 方格：横线严格在行内四等分；竖线按列宽 4 等分并与列边界对齐
            val vStep = (colW / 4f).coerceAtLeast(6.dp.toPx())
            var x = axisW + vStep
            while (x < right - 1f) {
                drawLine(bRule.copy(alpha = bRule.alpha * 0.42f), Offset(x, 0f), Offset(x, bottom), 0.7.dp.toPx())
                x += vStep
            }
            for ((top, hh) in lessons) {
                for (k in 1..3) {
                    val yy = top + shift + hh * (k / 4f)
                    if (yy in 0f..bottom) {
                        drawLine(bRule.copy(alpha = bRule.alpha * 0.42f), Offset(axisW, yy), Offset(right, yy), 0.7.dp.toPx())
                    }
                }
            }
        }
    }
}

/**
 * 底纹用的「大节行区间」表：`List<(行顶 y, 行高)>`，共 6 项，顺序与真实 Column 完全一致。
 * 抽成纯函数供 JVM 单测直接断言：任意两行区间不重叠、相邻大节之间正好隔一条时段条。
 */
internal fun backdropRowSegments(rowH: Float, bandH: Float): List<Pair<Float, Float>> =
    (0..5).map { i -> gridRowTopY(i, rowH, bandH) to rowH }

/** 第 i 大节的真实行顶（含本行时段条），与 `gridRowTop` 完全同口径 */
internal fun gridRowTopY(i: Int, rowH: Float, bandH: Float): Float {
    val (rows, bands) = gridRowTop(i)
    return rowH * rows + bandH * bands
}

/**
 * 底纹缓移相位。返回 [State] 而不是 Float —— 调用方在 Canvas / drawBehind 里取 `.value`，
 * 这样 48 秒的 tween 只驱动重绘，不会让整块 `GridArea`（表头 + 7 列 + 全部课卡）逐帧重组。
 */
@Composable
fun backdropDrift(enabled: Boolean): State<Float> {
    if (!enabled) return remember { mutableFloatStateOf(0f) }
    val tr = rememberInfiniteTransition(label = "backdrop")
    return tr.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(TtPresets.BACKDROP_DRIFT_PERIOD_MS, easing = LinearEasing),
            RepeatMode.Restart,
        ),
        label = "drift",
    )
}

@Composable
private fun Name(text: String, color: Color, maxLines: Int = 3) {
    Text(
        text,
        fontSize = 9.5.sp,
        lineHeight = 11.sp,
        fontWeight = FontWeight.Medium,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        color = color,
    )
}

@Composable
private fun Line(
    text: String,
    size: androidx.compose.ui.unit.TextUnit,
    line: androidx.compose.ui.unit.TextUnit,
    color: Color,
    maxLines: Int = 1,
) {
    Text(
        text,
        fontSize = size,
        lineHeight = line,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        color = color,
    )
}

/** 形状轴：方卡 / 便签 / 细线 / 色块 / 标签 / 硬卡 / 票根 / 胶囊 */
fun shapeOf(shape: Int): Shape = when (shape) {
    0 -> RoundedCornerShape(4.dp)
    1 -> RoundedCornerShape(2.dp)
    2 -> RectangleShape
    3 -> RoundedCornerShape(2.dp)
    // 硬卡：0 圆角。硬朗农业的第一道门就是「全 0 圆角 + 实心边线」（HardTokens）
    5 -> RectangleShape
    // 标签：右上角切一个 10dp 的斜口（原型 border-radius: 0 10px 2px 0）
    4 -> RoundedCornerShape(topStart = 0.dp, topEnd = 10.dp, bottomEnd = 2.dp, bottomStart = 0.dp)
    // 票根：四角小圆角 + 左右腰内凹口（公共组件 EnrTicketShape，描边与裁剪同形）
    6 -> cn.dkarbon.enroute.ui.kit.EnrTicketShape
    // 胶囊：课名少的格子用它最省地方，12dp 圆角在 ~45dp 宽的格子里刚好「收成一颗豆」
    else -> RoundedCornerShape(12.dp)
}

/**
 * 票根（shape = 6）的齿孔线。
 *
 * 左右半圆缺口已经直接画进 [shapeOf] 的票根轮廓里（所以外描边会顺着缺口弯，不会横穿缺口）；
 * 这里只补一条右脊内侧的齿孔小点，像副券撕开的那条线。
 */
private fun Modifier.ticketEdges(paper: Color, ink: Color): Modifier = drawBehind {
    val w = size.width
    val h = size.height
    val cut = (h * 0.12f).coerceIn(4.dp.toPx(), 8.dp.toPx())
    val x = (w - 9.dp.toPx()).coerceAtLeast(cut * 1.8f)
    var y = cut + 4.dp.toPx()
    val step = 3.2.dp.toPx()
    val dotR = 0.65.dp.toPx()
    while (y < h - cut - 4.dp.toPx()) {
        drawCircle(ink.copy(alpha = 0.55f), dotR, Offset(x, y))
        y += step
    }
}

/**
 * 卡面质地（m64 的 [TtSlots.tex]）：0 无 / 1 点阵 / 2 细格 / 3 密斜纹 / 4 纸纤维。
 *
 * 与 [decorLayer] 的分工：装饰是**有方向的记号**（左脊、顶帽、角点、底线、淡底、三根斜纹），
 * 质地是**满铺的底**，两者可以叠加（票根 = 右脊 + 点阵）。浓度一律压在字之下：
 * 最重的一档也不超过 0.22 alpha，课名对比度不受影响。
 */
private fun Modifier.texLayer(tex: Int, color: Color, dark: Boolean): Modifier {
    if (tex == 0) return this
    val k = if (dark) 1.25f else 1f
    return drawBehind {
        val w = size.width
        val h = size.height
        when (tex) {
            // 点阵：7dp 步距的小圆点，像票据的防伪底
            1 -> {
                val step = 7.dp.toPx()
                val r = 0.75.dp.toPx()
                val c = color.copy(alpha = (0.20f * k).coerceAtMost(0.3f))
                var y = step * 0.5f
                while (y < h) {
                    var x = step * 0.5f
                    while (x < w) {
                        drawCircle(c, r, Offset(x, y))
                        x += step
                    }
                    y += step
                }
            }
            // 细格：8dp 方格，制图稿的坐标纸
            2 -> {
                val step = 8.dp.toPx()
                val sw = 0.6.dp.toPx()
                val c = color.copy(alpha = (0.16f * k).coerceAtMost(0.26f))
                var x = step
                while (x < w) {
                    drawLine(c, Offset(x, 0f), Offset(x, h), sw)
                    x += step
                }
                var y = step
                while (y < h) {
                    drawLine(c, Offset(0f, y), Offset(w, y), sw)
                    y += step
                }
            }
            // 密斜纹：4dp 步距的 45° 细线，与装饰轴那「三根粗斜线」拉开密度与粗细
            3 -> {
                val step = 4.5.dp.toPx()
                val sw = 0.9.dp.toPx()
                val c = color.copy(alpha = (0.15f * k).coerceAtMost(0.24f))
                var x = -h
                while (x < w) {
                    drawLine(c, Offset(x, h), Offset(x + h, 0f), sw)
                    x += step
                }
            }
            // 纸纤维：长短不一的横向细线，固定表逐帧一致（不闪）
            4 -> {
                val sw = 0.6.dp.toPx()
                val c = color.copy(alpha = (0.17f * k).coerceAtMost(0.26f))
                var i = 0
                var y = 3.dp.toPx()
                while (y < h) {
                    val seed = FIBER_SEEDS[i % FIBER_SEEDS.size]
                    val x0 = w * seed[0]
                    val len = w * seed[1]
                    drawLine(c, Offset(x0, y), Offset((x0 + len).coerceAtMost(w), y), sw)
                    y += 5.dp.toPx()
                    i++
                }
            }
        }
    }
}

/** 纸纤维的固定「起点 / 长度」表（占卡宽的比例）：逐帧一致，不会闪 */
private val FIBER_SEEDS = arrayOf(
    floatArrayOf(0.05f, 0.30f), floatArrayOf(0.55f, 0.28f), floatArrayOf(0.20f, 0.42f),
    floatArrayOf(0.70f, 0.22f), floatArrayOf(0.02f, 0.18f), floatArrayOf(0.40f, 0.36f),
    floatArrayOf(0.15f, 0.26f), floatArrayOf(0.62f, 0.32f), floatArrayOf(0.30f, 0.20f),
    floatArrayOf(0.08f, 0.38f), floatArrayOf(0.50f, 0.24f), floatArrayOf(0.24f, 0.30f),
)

/** 装饰轴里「面」的部分：顶帽 / 角点 / 底线 / 淡底 / 斜纹 / 右脊。左脊由正文 Row 前那 3dp 承担。 */
private fun Modifier.decorLayer(decor: Int, color: Color, dark: Boolean): Modifier = drawBehind {
    val w = size.width
    val h = size.height
    when (decor) {
        2 -> drawRect(color, Offset(0f, 0f), Size(w, 3.dp.toPx()))
        3 -> {
            val arm = w * 0.22f
            drawLine(color, Offset(w - arm, 0f), Offset(w, 0f), 2.dp.toPx())
            drawLine(color, Offset(w, 0f), Offset(w, arm), 2.dp.toPx())
        }
        4 -> drawRect(color, Offset(0f, h - 1.5.dp.toPx()), Size(w, 1.5.dp.toPx()))
        5 -> drawRect(color.copy(alpha = if (dark) 0.22f else 0.17f), Offset.Zero, Size(w, h))
        6 -> {
            // 斜纹：三根 45° 细线，压在文字之下，透明度低到不影响可读
            val step = w / 3f
            for (i in 0 until 3) {
                val x = step * (i + 0.5f)
                drawLine(
                    color.copy(alpha = if (dark) 0.28f else 0.24f),
                    Offset(x, 0f),
                    Offset(x + h * 0.6f, h),
                    3.dp.toPx(),
                )
            }
        }
        // 右脊（m64）：与左脊同一宽度与颜色，只是换到右侧 —— 让「票根 / 回执」这类
        // 右侧有齿孔的形状有一个配得上的收边，不用靠加宽左脊硬凑。
        7 -> drawRect(color, Offset(w - 3.dp.toPx(), 0f), Size(3.dp.toPx(), h))
    }
}

/** 侵蚀轴 = 斜线：一条从左上切到右下的半透明带，跟随进度右移 */
/** 形状轴的「便签」：左边一条虚线缝 */
private fun Modifier.dashLeft(color: Color): Modifier = drawBehind {
    val stroke = 1.5.dp.toPx()
    val inset = 1.dp.toPx()
    drawLine(
        color.copy(alpha = 0.8f),
        Offset(inset, inset),
        Offset(inset, size.height - inset),
        stroke,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f)),
    )
}

private fun Modifier.diagVeil(progress: Float, color: Color): Modifier = drawBehind {
    val p = progress.coerceIn(0f, 1f)
    if (p <= 0f) return@drawBehind
    val w = size.width
    val h = size.height
    val bandW = w * 0.55f
    val x = -bandW + (w + bandW) * p
    drawPath(
        Path().apply {
            moveTo(x, 0f)
            lineTo(x + bandW, 0f)
            lineTo(x + bandW - h * 0.5f, h)
            lineTo(x - h * 0.5f, h)
            close()
        },
        color.copy(alpha = 0.18f),
    )
}

/** 角标 = 折角：右上角一块 11dp 三角 */
private fun Modifier.foldCorner(color: Color): Modifier = drawBehind {
    val a = 11.dp.toPx()
    drawPath(
        Path().apply {
            moveTo(size.width - a, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width, a)
            close()
        },
        color.copy(alpha = 0.85f),
    )
}

/** 角标 = 斜纹带：右上角两条 45° 短斜线，只配「只课名」才不压字 */
private fun Modifier.stripeBand(color: Color): Modifier = drawBehind {
    val a = 9.dp.toPx()
    for (i in 0 until 2) {
        val off = a * (i + 1)
        drawLine(
            color.copy(alpha = 0.75f),
            Offset(size.width - off, 0f),
            Offset(size.width, off),
            1.5.dp.toPx(),
        )
    }
}
