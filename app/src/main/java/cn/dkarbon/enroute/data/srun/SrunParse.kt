package cn.dkarbon.enroute.data.srun

/**
 * 深澜自服务端的 HTML 解析。
 *
 * ## 为什么用正则而不是 Jsoup
 *
 * 和 `UrpHomeApi` 保持一致：全仓没有 HTML 解析库，也不打算为一个页面加依赖。
 * 深澜这套是 **Yii2 GridView 服务端渲染**，结构极其规整，
 * 每个单元格都带 `data-col-seq="N"`，比 DOM 路径稳。
 *
 * ## 三条必须守住的解析纪律
 *
 * 1. **按 `data-col-seq` 的值取列，不能按列的出现顺序**。
 *    实测「上网明细」的 seq 是 0..7、10..13、16..17 —— 中间跳号，
 *    按位置取会把「NAS IP」当成「产品名称」。
 *
 * 2. **表格是嵌套的**。首页「产品信息」的「套餐详情」单元格里嵌着另一张
 *    `<table>`（8 个套餐包）。取行之前必须把内层整块抠掉，
 *    否则内层的 `<tr>` 会被当成外层行。
 *
 * 3. **空值有多种写法**：空串、`--`、`&nbsp;`、只有空白。统一走 [cell]。
 *
 * ## 数据诚实
 *
 * 解析不出来就返回默认值（空串 / 空列表），绝不拿相近字段冒充，绝不填 0。
 * 调用方靠 `hasData` / `isNotEmpty()` 判断「有没有取到」，不要靠字段是否非空猜。
 */
internal object SrunParse {

    // ── 表格扫描（唯一可信的结构来源） ─────────────────────

    /** 一张表在原文里的位置与嵌套层级。depth 从 1 开始。 */
    private data class TableSpan(val start: Int, val end: Int, val depth: Int)

    /**
     * 扫出文档里所有 `<table>` 的区间。
     *
     * 用「开标签入栈、闭标签出栈」的方式算深度，不用非贪婪正则 ——
     * `<table>…<table>…</table>…</table>` 这种两层嵌套，非贪婪会在第一个
     * `</table>` 就收工，把外层切成两半。
     */
    private fun scanTables(html: String): List<TableSpan> {
        val spans = ArrayList<TableSpan>()
        val stack = ArrayList<Int>()
        var i = 0
        val n = html.length
        while (i < n) {
            val o = html.indexOf("<table", i, ignoreCase = true)
            val c = html.indexOf("</table>", i, ignoreCase = true)
            if (o < 0 && c < 0) break
            val takeOpen = c < 0 || (o >= 0 && o < c)
            if (takeOpen) {
                stack.add(o)
                i = o + 6
            } else {
                if (stack.isNotEmpty()) {
                    val s = stack.removeAt(stack.size - 1)
                    spans.add(TableSpan(s, c + 8, stack.size + 1))
                }
                i = c + 8
            }
        }
        return spans
    }

    /** 文档里的**顶层**表（各自含完整标签）。 */
    internal fun allTables(html: String): List<String> =
        scanTables(html).filter { it.depth == 1 }.map { html.substring(it.start, it.end) }

    /** 某张表内部**直接嵌套**的下一层表（保持出现顺序）。 */
    private fun nestedTables(outer: String): List<String> {
        val spans = scanTables(outer)
        if (spans.isEmpty()) return emptyList()
        val root = spans.first()   // outer 自己，depth == 1
        return spans
            .filter { it.depth == 2 && it.start >= root.start && it.end <= root.end }
            .map { outer.substring(it.start, it.end) }
    }

    /** 把内层表整块删掉，只留外层骨架。 */
    private fun stripNestedTables(html: String): String {
        val drop = scanTables(html).filter { it.depth >= 2 }.sortedBy { it.start }
        if (drop.isEmpty()) return html
        val sb = StringBuilder(html.length)
        var cursor = 0
        for (d in drop) {
            if (d.start >= cursor) {
                sb.append(html, cursor, d.start)
                cursor = d.end
            }
        }
        if (cursor < html.length) sb.append(html, cursor, html.length)
        return sb.toString()
    }

    // ── 通用工具 ──────────────────────────────────────────

    /** 把一个单元格的内容清成纯文本：去标签、解实体、压缩空白。 */
    internal fun cell(html: String): String {
        var s = html.replace(Regex("(?s)<[^>]+>"), " ")
        s = s.replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&amp;", "&")
            .replace(Regex("\\s+"), " ")
            .trim()
        // 深澜自己的空值写法
        if (s == "--" || s == "-") return ""
        return s
    }

    /**
     * 从一张表里取所有数据行，每行是 `colSeq -> 文本` 的映射。
     *
     * 内层表先抠掉，再把 `<tbody>` 里的每个 `<tr>` 切成一行。
     *
     * **汇总行要排除**：Yii 的 GridView 会在表尾插一行 `kv-page-summary`
     * （第一个单元格写「总计」），它长得跟数据行一样、也有 11 个 td。
     * 当数据行解析会让最后一行的内容是「总计 / 12.00 / …」，
     * 用户会以为真有一条这样的记录。
     */
    private fun rows(tableHtml: String): List<Map<Int, String>> {
        val flat = stripNestedTables(tableHtml)
        val body = Regex("(?s)<tbody[^>]*>(.*?)</tbody>")
            .find(flat)?.groupValues?.get(1) ?: flat
        val out = ArrayList<Map<Int, String>>()
        for (tr in Regex("(?s)<tr([^>]*)>(.*?)</tr>").findAll(body)) {
            // 汇总行：class 里有 kv-page-summary
            if (tr.groupValues[1].contains("kv-page-summary", ignoreCase = true)) continue
            val map = LinkedHashMap<Int, String>()
            for (td in Regex("(?s)<td([^>]*)>(.*?)</td>").findAll(tr.groupValues[2])) {
                val seq = Regex("""data-col-seq="(\d+)"""").find(td.groupValues[1])
                    ?.groupValues?.get(1)?.toIntOrNull() ?: continue
                // 注意：本列可能被 style="display:none" 藏起来（原始字节数那列），
                // 但 seq 仍要收下 —— 取哪个由调用方决定。
                map[seq] = cell(td.groupValues[2])
            }
            if (map.isNotEmpty()) out.add(map)
        }
        return out
    }

    /** 取第 [seq] 列；没有该列返回空串。 */
    private fun Map<Int, String>.at(seq: Int): String = this[seq].orEmpty()

    /** 从「第<b>1-10</b>条，共<b>718</b>条数据.」里读总条数，读不到是 -1 不是 0。 */
    internal fun parseTotal(html: String): Int {
        // 注意：Yii 的 summary 把数字包在 <b> 里 —— 「第<b>1-1</b>条，共<b>1</b>条数据.」
        // 所以正则必须允许标签夹在中间，否则一次都匹配不上。
        val re = Regex("""共\s*(?:<[^>]+>\s*)*(\d+)\s*(?:<[^>]+>\s*)*条""")
        return re.find(html)?.groupValues?.get(1)?.toIntOrNull() ?: -1
    }

    /**
     * 拼出分页信息。
     *
     * 深澜的 URL 里 `?page=N&per-page=M` 是它自己给的，但当前页不写在正文里，
     * 所以页码由调用方带进来；总条数从 summary 里读。
     */
    internal fun pageOf(html: String, page: Int, perPage: Int): SrunPage =
        SrunPage(page = page, perPage = perPage, total = parseTotal(html))

    // ── 首页 ──────────────────────────────────────────────

    /**
     * 解析首页 `/home`：用户信息 + 在线信息 + 产品信息。
     *
     * [fetchedAt] 是**本地**记录时间（毫秒）—— 深澜首页没有「数据几时更新」
     * 这种字段，而缓存年龄必须让用户看见，所以只能自己记。
     */
    internal fun parseHome(html: String, fetchedAt: Long): SrunHome = SrunHome(
        profile = parseProfile(html),
        devices = parseDevices(html),
        products = parseProducts(html),
        fetchedAt = fetchedAt,
    )

    /**
     * 用户信息区：`<label class="list-group-label">用户名</label>2024000000`
     *
     * 值是 label 后面、到 `</li>` 为止的那一整段。
     *
     * ## 两个踩过的坑
     *
     * 1. **左侧导航菜单里也有「无感知认证」**（`<span>无感知认证</span>`），
     *    而且在文档里出现得比用户信息区更早。所以必须锚在 `list-group-label">` 上。
     *
     * 2. **不能用「到下一个 `<li` 为止」当边界**。「无感知认证」那一行里有**两个**
     *    `<a>`：状态标签 + 操作按钮。第二个带 `data-params='{"action":"\/home"}'`，
     *    整行长度远超 240 字符 —— 用固定长度或找 `<li` 都会截断在错误的地方。
     *    正确边界是 `</li>`。
     *
     * ## 「无感知认证」单独处理（2026-12-01 查出来的）
     *
     * 深澜在这一行放了两个 `<a>`：
     * ```
     * <a class="btn btn-success btn-xs">已开启</a>          ← 状态标签
     * <a class="btn btn-xs btn-danger" href="/user/open">关闭</a>  ← 操作按钮
     * ```
     * 按「第一个 a」取，在**开启**状态下恰好拿到「已开启」—— 但这是巧合。
     * 关闭状态下第一枚按钮的文字变成「已关闭」，而操作按钮的 href 仍是 `/user/open`，
     * 两者的 class 也一样（`btn btn-xs`），**按位置或按 class 都分不出来**。
     * 所以只认状态词：已开启 / 已关闭 / 未开启，命中哪个就是哪个。
     */
    internal fun parseProfile(html: String): SrunProfile {
        fun grabRaw(label: String): String {
            val re = Regex(
                "list-group-label\">\\s*" + Regex.escape(label) + "\\s*</label>(.*?)</li>",
                RegexOption.DOT_MATCHES_ALL,
            )
            return re.find(html)?.groupValues?.get(1) ?: ""
        }

        fun grab(label: String): String {
            val raw = grabRaw(label)
            if (raw.isBlank()) return ""
            // 值是按钮里的文字（`<a class="btn">正常</a>`）时取锚点内容；
            // 没有按钮就是裸文本（用户名、姓名）。
            val inAnchor = Regex("(?s)>([^<>]{1,80})</a>").find(raw)
            return cell(inAnchor?.groupValues?.get(1) ?: raw)
        }

        fun macAuthState(): String {
            val raw = grabRaw("无感知认证")
            if (raw.isBlank()) return ""
            // 只认显式状态词，不按位置猜
            for (w in listOf("已开启", "已关闭", "未开启")) {
                if (raw.contains(w)) return w
            }
            // 退路：老结构下取第一个锚点文本
            val inAnchor = Regex("(?s)>([^<>]{1,80})</a>").find(raw)
            return cell(inAnchor?.groupValues?.get(1) ?: raw)
        }

        return SrunProfile(
            username = grab("用户名"),
            name = grab("姓名"),
            status = grab("状态"),
            macAuth = macAuthState(),
        )
    }

    /**
     * 「无感知认证」那一行的原始 HTML（诊断用）。
     *
     * 为什么留这个：2026-12-01 真机上这格显示「已关闭」，而 11-26 的夹具是「已开启」。
     * 光看解析结果分不出「深澜那边状态真的变了」还是「解析取错了按钮」——
     * 把原文记进日志，导出来一眼就能比对。
     */
    internal fun macAuthRawSnippet(html: String): String {
        val i = html.indexOf("list-group-label\">无感知认证")
        if (i < 0) return "(找不到该标签)"
        val end = minOf(i + 400, html.length)
        return html.substring(i, end).replace(Regex("\\s+"), " ")
    }

    /** 在线信息表：8 列，seq = 0,1,2,3,9,10,13,19。 */
    internal fun parseDevices(html: String): List<SrunOnlineDevice> {
        val table = allTables(html).firstOrNull() ?: return emptyList()
        return rows(table).map { r ->
            SrunOnlineDevice(
                username = r.at(0),
                ipv4 = r.at(1),
                ipv6 = r.at(2),
                onlineAt = r.at(3),
                duration = r.at(9),
                productName = r.at(10),
                mac = r.at(13),
                balance = r.at(19),
            )
        }.filter { it.username.isNotBlank() || it.mac.isNotBlank() }
    }

    /**
     * 产品信息表：外 6 列（seq 0,1,4,5,7,10）+ 内层套餐包。
     *
     * 内层表在 seq=11 的「套餐详情」单元格里。[rows] 已把内层抠掉，
     * 所以这里回头从原文按产品顺序取内层表，再按行号对齐。
     */
    internal fun parseProducts(html: String): List<SrunProduct> {
        val tables = allTables(html)
        if (tables.size < 2) return emptyList()
        val outer = tables[1]
        val inner = nestedTables(outer)
        return rows(outer).mapIndexed { i, r ->
            SrunProduct(
                id = r.at(0),
                name = r.at(1),
                duration = r.at(4),
                usedTimes = r.at(5),
                balance = r.at(7),
                settleDate = r.at(10),
                packs = inner.getOrNull(i)?.let { parsePacks(it) } ?: emptyList(),
            )
        }.filter { it.id.isNotBlank() || it.name.isNotBlank() }
    }

    /**
     * 内层套餐包表：seq = 1(名称) 4(剩余流量) 5(过期时间) 8(统计)。
     *
     * 「统计」列原文是三个 `<button>`：
     * `总流量：100.00M`、`可用流量：100.00M`、`100%`。
     * [cell] 把标签换成空格后按冒号与百分号切。
     */
    internal fun parsePacks(innerHtml: String): List<SrunPack> {
        return rows(innerHtml).map { r ->
            val stat = r.at(8)
            SrunPack(
                name = r.at(1),
                remain = r.at(4),
                expireAt = r.at(5),
                totalFlow = Regex("""总流量：\s*(\S+)""").find(stat)?.groupValues?.get(1).orEmpty(),
                usableFlow = Regex("""可用流量：\s*(\S+)""").find(stat)?.groupValues?.get(1).orEmpty(),
                percent = Regex("""(\d+(?:\.\d+)?%)""").find(stat)?.groupValues?.get(1).orEmpty(),
            )
        }.filter { it.name.isNotBlank() }
    }

    // ── 结算清单（流量在这里） ──────────────────────────────

    /**
     * `/log/check-out`：11 列，seq = 1,2,3,4,5,6(隐藏),7,8(隐藏),9,11,12。
     *
     * 「总流量」有两列：seq 6 是原始字节（display:none），seq 7 是 `2.164G`。
     * 「时长」同理：seq 8 是秒数，seq 9 是 `35时30分2秒`。**取人类可读那列**。
     */
    internal fun parseSettlements(html: String): List<SrunSettlement> {
        val table = allTables(html).firstOrNull() ?: return emptyList()
        return rows(table).map { r ->
            SrunSettlement(
                username = r.at(1),
                fee = r.at(2),
                realtimeFee = r.at(3),
                product = r.at(4),
                pack = r.at(5),
                totalFlow = r.at(7),
                duration = r.at(9),
                settleType = r.at(11),
                settleAt = r.at(12),
            )
        }.filter { it.username.isNotBlank() || it.settleAt.isNotBlank() }
    }

    // ── 上网明细 ─────────────────────────────────────────

    /**
     * `/log/detail`：seq = 0..7、10..13、16(隐藏)、17。
     *
     * seq 8、9、14、15 **不存在** —— 这正是「必须按 seq 取」的直接证据。
     */
    internal fun parseDetailLogs(html: String): List<SrunDetailLog> {
        val table = allTables(html).firstOrNull() ?: return emptyList()
        return rows(table).map { r ->
            SrunDetailLog(
                username = r.at(0),
                startAt = r.at(1),
                endAt = r.at(2),
                mac = r.at(3),
                os = r.at(4),
                ipv4 = r.at(5),
                ipv6 = r.at(6),
                nasIp = r.at(7),
                productName = r.at(10),
                chargeMode = r.at(11),
                balance = r.at(12),
                carrierAccount = r.at(13),
                duration = r.at(17),
            )
        }.filter { it.username.isNotBlank() || it.startAt.isNotBlank() }
    }

    // ── 缴费清单 / 认证日志 ────────────────────────────────

    /** `/log/pay`：seq = 2,3,4,5,6,7,9。 */
    internal fun parsePayments(html: String): List<SrunPayment> {
        val table = allTables(html).firstOrNull() ?: return emptyList()
        return rows(table).map { r ->
            SrunPayment(
                amount = r.at(2),
                payType = r.at(3),
                method = r.at(4),
                product = r.at(5),
                paidAt = r.at(6),
                admin = r.at(7),
                pack = r.at(9),
            )
        }.filter { it.paidAt.isNotBlank() }
    }

    /** `/log/auth`：seq = 0,1,2,3,4。 */
    internal fun parseAuthLogs(html: String): List<SrunAuthLog> {
        val table = allTables(html).firstOrNull() ?: return emptyList()
        return rows(table).map { r ->
            SrunAuthLog(
                username = r.at(0),
                ipv4 = r.at(1),
                mac = r.at(2),
                error = r.at(3),
                at = r.at(4),
            )
        }.filter { it.at.isNotBlank() }
    }

    // ── 产品转移 / 运营商 / MAC（三个都没有 data-col-seq）──────────
    //
    // ⚠️ 这三页和前面五页**不一样**：它们的 `<th>` 和 `<td>` 都是裸标签，
    // 没有 `data-col-seq`、没有 class。实测 `/product/change-product` 的
    // 7 个 `<td>` 属性全是空字符串。
    //
    // 所以只能**按位置**取。这是全仓唯一按位置取列的解析 —— 前面五页
    // 一律按 seq 是为了防跳号，而这三页根本没 seq 可用。
    // 代价是深澜若在这些页插一列就会错位，故每条断言都写进单测。

    /** 按位置取列（仅用于没有 data-col-seq 的三页）。 */
    private fun positionRows(tableHtml: String): List<List<String>> {
        val flat = stripNestedTables(tableHtml)
        val body = Regex("(?s)<tbody[^>]*>(.*?)</tbody>")
            .find(flat)?.groupValues?.get(1) ?: flat
        val out = ArrayList<List<String>>()
        for (tr in Regex("(?s)<tr([^>]*)>(.*?)</tr>").findAll(body)) {
            if (tr.groupValues[1].contains("kv-page-summary", ignoreCase = true)) continue
            val cells = Regex("(?s)<td[^>]*>(.*?)</td>")
                .findAll(tr.groupValues[2]).map { cell(it.groupValues[1]) }.toList()
            if (cells.isNotEmpty()) out.add(cells)
        }
        return out
    }

    /**
     * `/product/change-product`：7 列裸表。
     *
     * 列序 = ID / 转移前产品 / 转移后产品 / 转移状态 / 申请时间 / 转移时间 / 操作
     */
    internal fun parseProductChanges(html: String): List<SrunProductChange> {
        val table = allTables(html).firstOrNull() ?: return emptyList()
        return positionRows(table)
            .filter { it.size >= 6 }
            .map { c ->
                SrunProductChange(
                    id = c[0],
                    from = c[1],
                    to = c[2],
                    status = c[3],
                    appliedAt = c[4],
                    changedAt = c[5],
                )
            }
            .filter { it.id.isNotBlank() }
    }

    /**
     * `/carriers`：两页合并走同一张页。
     *
     * 第 1 张表是**当前绑定状态**（6 列，seq 0 是复选框占位），
     * 第 2 张是**申请记录**（8 列）。这里只解析第 1 张 —— 第 2 张是历史申请，
     * 和我们「看当前状态」的目的无关，且实测为空。
     */
    internal fun parseCarriers(html: String): List<SrunCarrier> {
        val tables = allTables(html)
        if (tables.isEmpty()) return emptyList()
        // 第 1 张表有 seq，走正常路径
        return rows(tables[0]).map { r ->
            SrunCarrier(
                product = r.at(1),
                account = r.at(2),
                onlineState = r.at(3),
                boundAccount = r.at(4),
            )
        }.filter { it.product.isNotBlank() }
    }

    /** `/user/bind-mac`：6 列（seq 0 是复选框占位）。 */
    internal fun parseMacBinds(html: String): List<SrunMacBind> {
        val table = allTables(html).firstOrNull() ?: return emptyList()
        return rows(table).map { r ->
            SrunMacBind(
                mac = r.at(1),
                systemName = r.at(2),
                note = r.at(3),
                at = r.at(4),
            )
        }.filter { it.mac.isNotBlank() }
    }

    /** `/user/mac-auth`：7 列（seq 0 是复选框占位）。 */
    internal fun parseMacAuths(html: String): List<SrunMacAuth> {
        val table = allTables(html).firstOrNull() ?: return emptyList()
        return rows(table).map { r ->
            SrunMacAuth(
                mac = r.at(1),
                note = r.at(2),
                expireAt = r.at(3),
                at = r.at(4),
                locked = r.at(5),
            )
        }.filter { it.mac.isNotBlank() }
    }

    // ── 页面识别（判断拿到的是数据页还是登录页） ────────────

    /**
     * 这段 HTML 到底是数据页还是登录页。
     *
     * 为什么要判断：深澜有两种失败形态 —— 302 到登录页，或 200 但内容是登录页。
     * 只看状态码会把后者当成成功，然后解析出一堆空字段，最后显示「暂无数据」，
     * 用户根本不知道是掉线了。
     */
    internal fun looksLikeLogin(html: String): Boolean =
        html.contains("id=\"login-form\"") || html.contains("loginform-username")

    /** 是不是首页（有三个 panel：用户信息 / 在线信息 / 产品信息）。 */
    internal fun looksLikeHome(html: String): Boolean =
        html.contains("在线信息") && html.contains("产品信息")
}
