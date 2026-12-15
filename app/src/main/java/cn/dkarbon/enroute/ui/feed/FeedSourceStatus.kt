package cn.dkarbon.enroute.ui.feed

import cn.dkarbon.enroute.data.feed.SourceResult

/**
 * 来源菜单里每一行的副标题：**这个源**最近一次成功的时间 + 本轮结局。
 *
 * 以前时间是拿全局 `lastSyncAt` 拼的，且 TTL 跳过的源在结果里根本不出现 ——
 * 于是「刚刷新过」这句话会被安到二十个小时没抓的源头上。现在：
 *  · 时间用该源自己的 `feedSourceOkAt`；
 *  · 本轮结局区分「抓取成功 / 304 未变 / TTL 跳过 / 校外没路 / 失败 / 没轮到」。
 *
 * 只陈述事实，不写「点这里」这类说明文字。纯函数，JVM 单测直接打。
 */
object FeedSourceStatus {

    fun label(
        res: SourceResult?,
        lastOkAt: Long,
        lastSyncAt: Long,
        now: Long = System.currentTimeMillis(),
        failStreak: Int = 0,
    ): String {
        val at = if (lastOkAt > 0L) lastOkAt else lastSyncAt
        val whenPart = if (at > 0L) agoLabel(at, now) else ""
        val whatPart = when {
            res == null -> if (lastOkAt > 0L) "本轮未检查" else "未抓取"
            res.ttlSkipped -> "本轮跳过"
            res.notModified -> "未改动"
            res.skipped != null -> res.skipped
            res.error != null -> if (failStreak > 1) "失败 · 连续 $failStreak 次" else "失败"
            res.warning != null -> "${res.fetched} 条 · 需留意"
            else -> "${res.fetched} 条"
        }
        return if (whenPart.isBlank()) whatPart else "$whenPart · $whatPart"
    }

    /** 「刚刚 / 12 分钟前 / 3 小时前 / 2 天前」——只描述事实 */
    fun agoLabel(at: Long, now: Long = System.currentTimeMillis()): String {
        val diff = now - at
        if (diff <= 0L) return "刚刚"
        val min = diff / 60_000L
        return when {
            min < 1L -> "刚刚"
            min < 60L -> "$min 分钟前"
            min < 1_440L -> "${min / 60L} 小时前"
            else -> "${min / 1_440L} 天前"
        }
    }
}
