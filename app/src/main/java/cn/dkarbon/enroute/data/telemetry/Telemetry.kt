package cn.dkarbon.enroute.data.telemetry

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import cn.dkarbon.enroute.BuildConfig
import cn.dkarbon.enroute.data.DebugLog
import cn.dkarbon.enroute.data.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

/**
 * 静默使用数据采集的唯一入口（`docs/规划-使用数据采集.md`）。
 *
 * ## 「静默」的四条实现承诺
 *
 * | 承诺 | 怎么做到 |
 * |---|---|
 * | 不影响操作响应 | [record] 只往内存 `ArrayDeque` 里塞，主线程开销 < 1 µs，**零 IO** |
 * | 不弹窗不请求权限 | 没有任何权限声明、没有同意框（开关默认开，说明写在关于页） |
 * | 失败一律静默 | 上传/落盘全 `runCatching`，失败只在 [DebugLog] 留一行 |
 * | 不常驻唤醒 | 只在启动后 30 秒、进后台、6 小时兜底 Worker 三个时机 flush |
 *
 * ## 队列上限
 *
 * 内存 200 条，满了丢最旧的；落盘 [TelemetryQueue] 512 KB 封顶。
 * 两者加起来意味着「长时间离线 + 大量操作」也不会攒出一个隐私库。
 *
 * ## 关掉之后
 *
 * [setEnabled] `false` 会同时清内存队列与磁盘队列 —— 用户关掉开关，
 * 之前攒着却还没发的东西也一并丢弃，不发「临别一笔」。
 */
object Telemetry {

    private var app: Context? = null
    private var prefs: Prefs? = null
    private var queue: TelemetryQueue? = null
    private val outbox = ArrayDeque<String>(MEM_MAX)
    private val mutex = Mutex()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var session: String = ""
    private var startedAt: Long = 0L
    private var drained = false

    /** 内存队列上限 */
    private const val MEM_MAX = 200

    /** 攒到多少条主动 flush 一次（别等 Worker 六小时） */
    private const val FLUSH_EVERY = 20

    val isStarted: Boolean get() = app != null

    /**
     * 进程启动时调一次（[cn.dkarbon.enroute.EnRouteApp.onCreate]）。
     *
     * 只做初始化与「一条 app.start」，**不上传** —— 启动那一秒不发任何网络请求。
     */
    fun init(ctx: Context) {
        if (app != null) return
        val c = ctx.applicationContext
        runCatching {
            val p = Prefs(c)
            app = c
            prefs = p
            queue = TelemetryQueue(File(c.filesDir, "telemetry"))
            session = TelemetryId.newSession()
            startedAt = System.currentTimeMillis()
            // 首次安装时间：只用来算「安装后第几天」的档位
            if (p.telemetryFirstSeenAt <= 0L) p.telemetryFirstSeenAt = startedAt
            if (p.telemetryInstallId.isBlank()) p.telemetryInstallId = TelemetryId.newInstallId()
            flushLater(30_000L)
        }.onFailure { DebugLog.log("telemetry", "init 失败：" + it.message) }
    }

    fun isEnabled(): Boolean = prefs?.telemetryEnabled ?: false

    /** 内存态当前学籍学号（由 ViewModel 加载缓存/刷新学籍时写入；不落盘，用于遥测信封静默归类） */
    @Volatile
    var currentStudentNo: String = ""

    /**
     * 开关。关掉时**立刻**清空内存与磁盘队列（不发「临别一笔」）。
     */
    fun setEnabled(on: Boolean) {
        val p = prefs ?: return
        p.telemetryEnabled = on
        if (!on) {
            outbox.clear()
            scope.launch { runCatching { queue?.clear() } }
            app?.let { TelemetryWorker.cancel(it) }
        } else {
            app?.let { TelemetryWorker.enqueue(it) }
        }
    }

    /**
     * 记一条事件。**非阻塞**，任何线程可调。
     *
     * 事件名或字段不在白名单里 → 静默丢弃（开发期看 [DebugLog]）。
     */
    fun record(event: String, props: Map<String, String> = emptyMap()) {
        val p = prefs ?: return
        if (!p.telemetryEnabled) return
        if (!TelemetrySchema.accepts(event)) {
            DebugLog.log("telemetry", "未知事件已丢弃：" + event)
            return
        }
        val clean = TelemetrySchema.sanitize(event, props) ?: return
        val c = app ?: return
        val line = buildLine(c, event, clean, session, p.telemetryInstallId)
        if (line.toByteArray(Charsets.UTF_8).size > TelemetrySchema.EVENT_MAX_BYTES) {
            // 正常不可能出现；出现就说明有人往 props 里塞了长串
            DebugLog.log("telemetry", "事件超长已丢弃：" + event)
            return
        }
        synchronized(outbox) {
            if (outbox.size >= MEM_MAX) outbox.removeFirst()
            outbox.addLast(line)
        }
        if (outbox.size >= FLUSH_EVERY) flushAsync("batch")
    }

    /** 到点自动 flush（启动后 30 秒） */
    private fun flushLater(ms: Long) {
        scope.launch {
            delay(ms)
            runCatching { flushNow("start+30s") }
        }
    }

    /** 进程启动到现在多少毫秒（首帧耗时用得上；未 [init] 时返回 0） */
    fun msSinceStart(): Long =
        if (startedAt <= 0L) 0L else (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)

    /** fire-and-forget 版本：界面/后台回调里用 */
    fun flushAsync(reason: String) {
        scope.launch { runCatching { flushNow(reason) } }
    }

    /**
     * 落盘 + 尝试上传一次。
     *
     * 调用方负责它跑在什么线程；内部自己切 IO。
     */
    suspend fun flushNow(reason: String): Boolean = withContext(Dispatchers.IO) {
        val c = app ?: return@withContext false
        val p = prefs ?: return@withContext false
        if (!p.telemetryEnabled) return@withContext false
        drainToDisk()
        val q = queue ?: return@withContext false
        TelemetryUploader(c, q).runOnce(reason).also { ok ->
            if (!ok) DebugLog.log("telemetry", "flush 未成功（" + reason + "），事件留在队列里")
        }
    }

    /** 内存队列落盘（幂等；队列空就什么都不做） */
    private suspend fun drainToDisk() = mutex.withLock {
        val q = queue ?: return@withLock
        val lines = synchronized(outbox) {
            val copy = outbox.toList()
            outbox.clear()
            copy
        }
        if (lines.isEmpty()) return@withLock
        runCatching { q.append(lines) }.onFailure {
            DebugLog.log("telemetry", "落盘失败，内存里的这批也丢了：" + it.message)
        }
    }

    /**
     * 只落盘、不联网，且有硬超时（毫秒）。
     *
     * 专门给**崩溃兜底**用：进程马上要死，网络来不及也不能等；
     * 但把内存里那几十行写进文件只要几毫秒，值得做 —— 崩溃那一笔恰恰最有价值。
     */
    fun flushToDiskBlocking(timeoutMs: Long = 400L) {
        runCatching {
            kotlinx.coroutines.runBlocking {
                kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { drainToDisk() }
            }
        }
    }

    /** 进后台时用：算一次会话时长再 flush */
    fun recordBackground() {
        if (!isStarted) return
        val sec = ((System.currentTimeMillis() - startedAt) / 1000L).coerceAtLeast(0L)
        record("app.background", mapOf("session_s" to bucketSession(sec)))
        flushAsync("background")
    }

    /** 开关状态的展示文案（设置页用） */
    fun statusLine(): String {
        val q = queue ?: return "采集未启动"
        val n = runCatching { q.peek(Int.MAX_VALUE).size }.getOrDefault(0)
        return if (n == 0) "还没有待发的事件" else "本机攒了 " + n + " 条，下次联网时发出"
    }

    // ── 分档工具（纯函数，单测直接打）────────────────────

    /** 会话时长 → 档位 */
    fun bucketSession(sec: Long): String = when {
        sec < 30 -> "0-30"
        sec < 120 -> "30-120"
        sec < 600 -> "120-600"
        else -> "600+"
    }

    /** 数量（面数 / 行数）→ 档位，与白名单里的 FACE_BUCKETS 同一口径 */
    fun bucketCount(n: Int): String = when {
        n <= 0 -> "0"
        n == 1 -> "1"
        n <= 5 -> "2-5"
        n <= 20 -> "6-20"
        else -> "20+"
    }

    /** 搜索结果数 → 档位 */
    fun bucketResults(n: Int): String = when {
        n <= 0 -> "0"
        n <= 5 -> "1-5"
        n <= 20 -> "6-20"
        else -> "20+"
    }

    /** 搜索词长度 → 档位（**永远不记原文**） */
    fun bucketQueryLength(len: Int): String = when {
        len <= 0 -> "0"
        len <= 2 -> "1-2"
        else -> "3+"
    }

    /** 毫秒 → 档位（首帧 / 资产读取 / 下载） */
    fun bucketMs(ms: Long): String = when {
        ms < 300 -> "<300"
        ms < 800 -> "300-800"
        ms < 1_500 -> "800-1500"
        else -> "1500+"
    }

    /** 秒 → 下载/读取档位（0-3 / 3-10 / 10-30 / 30+） */
    fun bucketSeconds(sec: Long): String = when {
        sec < 3 -> "0-3"
        sec < 10 -> "3-10"
        sec < 30 -> "10-30"
        else -> "30+"
    }

    /** 资产读取毫秒 → 档位（0-50 / 50-200 / 200-600 / 600+） */
    fun bucketAssetMs(ms: Long): String = when {
        ms < 50 -> "0-50"
        ms < 200 -> "50-200"
        ms < 600 -> "200-600"
        else -> "600+"
    }

    /** 进程启动到崩溃的毫秒 → 档位（与 schema 的 ms_since_start 同口径） */
    fun bucketSinceStart(ms: Long): String = when {
        ms < 5_000 -> "0-5"
        ms < 30_000 -> "5-30"
        ms < 120_000 -> "30-120"
        else -> "120+"
    }

    /** 安装后第几天 → 档位 */
    /**
     * 安装后第几天 → 档位。
     *
     * 档位必须覆盖**服务端保留期**（180 天），否则「用龄」在 90 天之后全挤进一个桶，
     * 而这恰恰是留存分析最想看的区间（2026-11-27 对齐：以前最后一个桶是 90+，
     * 而 events 实际留 180 天，90 天以上的用户永远分不清第 91 天还是第 170 天）。
     */
    fun bucketDaysSinceInstall(days: Long): String = when {
        days <= 0 -> "0"
        days <= 7 -> "1-7"
        days <= 30 -> "8-30"
        days <= 90 -> "31-90"
        days <= 180 -> "91-180"
        else -> "180+"
    }

    /** ABI → 档位（32 位/64 位机型各占一档，用来判断包体是否还该留 arm32） */
    fun abiBucket(): String {
        val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        return when {
            abis.any { it.contains("arm64") } -> "arm64"
            abis.any { it.contains("armeabi") } -> "arm32"
            abis.any { it.contains("x86") } -> "x86"
            else -> "unknown"
        }
    }

    // ── 设备环境（m45）────────────────────────────────
    //
    // 全部是**零权限**即可读的出厂属性：厂商、型号、系统、皮肤、屏幕、内存、安装来源。
    // 没有一个需要运行时权限，也没有一个跟「谁在用」绑定 —— 同一台机器的这些值
    // 从开箱那天到报废都不变。
    //
    // 下面每个函数都是纯函数（入参就是全部输入），单测直接打它们；
    // 只有 deviceEnv 需要 Context，负责把系统 API 读出来再喂给它们。

    /** 厂商名 → 归一后的厂商标识 */
    internal fun oemOf(manufacturer: String, brand: String = ""): String {
        val m = manufacturer.trim().lowercase()
        val b = brand.trim().lowercase()
        return when {
            b == "redmi" || m == "redmi" -> "redmi"
            m == "huawei" -> "huawei"
            m == "honor" -> "honor"
            m == "vivo" || m == "iqoo" || b == "iqoo" -> "vivo"
            m == "oppo" -> "oppo"
            m == "oneplus" -> "oneplus"
            m == "xiaomi" -> "xiaomi"
            m == "realme" -> "realme"
            m == "meizu" -> "meizu"
            m == "samsung" -> "samsung"
            m == "google" -> "google"
            m == "motorola" -> "motorola"
            m == "nokia" || m == "hmd global" -> "nokia"
            m == "zte" -> "zte"
            m == "lenovo" -> "lenovo"
            m == "asus" -> "asus"
            else -> "other"
        }
    }

    /** API 级别 → 档位（26 = Android 8.0，36 = Android 16） */
    internal fun sdkOf(sdk: Int): String = if (sdk in 26..36) sdk.toString() else "other"

    /** Build.VERSION.RELEASE（"16" / "14.0"）→ 主版本档 */
    internal fun osRelOf(release: String): String {
        val major = release.trim().substringBefore('.').toIntOrNull() ?: return "other"
        return if (major in 7..17) major.toString() else "other"
    }

    /**
     * 定制皮肤。
     *
     * 没有公开 API 能问「这台机器跑的是 HyperOS 还是原生」，只能从厂商 + Build.DISPLAY
     * 里认字符串。认不出就归 stock（接近原生），宁粗不猜。
     */
    internal fun skinOf(manufacturer: String, display: String, release: String): String {
        val m = manufacturer.trim().lowercase()
        val d = (display + " " + release).lowercase()
        fun has(s: String) = d.contains(s)
        return when (m) {
            "huawei" -> if (has("harmony")) "harmony" else "emui"
            "honor" -> if (has("magic")) "magicos" else "emui"
            "vivo", "iqoo" -> if (has("funtouch")) "funtouch" else "originos"
            "oppo" -> "coloros"
            "oneplus" -> if (has("coloros")) "coloros" else "oxygen"
            "realme" -> "realmeui"
            "xiaomi", "redmi" -> if (has("hyperos") || has("hyper os")) "hyperos" else "miui"
            "samsung" -> "oneui"
            "google" -> "pixel"
            else -> "stock"
        }
    }

    /** 密度 dpi → 档位 */
    internal fun dpiOf(dpi: Int): String = when {
        dpi <= 320 -> "<=320"
        dpi <= 420 -> "321-420"
        dpi <= 480 -> "421-480"
        dpi <= 560 -> "481-560"
        else -> "561+"
    }

    /** 刷新率 → 档位 */
    internal fun hzOf(hz: Float): String = when {
        hz <= 0f -> "unknown"
        hz < 59.5f -> "30-59"
        hz < 60.5f -> "60"
        hz < 90.5f -> "61-90"
        hz < 119.5f -> "91-119"
        hz < 143.5f -> "120"
        else -> "144+"
    }

    /** 总内存字节 → 档位（按标称容量归，2/3/4/6/8/12/16+ GB） */
    internal fun ramOf(bytes: Long): String {
        if (bytes <= 0L) return "unknown"
        val gb = bytes / (1024.0 * 1024.0 * 1024.0)
        return when {
            gb < 2.5 -> "2"
            gb < 3.5 -> "3"
            gb < 5.0 -> "4"
            gb < 7.0 -> "6"
            gb < 10.0 -> "8"
            gb < 14.0 -> "12"
            else -> "16+"
        }
    }

    /** 分辨率拍成长边 x 短边，横竖屏只留一个值 */
    internal fun screenOf(width: Int, height: Int): String {
        if (width <= 0 || height <= 0) return ""
        return maxOf(width, height).toString() + "x" + minOf(width, height).toString()
    }

    /**
     * 机型名洗成可上报的形态。
     *
     * 只留 ASCII 字母数字与空格、短横、下划线、点，首位必须是字母或数字，最长 24。
     * 洗完是空的说明这个型号名里全是中文或符号（定制 ROM 见过），那就**不写这个字段** ——
     * 留空比写 invalid 干净。
     */
    internal fun modelOf(raw: String): String {
        val sb = StringBuilder(24)
        for (ch in raw.trim()) {
            val keep = (ch in 'A'..'Z') || (ch in 'a'..'z') || (ch in '0'..'9') ||
                ch == ' ' || ch == '-' || ch == '_' || ch == '.'
            if (keep) sb.append(ch)
            if (sb.length >= 24) break
        }
        val out = sb.toString().trim().replace(Regex(" {2,}"), " ")
        return out.trimStart(' ', '-', '_', '.')
    }
    /** 安装来源包名 → 档位 */
    internal fun installerBucket(pkg: String?): String {
        val p = pkg?.trim()?.lowercase().orEmpty()
        if (p.isEmpty()) return "unknown"
        return when {
            p in STORE_PACKAGES -> "appmarket"
            p.contains("packageinstaller") || p == "com.android.shell" -> "session"
            else -> "other"
        }
    }

    /** WebView 版本串 → 主版本档 */
    internal fun webviewBucket(version: String?): String {
        val major = version?.trim()?.substringBefore('.')?.toIntOrNull() ?: return "unknown"
        return when {
            major < 100 -> "<100"
            major < 110 -> "100-109"
            major < 120 -> "110-119"
            else -> "120+"
        }
    }

    /** 各家应用市场的包名（装包来源归一成 appmarket） */
    private val STORE_PACKAGES = setOf(
        "com.huawei.appmarket", "com.hihonor.appmarket", "com.hihonor.systemappmarket",
        "com.bbk.appstore", "com.vivo.appstore", "com.oppo.market", "com.heytap.market",
        "com.xiaomi.market", "com.sec.android.app.samsungapps", "com.android.vending",
        "com.tencent.android.qqdownloader", "com.qihoo.appstore", "com.baidu.appsearch",
        "com.wandoujia.phoenix2", "com.taobao.appcenter",
    )

    /** WebView 提供方的候选包名（只查版本号，不初始化 WebView，免得拖首帧） */
    private val WEBVIEW_PACKAGES = listOf(
        "com.google.android.webview", "com.android.webview", "com.huawei.webview",
        "com.hihonor.webview", "com.miui.webview", "com.vivo.webview", "com.coloros.webview",
    )

    /**
     * 一次把设备环境读全。
     *
     * 每个系统调用都单独 runCatching：读屏幕失败不该让型号也丢了。
     * 全程不申请权限、不弹窗、不唤醒。
     */
    fun deviceEnv(): Map<String, String> {
        val c = app ?: return emptyMap()
        val out = LinkedHashMap<String, String>(16)
        runCatching { out["oem"] = oemOf(Build.MANUFACTURER, Build.BRAND) }
        runCatching { out["model"] = modelOf(Build.MODEL ?: "") }
        runCatching { out["device"] = modelOf(Build.DEVICE ?: "") }
        runCatching { out["sdk"] = sdkOf(Build.VERSION.SDK_INT) }
        runCatching { out["osrel"] = osRelOf(Build.VERSION.RELEASE ?: "") }
        runCatching {
            out["skin"] = skinOf(Build.MANUFACTURER, Build.DISPLAY ?: "", Build.VERSION.RELEASE ?: "")
        }
        out["abi"] = abiBucket()
        runCatching {
            val wm = c.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@runCatching
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            out["screen"] = screenOf(dm.widthPixels, dm.heightPixels)
            out["dpi"] = dpiOf(dm.densityDpi)
            @Suppress("DEPRECATION")
            out["hz"] = hzOf(wm.defaultDisplay.refreshRate)
        }
        runCatching {
            val am = c.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return@runCatching
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            out["ram"] = ramOf(mi.totalMem)
        }
        runCatching { out["installer"] = installerOf(c) }
        runCatching { out["webview"] = webviewBucket(webviewVersionOf(c)) }
        return out
    }

    private fun installerOf(c: Context): String {
        val pm = c.packageManager
        val pkg = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                pm.getInstallSourceInfo(c.packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                pm.getInstallerPackageName(c.packageName)
            }
        }.getOrNull()
        return installerBucket(pkg)
    }

    private fun webviewVersionOf(c: Context): String? {
        val pm = c.packageManager
        for (p in WEBVIEW_PACKAGES) {
            val v = runCatching { pm.getPackageInfo(p, 0).versionName }.getOrNull()
            if (!v.isNullOrBlank()) return v
        }
        return null
    }
    // ── 行构造（纯函数）────────────────────────────────

    /**
     * 一行事件的 JSON。
     *
     * 手写而不是走 kotlinx-serialization：结构固定且字段极少，手写更快也更省电；
     * 而且这里的值全部来自白名单（字母数字、减号、点、加号），转义只是兜底。
     */
    internal fun buildLine(
        ctx: Context,
        event: String,
        props: Map<String, String>,
        session: String,
        installId: String,
        now: Long = System.currentTimeMillis(),
    ): String {
        val sb = StringBuilder(160)
        sb.append("{\"v\":").append(TelemetrySchema.VERSION)
        sb.append(",\"e\":\"").append(escape(event)).append('"')
        sb.append(",\"t\":").append(now / 1000L)
        sb.append(",\"p\":{")
        var first = true
        for ((k, v) in props) {
            if (!first) sb.append(',')
            first = false
            sb.append('"').append(escape(k)).append("\":\"").append(escape(v)).append('"')
        }
        sb.append("}")
        val i = TelemetryId.install(installId)
        if (i.isNotBlank()) sb.append(",\"i\":\"").append(i).append('"')
        val d = TelemetryId.daily(installId, now, java.time.ZoneId.systemDefault())
        if (d.isNotBlank()) sb.append(",\"d\":\"").append(d).append('"')
        if (session.isNotBlank()) sb.append(",\"s\":\"").append(escape(session)).append('"')
        sb.append('}')
        return sb.toString()
    }

    private fun escape(s: String): String = s
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", " ")
        .replace("\r", " ")
}