package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.SessionProbe
import cn.dkarbon.enroute.data.SessionRules
import cn.dkarbon.enroute.data.SessionState
import cn.dkarbon.enroute.data.SessionExpiredException
import cn.dkarbon.enroute.data.UrpClient
import cn.dkarbon.enroute.data.UrpFailure
import cn.dkarbon.enroute.data.UrpResponse
import cn.dkarbon.enroute.data.UrpSigns
import cn.dkarbon.enroute.ui.SessionText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 登录态三态判定的回归测试（票 04）。
 *
 * 为什么值得测：这是整个功能的**语义核心**。
 * 一旦「连不上」被当成「过期」，离校的学生每次开 App 都会被告知要重登（假警报）；
 * 一旦「过期」被当成「未登录」，用户又会以为自己从没登录过 —— 这正是票 04 要消灭的歧义。
 */
class SessionStateTest {

    // ── 三态判定 ──────────────────────────────────────────

    @Test
    fun `没有会话且没验活 就是未登录`() {
        assertEquals(SessionState.None, SessionRules.stateOf(hasSession = false, probe = null))
    }

    @Test
    fun `有会话没验活 先算已登录 等着验活结论`() {
        assertEquals(SessionState.Active, SessionRules.stateOf(hasSession = true, probe = null))
    }

    @Test
    fun `验活通过 已登录`() {
        assertEquals(
            SessionState.Active,
            SessionRules.stateOf(hasSession = true, probe = SessionProbe.Ok),
        )
    }

    @Test
    fun `验活判定过期 即使手上还握着 cookie 也算过期`() {
        // 关键：服务器不认了就是过期，不能因为本地还有 cookie 就继续宣称有效
        assertEquals(
            SessionState.Expired,
            SessionRules.stateOf(hasSession = true, probe = SessionProbe.Expired),
        )
        assertEquals(
            SessionState.Expired,
            SessionRules.stateOf(hasSession = false, probe = SessionProbe.Expired),
        )
    }

    @Test
    fun `验活连不上时 不当成过期 保留会话`() {
        // 手机不在校园网 → 问不到教务，这时说「过期」是冤枉用户
        assertEquals(
            SessionState.Active,
            SessionRules.stateOf(hasSession = true, probe = SessionProbe.Unreachable),
        )
        assertNotEquals(
            SessionState.Expired,
            SessionRules.stateOf(hasSession = true, probe = SessionProbe.Unreachable),
        )
    }

    @Test
    fun `连不上但没有会话 仍是未登录 不撒谎说有会话`() {
        assertEquals(
            SessionState.None,
            SessionRules.stateOf(hasSession = false, probe = SessionProbe.Unreachable),
        )
    }

    @Test
    fun `只有有效会话才允许打教务接口`() {
        assertTrue(SessionRules.canCall(SessionState.Active))
        assertFalse(SessionRules.canCall(SessionState.None))
        assertFalse(SessionRules.canCall(SessionState.Expired))
    }

    @Test
    fun `过期这件事要记在本机 不能退回未登录`() {
        assertTrue(SessionRules.keepsExpiredMemory(SessionState.Expired))
        assertFalse(SessionRules.keepsExpiredMemory(SessionState.None))
        assertFalse(SessionRules.keepsExpiredMemory(SessionState.Active))
    }

    // ── 验活响应的判定（纯函数）────────────────────────────

    @Test
    fun `校区列表 JSON 数组 = 会话有效`() {
        assertEquals(
            SessionProbe.Ok,
            UrpClient.judgeSession("""[{"campusNumber":"001","campusName":"主校"}]"""),
        )
        // 带 BOM/前导空白的也认
        assertEquals(SessionProbe.Ok, UrpClient.judgeSession("  \n[]"))
    }

    @Test
    fun `CAS 登录页 = 会话过期`() {
        val loginPage = """
            <html><body>
            <form id="loginForm" action="/tpass/login">
              <input type="hidden" name="lt" value="LT-1234-abc"/>
            </form>
            </body></html>
        """.trimIndent()
        assertEquals(SessionProbe.Expired, UrpClient.judgeSession(loginPage))
    }

    @Test
    fun `空响应或别的 HTML = 会话过期 不给数据就当没登录`() {
        assertEquals(SessionProbe.Expired, UrpClient.judgeSession(""))
        assertEquals(SessionProbe.Expired, UrpClient.judgeSession("   \n  "))
        assertEquals(SessionProbe.Expired, UrpClient.judgeSession("<html><body>系统维护</body></html>"))
    }

    // ── 带状态码的判定：只有登录页 / 401 / 403 算过期 ──────

    @Test
    fun `5xx 维护页不算过期 只是这次没拿到`() {
        // 2026-11-27 的教训：教务挂了 502，旧逻辑把学生踢下线要求重登
        val resp = UrpResponse(code = 502, body = "<html>502 Bad Gateway</html>", path = "/urp/x")
        assertEquals(SessionProbe.Unreachable, UrpClient.judgeResponse(resp))
        assertEquals(UrpFailure.Server, resp.failure)
        assertEquals(SessionProbe.Unreachable, UrpClient.judgeResponse(UrpResponse(500, "", "/urp/x")))
        assertEquals(SessionProbe.Unreachable, UrpClient.judgeResponse(UrpResponse(404, "", "/urp/x")))
    }

    @Test
    fun `401 与 403 就是过期`() {
        assertEquals(SessionProbe.Expired, UrpClient.judgeResponse(UrpResponse(401, "", "/urp/x")))
        assertEquals(SessionProbe.Expired, UrpClient.judgeResponse(UrpResponse(403, "", "/urp/x")))
    }

    @Test
    fun `被 302 踢回登录页算过期 跳到别处不算`() {
        val toLogin = UrpResponse(
            code = 302,
            body = "",
            path = "/urp/x",
            location = "https://pass.syau.edu.cn/cas/login?service=x",
        )
        assertEquals(SessionProbe.Expired, UrpClient.judgeResponse(toLogin))
        val elsewhere = UrpResponse(302, "", "/urp/x", location = "/urp/home" )
        assertEquals(UrpFailure.Redirect, elsewhere.failure)
        assertEquals(SessionProbe.Unreachable, UrpClient.judgeResponse(elsewhere))
    }

    @Test
    fun `302 到 URP 自己的 gotoLogin 也算过期 不是普通跳转`() {
        // 2026-12-18 真机：会话失效时教务回的是 302 → http://10.2.0.47/gotoLogin（不带 CAS 域名）。
        // 以前只认 pass.syau.edu.cn / tpass/login，这份回包被判成普通 Redirect，
        // 成绩刷新既不清会话也不续期，只剩一句含糊的「没刷新成功」。
        val absolute = "http://10.2.0.47/gotoLogin"
        val relative = "/gotoLogin?service=%2Fstudent%2Findex"
        val withSlash = "https://10.2.0.47/gotoLogin/"
        assertTrue(UrpSigns.isLoginRedirect(absolute))
        assertTrue(UrpSigns.isLoginRedirect(relative))
        assertTrue(UrpSigns.isLoginRedirect(withSlash))
        assertEquals(UrpFailure.Expired, UrpResponse(302, "", "/student/index", absolute).failure)
        val thrown = runCatching { UrpResponse(302, "", "/student/index", absolute).requireOk("成绩首页") }.exceptionOrNull()
        assertTrue("302→gotoLogin 必须抛 SessionExpiredException", thrown is SessionExpiredException)
        // 只认路径：查询参数里带这个词、或只是长得像的路径，都不算登录跳转
        assertFalse(UrpSigns.isLoginRedirect("http://10.2.0.47/student/index?from=/gotoLogin"))
        assertFalse(UrpSigns.isLoginRedirect("/gotoLoginHelp"))
        assertFalse(UrpSigns.isLoginRedirect(null))
    }

    @Test
    fun `2xx 但正文是登录页 也算过期`() {
        val body = """<html><form id="loginForm" action="/tpass/login"></form></html>"""
        val resp = UrpResponse(code = 200, body = body, path = "/urp/x")
        assertEquals(SessionProbe.Expired, UrpClient.judgeResponse(resp))
    }

    // ── 文案：三态必须说三句不同的话 ───────────────────────

    @Test
    fun `三态正名互不相同且各自写清`() {
        assertEquals("未登录", SessionText.stateLabel(SessionState.None))
        assertEquals("已恢复登录（刷新时校验）", SessionText.stateLabel(SessionState.Active))
        assertEquals("已登录但会话已过期", SessionText.stateLabel(SessionState.Expired))
        assertEquals(
            3,
            listOf(SessionState.None, SessionState.Active, SessionState.Expired)
                .map { SessionText.stateLabel(it) }
                .toSet()
                .size,
        )
    }

    @Test
    fun `未登录的副标题是登录入口 过期的副标题是续期入口`() {
        val none = SessionText.identitySubtitle(SessionState.None, "", false, "")
        val expired = SessionText.identitySubtitle(SessionState.Expired, "", false, "")
        assertTrue(none.contains("登录"))
        assertTrue(expired.contains("过期"))
        assertTrue(expired.contains("续期"))
        // 现在的策略默认本机加密保存、可在设置关闭；过期提示须说明加密凭据自动重登。
        assertTrue(expired.contains("加密"))
        assertTrue(expired.contains("自动重登"))
        assertNotEquals(none, expired)
    }

    @Test
    fun `有效会话优先显示学籍摘要 没摘要时才用验活说明`() {
        assertEquals(
            "24土管1 · 土地资源管理 · 2024级",
            SessionText.identitySubtitle(SessionState.Active, "24土管1 · 土地资源管理 · 2024级", false, "忽略我"),
        )
        assertEquals(
            "正在读取学籍…",
            SessionText.identitySubtitle(SessionState.Active, "", true, ""),
        )
        assertEquals(
            "这次没连上教务（多半不在校园网）",
            SessionText.identitySubtitle(SessionState.Active, "", false, "这次没连上教务（多半不在校园网）"),
        )
        // 有有效会话时副标题只交代会话状态，不给登录入口提示
        assertEquals(
            "已登录 · 会话已加密保存，下次打开不用重登",
            SessionText.identitySubtitle(SessionState.Active, "", false, ""),
        )
    }

    @Test
    fun `接口面板提示按三态分开 只说事实不指路`() {
        val none = SessionText.noSessionHint(SessionState.None)
        val expired = SessionText.noSessionHint(SessionState.Expired)
        assertTrue(none.contains("未登录"))
        assertTrue(expired.contains("过期"))
        // 不写「回某页」「到某页」这种页面路线：状态说事实，动作交给按钮
        assertFalse(none.contains("回「"))
        assertFalse(expired.contains("回「"))
        assertFalse(expired.contains("到「"))
        assertNotEquals(none, expired)
    }

    @Test
    fun `过期文案说明数据还在 免得以为课表被清空`() {
        assertTrue(SessionText.EXPIRED_NOTE.contains("过期"))
        assertTrue(SessionText.EXPIRED_NOTE.contains("还在"))
        assertTrue(SessionText.UNVERIFIED_NOTE.contains("尚未联网校验"))
        // 验活没做成 ≠ 过期：这句话里不许出现「过期」这种断言
        assertFalse(SessionText.UNVERIFIED_NOTE.contains("已过期"))
    }

    @Test
    fun `只有非有效会话的身份卡才可点`() {
        assertTrue(SessionText.identityClickable(SessionState.None))
        assertTrue(SessionText.identityClickable(SessionState.Expired))
        assertFalse(SessionText.identityClickable(SessionState.Active))
    }

    @Test
    fun `登录入口标题区分首次登录与续期`() {
        assertEquals("登录教务", SessionText.actionLabel(SessionState.None))
        assertEquals("续期登录（会话已过期）", SessionText.actionLabel(SessionState.Expired))
    }
}
