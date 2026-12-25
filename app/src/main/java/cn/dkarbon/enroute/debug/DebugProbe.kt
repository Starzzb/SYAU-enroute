package cn.dkarbon.enroute.debug

/**
 * 调试探针注册表（2026-12-25，调试桥的一部分）。
 *
 * 各模块把自己的**轻量只读状态摘要**挂进来，调试桥按需 dump 时统一调用：
 *
 * ```kotlin
 * DebugProbe.register("auth") {
 *     mapOf(
 *         "sessionState" to sessionState.name,
 *         "hasSavedCredential" to hasSaved,
 *         "reloginRunning" to reloginRunning,
 *     )
 * }
 * // 模块销毁 / 测试清理时：
 * DebugProbe.unregister("auth")
 * ```
 *
 * 也可以直接返回一行字符串摘要（`DebugProbe.register("seat") { "room=… reserved=…" }`）。
 *
 * ## 约定（调用方必须遵守）
 * 1. **只读**：探针回调里不许发网络请求、不许写库、不许改业务状态；它随时可能被 adb 广播触发。
 * 2. **不返回敏感内容**：密码、token、cookie、完整学号、姓名、身份证号一律不要放进 Map 的 key 或 value。
 *    [DebugSnapshot.capture] 仍会做纵深防御（见下），但注册方不要把「指望脱敏」当设计。
 * 3. **保持轻量**：单次快照要能在几十毫秒内凑出来；不要遍历大列表或全量缓存。
 * 4. **用稳定短名**：建议 `auth` / `library` / `seat` / `feed` / `cache` 这类模块名。
 *    `app`、`debuglog`、`bridge` 三个名字由 [DebugBridge.ensureBaseProbes] 保留。
 *
 * ## 纵深防御（[DebugSnapshot]）
 * - 字段名与字段值都过 `DebugLogFile.redact`（+ 冒号/JSON 形态补抹）；
 * - 敏感键（password / token / cookie / studentId / 学号 …）**整项丢弃**，连值都不输出；
 * - 单值 / 单探针 / 整份快照都有字符上限；
 * - 单个探针抛异常只影响它自己那一行，其余探针照常输出；
 * - 注册表线程安全；回调在锁外调用，慢探针不会卡住 register/unregister。
 */
object DebugProbe {

    private val lock = Any()
    private val probes = LinkedHashMap<String, () -> Any?>()

    /**
     * 注册一个探针（同名覆盖）。空白名会被拒绝。
     *
     * @param name 探针名；建议只写模块短名（`auth` / `library` / `seat`）
     * @param probe 只读回调：返回 `Map<String, Any?>`、`String` 摘要或任意可 `toString()` 的值
     * @return 是否注册成功；空白名返回 false
     */
    fun register(name: String, probe: () -> Any?): Boolean {
        if (name.isBlank()) return false
        val key = DebugSnapshot.safeName(name)
        synchronized(lock) { probes[key] = probe }
        return true
    }

    /**
     * 注销探针。名字与 [register] 同一套规整（trim + 脱敏）。
     *
     * @return 之前存在并已移除返回 true；本来没有返回 false
     */
    fun unregister(name: String): Boolean {
        if (name.isBlank()) return false
        val key = DebugSnapshot.safeName(name)
        synchronized(lock) { return probes.remove(key) != null }
    }

    /** 当前已注册的探针名（按注册顺序，已脱敏）。给调试文档/自检用 */
    fun names(): List<String> = synchronized(lock) { probes.keys.toList() }

    /** 当前探针数量 */
    fun size(): Int = synchronized(lock) { probes.size }

    /** 清空注册表（只用于测试或「全部数据」清理；不会清 DebugLog 本身） */
    fun clear() {
        synchronized(lock) { probes.clear() }
    }

    /**
     * 逐一调用已注册探针并返回**已脱敏、已裁剪**的结果。
     *
     * 先在锁内拷贝注册表，再在锁外调用回调 —— 回调里即使反过来调用 register/unregister
     * 也不会死锁。单个探针抛任何 [Throwable] 都只落成它自己的一行「探针异常」。
     */
    fun snapshot(): List<DebugSnapshot.ProbeCapture> {
        val copy: List<Pair<String, () -> Any?>> =
            synchronized(lock) { probes.entries.map { it.key to it.value } }
        return copy.map { (name, fn) -> DebugSnapshot.capture(name, fn) }
    }
}
