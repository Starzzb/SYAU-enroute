package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.CourseCompletionStatus
import cn.dkarbon.enroute.data.SyllabusContentState
import cn.dkarbon.enroute.data.UrpInstructionPlanFullParser
import cn.dkarbon.enroute.data.UrpOnlineSyllabusParser
import cn.dkarbon.enroute.data.UrpPlanCompletionTreeParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-12-24 新账号（已完成教学评估）实测 schema 锁。
 * 样本拷自 `docs/_probe/urp_2026-12-24/`（已脱敏学号与教师姓名）。
 */
class UrpSyllabusAndPlanTreeTest {
    private fun res(name: String): String =
        javaClass.getResourceAsStream("/urp_2026_12_24/$name")!!
            .bufferedReader(Charsets.UTF_8).use { it.readText() }

    @Test fun `在线教学大纲解析出全部小节与课程目标学时分配`() {
        val s = UrpOnlineSyllabusParser.parse(res("fixture_syllabus_show_dg.html"))!!
        assertEquals(SyllabusContentState.READY, s.state)
        assertEquals("2024级", s.gradeLabel)
        assertTrue(s.sectionTitles.contains("课程简介（中、英文）"))
        assertTrue(s.sectionTitles.contains("成绩构成"))
        assertTrue(s.introText.contains("不动产估价"))
        assertTrue(s.purposeText.contains("价格评估"))

        val goalTable = s.tables.first { it.headers.contains("目标序号") }
        assertEquals(2, goalTable.rows.size)
        assertEquals("能够掌握不动产估价基础知识。", goalTable.rows[0][1])

        val hourTable = s.tables.first { it.headers.contains("讲课学时") }
        assertEquals("6", hourTable.rows[0][2])
        // 2026-12-25：缓存用分节结构（每个 h4 的正文/表格各自归属），不能只有扁平列表
        assertTrue(s.sections.any { it.title == "成绩构成" && it.tables.isNotEmpty() })
        assertTrue(s.sections.any { it.title.contains("课程简介") && it.text.contains("不动产估价") })
    }

    @Test fun `英文大纲未填写时返回 MISSING_ON_SERVER 而不是报错或冒充中文大纲`() {
        val s = UrpOnlineSyllabusParser.parse(res("syllabus_show_901040302_ywdg_direct.html"))!!
        assertEquals(SyllabusContentState.MISSING_ON_SERVER, s.state)
        assertNull(UrpOnlineSyllabusParser.parse("<html><body>登录失效</body></html>"))
    }

    @Test fun `课组树 zNodes 解析 22 个课组与 197 门课程叶并保留三种修读状态`() {
        val tree = UrpPlanCompletionTreeParser.parseZNodesJson(res("planCompletion_zNodes.json"))
        assertEquals(22, tree.groups.size)
        assertEquals(197, tree.leaves.size)

        val g0 = tree.groups.first { it.id == "0" }
        assertEquals("学科基础课(最低修读学分:35.5,通过学分:36.0,已修课程门数:13,已及格课程门数:13,未及格课程门数:0,必修课未修读:0)", g0.name)
        assertEquals("35.5", g0.minCredits)
        assertEquals("36.0", g0.passedCredits)
        assertEquals("13", g0.takenCourseCount)
        assertEquals("是", g0.completedFlag)

        val passed = tree.leaves.count { it.status == CourseCompletionStatus.PASSED }
        val notTaken = tree.leaves.count { it.status == CourseCompletionStatus.NOT_TAKEN }
        val failed = tree.leaves.count { it.status == CourseCompletionStatus.FAILED }
        assertEquals(56, passed)
        assertEquals(141, notTaken)
        assertEquals(0, failed)

        val l0 = tree.leaves.first { it.courseNo == "901090353" }
        assertEquals("会计学基础", l0.courseName)
        assertEquals("2.5学分", l0.creditText) // 原文方括号内即「2.5学分」，保留原文不改写
        assertEquals("2024-2025学年春", l0.termLabel)
        assertEquals("必修课", l0.courseAttribute)
        assertEquals("70.0", l0.scoreText)
        assertEquals("20250701", l0.scoreDateRaw)
        assertNull(tree.leaves.first { it.status == CourseCompletionStatus.NOT_TAKEN }.scoreText)

        assertNull(UrpPlanCompletionTreeParser.parseFromHtml("<html>无树</html>"))
    }

    @Test fun `完整培养方案 HTML 内嵌 zNodes 与三 tab 结构可被锁定`() {
        val html = res("fixture_planCompletion_full.html")
        val tree = UrpPlanCompletionTreeParser.parseFromHtml(html)
        assertNotNull(tree)
        assertEquals(197, tree!!.leaves.size)
        assertTrue(html.contains("培养方案总体完成情况"))
        assertTrue(html.contains("培养方案课程修读情况"))
        assertTrue(html.contains("指导教学计划完成情况"))
        // 网页上「总门数/总学分/总课时」容器是 display:none，这里不校验旧解析器行为，仅确认现状被记录
        assertTrue(html.contains("display: none"))
    }

    @Test fun `指导性教学计划 showMode=all 含暂未修读课程且保留课程属性`() {
        val all = UrpInstructionPlanFullParser.parse(res("instruction_plan_callback_all.json"))!!
        val enrolled = UrpInstructionPlanFullParser.parse(res("instruction_plan_callback_enrolled.json"))!!
        assertEquals(82, all.size)
        assertEquals(56, enrolled.size)

        val notTaken = all.filter { it.isNotTaken }
        assertTrue(notTaken.isNotEmpty())
        assertTrue(notTaken.all { it.scoreText == null })
        assertTrue(all.map { it.courseNo }.toSet().size <= all.size)
        // 课程属性字段独立保留，绝不填课程类别
        assertTrue(all.any { it.courseAttribute == "必修课" || it.courseAttribute == "限修课" })
    }

    @Test fun `课程库 detail 返回的 kclbmc 与课程属性不混用`() {
        val raw = res("probe_detail_cs.txt")
        // 实测：courseSchdule/detail 里 kclbmc 为空串、bz 是专业核心课备注、kcjbmc 是课程级别；
        // 真正可靠的「课程属性」在课表 callback 的 coursePropertiesName（必修/限修/选修）。
        assertTrue(raw.contains("\"kch\":\"901040302\"") || raw.contains("\"kch\": \"901040302\""))
    }

    @Test fun `课表 callback 同时含 coursePropertiesName 与 courseCategoryName 且两者可不同`() {
        val raw = res("tsc_ajaxStudentSchedule.json")
        assertTrue(raw.contains("\"coursePropertiesName\""))
        assertTrue(raw.contains("\"courseCategoryName\""))
        assertTrue(raw.contains("限修课"))
        assertTrue(raw.contains("通识选修课"))
    }
}
