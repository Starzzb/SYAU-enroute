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
 * | [offline] 一键下线 | `GET /home/onekey`，**所有设备掉线**，要重新认证才能上网 |
 * | [disableProduct] 禁用产品 | `GET /home/disable?id=N`，该套餐停用 |
 * | [changeProduct] 转移产品 | `POST /product/change-product`，可能涉及费用 |
 * | [bindCarrier] 绑定运营商 | `POST /carriers` |
 *
 * 注意前三者深澜用的是 **GET**（`data-method="post"` 只在 UI 上做按钮）——
 * 所以“只用 GET 就是只读”这条不成立，边界靠代码里不调用，不靠 HTTP 方法。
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
        // 深澜这个端点是 GET，返回 302 回首页
        client.rawGet("/home/onekey")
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
        client.rawGet("/home/disable?id=" + java.net.URLEncoder.encode(productId, "UTF-8"))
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
            "id=" + java.net.URLEncoder.encode(productId, "UTF-8"),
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
            "CarriersSearch[account]=" + java.net.URLEncoder.encode(account, "UTF-8"),
        )
        return true
    }

    /**
     * 开关无感知认证。
     *
     * 这个不影响上网，只影响「下次是否自动认证」，所以后果最轻 ——
     * 但仍然走双步确认：它会改账号的安全设置。
     */
    fun toggleMacAuth(client: SrunClient, confirmed: Boolean): Boolean {
        if (!confirmed) throw SrunGuardException("修改无感知认证需要二次确认")
        client.rawGet("/user/open")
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
