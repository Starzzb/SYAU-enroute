package cn.dkarbon.enroute.ui.timetable

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class TtPaperTintTest {

    @Test
    fun `paper tint presets map to prototype colors in light mode`() {
        val base = Color(0xFFFFFFFF)
        assertEquals(base, ttPaperTintColor(0, dark = false, base = base))
        assertEquals(Color(0xFFF4EFE6), ttPaperTintColor(1, dark = false, base = base))
        assertEquals(Color(0xFFE9F0F0), ttPaperTintColor(2, dark = false, base = base))
        assertEquals(Color(0xFFF3EDE2), ttPaperTintColor(3, dark = false, base = base))
        assertEquals(base, ttPaperTintColor(99, dark = false, base = base))
    }

    @Test
    fun `dark theme never overrides paper color`() {
        val darkBase = Color(0xFF141312)
        for (tint in 0..3) {
            assertEquals(darkBase, ttPaperTintColor(tint, dark = true, base = darkBase))
        }
    }
}
