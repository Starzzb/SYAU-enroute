package cn.dkarbon.enroute

import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.moveTo
import androidx.test.core.app.ApplicationProvider
import cn.dkarbon.enroute.ui.map.CampusMapScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CampusMapTapSelectTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `单击画布可见区域立即选中地块`() {
        val app = ApplicationProvider.getApplicationContext<cn.dkarbon.enroute.EnRouteApp>()
        val vm = cn.dkarbon.enroute.ui.TimetableViewModel(app)
        vm.openCampusMap()
        val t0 = System.currentTimeMillis()
        while (vm.ui.value.mapPackage == null && System.currentTimeMillis() - t0 < 8000) {
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            Thread.sleep(60)
        }
        rule.setContent {
            val ui = vm.ui.collectAsState()
            if (ui.value.mapPackage != null) CampusMapScreen(ui.value, vm)
        }
        Thread.sleep(600)
        val node = rule.onRoot().fetchSemanticsNode()
        val w = node.size.width.toFloat()
        // 地图画布顶部约 103dp（mdpi 下顶栏+版本说明占高约 103dp），在画布内部点 (198, 118) 必中
        rule.onRoot().performTouchInput {
            down(androidx.compose.ui.geometry.Offset(w * 0.62f, 118f))
            advanceEventTime(60)
            moveTo(androidx.compose.ui.geometry.Offset(w * 0.62f, 118.2f))
            advanceEventTime(30)
            up()
        }
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
        assertTrue("点击画布应立即选中地块，当前='${vm.ui.value.mapSelectedId}'", vm.ui.value.mapSelectedId.isNotEmpty())
        val firstSelected = vm.ui.value.mapSelectedId

        // 大幅拖动后松手：不应把空白当作新选中（保持原选中）
        rule.onRoot().performTouchInput {
            down(androidx.compose.ui.geometry.Offset(w * 0.62f, 118f))
            advanceEventTime(50)
            moveTo(androidx.compose.ui.geometry.Offset(w * 0.62f + 160f, 118f + 90f))
            advanceEventTime(60)
            up()
        }
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        assertEquals("大幅拖动只是平移地图，不得误触发清空选中", firstSelected, vm.ui.value.mapSelectedId)
    }
}
