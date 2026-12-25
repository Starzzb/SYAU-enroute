package cn.dkarbon.enroute.data.srun

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SrunSnapshotTest {

    @Test
    fun `from picks real fields and never invents missing values`() {
        val home = SrunHome(
            profile = SrunProfile(username = "2024000000", name = "张三", status = "正常"),
            devices = listOf(
                SrunOnlineDevice(balance = ""),
                SrunOnlineDevice(balance = "12.50"),
            ),
            products = listOf(
                SrunProduct(
                    name = "学生包月",
                    balance = "",
                    settleDate = "2027-01-25",
                    packs = listOf(SrunPack(remain = ""), SrunPack(remain = "38.2G")),
                ),
            ),
            fetchedAt = 1_700_000_000_000L,
        )
        val settlements = listOf(SrunSettlement(totalFlow = ""), SrunSettlement(totalFlow = "42.6G"))
        val snap = SrunSnapshot.from(home, settlements, fallbackFetchedAt = 99L)
        assertEquals("12.50", snap.balance)
        assertEquals("42.6G", snap.usedFlow)
        assertEquals("38.2G", snap.remainFlow)
        assertEquals(2, snap.deviceCount)
        assertEquals("2027-01-25", snap.settleDate)
        assertEquals("学生包月", snap.plan)
        assertEquals("正常", snap.status)
        assertEquals(1_700_000_000_000L, snap.fetchedAt)
    }

    @Test
    fun `missing balance and flow stay blank instead of zero`() {
        val home = SrunHome(profile = SrunProfile(), devices = emptyList(), products = emptyList(), fetchedAt = 0L)
        val snap = SrunSnapshot.from(home, emptyList(), fallbackFetchedAt = 12345L)
        assertEquals("", snap.balance)
        assertEquals("", snap.usedFlow)
        assertEquals("", snap.remainFlow)
        assertEquals(0, snap.deviceCount)
        assertEquals(12345L, snap.fetchedAt)
    }

    @Test
    fun `fields round trip and reject broken input`() {
        val snap = SrunSnapshot("12.5", "1G", "8G", 3, "2027-01-01", "套餐A", "正常", 1_700_000_000_123L)
        assertEquals(snap, SrunSnapshot.fromFields(snap.toFields()))
        assertNull(SrunSnapshot.fromFields(emptyList()))
        assertNull(SrunSnapshot.fromFields(snap.toFields().dropLast(1)))
        val broken = snap.toFields().toMutableList().also { it[7] = "not-a-long" }
        assertNull(SrunSnapshot.fromFields(broken))
        assertNotNull(SrunSnapshot.fromFields(snap.toFields()))
    }
}
