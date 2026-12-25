package cn.dkarbon.enroute.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LibraryJsonAndParsingTest {
    private fun obj(text: String): JsonObject = LibraryJson.parse(text) as JsonObject

    @Test
    fun jsonParserPreservesLongIdsNullsOrderAndEscapes() {
        val parsed = obj(
            """{"id":9007199254740993,"data":null,"ok":true,"n":-12.5e2,"text":"a\"b\\c\n\u4e2d","first":1,"second":2}""",
        )
        assertEquals(9007199254740993L, parsed.longOrNull("id")!!)
        assertTrue(parsed["data"] is JsonNull)
        assertEquals(true, parsed.boolOrNull("ok"))
        assertEquals("a\"b\\c\n中", parsed.stringOrNull("text"))
        assertEquals(listOf("id", "first", "second"), parsed.scalarFields().keys.filter { it in setOf("id", "first", "second") })
        assertEquals(9007199254740993L, LibraryJson.integralOrNull("9007199254740993")!!)
    }

    @Test
    fun jsonParserRejectsHtmlAndTrailingGarbage() {
        assertThrows(JsonParseFailure::class.java) { LibraryJson.parse("<html><body>502</body></html>") }
        assertThrows(JsonParseFailure::class.java) { LibraryJson.parse("{\"code\":0} trailing") }
        assertThrows(JsonParseFailure::class.java) { LibraryJson.parse("{\"code\":}") }
    }

    @Test
    fun envelopeAndFormatErrorsNeverTurnHtmlIntoSuccess() {
        assertThrows(LibraryFormatException::class.java) {
            parseEnvelope("<html><body>系统维护</body></html>")
        }
        assertThrows(LibraryFormatException::class.java) { parseEnvelope("{\"message\":\"no code\"}") }
        val envelope = parseEnvelope("{\"code\":0,\"message\":\"查询成功\",\"data\":{\"id\":100489476},\"count\":2}")
        assertEquals(0, envelope.code)
        assertEquals("查询成功", envelope.message)
        assertEquals(2, envelope.count)
        assertNotNull(envelope.data)
        val nullEnvelope = parseEnvelope("{\"code\":300,\"message\":\"\",\"data\":null}")
        assertNull(nullEnvelope.data)
    }

    @Test
    fun configReadsKeyValueArrayAndSysKindString() {
        val data = LibraryJson.parse(
            """[{"sysKey":"loginCode","sysValue":null},{"sysKey":"sysname","sysValue":"图书馆座位预约管理系统"},{"sysKey":"syskind","sysValue":"8"},{"sysKey":"copyrightInfo","sysValue":"图书馆"}]""",
        )
        val config = parseConfig(data)
        assertEquals("图书馆座位预约管理系统", config.title)
        assertEquals(8, config.sysKind)
        assertEquals(PortalConfig("", null), parseConfig(null))
    }

    @Test
    fun statusCountsKeepMissingValuesNull() {
        val counts = parseStatusCounts(obj("{\"available\":1908,\"used\":537}"))
        assertEquals(1908, counts.available)
        assertEquals(537, counts.used)
        val partial = parseStatusCounts(obj("{\"available\":\"7\",\"used\":null}"))
        assertEquals(7, partial.available)
        assertNull(partial.used)
        val missing = parseStatusCounts(null)
        assertNull(missing.available)
        assertNull(missing.used)
    }

    @Test
    fun seatMenuParsesLongIdsNestedAreasAndNullableCounts() {
        val data = LibraryJson.parse(
            """[
              {"id":100489470,"name":"图书馆二楼","totalCount":506,"remainCount":392,"spanDay":false,
               "children":[
                 {"id":100489476,"name":"二楼A区","totalCount":152,"remainCount":113,"spanDay":false,"property":0},
                 {"id":9007199254740993,"name":"扩展区","remainCount":null,"spanDay":true}
               ]},
              {"id":100489471,"name":"图书馆三楼","children":[]}
            ]""",
        )
        val buildings = parseSeatMenu(data)
        assertEquals(2, buildings.size)
        val first = buildings[0]
        assertEquals(100489470L, first.id)
        assertEquals("图书馆二楼", first.name)
        assertEquals(506, first.total)
        assertEquals(392, first.remain)
        assertEquals(2, first.areas.size)
        val area = first.areas[0]
        assertEquals(100489476L, area.id)
        assertEquals("二楼A区", area.name)
        assertEquals(152, area.total)
        assertEquals(113, area.remain)
        assertEquals(false, area.spanDay)
        assertEquals(0, area.property)
        assertEquals(9007199254740993L, first.areas[1].id)
        assertNull(first.areas[1].remain)
        assertNull(buildings[1].total)
    }

    @Test
    fun seatParserKeepsRawRuleAndInfersAvailabilityConservatively() {
        val data = obj(
            """{
              "devId":100489476,"devSn":"A-01","devName":"二楼&nbsp;A-01","status":"1","openState":"1",
              "onlyView":false,"xCoord":12,"yCoord":34,
              "resvRule":{"ruleId":9007199254740993,"limit":2,"cancelTime":"30","earliestResvTime":"45",
                          "latestResvTime":1440,"minResvTime":30,"maxResvTime":240,"futureField":"keep"},
              "resvInfo":[{"uuid":"resv-uuid-1","resvId":77,"resvStatus":4,"startTime":"2026-12-22 10:00:00"}]
            }""",
        )
        val seat = parseSeat(data)!!
        assertEquals(100489476L, seat.id)
        assertEquals("二楼 A-01", seat.label)
        assertEquals("A-01", seat.devSn)
        assertEquals("1", seat.rawStatus)
        assertEquals("1", seat.rawOpenState)
        assertFalse(seat.onlyView)
        assertEquals(SeatAvailability.UNKNOWN, seat.availability)
        assertEquals(9007199254740993L, seat.ruleId)
        assertEquals(9007199254740993L, seat.rule?.ruleId)
        assertEquals(2, seat.rule?.limit)
        assertEquals(30, seat.rule?.cancelMinutes)
        assertEquals(45, seat.rule?.earliestMinutes)
        assertEquals(1440, seat.rule?.latestMinutes)
        assertEquals(30, seat.rule?.minResvMinutes)
        assertEquals(240, seat.rule?.maxResvMinutes)
        assertEquals("keep", seat.rule?.raw?.get("futureField"))
        assertEquals("12", seat.raw["xCoord"])
        assertEquals(1, seat.resvInfo.size)
        assertEquals("resv-uuid-1", seat.resvInfo[0].uuid)
        assertEquals(77L, seat.resvInfo[0].resvId)
    }

    @Test
    fun onlyViewAndExplicitClosedStatesNeverLookAvailable() {
        val onSite = parseSeat(obj("{\"devId\":5,\"devName\":\"现场座\",\"onlyView\":true}"))!!
        assertEquals(SeatAvailability.ON_SITE_ONLY, onSite.availability)

        val closedOpen = parseSeat(obj("{\"devId\":6,\"devName\":\"关闭座\",\"status\":null,\"openState\":\"0\"}"))!!
        assertEquals(SeatAvailability.UNAVAILABLE, closedOpen.availability)
        assertNull(closedOpen.ruleId)

        val closedStatus = parseSeat(obj("{\"devId\":7,\"status\":false,\"openState\":\"1\"}"))!!
        assertEquals(SeatAvailability.UNAVAILABLE, closedStatus.availability)

        val unknown = parseSeat(obj("{\"devId\":8}"))!!
        assertEquals(SeatAvailability.UNKNOWN, unknown.availability)
        assertEquals("—", unknown.label)
        assertEquals("", unknown.rawStatus)
    }

    @Test
    fun areaBoardUsesDevIdArraysAndSkipsEntriesWithoutId() {
        val data = LibraryJson.parse(
            """[{"devId":11,"devSn":"S11","devName":"座位11","status":0,"resvRule":{"ruleId":101}},
                {"devSn":"NO-ID"},
                {"id":12,"devName":"备用字段座位"}]""",
        )
        val board = parseAreaBoard(data, areaId = 100489476L, date = LocalDate.of(2026, 12, 22), count = 3)
        assertEquals(100489476L, board.areaId)
        assertEquals(LocalDate.of(2026, 12, 22), board.date)
        assertEquals(2, board.seats.size)
        assertEquals(11L, board.seats[0].id)
        assertEquals(101L, board.seats[0].ruleId)
        assertEquals(12L, board.seats[1].id)
        assertEquals(3, board.count)
        assertTrue(parseAreaBoard(null, 1L, LocalDate.of(2026, 12, 22)).seats.isEmpty())
    }

    @Test
    fun areaBoardRejectsNonArrayMalformedData() {
        assertThrows(LibraryFormatException::class.java) {
            parseAreaBoard(JsonString("oops"), 1L, LocalDate.of(2026, 12, 22))
        }
    }

    @Test
    fun newsDecodesVerifiedPortalTokensAndNeverExposesUnknownOrActiveMarkup() {
        val data = LibraryJson.parse(
            """[{"uuid":"notice-1","title":" <b>安全用电须知</b> ","content":"PA==pPg==　　图书馆全馆禁止吸烟。PA==brPg==PA==strongPg==请读者遵守。PA==/strongPg==PA==/pPg==","gmtCreate":"2023-11-17 14:36:15"},
                {"uuid":"notice-2","title":null,"content":"secret-raw","gmtCreate":1700000000000}]""",
        )
        val notices = parseNews(data)
        assertEquals(2, notices.size)
        assertEquals("notice-1", notices[0].uuid)
        assertEquals("安全用电须知", notices[0].title)
        assertEquals("图书馆全馆禁止吸烟。\n请读者遵守。", notices[0].contentPlain)
        assertEquals("2023-11-17 14:36:15", notices[0].gmtCreate)
        assertEquals("暂缺", notices[1].title)
        assertNull(notices[1].contentPlain)
        assertFalse(notices.any { it.contentPlain?.contains("PA==") == true || it.contentPlain?.contains("secret-raw") == true })
        val active = LibraryRules.decodeNoticeContent("PA==pPg==可见PA==/pPg==PA==scriptPg==alert(1)PA==/scriptPg==")
        assertEquals("可见", active)
        assertEquals("a \"b\" & c < d > e", LibraryRules.decodeNoticeContent("a Ig==bIg== Jg== c PA== d Pg== e"))
        assertNull(LibraryRules.decodeNoticeContent("PA==pPg==PA==/pPg=="))
        assertNull(LibraryRules.decodeNoticeContent("plain HTML is not an encoded portal body"))
    }

    @Test
    fun htmlCleaningRemovesMarkupDecodesEntitiesAndKeepsLineBreaks() {
        val html = "<style>.x{color:red}</style><p>第一段&nbsp;&amp;&nbsp;第二段</p>" +
            "<script>alert('x')</script><div>下一行<br>换行 &lt;safe&gt; &#x4E2D; &#20013;</div>" +
            "<!-- hidden --><ul><li>甲</li><li>乙</li></ul>"
        assertEquals(
            "第一段 & 第二段\n下一行\n换行 <safe> 中 中\n甲\n乙",
            LibraryHtml.toPlain(html, 200),
        )
        assertEquals("abcd…", LibraryHtml.toPlain("abcdefghij", 5))
        assertTrue(LibraryHtml.toPlain("a".repeat(500), 20)!!.length <= 20)
        assertNull(LibraryHtml.toPlain("  <div> </div>  ", 100))
        assertNull(LibraryHtml.toPlain(null, 100))
    }

    @Test
    fun htmlCleaningTreatsScriptWithoutClosingTagAsUntrustedRemainder() {
        val cleaned = LibraryHtml.toPlain("可见<p>第二段</p><script>ignored forever", 100)
        assertEquals("可见\n第二段", cleaned)
        assertEquals("a < b && c > d", LibraryHtml.toPlain("a < b &amp;&amp; c &gt; d", 100))
    }

    @Test
    fun rulesMapOnlyConfirmedStatusBitsAndKeepUnknownBitsNumeric() {
        assertEquals("未开始", LibraryRules.describeReservationStatus(2))
        assertEquals("已开始", LibraryRules.describeReservationStatus(4))
        assertEquals("已违约", LibraryRules.describeReservationStatus(16))
        assertEquals("已结束", LibraryRules.describeReservationStatus(128))
        assertEquals("待审核", LibraryRules.describeReservationStatus(256))
        assertEquals("审核未通过", LibraryRules.describeReservationStatus(512))
        assertEquals("未开始、已开始", LibraryRules.describeReservationStatus(6))
        assertEquals("已签到", LibraryRules.describeReservationStatus(64))
        assertEquals("已暂离", LibraryRules.describeReservationStatus(2048))
        assertEquals("审核通过", LibraryRules.describeReservationStatus(1024))
        assertEquals("待同意", LibraryRules.describeReservationStatus(8192))
        val unknown = LibraryRules.describeReservationStatus(4096)
        assertTrue(unknown.contains("4096"))
        assertTrue(unknown.contains("暂缺"))
        assertEquals("状态说明暂缺", LibraryRules.describeReservationStatus(null))
        assertTrue(LibraryRules.describeReservationStatus(0).contains("0"))
    }

    @Test
    fun friendlyTimeFormatsMillisLocallyAndLeavesOrdinaryStringsUntouched() {
        val zone = ZoneId.of("Asia/Shanghai")
        assertEquals("2023-11-15 06:13", friendlyTimeString("1700000000000", zone))
        assertEquals("2023-11-15 06:13", friendlyTimeString("1700000000", zone))
        assertEquals("2026-12-22 10:30:00", friendlyTimeString("2026-12-22 10:30:00", zone))
        assertNull(friendlyTimeString("  ", zone))
        assertEquals("2026-12-22 10:30:00", formatReservationTime(java.time.LocalDateTime.of(2026, 12, 22, 10, 30, 59)))
    }

    @Test
    fun reservationParsingIsLenientAboutAliasesTimesAndMissingFields() {
        val zone = ZoneId.of("Asia/Shanghai")
        val data = LibraryJson.parse(
            """[
              {"resvUUID":"r-1","resvId":"9007199254740993","resvStatus":256,"testName":"<b>一楼座位</b>",
               "roomName":"一楼A区","devName":null,"trueName":"张三","startTime":"2026-12-22 10:00:00",
               "endTime":1700000000000,"gmtCreate":1700000000,"resvBeginTime":"2026-12-22 10:00:00",
               "latestCheckInTime":null,"extra":"保留"},
              {"uuid":"r-2","resvStatus":64,"title":"状态未确证"}
            ]""",
        )
        val page = parseReservations(data, count = 9, zone = zone)
        assertEquals(9, page.total)
        assertEquals(2, page.items.size)
        val first = page.items[0]
        assertEquals("r-1", first.uuid)
        assertEquals(9007199254740993L, first.resvId)
        assertEquals(256, first.resvStatus)
        assertEquals("待审核", first.statusText)
        assertEquals("一楼座位", first.title)
        assertEquals("一楼A区", first.roomName)
        assertNull(first.devName)
        assertNull(first.latestCheckInTime)
        assertEquals("2026-12-22 10:00:00", first.startTime)
        assertEquals("2023-11-15 06:13", first.endTime)
        assertEquals("2023-11-15 06:13", first.gmtCreate)
        assertEquals("保留", first.raw["extra"])
        val second = page.items[1]
        assertEquals("r-2", second.uuid)
        assertEquals("已签到", second.statusText)
        assertNull(second.roomName)
        assertNull(second.resvId)
    }

    @Test
    fun duplicateReservationUuidsAreDroppedKeepingFirstRecord() {
        val data = LibraryJson.parse(
            """[
              {"uuid":"same-uuid","title":"先出现"},
              {"uuid":"same-uuid","title":"重复"},
              {"resvUUID":"same-uuid","title":"另一种字段重复"},
              {"uuid":"","title":"缺UUID仍保留"},
              {"uuid":"other","title":"另一条"}
            ]""",
        )
        val items = parseReservations(data).items
        assertEquals(listOf("same-uuid", "", "other"), items.map { it.uuid })
        assertEquals("先出现", items[0].title)
        assertEquals("缺UUID仍保留", items[1].title)
        assertFalse(items[1].canRequestCancel)
        assertTrue(items[0].canRequestCancel)
    }

    @Test
    fun creditsKeepRawOrderedScalarFieldsAndSkipSensitiveOrEmptyValues() {
        val data = LibraryJson.parse(
            """[
              {"title":"<b>加分</b>","reason":"志愿服务","delta":2,"empty":null,"blank":"  ",
               "token":"do-not-show","password":"also-hidden","nested":{"x":1},"flag":true},
              {"reason":"仅有原因","value":0}
            ]""",
        )
        val records = parseCredits(data)
        assertEquals(2, records.size)
        val first = records[0]
        assertEquals("加分", first.title)
        assertEquals(
            listOf("title" to "加分", "reason" to "志愿服务", "delta" to "2", "flag" to "true"),
            first.lines,
        )
        assertFalse(first.lines.any { it.first == "token" || it.first == "password" || it.first == "nested" })
        assertEquals("仅有原因", records[1].title)
        assertEquals(listOf("reason" to "仅有原因", "value" to "0"), records[1].lines)
    }

    @Test
    fun noticeDecoderOnlyRestoresFourPortalTokensThenSanitizes() {
        val encoded = "PA==pPg==第一段PA==/pPg==PA==pPg==第二段PA==/pPg=="
        assertEquals("第一段\n第二段", LibraryRules.decodeNoticeContent(encoded))
        assertNull(LibraryRules.decodeNoticeContent("普通文本，不是门户编码"))
        assertNull(LibraryRules.decodeNoticeContent("   "))
        assertNull(LibraryRules.decodeNoticeContent(null))
        val script = "PA==scriptPg==alert(1)PA==/scriptPg==PA==pPg==正文PA==/pPg=="
        val plain = LibraryRules.decodeNoticeContent(script).orEmpty()
        assertTrue(plain.contains("正文"))
        assertFalse(plain.contains("<script"))
        assertFalse(plain.contains("PA=="))
    }

    @Test
    fun helpSectionsDecodeKnownBodiesAndDropBlankEntries() {
        val data = LibraryJson.parse(
            """[
              {"sysKind":"4","content":"PA==pPg==请携带校园卡PA==/pPg=="},
              {"sysKind":"8","content":"PA==pPg==座位预约须知PA==/pPg=="},
              {"sysKind":"1","content":"   "},
              {"sysKind":"2","content":"无已知编码标记"}
            ]""",
        )
        val sections = parseHelp(data)
        assertEquals(3, sections.size)
        assertEquals("设备外借", sections[0].category)
        assertEquals("请携带校园卡", sections[0].body)
        assertEquals("座位预约", sections[1].category)
        assertEquals("座位预约须知", sections[1].body)
        assertEquals("电子阅览室", sections[2].category)
        assertEquals("无已知编码标记", sections[2].body)
        assertTrue(parseHelp(null).isEmpty())
    }

    @Test
    fun ownFeedbackKeepsReplyTimeUnreadAndSkipsMissingBody() {
        val data = LibraryJson.parse(
            """{"list":[
              {"uuid":"f-1","content":"PA==pPg==座位灯坏了PA==/pPg==","replyContent":"PA==pPg==已报修PA==/pPg==",
               "gmtCreate":"2026-12-20 08:30:00","status":7},
              {"uuid":"f-2","content":"建议延长开放时间","replyContent":null,"status":8},
              {"uuid":"f-3","content":""}
            ]}""",
        )
        val page = parseOwnFeedback(data, 5)
        assertEquals(5, page.total)
        assertEquals(2, page.items.size)
        val first = page.items[0]
        assertEquals("f-1", first.uuid)
        assertEquals("座位灯坏了", first.content)
        assertEquals("已报修", first.reply)
        assertEquals("2026-12-20 08:30:00", first.gmtCreate)
        assertEquals(true, first.unread)
        val second = page.items[1]
        assertEquals("f-2", second.uuid)
        assertNull(second.reply)
        assertEquals(false, second.unread)
        assertNull(second.gmtCreate)
    }

    @Test
    fun contactReadsOnlyPhoneAndEmailWithoutFallbackValues() {
        val parsed = parseContactDetails(
            obj("""{"handPhone":" 13800000000 ","email":"","name":"张三","token":"do-not-show"}"""),
        )
        assertEquals("13800000000", parsed.handPhone)
        assertNull(parsed.email)
        val missing = parseContactDetails(null)
        assertNull(missing.handPhone)
        assertNull(missing.email)
    }

    @Test
    fun creditSurplusKeepsOnlyVisibleScalarsWithoutInventingUnits() {
        val parsed = parseCreditSurplus(
            obj("""{"surplus":5,"used":0,"ratio":1.5,"nested":{"x":1},"token":"hidden"}"""),
        )
        assertEquals(listOf("surplus" to "5", "used" to "0", "ratio" to "1.5"), parsed.lines)
        assertEquals(listOf("剩余" to "12"), parseCreditSurplus(JsonNumber("12")).lines)
        assertTrue(parseCreditSurplus(null).lines.isEmpty())
    }

    @Test
    fun renewalOptionsFollowServerIntervalAndRejectIncompleteRules() {
        val quote = parseRenewalQuote(obj("""{"min":15,"max":70,"timeInterval":15}"""), 9007199254740993L)
        assertEquals(9007199254740993L, quote.resvId)
        assertEquals(listOf(15, 30, 45, 60), quote.options)
        assertThrows(LibraryFormatException::class.java) {
            parseRenewalQuote(obj("""{"min":0,"max":60,"timeInterval":15}"""), 1L)
        }
        assertThrows(LibraryFormatException::class.java) {
            parseRenewalQuote(obj("""{"min":30,"max":20,"timeInterval":15}"""), 1L)
        }
        assertThrows(LibraryFormatException::class.java) {
            parseRenewalQuote(obj("""{"min":15,"max":60,"timeInterval":0}"""), 1L)
        }
        assertThrows(LibraryFormatException::class.java) { parseRenewalQuote(null, 1L) }
    }
}
