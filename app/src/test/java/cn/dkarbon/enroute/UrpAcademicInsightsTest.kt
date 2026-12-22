package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.ScoreInsightKind
import cn.dkarbon.enroute.data.UrpAcademicInsightsApi
import cn.dkarbon.enroute.data.UrpPlanCompletionParser
import cn.dkarbon.enroute.data.UrpScoreInsightsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrpAcademicInsightsTest {
    private val planHtml = """
        <html><body>
        <div class="infobox infobox-green"><div class="infobox-data"><span class="infobox-data-number">197</span><div class="infobox-content">总门数</div></div></div>
        <div class="infobox infobox-blue"><div class="infobox-data"><span class="infobox-data-number">329.0</span><div class="infobox-content">总学分</div></div></div>
        <div class="infobox infobox-pink"><div class="infobox-data"><span class="infobox-data-number">5440.0</span><div class="infobox-content">总课时</div></div></div>
        <div class="infobox infobox-red"><div class="infobox-data"><span class="infobox-data-number">56</span><div class="infobox-content">方案内修读课程门数</div></div></div>
        <div class="infobox infobox-orange2"><div class="infobox-data"><span class="infobox-data-number">0</span><div class="infobox-content">方案外修读课程门数</div></div></div>
        <div class="infobox infobox-blue"><div class="infobox-progress"><div class="easy-pie-chart percentage" data-percent="100.0"><span class="percent">100%</span></div></div><div class="infobox-data"><span class="infobox-text">及格率</span><div class="infobox-content">及格56门,未及格0门</div></div></div>
        <div class="infobox infobox-green infobox-small infobox-dark"><div class="infobox-progress"><div class="easy-pie-chart" data-percent="19.4"><span class="percent">19.4%</span></div></div><div class="infobox-data"><div class="infobox-content" style="width: 210%">未完成课组最</div><div class="infobox-content" style="width: 200%">低进度百分比</div></div></div>
        <div class="infobox infobox-blue infobox-small infobox-dark"><div class="infobox-data"><span class="infobox-data-number">6</span><div class="infobox-content">完成修读课组个数</div></div></div>
        <div class="infobox infobox-grey infobox-small infobox-dark"><div class="infobox-data"><span class="infobox-data-number">10</span><div class="infobox-content">未完成修读课组个数</div></div></div>
        <table><tr><th>序号</th><th>学期学年</th><th>学期要求最低学分</th><th>已修读学分</th><th>已修读学时</th><th>已及格门数</th><th>未及格门数</th><th>学分完成率</th></tr>
        <tr><td>1</td><td>2024-2025学年秋(两学期)</td><td>0.0</td><td>24.05</td><td>446.0</td><td>13</td><td>0</td><td></td></tr>
        <tr><td>2</td><td>2026-2027学年秋(两学期)</td><td>0.0</td><td>3.0</td><td>48.0</td><td>1</td><td>0</td><td></td></tr></table>
        </body></html>
    """.trimIndent()

    @Test fun `培养完成汇总九项与学期表原样解析`() {
        val p = UrpPlanCompletionParser.parse(planHtml)!!
        assertEquals("197", p.totalCourseCount)
        assertEquals("329.0", p.totalCredits)
        assertEquals("5440.0", p.totalHours)
        assertEquals("56", p.inPlanCourseCount)
        assertEquals("0", p.outPlanCourseCount)
        assertEquals("100.0", p.passRatePercent)
        assertEquals("及格56门,未及格0门", p.passDetail)
        assertEquals("6", p.completedGroupCount)
        assertEquals("10", p.pendingGroupCount)
        assertEquals("19.4", p.lowestPendingGroupProgressPercent)
        assertTrue(p.hasTermTable)
        assertEquals(2, p.terms.size)
        assertEquals("2024-2025学年秋(两学期)", p.terms[0].termLabel)
        assertEquals("24.05", p.terms[0].earnedCredits)
        assertNull(p.terms[0].creditCompletionRate) // 空单元格保持缺失，不补 0
        assertEquals("2026-2027学年秋(两学期)", p.terms[1].termLabel)
    }

    @Test fun `培养完成个别指标缺失保留暂缺整页改版返回 null`() {
        val missing = planHtml.replace("<span class=\"infobox-data-number\">329.0</span><div class=\"infobox-content\">总学分</div>", "")
        assertNull(UrpPlanCompletionParser.parse(missing))
        val partial = planHtml.replace("""<span class="infobox-data-number">6</span><div class="infobox-content">完成修读课组个数</div>""", "")
        val p = UrpPlanCompletionParser.parse(partial)!!
        assertNull(p.completedGroupCount)
        assertEquals("10", p.pendingGroupCount)
        assertNull(UrpPlanCompletionParser.parse("<html><body>系统维护</body></html>"))
    }

    private val groupsJson = """
        {"lnList":[
          {"cjlx":"必修课","zxf":0,"yxxf":91.5,"zxs":0,"tgms":44,"wtgms":0,"zms":44,"famc":null,
           "cjList":[{"id":{"courseNumber":"901040302","coureSequenceNumber":"01"},"courseName":"不动产估价","credit":"3","cj":"92.0","gradePointScore":4.2,"gradeName":"优","courseAttributeName":"必修课","academicYearCode":"2026-2027","termName":"秋","examTypeName":null}]},
          {"cjlx":"","zxf":0,"yxxf":0,"tgms":0,"wtgms":0,"zms":0,"cjList":[]}
        ]}
    """.trimIndent()

    @Test fun `课程性质成绩按原分组解析且空占位组不冒充类别`() {
        val r = UrpScoreInsightsParser.parse(groupsJson, ScoreInsightKind.CourseProperty)!!
        assertEquals(1, r.groups.size)
        val g = r.groups[0]
        assertEquals("必修课", g.title)
        assertEquals("91.5", g.earnedCredits)
        assertEquals("44", g.passedCourseCount)
        assertEquals("0", g.failedCourseCount)
        val c = g.courses.single()
        assertEquals("不动产估价", c.name)
        assertEquals("901040302", c.courseNo)
        assertEquals("3", c.credit)
        assertEquals("92.0", c.score)
        assertEquals("4.2", c.gradePoint)
        assertEquals("优", c.grade)
        assertEquals("2026-2027 秋", c.term)
    }

    @Test fun `培养方案组用方案名而非必修标签且保留零学分事实`() {
        val scheme = groupsJson.replace("\"cjlx\":\"必修课\"", "\"cjlx\":\"2024级土地资源管理培养方案\"").replace("\"zxf\":0", "\"zxf\":109").replace("\"zxs\":0", "\"zxs\":1946")
        val g = UrpScoreInsightsParser.parse(scheme, ScoreInsightKind.Scheme)!!.groups.single()
        assertEquals("2024级土地资源管理培养方案", g.title)
        assertEquals("109", g.totalCredits)
        assertEquals("1946", g.totalHours)
    }

    @Test fun `无不及格是成功空列表改版坏 JSON 不当成空`() {
        val empty = """{"lnList":[{"cjlx":"","cjList":[]},{"cjlx":"","cjList":[]}]}"""
        val r = UrpScoreInsightsParser.parse(empty, ScoreInsightKind.Unpassed)!!
        assertTrue(r.groups.isEmpty())
        assertNull(UrpScoreInsightsParser.parse("<html>登录</html>", ScoreInsightKind.Unpassed))
        assertNull(UrpScoreInsightsParser.parse("""{"message":"bad"}""", ScoreInsightKind.Unpassed))
        assertNull(UrpScoreInsightsParser.parse("""{"lnList":[{"cjList":[{"credit":"3"}]}]}""", ScoreInsightKind.Unpassed))
    }

    @Test fun `本学期未出分记录显示状态且不把 GPA 占位零当成绩`() {
        val raw = """{"0":{"state":"1","list":[
          {"courseName":"不动产估价","credit":3,"courseScore":"92","gradePoint":4.2,"levelName":"优","coursePropertyName":"必修课","termCode":"2026-2027","termName":"秋","inputStatusExplain":"确定","id":{"courseNumber":"A","coureSequenceNumber":"01"},"examTypeName":"考试"},
          {"courseName":"土地信息管理","credit":2,"courseScore":"","gradePoint":0,"levelName":"","coursePropertyName":"限修课","termCode":"2026-2027","termName":"秋","inputStatusExplain":"暂存","id":{"courseNumber":"B","coureSequenceNumber":"01"},"examTypeName":"考查"}
        ]}}"""
        val g = UrpScoreInsightsParser.parse(raw, ScoreInsightKind.ThisTerm)!!.groups.single()
        assertEquals(2, g.courses.size)
        assertEquals("92", g.courses[0].score)
        assertEquals("4.2", g.courses[0].gradePoint)
        assertNull(g.courses[1].score)
        assertNull(g.courses[1].gradePoint)
        assertEquals("暂存", g.courses[1].status)
        assertNull(UrpScoreInsightsParser.parse("""{"0":{"state":"0"}}""", ScoreInsightKind.ThisTerm))
    }

    @Test fun `成绩分支 token 必须只从对应分支路径提取`() {
        val html = """
            var old="/student/integratedQuery/scoreQuery/allTermScores/index";
            var a="/student/integratedQuery/scoreQuery/m0346zVTrm/coursePropertyScores/callback";
            var b="/student/integratedQuery/scoreQuery/sBJv1YB0hB/thisTermScores/data";
            var c="/student/integratedQuery/scoreQuery/22Q2M1802f/unpassedScores/callback";
        """.trimIndent()
        assertEquals("m0346zVTrm", UrpAcademicInsightsApi.scoreToken(html, "coursePropertyScores"))
        assertEquals("sBJv1YB0hB", UrpAcademicInsightsApi.scoreToken(html, "thisTermScores"))
        assertEquals("22Q2M1802f", UrpAcademicInsightsApi.scoreToken(html, "unpassedScores"))
        assertNull(UrpAcademicInsightsApi.scoreToken(html, "schemeScores"))
        assertNull(UrpAcademicInsightsApi.scoreToken(html.replace("22Q2M1802f/unpassedScores", "22Q2M1802f/schemeScores"), "unpassedScores"))
    }
}
