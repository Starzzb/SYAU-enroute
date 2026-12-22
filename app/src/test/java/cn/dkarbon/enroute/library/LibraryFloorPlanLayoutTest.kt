package cn.dkarbon.enroute.library

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryFloorPlanLayoutTest {
    private fun area(id: Long, name: String, remain: Int? = null) =
        SeatArea(id = id, name = name, remain = remain, total = remain?.plus(5))

    private fun buildings() = listOf(
        SeatBuilding(
            id = 1L, name = "图书馆二楼", areas = listOf(
                area(11, "二楼A区", 124), area(12, "二楼B区", 48), area(13, "二楼C区", 24),
                area(14, "二楼D区", 133), area(15, "二楼E区", 58), area(16, "二楼F区", 34),
            ),
        ),
        SeatBuilding(
            id = 2L, name = "图书馆三楼", areas = listOf(
                area(21, "三楼A区", 135), area(22, "三楼B区", 34), area(23, "三楼C区", 79),
                area(24, "三楼D区", 140), area(25, "三楼E区", 55), area(26, "三楼F区", 121),
            ),
        ),
        SeatBuilding(
            id = 3L, name = "图书馆四楼", areas = listOf(
                area(31, "四楼A区", 139), area(32, "四楼B区", 74), area(33, "四楼C区", 72),
                area(34, "四楼D区", 136), area(35, "四楼E区", 58), area(36, "四楼F区", 136),
                area(37, "四楼G区", 35),
            ),
        ),
        SeatBuilding(
            id = 4L, name = "图书馆五楼", areas = listOf(
                area(41, "五楼A区", 47), area(42, "五楼B区", 89), area(43, "五楼C区", 98),
                area(44, "五楼E区", 56), area(45, "东侧阅览室A", 71), area(46, "东侧阅览室B", 80),
            ),
        ),
    )

    @Test
    fun everyAreaAppearsExactlyOnceInPortalOrder() {
        val input = buildings()
        val spots = LibraryFloorPlanLayout.arrange(input)
        assertEquals(25, spots.size)
        assertEquals(input.flatMap { it.areas }.map { it.id }, spots.map { it.area.id })
        assertEquals(input.map { it.name }, spots.map { it.buildingName }.distinct().sortedBy { b -> input.indexOfFirst { it.name == b } })
        val missingRemain = LibraryFloorPlanLayout.arrange(listOf(SeatBuilding(id = 1, name = "馆", areas = listOf(area(1, "A区"))))).single()
        assertNull(missingRemain.area.remain)
    }

    @Test
    fun quadrilateralNHasFiveSchematicArchAreasAndTwoStems() {
        val spots = LibraryFloorPlanLayout.arrange(buildings())
        assertEquals(5, spots.count { it.onArch })
        val arches = spots.filter { it.onArch }
        assertTrue(arches.zipWithNext().all { (a, b) -> b.x > a.x })
        assertTrue(arches.all { it.y in 0.0..0.4 })
        val left = spots.filter { abs(it.x - 0.18f) < 1e-6f && it.y >= 0.4f }
        val right = spots.filter { abs(it.x - 0.82f) < 1e-6f && it.y >= 0.4f }
        assertEquals(10, left.size)
        assertEquals(10, right.size)
        assertTrue(left.zipWithNext().all { (a, b) -> b.y < a.y })
        assertTrue(right.zipWithNext().all { (a, b) -> b.y > a.y })
        assertEquals(0.92f, left.first().y, 1e-6f)
        assertEquals(0.40f, left.last().y, 1e-6f)
        assertEquals(0.40f, right.first().y, 1e-6f)
        assertEquals(0.92f, right.last().y, 1e-6f)
        assertTrue(spots.all { it.x in 0.0..1.0 && it.y in 0.0..1.0 })
    }

    @Test
    fun smallInputsStillProduceUsablePositions() {
        assertTrue(LibraryFloorPlanLayout.arrange(emptyList()).isEmpty())
        val one = LibraryFloorPlanLayout.arrange(listOf(SeatBuilding(id = 1, name = "馆", areas = listOf(area(1, "A区"))))).single()
        assertEquals(0.18f, one.x, 1e-6f)
        assertEquals(0.92f, one.y, 1e-6f)
        assertFalse(one.onArch)
        val two = LibraryFloorPlanLayout.arrange(listOf(SeatBuilding(id = 1, name = "馆", areas = listOf(area(1, "A区"), area(2, "B区")))))
        assertEquals(listOf(0.92f, 0.40f), two.map { it.y })
        assertEquals(0, two.count { it.onArch })
    }

    @Test
    fun polylineIsAContinuousLowercaseNSchematic() {
        val line = LibraryFloorPlanLayout.corridorPolyline()
        assertEquals(0.92f, line.first().second, 1e-6f)
        assertEquals(0.82f, line.last().first, 1e-6f)
        assertEquals(0.92f, line.last().second, 1e-6f)
        assertTrue(line.all { (x, y) -> x in 0.0..1.0 && y in 0.0..1.0 })
        assertTrue(line.zipWithNext().all { (a, b) -> abs(b.first - a.first) + abs(b.second - a.second) > 1e-4f })
        assertTrue(line.drop(1).any { it.second < 0.34 })
    }

    @Test
    fun preferredHeightStaysBoundedAndGrowsWithCrowding() {
        val spots = LibraryFloorPlanLayout.arrange(buildings())
        assertEquals(10 * 62 + 40, LibraryFloorPlanLayout.preferredHeightDp(spots))
        assertEquals(280, LibraryFloorPlanLayout.preferredHeightDp(emptyList()))
        val crowded = (1..50).map { FloorPlanSpot(area(it.toLong(), "区"), 1, "馆", 0.2f, 0.5f, false) }
        assertEquals(720, LibraryFloorPlanLayout.preferredHeightDp(crowded))
    }

    @Test
    fun shortLabelsUseBuildingAndAreaSuffixesForLongNames() {
        assertEquals("二楼A", floorPlanShortLabel(area(1, "二楼A区"), "图书馆二楼"))
        assertEquals("五楼E", floorPlanShortLabel(area(2, "五楼E区"), "图书馆五楼"))
        assertEquals("五A", floorPlanShortLabel(area(3, "东侧阅览室A"), "图书馆五楼"))
        assertEquals("五B", floorPlanShortLabel(area(4, "东侧阅览室B"), "图书馆五楼"))
        assertEquals("A", floorPlanShortLabel(area(5, "A区"), "馆"))
        assertTrue(floorPlanShortLabel(area(6, "很长很长很长很长的名字A区"), "图书馆四楼").length <= 5)
    }
}
