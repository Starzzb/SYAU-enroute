package cn.dkarbon.enroute.ui.feed

/**
 * 下拉刷新手势的判定器（2026-12-06 第二版，主人：要 QQ 那种跟手感，别用强阻尼）。
 *
 * ## 第一版错在哪
 *
 * 第一版为了防误触发，加了「阻尼 0.62 + 生长限速 0.32px/ms + 驻留 280ms」三道关。
 * 限速是按「毫秒」给的，可正常拖动的速度本来就在 500–1500 px/s，**限速把正常手势也一起限了** ——
 * 手指走了 10px，内容才走 3px，这就是「不跟手」。误触防治不该建立在拖动过程上。
 *
 * ## 第二版怎么分
 *
 * 把手势拆成「过程」与「收手」两段，各用各的判据：
 *
 * | 段 | 归谁管 | 取值 |
 * |---|---|---|
 * | 拖动过程 | **跟手**：阈值内 1:1，过阈值橡皮筋 | [follow] = 1.0，[rubber] = 0.32 |
 * | 收手意图 | **松手那一刻的速度** | [maxReleasePxPerS] = 1400 px/s |
 * | 兜底 | 过线后最少停留 | [armDwellMs] = 120 ms |
 *
 * 关键的一条：**fling 的定义就是「松手时手指还在飞快移动」**。慢慢拉的人松手前必然减速到接近 0，
 * 甩出去的人松手时速递还在几千 px/s。所以判「松手速度」既不影响过程手感，又能干净地分开
 * 「有意的下拉」与「滑着玩」。
 *
 * ## 为什么阈值是可拉满的内容位移，不是手指位移
 *
 * [triggerPx] 量的是**内容位移**（也就是槽高），不是手指走过的距离。这样「拉满」在视觉上永远是
 * 同一个高度（[follow] 变了也不用重调阈值），与 SwipeRefreshLayout 的 `mTotalDragDistance` 同口径。
 * 行业常见 60–80dp：SwipeRefreshLayout 64dp，Material3 80dp，iOS UIRefreshControl 约 60pt。
 */
internal class PullTracker(
    /** 死区：手指前这么多像素内容一像素不动，吸收「点一下蹭到」。真机触摸本身已有 8dp 的 touchSlop。 */
    val deadPx: Float,
    /** 阈值：**内容位移**（槽高）到这里才算拉满。 */
    val triggerPx: Float,
    /** 阈值内的跟手比例。1.0 = 内容与手指 1:1；SwipeRefreshLayout 用 0.5。 */
    private val follow: Float = DEFAULT_FOLLOW,
    /** 过阈值后的橡皮筋系数：手指再走 1px，内容只走这么多。 */
    private val rubber: Float = DEFAULT_RUBBER,
    /** 最大拉伸：内容最多能拉到 `triggerPx × cap`，硬顶。 */
    private val cap: Float = DEFAULT_CAP,
    /** 过线后最少停留多久松手才算数。 */
    private val armDwellMs: Long = DEFAULT_ARM_DWELL_MS,
    /** 松手速度上限（px/s）：超过就判为 fling，弹回不刷。 */
    private val maxReleasePxPerS: Float = DEFAULT_MAX_RELEASE_PX_PER_S,
) {
    init {
        require(deadPx >= 0f) { "死区不能为负" }
        require(triggerPx > 0f) { "阈值必须为正" }
        require(follow > 0f && follow <= 1f) { "跟手比例必须在 (0,1]" }
        require(rubber > 0f && rubber <= 1f) { "橡皮筋必须在 (0,1]" }
        require(cap >= 1f) { "最大拉伸不能小于 1" }
        require(armDwellMs >= 0L) { "驻留不能为负" }
        require(maxReleasePxPerS > 0f) { "松手速度上限必须为正" }
    }

    /** 内容当前位移（0 = 收起，[triggerPx] = 拉满）。画面上的槽高就是这个值。 */
    var pull: Float = 0f
        private set

    /** 手指累计下滑的原始位移（不含回推），只用来算 [pastDead]。 */
    var raw: Float = 0f
        private set

    /** 内容是否已经到阈值（决定指示器说什么、笔尖落不落）。**不代表松手一定会刷**。 */
    var armed: Boolean = false
        private set

    /** 最后一次采到的松手速度（px/s），给界面做诊断用。 */
    var releaseVelocity: Float = 0f
        private set

    private var lastAtMs: Long = 0L
    private var aboveSinceMs: Long = -1L
    private var velocity: Float = 0f

    /**
     * 手指又下滑了 [dy] 像素（dy > 0）。[nowMs] 用单调时钟（`System.nanoTime() / 1_000_000`）。
     *
     * 这里只管「内容跟不跟手」，不做任何防误触的事 —— 那是 [release] 的活。
     */
    fun feed(dy: Float, nowMs: Long) {
        if (dy <= 0f) return
        val dt = if (lastAtMs == 0L) 16L else (nowMs - lastAtMs).coerceIn(1L, MAX_DT_MS)
        lastAtMs = nowMs
        // 速度用指数平滑：单帧抖动不至于把判定带偏，又足够贴近「松手那一刻」
        val inst = dy / dt * 1000f
        velocity = if (velocity == 0f) inst else velocity * VELOCITY_KEEP + inst * (1f - VELOCITY_KEEP)

        raw = (raw + dy).coerceAtMost(MAX_RAW_PX)
        applyPull(nowMs)
    }

    /** 手指往回推了 [dy] 像素（dy > 0）。回推也 1:1，不然「拉过头再收回来」会不跟手。 */
    fun retract(dy: Float) {
        if (dy <= 0f) return
        raw = (raw - dy).coerceAtLeast(0f)
        velocity = 0f
        applyPull(lastAtMs)
    }

    /** 越过死区了吗（决定槽要不要露出来）。 */
    fun pastDead(): Boolean = raw > deadPx

    /**
     * 松手。返回 true 表示这一下是有意的下拉刷新。
     *
     * 三条同时成立才算数：内容到阈值、在阈值上停够 [armDwellMs]、松手速度不超过 [maxReleasePxPerS]。
     *
     * 速度**就是最后一次 [feed] 量到的那个值**，不按「离上次移动多久」衰减。
     * 原因（2026-12-06 真机踩到）：调用方是在最后一次滑动事件后 ~120ms 才调这里（等手势收尾），
     * 曾经按「静止超过 90ms 速度归零」处理，结果每次松手速度都被清零 —— fling 判定完全失效，
     * 真机上一甩 1000px 照样刷新。手势有没有停，本来就由调用方的取消防抖保证了，这里不必再判一次。
     */
    fun release(nowMs: Long): Boolean {
        releaseVelocity = velocity
        updateArmed(nowMs)
        return armed
    }

    /** 收工：槽弹回 0 之后调用，把内部状态清干净。 */
    fun reset() {
        pull = 0f
        raw = 0f
        armed = false
        velocity = 0f
        releaseVelocity = 0f
        lastAtMs = 0L
        aboveSinceMs = -1L
    }

    private fun applyPull(nowMs: Long) {
        val x = raw - deadPx
        if (x <= 0f) {
            pull = 0f
            armed = false
            aboveSinceMs = -1L
            return
        }
        val content = x * follow
        pull = if (content <= triggerPx) {
            content
        } else {
            (triggerPx + (content - triggerPx) * rubber).coerceAtMost(triggerPx * cap)
        }
        updateArmed(nowMs)
    }

    private fun updateArmed(nowMs: Long) {
        if (pull < triggerPx) {
            aboveSinceMs = -1L
            armed = false
            return
        }
        if (aboveSinceMs < 0L) aboveSinceMs = nowMs
        armed = nowMs - aboveSinceMs >= armDwellMs && velocity <= maxReleasePxPerS
    }

    companion object {
        /** 阈值内 1:1 跟手（主人的第一诉求：内容要跟着手指走）。 */
        const val DEFAULT_FOLLOW = 1.0f

        /** 过阈值后 0.32：手指再走 1px 内容只走 0.32px，「拉不动了」就是自然的收手信号。 */
        const val DEFAULT_RUBBER = 0.32f

        /** 最多拉到阈值的 1.6 倍。 */
        const val DEFAULT_CAP = 1.6f

        /** 过线后 120ms：挡掉「甩过去正好在线上停了一瞬」的巧合。 */
        const val DEFAULT_ARM_DWELL_MS = 120L

        /** 松手速度上限 1400 px/s（3 密度下约 467 dp/s）。慢慢拉的人松手前都在这个值以下。 */
        const val DEFAULT_MAX_RELEASE_PX_PER_S = 1400f

        /** 速度指数平滑的保留系数。 */
        private const val VELOCITY_KEEP = 0.55f

        /** 单帧时间上限：帧间隔异常大（卡顿、切后台）时别把速度算成 0 或无穷。 */
        private const val MAX_DT_MS = 48L

        /** 原始位移上限：防一次乱甩把 raw 顶到几万像素。 */
        private const val MAX_RAW_PX = 4000f
    }
}
