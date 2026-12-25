package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.DebugLog
import cn.dkarbon.enroute.debug.DebugProbe
import cn.dkarbon.enroute.debug.DebugSnapshot
import cn.dkarbon.enroute.debug.DebugSnapshotFiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 调试桥（2026-12-25）的纯 JVM 单测：注册表、脱敏、裁剪、异常隔离、落盘轮转。
 *
 * 不依赖 Android：`DebugProbe` / `DebugSnapshot` / `DebugSnapshotFiles` 都是纯 Kotlin/JVM，
 * 只有 `DebugBridge` / `DebugBridgeReceiver` 才碰 Context（真机验证由 lead 统一装机后做）。
 */
class DebugBridgeSnapshotTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("enroute-bridge").toFile()
        DebugProbe.clear()
        DebugLog.attachFile(null)
        DebugLog.clear()
    }

    @After
    fun tearDown() {
        DebugProbe.clear()
        DebugLog.attachFile(null)
        DebugLog.clear()
        dir.deleteRecursively()
    }

    // ── 注册表 ───────────────────────────────────────────────

    @Test
    fun `注册表按名覆盖且可注销`() {
        assertTrue(DebugProbe.register("auth") { mapOf("sessionState" to "Active") })
        assertTrue(DebugProbe.register("library") { "ok" })
        assertEquals(listOf("auth", "library"), DebugProbe.names())
        assertEquals(2, DebugProbe.size())

        assertTrue(DebugProbe.snapshot().first { it.name == "auth" }.text.contains("sessionState=Active"))

        // 同名再注册 = 覆盖，不重复
        assertTrue(DebugProbe.register("auth") { mapOf("sessionState" to "Expired") })
        val again = DebugProbe.snapshot().filter { it.name == "auth" }
        assertEquals(1, again.size)
        assertTrue(again.first().text.contains("sessionState=Expired"))

        assertTrue(DebugProbe.unregister("library"))
        assertFalse(DebugProbe.unregister("library"))
        assertEquals(listOf("auth"), DebugProbe.names())
    }

    @Test
    fun `空白探针名拒绝注册`() {
        assertFalse(DebugProbe.register("   ") { "x" })
        assertFalse(DebugProbe.unregister(""))
        assertTrue(DebugProbe.names().isEmpty())
    }

    @Test
    fun `探针名也脱敏且空名后缀为 probe`() {
        val c = DebugSnapshot.capture("token=ST-NAME-SECRET") { "x" }
        assertFalse(c.name.contains("ST-NAME-SECRET"))
        assertTrue(c.name.contains("***"))

        val blank = DebugSnapshot.renderProbe("  ", "x")
        assertEquals("probe", blank.name)
    }

    // ── 异常隔离 ─────────────────────────────────────────────

    @Test
    fun `单个探针抛异常不影响其他探针且异常消息脱敏`() {
        DebugProbe.register("broken") { throw IllegalStateException("炸了 ticket=ST-LEAK-1 password=Hunter2") }
        DebugProbe.register("good") { mapOf("ok" to true) }

        val caps = DebugProbe.snapshot().associateBy { it.name }
        val broken = caps.getValue("broken")
        assertTrue(broken.failed)
        assertTrue(broken.text.contains("IllegalStateException"))
        assertFalse("异常消息里的票据也要脱敏：${broken.text}", broken.text.contains("ST-LEAK-1"))
        assertFalse("异常消息里的密码也要脱敏：${broken.text}", broken.text.contains("Hunter2"))

        val good = caps.getValue("good")
        assertFalse(good.failed)
        assertTrue(good.text.contains("ok=true"))
    }

    // ── 脱敏 ────────────────────────────────────────────────

    @Test
    fun `敏感键判定不误伤普通状态键`() {
        listOf("password", "passwd", "pwd", "token", "access_token", "cookie", "Set-Cookie", "JSESSIONID", "studentId", "studentNo", "realName", "学号", "密码", "姓名")
            .forEach { assertTrue("$it 应判为敏感键", DebugSnapshot.isSensitiveKey(it)) }
        listOf("sessionState", "reloginRunning", "count", "hasSaved", "room", "seatCode", "ok")
            .forEach { assertFalse("$it 不应判为敏感键", DebugSnapshot.isSensitiveKey(it)) }
    }

    @Test
    fun `字段名和值都脱敏且敏感键整项丢弃`() {
        val probe = {
            mapOf<String, Any?>(
                "sessionState" to "Expired",
                "password" to "Hunter2!",
                "cookie" to "JSESSIONID=RAWSESSION123",
                "access_token" to "tok-raw-abc",
                "studentId" to "2024000000",
                "学号" to "2024000000",
                "note" to "ticket=ST-RAW-1; JSESSIONID=RAWJS; Authorization: Bearer RAWB",
                "json" to """{"studentId":"2024000000","token":"rawtok"}""",
                "maskedText" to "password: hunter2colon",
                "rawId" to "学号 2024000000",
                "nested" to mapOf("token" to "nestedtok", "count" to 3),
            )
        }
        val text = DebugSnapshot.capture("auth", probe).text

        listOf(
            "Hunter2!", "RAWSESSION123", "tok-raw-abc", "2024000000",
            "ST-RAW-1", "RAWJS", "RAWB", "rawtok", "hunter2colon", "nestedtok",
        ).forEach { secret ->
            assertFalse("泄漏了 $secret：$text", text.contains(secret))
        }

        // 正常状态必须保留（调试桥还要能读）
        assertTrue(text.contains("sessionState=Expired"))
        assertTrue(text.contains("nested=count=3"))
        assertTrue(text.contains("rawId=学号 ***"))
        // 敏感键整项不输出，只报隐藏了几个字段
        assertTrue("应标注隐藏了敏感字段：$text", text.contains("已隐藏敏感字段"))
        assertFalse("password 键不应出现在输出里：$text", Regex("""(?:^|, )password=""").containsMatchIn(text))
        assertFalse("token 键不应出现在输出里：$text", Regex("""(?:^|, )token=""").containsMatchIn(text))
        assertFalse("studentId 键不应出现在输出里：$text", Regex("""(?:^|, )studentId=""").containsMatchIn(text))
        // JSON 里的值抹了、键留着
        assertTrue(text.contains("\"token\":\"***\""))
    }

    @Test
    fun `冒号与 JSON 形态的凭据也会被补抹`() {
        listOf(
            "password: Hunter2colon",
            "token: raw-token-xyz",
            """{"password":"JsonPass1","cookie":"COOKIEVAL","Authorization":"Bearer RAWBEARER"}""",
            "Cookie: RAWCOOKIEVALUE",
            "Authorization: RAWBEARER2",
        ).forEach { raw ->
            val out = DebugSnapshot.scrub(raw)
            listOf("Hunter2colon", "raw-token-xyz", "JsonPass1", "COOKIEVAL", "RAWBEARER", "RAWCOOKIEVALUE", "RAWBEARER2")
                .forEach { secret -> assertFalse("$raw → $out 仍含 $secret", out.contains(secret)) }
            assertTrue("$raw 没被处理 → $out", out.contains("***"))
        }
    }

    // ── 裁剪 ────────────────────────────────────────────────

    @Test
    fun `超长字段值被截断并标注原长度`() {
        val c = DebugSnapshot.capture("big") { mapOf("blob" to "A".repeat(5000)) }
        assertTrue(c.text.contains("已截断"))
        assertTrue(c.text.contains("原 5000 字符"))
        assertFalse(c.text.contains("A".repeat(DebugSnapshot.MAX_VALUE_CHARS + 1)))
        assertTrue(c.text.length <= DebugSnapshot.MAX_VALUE_CHARS + 60)
    }

    @Test
    fun `字段超过四十个只报剩余数量`() {
        val map = LinkedHashMap<String, Any?>()
        repeat(60) { map["f$it"] = it }
        val c = DebugSnapshot.capture("many") { map }
        assertTrue(c.text.contains("f0=0"))
        assertTrue(c.text.contains("另 20 个字段未显示"))
        assertFalse(c.text.contains("f59="))
        assertTrue(c.text.length <= DebugSnapshot.MAX_PROBE_CHARS + 60)
    }

    @Test
    fun `顶层字符串摘要也给上限`() {
        val c = DebugSnapshot.capture("summary") { "S".repeat(10_000) }
        assertTrue(c.text.contains("已截断"))
        assertFalse(c.text.contains("S".repeat(DebugSnapshot.MAX_PROBE_CHARS + 1)))
    }

    @Test
    fun `探针很多时探针区有总上限`() {
        repeat(80) { i -> DebugProbe.register("p$i") { mapOf("x" to "B".repeat(290)) } }
        val out = DebugSnapshot.assemble("2026-12-25 08:00:00 +0800", "test:many-probes", DebugProbe.snapshot(), "log")
        assertTrue(out.contains("已截断"))
        assertTrue(out.length <= DebugSnapshot.MAX_TOTAL_CHARS + 60)
    }

    @Test
    fun `日志只保留最近尾巴`() {
        val log = (0 until 6000).joinToString("\n") { "log-line-$it " + "z".repeat(30) }
        val out = DebugSnapshot.assemble("2026-12-25 08:00:00 +0800", "test:tail", emptyList(), log)
        assertTrue(out.contains("前部已裁剪"))
        assertTrue(out.contains("log-line-5999"))
        assertFalse(out.contains("log-line-0 "))
        assertTrue(out.length <= DebugSnapshot.MAX_TOTAL_CHARS + 60)
        // 日志区不超过单设上限（加上探针/头部仍远小于总上限）
        assertTrue(out.length <= DebugSnapshot.MAX_LOG_CHARS + DebugSnapshot.MAX_SNAPSHOT_CHARS + 400)
    }

    // ── 拼装 ────────────────────────────────────────────────

    @Test
    fun `快照包含触发来源探针区块与日志导出`() {
        DebugLog.log("UI", "打开调试日志")
        DebugProbe.register("auth") { mapOf("sessionState" to "Active") }
        val out = DebugSnapshot.assemble(
            "2026-12-25 08:00:00 +0800",
            "ui:写入调试快照",
            DebugProbe.snapshot(),
            DebugLog.dump(),
        )
        assertTrue(out.startsWith("=== 青途 调试桥快照 ==="))
        assertTrue(out.contains("时间: 2026-12-25 08:00:00 +0800"))
        assertTrue(out.contains("触发: ui:写入调试快照"))
        assertTrue(out.contains("--- 状态快照（1 项探针）---"))
        assertTrue(out.contains("[探针 auth]"))
        assertTrue(out.contains("sessionState=Active"))
        assertTrue(out.contains("--- 调试日志 ---"))
        assertTrue(out.contains("打开调试日志"))
    }

    // ── 落盘与轮转 ───────────────────────────────────────────

    @Test
    fun `快照落盘并只保留最近五份历史`() {
        val root = File(dir, "debug/bridge")
        repeat(7) { i ->
            val stamp = "20261225-08000$i-000"
            val latest = DebugSnapshotFiles.write(root, "content-$i", stamp)
            assertEquals(File(root, "latest.txt"), latest)
        }
        assertEquals("content-6", File(root, "latest.txt").readText(Charsets.UTF_8))
        assertFalse("临时文件不能残留", File(root, "latest.txt.tmp").exists())

        val history = File(root, DebugSnapshotFiles.HISTORY_DIR).listFiles()!!.sortedBy { it.name }
        assertEquals(DebugSnapshotFiles.KEEP, history.size)
        assertFalse(history.any { it.name.contains("080000") || it.name.contains("080001") })
        assertTrue(history.any { it.name.contains("080002") })
        assertTrue(history.any { it.name.contains("080006") })
    }

    @Test
    fun `落盘文件与内存导出都搜不到凭证明文`() {
        DebugLog.log("SESSION", "Cookie: JSESSIONID=SESSIONLEAK; ticket=ST-DUMP-LEAK")
        DebugProbe.register("auth") { mapOf("password" to "PROBELEAK", "sessionState" to "Active") }
        val out = DebugSnapshot.assemble("s", "t", DebugProbe.snapshot(), DebugLog.dump())
        val root = File(dir, "bridge")
        DebugSnapshotFiles.write(root, out, "20261225-090000-000")

        val latest = File(root, "latest.txt").readText(Charsets.UTF_8)
        val hist = File(root, "history").listFiles()!!.first().readText(Charsets.UTF_8)
        listOf(latest, hist).forEach { text ->
            listOf("SESSIONLEAK", "ST-DUMP-LEAK", "PROBELEAK").forEach { secret ->
                assertFalse("落盘里还有 $secret", text.contains(secret))
            }
            assertTrue(text.contains("sessionState=Active"))
        }
    }
}
