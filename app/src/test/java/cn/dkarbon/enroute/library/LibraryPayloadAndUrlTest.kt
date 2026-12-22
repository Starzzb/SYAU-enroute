package cn.dkarbon.enroute.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime

class LibraryPayloadAndUrlTest {
    private fun parseObject(text: String): JsonObject = LibraryJson.parse(text) as JsonObject

    @Test
    fun tipsUrlUsesVerifiedParamsAndEncodedDateTime() {
        val url = LibraryUrls.tips(
            devId = 100489476L,
            ruleId = 9007199254740993L,
            begin = LocalDateTime.of(2026, 12, 22, 10, 30),
        )
        assertEquals(
            "http://58.154.100.28/ic-web/device/tips" +
                "?devId=100489476&classKind=8&resvRuleId=9007199254740993" +
                "&chooseBeginTime=2026-12-22%2010%3A30%3A00&isConsole=false",
            url,
        )
    }

    @Test
    fun areaUrlUsesRoomIdsAndBasicIsoDate() {
        assertEquals(
            "http://58.154.100.28/ic-web/reserve?roomIds=100489476&resvDates=20261222&sysKind=8",
            LibraryUrls.area(100489476L, LocalDate.of(2026, 12, 22)),
        )
    }

    @Test
    fun reservationUrlMatchesVerifiedParamsAndOmitsNullDates() {
        assertEquals(
            "http://58.154.100.28/ic-web/reserve/resvInfo" +
                "?beginDate=2026-12-01&endDate=2026-12-31&needStatus=6&page=2&pageNum=15&orderKey=gmt_create&orderModel=desc",
            LibraryUrls.reservations(
                page = 2,
                pageSize = 15,
                beginDate = LocalDate.of(2026, 12, 1),
                endDate = LocalDate.of(2026, 12, 31),
            ),
        )
        assertEquals(
            "http://58.154.100.28/ic-web/reserve/resvInfo?needStatus=6&page=1&pageNum=20&orderKey=gmt_create&orderModel=desc",
            LibraryUrls.reservations(1, 20, null, null),
        )
    }

    @Test
    fun creditsCaptchaCancelAndLeaveUrlsUseOnlyConfirmedFields() {
        assertEquals(
            "http://58.154.100.28/ic-web/creditRec/getOwn?page=3&pageNum=50",
            LibraryUrls.credits(3, 50),
        )
        assertEquals(
            "http://58.154.100.28/ic-web/captcha?id=1700000000000",
            LibraryUrls.captcha(1700000000000L),
        )
        assertEquals(
            "http://58.154.100.28/ic-web/reserve/delete",
            LibraryUrls.cancel(),
        )
        assertEquals(
            "http://58.154.100.28/ic-web/seatOperation/tempLeave",
            LibraryUrls.tempLeave(),
        )
        assertEquals("http://58.154.100.28/ic-web/reserve/endAhaed", LibraryUrls.earlyEnd())
        assertEquals("http://58.154.100.28/ic-web/reserve/endReserve", LibraryUrls.endReserve())
        assertEquals("http://58.154.100.28/ic-web/reserve/time/expand", LibraryUrls.expand())
        assertEquals(
            "http://58.154.100.28/ic-web/reserve/time/expand/duration?resvId=9007199254740993",
            LibraryUrls.expandDuration(9007199254740993L),
        )
        assertEquals(
            "http://58.154.100.28/ic-web/sysInfo/help?sysType=16&sysKind=4&status=2&sysValue=0",
            LibraryUrls.help(),
        )
        assertEquals(
            "http://58.154.100.28/ic-web/feedback/own?page=2&pageNum=8&orderKey=gmtCreate&orderModel=desc",
            LibraryUrls.feedbackOwn(2, 8),
        )
        assertEquals("http://58.154.100.28/ic-web/feedback/save", LibraryUrls.feedbackSave())
        assertEquals("http://58.154.100.28/ic-web/feedback/user/read", LibraryUrls.feedbackRead())
        assertEquals("http://58.154.100.28/ic-web/account/info", LibraryUrls.accountInfo())
        assertEquals("http://58.154.100.28/ic-web/account/update", LibraryUrls.accountUpdate())
        assertEquals("http://58.154.100.28/ic-web/creditPunishRec/surPlus", LibraryUrls.creditSurplus())
    }

    @Test
    fun actionPayloadsUseOnlyEvidenceBackedFieldsAndEscapeContent() {
        assertEquals("{\"uuid\":\"a\\\"b\"}", LibraryPayloads.uuidPayload("a\"b"))
        assertEquals(
            "{\"resvId\":9007199254740993,\"duration\":15}",
            LibraryPayloads.expandPayload(9007199254740993L, 15),
        )
        assertEquals("{\"content\":\"换行\\n引号\\\"\"}", LibraryPayloads.feedbackPayload("换行\n引号\""))
        assertEquals("{\"handPhone\":\"13800000000\"}", LibraryPayloads.contactPayload("handPhone", "13800000000"))
        assertEquals("{\"email\":\"a@b.test\"}", LibraryPayloads.contactPayload("email", "a@b.test"))
        assertThrows(IllegalArgumentException::class.java) {
            LibraryPayloads.contactPayload("password", "hidden")
        }
    }

    @Test
    fun submitPayloadHasExactlyElevenEvidenceBackedFieldsAndNormalizesCaptcha() {
        val payload = LibraryPayloads.submitPayload(
            appAccNo = 9007199254740993L,
            resvBeginTime = "2026-12-22 10:00:00",
            resvEndTime = "2026-12-22 12:00:00",
            title = "   ",
            captcha = " a1b2 ",
            devId = 100489476L,
            memo = "备注\"换行\n结束",
        )
        val obj = parseObject(payload)
        assertEquals(
            setOf(
                "sysKind", "appAccNo", "memberKind", "resvMember", "resvBeginTime",
                "resvEndTime", "testName", "captcha", "resvProperty", "resvDev", "memo",
            ),
            obj.fields.keys,
        )
        assertEquals(11, obj.fields.size)
        assertEquals(8, obj.intOrNull("sysKind"))
        assertEquals(9007199254740993L, obj.longOrNull("appAccNo")!!)
        assertEquals(1, obj.intOrNull("memberKind"))
        val members = obj.arrayOrNull("resvMember")!!
        assertEquals(1, members.items.size)
        assertEquals(JsonNumber("9007199254740993"), members.items[0])
        assertEquals("2026-12-22 10:00:00", obj.stringOrNull("resvBeginTime"))
        assertEquals("2026-12-22 12:00:00", obj.stringOrNull("resvEndTime"))
        assertEquals("图书馆座位预约", obj.stringOrNull("testName"))
        assertEquals("A1B2", obj.stringOrNull("captcha"))
        assertEquals(0, obj.intOrNull("resvProperty"))
        val devices = obj.arrayOrNull("resvDev")!!
        assertEquals(listOf<JsonValue>(JsonNumber("100489476")), devices.items)
        assertEquals("备注\"换行\n结束", obj.stringOrNull("memo"))
        assertTrue(payload.contains("\"resvMember\":[9007199254740993]"))
        assertTrue(payload.contains("\"resvDev\":[100489476]"))
    }

    @Test
    fun submitPayloadKeepsCustomNonBlankTitleTrimmed() {
        val obj = parseObject(
            LibraryPayloads.submitPayload(
                appAccNo = 1L,
                resvBeginTime = "2026-12-22 10:00:00",
                resvEndTime = "2026-12-22 11:00:00",
                title = "  图书馆研讨间  ",
                captcha = "z9y8",
                devId = 9L,
                memo = "",
            ),
        )
        assertEquals("图书馆研讨间", obj.stringOrNull("testName"))
        assertEquals("Z9Y8", obj.stringOrNull("captcha"))
        assertEquals("", obj.stringOrNull("memo"))
    }

    @Test
    fun temporaryLeavePayloadContainsOnlyResvId() {
        val payload = LibraryPayloads.tempLeavePayload(9007199254740993L)
        assertEquals("{\"resvId\":9007199254740993}", payload)
        val obj = parseObject(payload)
        assertEquals(setOf("resvId"), obj.fields.keys)
        assertEquals(9007199254740993L, obj.longOrNull("resvId")!!)
    }

    @Test
    fun captchaNormalizationAndValidationAreStrictButCaseInsensitive() {
        assertEquals("AB12", LibraryRules.normalizeCaptcha(" ab12 "))
        assertTrue(LibraryRules.isValidCaptcha("AB12"))
        assertTrue(LibraryRules.isValidCaptcha(LibraryRules.normalizeCaptcha(" z9y8 ")))
        assertTrue(!LibraryRules.isValidCaptcha("ABC"))
        assertTrue(!LibraryRules.isValidCaptcha("ABCDE"))
        assertTrue(!LibraryRules.isValidCaptcha("A-B1"))
        assertTrue(!LibraryRules.isValidCaptcha(""))
    }

    @Test
    fun portalUrlValidationRejectsOtherHostsSchemesPortsPathsAndUserInfo() {
        LibraryPortalClient.validatePortalUrl(URL("http://58.154.100.28:80/ic-web/reserve?x=1"))
        LibraryPortalClient.validatePortalUrl(URL("http://58.154.100.28/ic-web/"))
        assertThrows(LibraryFormatException::class.java) {
            LibraryPortalClient.validatePortalUrl(URL("https://58.154.100.28/ic-web/"))
        }
        assertThrows(LibraryFormatException::class.java) {
            LibraryPortalClient.validatePortalUrl(URL("http://58.154.100.29/ic-web/"))
        }
        assertThrows(LibraryFormatException::class.java) {
            LibraryPortalClient.validatePortalUrl(URL("http://58.154.100.28:8080/ic-web/"))
        }
        assertThrows(LibraryFormatException::class.java) {
            LibraryPortalClient.validatePortalUrl(URL("http://58.154.100.28/other/path"))
        }
        assertThrows(LibraryFormatException::class.java) {
            LibraryPortalClient.validatePortalUrl(URL("http://user@58.154.100.28/ic-web/"))
        }
        assertThrows(LibraryFormatException::class.java) {
            LibraryPortalClient.validatePortalUrl(URL("http://58.154.100.28/ic-web/../secret"))
        }
    }

    @Test
    fun captchaMimeRequiresRealImageMagic() {
        val png = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00,
        )
        assertEquals("image/png", LibraryPortalClient.detectImageMime(png))
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        assertEquals("image/jpeg", LibraryPortalClient.detectImageMime(jpeg))
        assertNull(LibraryPortalClient.detectImageMime("{\"code\":0}".toByteArray()))
        assertNull(LibraryPortalClient.detectImageMime("<html>captcha</html>".toByteArray()))
        assertNull(LibraryPortalClient.detectImageMime(byteArrayOf(0xFF.toByte(), 0xD8.toByte())))
        assertNull(LibraryPortalClient.detectImageMime(ByteArray(0)))
    }
}
