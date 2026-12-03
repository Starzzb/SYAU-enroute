package cn.dkarbon.enroute.data

import java.util.Locale

/**
 * 更新提醒弹窗的**纯决策层**（见 `docs/计划-更新提醒弹窗.md` / `docs/规划-m31-交互改版.md` §2）。
 *
 * 这里没有任何网络/文件/Android API —— 全部是「给定输入决定输出」的纯函数，
 * 所以弹窗的频率/版式语义能在 JVM 单测里钉死：
 *   1. 频率：`不再提醒` 只压**一个** versionCode，不是全局关提醒
 *   2. notes 切分：按 `；` / 换行切条目，`、` 不切分；空串 → 空列表（不编数据）
 *   3. notes 截断：最多 8 条，超出带剩余计数；正好 8 条不显示计数
 *   4. 强制更新时不显示「不再提醒」（可以催，不能锁死）
 *
 * m31 起弹窗主体改读 [presentNotes]：`notes` 是**分条格式**（换行且行首为 `- ` / `1. `）
 * 就按条渲染，否则整段当一句话摘要。分条只在本地解析，**不请求网络拉 Release 正文**。
 */
object UpdateDialogPolicy {

    /** 折叠态最多显示的条目数（文档 §2.2 第 3 点） */
    const val MAX_NOTES = 8

    /**
     * 这个版本要不要弹：`available.versionCode == dismissedCode` → 不弹；否则弹。
     * dismissedCode 为 0（从没「不再提醒」过）时任何新版都弹。
     */
    fun shouldShow(info: UpdateInfo, dismissedCode: Long): Boolean =
        info.versionCode != dismissedCode

    /** 强制更新时**整块移除**「不再提醒本次更新」—— 不是变灰（文档 §1.3 / §1.5） */
    fun showsDismiss(mandatory: Boolean): Boolean = !mandatory

    /**
     * 把 `notes` 自由文本切成条目：按 `；` 与换行切，`、` **不切**（同一条里的顿号并列
     * 属于一条）。每条 trim，空段丢弃。空串 → 空列表（不编「暂无更新说明」）。
     *
     * m31 弹窗改用 [presentNotes]（要区分「一句话」与「分条」）；本函数保留，
     * 它是旧版 `；` 分隔口径的单测锚点，行为不变。
     */
    fun parseNotes(notes: String): List<String> =
        notes.split('；', '\n').map { it.trim() }.filter { it.isNotBlank() }

    /** 截断结果：折叠时显示 [items]，[overflow] 为被折叠的剩余条数（0 = 没折叠） */
    data class NotesSlice(val items: List<String>, val overflow: Int) {
        val overflowText: String get() = if (overflow > 0) "等 $overflow 项" else ""
    }

    /** 超过 [max] 条时取前 [max] 条并返回剩余计数；不超过时原样返回、不显示计数 */
    fun notesSlice(items: List<String>, max: Int = MAX_NOTES): NotesSlice =
        if (items.size > max) NotesSlice(items.take(max), items.size - max)
        else NotesSlice(items, 0)

    // ── m31：弹窗主体（公告）的展示模型 ─────────────────────────

    /**
     * 公告正文的两种形态：
     *   · [summary] 非空、[items] 为空 → 一句话，居中显示；
     *   · [items] 非空 → 分条显示，[summary] 可留一句引导（没有就空着）。
     */
    data class NotesBody(val summary: String, val items: List<String>) {
        /** 什么都没有：整块（含分隔线）不渲染 */
        val isEmpty: Boolean get() = summary.isBlank() && items.isEmpty()
    }

    /** 行首项目符号：`- ` / `* ` / `• ` / `1. ` / `1、`（半角空格可有可无） */
    private val BULLET = Regex("""^(?:[-*•]\s*|\d+[.、)]\s*)""")

    /**
     * 判定 `notes` 是「一句话」还是「分条」，并去掉行首项目符号。
     *
     * 判据（够用就好，不做 Markdown 解析）：
     *   · 至少两行，且**任意一行**以项目符号/编号开头 → 分条；
     *   · 其余行（bullet 之前的引导句）合起来当 [NotesBody.summary]；
     *   · 单行、或没有 bullet 行 → 整段当一句话（换行压成空格）。
     *
     * 空行、只有符号的行一律丢弃（不渲染空条目）。
     */
    fun presentNotes(notes: String): NotesBody {
        val raw = notes.trim()
        if (raw.isBlank()) return NotesBody("", emptyList())

        val lines = raw.split('\n').map { it.trim() }.filter { it.isNotBlank() }
        val looksLikeList = lines.size >= 2 && lines.any { BULLET.containsMatchIn(it) }

        if (!looksLikeList) {
            return NotesBody(raw.replace('\n', ' ').replace(Regex("""\s{2,}"""), " ").trim(), emptyList())
        }

        val items = mutableListOf<String>()
        val lead = mutableListOf<String>()
        for (line in lines) {
            val match = BULLET.find(line)
            val text = (if (match != null) line.removeRange(match.range) else line).trim()
            if (text.isBlank()) continue
            if (match != null) items.add(text) else lead.add(text)
        }
        val summary = lead.joinToString(" ").trim()
        return if (items.isEmpty()) NotesBody(summary, emptyList()) else NotesBody(summary, items)
    }

    /**
     * `latest.json` 的 `size`（字节）→ 展示串：`8.1 MB` / `512.0 KB`。
     *
     * 统一一位小数（[UpdateInfo.sizeText] 是 `8.1 MB` / `512 KB` 两种口径）；
     * `0` 或负数 → 空串（服务器没给就不编数字）。
     */
    fun sizeLabel(bytes: Long): String = when {
        bytes <= 0L -> ""
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
        else -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    }

    // ── 贴纸数字动画的纯函数（2026-12-03，弹窗居中卡 + 逐位滚轮 + 大版本号重坠）──────

    /** 标题动画总时长（ms）。滚轮、到位放大、重坠都在这段时间内收尾。 */
    const val TITLE_TOTAL_MS = 1500

    /** 主版本号那一位「重坠」比其它位晚多少（ms）：其它位先滚到位，主版本号再落下。 */
    const val MAJOR_DROP_DELAY_MS = 520

    /** 版本号里的一个格子：数字位 / 分隔符（. - + 之类）/ 后缀（+mNN 整段） */
    sealed class Cell {
        /** 数字位。[index] 是段内下标（从左数），[old]/[new] 是新旧数字，[major] 是主版本位，[changed] 决定要不要滚 */
        data class Digit(val index: Int, val old: Int, val new: Int, val major: Boolean, val changed: Boolean) : Cell()
        data class Sep(val char: Char) : Cell()
        data class Suffix(val text: String) : Cell()
    }

    data class DigitPlan(val cells: List<Cell>)

    /** 版本号按 '.' 切段 */
    private fun segsOf(version: String): List<String> = version.split('.')

    /**
     * 把旧版本号与新版本号拆成格子序列并逐位对齐。
     *
     * 只对齐到 `+` 之前；`+mNN` 整段当 [Cell.Suffix]（不滚，静止显示新的）。
     * 分隔符从新版本号取。每一段内部**从右往左**逐位对齐（左边不足补 0），所以
     * `0.14.0` → `0.15.0` 只有 4→5 那一位是 changed；`0.9` → `0.10.0` 是 9→0 与 0→1 两位变化。
     * 主版本号 = 第一段的最后一位（且变化），这一位要「重坠」。
     */
    fun digitPlan(old: String, new: String): DigitPlan {
        val o = segsOf(old.substringBefore('+'))
        val n = segsOf(new.substringBefore('+'))
        val newSuffix = new.substringAfter('+', "").let { if (it.isEmpty()) "" else "+$it" }
        // 主版本号 = 第一个发生变化（含旧串缺失）的段的最后一位 —— 0.14.0→0.15.0 是 5，0.9→0.10.0 是第二段的 0
        val firstDiffSi = n.indices.firstOrNull { si -> o.getOrNull(si).orEmpty() != n[si] } ?: -1
        val out = ArrayList<Cell>()
        for ((si, seg) in n.withIndex()) {
            if (si > 0) out += Cell.Sep('.')
            val oSeg = o.getOrNull(si).orEmpty()
            val oldMissing = si >= o.size
            val width = maxOf(seg.length, oSeg.length)
            // 从右往左对齐：第 k 位（从右数 0 起）
            for (k in width - 1 downTo 0) {
                val newDigit = seg.getOrNull(seg.length - 1 - k)?.digitToIntOrNull() ?: 0
                val oldDigit = oSeg.getOrNull(oSeg.length - 1 - k)?.digitToIntOrNull() ?: 0
                out += Cell.Digit(
                    index = k,
                    old = oldDigit,
                    new = newDigit,
                    major = si == firstDiffSi && k == 0,
                    // 旧串缺失的段：整段都是新出现的位，算变化（要滚出来）
                    changed = oldMissing || oldDigit != newDigit,
                )
            }
        }
        if (newSuffix.isNotEmpty()) out += Cell.Suffix(newSuffix)
        return DigitPlan(out)
    }

    /**
     * 逐位进度：总进度 p∈[0,1] 等价于时间 t = p·TITLE_TOTAL_MS。
     *  · 没变的位：恒为 1（静止显示新数字）
     *  · 已变的普通位：在 [0, TITLE_TOTAL_MS − MAJOR_DROP_DELAY_MS] 内线性 0→1
     *  · 主版本位：延迟 MAJOR_DROP_DELAY_MS 后在剩余时间里 0→1（期间 UI 叠一个「落」的位移）
     */
    fun digitProgress(p: Float, cell: Cell.Digit): Float {
        val t = p * TITLE_TOTAL_MS
        val span = (TITLE_TOTAL_MS - MAJOR_DROP_DELAY_MS).toFloat()
        return when {
            !cell.changed -> 1f
            cell.major -> ((t - MAJOR_DROP_DELAY_MS) / span).coerceIn(0f, 1f)
            else -> (t / span).coerceIn(0f, 1f)
        }
    }

    /**
     * 滚轮位置（0→1 的局部进度 → 滚过几圈再停到目标数字）。
     * 滚 [turns] 圈：offset = progress·turns·10 + old → 对 10 取模就是当前显示的数字。
     */
    fun wheelOffset(progress: Float, old: Int, turns: Int): Float = progress * turns * 10f + old

    /** 普通位滚 2 圈，主版本位滚 3 圈（更重）。 */
    fun spinTurns(major: Boolean): Int = if (major) 3 else 2

    /** 到位后的放大峰值：主版本位 1.35，普通位 1.3（pop 曲线在 UI 用 spring 实现）。 */
    const val POP_SCALE = 1.3f
    const val POP_SCALE_MAJOR = 1.35f

}
