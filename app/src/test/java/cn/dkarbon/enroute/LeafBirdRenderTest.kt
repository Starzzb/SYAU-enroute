package cn.dkarbon.enroute

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import cn.dkarbon.enroute.ui.kit.ENR_LEAF_TOTAL_MS
import cn.dkarbon.enroute.ui.kit.EnrLeafBirdIcon
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LeafBirdRenderTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun settledFrameMatchesFullIconBitmap() {
        val activity = Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup().get()
        val cv = ComposeView(activity)
        cv.setContent {
            Box(Modifier.size(256.dp)) {
                EnrLeafBirdIcon(ms = ENR_LEAF_TOTAL_MS, seed = 42L, modifier = Modifier.fillMaxSize())
            }
        }
        activity.setContentView(cv)
        org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val px = 256 * activity.resources.displayMetrics.density.toInt().let { 256 * 3 }
        val side = (256 * activity.resources.displayMetrics.density).toInt()
        cv.measure(View.MeasureSpec.makeMeasureSpec(side, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(side, View.MeasureSpec.EXACTLY))
        cv.layout(0, 0, side, side)
        val bmp = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        cv.draw(Canvas(bmp))
        val dir = File("build/reports/ui-samples").apply { mkdirs() }
        FileOutputStream(File(dir, "leaf-bird-settled.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        // 统计非纸色（#F5F2EB）像素：四片叶在终态必须全部出现在画面内（不能被偏移甩出画布）
        val dark = HashSet<Int>()
        var nonPaper = 0
        for (y in 0 until side) for (x in 0 until side) {
            val p = bmp.getPixel(x, y)
            val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
            if (Math.abs(r - 0xF5) + Math.abs(g - 0xF2) + Math.abs(b - 0xEB) > 60) nonPaper++
        }

        // 计算非纸像素的包围盒，应完整落在画布安全区 [8%, 92%] 内（不能像真机截图那样被右边缘截断）
        var minX = side; var maxX = 0
        for (y in 0 until side) for (x in 0 until side) {
            val p = bmp.getPixel(x, y)
            val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
            if (Math.abs(r - 0xF5) + Math.abs(g - 0xF2) + Math.abs(b - 0xEB) > 60) {
                if (x < minX) minX = x; if (x > maxX) maxX = x
            }
        }
        assertTrue("终态非纸像素应充足（四片叶完整在框内），实际只有 $nonPaper（画布 ${side}x${side}）", nonPaper > 4000)
        assertTrue("图标左边界不应贴边（minX=$minX / $side）", minX > side * 0.12)
        assertTrue("图标右边界不应被裁切（maxX=$maxX / $side）", maxX < side * 0.88)

        // 更强契约：终态必须与官方 ic_v16_fg 前景层几乎逐像素一致（只验位置不偏移、不缺片）
        val refFile = File("../src/main/res/drawable-nodpi/ic_v16_fg.webp")
        if (refFile.exists()) {
            val ref = android.graphics.BitmapFactory.decodeFile(refFile.absolutePath)
            val refScaled = Bitmap.createScaledBitmap(ref, side, side, true)
            var diff = 0
            var refInk = 0
            for (y in 0 until side step 2) for (x in 0 until side step 2) {
                val a = bmp.getPixel(x, y)
                val b = refScaled.getPixel(x, y)
                val ba = (b ushr 24) and 0xFF
                val rb = (b shr 16) and 0xFF
                if (ba > 128) refInk++
                val ra = (a shr 16) and 0xFF
                if (Math.abs(ra - rb) > 50 || ((ba > 128) != (Math.abs(ra - 0xF5) > 40))) diff++
            }
            assertTrue("动画终态与官方图标前景差异过大：diff=$diff（参考非透明点 $refInk）", refInk > 0 && diff.toDouble() / refInk < 0.08)
        }
    }
}
