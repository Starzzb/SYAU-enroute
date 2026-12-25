package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.Course
import cn.dkarbon.enroute.data.HistoryEntry
import cn.dkarbon.enroute.data.SyllabusContentState
import cn.dkarbon.enroute.data.Timetable
import cn.dkarbon.enroute.data.UrpOnlineSyllabus
import cn.dkarbon.enroute.data.UrpOnlineSyllabusParser
import cn.dkarbon.enroute.data.curriculum.CachedSyllabusEntry
import cn.dkarbon.enroute.data.curriculum.HistorySyllabusCourses
import cn.dkarbon.enroute.data.curriculum.SyllabusBatchPolicy
import cn.dkarbon.enroute.data.curriculum.SyllabusCacheFilters
import cn.dkarbon.enroute.data.curriculum.SyllabusCacheLabels
import cn.dkarbon.enroute.data.curriculum.SyllabusCacheMeta
import cn.dkarbon.enroute.data.curriculum.SyllabusCacheState
import cn.dkarbon.enroute.data.curriculum.SyllabusCacheStore
import cn.dkarbon.enroute.data.curriculum.SyllabusCourseRef
import cn.dkarbon.enroute.data.curriculum.SyllabusCourseSet
import cn.dkarbon.enroute.data.curriculum.SyllabusLoadResult
import cn.dkarbon.enroute.data.curriculum.UrpSyllabusRepository
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 2026-12-25 在线大纲缓存层纯 JVM 单测：
 * - 落盘/读回结构（READY / MISSING_ON_SERVER / FAILED）
 * - 缓存命中不重打接口；失败不覆盖旧正文；损坏/串课文件不当命中
 * - 课程集合合并去重、待下载队列过滤与上限
 * - 本地搜索只筛本店已缓存中文大纲
 * - 清空目录（换账号/清数据用）与历史课表课程号读取
 */
class SyllabusCacheTest {

    private val temps = mutableListOf<File>()

    private fun newRoot(): File {
        val d = Files.createTempDirectory("enroute-syllabus-cache-test").toFile()
        temps += d
        return d
    }

    private fun newStore(root: File = newRoot()): SyllabusCacheStore = SyllabusCacheStore(root)

    private fun dgFixture(): UrpOnlineSyllabus {
        val raw = javaClass.classLoader!!.getResourceAsStream("urp_2026_12_24/fixture_syllabus_show_dg.html")!!
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        return UrpOnlineSyllabusParser.parse(raw)!!
    }

    @After
    fun cleanup() {
        temps.forEach { runCatching { it.deleteRecursively() } }
    }

    @Test
    fun `解析后的在线大纲按课程落盘并可读回`() {
        val store = newStore()
        val parsed = dgFixture()
        assertEquals(SyllabusContentState.READY, parsed.state)
        assertTrue("应解析出结构化小节", parsed.sections.isNotEmpty())
        assertTrue(parsed.sections.any { it.title.contains("成绩构成") && it.tables.isNotEmpty() })

        val ok = store.saveParsed("901040302", "dg", "不动产估价", parsed, fetchedAt = 1_700_000_000_000L)
        assertTrue(ok)
        val root = File(store.dirPath())
        assertTrue(File(root, "901040302.json").isFile)
        assertTrue(File(root, "meta.json").isFile)

        // 新实例读盘，确认不是内存假象
        val again = SyllabusCacheStore(root).readEntry("901040302", "dg")
        assertFalse(again.corrupt)
        val e = again.entry!!
        assertEquals("901040302", e.kch)
        assertEquals("dg", e.lang)
        assertEquals(SyllabusCacheState.READY, e.state)
        assertEquals(1_700_000_000_000L, e.fetchedAt)
        assertEquals(SyllabusCacheStore.SOURCE_URP, e.source)
        assertEquals("不动产估价", e.courseName)
        assertEquals(parsed.sections.size, e.body!!.sections.size)
        assertEquals(parsed.tables.size, e.body!!.tables.size)
        assertEquals("2024级", e.body!!.gradeLabel)

        val idx = store.readIndex()
        assertFalse(idx.corrupt)
        assertEquals(1, idx.entries.size)
        val m = idx.entries.first()
        assertEquals("901040302", m.kch)
        assertEquals(SyllabusCacheState.READY, m.state)
        assertEquals("urp_syllabus_show", m.source)
        assertEquals("不动产估价", m.courseName)
        assertEquals("2024级", m.gradeLabel)
        assertEquals(parsed.sections.size, m.sectionCount)
    }

    @Test
    fun `教务明确未填写写 MISSING 标记且缓存命中不再请求`() = runBlocking {
        val root = newRoot()
        val store = SyllabusCacheStore(root)
        val missing = UrpOnlineSyllabus(state = SyllabusContentState.MISSING_ON_SERVER)
        assertTrue(store.saveParsed("902021205", "dg", "形势与政策Ⅴ", missing, fetchedAt = 2_000L))

        val repo = UrpSyllabusRepository(store, clock = { 3_000L })
        var calls = 0
        val result = repo.load("902021205_01", "dg", "形势与政策Ⅴ", fetch = {
            calls++
            error("不应重复请求 MISSING_ON_SERVER")
        })
        assertTrue(result is SyllabusLoadResult.EmptyOnServer)
        assertEquals(0, calls)
        assertEquals(true, (result as SyllabusLoadResult.EmptyOnServer).fromCache)
        assertEquals(SyllabusCacheState.MISSING_ON_SERVER, result.entry.state)
        assertEquals(2_000L, result.entry.fetchedAt)

        val idx = store.readIndex()
        assertEquals(SyllabusCacheState.MISSING_ON_SERVER, idx.entries.single().state)
        // 待下载队列必须跳过教务明确未填写的课
        val pending = SyllabusCourseSet.pendingDg(
            listOf(SyllabusCourseRef("902021205", "形势与政策Ⅴ")),
            idx.entries.filter { it.lang == "dg" }.associate { it.kch to it.state },
        )
        assertTrue("MISSING_ON_SERVER 不应反复进队列", pending.isEmpty())

        // 中文 / 英文分开存、互不覆盖
        assertTrue(store.saveParsed("902021205", "ywdg", "形势与政策Ⅴ", missing, fetchedAt = 2_500L))
        assertEquals(2_000L, store.readEntry("902021205", "dg").entry!!.fetchedAt)
        assertEquals(2_500L, store.readEntry("902021205", "ywdg").entry!!.fetchedAt)
        assertEquals(2, store.readIndex().entries.size)
        // 列表只取中文 dg，不重复显示英文
        assertEquals(listOf("902021205"), SyllabusCacheFilters.uiList(store.readIndex().entries, "").map { it.kch })
    }

    @Test
    fun `下载失败写 FAILED 但不覆盖已有正文且下次可续传`() = runBlocking {
        val store = newStore()
        val parsed = dgFixture()
        val repo = UrpSyllabusRepository(store, clock = { 5_000L })
        var calls = 0
        val first = repo.load("901040302", "dg", "不动产估价", fetch = { calls++; parsed })
        assertTrue(first is SyllabusLoadResult.Content)
        assertFalse((first as SyllabusLoadResult.Content).fromCache)
        assertEquals(1, calls)

        // 第二次未强制：命中本机正文，不发网络
        val cached = repo.load("901040302", "dg", "不动产估价", fetch = { calls++; parsed })
        assertTrue(cached is SyllabusLoadResult.Content)
        assertTrue((cached as SyllabusLoadResult.Content).fromCache)
        assertEquals(1, calls)
        assertEquals(5_000L, cached.entry.fetchedAt)

        // 强制刷新失败：保留旧正文，返回 Failed.cached + 如实提示
        val failed = repo.load("901040302", "dg", "不动产估价", force = true, fetch = {
            throw java.net.SocketTimeoutException("timeout")
        }, describeError = { "连接教务超时（请确认在校园网）" })
        assertTrue(failed is SyllabusLoadResult.Failed)
        val f = failed as SyllabusLoadResult.Failed
        assertNotNull("应把旧缓存交回界面继续显示", f.cached)
        assertTrue(f.message.contains("仍显示本机缓存"))
        val kept = store.readEntry("901040302", "dg").entry!!
        assertEquals(SyllabusCacheState.READY, kept.state)
        assertNotNull(kept.body)
        assertEquals(5_000L, kept.fetchedAt)

        // 未缓存过的课失败：落 FAILED 标记，不写正文
        val bad = repo.load("909999", "dg", "未缓存课", fetch = {
            throw java.io.IOException("offline")
        }, describeError = { "网络不通（请确认在校园网）" })
        assertTrue(bad is SyllabusLoadResult.Failed)
        assertNull((bad as SyllabusLoadResult.Failed).cached)
        assertEquals("网络不通（请确认在校园网）", bad.message)
        val failedEntry = store.readEntry("909999", "dg").entry!!
        assertEquals(SyllabusCacheState.FAILED, failedEntry.state)
        assertNull(failedEntry.body)
        assertEquals(0L, failedEntry.fetchedAt)
        assertEquals(5_000L, failedEntry.lastAttemptAt)

        // 下次同步仍会重试 FAILED 的课
        val pending = SyllabusCourseSet.pendingDg(
            listOf(SyllabusCourseRef("909999", "未缓存课")),
            store.readIndex().entries.filter { it.lang == "dg" }.associate { it.kch to it.state },
        )
        assertEquals(listOf("909999"), pending.map { it.courseNo })

        // 重试成功 → 覆盖为 READY
        val retry = repo.load("909999", "dg", "未缓存课", fetch = { parsed })
        assertTrue(retry is SyllabusLoadResult.Content)
        assertEquals(SyllabusCacheState.READY, store.readEntry("909999", "dg").entry!!.state)
    }

    @Test
    fun `HTML 认不出时明确失败而不是伪造正文`() = runBlocking {
        val store = newStore()
        val repo = UrpSyllabusRepository(store, clock = { 9_000L })
        val result = repo.load("901040302", "dg", "不动产估价", fetch = { null })
        assertTrue(result is SyllabusLoadResult.Failed)
        assertTrue((result as SyllabusLoadResult.Failed).message.contains("无法识别"))
        assertEquals(SyllabusCacheState.FAILED, store.readEntry("901040302", "dg").entry!!.state)
    }

    @Test
    fun `缓存损坏或串到别课不当作命中`() = runBlocking {
        val root = newRoot()
        val store = SyllabusCacheStore(root)
        val parsed = dgFixture()
        store.saveParsed("901040302", "dg", "不动产估价", parsed, fetchedAt = 1_000L)

        // ① 文件坏掉
        val f = File(root, "901040302.json")
        f.writeText("not-json")
        val bad = store.readEntry("901040302", "dg")
        assertTrue(bad.corrupt)
        assertNull(bad.entry)

        // 重新下载成功后恢复
        val repo = UrpSyllabusRepository(store, clock = { 2_000L })
        val r = repo.load("901040302", "dg", "不动产估价", fetch = { parsed })
        assertTrue(r is SyllabusLoadResult.Content)
        assertFalse((r as SyllabusLoadResult.Content).fromCache)

        // ② 把别的课的文件内容放到本课文件名下：课程号不符 → corrupt，绝不展示别课正文
        val other = File(root, "901040377.json")
        File(root, "901040302.json").copyTo(other)
        val cross = store.readEntry("901040377", "dg")
        assertTrue(cross.corrupt)
        assertNull(cross.entry)

        // ③ meta.json 坏了：读索引如实标 corrupt（上层保留旧列表），下次写条目能扫描重建
        File(root, "meta.json").writeText("{broken")
        assertTrue(store.readIndex().corrupt)
        store.saveParsed("902021205", "dg", "形势与政策Ⅴ", parsed, fetchedAt = 3_000L)
        val rebuilt = store.readIndex()
        assertFalse(rebuilt.corrupt)
        assertTrue(rebuilt.entries.any { it.kch == "902021205" })
        assertTrue(rebuilt.entries.any { it.kch == "901040302" })
    }

    @Test
    fun `课程集合合并去重并过滤已处理与单轮上限`() {
        val current = listOf(
            SyllabusCourseRef("901040302_01", "不动产估价"),
            SyllabusCourseRef("901040302", "重复"),
            SyllabusCourseRef("", "空课程号"),
            SyllabusCourseRef("902021205", ""),
        )
        val plan = listOf(
            SyllabusCourseRef("902021205", "形势与政策Ⅴ"),
            SyllabusCourseRef("901040377", "国土空间规划"),
            SyllabusCourseRef("901041604", "地球表层系统概论"),
        )
        val history = listOf(
            SyllabusCourseRef("901090353", "会计学基础"),
            SyllabusCourseRef("901040377", "国土空间规划"),
        )
        val merged = SyllabusCourseSet.merge(current, plan, history)
        assertEquals(
            listOf("901040302", "902021205", "901040377", "901041604", "901090353"),
            merged.map { it.courseNo },
        )
        assertEquals("不动产估价", merged.first().name)
        assertEquals("形势与政策Ⅴ", merged[1].name) // 空名由后来源补全
        assertEquals("国土空间规划", merged[2].name)

        val states = mapOf(
            "901040302" to SyllabusCacheState.READY,
            "902021205" to SyllabusCacheState.MISSING_ON_SERVER,
            "901040377" to SyllabusCacheState.FAILED,
            "901041604" to SyllabusCacheState.DOWNLOADING,
        )
        val pending = SyllabusCourseSet.pendingDg(merged, states, max = 2)
        assertEquals(listOf("901040377", "901041604"), pending.map { it.courseNo }) // NOT_CACHED 的会计学基础被 max=2 截掉
        val allPending = SyllabusCourseSet.pendingDg(merged, states, max = 10)
        assertEquals(listOf("901040377", "901041604", "901090353"), allPending.map { it.courseNo })
        assertTrue(SyllabusCourseSet.pendingDg(merged, states, max = 0).isEmpty())
        assertEquals(120, SyllabusBatchPolicy.MAX_COURSES_PER_RUN)
    }

    @Test
    fun `本地搜索只筛已缓存中文大纲并如实标注状态`() {
        val metas = listOf(
            SyllabusCacheMeta("901040302", "dg", SyllabusCacheState.READY, 1000, 1000, "urp_syllabus_show", "不动产估价", "2024级", 3),
            SyllabusCacheMeta("902021205", "dg", SyllabusCacheState.MISSING_ON_SERVER, 1000, 1000, "urp_syllabus_show", "形势与政策Ⅴ", "", 0),
            SyllabusCacheMeta("901040377", "dg", SyllabusCacheState.FAILED, 0, 1000, "urp_syllabus_show", "国土空间规划", "", 0),
            SyllabusCacheMeta("909999", "dg", SyllabusCacheState.NOT_CACHED),
            SyllabusCacheMeta("901040302", "ywdg", SyllabusCacheState.READY, 1000, 1000, "urp_syllabus_show", "不动产估价", "", 3),
        )
        val all = SyllabusCacheFilters.uiList(metas, "")
        assertEquals(listOf("901040302", "901040377", "902021205"), all.map { it.kch }) // 不含 ywdg/NOT_CACHED
        assertEquals(listOf("901040302"), SyllabusCacheFilters.uiList(metas, "不动产").map { it.kch })
        assertEquals(listOf("902021205"), SyllabusCacheFilters.uiList(metas, "902021205").map { it.kch })
        assertTrue(SyllabusCacheFilters.uiList(metas, "不存在").isEmpty())
        assertTrue(SyllabusCacheFilters.uiList(metas, "英文").isEmpty()) // 不把英文缓存混进中文列表

        assertEquals("中文大纲已缓存", SyllabusCacheLabels.stateLabel(metas[0]))
        assertEquals("中文大纲教务未填写", SyllabusCacheLabels.stateLabel(metas[1]))
        assertEquals("下载失败 · 可重试", SyllabusCacheLabels.stateLabel(metas[2]))
        assertEquals("教务在线大纲 syllabus_show", SyllabusCacheLabels.sourceLabel("urp_syllabus_show"))
        assertEquals("英文大纲", SyllabusCacheLabels.langLabel("ywdg"))
    }

    @Test
    fun `清空缓存删掉条目meta与备份且不影响其它目录`() {
        val parent = newRoot()
        val root = File(parent, "curriculum_cache/syllabus")
        val store = SyllabusCacheStore(root)
        val parsed = dgFixture()
        assertTrue(store.saveParsed("901040302", "dg", "不动产估价", parsed, 1_000L))
        assertTrue(store.saveParsed("901040302", "ywdg", "不动产估价", parsed, 1_000L))
        assertTrue(store.saveParsed("902021205", "dg", "形势与政策Ⅴ", parsed, 1_000L))
        val sibling = File(parent, "curriculum_cache/keep.txt").apply { parentFile.mkdirs(); writeText("x") }
        assertEquals(3, store.count())

        assertTrue(store.clear())
        assertFalse(root.exists())
        assertFalse(File(root, "meta.json").exists())
        assertTrue(sibling.exists())
        val after = store.readIndex()
        assertFalse(after.corrupt)
        assertTrue(after.entries.isEmpty())
        assertFalse(after.exists)
        assertNull(store.readEntry("901040302", "dg").entry)
        // 再清一次也成功（幂等）
        assertTrue(store.clear())
    }

    @Test
    fun `历史课表缓存里的课程号可读出去重`() {
        val dir = newRoot()
        val json = Json { encodeDefaults = true }
        val entry = HistoryEntry(
            planCode = "2025-2026-1-1",
            fetchedAt = "2026-12-24T10:00:00+08:00",
            timetable = Timetable(
                courses = listOf(
                    Course(courseNo = "901040302_01", name = "不动产估价"),
                    Course(courseNo = "901040302", name = "不动产估价"),
                    Course(courseNo = "902021205", name = "形势与政策Ⅴ"),
                    Course(courseNo = "", name = "无课程号"),
                ),
            ),
        )
        File(dir, "2025-2026-1-1.json").writeText(json.encodeToString(HistoryEntry.serializer(), entry))
        File(dir, "broken.json").writeText("{not json")
        val refs = HistorySyllabusCourses.read(dir)
        assertEquals(listOf("901040302", "902021205"), refs.map { it.courseNo })
        assertEquals("不动产估价", refs.first().name)
        assertTrue(HistorySyllabusCourses.read(File(dir, "does-not-exist")).isEmpty())
    }

    @Test
    fun `缓存条目可独立携带状态与错误信息`() {
        val e = CachedSyllabusEntry(
            kch = "901040302", lang = "dg", state = SyllabusCacheState.FAILED,
            lastAttemptAt = 123L, source = SyllabusCacheStore.SOURCE_URP, error = "超时",
        )
        val m = e.toMeta()
        assertEquals(SyllabusCacheState.FAILED, m.state)
        assertEquals(0L, m.fetchedAt)
        assertEquals(123L, m.lastAttemptAt)
        assertEquals("超时", e.error)
        assertEquals(0, m.sectionCount)
    }
}
