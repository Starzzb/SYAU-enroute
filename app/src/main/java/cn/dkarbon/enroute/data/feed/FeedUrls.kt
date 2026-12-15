package cn.dkarbon.enroute.data.feed

import java.net.URI

/**
 * 外链地址的**唯一**校验口（2026-12-11）。
 *
 * 为什么单独一个对象：正文里的 `<a href>`、附件、图片、PDF、列表条目全都来自站方页面，
 * 内容不可信。以前只在 `javascript:` 和 `#` 上做了排除，其它 scheme 一律放行，
 * 而详情页又直接把这些地址交给系统 `ACTION_VIEW` —— `file:` / `intent:` / `data:`
 * 这类地址不该被一篇文章带进系统。
 *
 * 口径分两层，别混：
 *  · **抓取**（[FeedGuard]）：App 自己发请求，只许登记过的校内/校外主机；
 *  · **打开**（这里）：用户点一下交给浏览器，可以是任意公开站点，但 scheme 只能是
 *    http / https，且必须是带主机名的绝对地址。
 *
 * 解析不出来就返回 null —— 调用方把链接降级成普通文字，**不要保留成可点但打不开的 span**。
 */
object FeedUrls {

    /**
     * 校验并规范化一个外链。
     *
     * @return 可交给浏览器的绝对地址（非 ASCII 已百分号编码）；不合格返回 null
     */
    fun safeWebUrl(raw: String): String? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        // URI 构造器不收非 ASCII（站方偶尔给中文路径/空格），先按最小转义再解析
        val uri = runCatching { URI(s) }.getOrNull()
            ?: runCatching { URI(encodeIllegal(s)) }.getOrNull()
            ?: return null

        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.isOpaque) return null
        if (uri.host.isNullOrBlank()) return null
        // 带 user-info 的地址（`http://a@b/`）在文章里没有正当用途，别让它们混进点击
        if (uri.userInfo != null) return null
        return runCatching { uri.toASCIIString() }.getOrNull()
    }

    /** 空格、控制字符与非 ASCII 按 UTF-8 百分号编码；已编码的 `%` 原样保留 */
    private fun encodeIllegal(s: String): String {
        val sb = StringBuilder(s.length + 16)
        for (ch in s) {
            if (ch.code in 0x21..0x7E) {
                sb.append(ch)
            } else {
                for (b in ch.toString().toByteArray(Charsets.UTF_8)) {
                    sb.append('%')
                    val v = b.toInt() and 0xFF
                    sb.append(HEX[v shr 4]).append(HEX[v and 0x0F])
                }
            }
        }
        return sb.toString()
    }

    /**
     * 把非 ASCII / 空格转成百分号编码。
     *
     * 给相对链接解析用：`java.net.URI` 不收中文路径，站方却会写 `/info/通知.htm` 这种 href。
     */
    internal fun encodeForUri(s: String): String = encodeIllegal(s)

    private const val HEX = "0123456789ABCDEF"
}
