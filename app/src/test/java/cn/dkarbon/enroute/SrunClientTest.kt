package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.srun.SrunClient
import cn.dkarbon.enroute.data.srun.SrunSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey

/**
 * 深澜登录链路里**能离线测**的那几块。
 *
 * 联网的部分（`prepareLogin` / `submitLogin`）不在这里 —— 它们要真服务器。
 * 这里锁的是三件事：RSA 加密对不对、csrf/公钥提取稳不稳、cookie 罐的边界。
 */
class SrunClientTest {

    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResourceAsStream("srun/$name")!!
            .bufferedReader(Charsets.UTF_8).use { it.readText() }

    // 夹具用于「登录页里那两个值能不能抠出来」这一条断言，
    // 其余用例现场生成密钥，不依赖夹具。

    // ── 登录页材料提取 ────────────────────────────────────

    @Test
    fun `从登录页能提取 csrf 与 RSA 公钥`() {
        val html = fixture("login.html")
        val csrf = Regex("""name="_csrf-8800"\s+value="([^"]+)"""")
            .find(html)?.groupValues?.get(1)
        assertTrue("csrf 应该能取到", !csrf.isNullOrBlank())

        val pemRaw = Regex("""id="public"\s+value="([^"]+)"""", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1)
        assertTrue("公钥应该能取到", !pemRaw.isNullOrBlank())

        // 剥掉 PEM 头尾与换行后应该是纯 base64
        val pem = pemRaw!!.replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace(Regex("\\s+"), "")
        assertTrue("应该是 base64 字符集", pem.matches(Regex("""[A-Za-z0-9+/=]+""")))
        assertTrue("1024 位公钥的 base64 约 216 字符", pem.length in 150..400)
    }

    @Test
    fun `登录页被识别为登录页，不会被当成数据页`() {
        val html = fixture("login.html")
        assertTrue(cn.dkarbon.enroute.data.srun.SrunParse.looksLikeLogin(html))
        assertFalse(cn.dkarbon.enroute.data.srun.SrunParse.looksLikeHome(html))
    }

    // ── RSA ─────────────────────────────────────────────

    @Test
    fun `RSA 加密能解回原文`() {
        // 现场生成一对密钥，比用夹具里那个公钥更干净 —— 私钥在手才能验加密正确
        val gen = KeyPairGenerator.getInstance("RSA")
        gen.initialize(1024)
        val pair = gen.generateKeyPair()
        val pub = pair.public as RSAPublicKey
        val pem = java.util.Base64.getEncoder().encodeToString(pub.encoded)

        val client = SrunClient()
        val plain = "MyP@ssw0rd-测试"
        val cipherText = client.rsaEncrypt(pem, plain)
        assertNotEquals("不能是明文", plain, cipherText)

        // 用私钥解回来
        val c = javax.crypto.Cipher.getInstance("RSA/ECB/PKCS1Padding")
        c.init(javax.crypto.Cipher.DECRYPT_MODE, pair.private)
        val decoded = String(c.doFinal(java.util.Base64.getDecoder().decode(cipherText)), Charsets.UTF_8)
        assertEquals(plain, decoded)
    }

    @Test
    fun `同一个明文每次加密结果不同（PKCS1 随机填充）`() {
        val gen = KeyPairGenerator.getInstance("RSA")
        gen.initialize(1024)
        val pub = gen.generateKeyPair().public as RSAPublicKey
        val pem = java.util.Base64.getEncoder().encodeToString(pub.encoded)
        val client = SrunClient()
        assertNotEquals(client.rsaEncrypt(pem, "same"), client.rsaEncrypt(pem, "same"))
    }

    // ── 会话 cookie 罐 ───────────────────────────────────

    @Test
    fun `只保留深澜自己的两个 cookie`() {
        val s = SrunSession()
        s.absorb(
            listOf(
                "PHPSESSID_8800=abc123; path=/; HttpOnly; Secure",
                "_csrf-8800=tok%3A2%3A%7B...; path=/",
                "Language=zh; Max-Age=604800",
                "show_vpn=1; Path=/",
            ),
        )
        assertEquals("PHPSESSID_8800=abc123; _csrf-8800=tok%3A2%3A%7B...", s.cookieHeader())
        assertTrue(s.hasCookie("PHPSESSID_8800"))
        assertFalse("Language 不该被存", s.cookieHeader().contains("Language"))
        assertFalse("show_vpn 不该被存", s.cookieHeader().contains("show_vpn"))
    }

    @Test
    fun `空值的 Set-Cookie 是删除语义`() {
        val s = SrunSession(mapOf("PHPSESSID_8800" to "old"))
        s.absorb(listOf("PHPSESSID_8800=; path=/; Max-Age=0"))
        assertFalse(s.hasCookie("PHPSESSID_8800"))
        assertEquals(0, s.size())
    }

    @Test
    fun `快照能还原成等价会话`() {
        val s = SrunSession()
        s.absorb(listOf("PHPSESSID_8800=xyz; path=/"))
        val restored = SrunSession(s.snapshot())
        assertEquals(s.cookieHeader(), restored.cookieHeader())
    }

    @Test
    fun `没有 cookie 时不发空 Cookie 头`() {
        assertEquals("", SrunSession().cookieHeader())
    }

    @Test
    fun `clear 之后会话为空`() {
        val s = SrunSession()
        s.absorb(listOf("PHPSESSID_8800=xyz; path=/"))
        s.clear()
        assertFalse(s.hasCookie("PHPSESSID_8800"))
        assertEquals("", s.cookieHeader())
    }

    // ── 写操作的双步确认闸 ─────────────────────────────────
    //
    // 这些测试**不发任何请求**：没确认时应该在发请求前就抛异常。
    // 也就是说它们验证的正是「忘了确认不会把用户网络断掉」这条。

    @Test(expected = cn.dkarbon.enroute.data.srun.SrunGuardException::class)
    fun `下线没确认时拒绝执行`() {
        cn.dkarbon.enroute.data.srun.SrunActions.offline(SrunClient(), confirmed = false)
    }

    @Test(expected = cn.dkarbon.enroute.data.srun.SrunGuardException::class)
    fun `禁用产品没确认时拒绝执行`() {
        cn.dkarbon.enroute.data.srun.SrunActions.disableProduct(SrunClient(), "5", confirmed = false)
    }

    @Test(expected = cn.dkarbon.enroute.data.srun.SrunGuardException::class)
    fun `改套餐没确认时拒绝执行`() {
        cn.dkarbon.enroute.data.srun.SrunActions.changeProduct(SrunClient(), "5", confirmed = false)
    }

    @Test(expected = cn.dkarbon.enroute.data.srun.SrunGuardException::class)
    fun `绑定运营商没确认时拒绝执行`() {
        cn.dkarbon.enroute.data.srun.SrunActions.bindCarrier(SrunClient(), "13800000000", confirmed = false)
    }

    @Test(expected = cn.dkarbon.enroute.data.srun.SrunGuardException::class)
    fun `切换无感知认证没确认时拒绝执行`() {
        cn.dkarbon.enroute.data.srun.SrunActions.toggleMacAuth(SrunClient(), confirmed = false)
    }

    @Test(expected = cn.dkarbon.enroute.data.srun.SrunGuardException::class)
    fun `产品 ID 为空时拒绝执行`() {
        // 即便确认了，空 ID 也不该发出去 —— 深澜那边会把请求当成非法
        cn.dkarbon.enroute.data.srun.SrunActions.disableProduct(SrunClient(), "  ", confirmed = true)
    }

    // ── 写操作的请求形态（2026-12-06）──────────────────────
    //
    // 「点了没反应」的根因是方法错：深澜按钮带 data-method="post"，
    // yii.js 会改成隐藏 form + csrf + POST；代码发的是不带 csrf 的 GET，
    // Yii 的 POST 动作与 CSRF 校验两关都过不去。

    @Test(expected = cn.dkarbon.enroute.data.srun.SrunHttpException::class)
    fun `没有 csrf token 时写操作直接报错而不是发一个注定被拦的请求`() {
        // 全新 client：没抓过任何页面，cookie 里也没有 _csrf-8800
        SrunClient().csrfField()
    }

    @Test
    fun `csrf 优先取 cookie 里的 _csrf-8800`() {
        val s = SrunSession(mapOf("PHPSESSID_8800" to "abc", "_csrf-8800" to "tok en/+=="))
        val field = SrunClient(s).csrfField()
        assertEquals("_csrf-8800=tok+en%2F%2B%3D%3D", field)
    }

    @Test
    fun `禁用产品与改套餐在没确认时仍然拦下`() {
        // 换成 POST 之后闸门不能松：这两条会真的断网 / 动费用
        val c = SrunClient()
        assertThrows(cn.dkarbon.enroute.data.srun.SrunGuardException::class.java) {
            cn.dkarbon.enroute.data.srun.SrunActions.disableProduct(c, "5", confirmed = false)
        }
        assertThrows(cn.dkarbon.enroute.data.srun.SrunGuardException::class.java) {
            cn.dkarbon.enroute.data.srun.SrunActions.changeProduct(c, "5", confirmed = false)
        }
    }
}
