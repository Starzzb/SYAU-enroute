package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.AccountFingerprint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 账号指纹（2026-12-15，票 03）。
 *
 * 换账号时据此清上一份的课表/历年课表；不存明文学号。
 */
class AccountFingerprintTest {

    @Test
    fun `同一账号稳定 去空白与大小写无关`() {
        val a = AccountFingerprint.of("2024000000")
        assertEquals(a, AccountFingerprint.of(" 2024000000 "))
        assertEquals(16, a.length)
        assertTrue(a.all { it in "0123456789abcdef" })
    }

    @Test
    fun `不同账号指纹不同`() {
        assertNotEquals(AccountFingerprint.of("2024000000"), AccountFingerprint.of("2024000001"))
    }

    @Test
    fun `空账号返回空串`() {
        assertEquals("", AccountFingerprint.of(""))
        assertEquals("", AccountFingerprint.of("   "))
    }

    @Test
    fun `指纹不含原账号`() {
        val user = "2024000000"
        assertTrue(!AccountFingerprint.of(user).contains(user))
    }
}
