package cn.dkarbon.enroute.ui.feed

/**
 * 下拉刷新判定器（2026-12-11 第三版：照 Material3 `PullToRefresh` 的口径重写）。
 *
 * ## 为什么又改
 *
 * 前两版都在「防误触」上加机关：第一版阻尼 + 限速，第二版阈值抬到三分之一屏 + 驻留 120ms +
 * 松手速度闸。主人对两版的评价都是「体感不及格」，而 M3 与成熟 App（JetNews、nowinandroid、
 * tivi）里**一个机关都没有**。第三版把这些全部删掉，换成官方的三条：
 *
 * 1. **阈值 80dp**（`PullToRefreshDefaults` 与 SwipeRefreshLayout 同量级；1/3 屏是没人用的）
 * 2. **拖动乘 0.5**（M3 `DragMultiplier`：手指走 2px，内容走 1px —— 这不是阻尼，是「拉绳」的手感）
 * 3. **过线就刷，只看位移**（M3 的 `isRefreshing` 判据就是 `distance >= threshold`，不看速度、不看停留）
 *
 * ## 删掉的东西与理由
 *
 * - **死区**：触摸系统自带约 8dp 的 touchSlop，再加一层只是让手指先空走一截。M3 没有死区。
 * - **驻留计时**：慢慢拉的人天然会在底部停一下；用「停够 120ms」当判据，等于把正常手势判成没准备好。
 * - **松手速度闸**：`fling` 在这套手势里并不存在 —— 从顶部下拉的 `dy` 一定跟着手指，
 *   手指一松就没有新的 `dy`，不存在「甩出去 1000px 还在加速」的情形。真正会误触发的是
 *   「列表没在顶部却被当成在顶部」，那是调用方 `onPostScroll` 的判据问题，不是速度问题。
 *
 * 于是 [release] 只剩一个判据：**内容位移过没过阈值**。这就是 M3 的写法。
 *
 * ## 保留的东西
 *
 * - **过阈值后的橡皮筋** [rubber] = 0.32 与硬顶 [cap] = 1.6：M3 越线后是二次收敛，效果相同 ——
 *   「再拉也拉不动」本身就是让用户知道「可以松手了」的信号，这一条主人明确认可过。
 * - [raw]：手指累计位移，界面诊断与测试用。
 */
internal class PullTracker(
    /** 阈值：**内容位移**到这里就算拉满（M3 默认 80dp）。 */
    val triggerPx: Float,
    /** 拖动乘数：手指 1px 内容走多少。M3 `DragMultiplier` = 0.5。 */
    private val dragMultiplier: Float = DEFAULT_DRAG_MULTIPLIER,
    /** 过阈值后的橡皮筋系数：手指再走 1px，内容只走这么多。 */
    private val rubber: Float = DEFAULT_RUBBER,
    /** 最大拉伸：内容最多能拉到 `triggerPx × cap`。 */
    private val cap: Float = DEFAULT_CAP,
) {
    init {
        require(triggerPx > 0f) { "阈值必须为正" }
        require(dragMultiplier > 0f && dragMultiplier <= 1f) { "拖动乘数必须在 (0,1]" }
        require(rubber > 0f && rubber <= 1f) { "橡皮筋必须在 (0,1]" }
        require(cap >= 1f) { "最大拉伸不能小于 1" }
    }

    /** 内容当前位移（0 = 收起，[triggerPx] = 拉满）。画面上的槽高就是这个值。 */
    var pull: Float = 0f
        private set

    /** 手指累计下拉的原始位移（不含回推）。 */
    var raw: Float = 0f
        private set

    /** 内容是否已经到阈值。**它现在同时就是「松手一定刷」** —— 判据只剩这一条。 */
    val armed: Boolean get() = pull >= triggerPx

    /** 手指又下滑了 [dy] 像素（dy > 0）。 */
    fun feed(dy: Float) {
        if (dy <= 0f) return
        raw = (raw + dy).coerceAtMost(MAX_RAW_PX)
        applyPull()
    }

    /** 手指往回推了 [dy] 像素（dy > 0）。回推也 1:1 跟手，不然「拉过头再收回来」会跳。 */
    fun retract(dy: Float) {
        if (dy <= 0f) return
        raw = (raw - dy).coerceAtLeast(0f)
        applyPull()
    }

    /**
     * 松手。**只看位移**：过阈值就刷，没过就弹回。
     *
     * 参数留着不删（调用方传了当前时间），是为了以后真要接速度时不用改签名 —— 但现在不用。
     */
    @Suppress("UNUSED_PARAMETER")
    fun release(nowMs: Long): Boolean = armed

    /** 收工：槽弹回 0 之后调用。 */
    fun reset() {
        pull = 0f
        raw = 0f
    }

    private fun applyPull() {
        val content = raw * dragMultiplier
        pull = if (content <= triggerPx) {
            content
        } else {
            (triggerPx + (content - triggerPx) * rubber).coerceAtMost(triggerPx * cap)
        }
    }

    companion object {
        /** M3 `PullToRefreshDefaults.DragMultiplier`：手指 2px = 内容 1px。 */
        const val DEFAULT_DRAG_MULTIPLIER = 0.5f

        /** 过阈值后 0.32：「拉不动了」是自然的收手信号。 */
        const val DEFAULT_RUBBER = 0.32f

        /** 最多拉到阈值的 1.6 倍。 */
        const val DEFAULT_CAP = 1.6f

        /** 原始位移上限：防一次乱甩把 raw 顶到几万像素。 */
        private const val MAX_RAW_PX = 4000f
    }
}
