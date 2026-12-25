package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.ProbeCatalog
import cn.dkarbon.enroute.data.ProbeResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 锁住接口诊断的 17 条清单，以及「什么算通过」的口径。
 *
 * 这几件事都曾经出过错或者很容易出错：
 * - 顺序：带 token 的几条必须排在被依赖者后面，否则永远拿不到 token
 * - 口径：学籍/两份课表/成绩首页/方案页/培养完成情况/在线大纲本来返回 HTML，不能拿 JSON 当通过标准
 * - 诚实：请求没发出去（-1）不能凑一个假的 200 出来
 * - 新增（2026-12-24 实测）：`planCompletion.index`、`plan.all`、`syllabus.show` 三条只读接口
 */
class ProbeCatalogTest {

    @Test
    fun `清单是 17 条`() {
        assertEquals(17, ProbeCatalog.specs.size)
    }

    @Test
    fun `id 不重复`() {
        val ids = ProbeCatalog.specs.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `带 token 的几条排在被依赖者之后`() {
        val index = ProbeCatalog.specs.withIndex().associate { it.value.id to it.index }
        // 成绩数据要成绩首页先给出 token
        assertTrue(index.getValue("score.data") > index.getValue("score.index"))
        // 方案明细（已修读 / 全部）要方案页先给出 token 与方案号
        assertTrue(index.getValue("plan.detail") > index.getValue("plan.index"))
        assertTrue(index.getValue("plan.all") > index.getValue("plan.index"))
        // 旧行为保留在前，全量视图排在其后
        assertTrue(index.getValue("plan.all") > index.getValue("plan.detail"))
    }

    @Test
    fun `token 只出现在依赖 token 的那几条路径里`() {
        val withToken = ProbeCatalog.specs.filter { it.path.contains(ProbeCatalog.TOKEN) }.map { it.id }
        assertEquals(listOf("score.data", "score.pass", "plan.detail", "plan.all"), withToken)
    }

    @Test
    fun `新接口的路径与通过口径已锁定`() {
        val byId = ProbeCatalog.specs.associateBy { it.id }

        val completion = byId.getValue("planCompletion.index")
        assertEquals("/student/integratedQuery/planCompletion/index", completion.path)
        assertFalse("培养完成情况是服务端渲染 HTML", completion.expectJson)

        val all = byId.getValue("plan.all")
        assertEquals(
            "/student/integratedQuery/instructionPlanQuery/${ProbeCatalog.TOKEN}/detail/callback",
            all.path,
        )
        assertTrue("plan.all 的 callback 返回 JSON", all.expectJson)
        // 与旧 plan.detail 是同一个只读 callback，只靠 showMode 区分；旧条目必须保留
        assertEquals(byId.getValue("plan.detail").path, all.path)

        val syllabus = byId.getValue("syllabus.show")
        assertEquals(
            "/student/courseSelect/calendarSemesterCurriculum/syllabus_show?kch=901040302&lx=dg",
            syllabus.path,
        )
        assertFalse("在线大纲是 HTML 片段，不拿 JSON 当通过标准", syllabus.expectJson)
    }

    @Test
    fun `plan all 按 JSON 判定通过`() {
        val all = ProbeCatalog.specs.first { it.id == "plan.all" }
        assertTrue(ProbeCatalog.ok(all, ProbeResult("/x", 200, 900, true, "{\"list\":[]}")))
        // 200 但返回登录页 HTML —— 必须算不通
        assertFalse(ProbeCatalog.ok(all, ProbeResult("/x", 200, 900, false, "<html>登录")))
        // 没发出去（缺 token / 没登录）—— 状态码如实是负，算不通
        assertFalse(ProbeCatalog.ok(all, ProbeResult("/x", -1, 0, false, "培养方案页没给出 token 或方案计划号")))
    }

    @Test
    fun `在线大纲按 HTML 有内容判定通过`() {
        val syllabus = ProbeCatalog.specs.first { it.id == "syllabus.show" }
        // 返回大纲 HTML（哪怕 dgFlag 标记为无）→ 200 且有内容算通
        assertTrue(ProbeCatalog.ok(syllabus, ProbeResult("/x", 200, 27_000, false, "<html>教学大纲查看")))
        // 空响应不算通
        assertFalse(ProbeCatalog.ok(syllabus, ProbeResult("/x", 200, 0, false, "")))
        // 302 被踢回登录页不算通
        assertFalse(ProbeCatalog.ok(syllabus, ProbeResult("/x", 302, 0, false, "")))
    }

    @Test
    fun `HTML 接口不拿 JSON 当通过标准`() {
        val roll = ProbeCatalog.specs.first { it.id == "roll.info" }
        assertFalse(roll.expectJson)
        // 返回 HTML、状态 200、有内容 —— 算通
        assertTrue(ProbeCatalog.ok(roll, ProbeResult("/x", 200, 8123, false, "<html>")))
        // 同样是 HTML 但一个字都没有 —— 不算通
        assertFalse(ProbeCatalog.ok(roll, ProbeResult("/x", 200, 0, false, "")))
        // 状态不对 —— 不算通
        assertFalse(ProbeCatalog.ok(roll, ProbeResult("/x", 500, 40, false, "err")))
    }

    @Test
    fun `JSON 接口要求真的是 JSON`() {
        val score = ProbeCatalog.specs.first { it.id == "score.data" }
        assertTrue(ProbeCatalog.ok(score, ProbeResult("/x", 200, 900, true, "{\"a\":1}")))
        // 200 但返回的是登录页 HTML —— 常见于登录态过期，必须算不通
        assertFalse(ProbeCatalog.ok(score, ProbeResult("/x", 200, 900, false, "<html>登录")))
    }

    @Test
    fun `没发出去的请求算失败且状态码如实是负`() {
        val any = ProbeCatalog.specs.first()
        assertFalse(ProbeCatalog.ok(any, ProbeResult("/x", -1, 0, false, "请求失败")))
    }

    @Test
    fun `还没出结果的行显示省略号`() {
        assertEquals("…", ProbeCatalog.metaLine(null))
    }

    @Test
    fun `失败的行不显示状态码`() {
        assertEquals("— · 失败", ProbeCatalog.metaLine(ProbeResult("/x", -1, 0, false, "")))
    }

    @Test
    fun `成功的行显示状态码和字节数`() {
        assertEquals("200 · 1.2 KB", ProbeCatalog.metaLine(ProbeResult("/x", 200, 1229, true, "")))
        assertEquals("200 · 512 B", ProbeCatalog.metaLine(ProbeResult("/x", 200, 512, true, "")))
        assertEquals("200 · 31 KB", ProbeCatalog.metaLine(ProbeResult("/x", 200, 31 * 1024, true, "")))
    }

    @Test
    fun `跳转回登录页的行说未登录而不是零字节`() {
        // 教务把没带有效会话的请求 302 回登录页。这时候报「0 B」等于什么都没说。
        assertEquals("302 · 未登录", ProbeCatalog.metaLine(ProbeResult("/x", 302, 0, false, "")))
        assertEquals("302 · 未登录", ProbeCatalog.metaLine(ProbeResult("/x", 302, 512, false, "")))
    }

    @Test
    fun `每条路径都已落成绝对路径`() {
        ProbeCatalog.specs.forEach { spec ->
            assertTrue("${spec.id} 路径必须以 / 开头", spec.path.startsWith("/student/"))
        }
    }
    @Test
    fun `服务器明确拒绝与连不上分开算`() {
        assertTrue(ProbeCatalog.refused(403))
        assertTrue(ProbeCatalog.refused(412))
        assertTrue(ProbeCatalog.refused(429))
        assertFalse(ProbeCatalog.refused(302))
        assertFalse(ProbeCatalog.refused(500))
        assertFalse(ProbeCatalog.refused(-1))
    }
}
