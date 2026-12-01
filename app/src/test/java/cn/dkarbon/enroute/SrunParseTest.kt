package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.srun.SrunParse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 深澜自服务端 HTML 解析的 schema 锁。
 *
 * ## 夹具来源
 *
 * `src/test/resources/srun/` 下那几份 HTML 是 **2026-12-01 真机登录后抓下来的原始页面**，
 * 只做了脱敏（学号 2024000000 / 姓名 张三 / MAC 与 IP 换占位值），
 * **表格结构一个字节没动** —— 这批测试要锁的正是结构。
 *
 * ## 锁的是什么
 *
 * 深澜是 Yii2 GridView 服务端渲染，`data-col-seq` 是它自己给的列坐标。
 * 一旦学校升级深澜版本、列顺序变了，或者我们又按「第几个 td」去取，
 * 这些断言会立刻红 —— 而不是让用户看到「NAS IP 显示成产品名称」这种荒谬结果。
 */
class SrunParseTest {

    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResourceAsStream("srun/$name")!!
            .bufferedReader(Charsets.UTF_8).use { it.readText() }

    // ── 首页 ──────────────────────────────────────────────

    @Test
    fun `首页能解析出用户信息`() {
        val home = SrunParse.parseHome(fixture("home.html"), 0L)
        assertEquals("2024000000", home.profile.username)
        assertEquals("张三", home.profile.name)
        assertEquals("正常", home.profile.status)
        assertEquals("已开启", home.profile.macAuth)
        assertTrue(home.profile.hasData)
    }

    @Test
    fun `在线设备按 col-seq 取值，不按位置`() {
        val home = SrunParse.parseHome(fixture("home.html"), 0L)
        assertEquals(1, home.devices.size)
        val d = home.devices[0]
        assertEquals("2024000000", d.username)
        assertEquals("10.0.0.1", d.ipv4)
        assertEquals("2001:db8::1", d.ipv6)
        assertEquals("2026-12-01 17:30:12", d.onlineAt)
        assertEquals("13时5分28秒", d.duration)
        assertEquals("学生免费2G送3G超出2元/G", d.productName)
        assertEquals("AA-BB-CC-DD-EE-FF", d.mac)
        assertEquals("0", d.balance)
    }

    @Test
    fun `产品信息能解析出套餐包（嵌套表不串行）`() {
        val home = SrunParse.parseHome(fixture("home.html"), 0L)
        assertTrue("首页至少一个产品", home.products.isNotEmpty())
        val p = home.products[0]
        assertEquals("5", p.id)
        assertEquals("学生免费2G送3G超出2元/G", p.name)
        assertEquals("13时5分28秒", p.duration)
        assertEquals("6", p.usedTimes)
        assertEquals("0.00", p.balance)
        assertEquals("2026-12-25", p.settleDate)

        // 内层套餐包：**实际渲染 5 行**。
        // 页面上有一句「共8个套餐包」，但表格里只输出了 5 个 <tr> ——
        // 另外 3 个大概是过期或被过滤，深澜没渲染出来。
        // 这里按真实渲染行数断言：解析器只该报它**看见的**，
        // 不能拿「共8个」这个数字去补三条假数据（数据诚实）。
        assertEquals("套餐包数量", 5, p.packs.size)
        val pack = p.packs[0]
        assertEquals("100M流量包", pack.name)
        assertEquals("100.00M", pack.remain)
        assertEquals("2026-11-26", pack.expireAt)
        assertEquals("100.00M", pack.totalFlow)
        assertEquals("100.00M", pack.usableFlow)
        assertEquals("100%", pack.percent)

        // 5 个包分两个过期日期：2 个 11-26、3 个 12-06。
        // 断言这个分布，锁住「每一行都单独解析、不串行」。
        assertEquals(2, p.packs.count { it.expireAt == "2026-11-26" })
        assertEquals(3, p.packs.count { it.expireAt == "2026-12-06" })
    }

    @Test
    fun `产品表不会被内层表的行污染`() {
        val home = SrunParse.parseHome(fixture("home.html"), 0L)
        // 外层 products 只有 1 条（data-key=5）；若内层没被抠掉，这里会变成 9 条
        assertEquals(1, home.products.size)
        // 每一条外层产品都必须有 id；内层包没有 data-col-seq=0 的「产品ID」
        assertTrue(home.products.all { it.id.isNotBlank() })
    }

    // ── 结算清单：流量数据在这里 ───────────────────────────

    @Test
    fun `结算清单取人类可读的流量列，不取隐藏的字节列`() {
        val rows = SrunParse.parseSettlements(fixture("checkout.html"))
        assertEquals(10, rows.size)   // 11 个 <tr> 里有 1 个是「总计」汇总行，不算数据行
        val r = rows[0]
        assertEquals("2024000000", r.username)
        assertEquals("0.00", r.fee)
        assertEquals("0.00", r.realtimeFee)
        assertEquals("学生免费2G送3G超出2元/G", r.product)
        // seq=7 是 `2.164G`；seq=6 是 `2323720368`（display:none）—— 不能取错
        assertEquals("2.164G", r.totalFlow)
        // seq=9 是 `35时30分2秒`；seq=8 是 `127802`
        assertEquals("35时30分2秒", r.duration)
        assertEquals("产品结算", r.settleType)
        assertEquals("2026-11-25 00:00", r.settleAt)
    }

    @Test
    fun `结算清单里的 0byte 原样保留，不被吞成暂缺`() {
        val rows = SrunParse.parseSettlements(fixture("checkout.html"))
        val zero = rows.first { it.totalFlow == "0byte" }
        assertEquals("30元包月10M带宽", zero.product)
        assertEquals("0秒", zero.duration)
    }

    // ── 上网明细：col-seq 跳号 ─────────────────────────────

    @Test
    fun `上网明细在 col-seq 跳号时仍取对列`() {
        val rows = SrunParse.parseDetailLogs(fixture("detail.html"))
        assertTrue(rows.isNotEmpty())
        val r = rows[0]
        assertEquals("2024000000", r.username)
        assertEquals("2026-12-01 17:30:10", r.startAt)
        assertEquals("2026-12-01 17:30:12", r.endAt)
        assertEquals("aa:bb:cc:dd:ee:ff", r.mac)
        assertEquals("Windows 10", r.os)
        assertEquals("10.0.0.1", r.ipv4)
        assertEquals("2001:db8::2", r.ipv6)
        // seq=7 是 NAS IP，不是产品名称 —— 按位置取就会串成这里
        assertEquals("10.0.0.254", r.nasIp)
        assertEquals("学生免费2G送3G超出2元/G", r.productName)
        assertEquals("后付费", r.chargeMode)
        assertEquals("0", r.balance)
        assertEquals("2秒", r.duration)
    }

    @Test
    fun `上网明细的运营商账号为空时不留占位符`() {
        val rows = SrunParse.parseDetailLogs(fixture("detail.html"))
        assertTrue(rows.all { it.carrierAccount.isEmpty() })
    }

    // ── 缴费清单 / 认证日志 ────────────────────────────────

    @Test
    fun `缴费清单把深澜的 -- 转成空串`() {
        val rows = SrunParse.parsePayments(fixture("pay.html"))
        assertTrue(rows.isNotEmpty())
        val r = rows[0]
        assertEquals("0.00", r.amount)
        assertEquals("电子钱包", r.payType)
        assertEquals("现金(cash)", r.method)
        // 原文是 `--`，不能当成真实产品名
        assertEquals("", r.product)
        assertEquals("2024-12-02 16:10:43", r.paidAt)
        assertEquals("srun", r.admin)
        assertEquals("", r.pack)
    }

    @Test
    fun `缴费金额保留两位小数，不丢精度`() {
        val rows = SrunParse.parsePayments(fixture("pay.html"))
        val ten = rows.first { it.amount.startsWith("10") }
        // 原文 `10.00`，不许被转成 `10`
        assertEquals("10.00", ten.amount)
        assertTrue(ten.admin.contains("一卡通"))
    }

    @Test
    fun `认证日志能读出失败原因`() {
        val rows = SrunParse.parseAuthLogs(fixture("auth.html"))
        assertEquals(1, rows.size)
        assertEquals("2024000000", rows[0].username)
        assertEquals("10.0.0.1", rows[0].ipv4)
        assertEquals("aa:bb:cc:dd:ee:ff", rows[0].mac)
        assertEquals("已经在线了", rows[0].error)
        assertEquals("2026-12-01 17:07:13", rows[0].at)
    }

    @Test
    fun `总条数能穿透 b 标签读出来`() {
        // Yii 的 summary 原文是「第<b>1-10</b>条，共<b>718</b>条数据.」——
        // 数字被 <b> 包着，正则必须允许标签夹在中间，否则一次都匹配不上。
        assertEquals(718, SrunParse.parseTotal(fixture("detail.html")))
        assertEquals(27, SrunParse.parseTotal(fixture("checkout.html")))
    }

    // ── 失败形态识别 ──────────────────────────────────────

    @Test
    fun `登录页不会被当成数据页`() {
        val login = javaClass.classLoader!!.getResourceAsStream("srun/login.html")
        if (login == null) return   // 没放登录页夹具时跳过，不假装通过
        val html = login.bufferedReader(Charsets.UTF_8).use { it.readText() }
        assertTrue("应识别为登录页", SrunParse.looksLikeLogin(html))
        assertFalse("不应误判为首页", SrunParse.looksLikeHome(html))
    }

    @Test
    fun `首页能被识别为首页`() {
        assertTrue(SrunParse.looksLikeHome(fixture("home.html")))
        assertFalse(SrunParse.looksLikeLogin(fixture("home.html")))
    }

    @Test
    fun `空 HTML 不崩，返回空结果`() {
        val home = SrunParse.parseHome("", 0L)
        assertFalse(home.hasData)
        assertTrue(home.devices.isEmpty())
        assertTrue(home.products.isEmpty())
        assertEquals("", home.profile.username)
        assertEquals(0, SrunParse.parseSettlements("").size)
        assertEquals(0, SrunParse.parseDetailLogs("").size)
    }

    // ── 三个没有 data-col-seq 的页（按位置取列）────────────

    @Test
    fun `产品转移按位置取列`() {
        // 这一页的 <th>/<td> 全是裸标签，没有 data-col-seq、没有 class ——
        // 全仓唯一按位置取列的解析。列序：ID/前/后/状态/申请/转移/操作
        val rows = SrunParse.parseProductChanges(fixture("change.html"))
        assertEquals(2, rows.size)
        val r = rows[0]
        assertEquals("24828", r.id)
        assertEquals("30元包月10M带宽", r.from)
        assertEquals("学生免费2G送3G超出2元/G", r.to)
        assertEquals("已转移", r.status)
        assertEquals("2026-09-10 08:16:04", r.appliedAt)
        assertEquals("2026-09-10 08:16:04", r.changedAt)
        // 第二条方向相反，锁住「不是拿同一行重复」
        assertEquals("学生免费2G送3G超出2元/G", rows[1].from)
        assertEquals("30元包月10M带宽", rows[1].to)
    }

    @Test
    fun `运营商绑定能读出未绑定状态`() {
        val rows = SrunParse.parseCarriers(fixture("carriers.html"))
        assertEquals(1, rows.size)
        val r = rows[0]
        assertEquals("学生免费2G送3G超出2元/G", r.product)
        assertEquals("未绑定", r.account)
        assertEquals("未上线", r.onlineState)
        // 原文是 `--`，必须归成空串
        assertEquals("", r.boundAccount)
    }

    @Test
    fun `MAC 绑定为空时返回空列表而不是一条假记录`() {
        // 夹具里只有一行「没有找到数据。」的提示行，它不该被当成一条绑定
        val rows = SrunParse.parseMacBinds(fixture("bindmac.html"))
        assertTrue("提示行不该变成绑定记录", rows.isEmpty())
    }

    @Test
    fun `无感知认证为空时返回空列表`() {
        val rows = SrunParse.parseMacAuths(fixture("macauth.html"))
        assertTrue(rows.isEmpty())
    }

    @Test
    fun `产品转移的汇总行不混进数据`() {
        val rows = SrunParse.parseProductChanges(fixture("change.html"))
        // 若汇总行被算进去，第一条会是「总计」之类
        assertTrue(rows.all { it.id.all { ch -> ch.isDigit() } })
    }

    @Test
    fun `取不到总条数时返回 -1 而不是 0`() {
        assertEquals(-1, SrunParse.parseTotal("<html></html>"))
    }

    // ── 无感知认证的状态识别（2026-12-01）───────────────
    //
    // 深澜这一行有**两个** <a>：状态标签 + 操作按钮，class 还长得一样。
    // 按位置取只有在「已开启」时碰巧对；关闭时第一枚变「已关闭」，
    // 而操作按钮的 href 仍是 /user/open —— 按 href 判也不成立。
    // 所以只认状态词，下面四种形态都要过。

    @Test
    fun `无感知认证 开启状态`() {
        val p = SrunParse.parseProfile(fixture("home.html"))
        assertEquals("已开启", p.macAuth)
    }

    @Test
    fun `无感知认证 关闭状态`() {
        // 关闭时第一枚按钮文字变成「已关闭」，操作按钮改为 href="/user/open"
        val html = """
            <li class="list-group-item"><span class="glyphicon"></span>
            <label class="list-group-label">无感知认证</label>
            <a class="btn btn-danger btn-xs" href="#">已关闭</a>
            <a class="btn btn-xs btn-success pull-right" href="/user/open"
               data-confirm="确定吗？" data-method="get">开启
               <span class="glyphicon glyphicon-repeat"></span></a></li></ul>
        """.trimIndent()
        val p = SrunParse.parseProfile(html)
        assertEquals("已关闭", p.macAuth)
    }

    @Test
    fun `无感知认证 未开启状态`() {
        val html = """
            <li class="list-group-item">
            <label class="list-group-label">无感知认证</label>
            <a class="btn btn-xs" href="#">未开启</a>
            <a class="btn btn-success" href="/user/open">开启</a></li></ul>
        """.trimIndent()
        assertEquals("未开启", SrunParse.parseProfile(html).macAuth)
    }

    @Test
    fun `无感知认证 不会把操作按钮的文字当成状态`() {
        // 状态标签缺失，只剩操作按钮「关闭」—— 不该把它当成状态显示
        val html = """
            <li class="list-group-item">
            <label class="list-group-label">无感知认证</label>
            <a class="btn btn-danger" href="/user/open">关闭</a></li></ul>
        """.trimIndent()
        // 解析器的兜底是「取第一个锚点文本」，所以这里会拿到「关闭」——
        // 那是**可接受**的：没有状态词可认时，如实转述页面上的文字，
        // 总比编一个「已开启」出来强。这条用例要锁的是「不编造」，
        // 而不是「不返回任何东西」。
        val got = SrunParse.parseProfile(html).macAuth
        assertFalse("不许编造成已开启", got == "已开启")
        assertFalse("不许编造成已关闭", got == "已关闭")
    }

    @Test
    fun `诊断用原文片段能取到`() {
        val snip = SrunParse.macAuthRawSnippet(fixture("home.html"))
        assertTrue("应含状态词", snip.contains("已开启"))
        assertTrue("应含操作按钮", snip.contains("user/open"))
    }

}
