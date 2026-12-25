package cn.dkarbon.enroute.debug

import android.content.Context
import android.os.Build
import cn.dkarbon.enroute.BuildConfig
import cn.dkarbon.enroute.data.DebugLog
import cn.dkarbon.enroute.data.DebugLogFile
import cn.dkarbon.enroute.data.Prefs
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 调试桥的 Android 侧入口（2026-12-25）—— **按需触发、只读、仅本机**。
 *
 * 为什么需要：release 包不可 `run-as`，真机上排查「登录卡在哪 / 课表刷新没动 / 座位预约状态」
 * 过去只能靠主人手工点调试页再导出。现在只要：
 *
 * ```powershell
 * adb shell am broadcast -a cn.dkarbon.enroute.DEBUG_DUMP -p cn.dkarbon.enroute
 * adb pull /sdcard/Android/data/cn.dkarbon.enroute/files/debug/bridge/latest.txt
 * ```
 *
 * 就会把 [DebugLog.dump]（内存日志，早已脱敏）+ [DebugProbe] 已注册探针的轻量状态快照
 * 写进 `Android/data/<包名>/files/debug/bridge/latest.txt`（同时保留最近
 * [DebugSnapshotFiles.KEEP] 份在 `history/` 下）。
 *
 * ## 明确不做的事
 * - 不启动常驻服务 / 前台服务 / 定时任务；不监听端口、不建 socket；
 * - 不写任何业务数据（课表、登录态、凭据、缓存、SharedPreferences 一律只读）；
 * - 不上传、不联网；
 * - `DEBUG_CLEAR` 只清 `DebugLog` 的**内存**环形缓冲（落盘历史、课表、登录态都不动）。
 *
 * ## 暴露面与边界
 * Receiver `exported=true` 是为了让 `adb shell`（uid 2000）能触发；除此之外不设防护。
 * 输出全部经过 [DebugSnapshot] 的脱敏 / 敏感键丢弃 / 裁剪，不含密码、token、cookie、完整学号。
 * 这只适用于个人测试构建；若要对外分发，应删除清单里的 receiver 或改成签名权限。
 */
object DebugBridge {

    const val ACTION_DUMP = "cn.dkarbon.enroute.DEBUG_DUMP"
    const val ACTION_CLEAR = "cn.dkarbon.enroute.DEBUG_CLEAR"
    const val TAG = "EnRouteDebugBridge"

    /** `getExternalFilesDir("debug")` 的子目录名 */
    const val EXTERNAL_SUBDIR = "debug"

    /** 快照目录名：`…/files/debug/bridge/` */
    const val DIR = "bridge"

    /** 保留名：由 [ensureBaseProbes] 维护，模块探针不要用这三个名字 */
    const val PROBE_APP = "app"
    const val PROBE_DEBUGLOG = "debuglog"
    const val PROBE_BRIDGE = "bridge"

    /** 快照写入结果（给 UI Toast / 广播 resultData 用） */
    data class SnapshotWriteResult(
        val ok: Boolean,
        /** ASCII 确认行：`ok latest=… bytes=… probes=… logEntries=…` 或 `err=…` */
        val message: String,
        val latest: String = "",
        val bytes: Int = 0,
        val probes: Int = 0,
        val logEntries: Int = 0,
        /** true = 外部存储不可用，退化写到了 `filesDir/debug/bridge/`（仅调试页本人可读） */
        val usedInternal: Boolean = false,
    )

    /** 广播处理结果 */
    data class BroadcastOutcome(val ok: Boolean, val resultCode: Int, val resultData: String)

    // ── 基础探针 ────────────────────────────────────────────────

    /**
     * 注册（并每次刷新）三个保留探针：`app` / `debuglog` / `bridge`。
     *
     * 幂等：重复调用只是用最新值覆盖同名探针；不动模块自己注册的探针。
     * [DebugBridge.writeSnapshot] 与 Receiver 都会先调用它 —— 进程被广播冷启动时
     * 即使 ViewModel 还没创建，快照里也至少有版本、包名、调试日志开关/条数。
     */
    fun ensureBaseProbes(context: Context) {
        val app = context.applicationContext ?: context

        DebugProbe.register(PROBE_APP) {
            mapOf<String, Any?>(
                "packageName" to app.packageName,
                "versionName" to BuildConfig.VERSION_NAME,
                "versionCode" to BuildConfig.VERSION_CODE,
                "buildType" to BuildConfig.BUILD_TYPE,
                "debuggable" to BuildConfig.DEBUG,
                "sdkInt" to Build.VERSION.SDK_INT,
                "androidRelease" to Build.VERSION.RELEASE,
                "manufacturer" to Build.MANUFACTURER,
                "model" to Build.MODEL,
                "primaryAbi" to (Build.SUPPORTED_ABIS?.firstOrNull() ?: ""),
            )
        }

        DebugProbe.register(PROBE_DEBUGLOG) {
            val entries = DebugLog.entries.value
            val sink = DebugLog.fileSink()
            val logDir = File(app.filesDir, "debug")
            val files = logDir.listFiles { f ->
                f.isFile && f.name.endsWith(".log")
            }?.sortedByDescending { it.name }.orEmpty()
            mapOf<String, Any?>(
                "memoryEntries" to entries.size,
                "memoryErrorsKept" to DebugLog.errors.value.size,
                "memoryWarn" to entries.count { it.level == DebugLog.Level.WARN },
                "memoryError" to entries.count { it.level == DebugLog.Level.ERROR },
                "memoryDebug" to entries.count { it.level == DebugLog.Level.DEBUG },
                "newestEntryAt" to (entries.lastOrNull()?.timeLabel() ?: ""),
                "filePrefEnabled" to Prefs(app).debugLogToFile,
                "fileSinkAttached" to (sink != null),
                "fileWrittenThisProcess" to (sink?.written ?: 0L),
                "diskLogFiles" to files.size,
                "diskLogBytes" to files.sumOf { it.length() },
                "diskNewestLog" to (files.firstOrNull()?.name ?: ""),
                "maxDays" to DebugLogFile.MAX_DAYS,
                "maxBytes" to DebugLogFile.MAX_BYTES,
            )
        }

        DebugProbe.register(PROBE_BRIDGE) {
            mapOf<String, Any?>(
                "actions" to "$ACTION_DUMP,$ACTION_CLEAR",
                "externalDir" to "Android/data/${app.packageName}/files/$EXTERNAL_SUBDIR/$DIR",
                "latestFile" to DebugSnapshotFiles.LATEST,
                "historyKept" to DebugSnapshotFiles.KEEP,
                "maxValueChars" to DebugSnapshot.MAX_VALUE_CHARS,
                "maxProbeChars" to DebugSnapshot.MAX_PROBE_CHARS,
                "maxSnapshotChars" to DebugSnapshot.MAX_SNAPSHOT_CHARS,
                "maxLogChars" to DebugSnapshot.MAX_LOG_CHARS,
                "maxTotalChars" to DebugSnapshot.MAX_TOTAL_CHARS,
                "redaction" to "DebugLogFile.redact+sensitive-keys-dropped",
            )
        }
    }

    // ── 快照 ────────────────────────────────────────────────────

    /**
     * 生成并写入一次快照。
     *
     * 输出位置优先 `getExternalFilesDir("debug")/bridge/latest.txt`；
     * 外部存储不可用时退化到 `filesDir/debug/bridge/latest.txt`（结果里 `usedInternal=true`）。
     *
     * 任何异常都兜成 `ok=false` 的结果，不向调用方抛（广播/UI 都不该因为写快照崩）。
     */
    fun writeSnapshot(context: Context, trigger: String): SnapshotWriteResult {
        return try {
            val app = context.applicationContext ?: context
            ensureBaseProbes(app)

            val now = Date()
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.CHINA).format(now)
            val fileStamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.CHINA).format(now)

            val captures = DebugProbe.snapshot()
            val dump = runCatching { DebugLog.dump() }.getOrElse {
                "（DebugLog.dump 失败：${it.javaClass.simpleName}）"
            }
            val content = DebugSnapshot.assemble(stamp, trigger, captures, dump)

            val ext = runCatching { app.getExternalFilesDir(EXTERNAL_SUBDIR) }.getOrNull()
            val usedInternal = ext == null
            val root = if (ext != null) File(ext, DIR) else File(app.filesDir, "$EXTERNAL_SUBDIR/$DIR")
            val latest = DebugSnapshotFiles.write(root, content, fileStamp)

            val bytes = content.toByteArray(Charsets.UTF_8).size
            val entries = DebugLog.entries.value.size
            SnapshotWriteResult(
                ok = true,
                message = "ok latest=${latest.absolutePath} bytes=$bytes probes=${captures.size} " +
                    "logEntries=$entries internal=${if (usedInternal) 1 else 0}",
                latest = latest.absolutePath,
                bytes = bytes,
                probes = captures.size,
                logEntries = entries,
                usedInternal = usedInternal,
            )
        } catch (t: Throwable) {
            SnapshotWriteResult(
                ok = false,
                message = DebugSnapshot.scrub(
                    "err=${t.javaClass.simpleName}: ${t.message.orEmpty()}",
                ).take(240),
            )
        }
    }

    /** `DEBUG_DUMP`：写快照，并把一行确认同时记进 logcat 与 DebugLog（`BRIDGE` 标签） */
    fun handleDump(context: Context): BroadcastOutcome {
        val r = writeSnapshot(context, "adb broadcast $ACTION_DUMP")
        if (r.ok) {
            runCatching {
                DebugLog.log(
                    "BRIDGE",
                    "快照已写入 ${r.latest}（${r.bytes}B，${r.probes} 个探针，${r.logEntries} 条内存日志）",
                )
            }
        }
        return BroadcastOutcome(r.ok, if (r.ok) 0 else 1, r.message)
    }

    /** `DEBUG_CLEAR`：只清 DebugLog 的内存缓冲（含 ERROR 保底），不动落盘历史 / 课表 / 登录态 / 偏好 */
    fun handleClear(): BroadcastOutcome {
        return try {
            val before = DebugLog.entries.value.size
            DebugLog.clear()
            BroadcastOutcome(
                ok = true,
                resultCode = 0,
                resultData = "ok clearedMemoryEntries=$before (diskLogs/timetable/login untouched)",
            )
        } catch (t: Throwable) {
            BroadcastOutcome(false, 1, "err=${t.javaClass.simpleName}")
        }
    }
}
