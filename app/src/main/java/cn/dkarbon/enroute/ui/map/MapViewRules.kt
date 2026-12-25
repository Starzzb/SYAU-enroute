package cn.dkarbon.enroute.ui.map

import cn.dkarbon.enroute.data.map.MapFeature
import cn.dkarbon.enroute.data.map.MapTransform
import kotlin.math.abs
import kotlin.math.sign

/**
 * 地图视图的**纯规则**（票 18）：淡出曲线、可拖边界、回弹衰减、锚点缩放。
 *
 * 抽成纯函数的原因：这四条都是「调一个数字就变一个手感」的东西，
 * 埋在 Compose 里只能靠反复上真机试；抽出来就能用单测把边界钉死
 * （例如「3.0× 时位图不透明度必须正好 0」「拖过头只允许衰减 35%」）。
 */
internal object MapViewRules {

    const val MIN_ZOOM = 1f
    const val MAX_ZOOM = 8f

    /** 位图开始淡出的缩放（此后线性降到 0） */
    const val FADE_START = 2.2f

    /** 位图完全消失的缩放（此后**根本不画**，不留半透明层） */
    const val FADE_END = 3.0f

    /** 拖过边界后的衰减系数（rubber band） */
    const val OVERDRAG_DECAY = 0.35f

    /** 松手回弹时长（ms）；票面要求 180–220 */
    const val SNAP_BACK_MS = 200

    /**
     * B 模式底图的不透明度。
     *
     * **线性**：`2.2×` 之前恒 1.0，`2.2×→3.0×` 从 1.0 线性降到 0.0，`3.0×` 之后恒 0。
     *
     * 为什么要线性而不是阶跃：以前是 `if (zoom > 2.5f) 0.35f`，一过 2.5× 直接砸到 0.35 ——
     * 半透明位图压在纸白底上就是主人说的那层「灰色模糊遮罩」，而且是突变，很跳。
     */
    fun bitmapAlpha(zoom: Float): Float = when {
        zoom <= FADE_START -> 1f
        zoom >= FADE_END -> 0f
        else -> ((FADE_END - zoom) / (FADE_END - FADE_START)).coerceIn(0f, 1f)
    }

    /**
     * 位图淡到一半以下时，矢量层必须**自己上色**（A 模式配色）。
     *
     * 否则位图一淡，矢量只剩 `style.fillAlpha`（真数据是 3%）的填充 —— 地图会变成灰白线框。
     */
    fun vectorTakesOver(bitmapAlpha: Float): Boolean = bitmapAlpha < 0.5f

    /**
     * 单轴可拖范围（正数，单位 px）。
     *
     * 两段构成：
     * 1. `(缩放后内容长度 − 画布长度) / 2` —— 能把内容边缘拖到画布边缘（旧公式 `cw*(zoom-1)/2`
     *    只在「内容正好铺满画布」时才对，而 `fit()` 是留边居中的）；
     * 2. `+ margin` —— **视野余量（pan padding / overscroll margin）**：
     *    允许把内容边缘**拖过**画布边缘这么远。没有它，四角地块永远只能贴屏幕边，
     *    而角落恰恰是最难看清、最难点的位置（主人 2026-11-14 的建议，标准地图做法）。
     */
    fun panLimit(contentLength: Float, canvasLength: Float, margin: Float = 0f): Float =
        ((contentLength - canvasLength) / 2f).coerceAtLeast(0f) + margin.coerceAtLeast(0f)

    // ── 点击判定（票 18 复测：双击不许顺带选中地块）──────────────

    /** 位移超过这个值（dp）就算拖动，不触发选中 */
    const val TAP_SLOP_DP = 8f

    /** 双击等待窗口（ms）：抬手后这么久之内没有第二次按下，才算单击 */
    const val DOUBLE_TAP_MS = 300L

    /** 双击两下之间允许的最大距离（dp）：超出就是不相关的两次点击 */
    const val DOUBLE_TAP_SLOP_DP = 40f

    /**
     * 这次手势算不算「点击」（而不是拖动/缩放）。
     *
     * 单指 + 总位移小于阈值才算 —— 拖动 450px 之后**绝不能**触发选中。
     */
    fun isTap(maxPointers: Int, movedScreen: Float, slopScreen: Float): Boolean =
        maxPointers <= 1 && movedScreen <= slopScreen

    /**
     * 是不是这一串的第二下（双击）。
     *
     * @param nowMs 本次抬手时刻
     * @param lastTapMs 上一次单击候选的时刻（0 = 没有）
     * @param dx/dy 两次落点的差
     */
    fun isDoubleTap(
        nowMs: Long,
        lastTapMs: Long,
        dx: Float,
        dy: Float,
        slopScreen: Float,
    ): Boolean {
        if (lastTapMs <= 0L) return false
        if (nowMs - lastTapMs > DOUBLE_TAP_MS) return false
        return kotlin.math.hypot(dx.toDouble(), dy.toDouble()) <= slopScreen
    }

    /** 视野余量：画布长度的 35%（能把边角地块拖到视野中部偏外，又不至于拖出一大片空） */
    const val VIEW_MARGIN_RATIO = 0.35f

    fun viewMargin(canvasLength: Float): Float = canvasLength * VIEW_MARGIN_RATIO

    /**
     * 越界衰减：超出 [limit] 的部分只保留 [decay]（默认 35%）。
     *
     * 手感上表现为「能拉出去一点，但明显拽不动」，松手再弹回边界。
     */
    fun applyOverdrag(value: Float, limit: Float, decay: Float = OVERDRAG_DECAY): Float {
        if (limit <= 0f) return value * decay
        val over = abs(value) - limit
        if (over <= 0f) return value
        return sign(value) * (limit + over * decay)
    }

    /**
     * 松手后应该回到的位置（夹到边界内）。
     *
     * ⚠️ 只该在**所有手指抬起之后**调用一次（见 [snapBackTarget] 的调用点约定）：
     * 以前用「停手 140ms」近似手势结束，手指拖着不动就会被误判成结束 → 画面被拉回，
     * 主人报的「能移动但会回弹」就是这个。
     */
    fun clampToBounds(value: Float, limit: Float): Float =
        if (limit <= 0f) 0f else value.coerceIn(-limit, limit)

    /** 回弹目标 = 夹到边界；单列出来是为了让「回弹只在手势结束时」这条契约有名字 */
    fun snapBackTarget(pan: Float, limit: Float): Float = clampToBounds(pan, limit)

    /**
     * 以屏幕上的某一点为锚点缩放后，新的平移量。
     *
     * `pan' = anchor - (anchor - pan) * k`
     *
     * @param anchor 锚点相对**画布中心**的偏移（双击/双指质心 − 画布中心）
     * @param pan 当前平移
     * @param k 缩放比（新 zoom / 旧 zoom）
     */
    fun panAfterZoomAt(anchor: Float, pan: Float, k: Float): Float = anchor - (anchor - pan) * k

    /**
     * 一次手指拖动（或甩动/动画步进）增量后的新 pan。
     *
     * 2026-12-24 真机问题「放大后移动无法移动甚至反向移动」的核心修复：
     * 旧代码先 `panX = panAfterZoomAt(...) + pan.x` 再对**总和**调 [applyOverdrag]，
     * 且缩放锚点补偿项 `panAfterZoomAt(ax, pan, k)` 在大 pan（比如已平移 1500px 后捏合）会一次产生
     * `-(k-1)*pan` 的巨额跳动，瞬间冲出边界上千像素；越界后每次拖动都对「已经膨胀的 pan」
     * 再做一次 `limit + over*0.35` 指数压缩（而非对**手指增量**施阻尼），导致：
     *   ① 画面瞬间被压缩拉回边界内侧，看起来像「反向飞走」；
     *   ② 在 `limit` 边界上往回拖，每帧 `pan` 先加负增量、再把超出部分压到 0.35，而在边界内侧
     *      同向继续推时 `applyOverdrag` 又按 `limit<=0` 把整个 `value` 乘 0.35（`limit<=0` 分支
     *      连界内位移都吃掉 65%）。
     * 正确模型（标准地图 rubber-band）：**只对单轴增量 step 在越界区施阻尼，界内增量 1:1 跟手**。
     */
    fun panByDelta(pan: Float, delta: Float, limit: Float, decay: Float = OVERDRAG_DECAY): Float {
        if (limit <= 0f) {
            // 无界可拖（如未放大）：只允许余量内的阻尼移动，增量本身按 decay 衰减，绝不吃掉已有合法位移
            return applyOverdrag(pan + delta * decay, limit, decay)
        }
        val next = pan + delta
        // 已经在外推区、且继续往外推：越界部分只按 decay 推进（不是把累计总越界再乘 0.35 反复压缩）
        if (abs(next) > limit && (abs(pan) >= limit || abs(next) > abs(pan)) && sign(next) == sign(delta)) {
            return pan + delta * decay
        }
        // 往回往界内拖：越界量 1:1 收回（立刻有跟手反馈），回到界内后正常 1:1
        return next.coerceIn(-limit * 1.8f, limit * 1.8f)
    }

    /** 当前越界时的松手回弹目标：越界部分超出上限 1.35 倍也夹回 1.35，再弹回 limit，避免长距离猛缩 */
    fun rubberCap(pan: Float, limit: Float): Float =
        if (limit <= 0f) pan.coerceIn(-40f, 40f) else pan.coerceIn(-limit * 1.35f, limit * 1.35f)

    /** 速度采样只取**最后一小段窗口**（最近 100ms），否则慢推前摇会把速度算低或算反 */
    const val FLING_SAMPLE_WINDOW_MS = 100L

    /**
     * 从 (时间戳, 坐标) 样本计算甩动初速度（px/s）。
     * 只取距最后样本 ≤[windowMs] 的点；末段方向反转时以最后一段方向为准。
     */
    fun velocityFromSamples(samples: List<Pair<Long, Float>>, windowMs: Long = FLING_SAMPLE_WINDOW_MS): Float {
        if (samples.size < 2) return 0f
        val last = samples.last()
        val recent = samples.filter { last.first - it.first <= windowMs }
        if (recent.size < 2) return 0f
        val dtMs = last.first - recent.first().first
        if (dtMs <= 0L) return 0f
        val vx = (last.second - recent.first().second) * 1000f / dtMs
        val prev = recent[recent.size - 2]
        val lastVx = if (last.first > prev.first) (last.second - prev.second) * 1000f / (last.first - prev.first) else vx
        return if (vx * lastVx < 0f) lastVx else vx
    }

    data class PointerSample(val id: Long, val uptimeMs: Long, val x: Float, val y: Float)

    /**
     * 手势输入的纯状态归约器（不依赖 Compose，单测可直接喂多指按下/移动/抬手序列）。
     *
     * 修掉的真机坑：
     * 1. 两根手指抬起一根时，质心从「双指中点」跳到「剩下一根手指的位置」，产生巨额假平移（看似画面反向飞走）；
     *    这里在**指针集合变化的那一帧只重设基准，不产生位移**。
     * 2. 双指变单指后速度历史里混着另一只手指的坐标，松手算出反向/爆表速度 → 松手后往反方向猛飞；
     *    这里在指针数变化时**清空速度样本**，只对同一根手指连续采样。
     * 3. 慢推久停后残余初速度乱飞：只保留最近 [FLING_SAMPLE_WINDOW_MS] 的速度样本。
     */
    class GestureTracker {
        private var lastIds: Set<Long>? = null
        private var lastCentroidX: Float = 0f
        private var lastCentroidY: Float = 0f
        private var lastDistance: Float = 0f

        var maxPointers: Int = 0
            private set
        var movedPx: Float = 0f
            private set
        private val trackSamplesX = ArrayList<Pair<Long, Float>>()
        private val trackSamplesY = ArrayList<Pair<Long, Float>>()
        private var singleTrackId: Long? = null

        data class Step(
            val dx: Float,
            val dy: Float,
            val zoomFactor: Float,
            val centroidX: Float,
            val centroidY: Float,
            val countChanged: Boolean,
            val totalMoved: Float,
            val maxPointers: Int,
        )

        fun reset() {
            lastIds = null
            lastCentroidX = 0f
            lastCentroidY = 0f
            lastDistance = 0f
            maxPointers = 0
            movedPx = 0f
            trackSamplesX.clear()
            trackSamplesY.clear()
            singleTrackId = null
        }

        fun onPointers(pointers: List<PointerSample>): Step? {
            if (pointers.isEmpty()) return null
            val ids = pointers.map { it.id }.toSet()
            if (ids.size > maxPointers) maxPointers = ids.size
            var cx = 0f; var cy = 0f
            pointers.forEach { cx += it.x; cy += it.y }
            cx /= pointers.size; cy /= pointers.size
            val dist = if (pointers.size >= 2) {
                kotlin.math.hypot((pointers[0].x - pointers[1].x).toDouble(), (pointers[0].y - pointers[1].y).toDouble()).toFloat()
            } else 0f

            val countChanged = lastIds != ids
            val dx: Float
            val dy: Float
            val zf: Float
            if (countChanged) {
                dx = 0f; dy = 0f; zf = 1f
                trackSamplesX.clear()
                trackSamplesY.clear()
            } else {
                dx = cx - lastCentroidX
                dy = cy - lastCentroidY
                zf = if (lastDistance > 1f && dist > 1f) dist / lastDistance else 1f
                movedPx += kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
            }
            lastIds = ids
            lastCentroidX = cx
            lastCentroidY = cy
            if (dist > 1f) lastDistance = dist

            if (pointers.size == 1) {
                val p = pointers[0]
                if (singleTrackId != p.id) {
                    trackSamplesX.clear()
                    trackSamplesY.clear()
                    singleTrackId = p.id
                }
                trackSamplesX.add(p.uptimeMs to p.x)
                trackSamplesY.add(p.uptimeMs to p.y)
                val cutoff = p.uptimeMs - FLING_SAMPLE_WINDOW_MS
                while (trackSamplesX.size > 2 && trackSamplesX.first().first < cutoff) trackSamplesX.removeAt(0)
                while (trackSamplesY.size > 2 && trackSamplesY.first().first < cutoff) trackSamplesY.removeAt(0)
            } else {
                trackSamplesX.clear()
                trackSamplesY.clear()
                singleTrackId = null
            }
            return Step(dx, dy, zf, cx, cy, countChanged, movedPx, maxPointers)
        }

        fun releaseVelocity(): Pair<Float, Float> {
            if (trackSamplesX.size < 2 || trackSamplesY.size < 2) return 0f to 0f
            return velocityFromSamples(trackSamplesX) to velocityFromSamples(trackSamplesY)
        }
    }

    // ── 双击锚定缩放（票 23 ①）──────────────────────────────
    //
    // 主人原话：「放大默认还是中心放大」。双击以前就是 `zoom *= 2` —— 以**画布中心**为不动点，
    // 手指点哪儿完全没参与计算，所以看起来永远朝中间涨。
    // 现在与捏合同一个模型：以**点击点**为不动点，`panAfterZoomAt` 保证那一点下的内容不动。

    /** 一次「缩放 + 平移」的结果（纯值，方便单测） */
    data class ZoomPan(val zoom: Float, val panX: Float, val panY: Float)

    /**
     * 双击放大：以 ([tapX], [tapY]) 为不动点放大 [factor] 倍。
     *
     * @param tapX/tapY 点击点在**画布坐标系**里的位置（左上角为 0）
     * @param canvasW/canvasH 画布尺寸（`pan` 与变换都以画布中心为原点，所以要减半）
     */
    fun doubleTapZoom(
        zoom: Float,
        panX: Float,
        panY: Float,
        tapX: Float,
        tapY: Float,
        canvasW: Float,
        canvasH: Float,
        factor: Float = 2f,
    ): ZoomPan {
        val newZoom = (zoom * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        val k = newZoom / zoom
        val ax = tapX - canvasW / 2f
        val ay = tapY - canvasH / 2f
        return ZoomPan(newZoom, panAfterZoomAt(ax, panX, k), panAfterZoomAt(ay, panY, k))
    }

    // ── 惯性甩动（票 23 ②）──────────────────────────────────
    //
    // 主人原话：「松手就停，别扭」。这里只做**线性减速 + 边界阻尼**，不做弹簧物理：
    //   · 每帧乘 [FLING_FRICTION_PER_FRAME]（0.85），等价于连续衰减 `0.85^(dt/16.67ms)`；
    //   · 速度低于 [FLING_MIN_SPEED_DP_S] 直接不滑 —— 否则轻推会变成「漂移」；
    //   · 最多滑 [FLING_MAX_MS]，到点必停（票面要求 1.2 秒内停住）；
    //   · 越界时用 [applyOverdrag] 施阻尼（会自己回弹，见 `snapBack`）。

    /** 低于这个速度（dp/s）不启动惯性 —— 轻推就停，不漂移 */
    const val FLING_MIN_SPEED_DP_S = 100f

    /** 惯性最长时长（ms）—— 票面要求 1.2 秒内必须停住 */
    const val FLING_MAX_MS = 1200L

    /** 每帧速度衰减（≈60fps 下的摩擦系数） */
    const val FLING_FRICTION_PER_FRAME = 0.85f

    /** 60fps 一帧的毫秒数（连续衰减换算用） */
    const val FRAME_MS = 16.6667f

    /**
     * 一帧（[dtMs] 毫秒）之后速度剩多少。
     *
     * 用连续形式（`0.85^(dt/16.67)`）而不是「每帧死乘 0.85」：
     * 掉帧时滑行距离才不会突然变短，手感才稳。
     */
    fun flingDecay(dtMs: Float): Float {
        if (dtMs <= 0f) return 1f
        return java.lang.Math.pow(FLING_FRICTION_PER_FRAME.toDouble(), (dtMs / FRAME_MS).toDouble()).toFloat()
    }

    /** 够不够快、值得滑一段（不满足就直接停） */
    fun shouldFling(speedPxPerSec: Float, minPxPerSec: Float): Boolean =
        speedPxPerSec.isFinite() && speedPxPerSec >= minPxPerSec

    /**
     * 一帧位移并施边界阻尼。
     *
     * @return 新 pan；越界部分按 [OVERDRAG_DECAY] 衰减（松手后 `snapBack` 会带回边界）
     */
    fun flingStep(pan: Float, velocityPxPerSec: Float, dtMs: Float, limit: Float): Float =
        rubberCap(panByDelta(pan, velocityPxPerSec * dtMs / 1000f, limit), limit)

    /**
     * 矢量层上色：`要素 color` → `层 fill` → 按 `colorGroup` 兜底。
     *
     * 真数据每条要素自带 `#RRGGBB`（矢量化时聚出来的色组），
     * 所以绝大多数情况走第一档；缺色时才用色组号映射到一组固定色。
     */
    fun vectorFillHex(feature: MapFeature, layerFill: String): String {
        if (feature.color.isNotBlank()) return feature.color
        if (layerFill.isNotBlank()) return layerFill
        return groupFallbackHex(feature.colorGroup)
    }

    /** `colorGroup`（1..12）→ 兜底色；未知返回空串（交给调用方的主题色） */
    fun groupFallbackHex(group: Int): String = when (group) {
        1 -> "#8DAB87"
        2 -> "#C9A66B"
        3 -> "#8FB8CC"
        4 -> "#B5A28C"
        5 -> "#9CB380"
        6 -> "#D6B98C"
        7 -> "#A9B7C6"
        8 -> "#C4A48A"
        9 -> "#9FB1A0"
        10 -> "#BFAF9A"
        11 -> "#8DAB87"
        12 -> "#A8A29A"
        else -> ""
    }

    // ── 顶部控件按需显示 + 选中后框选要素 ──────────────────────

    /** 最后一次地图手势后这么久（ms）无操作 → 顶部控件淡出 */
    const val CONTROLS_IDLE_MS = 2500L

    /** 顶部控件淡入/淡出时长（ms） */
    const val CONTROLS_FADE_MS = 150

    /** 选中要素后，把它框到可视区上半部分的动画时长（ms） */
    const val FRAME_ANIM_MS = 300

    /** 框选后要素中心的目标位置：画布高度的这个比例（上半部分，给底部面板让路） */
    const val FRAME_TARGET_Y_RATIO = 0.30f

    /** 要素屏高低于画布高度这个比例才放大（太小的地块缩在图上根本看不见） */
    const val FRAME_MIN_FEATURE_H_RATIO = 0.16f

    /** 一次「框选要素」的目标值（zoom + pan，纯值，界面负责动画） */
    data class FramePlan(val zoom: Float, val panX: Float, val panY: Float)

    /**
     * 选中要素后应去到的 zoom / pan：把要素中心放到画布 `targetYRatio` 处，并保证它
     * 至少占画布高度 `minFeatureHRatio`（太小就放大）。`pan` 全按「锚点缩放后平移」推，
     * 与捏合 / 双击共用 [panAfterZoomAt]，越界由调用方用 [clampToBounds] 收。
     */
    fun frameFeature(
        zoom: Float,
        panX: Float,
        panY: Float,
        transform: MapTransform,
        bounds: DoubleArray,
        canvasW: Float,
        canvasH: Float,
        targetYRatio: Float = FRAME_TARGET_Y_RATIO,
        minFeatureHRatio: Float = FRAME_MIN_FEATURE_H_RATIO,
    ): FramePlan {
        if (bounds.size < 4 || canvasW <= 0f || canvasH <= 0f) return FramePlan(zoom, panX, panY)
        val fx = (bounds[0] + bounds[2]) / 2.0
        val fy = (bounds[1] + bounds[3]) / 2.0
        val sx = transform.screenX(fx)
        val sy = transform.screenY(fy)
        val featureH = abs(transform.screenY(bounds[1]) - transform.screenY(bounds[3]))
        val wantH = canvasH * minFeatureHRatio
        val z2 = if (featureH > 0f && featureH < wantH) {
            (zoom * (wantH / featureH)).coerceIn(MIN_ZOOM, MAX_ZOOM)
        } else {
            zoom
        }
        val k = z2 / zoom
        // 以要素中心为锚点缩放：中心不动，再把中心平移到目标点
        val ax = sx - canvasW / 2f
        val ay = sy - canvasH / 2f
        val pX = panAfterZoomAt(ax, panX, k) + (canvasW / 2f - sx)
        val pY = panAfterZoomAt(ay, panY, k) + (canvasH * targetYRatio - sy)
        return FramePlan(z2, pX, pY)
    }
}
