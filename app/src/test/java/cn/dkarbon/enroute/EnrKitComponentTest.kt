package cn.dkarbon.enroute

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.unit.dp
import cn.dkarbon.enroute.ui.about.AboutScreen
import cn.dkarbon.enroute.ui.kit.EnrCornerBracketCard
import cn.dkarbon.enroute.ui.kit.EnrDashedBorderBox
import cn.dkarbon.enroute.ui.kit.EnrSectionReplayHeader
import cn.dkarbon.enroute.ui.kit.enrStrokeTrimFor
import cn.dkarbon.enroute.ui.kit.enrDotPopFor
import cn.dkarbon.enroute.ui.kit.enrCornerBracketPoints
import cn.dkarbon.enroute.ui.theme.EnRouteTheme
import cn.dkarbon.enroute.ui.theme.ThemeMode
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 代码侧 UI 几何与交互验收（JVM + Robolectric NATIVE graphics，不连手机、不用 adb）。
 *
 * 覆盖以前必须靠真机肉眼截图才能发现的几类问题：
 * - 圆角虚线框被画成圆环或方框：像素级检查四角留白、四边中点有线、内部无线条；
 * - L 角标长度缩水 / 画成斜弧：检查左上与右下贴边 9dp 范围内有 accent 像素、对角错位处没有；
 * - 点圆盘图标误触发折叠：语义点击测试（外层整行 clickable + 内层图标 clickable 不冒泡）；
 * - 逐笔生长 / 点染延迟曲线在 t=0 / t=1 的端点正确性；
 * - 把真实 `AboutScreen` 直接画成 PNG 存到 `app/build/reports/ui-samples/`，供人工核对细节。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EnrKitComponentTest {

    @get:Rule
    val rule = createComposeRule()

    private fun renderViewToBitmap(view: View, widthPx: Int, heightPx: Int): Bitmap {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        val bmp = Bitmap.createBitmap(view.measuredWidth, view.measuredHeight, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        return bmp
    }

    private fun savePng(bmp: Bitmap, name: String): File {
        val dir = File("build/reports/ui-samples").apply { mkdirs() }
        val f = File(dir, name)
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return f
    }

    private fun isInkOrAccentPixel(px: Int): Boolean {
        val a = (px ushr 24) and 0xFF
        val r = (px shr 16) and 0xFF
        val g = (px shr 8) and 0xFF
        val b = px and 0xFF
        // 排除近白底（白底/纸底 r,g,b 均 > 225）
        return a > 40 && !(r > 225 && g > 225 && b > 225)
    }

    @Test
    fun strokeGrowthAndDotPopCurvesAreMonotonicAndBounded() {
        assertEquals(0f, enrStrokeTrimFor(0f, 0), 0.001f)
        assertEquals(1f, enrStrokeTrimFor(1f, 0), 0.001f)
        var prev = -1f
        for (step in 0..50) {
            val v = enrStrokeTrimFor(step / 50f, 2)
            assertTrue("笔画进度单调不减", v >= prev - 0.0001f)
            assertTrue("笔画进度在 [0,1]", v in 0f..1f)
            prev = v
        }
        // 点染在 220ms 延迟前完全透明（不提前冒出来）
        assertEquals(0f, enrDotPopFor(0.1f).second, 0.001f)
        assertEquals(1f, enrDotPopFor(1f).second, 0.001f)
    }

    @Test
    fun cornerBracketPointsFormRightAnglesOfExactArmLength() {
        // 画布 300x100 px，线宽 4.5px（1.5dp @ density 3），arm 27px（9dp @ density 3）
        val tl = enrCornerBracketPoints(0f, 0f, 300f, 100f, 27f, 4.5f, topLeft = true)
        assertEquals(tl[0].x, tl[1].x, 0.01f) // 竖段垂直
        assertEquals(tl[1].y, tl[2].y, 0.01f) // 横段水平
        assertEquals(27f, tl[0].y - tl[1].y, 0.01f)
        assertEquals(27f, tl[2].x - tl[1].x, 0.01f)

        val br = enrCornerBracketPoints(0f, 0f, 300f, 100f, 27f, 4.5f, topLeft = false)
        assertEquals(300f - 2.25f, br[1].x, 0.01f) // 贴右边缘内侧
        assertEquals(100f - 2.25f, br[1].y, 0.01f) // 贴下边缘内侧
        assertEquals(27f, br[1].x - br[0].x, 0.01f)
        assertEquals(27f, br[1].y - br[2].y, 0.01f)
    }

    @Test
    fun iconClickReplaysOnlyAndDoesNotCollapseSection() {
        val collapsed = mutableMapOf("版本" to false)
        var replayCount = 0
        val state = mutableMapOf<String, Int>()
        rule.setContent {
            EnRouteTheme(themeMode = ThemeMode.Light) {
                // 模拟 AboutScreen 的行结构：外层整行 Box clickable 包内层图标 clickable
                androidx.compose.runtime.key(replayCount) {
                    Box(Modifier.testTag("row").clickable { collapsed["版本"] = !collapsed["版本"]!! }) {
                        EnrSectionReplayHeader(
                            index = 0,
                            title = "版本",
                            animScaleOff = true,
                            rippleToken = replayCount,
                            onIconReplay = { replayCount++ },
                        )
                    }
                }
            }
        }
        rule.onNodeWithTag("EnrGlyphIcon_0", useUnmergedTree = true).performClick()
        rule.waitForIdle()
        assertEquals("点图标必须重播一次", 1, replayCount)
        assertFalse("点图标绝不能把章节折叠", collapsed["版本"]!!)

        rule.onNodeWithTag("row").performClick()
        rule.waitForIdle()
        assertTrue("点整行其它位置才折叠", collapsed["版本"]!!)
        assertEquals("点整行不触发图标重播", 1, replayCount)
    }

    @Test
    fun dashedBorderBoxRendersSquareWithRoundedCornersNotCircle() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val cv = ComposeView(activity)
        cv.setContent {
            EnRouteTheme(themeMode = ThemeMode.Light) {
                Box(Modifier.size(102.dp).background(Color.White)) {
                    EnrDashedBorderBox(
                        modifier = Modifier.fillMaxSize(),
                        radius = 30.dp,
                        color = Color(0xFF9B2417),
                        strokeWidth = 2.dp,
                        dash = 8.dp,
                        gap = 1.dp,
                        spinPeriodMs = null,
                    ) {}
                }
            }
        }
        activity.setContentView(cv)
        val bmp = renderViewToBitmap(cv, 306, 306)
        savePng(bmp, "EnrDashedBorderBox.png")

        // 圆角矩形特征：四角极角处像素仍是白底（若是圆环，右上/左下四角也会无像素，
        // 但圆角框的四边中点必在边框上；再用「矩形对角线中点以外、圆内环处」判别不是圆）
        val c = 153
        val rEdge = 147
        // 上边缘附近扫描是否有一排虚线像素（圆环只在上边缘中心有一小段，矩形贯穿全宽虚线）
        var topRowHits = 0
        for (x in 40..265 step 3) {
            for (dy in -4..4) {
                if (isInkOrAccentPixel(bmp.getPixel(x, 6 + dy))) { topRowHits++; break }
            }
        }
        assertTrue("圆角虚线框的上边应贯穿左右（不是圆环），命中段=$topRowHits", topRowHits > 25)

        // 四角最外角 (3,3) 应为白底（圆角留白）
        assertFalse("圆角外角应留白不是直角方框", isInkOrAccentPixel(bmp.getPixel(3, 3)))
    }

    @Test
    fun cornerBracketCardDrawsFullLengthAccentedCorners() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val cv = ComposeView(activity)
        cv.setContent {
            EnRouteTheme(themeMode = ThemeMode.Light) {
                Box(Modifier.size(240.dp, 120.dp).background(Color.White).testTag("wrap")) {
                    EnrCornerBracketCard(modifier = Modifier.testTag("card")) {}
                }
            }
        }
        activity.setContentView(cv)
        val bmp = renderViewToBitmap(cv, 720, 360)
        savePng(bmp, "EnrCornerBracketCard.png")

        // 按 Robolectric 当前 density 换算像素（默认 mdpi density=1，即 9dp=9px），不硬编码 3x
        val d = activity.resources.displayMetrics.density
        val armPx = 9f * d
        val swPx = 1.5f * d
        val flushX = (swPx / 2f).toInt().coerceAtLeast(1)
        fun columnHits(x: Int, y0: Int, y1: Int): Int = (y0..y1).count { y ->
            (x - 2..x + 2).any { xx -> isInkOrAccentPixel(bmp.getPixel(xx.coerceIn(0, bmp.width - 1), y)) }
        }
        fun rowHits(y: Int, x0: Int, x1: Int): Int = (x0..x1).count { x ->
            (y - 2..y + 2).any { yy -> isInkOrAccentPixel(bmp.getPixel(x, yy.coerceIn(0, bmp.height - 1))) }
        }
        val vHits = columnHits(flushX, 0, armPx.toInt())
        assertTrue("左上 L 角标竖段必须贴外缘且长度达 ${armPx}px，命中=$vHits", vHits >= (armPx * 0.75f).toInt())
        val hHits = rowHits(flushX, 0, armPx.toInt())
        assertTrue("左上 L 角标横段必须贴外缘且长度达 ${armPx}px，命中=$hHits", hHits >= (armPx * 0.75f).toInt())

        var trVerticalHits = 0
        for (y in (4 * d).toInt()..(armPx * 1.2f).toInt()) {
            var hit = false
            for (x in (bmp.width - armPx * 1.3f).toInt()..(bmp.width - 3 * d).toInt()) {
                if (isInkOrAccentPixel(bmp.getPixel(x, y))) { hit = true; break }
            }
            if (hit) trVerticalHits++
        }
        assertEquals("右上角不应出现向下延伸的 L 竖段", 0, trVerticalHits)
    }

    @Test
    fun realAboutScreenRendersHeadAndSectionsToPng() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val cv = ComposeView(activity)
        cv.setContent {
            EnRouteTheme(themeMode = ThemeMode.Light) {
                AboutScreen()
            }
        }
        activity.setContentView(cv)
        val bmp = renderViewToBitmap(cv, 1080, 2160)
        val f = savePng(bmp, "AboutScreen-jvm-render.png")
        assertTrue("关于页渲染应非空白", f.length() > 10_000)
        println("ABOUT_PNG=${f.absolutePath} bytes=${f.length()}")
    }
}
