package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.feed.BodyPayload
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 正文缓存 schema 版本闸门（2026-11-21 真机踩坑后补）。
 *
 * 背景：给 BodyPayload 加了 images / pdfUrl / attachmentsBlocked 之后，
 * 设备上**已经缓存过**的正文读出来仍是旧结构 —— 两个新字段恒为空，
 * 学生处那条「请安装 PDF 阅读器」的公告照旧显示那段废话，看起来像 PDF 卡片没做。
 *
 * 所以缓存必须带版本号，旧版本的当未命中处理。这条测试锁住两件事：
 * 1. 新写出的正文一定带当前版本号；
 * 2. 反序列化一份**没有** schema 字段的旧 JSON 时，schema 落到 0（低于当前），会被闸门拦下。
 */
class FeedBodySchemaTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun `新写的正文带当前版本号`() {
        // BodyPayload 直接构造时 schema 是 0（意味着「没盖过章」）；
        // 真正的盖章发生在 FeedStore.saveBody()，那里 copy(schema = SCHEMA)。
        val raw = BodyPayload(text = "正文", pdfUrl = "https://x/a.pdf")
        assertEquals("未盖章应为 0", 0, raw.schema)
        val stamped = raw.copy(schema = BodyPayload.SCHEMA)
        assertEquals(BodyPayload.SCHEMA, stamped.schema)
        assertTrue("当前版本号必须大于 0", BodyPayload.SCHEMA > 0)
    }

    @Test
    fun `旧缓存缺 schema 字段时落到 0，会被闸门拦下`() {
        // 这就是升级前写进设备的那种 JSON：没有 schema 字段
        val legacy = """{"text":"旧正文","links":[],"attachments":[]}"""
        val p = json.decodeFromString(BodyPayload.serializer(), legacy)
        assertEquals("缺字段应落到 0", 0, p.schema)
        assertTrue("0 必须低于当前版本，才能触发重抓", p.schema < BodyPayload.SCHEMA)
    }

    @Test
    fun `带当前版本号的缓存能正常读出`() {
        // 模拟 saveBody 盖章后的缓存
        val p = BodyPayload(text = "正文", pdfUrl = "https://x/a.pdf", images = emptyList())
            .copy(schema = BodyPayload.SCHEMA)
        val round = json.decodeFromString(BodyPayload.serializer(), json.encodeToString(BodyPayload.serializer(), p))
        assertEquals(BodyPayload.SCHEMA, round.schema)
        assertEquals("https://x/a.pdf", round.pdfUrl)
    }

    /**
     * `hasBody()` 只读文件尾部判断缓存是否过期（2026-12-11）。
     * 以前它只看文件在不在：schema 升级后旧文件还在，`body()` 按未命中处理，
     * 但 `hasBody()` 说「有」→ 详情页不显示加载骨架，先闪一屏「解析不了」。
     */
    @Test
    fun `尾部能读出 schema 版本`() {
        assertEquals(5, BodyPayload.storedSchema("""{"text":"正文","schema":5}"""))
        assertEquals(5, BodyPayload.storedSchema("""结尾片段…"schema":5}"""))
        assertEquals(12, BodyPayload.storedSchema(""""schema" : 12 }"""))
    }

    @Test
    fun `旧 schema 缓存有可读内容时可做抓取失败兜底`() {
        // 2026-12-15：schema 升级不再直接丢掉旧正文；抓不到新的时用它兜底
        val old = """{"text":"旧正文内容","links":[],"attachments":[],"schema":2}"""
        val p = json.decodeFromString(BodyPayload.serializer(), old)
        assertTrue(p.schema < BodyPayload.SCHEMA)
        assertTrue("旧缓存有可读内容，才配做兜底", p.hasUsableContent)
    }

    @Test
    fun `缺 schema 字段或不是数字时返回 null`() {
        assertNull(BodyPayload.storedSchema("""{"text":"旧正文"}"""))
        assertNull(BodyPayload.storedSchema(""))
        assertNull(BodyPayload.storedSchema(""""schema":"5""""))
    }
}