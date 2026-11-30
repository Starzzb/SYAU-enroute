package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.telemetry.Telemetry
import cn.dkarbon.enroute.data.telemetry.TelemetrySchema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 设备环境（`app.env`）的分档与形态校验。
 *
 * 这里每一个函数都是纯函数（入参即全部输入、不碰 Context），所以能在这个文件里逐个钉死；
 * 真正读系统 API 的只有 `Telemetry.deviceEnv()`，它只负责取数，判断全交给这些函数。
 */
class TelemetryEnvTest {

    @Test
    fun 厂商名归一() {
        assertEquals("huawei", Telemetry.oemOf("HUAWEI"))
        assertEquals("redmi", Telemetry.oemOf("Xiaomi", "Redmi"))
        assertEquals("xiaomi", Telemetry.oemOf("Xiaomi", "POCO"))
        assertEquals("vivo", Telemetry.oemOf("vivo"))
        assertEquals("vivo", Telemetry.oemOf("iQOO"))
        assertEquals("honor", Telemetry.oemOf("HONOR"))
        assertEquals("other", Telemetry.oemOf("SomeBrand"))
        assertEquals("other", Telemetry.oemOf(""))
    }

    @Test
    fun 系统版本只认8到16() {
        assertEquals("34", Telemetry.sdkOf(34))
        assertEquals("26", Telemetry.sdkOf(26))
        assertEquals("other", Telemetry.sdkOf(25))
        assertEquals("other", Telemetry.sdkOf(40))
        assertEquals("16", Telemetry.osRelOf("16"))
        assertEquals("14", Telemetry.osRelOf("14.0"))
        assertEquals("other", Telemetry.osRelOf("abc"))
        assertEquals("other", Telemetry.osRelOf(""))
    }

    @Test
    fun 皮肤靠厂商加显示名认() {
        assertEquals("emui", Telemetry.skinOf("HUAWEI", "EMUI 12.0.0", "12"))
        assertEquals("harmony", Telemetry.skinOf("HUAWEI", "HarmonyOS 4.2.0", ""))
        assertEquals("magicos", Telemetry.skinOf("HONOR", "MagicOS 8.0", ""))
        assertEquals("hyperos", Telemetry.skinOf("Xiaomi", "HyperOS 1.0.9.0", ""))
        assertEquals("miui", Telemetry.skinOf("Xiaomi", "V14.0.5.0", ""))
        assertEquals("originos", Telemetry.skinOf("vivo", "V2301A", ""))
        assertEquals("funtouch", Telemetry.skinOf("vivo", "Funtouch OS 14", ""))
        assertEquals("oneui", Telemetry.skinOf("samsung", "", ""))
        assertEquals("stock", Telemetry.skinOf("SomeBrand", "", ""))
    }

    @Test
    fun 屏幕与内存按档记() {
        assertEquals("2400x1080", Telemetry.screenOf(1080, 2400))
        assertEquals("2400x1080", Telemetry.screenOf(2400, 1080))
        assertEquals("", Telemetry.screenOf(0, 2400))
        assertEquals("<=320", Telemetry.dpiOf(320))
        assertEquals("421-480", Telemetry.dpiOf(480))
        assertEquals("481-560", Telemetry.dpiOf(560))
        assertEquals("561+", Telemetry.dpiOf(640))
        val gb = 1024L * 1024L * 1024L
        assertEquals("4", Telemetry.ramOf(4L * gb - gb / 2))
        assertEquals("8", Telemetry.ramOf(8L * gb - gb / 2))
        assertEquals("16+", Telemetry.ramOf(16L * gb))
        assertEquals("unknown", Telemetry.ramOf(0L))
    }

    @Test
    fun 刷新率按档记() {
        assertEquals("60", Telemetry.hzOf(60f))
        assertEquals("60", Telemetry.hzOf(59.94f))
        assertEquals("61-90", Telemetry.hzOf(90f))
        assertEquals("120", Telemetry.hzOf(120f))
        assertEquals("144+", Telemetry.hzOf(165f))
        assertEquals("unknown", Telemetry.hzOf(0f))
    }

    @Test
    fun 型号名只留ASCII且最长24() {
        assertEquals("V2301A", Telemetry.modelOf(" V2301A "))
        assertEquals("Mate 60", Telemetry.modelOf("华为 Mate 60"))
        assertEquals("AB C", Telemetry.modelOf("A/B C"))
        assertEquals("PJZ110", Telemetry.modelOf("PJZ110"))
        assertTrue(Telemetry.modelOf("x".repeat(60)).length <= 24)
        assertEquals("", Telemetry.modelOf("全中文型号"))
    }

    @Test
    fun 型号走形态校验而不是枚举() {
        val ok = TelemetrySchema.sanitize("app.env", mapOf("model" to "V2301A", "device" to "PD2301"))
        assertEquals("V2301A", ok!!["model"])
        assertEquals("PD2301", ok["device"])
        // 中文、引号、斜杠、超长一律判死
        for (bad in listOf("华为", "V2301A\"", "a/b", "x".repeat(30), "-lead")) {
            assertEquals(TelemetrySchema.INVALID, TelemetrySchema.sanitize("app.env", mapOf("model" to bad))!!["model"])
        }
    }

    @Test
    fun 分辨率走形态校验() {
        assertEquals("2400x1080", TelemetrySchema.sanitize("app.env", mapOf("screen" to "2400x1080"))!!["screen"])
        assertEquals(TelemetrySchema.INVALID, TelemetrySchema.sanitize("app.env", mapOf("screen" to "2400 by 1080"))!!["screen"])
        assertEquals(TelemetrySchema.INVALID, TelemetrySchema.sanitize("app.env", mapOf("screen" to "big"))!!["screen"])
    }

    @Test
    fun 安装来源与_webview_按包名归() {
        assertEquals("appmarket", Telemetry.installerBucket("com.huawei.appmarket"))
        assertEquals("appmarket", Telemetry.installerBucket("com.xiaomi.market"))
        assertEquals("session", Telemetry.installerBucket("com.android.packageinstaller"))
        assertEquals("session", Telemetry.installerBucket("com.android.shell"))
        assertEquals("other", Telemetry.installerBucket("com.tencent.mm"))
        assertEquals("unknown", Telemetry.installerBucket(null))
        assertEquals("120+", Telemetry.webviewBucket("140.0.7339.207"))
        assertEquals("110-119", Telemetry.webviewBucket("118.0.5993.80"))
        assertEquals("<100", Telemetry.webviewBucket("99.0.4844.88"))
        assertEquals("unknown", Telemetry.webviewBucket(null))
    }

    @Test
    fun 整条设备环境能被白名单收下() {
        val out = TelemetrySchema.sanitize(
            "app.env",
            mapOf(
                "oem" to "huawei", "model" to "V2301A", "device" to "PD2301",
                "sdk" to "34", "osrel" to "14", "skin" to "emui",
                "screen" to "2400x1080", "dpi" to "481-560", "hz" to "120",
                "ram" to "8", "webview" to "120+", "installer" to "appmarket",
                "abi" to "arm64",
            ),
        )
        assertNotNull(out)
        assertEquals(13, out!!.size)
        assertFalse(out.containsValue(TelemetrySchema.INVALID))
    }

    @Test
    fun 环境事件里塞课程名会被拒() {
        val out = TelemetrySchema.sanitize("app.env", mapOf("model" to "高等数学", "oem" to "huawei"))!!
        assertEquals(TelemetrySchema.INVALID, out["model"])
        assertEquals("huawei", out["oem"])
    }
}
