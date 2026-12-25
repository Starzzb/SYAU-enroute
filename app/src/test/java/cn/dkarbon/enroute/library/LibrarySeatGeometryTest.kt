package cn.dkarbon.enroute.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LibrarySeatGeometryTest {
    private fun jsonObj(text: String): JsonObject = LibraryJson.parse(text) as JsonObject

    private fun seat(
        id: Long,
        xPercent: Double,
        yPercent: Double,
        rawStatus: String = "",
        className: String? = null,
        onlyView: Boolean = false,
    ): LibrarySeat = LibrarySeat(
        id = id,
        label = "S$id",
        devSn = "$id",
        devName = "S$id",
        rawStatus = rawStatus,
        className = className,
        onlyView = onlyView,
        coordinate = SeatCoordinate(xPercent, yPercent),
    )

    @Test
    fun coordinateParserReadsPercentAndOptionalDirectionWithoutRepairingBadValues() {
        val centered = parseSeatCoordinate(" 12.5 , 50 , 16 ")!!
        assertEquals(12.5, centered.xPercent, 0.000001)
        assertEquals(50.0, centered.yPercent, 0.000001)
        assertEquals(SeatLabelDirection.CENTER, centered.labelDirection)
        assertEquals("16", centered.rawDirection)
        assertTrue(centered.isValid)

        val topLeft = parseSeatCoordinate("0,0")!!
        assertEquals(0.0, topLeft.xPercent, 0.0)
        assertEquals(0.0, topLeft.yPercent, 0.0)
        assertNull(topLeft.labelDirection)
        assertNull(topLeft.rawDirection)

        val unknownDirection = parseSeatCoordinate("0,100,99")!!
        assertNull(unknownDirection.labelDirection)
        assertEquals("99", unknownDirection.rawDirection)
        assertTrue(unknownDirection.isValid)

        val invalid = listOf(
            null, "", "   ", "50", "50,", ",50", "NaN,5", "Infinity,2",
            "-1,50", "50,101", "50,-0.1", "50,50,16,extra",
        )
        for (raw in invalid) {
            assertNull("raw=$raw", parseSeatCoordinate(raw))
        }
    }

    @Test
    fun seatParserKeepsCoordinateDirectionStylesBitFieldsAndRawValues() {
        val parsed = parseSeat(
            jsonObj(
                """
                {
                  "devId":42,"devName":"A-01","devSn":"SN42",
                  "coordinate":"50.0,25.5,16",
                  "className":"green","pointProperty":1,"devProp":64,
                  "pointSize":{"1":18,"2":22,"4":20},
                  "textSize":{"1":12,"4":14}
                }
                """.trimIndent(),
            ),
        )!!
        assertNotNull(parsed.coordinate)
        assertEquals(50.0, parsed.coordinate!!.xPercent, 0.0)
        assertEquals(25.5, parsed.coordinate!!.yPercent, 0.0)
        assertEquals(SeatLabelDirection.CENTER, parsed.coordinate!!.labelDirection)
        assertEquals("50.0,25.5,16", parsed.coordinateRaw)
        assertEquals(SeatMapTone.OPEN_HINT, parsed.mapTone)
        assertTrue(parsed.mapCandidateEligible)
        assertEquals(1, parsed.pointProperty)
        assertEquals(64, parsed.devProp)
        assertEquals(18.0, parsed.pointSize!!, 0.0)
        assertEquals(12.0, parsed.textSize!!, 0.0)
        assertEquals(mapOf("1" to "18", "2" to "22", "4" to "20"), parsed.rawPointSize)
        assertEquals(mapOf("1" to "12", "4" to "14"), parsed.rawTextSize)
        assertEquals("50.0,25.5,16", parsed.raw["coordinate"])
        assertEquals("green", parsed.raw["className"])
        assertFalse(parsed.coordinateIsInvalid)
    }

    @Test
    fun badOrNonStringCoordinatesStayRawAndNeverBecomeZero() {
        val bad = parseSeat(
            jsonObj(
                """
                {
                  "devId":43,"devName":"坏坐标","coordinate":" 120 , -4 ",
                  "className":"gray","pointSize":{"1":0,"2":10,"4":20},"textSize":{}
                }
                """.trimIndent(),
            ),
        )!!
        assertNull(bad.coordinate)
        assertEquals(" 120 , -4 ", bad.coordinateRaw)
        assertTrue(bad.hasCoordinateField)
        assertTrue(bad.coordinateIsInvalid)
        assertEquals(" 120 , -4 ", bad.raw["coordinate"])
        assertEquals(0.0, bad.pointSize!!, 0.0)
        assertNull(bad.textSize)
        assertEquals(mapOf("1" to "0", "2" to "10", "4" to "20"), bad.rawPointSize)
        assertTrue(bad.rawTextSize.isEmpty())
        assertEquals(SeatMapTone.UNAVAILABLE, bad.mapTone)
        assertFalse(bad.mapCandidateEligible)

        val numericCoordinate = parseSeat(jsonObj("""{"devId":44,"coordinate":50}"""))!!
        assertNull(numericCoordinate.coordinate)
        assertEquals("50", numericCoordinate.coordinateRaw)
        assertTrue(numericCoordinate.coordinateIsInvalid)

        val missingCoordinate = parseSeat(jsonObj("""{"devId":45}"""))!!
        assertNull(missingCoordinate.coordinate)
        assertNull(missingCoordinate.coordinateRaw)
        assertFalse(missingCoordinate.hasCoordinateField)
        assertFalse(missingCoordinate.coordinateIsInvalid)
        assertNull(missingCoordinate.seatBoundsIn(fitSeatMapFrame(300f, 300f, 1f), 20f))
    }

    @Test
    fun styleMapsUsePcKeyOneAndLeaveMissingKeysNull() {
        val parsed = parseSeat(
            jsonObj(
                """
                {
                  "devId":46,"coordinate":"1,2",
                  "pointSize":{"2":22,"4":24},"textSize":{"4":11,"1":"13.5px"}
                }
                """.trimIndent(),
            ),
        )!!
        assertNull(parsed.pointSize)
        assertEquals(mapOf("2" to "22", "4" to "24"), parsed.rawPointSize)
        assertNull(parsed.textSize)
        assertEquals(mapOf("4" to "11", "1" to "13.5px"), parsed.rawTextSize)

        val absent = parseSeat(jsonObj("""{"devId":47,"coordinate":"1,2"}"""))!!
        assertNull(absent.pointSize)
        assertNull(absent.textSize)
        assertTrue(absent.rawPointSize.isEmpty())
        assertTrue(absent.rawTextSize.isEmpty())
    }

    @Test
    fun classNamesMapToHonestTonesAndSelectionGate() {
        fun parsed(json: String): LibrarySeat = parseSeat(jsonObj(json))!!

        val green = parsed("""{"devId":1,"className":"green"}""")
        assertEquals(SeatMapTone.OPEN_HINT, green.mapTone)
        assertTrue(green.mapCandidateEligible)

        val closedButGreen = parsed("""{"devId":2,"className":"green","openState":"closed"}""")
        assertEquals(SeatMapTone.UNAVAILABLE, closedButGreen.mapTone)
        assertFalse(closedButGreen.mapCandidateEligible)

        val partial = parsed("""{"devId":3,"className":"yellowGreen"}""")
        assertEquals(SeatMapTone.PARTIAL_HINT, partial.mapTone)
        assertTrue(partial.mapCandidateEligible)

        val occupied = parsed("""{"devId":4,"className":"yellow"}""")
        assertEquals(SeatMapTone.OCCUPIED_HINT, occupied.mapTone)
        assertFalse(occupied.mapCandidateEligible)

        val gray = parsed("""{"devId":5,"className":"gray"}""")
        assertEquals(SeatMapTone.UNAVAILABLE, gray.mapTone)
        assertFalse(gray.mapCandidateEligible)

        val onSiteClass = parsed("""{"devId":6,"className":"noopenlook"}""")
        assertEquals(SeatMapTone.ON_SITE_ONLY, onSiteClass.mapTone)
        assertFalse(onSiteClass.mapCandidateEligible)

        val onSiteFlag = parsed("""{"devId":7,"className":"green","onlyView":true}""")
        assertEquals(SeatMapTone.ON_SITE_ONLY, onSiteFlag.mapTone)
        assertFalse(onSiteFlag.mapCandidateEligible)

        val unknown = parsed("""{"devId":8}""")
        assertEquals(SeatMapTone.UNKNOWN, unknown.mapTone)
        assertTrue(unknown.mapCandidateEligible)

        val unknownClosed = parsed("""{"devId":9,"status":"closed"}""")
        assertEquals(SeatMapTone.UNAVAILABLE, unknownClosed.mapTone)
        assertFalse(unknownClosed.mapCandidateEligible)

        val unknownClass = parsed("""{"devId":10,"className":"mystery"}""")
        assertEquals(SeatMapTone.UNKNOWN, unknownClass.mapTone)
    }

    @Test
    fun areaBoardUsesFirstSeatForStyleAndLabelSwitchWithoutDroppingUnplacedSeats() {
        val data = LibraryJson.parse(
            """
            [
              {"devId":51,"devName":"A-01","coordinate":"25,40","pointProperty":1,
               "pointSize":{"1":20,"4":16},"textSize":{"1":13.5,"4":10}},
              {"devId":52,"devName":"A-02","coordinate":"broken","pointProperty":1,
               "pointSize":{"1":99,"4":99},"textSize":{"1":99,"4":99}}
            ]
            """.trimIndent(),
        )
        val board = parseAreaBoard(data, areaId = 9L, date = LocalDate.of(2026, 12, 22), count = 2)
        assertEquals(2, board.seats.size)
        assertEquals(2, board.count)
        assertEquals(1, board.pointProperty)
        assertEquals(20.0, board.pointSize!!, 0.0)
        assertEquals(13.5, board.textSize!!, 0.0)
        assertTrue(board.showSeatNames)
        assertNotNull(board.seats[0].coordinate)
        assertNull(board.seats[1].coordinate)
        assertEquals("broken", board.seats[1].coordinateRaw)
        assertEquals(99.0, board.seats[1].pointSize!!, 0.0)

        val labelsOff = parseAreaBoard(
            LibraryJson.parse("""[{"devId":53,"coordinate":"1,1","pointProperty":4}]"""),
            areaId = 9L,
            date = LocalDate.of(2026, 12, 22),
        )
        assertFalse(labelsOff.showSeatNames)
        assertNull(labelsOff.pointSize)
    }

    @Test
    fun fittedFrameAndPercentCoordinatesUseTopLeftSemantics() {
        val letterboxed = fitSeatMapFrame(1000f, 1000f, 2f)
        assertTrue(letterboxed.isValid)
        assertEquals(0f, letterboxed.left, 0.001f)
        assertEquals(250f, letterboxed.top, 0.001f)
        assertEquals(1000f, letterboxed.width, 0.001f)
        assertEquals(500f, letterboxed.height, 0.001f)

        val tallContainer = fitSeatMapFrame(400f, 600f, 0.5f)
        // 0.5:1 in a 400×600 box is height-limited: 600 high, 300 wide, horizontally centred.
        assertEquals(300f, tallContainer.width, 0.001f)
        assertEquals(600f, tallContainer.height, 0.001f)
        assertEquals(50f, tallContainer.left, 0.001f)
        assertEquals(0f, tallContainer.top, 0.001f)

        val wideContainer = fitSeatMapFrame(1200f, 800f, 1.5f)
        assertEquals(1200f, wideContainer.width, 0.001f)
        assertEquals(800f, wideContainer.height, 0.001f)

        val invalidContainer = fitSeatMapFrame(0f, 900f, 1.5f)
        assertFalse(invalidContainer.isValid)
        assertTrue(fitSeatMapFrame(100f, 100f, Float.NaN).isValid)
        assertEquals(4f / 3f, fitSeatMapFrame(400f, 300f, -2f).width / fitSeatMapFrame(400f, 300f, -2f).height, 0.001f)

        val coord = SeatCoordinate(25.0, 50.0)
        val topLeft = coord.topLeftIn(tallContainer)!!
        assertEquals(125f, topLeft.x, 0.001f)
        assertEquals(300f, topLeft.y, 0.001f)
        val center = coord.centerIn(tallContainer, 20f)!!
        assertEquals(135f, center.x, 0.001f)
        assertEquals(310f, center.y, 0.001f)
        val bounds = coord.boundsIn(tallContainer, 20f)!!
        assertEquals(125f, bounds.left, 0.001f)
        assertEquals(300f, bounds.top, 0.001f)
        assertEquals(145f, bounds.right, 0.001f)
        assertEquals(320f, bounds.bottom, 0.001f)
        assertTrue(bounds.contains(135f, 310f))
        assertFalse(bounds.contains(146f, 310f))

        assertNull(SeatCoordinate(101.0, 50.0).topLeftIn(tallContainer))
        assertNull(SeatCoordinate(Double.NaN, 50.0).topLeftIn(tallContainer))
        assertNull(SeatCoordinate(50.0, 50.0).topLeftIn(invalidContainer))
        assertNull(SeatCoordinate(50.0, 50.0).boundsIn(tallContainer, 0f))
        assertNull(SeatCoordinate(50.0, 50.0).boundsIn(tallContainer, Float.POSITIVE_INFINITY))
    }

    @Test
    fun diameterScalesFromReferenceWidthAndFallsBackHonestly() {
        val full = scaledSeatDiameter(24.0, 1082f)!!
        assertEquals(24f, full, 0.001f)
        val half = scaledSeatDiameter(24.0, 541f)!!
        assertEquals(12f, half, 0.001f)
        val fallback = scaledSeatDiameter(null, 541f, fallbackPointSize = 12f)!!
        assertEquals(6f, fallback, 0.001f)
        val zeroUsesFallback = scaledSeatDiameter(0.0, 1082f, fallbackPointSize = 12f)!!
        assertEquals(12f, zeroUsesFallback, 0.001f)
        assertNull(scaledSeatDiameter(24.0, 0f))
        assertNull(scaledSeatDiameter(Double.NaN, 541f, fallbackPointSize = Float.NaN))
    }

    @Test
    fun hitAndNearestUseCentresAndSkipInvalidCoordinates() {
        val first = seat(1, 10.0, 10.0)
        val second = seat(2, 50.0, 50.0)
        val bad = LibrarySeat(
            id = 3, label = "bad", devSn = "3", devName = "bad", rawStatus = "",
            coordinate = SeatCoordinate(150.0, 5.0),
        )
        val seats = listOf(first, second, bad)
        val frame = fitSeatMapFrame(1000f, 1000f, 1f)
        val constant = { _: LibrarySeat -> 20f }

        // First seat top-left is (100,100), centre (110,110); second centre is (510,510).
        assertEquals(1L, hitSeat(seats, frame, SeatMapPoint(115f, 110f), constant)?.id)
        assertEquals(2L, hitSeat(seats, frame, SeatMapPoint(510f, 510f), constant)?.id)
        assertNull(hitSeat(seats, frame, SeatMapPoint(300f, 300f), constant))
        assertNull(hitSeat(seats, frame, SeatMapPoint(128f, 110f), constant))
        assertEquals(
            1L,
            hitSeat(seats, frame, SeatMapPoint(128f, 110f), constant, extraHitRadiusPx = 15f)?.id,
        )
        assertNull(
            hitSeat(
                seats, frame, SeatMapPoint(115f, 110f), constant,
                predicate = { it.id != 1L },
            ),
        )
        assertNull(hitSeat(seats, frame, SeatMapPoint(Float.NaN, 0f), constant))
        assertNull(hitSeat(seats, frame, SeatMapPoint(0f, 0f), constant, extraHitRadiusPx = -1f))

        assertEquals(1L, nearestSeat(seats, frame, SeatMapPoint(150f, 110f), constant, 100f)?.id)
        assertEquals(2L, nearestSeat(seats, frame, SeatMapPoint(400f, 400f), constant)?.id)
        assertNull(nearestSeat(seats, frame, SeatMapPoint(300f, 300f), constant, 30f))
        assertEquals(
            1L,
            nearestSeat(
                seats, frame, SeatMapPoint(300f, 300f), constant,
                predicate = { it.id == 1L },
            )?.id,
        )
        assertNull(nearestSeat(emptyList(), frame, SeatMapPoint(0f, 0f), constant))
    }

    @Test
    fun visibleSeatsRequireOverlapAndExcludeMissingGeometry() {
        val first = seat(1, 10.0, 10.0)
        val second = seat(2, 50.0, 50.0)
        val invalid = LibrarySeat(
            id = 3, label = "bad", devSn = "3", devName = "bad", rawStatus = "",
            coordinate = SeatCoordinate(-1.0, 10.0),
        )
        val missing = LibrarySeat(id = 4, label = "none", devSn = "4", devName = "none", rawStatus = "")
        val seats = listOf(first, second, invalid, missing)
        val frame = fitSeatMapFrame(1000f, 1000f, 1f)
        val constant = { _: LibrarySeat -> 20f }
        val area = SeatMapRect(90f, 90f, 160f, 160f)

        assertEquals(listOf(1L), visibleSeats(seats, frame, constant, area).map { it.id })
        assertEquals(listOf(1L, 2L), visibleSeats(seats, frame, constant).map { it.id })
        assertTrue(visibleSeats(seats, frame, constant, SeatMapRect(200f, 200f, 250f, 250f)).isEmpty())
        assertTrue(visibleSeats(seats, frame, constant, SeatMapRect(0f, 0f, 0f, 0f)).isEmpty())
        assertTrue(visibleSeats(seats, fitSeatMapFrame(0f, 0f, 1f), constant).isEmpty())
    }

    @Test
    fun neutralSeatsWithoutPortalColourStaySelectableButClosedSeatsDoNot() {
        val neutral = seat(1, 20.0, 30.0)
        assertEquals(SeatMapTone.UNKNOWN, neutral.mapTone)
        assertTrue(neutral.candidateSelectable)

        val onSite = seat(2, 20.0, 30.0, className = "noopenlook")
        assertEquals(SeatMapTone.ON_SITE_ONLY, onSite.mapTone)
        assertFalse(onSite.candidateSelectable)

        val unavailable = seat(3, 20.0, 30.0, rawStatus = "0")
        assertEquals(SeatAvailability.UNAVAILABLE, unavailable.availability)
        assertFalse(unavailable.candidateSelectable)

        val viewOnly = seat(4, 20.0, 30.0, onlyView = true)
        assertFalse(viewOnly.candidateSelectable)
    }
}
