package cn.dkarbon.enroute.ui.feed

import cn.dkarbon.enroute.data.feed.SyncProgress
import cn.dkarbon.enroute.data.feed.SyncSeg

/** 资讯刷新状态的纯迁移；VM 与 JVM 回归测试共用同一套逻辑。 */
internal fun FeedUiState.onPlan(total: Int): FeedUiState = copy(
    syncTotal = total,
    syncSegs = List(total) { SyncSeg.PENDING },
)

internal fun FeedUiState.onProgress(progress: SyncProgress): FeedUiState = copy(
    syncDone = progress.done,
    syncTotal = progress.total,
    syncCurrent = progress.current,
    syncSegs = syncSegs.toMutableList().also { segs ->
        if (progress.index in segs.indices) {
            segs[progress.index] = if (progress.ok) SyncSeg.OK else SyncSeg.FAIL
        }
    },
)

internal fun FeedUiState.onRefreshFailure(message: String, at: Long = System.currentTimeMillis()): FeedUiState = copy(
    loading = false,
    syncCurrent = "",
    banner = FeedBanner(FeedBanner.Tone.FAIL, message, at),
)

/** 只有干净的全成功结果自动收；PARTIAL / FAIL 留在屏上。 */
internal fun shouldAutoCollapsePullResult(banner: FeedBanner?): Boolean =
    banner != null && banner.tone == FeedBanner.Tone.OK &&
        banner.skipped.isEmpty() && banner.failed.isEmpty()

internal fun pullResultText(banner: FeedBanner): String {
    if (banner.tone == FeedBanner.Tone.FAIL) return "这一轮没抓到东西"
    if (banner.failed.isNotEmpty() || banner.skipped.isNotEmpty()) return banner.text
    return banner.text + " · " + java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT)
        .format(java.util.Date(banner.at))
}

/** 日轮槽结果态的两行文案：第一行是结论，第二行只放来源数量或失败原因。 */
internal data class PullResultLines(val title: String, val sub: String)

internal fun pullResultLines(banner: FeedBanner, done: Int, total: Int): PullResultLines = when (banner.tone) {
    FeedBanner.Tone.FAIL -> PullResultLines(
        title = pullResultText(banner),
        sub = banner.text,
    )
    FeedBanner.Tone.PARTIAL -> PullResultLines(
        title = pullResultText(banner),
        sub = if (total > 0) "$done / $total 个来源已处理" else "",
    )
    FeedBanner.Tone.OK -> PullResultLines(
        title = "抓取完成 · " + pullResultText(banner),
        sub = if (total > 0) "$total 个来源已同步" else "",
    )
}
