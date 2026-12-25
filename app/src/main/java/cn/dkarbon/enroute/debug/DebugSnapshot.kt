package cn.dkarbon.enroute.debug

import cn.dkarbon.enroute.data.DebugLogFile
import java.io.File
import java.util.Locale

/**
 * 调试快照的**纯 JVM** 渲染 / 裁剪 / 脱敏 / 落盘（2026-12-25）。
 *
 * 这一层不依赖任何 Android 类，JVM 单测直接打（`DebugBridgeSnapshotTest`）；
 * [DebugBridge] 只负责收集 Context / BuildConfig / DebugLog 等运行时信息并调用这里。
 *
 * ## 安全口径（与 `DebugLogFile.redact` 叠加，不是替代）
 * 1. 每个字段名、每个字段值、探针名、触发来源都先走 [DebugLogFile.redact]（已脱敏的再跑一遍是幂等的）；
 * 2. 额外补抹 `key: value` / `"key":"value"` 这类 redact 只认 `=` 的形态（password / token / cookie / 学号 …）；
 * 3. 键名命中敏感词（password / token / cookie / studentId / 学号 / 姓名 …）→ **整项丢弃**，连键名都不输出；
 * 4. 单值 ≤ [MAX_VALUE_CHARS]、单探针 ≤ [MAX_PROBE_CHARS]、探针区 ≤ [MAX_SNAPSHOT_CHARS]、
 *    日志只留最近 ≤ [MAX_LOG_CHARS]、整份 ≤ [MAX_TOTAL_CHARS]；
 * 5. 探针回调抛任何异常只落成该探针自己的一行「探针异常」，其他探针照常。
 *
 * 注意：这是纵深防御，不是「可以随便放敏感值」的许可 —— 注册探针时本来就不该把
 * 密码 / token / cookie / 完整学号 / 姓名塞进来（见 [DebugProbe] 的约定）。
 */
object DebugSnapshot {

    /** 单个 Map 字段值的字符上限（超了截断并标注原文长度） */
    const val MAX_VALUE_CHARS = 300

    /** 一个探针 Map 最多输出多少个字段（其余只报数量） */
    const val MAX_FIELDS_PER_MAP = 40

    /** 一个列表最多输出多少项 */
    const val MAX_LIST_ITEMS = 20

    /** 嵌套 Map / List 的最大深度 */
    const val MAX_DEPTH = 4

    /** 单个探针的正文上限（顶层字符串摘要也受它约束） */
    const val MAX_PROBE_CHARS = 3_000

    /** 全部探针合计的正文上限 */
    const val MAX_SNAPSHOT_CHARS = 12_000

    /** 日志区上限（只保留最近的尾部） */
    const val MAX_LOG_CHARS = 32_000

    /** 整份 `latest.txt` 的字符上限 */
    const val MAX_TOTAL_CHARS = 48_000

    /** 一个探针的已处理结果：name 已脱敏，text 已脱敏且已裁剪 */
    data class ProbeCapture(
        val name: String,
        val text: String,
        val failed: Boolean = false,
    )

    // ── 额外补抹（DebugLogFile.redact 之后再过一遍）──────────────────

    private val EXTRA_RULES: List<Pair<Regex, (MatchResult) -> String>> = listOf(
        // Cookie / Set-Cookie 头：整段值抹掉（redact 已覆盖带 = 的形态，这里兜住没有 = 的）
        Regex("""(?i)\b(set-cookie|cookie)\s*[:：]\s*[^\r\n]+""") to { m ->
            "${m.groupValues[1]}: ***"
        },
        // Authorization 头：整段抹掉
        Regex("""(?i)\b(authorization)\s*[:：]\s*[^\r\n]+""") to { m ->
            "${m.groupValues[1]}: ***"
        },
        // JSON 形态：`"password":"..."` / `"token":"..."` / `"studentId":"..."` 等（保留键名，值抹掉）
        Regex(
            """(?i)("(?:password|passwd|pwd|passcode|token|access_token|refresh_token|id_token|secret|api_key|cookie|authorization|studentId|student_id|studentNo|student_no|realName|real_name|idCard|id_card|sfzh|xh)"\s*:\s*)\x22(?:[^\x22\\]|\\.)*\x22""",
        ) to { m ->
            m.groupValues[1] + "\"***\""
        },
        // 冒号形态：`password: xxx` / `token: xxx`（redact 只认 =）
        Regex(
            """(?i)(?<![A-Za-z0-9])(password|passwd|pwd|passcode|token|access_token|refresh_token|secret|api_key)\s*[:=：]\s*[^,;，；\s}]+""",
        ) to { m ->
            m.groupValues[1] + "=***"
        },
        // 中文敏感键：学号: xxx / 密码: xxx / 姓名: xxx
        Regex("""(学号|密码|账号|帐号|身份证号|姓名)\s*[:：]\s*[^,;，；\s}]+""") to { m ->
            m.groupValues[1] + ": ***"
        },
    )

    /** 键名命中这些片段即整项丢弃（大小写不敏感） */
    private val SENSITIVE_KEY_HINTS = listOf(
        "password", "passwd", "passcode", "pwd", "secret", "token", "cookie",
        "authorization", "ticket", "credential", "sessionid", "jsessionid", "castgc",
        "phpsessid", "studentid", "student_id", "studentno", "student_no", "studentnumber",
        "realname", "real_name", "idcard", "id_card", "sfzh",
        "学号", "密码", "姓名", "身份证",
    )

    /** 键名完全等于这些才丢弃（避免误伤 result / xhtml 之类的普通键） */
    private val SENSITIVE_KEY_EXACT = setOf(
        "sid", "xh", "pl", "lt", "pwd", "token", "ticket", "cookie", "set-cookie",
        "secret", "password", "authorization", "execution", "service_id",
    )

    /** 快照里是否允许出现这个字段名（false = 整项丢弃） */
    fun isSensitiveKey(rawKey: String): Boolean {
        val k = rawKey.trim().lowercase(Locale.ROOT)
        if (k.isEmpty()) return false
        if (k in SENSITIVE_KEY_EXACT) return true
        return SENSITIVE_KEY_HINTS.any { k.contains(it) }
    }

    /**
     * 一段文本的最终净化：`DebugLogFile.redact` → 额外规则 → 再跑一次 redact（幂等兜底）。
     *
     * 纯函数，单测直接打。
     */
    fun scrub(text: String): String {
        if (text.isEmpty()) return text
        var out = DebugLogFile.redact(text)
        for ((re, rep) in EXTRA_RULES) {
            out = re.replace(out, rep)
        }
        return DebugLogFile.redact(out)
    }

    /** 探针名 / 键名的安全形态：trim、压空白、脱敏、截到 60 字符；空则给 `probe` */
    fun safeName(raw: String): String {
        val oneLine = raw.trim().replace(Regex("""\s+"""), " ")
        val safe = cap(scrub(oneLine), 60)
        return safe.ifBlank { "probe" }
    }

    // ── 值渲染 ──────────────────────────────────────────────────

    /**
     * 把任意探针返回值渲染成**单行、已脱敏、已裁剪**的文本。
     *
     * - Map → `k=v, k2=v2`（敏感键整项丢弃；超 [MAX_FIELDS_PER_MAP] 个字段只报剩余数量）
     * - Iterable / 数组 → `[a, b, …]`（超 [MAX_LIST_ITEMS] 项只报剩余数量）
     * - 其他 → `toString()`（抛异常也让渲染继续，返回标记）
     */
    fun renderValue(value: Any?, depth: Int = 0, maxChars: Int = MAX_VALUE_CHARS): String {
        if (depth > MAX_DEPTH) return "…"
        val raw: String = try {
            when (value) {
                null -> "null"
                is String -> scrub(value)
                is Number, is Boolean, is Char, is Enum<*> -> scalar(value)
                is Map<*, *> -> renderMap(value, depth)
                is Iterable<*> -> renderIterable(value, depth)
                else -> {
                    val v: Any = value
                    if (v.javaClass.isArray) renderIterable(ArrayValues(v), depth) else scalar(v)
                }
            }
        } catch (t: Throwable) {
            "（渲染失败：${t.javaClass.simpleName}）"
        }
        return cap(raw, maxChars)
    }

    /** 把一个探针的返回值处理成最终块（异常在这里隔离） */
    fun renderProbe(name: String, value: Any?): ProbeCapture {
        val safe = safeName(name)
        val raw = when (value) {
            // Map 的每个键与值在 renderMap 内已分别 scrub 过；这里绝不能再把整串（含 `, key=value` 分隔符）
            // 当成一行自由文本再 scrub —— 否则前一个值的 `password=***` 会把逗号一起吞掉、连带吃掉后一个字段。
            is Map<*, *> -> renderMap(value, 0)
            else -> renderValue(value, 0, MAX_PROBE_CHARS)
        }
        return ProbeCapture(safe, cap(raw, MAX_PROBE_CHARS))
    }

    /** 调用一个探针并处理成最终块；任何异常只落成它自己的一行，不向调用方抛 */
    fun capture(name: String, probe: () -> Any?): ProbeCapture {
        return try {
            renderProbe(name, probe())
        } catch (t: Throwable) {
            val safe = safeName(name)
            val detail = t.message?.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
            val msg = "（探针异常：${t.javaClass.simpleName}）$detail"
            ProbeCapture(safe, cap(scrub(msg), MAX_VALUE_CHARS), failed = true)
        }
    }

    private fun scalar(value: Any?): String = try {
        scrub(value.toString())
    } catch (t: Throwable) {
        "（toString 失败：${t.javaClass.simpleName}）"
    }

    private fun renderMap(map: Map<*, *>, depth: Int): String {
        val out = StringBuilder()
        var shown = 0
        var hiddenSensitive = 0
        var hiddenMore = 0
        for ((k, v) in map) {
            val rawKey = try {
                k?.toString() ?: "null"
            } catch (t: Throwable) {
                "?"
            }
            if (isSensitiveKey(rawKey)) {
                hiddenSensitive++
                continue
            }
            if (shown >= MAX_FIELDS_PER_MAP) {
                hiddenMore++
                continue
            }
            if (shown > 0) out.append(", ")
            val key = cap(scrub(rawKey.trim().replace(Regex("""\s+"""), " ")), 48).ifBlank { "?" }
            out.append(key).append('=').append(renderValue(v, depth + 1, MAX_VALUE_CHARS))
            shown++
        }
        if (hiddenSensitive > 0) {
            if (out.isNotEmpty()) out.append(", ")
            out.append("（已隐藏敏感字段×").append(hiddenSensitive).append("）")
        }
        if (hiddenMore > 0) {
            if (out.isNotEmpty()) out.append(", ")
            out.append("…（另 ").append(hiddenMore).append(" 个字段未显示）")
        }
        return out.toString()
    }

    private fun renderIterable(items: Iterable<*>, depth: Int): String {
        val out = StringBuilder("[")
        var shown = 0
        for (v in items) {
            if (shown >= MAX_LIST_ITEMS) {
                out.append(", …")
                break
            }
            if (shown > 0) out.append(", ")
            out.append(renderValue(v, depth + 1, MAX_VALUE_CHARS))
            shown++
        }
        out.append(']')
        return out.toString()
    }

    /** 把任意 Java 数组包装成 Iterable（反射取值，兼容 IntArray 等基本类型数组） */
    private class ArrayValues(private val array: Any) : Iterable<Any?> {
        override fun iterator(): Iterator<Any?> = object : Iterator<Any?> {
            private var i = 0
            private val n = java.lang.reflect.Array.getLength(array)
            override fun hasNext(): Boolean = i < n
            override fun next(): Any? = java.lang.reflect.Array.get(array, i++)
        }
    }

    // ── 裁剪 ────────────────────────────────────────────────────

    /** 超长就截到 [max] 字符并追加标注（标注说明原文总长，便于判断截掉了多少） */
    fun cap(text: String, max: Int): String {
        if (max <= 0) return ""
        if (text.length <= max) return text
        return text.take(max) + "…（已截断，原 ${text.length} 字符）"
    }

    /** 只保留文本的尾部（最近的日志），前面加一行裁剪标注；结果长度 ≤ [max]（max 足够时） */
    fun tail(text: String, max: Int): String {
        if (max <= 0) return ""
        if (text.length <= max) return text
        val marker = "…（前部已裁剪，仅保留最近记录）\n"
        if (max <= marker.length + 16) return text.takeLast(max)
        var body = text.takeLast(max - marker.length)
        // 尽量从完整的一行开始，避免第一行只剩半截
        val nl = body.indexOf('\n')
        if (nl in 0 until body.length / 2) body = body.substring(nl + 1)
        return marker + body
    }

    // ── 拼装整份快照 ─────────────────────────────────────────────

    /**
     * 拼出 `latest.txt` 的完整正文：
     *
     * ```
     * === 青途 调试桥快照 ===
     * 时间: …
     * 触发: …
     * --- 状态快照（N 项探针）---
     * [探针 app]
     * ...
     * --- 调试日志 ---
     * （DebugLog.dump()，已脱敏；超长时只留最近部分）
     * ```
     *
     * 不访问 Android / 文件系统，纯函数。
     */
    fun assemble(
        stamp: String,
        trigger: String,
        captures: List<ProbeCapture>,
        logDump: String,
    ): String {
        val safeStamp = cap(scrub(stamp.trim()), 64)
        val safeTrigger = cap(scrub(trigger.trim()), 120)
        val header = "=== 青途 调试桥快照 ===\n时间: $safeStamp\n触发: $safeTrigger\n"
        val probesTitle = "--- 状态快照（${captures.size} 项探针）---\n"

        val rawProbes = buildString {
            captures.forEach { c ->
                append("[探针 ").append(safeName(c.name))
                if (c.failed) append(" · 异常")
                append("]\n")
                append(c.text).append('\n')
            }
        }
        // 探针文本在各自 capture 时已脱敏且裁剪过；直接拼接并裁剪，不再整段二次 scrub 破坏逗号边界。
        val probes = cap(rawProbes, MAX_SNAPSHOT_CHARS)

        val logTitle = "--- 调试日志 ---\n"
        val fixed = header.length + probesTitle.length + probes.length + logTitle.length
        val logBudget = (MAX_TOTAL_CHARS - fixed).coerceAtMost(MAX_LOG_CHARS).coerceAtLeast(0)
        val logTail = tail(scrub(logDump), logBudget)

        val out = header + probesTitle + probes + logTitle + logTail
        return cap(out, MAX_TOTAL_CHARS)
    }
}

/**
 * 调试快照的落盘与历史轮转（纯 JVM，临时目录可直接单测）。
 *
 * 目录结构（`root` = `getExternalFilesDir("debug")/bridge`）：
 * ```
 * latest.txt                          ← 每次覆盖，adb pull 的固定入口
 * latest.txt.tmp                      ← 原子替换用（成功/失败都会清掉）
 * history/snapshot-20261225-083000-123.txt ← 最近 [KEEP] 份（按文件名=时间戳排序，旧的删）
 * ```
 */
object DebugSnapshotFiles {

    const val LATEST = "latest.txt"
    const val HISTORY_DIR = "history"
    const val KEEP = 5

    /**
     * 写 `latest.txt`（先写 `.tmp` 再 rename，失败退回直写）+ 一份历史副本，只保留最近 [keep] 份。
     *
     * @throws java.io.IOException 目录建不出来 / 写不进去时抛出，由调用方兜成广播失败
     */
    fun write(root: File, content: String, stamp: String, keep: Int = KEEP): File {
        if (!root.exists()) root.mkdirs()
        val bytes = content.toByteArray(Charsets.UTF_8)

        val latest = File(root, LATEST)
        val tmp = File(root, "$LATEST.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(latest)) {
            latest.writeBytes(bytes)
            tmp.delete()
        }

        val hist = File(root, HISTORY_DIR)
        if (!hist.exists()) hist.mkdirs()
        val safeStamp = stamp.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
            .take(40)
            .ifBlank { "snapshot" }
        File(hist, "snapshot-$safeStamp.txt").writeBytes(bytes)

        val files = hist.listFiles { f ->
            f.isFile && f.name.startsWith("snapshot-") && f.name.endsWith(".txt")
        }?.sortedByDescending { it.name }.orEmpty()
        files.drop(keep.coerceAtLeast(1)).forEach { runCatching { it.delete() } }
        return latest
    }
}
