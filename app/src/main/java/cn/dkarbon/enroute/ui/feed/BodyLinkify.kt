package cn.dkarbon.enroute.ui.feed

/**
 * 正文里的裸 URL 识别（2026-12-13）。
 *
 * 站方常常不把地址写成 `<a>`，而是直接写在句子里：
 * 「详情见 https://jwc.syau.edu.cn/info/1002/24476.htm 。」
 * 这里把这类地址找出来，界面再把它们挂成可点 span。
 *
 * 只认 http/https：`www.` 不猜协议（猜错就是打开另一个站），也不认邮箱。
 * 末尾的标点不算地址的一部分（中文标点、英文句号、右括号等）。
 *
 * 纯函数，JVM 单测直接打。
 */
internal object BodyLinkify {

    private val RE = Regex("""(?i)https?://[^\s<>"'，。；：！？、（）【】《》「」『』]+""")

    /** 地址末尾常见的标点：不能算进 URL */
    private const val TRAILING = ".,;:!?)]}'\"" + "。，；：！？、）】》」』…"

    /**
     * @return 每个地址在原文里的区间 `[start, end)`（用 [IntRange] 表示，`last + 1` 才是 end）
     */
    fun bareUrls(text: String): List<IntRange> {
        if (text.isEmpty()) return emptyList()
        val out = ArrayList<IntRange>()
        for (m in RE.findAll(text)) {
            var end = m.range.last + 1
            while (end > m.range.first && text[end - 1] in TRAILING) end--
            // 只有 "https://" 这么短的不算
            if (end - m.range.first <= 8) continue
            out += m.range.first until end
        }
        return out
    }
}
