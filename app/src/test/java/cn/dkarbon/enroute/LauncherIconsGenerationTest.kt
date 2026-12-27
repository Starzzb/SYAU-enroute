package cn.dkarbon.enroute

import cn.dkarbon.enroute.ui.settings.LauncherIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 2026-12-26 图标换代契约：上一代 13 枚图标退役，只留 4 枚「叶饰·鸟形」，默认「暖纸陶红」。
 */
class LauncherIconsGenerationTest {

    @Test
    fun `只保留四枚叶饰鸟图标且默认暖纸陶红`() {
        assertEquals(4, LauncherIcons.ALL.size)
        assertEquals("V16", LauncherIcons.DEFAULT_CODE)
        assertEquals("V16", LauncherIcons.DEFAULT.code)
        assertEquals("暖纸陶红", LauncherIcons.DEFAULT.name)
        assertEquals("Icon16", LauncherIcons.DEFAULT.aliasSuffix)
        assertEquals(listOf("V16", "V14", "V15", "V17"), LauncherIcons.ALL.map { it.code })
    }

    @Test
    fun `Manifest只声明这四个alias且Icon16默认启用`() {
        val f = File("src/main/AndroidManifest.xml")
        assertTrue("测试工作目录应能看到 AndroidManifest.xml", f.exists())
        val xml = f.readText(Charsets.UTF_8)
        for (i in 1..13) {
            val code = String.format("Icon%02d", i)
            assertTrue("旧 alias $code 不应再存在", !xml.contains("android:name=\".launcher.$code\""))
        }
        assertEquals(4, Regex("activity-alias android:name=\"\\.launcher\\.Icon").findAll(xml).count())
        val m = Regex("<activity-alias android:name=\"\\.launcher\\.Icon16\"[^>]*>").find(xml)
        assertTrue("Icon16 alias 必须存在", m != null)
        assertTrue("Icon16 必须 enabled=\"true\"", m!!.value.contains("android:enabled=\"true\""))
        assertTrue("application 默认图标应为 ic_launcher_v16", xml.contains("android:icon=\"@mipmap/ic_launcher_v16\""))
    }
}
