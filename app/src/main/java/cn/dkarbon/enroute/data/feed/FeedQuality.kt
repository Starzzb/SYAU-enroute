package cn.dkarbon.enroute.data.feed

/**
 * 解析质量哨兵（2026-12-15）。
 *
 * 为什么要有：HTTP 200 + 解析出几条，不等于「解析对了」。页面改版后常见的情况是
 * 日期字段全空、列表条数骤降、标题全部抽成同一个导航词 —— 以前只有 cxcy 的日期全空
 * 会打一条日志，其它都静默入库。
 *
 * 原则（与数据诚实一致）：
 *  · **只报警、标提醒**，不自动补日期、不自动删旧数据、不阻止入库；
 *  · 阈值保守，宁可漏报也不要误报；
 *  · 纯函数，JVM 单测直接打。
 */
object FeedQuality {

    data class Finding(val code: String, val message: String)

    /** 上次至少这么多条才比较「骤降」，避免小源（6 条以下）波动误报 */
    private const val DROP_MIN_PREV = 6

    /** 这些解析族的条目本该带日期；全空就是异常 */
    private val DATE_REQUIRED_KINDS = setOf("vsb", "tw", "cahe")

    /** 列表质量检查：在解析出 items 后、入库前调用 */
    fun inspect(kind: String, items: List<FeedItem>, prevCount: Int): List<Finding> {
        val out = ArrayList<Finding>()
        if (items.isEmpty()) return out // 0 条由上层按失败处理

        if (prevCount >= DROP_MIN_PREV && items.size * 2 <= prevCount) {
            out += Finding("count_drop", "条数骤降：$prevCount → ${items.size}")
        }

        if (items.size >= 5 && items.all { it.publishedAt.isBlank() } && kind in DATE_REQUIRED_KINDS) {
            out += Finding("no_dates", "解析出 ${items.size} 条但日期全空")
        }

        // 竞赛平台：报名窗口与日期全空 → 多半是「报名时间」格式漂移
        if (kind == "cxcy" && items.none { it.deadline.isNotBlank() || it.publishedAt.isNotBlank() }) {
            out += Finding("cxcy_no_dates", "报名窗口与日期全空，字段格式可能变了")
        }

        // 标题塌缩：一半以上条目同名 → 多半是锚点抽错了（例如抽到导航词）
        if (items.size >= 6) {
            val top = items.groupingBy { it.title }.eachCount().values.maxOrNull() ?: 0
            if (top * 2 > items.size) {
                out += Finding("title_collapse", "标题高度重复（$top/${items.size} 同名）")
            }
        }
        return out
    }

    /**
     * 正文质量提醒：只用于日志，不阻止缓存（有可读内容就缓存）。
     * 附件 / 链接 / 图片达到解析上限时也提一句，方便查是否被截断。
     */
    fun bodyWarnings(payload: BodyPayload): List<Finding> {
        val out = ArrayList<Finding>()
        if (payload.text.isNotBlank() && payload.text.length < 20 &&
            payload.attachments.isEmpty() && payload.images.isEmpty() && payload.pdfUrl.isBlank()
        ) {
            out += Finding("body_short", "正文过短（${payload.text.length} 字）")
        }
        if (payload.attachments.size >= FeedParser.MAX_BODY_ATTACHMENTS) {
            out += Finding("attachments_capped", "附件达到上限 ${payload.attachments.size}")
        }
        if (payload.links.size >= FeedParser.MAX_BODY_LINKS) {
            out += Finding("links_capped", "链接达到上限 ${payload.links.size}")
        }
        if (payload.images.size >= FeedParser.MAX_BODY_IMAGES) {
            out += Finding("images_capped", "图片达到上限 ${payload.images.size}")
        }
        return out
    }
}
