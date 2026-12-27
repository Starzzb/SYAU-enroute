package cn.dkarbon.enroute.ui.common

import kotlin.math.cos
import kotlin.math.sin

/**
 * 四维超立方体（tesseract）的**旋转 + 投影**，纯数学。
 *
 * ## 为什么单独一个文件
 * 课表背景（`MathBackdrop`）与「关于」页背景都用它；而"四维旋转到底转得对不对"这件事
 * **不能靠眼睛判断** —— 所以要能在 JVM 单测里跑：这个文件不 import 任何 Compose / Android 类，
 * 顶点与棱都在预分配数组里算，没有对象分配（每帧调用也不会产生垃圾）。
 *
 * ## 六平面旋转（不是 2D 自转）
 * 四维里刚体旋转是**在一个平面内的转动**，共有 6 个坐标平面：
 *
 * ```
 * XY   XZ   XW   YZ   YW   ZW
 * ```
 *
 * 只有绕 **XW / YW / ZW** 转，顶点才会在 `w` 方向上移动；`w` 一动，
 * 4D→3D 的透视除法 `k = 1/(D - w)` 就变了 —— 视觉上就是**内层小立方体涨大穿出外层、
 * 外层缩回变小**。这就是主人要的「转换」，2D 自转永远做不出来（2D 转只是整个图形在转圈）。
 *
 * ## 速度为什么这么配（2026-11-30 改：整数圈）
 * 旧配法每对基速 1.00 / 0.62 / 0.38 圈、对内偏移 ±0.04 —— 只有 XY 是整数圈，其余五个平面在周期末
 * 残留 0.42 / 0.54 / 0.50 / 0.30 / 0.04 圈，相位从 1 归零时四条轴的角度瞬间跳变，这就是「最后阶段突兀跳回开头」。
 * 现在 **六个平面全取整数圈**：angle(1) = angle(0) + 2πk，六个平面同时回到起点，接缝处连续。
 * 四维里的"等斜（isoclinic）"配对 —— `(XY,ZW)`、`(XZ,YW)`、`(XW,YZ)` 三对：
 * 同一对的两个角度**相近**时图形饱满；**对内差 1 整圈**时那一对会发生内外交换。
 * 这里只让 XY/ZW 这一对差 1（交换仍然发生，但比旧配法慢、更稳），另两对同速 —— 画面更像"在呼吸"而不是"在翻腾"。
 * 单测 `六个平面都转整数圈且等斜对内不同速` 与 `相位 0 与 1 处六个平面角度连续` 盯这一点。
 *
 * ## 周期
 * 一个周期 = [PHASE_CYCLE_SECONDS] 秒（对外约定 ≥20 秒：要"在变"，不是"在转"）。
 */
object Tesseract4D {

    /** 16 个顶点：4 个 bit 组合出 (±1,±1,±1,±1)；bit0=x bit1=y bit2=z bit3=w */
    const val VERTEX_COUNT = 16

    /** 32 条棱：每个顶点沿每个方向连一条 */
    const val EDGE_COUNT = 32

    /** 6 个坐标平面 */
    const val PLANES = 6

    /** 平面下标（别用魔法数字，单测里读起来也清楚） */
    const val XY = 0
    const val XZ = 1
    const val XW = 2
    const val YZ = 3
    const val YW = 4
    const val ZW = 5

    /**
     * 每个平面在一个周期里转多少圈。
     *
     * 下标顺序与 [XY]…[ZW] 一致。数值见类注释「速度为什么这么配」。
     */
    val TURNS_PER_CYCLE = floatArrayOf(
        2f,      // XY ┐ 等斜对 A：差 1 圈 → 内外交换靠这一对
        1f,      // XZ ┐ 等斜对 B：同速，不交换
        1f,      // XW ┐ 等斜对 C：同速，不交换
        1f,      // YZ ┘
        1f,      // YW ┘
        3f,      // ZW ┘
    )

    /** 6 个平面的**初始**相位（避免 t=0 时正好是个对称姿态，那样开头几秒会显得"卡住"） */
    val PHASE_OFFSET = floatArrayOf(0.18f, 0.44f, 0.71f, 0.29f, 0.86f, 0.05f)

    /** 4D→3D 的透视距离（太小会撕裂，太大看不出"四维感"） */
    const val W_DISTANCE = 2.6f

    /**
     * 正交投影的两个缩放系数（projectInto 的 ortho = true）。
     *
     * 0.52 是量出来的：透视档里 w 最大可到 ±1.94，1/(2.6-w) 落在 0.22 到 0.85，
     * 乘上 3D 相机后图形外接半径约 0.5 到 0.6 —— 正交档取 0.52 与原档观感尺寸相当，
     * 换档时不会突然缩一半或撑出界。
     */
    const val ORTHO_K4 = 0.52f
    const val ORTHO_K2 = 0.52f

    /** 正交档的深度一律同浓 */
    const val ORTHO_DEPTH = 0.5f

    /** 3D→2D 的相机角：**固定**。三维视角不能动，否则"是四维在转"就说不清了 */
    const val CAM_PITCH = 0.52f
    const val CAM_YAW = 0.36f

    /** 3D→2D 的透视距离与缩放 */
    const val Z_DISTANCE = 4.2f
    const val Z_SCALE = 1.9f

    /** 32 条棱摊平成 64 个 int：`[a0,b0,a1,b1,…]` */
    val EDGES: IntArray = buildList {
        for (a in 0 until VERTEX_COUNT) {
            for (bit in 0 until 4) {
                val b = a xor (1 shl bit)
                if (a < b) {
                    add(a)
                    add(b)
                }
            }
        }
    }.toIntArray()

    /**
     * 相位归一化：任意实数 → `[0,1)`。
     * 负值也要能折回（跨周期续算时可能出现负数，别让它算出负角度）。
     */
    fun normalizePhase(t: Float): Float {
        if (t.isNaN() || t.isInfinite()) return 0f
        val m = t % 1f
        return if (m < 0f) m + 1f else m
    }

    /** `t`（0..1 相位）→ 6 个平面角（弧度），写进 [out]（长度 ≥ [PLANES]） */
    fun anglesInto(out: FloatArray, t: Float) {
        val p = normalizePhase(t)
        for (i in 0 until PLANES) {
            out[i] = (PHASE_OFFSET[i] + TURNS_PER_CYCLE[i] * p) * TWO_PI
        }
    }

    /**
     * 把一个四维点按 6 个平面依次转动，结果写进 `out[0..3]`（x,y,z,w）。
     *
     * 顺序固定（XY→XZ→XW→YZ→YW→ZW）：旋转不可交换，但**固定顺序**就等价于一个确定的
     * 旋转矩阵，单测的正交性就是对这个矩阵验的。
     */
    fun rotateInto(out: FloatArray, x0: Float, y0: Float, z0: Float, w0: Float, angles: FloatArray) {
        var x = x0
        var y = y0
        var z = z0
        var w = w0

        var c = cos(angles[XY]); var s = sin(angles[XY])
        var t = x * c - y * s; y = x * s + y * c; x = t

        c = cos(angles[XZ]); s = sin(angles[XZ])
        t = x * c - z * s; z = x * s + z * c; x = t

        c = cos(angles[XW]); s = sin(angles[XW])
        t = x * c - w * s; w = x * s + w * c; x = t

        c = cos(angles[YZ]); s = sin(angles[YZ])
        t = y * c - z * s; z = y * s + z * c; y = t

        c = cos(angles[YW]); s = sin(angles[YW])
        t = y * c - w * s; w = y * s + w * c; y = t

        c = cos(angles[ZW]); s = sin(angles[ZW])
        t = z * c - w * s; w = z * s + w * c; z = t

        out[0] = x; out[1] = y; out[2] = z; out[3] = w
    }

    /**
     * 16 个顶点：4D 旋转 → w 透视 → 固定 3D 相机 → z 透视 → 屏幕坐标。
     *
     * @param xy 输出，长度 ≥ 32：`[x0,y0,x1,y1,…]`（屏幕像素）
     * @param depth 输出，长度 ≥ 16：透视因子，越大越"近"（画线时用来做近实远虚）
     * @param angleScratch 长度 ≥ 4 的临时缓冲（避免内部 new）
     */
    fun projectInto(
        xy: FloatArray,
        depth: FloatArray,
        angleScratch: FloatArray,
        angles: FloatArray,
        cx: Float,
        cy: Float,
        radius: Float,
        /** true = 正交投影（Schlegel 图）：不做透视除法，里外两个立方体一样大 */
        ortho: Boolean = false,
        /** 3D 相机俯仰角（默认沿用常量 CAM_PITCH；陀螺仪档由传感器传入） */
        camPitch: Float = CAM_PITCH,
        /** 3D 相机偏航角（默认沿用常量 CAM_YAW；陀螺仪档由传感器传入） */
        camYaw: Float = CAM_YAW,
    ) {
        val cp = cos(camPitch)
        val sp = sin(camPitch)
        val cyaw = cos(camYaw)
        val syaw = sin(camYaw)

        for (i in 0 until VERTEX_COUNT) {
            val vx = if (i and 1 != 0) 1f else -1f
            val vy = if (i and 2 != 0) 1f else -1f
            val vz = if (i and 4 != 0) 1f else -1f
            val vw = if (i and 8 != 0) 1f else -1f

            rotateInto(angleScratch, vx, vy, vz, vw, angles)
            val x = angleScratch[0]
            val y = angleScratch[1]
            val z = angleScratch[2]
            val w = angleScratch[3]

            // ① 4D → 3D：w 做透视除法。w 越大 → k 越大 → 越"近"→ 内立方体涨出来
            // 正交投影时不做这个除法：w 再怎么变都不影响尺寸，画出来是
            // 「一个立方体套着另一个同样大的立方体」（Schlegel 图），四维关系最清楚的一档。
            val k4 = if (ortho) ORTHO_K4 else 1f / (W_DISTANCE - w)
            val x3 = x * k4
            val y3 = y * k4
            val z3 = z * k4

            // ② 固定 3D 相机（yaw 绕 y，pitch 绕 x）
            val xa = x3 * cyaw + z3 * syaw
            val za = -x3 * syaw + z3 * cyaw
            val ya = y3 * cp - za * sp
            val zb = y3 * sp + za * cp

            // ③ 3D → 2D：z 透视
            // 正交档 z 也不参与缩放；深度统一 0.5，线一律同浓（否则正交就白做了）
            val k2 = if (ortho) ORTHO_K2 else Z_SCALE / (Z_DISTANCE - zb)
            xy[i * 2] = cx + xa * k2 * radius
            xy[i * 2 + 1] = cy + ya * k2 * radius
            depth[i] = if (ortho) ORTHO_DEPTH else k2
        }
    }

    /**
     * 透视因子归一化到 0..1（近 = 1）。
     *
     * 上下界不是拍脑袋：顶点在 4D 里到原点的距离是 2（(±1,±1,±1,±1)），
     * 所以旋转后 |w| 最大可到 ~1.94（不是 1！），实测 `k2` 落在 0.354–0.592。
     * 这里留一点余量取 0.30–0.65。
     */
    fun depthNormalize(k2: Float): Float =
        ((k2 - 0.30f) / (0.65f - 0.30f)).coerceIn(0f, 1f)

    // ═══════════════════════════════════════════════════════════
    // 自驱速度（m31 轨道 E：关于页「速度不固定」）
    //
    // 以前的相位是 `elapsed / period` 的匀速直线 —— 看起来像电机在转。
    // 现在把相位当**积分量**：速度本身随两个低频正弦摆动，
    //     speed(t) = base · (1 + 0.55·sin(0.17 t) + 0.25·sin(0.53 t + 1.1))
    //     phase   += speed(t) · dt
    // 于是同一个 4D 姿态出现的时间间隔不再相等：加速一阵、松下来一阵，
    // 像有人用手拨了一下转盘。
    //
    // 三条口径（页面 / 原型 / 单测都要对得上，所以参数只写在这里）：
    //   · base = 1/26 圈每秒（平均 26 秒一圈，落在「一轮 20–30 秒」中段）；
    //   · 两个正弦的角频率 0.17 / 0.53 rad/s（周期 37.0 s / 11.9 s），
    //     慢的是主节拍、快的是加速段里的余韵，两者不同步 → 不会出现机械重复的两拍；
    //   · 初相 1.1 rad 让 t=0 时不是全速，避免进页面就冲。
    //
    // 实测（按 0.002 s 步长积 400 s、200 个起点取样）：倍数 0.20–1.80，
    // 一圈用时 18.7–30.3 s、均值 25.4 s，84% 的圈落在 20–30 s 内；
    // 「倍数 ≥1.6」持续 3.6–4.5 s（最快速那一段），「≤0.4」持续 3.5–4.5 s（最慢那一段）——
    // 快到能被看出来，又不会一闪而过。
    // ═══════════════════════════════════════════════════════════

    /** 基准角速度：**圈/秒**。1/26 ≈ 0.0385 → 平均 26 秒一个四维周期。 */
    const val BASE_TURNS_PER_SECOND = 1f / 26f

    /** 慢摆幅度（主节拍） */
    const val SPEED_AMP_SLOW = 0.55f

    /** 慢摆角频率 rad/s（≈37 秒一轮） */
    const val SPEED_FREQ_SLOW = 0.17f

    /** 快摆幅度（加速段里的余韵） */
    const val SPEED_AMP_FAST = 0.25f

    /** 快摆角频率 rad/s（≈11.9 秒一轮） */
    const val SPEED_FREQ_FAST = 0.53f

    /** 快摆初相 rad：错开两个正弦的峰，别让 t=0 正好全速 */
    const val SPEED_PHASE_FAST = 1.1f

    /**
     * 速度倍数：`1 + 0.55·sin(0.17 t) + 0.25·sin(0.53 t + 1.1)`，取值 0.20–1.80、均值 1。
     *
     * @param seconds 从动画起算的连续秒数（不是相位，也不是帧号）
     */
    fun speedFactor(seconds: Float): Float =
        1f +
            SPEED_AMP_SLOW * sin(seconds * SPEED_FREQ_SLOW) +
            SPEED_AMP_FAST * sin(seconds * SPEED_FREQ_FAST + SPEED_PHASE_FAST)

    /** 瞬时角速度（圈/秒）= 基准 × [speedFactor] */
    fun speedAt(seconds: Float): Float = BASE_TURNS_PER_SECOND * speedFactor(seconds)

    /**
     * 推进相位：`phase += speed · dt`，结果折回 `[0,1)`。
     *
     * @param seconds 从动画起算的连续秒数。**不能**用相位反推时间：速度是时间的函数、
     *   相位是它的积分，反过来推会在变速时段算错。
     * @param dt 距上一帧的秒数；上限由调用方夹（掉帧或从后台回来时别一口吃掉 2 秒）。
     */
    fun advancePhase(phase: Float, seconds: Float, dt: Float): Float =
        normalizePhase(phase + speedAt(seconds) * dt)

    // ═══════════════════════════════════════════════════════════
    // 透出档（UI 档位，与四维数学无关；放在这里是为了「只有一个出处」）
    // ═══════════════════════════════════════════════════════════

    /**
     * 「关于」页卡片的不透明度：亮色 0.50 / 暗色 0.44（2026-12-05 主人要「更透一点，
     * 看得见背景的动画」；底色同时从 card 换成 cardAlt，票根卡）。
     *
     * 与 `ui/timetable/MathBackdrop.kt` 的 `tesseractAlpha(...)` 是同一族档位：
     * **线框强度与卡片透出程度必须成对调** —— 卡片再透一点，inkFaint 就掉到 4.5:1 以下；
     * 线框再淡一点，透过卡片就什么都看不见了。取值依据（四套主题的合成色对比度）
     * 写在 `ui/about/AboutScreen.kt` 的 AboutCard 注释里。
     */
    fun tesseractCardAlpha(isDark: Boolean): Float = if (isDark) 0.44f else 0.50f

    private const val TWO_PI = 6.2831855f
}
