package cn.dkarbon.enroute.library

/**
 * A deliberately schematic placement for the complete set of returned zones. It is NOT a surveyed
 * floor plan: every area is laid out on a lowercase-n corridor until real coordinates are supplied.
 * Coordinates are fractions of the drawing box, from top-left.
 */
data class FloorPlanSpot(
    val area: SeatArea,
    val buildingId: Long,
    val buildingName: String,
    val x: Float,
    val y: Float,
    val onArch: Boolean,
)

object LibraryFloorPlanLayout {
    private const val LEFT_X = 0.18f
    private const val RIGHT_X = 0.82f
    private const val ARCH_START_Y = 0.34f
    private const val STEM_TOP = 0.40f
    private const val STEM_BOTTOM = 0.92f

    /**
     * Preserves the portal's building/area order, returns every area exactly once, and never
     * invents an area or seat. Empty names still get their real id in the model.
     */
    fun arrange(buildings: List<SeatBuilding>): List<FloorPlanSpot> {
        val items = buildings.flatMap { building -> building.areas.map { building to it } }
        val total = items.size
        if (total == 0) return emptyList()
        val archCount = if (total >= 3) (total / 5).coerceAtLeast(1) else 0
        val stemCount = total - archCount
        val leftCount = (stemCount + 1) / 2
        val rightCount = stemCount - leftCount
        val positions = ArrayList<Pair<Float, Float>>(total)
        for (i in 0 until leftCount) {
            val t = if (leftCount == 1) 0f else i.toFloat() / (leftCount - 1)
            positions += LEFT_X to (STEM_BOTTOM - (STEM_BOTTOM - STEM_TOP) * t)
        }
        for (i in 0 until archCount) {
            val t = if (archCount == 1) 0.5f else i.toFloat() / (archCount - 1)
            val u = 0.08f + 0.84f * t
            val (x, y) = archPoint(u)
            positions += x to y
        }
        for (i in 0 until rightCount) {
            val t = if (rightCount == 1) 0f else i.toFloat() / (rightCount - 1)
            positions += RIGHT_X to (STEM_TOP + (STEM_BOTTOM - STEM_TOP) * t)
        }
        check(positions.size == total)
        return items.mapIndexed { index, (building, area) ->
            val (x, y) = positions[index]
            val onArch = index in leftCount until leftCount + archCount
            FloorPlanSpot(area, building.id, building.name, x.coerceIn(0f, 1f), y.coerceIn(0f, 1f), onArch)
        }
    }

    /** Enough vertical breathing room for all stem areas, without hidden nodes. */
    fun preferredHeightDp(spots: List<FloorPlanSpot>): Int {
        val perStem = ((spots.size - spots.count { it.onArch } + 1) / 2).coerceAtLeast(1)
        return (perStem * 62 + 40).coerceIn(280, 720)
    }

    /** Polyline approximation of the same lowercase-n curve used for placement, for the backdrop. */
    fun corridorPolyline(samples: Int = 96): List<Pair<Float, Float>> {
        val points = ArrayList<Pair<Float, Float>>(samples + 32)
        points += LEFT_X to STEM_BOTTOM
        points += LEFT_X to ARCH_START_Y
        val archSamples = samples.coerceAtLeast(16)
        for (i in 0..archSamples) {
            val u = i.toFloat() / archSamples
            val next = archPoint(u)
            if (next != points.last()) points += next
        }
        val rightBottom = RIGHT_X to STEM_BOTTOM
        if (points.last() != rightBottom) points += rightBottom
        return points
    }

    private fun archPoint(u: Float): Pair<Float, Float> {
        val t = u.coerceIn(0f, 1f)
        return if (t <= 0.5f) {
            cubic(
                t * 2f,
                LEFT_X, ARCH_START_Y,
                LEFT_X, 0.12f,
                0.30f, 0.10f,
                0.50f, 0.10f,
            )
        } else {
            cubic(
                (t - 0.5f) * 2f,
                0.50f, 0.10f,
                0.70f, 0.10f,
                RIGHT_X, 0.12f,
                RIGHT_X, ARCH_START_Y,
            )
        }
    }

    private fun cubic(t: Float, x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float): Pair<Float, Float> {
        val v = 1f - t
        val x = v * v * v * x0 + 3f * v * v * t * x1 + 3f * v * t * t * x2 + t * t * t * x3
        val y = v * v * v * y0 + 3f * v * v * t * y1 + 3f * v * t * t * y2 + t * t * t * y3
        return x to y
    }
}

/** A short in-map label; the full original area name stays available to accessibility and selection. */
fun floorPlanShortLabel(area: SeatArea, buildingName: String): String {
    val original = area.name.trim().ifBlank { buildingName.trim().ifBlank { "#${area.id}" } }
    val stem = original.removeSuffix("区").trim()
    if (stem.length <= 4) return stem.ifEmpty { "#${area.id}" }
    val floor = buildingName.trim().lastOrNull { it in "一二三四五六七八九123456789" }
    return floor?.let { "$it${stem.last()}" } ?: stem.take(4)
}
