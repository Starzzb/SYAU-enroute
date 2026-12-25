package cn.dkarbon.enroute.ui.user

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * 「我的 · 案头」用到的线稿小图标。
 *
 * material-icons-core 里没有的（线稿刷新 / 齿轮 / 右尖角 / 叠纸 / 人形 / 木鱼）都收在这里，
 * 不引 material-icons-extended；画布口径照 AppIcons（Color.Black 由 Icon 的 tint 覆盖）。
 */
object DeskGlyphs {


    private fun strokes(
        name: String,
        width: Float,
        height: Float,
        vararg paths: Pair<String, Float>,
    ): ImageVector {
        val b = ImageVector.Builder(
            name = name,
            defaultWidth = width.dp,
            defaultHeight = height.dp,
            viewportWidth = width,
            viewportHeight = height,
        )
        paths.forEach { (data, lineWidth) ->
            b.addPath(
                pathData = PathParser().parsePathString(data).toNodes(),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = lineWidth,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        return b.build()
    }

    /** 刷新：绕一圈的弧 + 箭头尖。加载时由调用方做旋转。 */
    val Refresh: ImageVector by lazy {
        strokes(
            "Refresh", 24f, 24f,
            "M21 12a9 9 0 1 1-2.64-6.36L21 8" to 1.65f,
            "M21 3.5V8h-4.5" to 1.65f,
        )
    }

    /** 齿轮：页眉唯一的常驻设置入口。 */
    val Settings: ImageVector by lazy {
        strokes(
            "Settings", 24f, 24f,
            "M12.22 2h-.44a2 2 0 0 0-2 2v.18a2 2 0 0 1-1 1.73l-.43.25a2 2 0 0 1-2 0l-.15-.08a2 2 0 0 0-2.73.73l-.22.38a2 2 0 0 0 .73 2.73l.15.1a2 2 0 0 1 1 1.72v.51a2 2 0 0 1-1 1.74l-.15.09a2 2 0 0 0-.73 2.73l.22.38a2 2 0 0 0 2.73.73l.15-.08a2 2 0 0 1 2 0l.43.25a2 2 0 0 1 1 1.73V20a2 2 0 0 0 2 2h.44a2 2 0 0 0 2-2v-.18a2 2 0 0 1 1-1.73l.43-.25a2 2 0 0 1 2 0l.15.08a2 2 0 0 0 2.73-.73l.22-.39a2 2 0 0 0-.73-2.73l-.15-.08a2 2 0 0 1-1-1.74v-.5a2 2 0 0 1 1-1.74l.15-.09a2 2 0 0 0 .73-2.73l-.22-.38a2 2 0 0 0-2.73-.73l-.15.08a2 2 0 0 1-2 0l-.43-.25a2 2 0 0 1-1-1.73V4a2 2 0 0 0-2-2z" to 1.55f,
            "M12 12m-3 0a3 3 0 1 0 6 0a3 3 0 1 0 -6 0" to 1.55f,
        )
    }

    /** 右尖角（16 画布）。 */
    val ChevronRight: ImageVector by lazy {
        strokes("ChevronRight", 16f, 16f, "m6 3.4 4.6 4.6L6 12.6" to 1.45f)
    }

    /** 返回（16 画布，大标题左侧）。 */
    val Back: ImageVector by lazy {
        strokes("Back", 16f, 16f, "M10 3.4 5.4 8 10 12.6" to 1.5f)
    }

    /** 「课表与教学」索引行的叠纸：前一张 + 错开一层的后一张露边。 */
    val Stack: ImageVector by lazy {
        strokes(
            "Stack", 28f, 24f,
            "M2.5 5.5a3 3 0 0 1 3-3h9.5a3 3 0 0 1 3 3v11.5a3 3 0 0 1-3 3H5.5a3 3 0 0 1-3-3z" to 1.4f,
            "M21.8 6.6v11.2a3 3 0 0 1-3 3H9.2" to 1.4f,
        )
    }

    /** 登录门禁卡上的人形轮廓。 */
    val PersonOutline: ImageVector by lazy {        strokes(
            "PersonOutline", 24f, 24f,
            "M12 8m-3.4 0a3.4 3.4 0 1 0 6.8 0a3.4 3.4 0 1 0 -6.8 0" to 1.5f,
            "M5.2 19.4c.6-3.3 3.3-5.4 6.8-5.4s6.2 2.1 6.8 5.4" to 1.5f,
        )
    }

    // ── 「常用功能」按钮区的图标（2026-12-23）：一律 24 画布线稿，统一 1.5 线宽 ──

    /** 考试安排：日历 + 一道对勾。 */
    val Exam: ImageVector by lazy {
        strokes(
            "Exam", 24f, 24f,
            "M4 6.5A2.5 2.5 0 0 1 6.5 4h11A2.5 2.5 0 0 1 20 6.5v11a2.5 2.5 0 0 1-2.5 2.5h-11A2.5 2.5 0 0 1 4 17.5z" to 1.5f,
            "M8 3v3.4M16 3v3.4M4 9.4h16" to 1.5f,
            "m9 14.2 2.1 2.1L15.2 12" to 1.6f,
        )
    }

    /** 成绩查询：三根柱子 + 一条地线。 */
    val Score: ImageVector by lazy {
        strokes(
            "Score", 24f, 24f,
            "M5 19V10.5M12 19V5M19 19v-6" to 1.7f,
            "M3 19.6h18" to 1.5f,
        )
    }

    /** 培养方案：一页纸 + 两道正文线。 */
    val Plan: ImageVector by lazy {
        strokes(
            "Plan", 24f, 24f,
            "M6.5 3.5h7L18 8v11.5a1.5 1.5 0 0 1-1.5 1.5h-10A1.5 1.5 0 0 1 5 19.5V5a1.5 1.5 0 0 1 1.5-1.5z" to 1.5f,
            "M13.5 3.5V8H18" to 1.5f,
            "M8.8 12.5h6.4M8.8 16h6.4" to 1.5f,
        )
    }

    /** 课表与教学：一张带行列线的课表。 */
    val Timetable: ImageVector by lazy {
        strokes(
            "Timetable", 24f, 24f,
            "M4 5.5A1.5 1.5 0 0 1 5.5 4h13A1.5 1.5 0 0 1 20 5.5v13a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 18.5z" to 1.5f,
            "M4 9h16M9.4 9v11M14.8 9v11" to 1.4f,
        )
    }

    /** 图书馆座位：一本摊开的书。 */
    val Library: ImageVector by lazy {
        strokes(
            "Library", 24f, 24f,
            "M12 6.6C10 5.2 7.5 4.8 4.5 5.1v13c3-.3 5.5.1 7.5 1.5 2-1.4 4.5-1.8 7.5-1.5v-13c-3-.3-5.5.1-7.5 1.5z" to 1.5f,
            "M12 6.6v13" to 1.4f,
        )
    }

    /** 校园地图：一个图钉。 */
    val MapPin: ImageVector by lazy {
        strokes(
            "MapPin", 24f, 24f,
            "M12 21c4.2-4.6 6-8 6-10.6A6 6 0 0 0 6 10.4C6 13 7.8 16.4 12 21z" to 1.5f,
            "M12 10.4m-2.2 0a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0-4.4 0" to 1.5f,
        )
    }

    /** 校园网费：三道无线弧 + 一个点。 */
    val Wifi: ImageVector by lazy {
        strokes(
            "Wifi", 24f, 24f,
            "M3.6 9.4a12.4 12.4 0 0 1 16.8 0" to 1.5f,
            "M6.6 13a8 8 0 0 1 10.8 0" to 1.5f,
            "M9.6 16.6a3.8 3.8 0 0 1 4.8 0" to 1.5f,
            "M12 19.6m-.7 0a.7.7 0 1 0 1.4 0a.7.7 0 1 0-1.4 0" to 1.5f,
        )
    }

    /** 自定义课程：方框里一个加号。 */
    val PlusBox: ImageVector by lazy {
        strokes(
            "PlusBox", 24f, 24f,
            "M5 5.5A1.5 1.5 0 0 1 6.5 4h11A1.5 1.5 0 0 1 19 5.5v13a1.5 1.5 0 0 1-1.5 1.5h-11A1.5 1.5 0 0 1 5 18.5z" to 1.5f,
            "M12 8.6v6.8M8.6 12h6.8" to 1.6f,
        )
    }

    /** 木鱼：鱼身轮廓 + 一道木纹 + 尾巴与气孔（34×30 画布）。 */
    val Fish: ImageVector by lazy {
        val b = ImageVector.Builder(
            name = "Fish",
            defaultWidth = 34.dp,
            defaultHeight = 30.dp,
            viewportWidth = 34f,
            viewportHeight = 30f,
        )
        listOf(
            "M4 19c0-6.5 5-11.5 12.3-11.5 4.6 0 8.2 1.8 10.2 5.2 1.7.3 3.3 1.6 3.5 3.6.2 2.3-1.4 4.2-3.8 4.4-4.2 2.1-9.2 3.3-14.2 3.3C7.2 24 4 22.2 4 19Z" to 1.4f,
            "M9 20c4.6 1.3 10.8 1.2 17-1" to 1.3f,
            "m23 7.5 5.5-4.5" to 1.5f,
        ).forEach { (data, lineWidth) ->
            b.addPath(
                pathData = PathParser().parsePathString(data).toNodes(),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = lineWidth,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        b.addPath(
            pathData = PathParser().parsePathString("M29.5 2.4m-1.6 0a1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0 -3.2 0").toNodes(),
            fill = SolidColor(Color.Black),
            pathFillType = PathFillType.NonZero,
        )
        b.build()
    }
}
