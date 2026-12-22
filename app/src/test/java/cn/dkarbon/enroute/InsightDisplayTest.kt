package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.CourseOffering
import cn.dkarbon.enroute.data.PlanCompletion
import cn.dkarbon.enroute.data.RichScoreCourse
import cn.dkarbon.enroute.ui.insights.InsightMissing
import cn.dkarbon.enroute.ui.insights.creditTag
import cn.dkarbon.enroute.ui.insights.formatCount
import cn.dkarbon.enroute.ui.insights.insightValue
import cn.dkarbon.enroute.ui.insights.meetingLabel
import cn.dkarbon.enroute.ui.insights.offeringCodeLine
import cn.dkarbon.enroute.ui.insights.passFailPair
import cn.dkarbon.enroute.ui.insights.percentDisplay
import cn.dkarbon.enroute.ui.insights.percentFraction
import cn.dkarbon.enroute.ui.insights.percentIsPositive
import cn.dkarbon.enroute.ui.insights.planPassNote
import cn.dkarbon.enroute.ui.insights.planPassRate
import cn.dkarbon.enroute.ui.insights.placeLabel
import cn.dkarbon.enroute.ui.insights.scoreReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 锁住学业细览的只读展示口径：不把缺值写成 0，不编分数、进度或地点。 */
class InsightDisplayTest {
    @Test
    fun `已出分区分数字与等级 缺成绩保留教务状态`() {
        val numeric = scoreReading(RichScoreCourse(name = "土壤学", score = "78"))
        assertEquals("78", numeric.value)
        assertTrue(numeric.numeric)
        assertFalse(numeric.pending)
        assertFalse(numeric.failed)

        val zero = scoreReading(RichScoreCourse(name = "土壤学", score = "0"))
        assertEquals("0", zero.value)
        assertTrue(zero.numeric)
        assertTrue(zero.failed)

        val failedLetter = scoreReading(RichScoreCourse(name = "土壤学", score = "不及格", gradePoint = "0"))
        assertEquals("不及格", failedLetter.value)
        assertFalse(failedLetter.numeric)
        assertTrue(failedLetter.failed)

        val pending = scoreReading(RichScoreCourse(name = "土壤学", status = "尚未录入"))
        assertEquals("尚未录入", pending.value)
        assertTrue(pending.pending)
        assertFalse(pending.failed)

        val missing = scoreReading(RichScoreCourse(name = "土壤学", score = "--"))
        assertEquals(InsightMissing, missing.value)
        assertTrue(missing.pending)
    }

    @Test
    fun `百分数只做排版不推算`() {
        assertEquals("86.5%", percentDisplay("86.5"))
        assertEquals("86.5%", percentDisplay(" 86.5% "))
        assertEquals("优秀", percentDisplay("优秀"))
        assertNull(percentDisplay(""))
        assertNull(percentDisplay("--"))
        assertNull(percentDisplay("null"))
        assertEquals(0.865f, percentFraction("86.5")!!, 0.0001f)
        assertEquals(1f, percentFraction("120%")!!, 0.0001f)
        assertNull(percentFraction("--"))
        assertNull(percentFraction("NaN"))
        assertTrue(percentIsPositive("0.01"))
        assertFalse(percentIsPositive("0"))
        assertFalse(percentIsPositive(null))
    }

    @Test
    fun `缺字段显示暂缺 双值不补零`() {
        assertEquals(InsightMissing, insightValue(null))
        assertEquals(InsightMissing, insightValue(" — "))
        assertEquals("42.5", insightValue(" 42.5 "))
        assertEquals(InsightMissing, passFailPair(null, null))
        assertEquals("3 / 暂缺", passFailPair("3", null))
        assertEquals("0 / 0", passFailPair("0", "0"))
        assertNull(creditTag("--"))
        assertEquals("2.5 学分", creditTag("2.5"))
        assertEquals("2.5 学分", creditTag("2.5 学分"))
    }

    @Test
    fun `开课时间地点仅由返回字段拼出`() {
        val full = CourseOffering(
            courseNo = "090101",
            sequence = "01",
            name = "土壤学",
            credits = "3",
            weekday = 2,
            startSection = 3,
            span = 2,
            weeks = "1-16周",
            campus = "主校区",
            building = "一教",
            room = "203",
        )
        assertEquals("课程号 090101 · 序号 01", offeringCodeLine(full))
        assertEquals("周二 第3-4节 · 1-16周", meetingLabel(full))
        assertEquals("主校区 · 一教 · 203", placeLabel(full))
        assertEquals("时间未排", meetingLabel(CourseOffering(name = "课程设计")))
        assertEquals("地点未排", placeLabel(CourseOffering(name = "课程设计")))
        assertEquals("周一 第5节", meetingLabel(CourseOffering(name = "体育", weekday = 1, startSection = 5)))
        assertEquals("周一", meetingLabel(CourseOffering(name = "体育", weekday = 1, startSection = 0)))
        assertEquals("", offeringCodeLine(CourseOffering(name = "体育", courseNo = "--", sequence = "")))
        assertEquals("1,234", formatCount(1234))
    }

    @Test
    fun `及格率只认百分比 门数说明不冒充及格率`() {
        val withRate = PlanCompletion(passRatePercent = " 91.25% ", passDetail = "及格56门,未及格0门")
        assertEquals("91.25%", planPassRate(withRate))
        assertEquals("及格56门,未及格0门", planPassNote(withRate))

        val onlyDetail = PlanCompletion(passRatePercent = "--", passDetail = "及格56门,未及格0门")
        assertEquals(InsightMissing, planPassRate(onlyDetail))
        assertEquals("及格56门,未及格0门", planPassNote(onlyDetail))

        assertEquals(InsightMissing, planPassRate(PlanCompletion(passRatePercent = null)))
        assertEquals("", planPassNote(PlanCompletion(passDetail = null)))
    }
}
