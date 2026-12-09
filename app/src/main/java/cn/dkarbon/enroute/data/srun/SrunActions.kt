package cn.dkarbon.enroute.data.srun

/**
 * 深澜的**写操作**。
 *
 * ## 为什么单独一个文件
 *
 * 深澜所有只读抓取都在 [SrunClient] 里，写操作一个都没有 —— 这是刻意的边界。
 * 但主人 2026-12-01 明确要“下线 / 改套餐要做，双步确认”，所以写操作
 * **单独集中在这里**，好让「哪些会改状态」一眼可见。
 *
 * ## 每一个都会改变真实网络状态
 *
 * | 操作 | 后果 |
 * |---|---|
 * | [offline] 一键下线 | `POST /home/onekey`，**所有设备掉线**，要重新认证才能上网 |
 * | [disableProduct] 禁用产品 | `POST /home/disable?id=N`，该套餐停用 |
 * | [changeProduct] 转移产品 | `POST /product/change-product`，可能涉及费用 |
 * | [bindCarrier] 绑定运营商 | `POST /carriers` |
 * | [toggleMacAuth] 开关无感知认证 | `GET /user/open?action=/home`，只影响下次是否自动认证 |
 *
 * ## 方法与 csrf（2026-12-06 查清，之前「点了没反应」的根因）
 *
 * 早先这里一律用 GET，且不带 csrf —— **那是错的**。深澜的按钮虽然在 HTML 里
 * 写的是 `<a href="/home/onekey" data-method="post">`，但页面加载的
 * `/assets/2af77a87/yii.js` 的 `handleAction` 会把它变成
 * 「新建一个隐藏 form → 塞进 `_csrf-8800` → POST 提交」。
 * 服务端那边是 Yii2 的 `POST` 动作 + `validateCsrf`，所以 **GET 不被接受、
 * 没 csrf 的 POST 也被拒绝**，两种都会表现成「点了没有任何反应」。
 *
 * 夹具里的原文（`src/test/resources/srun/home.html`）：
 *
 * ```
 * <a href="/home/onekey" data-confirm="您确定执行一键下线？" data-method="post">一键下线</a>
 * <a href="/home/disable?id=5" data-method="post" title="禁用产品">禁用产品</a>
 * <a href="/user/open" data-method="get" data-params='{"action":"\/home"}'>关闭</a>
 * ```
 *
 * 注意第三条**是 GET**（`data-method="get"`），但要带上 `data-params` 里的 `action`，
 * 否则 Yii 不知道做完往哪跳。
 *
 * yii.js 的行为（20,953 字节，抓到 `.tmp/yii.js`）：
 *
 * ```js
 * method = !$e.data('method') && $form ? $form.attr('method') : $e.data('method')
 * // 没有外层 form 时新建一个：
 * $form = $('<form/>', {method: method, action: action})
 * if (/post/i.test(method)) $form.append($('<input/>', {name: csrfParam, value: pub.getCsrfToken(), type: 'hidden'}))
 * // data-params 逐个追加成 hidden input
 * $form.trigger('submit')
 * ```
 *
 * 所以这里：**前四个走 POST + [SrunClient.csrfField]，[toggleMacAuth] 走 GET + action**。
 *
 * ## 调用纪律
 *
 * 这些函数**不接受**「没确认过」的调用：每个都带一个 [confirmed] 参数，
 * 由 UI 的双步确认置为 true。写在签名里是为了让「忘确认就下线了」不可能发生。
 */
internal object SrunActions {

    /**
     * 一键下线**所有**在线设备。
     *
     * @param confirmed UI 必须走完双步确认才传 true
     */
    fun offline(client: SrunClient, confirmed: Boolean): Boolean {
        if (!confirmed) throw SrunGuardException("下线需要二次确认")
        // 按钮在 /home 上，Referer 写 /home（深澜不校验，只是像浏览器）
        client.rawPost("/home/onekey", client.csrfField(), refererPath = "/home")
        return true
    }

    /**
     * 禁用某个产品（等于断这条线）。
     *
     * @param productId 首页「产品信息」表的 seq=0
     */
    fun disableProduct(client: SrunClient, productId: String, confirmed: Boolean): Boolean {
        if (!confirmed) throw SrunGuardException("禁用产品需要二次确认")
        if (productId.isBlank()) throw SrunGuardException("产品 ID 为空")
        // yii.js 是把 href 原样当 action，id 已经在 query 里；这里保持原样
        client.rawPost(
            "/home/disable?id=" + java.net.URLEncoder.encode(productId, "UTF-8"),
            client.csrfField(),
            refererPath = "/home",
        )
        return true
    }

    /**
     * 转移产品（换套餐）。
     *
     * @param productId 转移后的目标产品 ID
     */
    fun changeProduct(client: SrunClient, productId: String, confirmed: Boolean): Boolean {
        if (!confirmed) throw SrunGuardException("改套餐需要二次确认")
        if (productId.isBlank()) throw SrunGuardException("产品 ID 为空")
        client.rawPost(
            "/product/change-product",
            client.csrfField() + "&id=" + java.net.URLEncoder.encode(productId, "UTF-8"),
            refererPath = "/product/change-product",
        )
        return true
    }

    /**
     * 绑定运营商账号（比如移动/联通帐号）。
     */
    fun bindCarrier(client: SrunClient, account: String, confirmed: Boolean): Boolean {
        if (!confirmed) throw SrunGuardException("绑定运营商需要二次确认")
        if (account.isBlank()) throw SrunGuardException("运营商账号为空")
        client.rawPost(
            "/carriers",
            client.csrfField() +
                "&CarriersSearch[account]=" + java.net.URLEncoder.encode(account, "UTF-8"),
            refererPath = "/carriers",
        )
        return true
    }

    /**
     * 开关无感知认证。
     *
     * 这个不影响上网，只影响「下次是否自动认证」，所以后果最轻 ——
     * 但仍然走双步确认：它会改账号的安全设置。
     *
     * 深澜这个按钮是 `data-method="get"`（与其它几个不同），所以走 GET；
     * `data-params='{"action":"/home"}'` 要一起带上。
     */
    fun toggleMacAuth(client: SrunClient, confirmed: Boolean): Boolean {
        if (!confirmed) throw SrunGuardException("修改无感知认证需要二次确认")
        client.rawGet("/user/open?action=" + java.net.URLEncoder.encode("/home", "UTF-8"))
        return true
    }
}

/**
 * 写操作被拦下（没确认 / 参数不全）。
 *
 * 这个异常的存在意义：让「忘了传 confirmed」在运行时立刻炸，
 * 而不是悄悄把用户的网络断掉。
 */
class SrunGuardException(message: String) : Exception(message)
