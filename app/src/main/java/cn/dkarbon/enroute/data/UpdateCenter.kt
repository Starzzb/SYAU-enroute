package cn.dkarbon.enroute.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import cn.dkarbon.enroute.BuildConfig
import cn.dkarbon.enroute.data.telemetry.Telemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest

/**
 * 应用内更新：**查 latest.json → 下载 → 校验 sha256 → 交系统安装器**（票 15）。
 *
 * ## 三条红线（写进代码，不只写文档）
 * 1. **不静默安装**：下完只到「已就绪」，装不装由用户点；权限不够要明说去哪开
 * 2. **APK 绝不从自己的 ECS 下**（出口 148 KB/s，4.75MB 要 30 秒还挤占地图补丁服务）
 *    → GitHub Releases 直链；主机白名单见 [UpdatePolicy.ALLOWED_APK_HOSTS]
 * 3. **校验不过就删**：sha256 不符 / 体积为 0 / 下了一半 → 删文件 + 说人话，绝不「凑合装」
 *
 * 失败字符串是**直接给用户看的**，所以是「连不上服务器（可能没网）」而不是异常类名。
 */
class UpdateCenter(private val ctx: Context) {

    /**
     * 阻塞式下载的状态（m37）。
     *
     * 放进程级（companion 持有 StateFlow）：UI 只是订阅者 —— 浮层被回收、切 tab、转屏，
     * 下载都照跑；回来时读 [downloadState] 就接上了。
     */
    sealed interface DownloadState {
        data object Idle : DownloadState

        /**
         * @param channelIndex 当前是第几条候选（0 起）
         * @param channelCount 候选总数
         * @param channelLabel 当前渠道给用户看的名字（见 [UpdatePolicy.channelLabelOf]）
         * @param note 过程提示：换渠道、卡住等；没有就空串
         */
        data class Downloading(
            val done: Long,
            val total: Long,
            val info: UpdateInfo,
            val channelIndex: Int = 0,
            val channelCount: Int = 1,
            val channelLabel: String = "",
            val note: String = "",
        ) : DownloadState

        data class Ready(val apk: File, val info: UpdateInfo) : DownloadState
        data class Failed(val message: String, val info: UpdateInfo) : DownloadState
    }


    private val prefs = ctx.getSharedPreferences("update", Context.MODE_PRIVATE)
    private val dir = File(ctx.applicationContext.filesDir, "updates")
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    sealed interface CheckResult {
        /** 已是最新（含「服务器上的版本比本机旧」这一种） */
        data class Latest(val localName: String, val note: String = "") : CheckResult
        data class Available(val info: UpdateInfo, val mandatory: Boolean) : CheckResult
        data class Failed(val message: String) : CheckResult
    }

    sealed interface DownloadResult {
        data class Ready(val apk: File) : DownloadResult
        data object Cancelled : DownloadResult
        data class Failed(val message: String) : DownloadResult
    }

    // ── 查询 ─────────────────────────────────────────────

    suspend fun check(silent: Boolean = false): CheckResult = withContext(Dispatchers.IO) {
        val localCode = BuildConfig.VERSION_CODE.toLong()
        val localName = BuildConfig.VERSION_NAME
        var lastErr = "连不上服务器（可能没网，或服务器在维护）"

        for (raw in MANIFEST_URLS) {
            // 每条都带按小时变化的 ?t=，绕开 jsDelivr 的 12 小时边缘缓存
            val url = cacheBusted(raw, hourStamp())
            val res = runCatching { httpGetText(url, timeoutMs = MANIFEST_TIMEOUT_MS) }
            val text = res.getOrNull()
            if (text == null) {
                val e = res.exceptionOrNull()
                val msg = e?.message.orEmpty()
                // 仓库改名 / 换默认分支这类错误**不会自己好**，但用户永远看不到。
                // 所以在日志里留一条 ERROR：raw 地址 404 基本等于「仓库名或分支写错了」。
                if (raw.contains("raw.githubusercontent.com") && msg.contains("404")) {
                    DebugLog.error(
                        "UPDATE",
                        "latest.json 在 GitHub raw 上 404：$raw —— 仓库名或默认分支可能写错了" +
                            "（默认分支是 master，不是 main）",
                    )
                }
                lastErr = describeNetError(e)
                continue
            }
            return@withContext when (val parsed = UpdateParse.latest(text)) {
                is LatestResult.Fail -> {
                    _available.value = null
                    // latest.json 在，但读不懂 —— 这是「发版填错了」，不是网络问题，单独记 parse
                    cn.dkarbon.enroute.data.telemetry.Telemetry.record("net.fail", mapOf("where" to "update", "kind" to "parse"))
                    CheckResult.Failed(parsed.reason)
                }
                is LatestResult.Ok -> {
                    val info = parsed.info
                    when (UpdateVersions.relation(info.versionCode, localCode)) {
                        UpdateRelation.NEWER -> {
                            prefs.edit()
                                .putLong(KEY_AVAILABLE_CODE, info.versionCode)
                                .putString(KEY_AVAILABLE_NAME, info.versionName)
                                .putString(KEY_AVAILABLE_INFO, serializeInfo(info))
                                .apply()
                            _available.value = info
                            val mandatory = UpdateVersions.isMandatory(info, localCode)
                            cn.dkarbon.enroute.data.telemetry.Telemetry.record(
                                "update.check",
                                mapOf(
                                    "result" to if (mandatory) "mandatory" else "has",
                                    "channel" to (MANIFEST_URLS.indexOf(raw) + 1).toString(),
                                ),
                            )
                            CheckResult.Available(info, mandatory)
                        }
                        UpdateRelation.SAME -> {
                            clearAvailable()
                            cn.dkarbon.enroute.data.telemetry.Telemetry.record(
                                "update.check",
                                mapOf("result" to "none", "channel" to (MANIFEST_URLS.indexOf(raw) + 1).toString()),
                            )
                            CheckResult.Latest(localName)
                        }
                        UpdateRelation.OLDER -> {
                            // 服务器版本比本机旧（回滚/灰度）：**不提示更新**，但如实说明
                            clearAvailable()
                            cn.dkarbon.enroute.data.telemetry.Telemetry.record(
                                "update.check",
                                mapOf("result" to "none", "channel" to (MANIFEST_URLS.indexOf(raw) + 1).toString()),
                            )
                            CheckResult.Latest(localName, note = "服务器上最新是 ${info.versionName}，比本机旧")
                        }
                    }
                }
            }
        }
        if (silent) DebugLog.log("UPDATE", "静默检查失败：$lastErr")
        // 五条候选全连不上：记「哪一张网没通」，不带 URL 原文
        cn.dkarbon.enroute.data.telemetry.Telemetry.record(
            "update.check",
            mapOf("result" to "none", "channel" to "(none)"),
        )
        cn.dkarbon.enroute.data.telemetry.Telemetry.record("net.fail", mapOf("where" to "update", "kind" to "unreachable"))
        _available.value = null
        CheckResult.Failed(lastErr)
    }

    /** 上次检查记下的「有新版」（设置页红点用它，不必联网）；已装上就自动失效 */
    fun pendingUpdateName(): String? {
        val code = prefs.getLong(KEY_AVAILABLE_CODE, 0L)
        if (code <= BuildConfig.VERSION_CODE.toLong()) return null
        return prefs.getString(KEY_AVAILABLE_NAME, null)
    }

    /** 「不再提醒本次更新」压制的版本号（只存一个 Long，见文档 §1.2） */
    fun dismissedCode(): Long = prefs.getLong(KEY_DISMISSED_CODE, 0L)

    /** 记下「这个版本不再提醒」；下一版（versionCode 变了）照常弹 */
    fun dismissVersion(code: Long) {
        prefs.edit().putLong(KEY_DISMISSED_CODE, code).apply()
    }

    private fun clearAvailable() {
        prefs.edit().remove(KEY_AVAILABLE_CODE).remove(KEY_AVAILABLE_NAME).remove(KEY_AVAILABLE_INFO).apply()
        _available.value = null
    }

    // ── 下载 ─────────────────────────────────────────────

    fun fileOf(info: UpdateInfo): File =
        File(dir, "enroute-${info.versionName.replace(Regex("""[^\w.\-+]"""), "_")}.apk")

    /** 已下好的包（存在且非空）；「上次下到一半」时不复用（没有断点续传） */
    fun downloadedApk(info: UpdateInfo): File? = fileOf(info).takeIf { it.exists() && it.length() > 0 }

    /**
     * 下载 + 校验。**边下边写 `.part`，校验通过才改名** ——
     * 中途被杀进程也绝不会在目标路径留下半个包。
     *
     * @param onProgress (已下载字节, 总字节；总字节未知时传 -1)
     *   ——回调在 **IO 线程**被调用。UI 层直接写 Compose state 是安全的（快照写入线程安全，
     *   重组在主线程读），但**别在回调里做重活**（每 64KB 一次，会很频繁）。
     */
    /**
     * 下载 APK：**直连优先，失败逐个走镜像**（2026-11-16）。
     *
     * 为什么需要：GitHub Releases 在国内经常下不动（连接被掐），但同一份资产经
     * `gh-proxy.com` 能下（实测实下 512KB 拿到 PK 头、HEAD 1372ms）。
     * 镜像地址由 [UpdatePolicy.mirrorsOf] 从**已通过前缀钉死的**入口地址拼出，
     * 所以安全性由构造保证 —— 镜像只能转发这一个包，不能指向别处。
     *
     * 注意 404/403 这类**确定性失败**也照样换镜像：GitHub 对国内 IP 有时给 403 限流。
     *
     * @param onProgress (已下载字节, 总字节；总字节未知时传 -1)
     * @param onChannel 换渠道时回调（下标 0 起，总数，当前渠道名）—— 给浮层写「正在换渠道」
     */
    suspend fun download(
        info: UpdateInfo,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
        onChannel: (Int, Int, String) -> Unit = { _, _, _ -> },
    ): DownloadResult {
        // 直连 → 三个 GitHub 代理 → **自建口垫底**。
        // 自建那台出口只有 ~148 KB/s，一个 8 MB 的包要一分钟，还跟地图补丁服务抢带宽；
        // 所以它只在 GitHub 那几条全挂时才顶上（国内被掐的时候正好就是这种情况）。
        val candidates = UpdatePolicy.candidatesOf(info.url)
        val startedAt = System.currentTimeMillis()
        var last: DownloadResult.Failed? = null
        for ((i, url) in candidates.withIndex()) {
            onChannel(i, candidates.size, UpdatePolicy.channelLabelOf(url))
            val r = downloadOnce(url, info, onProgress)
            if (r is DownloadResult.Ready) {
                recordDownload(true, startedAt)
                return r
            }
            if (r is DownloadResult.Cancelled) return r
            last = r as? DownloadResult.Failed
            DebugLog.log("UPDATE", "下载候选 ${i + 1}/${candidates.size} 失败（${hostOf(url)}）：${last?.message}")
        }
        recordDownload(false, startedAt)
        return last ?: DownloadResult.Failed("没有可用的下载地址")
    }

    /** 下载成败 + 耗时档位（只报档位：具体毫秒数能和别的数据对上号） */
    private fun recordDownload(ok: Boolean, startedAt: Long) {
        val sec = (System.currentTimeMillis() - startedAt) / 1000
        Telemetry.record(
            "update.download",
            mapOf("ok" to ok.toString(), "ms" to Telemetry.bucketSeconds(sec)),
        )
    }

    private suspend fun downloadOnce(
        startUrl: String,
        info: UpdateInfo,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): DownloadResult = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val target = fileOf(info)
        val part = File(dir, target.name + ".part")
        part.delete()

        var conn: HttpURLConnection? = null
        try {
            var current = startUrl
            var hops = 0
            while (true) {
                if (hops++ > 5) return@withContext DownloadResult.Failed("下载地址跳转太多次，已放弃")
                // 每一跳都重新过白名单：GitHub Releases 会 302 到 objects.githubusercontent.com。
                // 自建口是明文 http，走另一条更严的判据（主机 + 端口 + /app/ 前缀全钉死）。
                if (!UpdatePolicy.isAllowedRedirect(current) && !UpdatePolicy.isAllowedSelfHost(current)) {
                    return@withContext DownloadResult.Failed(
                        "下载地址跳到了不允许的域名，已中断（${hostOf(current)}）",
                    )
                }
                conn = (URL(current).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 20_000
                    setRequestProperty("User-Agent", UA)
                    setRequestProperty("Accept", "application/vnd.android.package-archive,*/*")
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (loc.isNullOrBlank()) {
                        return@withContext DownloadResult.Failed("服务器跳转没给目标地址（HTTP $code）")
                    }
                    current = runCatching { URI(current).resolve(loc).toString() }.getOrNull()
                        ?: return@withContext DownloadResult.Failed("服务器给的跳转地址看不懂，已中断")
                    continue
                }
                if (code !in 200..299) {
                    // 一次 2xx 都没拿到 → 直接失败（带人话）
                    return@withContext DownloadResult.Failed(
                        when (code) {
                            404 -> "下载地址失效了（404）：${info.versionName} 的包可能还没传到 Releases"
                            403 -> "服务器拒绝下载（403）：检查 GitHub Releases 是否公开"
                            else -> "服务器返回 HTTP $code，下载失败"
                        },
                    )
                }

                val total = conn.contentLengthLong
                var done = 0L
                // 三个确定判据（m37）：首包 20 秒、连续 30 秒平均 < 10 KB/s、总耗时 15 分钟。
                // 判死就返回 Failed —— 阻塞浮层必须能给出一句人话，而不是一直转圈。
                val startedAt = System.currentTimeMillis()
                // 速度窗口从**第一个字节到达**开始算，不是从连上开始：
                // TLS 握手 + 首包慢的那几秒会白吃掉 30 秒窗口，把正常的慢启动判成「卡死」。
                var winAt = 0L
                var winBytes = 0L
                FileOutputStream(part).use { out ->
                    conn.inputStream.use { input ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()   // 取消 → 抛 CancellationException
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            done += n
                            onProgress(done, total)

                            val nowMs = System.currentTimeMillis()
                            // 首包判据原先写成「done == 0 且超 20 秒」，而这段代码只有在读到字节后才执行，
                            // done 永远不为 0 —— 那条判据是**死代码**，从没生效过（2026-11-27 修）。
                            // 真正兜住「连上但不给数据」的是 readTimeout=20s：它会抛 SocketTimeoutException，
                            // 落到 describeNetError() 变成一句人话。这里只负责把窗口对齐到首字节。
                            if (winAt == 0L) {
                                winAt = nowMs
                                winBytes = 0L
                            }
                            if (nowMs - winAt >= SPEED_WINDOW_MS) {
                                val gained = done - winBytes
                                if (gained < MIN_WINDOW_BYTES) {
                                    part.delete()
                                    val kbps = (gained / 1024.0 / ((nowMs - winAt) / 1000.0)).toInt()
                                    return@withContext DownloadResult.Failed(
                                        "连续 ${SPEED_WINDOW_MS / 1000} 秒速度只有 ${kbps} KB/s（低于 10 KB/s），已中断。换到 Wi-Fi 或校园网再试。",
                                    )
                                }
                                winAt = nowMs
                                winBytes = done
                            }
                            if (nowMs - startedAt > TOTAL_TIMEOUT_MS) {
                                part.delete()
                                return@withContext DownloadResult.Failed("下载超过 15 分钟还没完成，已中断。请重试。")
                            }
                        }
                    }
                }
                if (total > 0 && done != total) {
                    part.delete()
                    return@withContext DownloadResult.Failed(
                        "下载不完整（拿到 $done / $total 字节），已删除，请重试",
                    )
                }
                break
            }

            val actual = sha256Of(part)
            if (!actual.equals(info.sha256, ignoreCase = true)) {
                part.delete()
                DebugLog.error("UPDATE", "sha256 不匹配：期望 ${info.sha256} 实际 $actual")
                return@withContext DownloadResult.Failed(
                    "安装包校验失败（sha256 不一致），已删除。可能没下完或被改过，请重试",
                )
            }
            if (target.exists() && !target.delete()) {
                part.delete()
                return@withContext DownloadResult.Failed("旧包删不掉（存储权限异常），请清理后重试")
            }
            if (!part.renameTo(target)) {
                part.delete()
                return@withContext DownloadResult.Failed("文件保存失败（存储可能满了），请清理空间后重试")
            }
            onProgress(target.length(), target.length())
            DownloadResult.Ready(target)
        } catch (e: kotlinx.coroutines.CancellationException) {
            part.delete()
            throw e
        } catch (e: Exception) {
            part.delete()
            DownloadResult.Failed(describeNetError(e))
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    // ── 阻塞式下载（m37） ─────────────────────────────────

    /**
     * 开始下载并广播进度。幂等：正在下就忽略，已下好同一个包也忽略。
     *
     * 失败一律落到 [DownloadState.Failed]，由浮层给「重试 / 稍后」两个出口。
     */
    /** 上一次失败的时刻：连点「重试」时用它挡住重复发起（见 [MIN_RETRY_GAP_MS]） */
    @Volatile
    private var lastFailAt: Long = 0L

    fun startDownload(info: UpdateInfo) {
        val current = _downloadState.value
        if (current is DownloadState.Downloading) return
        if (current is DownloadState.Ready && current.info.versionCode == info.versionCode) return
        // 失败后 3 秒内不再发起：浮层上的「重试」被连点时，每次都会 new 一个连接，
        // 结果是一串并行半截下载抢同一个 .part 文件（2026-11-27 加）
        if (current is DownloadState.Failed && System.currentTimeMillis() - lastFailAt < MIN_RETRY_GAP_MS) return

        dlJob?.cancel()
        val total0 = info.size.coerceAtLeast(0L)
        val label0 = UpdatePolicy.channelLabelOf(info.url)
        _downloadState.value = DownloadState.Downloading(
            done = 0L,
            total = total0,
            info = info,
            channelIndex = 0,
            channelCount = UpdatePolicy.candidatesOf(info.url).size,
            channelLabel = label0,
        )
        dlJob = dlScope.launch {
            val result = runCatching {
                download(
                    info = info,
                    onProgress = { done, total ->
                        val prev = _downloadState.value as? DownloadState.Downloading
                        _downloadState.value = DownloadState.Downloading(
                            done = done,
                            total = if (total > 0) total else total0,
                            info = info,
                            channelIndex = prev?.channelIndex ?: 0,
                            channelCount = prev?.channelCount ?: 1,
                            channelLabel = prev?.channelLabel.orEmpty(),
                            note = prev?.note.orEmpty(),
                        )
                    },
                    onChannel = { idx, count, label ->
                        val prev = _downloadState.value as? DownloadState.Downloading
                        // 换渠道就清掉进度和上一条的提示：从零开始是这一条的事实
                        _downloadState.value = DownloadState.Downloading(
                            done = 0L,
                            total = total0,
                            info = info,
                            channelIndex = idx,
                            channelCount = count,
                            channelLabel = label,
                            note = if (idx > 0) {
                                "网络环境不好，已自动换到「$label」重试"
                            } else {
                                ""
                            },
                        )
                    },
                )
            }
            _downloadState.value = when (val r = result.getOrNull()) {
                is DownloadResult.Ready -> DownloadState.Ready(r.apk, info)
                is DownloadResult.Failed -> {
                    lastFailAt = System.currentTimeMillis()
                    DownloadState.Failed(r.message, info)
                }
                is DownloadResult.Cancelled -> DownloadState.Idle
                null -> {
                    lastFailAt = System.currentTimeMillis()
                    DownloadState.Failed(describeNetError(result.exceptionOrNull()), info)
                }
            }
        }
    }

    /** 只允许从失败态回到 Idle（「稍后」用） */
    fun resetDownload() {
        if (_downloadState.value is DownloadState.Failed) {
            dlJob?.cancel()
            dlJob = null
            _downloadState.value = DownloadState.Idle
        }
    }

    // ── 安装 ─────────────────────────────────────────────

    /** 系统是否允许本 App 装未知来源应用（Android 8+ 一直是按 App 授权的） */
    fun canInstallPackages(): Boolean = ctx.packageManager.canRequestPackageInstalls()

    /**
     * 去系统设置开「安装未知应用」—— 权限被拒时给的可执行出路。
     *
     * 数据 URI **必须是 `package:<自己的包名>`**：这个 action 只认包名，
     * 传 APK 的 content URI 会在真机上直接 `No Activity found to handle Intent`
     * （2026-11-17 实测，见 CHANGELOG m28）。所以这里不要 APK 参数。
     */
    fun unknownSourcesIntent(): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse(UpdateInstall.permissionData(ctx.packageName)),
        )
        // 不加 FLAG_ACTIVITY_NEW_TASK：这个 Intent 是经 ActivityResultLauncher 发起的，
        // 独立 task 会让结果回不到原 Activity（真机实测：勾完开关返回，回调不触发）。

    /**
     * 交给系统安装器。**调用方必须先确认已下载且校验通过**。
     * `FLAG_GRANT_READ_URI_PERMISSION` 不能少：否则安装器读不到我们私有目录里的包。
     */
    fun installIntent(apk: File): Intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(apkUri(apk), "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun apkUri(apk: File): Uri =
        FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apk)

    // ── 启动静默检查（每天最多一次）────────────────────────

    /**
     * 启动时调用：满足「距上次 ≥24h」才发一次请求，**无论成败都立刻记时间** ——
     * 不然没网时每次冷启动都重试，白烧流量和电。
     */
    fun maybeAutoCheckAsync() {
        // 先把「上次已发现的新版」发出来：今天若还没到 24h 不重新查，弹窗也要能弹
        //（文档 §1.2「我知道了 → 下次启动继续弹」依赖这一点）。
        restorePendingFromPrefs()
        val now = System.currentTimeMillis()
        val last = prefs.getLong(KEY_LAST_AUTO, 0L).takeIf { it > 0L }
        if (!UpdateSchedule.shouldAutoCheck(now, last)) return
        prefs.edit().putLong(KEY_LAST_AUTO, now).apply()
        scope.launch { runCatching { check(silent = true) } }
    }

    /** 从上次落盘的完整 [UpdateInfo] 恢复进程级 `available`（只认比本机新的） */
    private fun restorePendingFromPrefs() {
        if (_available.value != null) return
        val saved = prefs.getString(KEY_AVAILABLE_INFO, null) ?: return
        val info = (UpdateParse.latest(saved) as? LatestResult.Ok)?.info ?: return
        if (info.versionCode <= BuildConfig.VERSION_CODE.toLong()) return
        _available.value = info
    }

    companion object {
        /**
         * 进程级「有新版」信号（文档 §3.1）。检查在 Application 跑、展示在 UI 层，
         * 两者靠它连接。用 [StateFlow] 不用 SharedFlow：UI 可能晚于检查完成才订阅，
         * SharedFlow 会丢掉早到的事件。
         */
        private val _available = MutableStateFlow<UpdateInfo?>(null)
        val available: StateFlow<UpdateInfo?> = _available.asStateFlow()

        /**
         * 「立即更新」的一次性下载请求：弹窗点「立即更新」→ 跳设置页，
         * [cn.dkarbon.enroute.ui.settings.UpdateSection] 读到后自动开始下载（文档 §1.4 / §3.4 方案 A）。
         * 消费后由 UpdateSection 置空，避免重进设置页时重复下载。
         */
        /**
         * 阻塞式下载的状态（m37）。
         *
         * 放 companion 而不是实例里：UI 只是订阅者 —— 浮层被回收、切 tab、转屏，
         * 下载都照跑；回来时读 [downloadState] 就接上了。
         */
        private val _downloadState = MutableStateFlow<DownloadState>(DownloadState.Idle)
        val downloadState: StateFlow<DownloadState> = _downloadState.asStateFlow()

        /** 进程级下载作用域：与 Activity/Composable 生命周期无关 */
        private val dlScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        private var dlJob: Job? = null

        /** 供 UI 直接读当前值（不进 composition 时用） */
        fun downloadSnapshot(): DownloadState = _downloadState.value

        /** [UpdateInfo] → latest.json 同构 JSON（落盘用，反序列化直接复用 [UpdateParse.latest]） */
        private fun serializeInfo(info: UpdateInfo): String =
            org.json.JSONObject()
                .put("versionCode", info.versionCode)
                .put("versionName", info.versionName)
                .put("url", info.url)
                .put("sha256", info.sha256)
                .put("size", info.size)
                .put("notes", info.notes)
                .put("minSupported", info.minSupported)
                .toString()

        /**
         * `latest.json` 的候选地址，按顺序试（第一个拿到就用）。
         *
         * ## 2026-11-27 复查后的顺序
         *
         * | 源 | 实测 |
         * |---|---|
         * | 自建 `…:18082/app/latest.json` | **已配路由 + 已放真文件**（2026-11-27 起） |
         * | `gh-proxy.com/https://raw.githubusercontent.com/…` | 832ms，内容新 |
         * | `raw.githubusercontent.com` | 669ms 时通，国内常被掐 |
         * | `raw.githack.com` | 904ms，但**会缓存**（2026-11-16 实测给的是上一版） |
         * | jsDelivr ×2 | 428–656ms 最快，但**分支缓存 12 小时且 purge 无效** → 垫底 |
         *
         * **自建为什么排第一**：那台机器是我们自己的 —— 不缓存、不跳转、不发旧版，
         * 内容跟着部署走。2026-11-16 那版把它放最后，是因为当时 `/app/` 根本没配 nginx 路由
         * （18082 连接被掐、18081 直接 404），排在前面只会白等超时；现在那里是真文件了。
         * 它要是挂了，最坏是多等一次 [MANIFEST_TIMEOUT_MS]，后面四个公共源照常兜。
         *
         * ## 为什么清单可以放 CDN，APK 也可以从自建明文口下
         *
         * 清单只有几百字节，被中间人改掉也没用：真正的防线是
         * [UpdatePolicy.PINNED_RELEASE_PREFIX]（入口地址必须指向本仓库 releases）+ sha256。
         * 攻击者拿不到本仓库写权限，就提供不出**可安装**的包 —— 最坏结果只是「下载失败」。
         * 自建口是明文 http，同一个道理：包体要过 sha256，装之前 Android 还要验签名。
         * 详见 [UpdatePolicy.isAllowedSelfHost]。
         *
         * ⚠️ **顺序就是遥测里 `update.check.channel` 的含义**（channel = 序号 + 1）。
         * 改动这条列表 = 改动历史数据的口径，动之前先想清楚。
         */
        val MANIFEST_URLS = listOf(
            // ① 自建：动态机、内容跟部署同步；nginx 路由与文件由 server/telemetry/deploy.sh 提供
            UpdatePolicy.SELF_HOST_MANIFEST_URL,
            // ② gh-proxy：实测 832ms 且**内容是最新的**（见下方 jsDelivr 的坑）
            "https://gh-proxy.com/https://raw.githubusercontent.com/Starzzb/SYAU-enroute/master/releases/latest.json",
            // ③ GitHub raw 直连：实测 669ms，内容总是新的（国内时通时不通）
            "https://raw.githubusercontent.com/Starzzb/SYAU-enroute/master/releases/latest.json",
            // ④ raw.githack：实测 904ms，但**会缓存**（2026-11-16 实测给的是上一版），故降级
            "https://raw.githack.com/Starzzb/SYAU-enroute/master/releases/latest.json",
            // ⑤⑥ jsDelivr：最快（428–656ms）但**分支缓存 12 小时且 purge 无效** —— 垫底，
            //      只在前面全挂时用；用了也可能拿到旧版本（表现为「已是最新」，不会误报更新）
            "https://cdn.jsdelivr.net/gh/Starzzb/SYAU-enroute@master/releases/latest.json",
            "https://fastly.jsdelivr.net/gh/Starzzb/SYAU-enroute@master/releases/latest.json",
        )

        /** 单条源的超时；通的那条约 500ms，6s 已足够且不让用户干等 */
        /**
         * 首包判据的口径：连上后 20 秒零字节就判死。
         *
         * 实际执行者是连接的 readTimeout（20 秒，抛 SocketTimeoutException），
         * 不是循环里的判断 —— 这里留着常量只为说明这个数与它一致。
         */
        private const val FIRST_BYTE_MS = 20_000L

        /** 失败后多久才允许再次发起（防连点重试抢同一个 .part） */
        private const val MIN_RETRY_GAP_MS = 3_000L

        /** 低速窗口：每 30 秒看一次增量 */
        private const val SPEED_WINDOW_MS = 30_000L

        /** 30 秒内至少要有 300 KB，等价于平均 10 KB/s */
        private const val MIN_WINDOW_BYTES = 300_000L

        /** 整包总超时 */
        private const val TOTAL_TIMEOUT_MS = 15 * 60 * 1000L
        private const val MANIFEST_TIMEOUT_MS = 5_000


        private const val UA = "SYAU-Enroute (personal student test build; update check)"
        private const val KEY_LAST_AUTO = "lastAutoCheckAt"
        private const val KEY_AVAILABLE_CODE = "availableCode"
        private const val KEY_AVAILABLE_NAME = "availableName"
        private const val KEY_AVAILABLE_INFO = "availableInfo"
        private const val KEY_DISMISSED_CODE = "dismissedCode"

        /** 异常 → 人话（**直接显示给用户**） */
        fun describeNetError(e: Throwable?): String {
            val msg = e?.message.orEmpty()
            return when {
                e == null -> "连不上服务器（可能没网，或服务器在维护）"
                e is java.net.UnknownHostException -> "连不上服务器：域名解析失败（检查网络）"
                e is java.net.SocketTimeoutException -> "服务器响应超时，稍后再试"
                e is java.net.ConnectException -> "连接被拒绝：服务器可能没起，或端口变了"
                msg.contains("No space", true) -> "手机存储空间不够了"
                msg.isNotBlank() -> "网络异常：$msg"
                else -> "网络异常：${e.javaClass.simpleName}"
            }
        }

        /** 文件 sha256（小写十六进制）；流式读，不整包进内存 */
        fun sha256Of(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        /** 取 `latest.json`：只认 2xx + 纯文本，跳转最多 3 跳 */
        fun httpGetText(url: String, timeoutMs: Int = 10_000): String {
            var current = url
            var hops = 0
            while (hops++ < 3) {
                val conn = URL(current).openConnection() as HttpURLConnection
                try {
                    conn.requestMethod = "GET"
                    conn.instanceFollowRedirects = false
                    conn.connectTimeout = timeoutMs
                    conn.readTimeout = timeoutMs * 2
                    conn.setRequestProperty("User-Agent", UA)
                    conn.setRequestProperty("Accept", "application/json,*/*;q=0.8")
                    // jsDelivr 对 @master 的缓存是 s-maxage=43200（12 小时），
                    // 不加这条会「发新版半天内查不到」。No-cache 让它回源，
                    // URL 上的 ?t= 再兜一层（见 cacheBusted）。
                    conn.setRequestProperty("Cache-Control", "no-cache, no-store")
                    val code = conn.responseCode
                    if (code in 300..399) {
                        val loc = conn.getHeaderField("Location") ?: break
                        current = URI(current).resolve(loc).toString()
                        continue
                    }
                    if (code !in 200..299) throw java.io.IOException("HTTP $code")
                    return conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                } finally {
                    runCatching { conn.disconnect() }
                }
            }
            throw java.io.IOException("跳转太多次")
        }

        /**
         * 给 URL 加一个按小时变化的查询参数，绕开 CDN 的边缘缓存。
         *
         * **为什么需要**：jsDelivr 的响应头是 `s-maxage=43200`（12 小时）+ `max-age=604800`（7 天）。
         * 我在 2026-11-16 实测：改完 `latest.json` 立刻请求，返回的还是 12 小时前的旧内容。
         * 有这条参数后每次都是新的 key，CDN 只能回源。
         *
         * ⚠️ 只对**清单**用，不要加到 APK 下载地址上 —— 那会让 sha256 校验的缓存优势归零，
         * 而且 GitHub Release 的资产地址本来就不走这层缓存。
         *
         * @param hourStamp `yyyyMMddHH` 形态的时间戳（调用方传入，便于单测）
         */
        fun cacheBusted(url: String, hourStamp: String): String {
            if (hourStamp.isBlank()) return url
            val sep = if (url.contains('?')) '&' else '?'
            return "$url${sep}t=$hourStamp"
        }

        /** 当前小时戳 `yyyyMMddHH`（本地时区，够用 —— 只用来区分缓存 key） */
        fun hourStamp(now: Long = System.currentTimeMillis()): String =
            java.text.SimpleDateFormat("yyyyMMddHH", java.util.Locale.US).format(java.util.Date(now))

        private fun hostOf(url: String): String =
            runCatching { URI(url).host.orEmpty() }.getOrDefault("")
    }
}

/**
 * 装包前的决策：没有「安装未知应用」权限就先去系统设置页，有权限就直接交给安装器。
 *
 * 抽成纯函数是为了能在 JVM 单测里钉死「没权限时绝不直接 startActivity(安装器)」——
 * 那条路只会静默失败（系统抛 SecurityException 或什么都不发生），真机上很难看出是权限问题。
 */
object UpdateInstall {
    enum class Step { Settings, Installer }

    fun step(canInstallPackages: Boolean): Step =
        if (canInstallPackages) Step.Installer else Step.Settings

    /**
     * 「安装未知应用」系统页认的数据 URI —— **只认包名**。
     *
     * 单独抽出来是为了让单测钉住这条契约：曾经传的是 APK 的 content URI，
     * 真机上 `startActivity` 直接抛 `No Activity found`，更新链路断在最后一步。
     */
    fun permissionData(pkg: String): String = "package:$pkg"
}
