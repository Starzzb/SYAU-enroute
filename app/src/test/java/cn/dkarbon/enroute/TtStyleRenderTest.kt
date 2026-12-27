package cn.dkarbon.enroute

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import cn.dkarbon.enroute.data.Course
import cn.dkarbon.enroute.ui.settings.TtAxisSample
import cn.dkarbon.enroute.ui.timetable.MathBackdropMotion
import cn.dkarbon.enroute.ui.timetable.TtCourseCell
import cn.dkarbon.enroute.ui.timetable.TtPresets
import cn.dkarbon.enroute.ui.timetable.TtSlots
import cn.dkarbon.enroute.ui.timetable.mathFigureAlpha
import cn.dkarbon.enroute.ui.theme.EnRouteTheme
import cn.dkarbon.enroute.ui.theme.InkTokens
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 课程表卡片 m64 视觉回归（JVM + Robolectric NATIVE graphics，不连手机）：
 * 1. 背景图形画在底纸之上、格线之下时，画布非纸底像素显著 > 0（锁住「不显示」回归）；
 * 2. 十二套预设里的代表格子（票根 / 蓝图 / 牛皮纸 / 邮票）各自渲染到 Bitmap 非空、互不相同；
 * 3. 导出 PNG 到 `app/build/reports/ui-samples/` 供人工核对。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TtStyleRenderTest {

    @get:Rule
    val rule: org.junit.rules.RuleChain = org.junit.rules.RuleChain.outerRule(org.junit.rules.TestName())

    private val course = Course(name = "不动产估价", room = "一101", teacher = "张三", courseNo = "900001")

    private fun render(widthPx: Int, heightPx: Int, content: @Composable () -> Unit): Bitmap {
        val activity = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup().get()
        val cv = ComposeView(activity)
        cv.setContent {
            EnRouteTheme(themeMode = cn.dkarbon.enroute.ui.theme.ThemeMode.Light) {
                Box(Modifier.fillMaxSize().background(InkTokens.current.paper)) { content() }
            }
        }
        activity.setContentView(cv)
        // 不调用 rule.waitForIdle()：数学图形含常驻无限动画，waitForIdle 会触发 AppNotIdleException。
        // 只需让 Robolectric 主线程把首帧组合执行完，再直接 measure/layout/draw 到 Bitmap。
        org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        cv.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        cv.layout(0, 0, cv.measuredWidth, cv.measuredHeight)
        val bmp = Bitmap.createBitmap(cv.measuredWidth, cv.measuredHeight, Bitmap.Config.ARGB_8888)
        cv.draw(Canvas(bmp))
        return bmp
    }

    private fun savePng(bmp: Bitmap, name: String) {
        val dir = File("build/reports/ui-samples").apply { mkdirs() }
        FileOutputStream(File(dir, name)).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun nonPaperCount(bmp: Bitmap, paperColor: Int): Int {
        var n = 0
        val pr = (paperColor shr 16) and 0xFF
        val pg = (paperColor shr 8) and 0xFF
        val pb = paperColor and 0xFF
        for (y in 0 until bmp.height) {
            for (x in 0 until bmp.width) {
                val p = bmp.getPixel(x, y)
                val dr = Math.abs(((p shr 16) and 0xFF) - pr)
                val dg = Math.abs(((p shr 8) and 0xFF) - pg)
                val db = Math.abs((p and 0xFF) - pb)
                if (dr + dg + db > 36) n++
            }
        }
        return n
    }

    @Test
    fun mathFigureDrawnAboveOpaquePaperProducesVisibleStrokes() {
        val bmp = render(900, 900) {
            // 复刻 m64 修复后的真实层级：底纸不透明色 → 数学图形
            val t = InkTokens.current
            Box(Modifier.fillMaxSize().background(cn.dkarbon.enroute.ui.timetable.ttPaperTintColor(0, t.isDark, t.paper))) {
                MathBackdropMotion(
                    modifier = Modifier.fillMaxSize(),
                    color = if (t.isDark) t.ink else t.outlineStrong,
                    alpha = mathFigureAlpha(2, t.isDark),
                    figure = cn.dkarbon.enroute.ui.common.MathFigure.TESSERACT,
                )
            }
        }
        savePng(bmp, "m64-math-figure-layer.png")
        // 即便处于动画第 0 帧，超立方体 32 条棱也必须在画布上留下大量非纸像素
        val diff = nonPaperCount(bmp, 0xFFF5F2EC.toInt())
        assertTrue("背景图形画在不透明底纸之上仍应可见，非纸像素只有 $diff", diff > 3000)
    }

    @Test
    fun newShapesAndTexturesRenderDistinctly() {
        val ids = listOf("ticket", "blueprint", "kraft", "stamp")
        val counts = mutableListOf<Int>()
        val bitmaps = ids.map { id ->
            val p = TtPresets.ALL.first { it.id == id }
            render(320, 400) {
                Box(Modifier.padding(8.dp)) {
                    TtCourseCell(course, progress = 0.3f, slots = p.slots, tint = TtPresets.effectiveTint(p.slots), onClickLabel = "")
                }
            }.also { savePng(it, "m64-preset-$id.png") }
        }
        bitmaps.forEachIndexed { i, b ->
            val cnt = nonPaperCount(b, 0xFFF5F2EC.toInt())
            counts.add(cnt)
            assertTrue("预设 ${ids[i]} 渲染为空卡（非纸像素 $cnt）", cnt > 3000)
        }
        // 十二套两两槽位互异已由 TtPresetTest 锁定；这里再锁四张位图内容指纹不全相同
        val hashes = bitmaps.map { bmp ->
            var h = 1L
            for (y in 0 until bmp.height step 7) for (x in 0 until bmp.width step 7) {
                h = h * 31 + bmp.getPixel(x, y)
            }
            h
        }
        assertTrue("四套新预设渲染像素指纹不应全同", hashes.toSet().size == 4)
    }

    @Test
    fun textureGallerySamplesRenderForEveryValue() {
        val bmp = render(720, 260) {
            Row(Modifier.fillMaxWidth().height(200.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (v in 0 until 5) {
                    Box(Modifier.weight(1f)) {
                        cn.dkarbon.enroute.ui.settings.TtAxisSample(axis = 15, value = v, slots = TtSlots(), modifier = Modifier.fillMaxSize(), big = true)
                    }
                }
            }
        }
        savePng(bmp, "m64-tex-gallery.png")
        assertTrue(nonPaperCount(bmp, 0xFFF5F2EC.toInt()) > 2000)
    }
}
