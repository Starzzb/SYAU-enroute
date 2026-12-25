package cn.dkarbon.enroute.library

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Locks the portal-aligned contract evidenced on 2026-12-23 from `bea8137a.js`, `36c2729b.js`,
 * `d5f0defc.js`, `config.js` and `lang.json` (data[0]).
 */
class LibrarySeatRulesTest {
    private val zone: ZoneId = ZoneId.systemDefault()
    private val now: LocalDateTime = LocalDateTime.of(2026, 12, 23, 10, 0)
    private val tomorrow: LocalDate = LocalDate.of(2026, 12, 24)

    private fun epoch(date: LocalDate, minute: Int): Long =
        date.atStartOfDay(zone).plusMinutes(minute.toLong()).toInstant().toEpochMilli()

    private fun booking(date: LocalDate, s: Int, e: Int, status: Int = 4): OwnBookingRef =
        OwnBookingRef(resvStatus = status, startMillis = epoch(date, s), endMillis = epoch(date, e))

    // Portal naming: earliestResvTime is the max advance window (0 = today only), latestResvTime is min advance notice.
    private fun baseRule(limit: Int = 0, step: Int? = 60, freezing: Int = 0, earliest: Int = 3 * 1440) = SeatRule(
        ruleId = 88L,
        limit = limit,
        earliestMinutes = earliest,
        latestMinutes = 60,
        minResvMinutes = 60,
        maxResvMinutes = 240,
        timeIntervalMinutes = step,
        freezingMinutes = freezing,
    )

    private fun seatJson(extra: String = "", ruleExtra: String = "") = """
        {"devId":101,"devSn":"001","devName":"A01","pointProperty":1,"onlyView":false,
         "resvRule":{"ruleId":88,"limit":0,"earliestResvTime":4320,"latestResvTime":60,
                     "minResvTime":60,"maxResvTime":240,"timeInterval":30,"freezingTime":15 $ruleExtra},
         "openStart":"08:00","openEnd":"22:00",
         "openTimes":[{"openStartTime":"08:00","openEndTime":"12:00"},{"openStartTime":"14:00","openEndTime":"22:00"}],
         "resvInfo":[] $extra}
    """.trimIndent()

    @Test
    fun seatRuleAndOpenRangesAndOwnBookingsParsePortalAliasesAndEpochMillis() {
        val obj = LibraryJson.parse(seatJson()).let { it as JsonObject }
        val seat = parseSeat(obj)!!
        assertEquals(88L, seat.ruleId)
        assertEquals(30, seat.rule?.timeIntervalMinutes)
        assertEquals(15, seat.rule?.freezingMinutes)
        assertEquals("08:00", seat.openStart)
        assertEquals("22:00", seat.openEnd)
        assertEquals(listOf(LibraryOpenRange("08:00", "12:00"), LibraryOpenRange("14:00", "22:00")), seat.openTimes)
        assertEquals(480, seat.openTimes.first().startMinute)
        assertEquals(1320, seat.openTimes.last().endMinute)

        val withBooking = parseSeat(
            LibraryJson.parse(
                seatJson(
                    extra = ""","extraIgnore":1""".trim(),
                ).replace(
                    "\"resvInfo\":[]",
                    "\"resvInfo\":[{\"startTime\":1700000000000,\"endTime\":1700003600000,\"resvStatus\":2048}]",
                ),
            ) as JsonObject,
        )!!
        assertEquals(1700000000000L, withBooking.resvInfo.first().startMillis)
        assertEquals(1700003600000L, withBooking.resvInfo.first().endMillis)
        assertEquals(2048, withBooking.resvInfo.first().resvStatus)

        val board = parseAreaBoard(LibraryJson.parse("[${seatJson()}]"), 100489476L, tomorrow, 1)
        assertEquals(1, board.seats.size)
        assertEquals(2, board.seats.first().openTimes.size)
        assertNotNull(board.seats.first().rule)
    }

    @Test
    fun reservableDateRangeHonoursWholeDayAndMinuteOffsets() {
        val wholeDay = SeatRule(earliestMinutes = 2 * 1440, latestMinutes = 1440)
        assertEquals(
            LocalDate.of(2026, 12, 24) to LocalDate.of(2026, 12, 25),
            LibrarySeatRules.reservableDateRange(wholeDay, true, now),
        )
        val minuteOffset = SeatRule(earliestMinutes = 2880 + 120, latestMinutes = 120)
        assertEquals(
            LocalDate.of(2026, 12, 23) to LocalDate.of(2026, 12, 25),
            LibrarySeatRules.reservableDateRange(minuteOffset, true, now),
        )
        assertNull(LibrarySeatRules.reservableDateRange(SeatRule(earliestMinutes = 0), true, now))
    }

    @Test
    fun slotPlanOffersSteppedStartsWithinWindowAndSkipsOccupiedIntervalsAndFreezing() {
        // now = 10:00 today; latestResvTime = 60 -> starts must be >= 11:00; timeInterval = 30.
        val plan = LibrarySeatRules.slotPlan(
            rule = baseRule(step = 30),
            openTimes = listOf(LibraryOpenRange("08:00", "22:00")),
            openStart = "08:00", openEnd = "22:00",
            resvInfo = emptyList(), date = now.toLocalDate(), preferredBegin = null, preferredEnd = null, now = now,
        )
        assertEquals(11 * 60, plan.beginMinute)
        assertTrue(plan.startOptions.first() == 11 * 60)
        assertTrue(13 * 60 + 15 !in plan.startOptions)
        assertEquals(listOf(12 * 60, 12 * 60 + 30, 13 * 60, 13 * 60 + 30, 14 * 60, 14 * 60 + 30, 15 * 60).filter { it in 720..900 && (it - 480) % 30 == 0 }, plan.endOptions.filter { it <= 900 })
        assertNull(plan.reason)

        // Booking 13:30-14:30 with 30 min freezing occupies [13:00, 15:00).
        val planWithBooking = LibrarySeatRules.slotPlan(
            rule = baseRule(step = 30, freezing = 30),
            openTimes = listOf(LibraryOpenRange("08:00", "22:00")),
            openStart = "08:00", openEnd = "22:00",
            resvInfo = listOf(booking(now.toLocalDate(), 13 * 60 + 30, 14 * 60 + 30)),
            date = now.toLocalDate(), preferredBegin = 11 * 60, preferredEnd = 14 * 60, now = now,
        )
        assertFalse(13 * 60 + 30 in planWithBooking.startOptions)
        assertFalse(14 * 60 in planWithBooking.startOptions)
        assertEquals(11 * 60, planWithBooking.beginMinute)
        assertTrue(planWithBooking.endOptions.all { it <= 13 * 60 })

        // Completed reservation (status 128) is ignored by mergeReserveInfo.
        val planCompleted = LibrarySeatRules.slotPlan(
            rule = baseRule(step = 30),
            openTimes = listOf(LibraryOpenRange("08:00", "22:00")),
            openStart = "08:00", openEnd = "22:00",
            resvInfo = listOf(booking(now.toLocalDate(), 13 * 60 + 30, 14 * 60 + 30, status = 128)),
            date = now.toLocalDate(), preferredBegin = 11 * 60, preferredEnd = null, now = now,
        )
        assertTrue(13 * 60 + 30 in planCompleted.startOptions)
    }

    @Test
    fun fixedSegmentRuleOnlyOffersWholeSegments() {
        val fixedOpen = listOf(
            LibraryOpenRange("08:00", "12:00", openLimit = 2),
            LibraryOpenRange("14:00", "18:00", openLimit = 2),
        )
        assertTrue(LibrarySeatRules.isNotFreelySelectTime(fixedOpen))
        val plan = LibrarySeatRules.slotPlan(
            rule = baseRule(step = 30),
            openTimes = fixedOpen, openStart = "08:00", openEnd = "18:00",
            resvInfo = emptyList(), date = tomorrow, preferredBegin = null, preferredEnd = null, now = now,
        )
        assertEquals(listOf(8 * 60, 14 * 60), plan.startOptions)
        assertEquals(listOf(12 * 60), plan.endOptions)
    }

    @Test
    fun fullHandleItemClassMapsFiveStatesLikeThePortal() {
        val openTimes = listOf(LibraryOpenRange("08:00", "12:00"), LibraryOpenRange("14:00", "22:00"))
        fun mk(resv: List<OwnBookingRef> = emptyList(), onlyView: Boolean = false, limit: Int = 0) = LibrarySeat(
            id = 1L, label = "A1", devSn = "1", devName = "A1", rawStatus = "", onlyView = onlyView,
            resvInfo = resv, rule = baseRule(limit = limit), openTimes = openTimes,
            openStart = "08:00", openEnd = "22:00",
        )
        assertEquals(
            SeatMapTone.OPEN_HINT,
            LibrarySeatRules.seatMapTone(mk(), tomorrow, 9 * 60, 11 * 60, now),
        )
        assertEquals(
            SeatMapTone.PARTIAL_HINT,
            LibrarySeatRules.seatMapTone(mk(), tomorrow, 11 * 60, 15 * 60, now),
        )
        // 10:00-11:30 (90 min >= minResv) overlaps booking 10:30-13:30 leaving only a 30 min fragment (< 60 min) -> yellow.
        assertEquals(
            SeatMapTone.OCCUPIED_HINT,
            LibrarySeatRules.seatMapTone(
                mk(listOf(booking(tomorrow, 10 * 60 + 30, 13 * 60 + 30))),
                tomorrow, 10 * 60, 11 * 60 + 30, now,
            ),
        )
        // Selection completely inside one reservation interval is also yellow.
        assertEquals(
            SeatMapTone.OCCUPIED_HINT,
            LibrarySeatRules.seatMapTone(
                mk(listOf(booking(tomorrow, 9 * 60, 12 * 60))),
                tomorrow, 9 * 60 + 30, 11 * 60 + 30, now,
            ),
        )
        // Below minimum duration -> gray (unavailable).
        assertEquals(
            SeatMapTone.UNAVAILABLE,
            LibrarySeatRules.seatMapTone(mk(), tomorrow, 9 * 60, 9 * 60 + 30, now),
        )
        assertEquals(
            SeatMapTone.ON_SITE_ONLY,
            LibrarySeatRules.seatMapTone(mk(onlyView = true), tomorrow, 9 * 60, 11 * 60, now),
        )

        // limit & 128 branch (`handleItemCurrentClass`): non-empty resvInfo is yellow / 2048 yellowGreen.
        val judged = mk(listOf(booking(tomorrow, 9 * 60, 10 * 60, status = 64)), limit = 128)
        assertEquals(SeatMapTone.OCCUPIED_HINT, LibrarySeatRules.seatMapTone(judged, tomorrow, 14 * 60, 16 * 60, now))
        val judgedLeave = judged.copy(resvInfo = listOf(booking(tomorrow, 9 * 60, 10 * 60, status = 2048)))
        assertEquals(SeatMapTone.PARTIAL_HINT, LibrarySeatRules.seatMapTone(judgedLeave, tomorrow, 14 * 60, 16 * 60, now))
    }

    @Test
    fun evaluatedToneMakesOnlyGreenAndYellowGreenSelectable() {
        val raw = parseSeat(LibraryJson.parse(seatJson()) as JsonObject)!!
        val evaluatedGreen = raw.copy(mapToneOverride = LibrarySeatRules.seatMapTone(raw, tomorrow, 9 * 60, 11 * 60, now))
        assertTrue(evaluatedGreen.candidateSelectable)
        val evaluatedClosed = raw.copy(mapToneOverride = SeatMapTone.UNAVAILABLE)
        assertEquals(SeatMapTone.UNAVAILABLE, evaluatedClosed.mapTone)
        assertFalse(evaluatedClosed.candidateSelectable)
    }

    @Test
    fun reservationCapabilitiesFollowPortalMatrixAndSiteSwitches() {
        val row = LibraryReservation(
            uuid = "u-1", resvId = 55L, resvStatus = 68, title = "自习", roomName = "二楼A区", devName = "A01",
            trueName = null, startTime = null, endTime = null, gmtCreate = null,
            resvBeginTime = null, resvEndTime = null, latestCheckInTime = "2026-12-23 11:00:00", checkInTime = null,
            raw = mapOf("appAccNo" to "12345", "endEarly" to "true"),
            logonName = "2024000000", classKind = 8, deviceClassKind = 8,
        )
        assertTrue(row.isActive)
        assertFalse(row.shouldShowLatestCheckInTime) // 68 already contains 64 (checked in)
        val notCheckedIn = row.copy(resvStatus = 4)
        assertTrue(notCheckedIn.shouldShowLatestCheckInTime)
        val sitePolicy = LibraryRuntimePolicy() // showNextSeat = false on SYAU config.js
        val caps = LibrarySeatRules.reservationCapabilities(notCheckedIn, 12345L, "2024000000", sitePolicy, inSignOffList = false)
        assertFalse(caps.canCancel) // bit 4 already set
        assertFalse(caps.canTempLeave) // not checked in (64 missing)
        assertFalse(caps.canRenew) // showNextSeat=false on this site
        assertTrue(caps.canEarlyEnd)
        assertFalse(caps.canSignOff) // only in pending sign-off list

        val signedIn = row.copy(resvStatus = 4 + 64)
        assertTrue(LibrarySeatRules.reservationCapabilities(signedIn, 12345L, "2024000000", sitePolicy).canTempLeave)
        val leavePolicy = sitePolicy.copy(isCloseTempleave = true, isSeatHideTempleave = true)
        assertFalse(LibrarySeatRules.reservationCapabilities(signedIn, 12345L, "2024000000", leavePolicy).canTempLeave)
        val renewPolicy = sitePolicy.copy(showNextSeat = true)
        assertTrue(LibrarySeatRules.reservationCapabilities(signedIn, 12345L, "2024000000", renewPolicy).canRenew)

        val signOffCaps = LibrarySeatRules.reservationCapabilities(signedIn, 12345L, "2024000000", sitePolicy, inSignOffList = true)
        assertTrue(signOffCaps.canSignOff)
        assertFalse(signOffCaps.canTempLeave == false && signOffCaps.canSignOff == false && signedIn.appAccNo == null)

        val pending = row.copy(resvStatus = 2)
        assertTrue(LibrarySeatRules.reservationCapabilities(pending, 12345L, "2024000000", sitePolicy).canCancel)
        assertFalse(LibrarySeatRules.reservationCapabilities(pending, 12345L, "other-login", sitePolicy).canCancel)
        // Portal `isShowCancel` compares logonName only (not accNo).
        assertTrue(LibrarySeatRules.reservationCapabilities(pending, 999L, "2024000000", sitePolicy).canCancel)

        val alreadyLeft = signedIn.copy(resvStatus = 4 + 64 + 2048)
        assertFalse(LibrarySeatRules.reservationCapabilities(alreadyLeft, 12345L, "2024000000", sitePolicy).canTempLeave)
    }

    @Test
    fun runtimePolicyAndReservationUrlsMatchVerifiedPortalContracts() {
        val policy = LibraryRuntimePolicy.fromConfigMap(
            mapOf("zju" to "1", "syskind" to "8", "isCloseTempleave" to "1", "reportKeepTimeMinutes" to "10"),
        )
        assertTrue(policy.isZju)
        assertTrue(policy.seatModuleEnabled)
        assertTrue(policy.isCloseTempleave)
        assertFalse(policy.showNextSeat)
        assertTrue(policy.reportEnabled)
        assertFalse(LibraryRuntimePolicy.fromConfigMap(mapOf("syskind" to "4")).seatModuleEnabled)

        assertEquals(
            "http://58.154.100.28/ic-web/sysConfig",
            LibraryUrls.sysConfigAuth(),
        )
        assertEquals(
            "http://58.154.100.28/ic-web/reserve/endList",
            LibraryUrls.resvEndList(),
        )
        assertEquals(
            "http://58.154.100.28/ic-web/reserve/getSignRec?resvId=7&pageNum=2&pageSize=20&orderKey=createTime&orderModel=desc",
            LibraryUrls.signRecords(7L, 2, 20),
        )
        assertEquals(
            "http://58.154.100.28/ic-web/reserve/resvInfo?needStatus=6&page=1&pageNum=20&orderKey=gmt_create&orderModel=desc",
            LibraryUrls.reservations(1, 20, null, null),
        )
    }

    @Test
    fun reservationParsingReadsNestedDeviceListAndHonestCheckInHint() {
        val page = parseReservations(
            LibraryJson.parse(
                """[{"uuid":"u9","resvId":77,"resvStatus":2,"logonName":"2024000000","classKind":8,
                    "latestCheckInTime":"2026-12-23 11:00:00",
                    "resvDevInfoList":[{"roomName":"二楼B区","devName":"B12","classKind":8}]}]""",
            ),
            count = 1,
        )
        val r = page.items.first()
        assertEquals("2024000000", r.logonName)
        assertEquals(8, r.classKind)
        assertEquals("二楼B区", r.roomName)
        assertEquals("B12", r.devName)
        assertTrue(r.isUpcomingOrActive)
        assertFalse(r.isActive)
        assertFalse(r.shouldShowLatestCheckInTime)
        val started = r.copy(resvStatus = 4)
        assertTrue(started.isActive)
        assertTrue(started.shouldShowLatestCheckInTime)
    }
}
