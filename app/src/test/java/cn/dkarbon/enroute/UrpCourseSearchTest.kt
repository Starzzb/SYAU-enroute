package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.CourseOfferingQuery
import cn.dkarbon.enroute.data.UrpCourseSearchParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UrpCourseSearchTest {
    @Test fun `全校开课请求保留教务原始字段与分页上限`() {
        val empty = CourseOfferingQuery(term = "2026-2027-1-1", pageNum = 0, pageSize = 500)
        val f = empty.toForm().toMap()
        assertEquals("2026-2027-1-1", f["zxjxjhh"])
        assertEquals(listOf(
            "zxjxjhh", "kkxsh", "kkxqh", "jxlh", "jash", "skxq", "skjc", "kch", "kcm",
            "kclb", "skjs", "xqname", "jcname", "jxlname", "jasname", "pageNum", "pageSize",
        ), empty.toForm().map { it.first })
        assertEquals("1", f["pageNum"])
        assertEquals("50", f["pageSize"])
        assertEquals("", f["skjs"])
        val query = CourseOfferingQuery(term = "2026-2027-1-1", keyword = "土地", teacher = "王", weekday = "3", startSection = "1", pageNum = 2, pageSize = 20)
        assertEquals("土地", query.toForm().toMap()["kcm"])
        assertEquals("王", query.toForm().toMap()["skjs"])
        assertEquals("3", query.toForm().toMap()["skxq"])
        assertEquals("2", query.toForm().toMap()["pageNum"])
    }

    @Test fun `全校开课分页与记录原样解析`() {
        val raw = """{"pfcx":0,"list":{"pageSize":2,"pageNum":1,"pageContext":{"totalCount":4201},"records":[
          {"zxjxjhh":"2026-2027-1-1","kch":"901081315","kxh":"04","kcm":"动物生物化学","xf":"3","xs":"48","kkxsh":"108","kkxsjc":"动物科学与医学学院","kslxmc":"常规考试（闭卷）","skjs":"梁巍巍* ","skzc":"000001","skxq":3,"skjc":1,"cxjc":2,"xss":70,"zcsm":"第6周","kclbmc":"必修课","xqm":"主校","jxlm":"第二教学楼","jasm":"208"},
          {"kch":"X02","kxh":"01","kcm":"无排课记录","skjs":null,"skxq":0,"skjc":null,"cxjc":null}
        ]}}"""
        val p = UrpCourseSearchParser.parse(raw)!!
        assertEquals(4201, p.totalCount)
        assertEquals(1, p.pageNum)
        assertEquals(2, p.pageSize)
        assertEquals(2, p.records.size)
        val c = p.records[0]
        assertEquals("901081315", c.courseNo)
        assertEquals("04", c.sequence)
        assertEquals("动物生物化学", c.name)
        assertEquals("3", c.credits)
        assertEquals("48", c.hours)
        assertEquals("梁巍巍*", c.teacher)
        assertEquals("动物科学与医学学院", c.department)
        assertEquals("主校", c.campus)
        assertEquals("第二教学楼", c.building)
        assertEquals("208", c.room)
        assertEquals(3, c.weekday)
        assertEquals(1, c.startSection)
        assertEquals(2, c.span)
        assertEquals("第6周", c.weeks)
        assertEquals("必修课", c.category)
        assertEquals("常规考试（闭卷）", c.assessment)
        val c2 = p.records[1]
        assertNull(c2.teacher)
        assertNull(c2.weekday) // 0 表示未排时间，不是周日
        assertNull(c2.startSection)
        assertNull(c2.span)
    }

    @Test fun `成功空页与失败改版区分`() {
        val empty = UrpCourseSearchParser.parse("""{"pfcx":0,"list":{"pageSize":20,"pageNum":2,"pageContext":{"totalCount":0},"records":[]}}""")!!
        assertEquals(0, empty.totalCount)
        assertEquals(2, empty.pageNum)
        assertEquals(0, empty.records.size)
        assertNull(UrpCourseSearchParser.parse("""{"pfcx":1,"list":[]}"""))
        assertNull(UrpCourseSearchParser.parse("""{"pfcx":0,"list":{}}"""))
        assertNull(UrpCourseSearchParser.parse("""{"pfcx":0,"list":{"pageSize":20,"pageNum":1,"pageContext":{"totalCount":2},"records":[{"kch":"X"}]}}"""))
        assertNull(UrpCourseSearchParser.parse("<html>登录</html>"))
    }
}
