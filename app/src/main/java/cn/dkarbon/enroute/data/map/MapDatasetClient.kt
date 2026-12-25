package cn.dkarbon.enroute.data.map

import android.content.Context
import cn.dkarbon.enroute.data.DebugLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * 拉取共享数据集（票 22 骨架）。
 *
 * ## 只发一次请求的三种「没事」情况
 * | 情况 | 服务端 | 客户端 |
 * |---|---|---|
 * | 距上次检查 < 5 分钟 | — | **根本不发请求** |
 * | `rev` 没变 | `304 Not Modified`（ETag/If-None-Match） | 什么都不做、不落盘、无闪烁 |
 * | 返回的 `rev` ≤ 本地 | `200` 但增量空 | 同样不动 |
 *
 * ## 绝不阻塞界面
 * 调用方只在进入地图页时 fire-and-forget；失败只记 `lastError` + 退避，
 * 界面上最多一行小字，地图渲染不受影响（断网时照常用缓存）。
 */
class MapDatasetClient(ctx: Context) {

    private val app = ctx.applicationContext
    private val store = MapDatasetStore(app)

    /** 面板渲染用：当前生效的数据集（缓存） */
    fun current(): MapDataset.Dataset? = store.load()

    fun lastCheckAt(): Long = store.lastCheckAt()

    fun lastError(): String = store.lastError()

    /**
     * 同步一次。
     * @return 有变化时返回合并后的数据集；304 / 无变化 / 失败返回 null
     */
    /**
     * 同步结果密封类：让调用方区分「服务器有新数据（已写缓存）」「已是最新（304 或 rev 未变）」「失败」，
     * 避免以前把「成功拉到数据但 rev==0（服务器数据刚审完，增量 rev 判断因相等被跳过）」或「全量拉取覆盖旧缓存」弄错。
     */
    sealed interface SyncResult {
        data class Updated(val dataset: MapDataset.Dataset, val before: MapDataset.Dataset?) : SyncResult
        data class UpToDate(val current: MapDataset.Dataset?) : SyncResult
        data class Failed(val message: String) : SyncResult
    }

    suspend fun sync(mapVersion: String, force: Boolean = false): MapDataset.Dataset? =
        when (val r = syncDetailed(mapVersion, force)) {
            is SyncResult.Updated -> r.dataset
            else -> null
        }

    /**
     * 同步详细版：
     * - 缓存的 `mapVersion` 与当前地图版本不一致 → **自动不带 `since`、不带 If-None-Match 走全量拉取**，
     *   且用全量响应**整体替换**缓存（否则旧地图版本的共建标注会永远粘在缓存里）。
     * - `force=true` 的手动同步若带 `since` 增量返回 `rev == base.rev`（比如服务器有未审变化，aggregate 结果没变），
     *   不再误判丢弃；同时 `rev` 只在服务器真的回 `incremental` 或全量时按规则合并。
     */
    suspend fun syncDetailed(mapVersion: String, force: Boolean = false): SyncResult =
        withContext(Dispatchers.IO) {
            val rawBase = store.load()
            // 版本不一致的旧缓存不能直接当增量基准（服务器只按 mapVersion 聚合，旧 mv 的数据也不属于新 mv）
            val base = rawBase?.takeIf { it.mapVersion.isBlank() || it.mapVersion == mapVersion }
            val effectiveBase = base
            if (!force && !MapDataset.shouldPull(System.currentTimeMillis(), store.lastCheckAt())) {
                return@withContext SyncResult.UpToDate(effectiveBase)
            }
            val useIncremental = effectiveBase != null && effectiveBase.rev > 0L
            val since = if (useIncremental) effectiveBase!!.rev else 0L
            val backoffUntil = store.lastCheckAt() + MapContribute.backoffMillis(store.failures())
            if (!force && store.failures() > 0 && System.currentTimeMillis() < backoffUntil) {
                return@withContext SyncResult.UpToDate(effectiveBase)
            }

            store.noteCheck()
            var lastErr = "连不上补丁服务器（可能没网）"

            for (baseUrl in ENDPOINTS) {
                val url = buildUrl(baseUrl, mapVersion, since)
                val conn = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull()
                    ?: continue
                try {
                    conn.requestMethod = "GET"
                    conn.instanceFollowRedirects = false
                    conn.connectTimeout = 8_000
                    conn.readTimeout = 15_000
                    conn.setRequestProperty("Accept", "application/json")
                    conn.setRequestProperty("User-Agent", UA)
                    if (useIncremental) conn.setRequestProperty("If-None-Match", "\"${mapVersion}-${since}\"")

                    when (val code = conn.responseCode) {
                        304 -> {
                            store.noteSuccess()
                            store.clearError()
                            DebugLog.log("MAP", "dataset 304（rev=${since} 未变）")
                            return@withContext SyncResult.UpToDate(effectiveBase)
                        }
                        in 200..299 -> {
                            val text = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                            val incoming = MapDataset.parse(text)
                            if (incoming == null) {
                                lastErr = "服务器返回的数据看不懂（缺 rev 或格式变了）"
                                continue
                            }
                            val isInc = incoming.incremental && since > 0L
                            // 只有当响应是增量且 rev 没有前进时，才是真的「服务器没有新内容」；全量响应绝不因 rev 相等而跳过。
                            if (isInc && effectiveBase != null && incoming.rev <= effectiveBase.rev) {
                                store.noteSuccess()
                                store.clearError()
                                return@withContext SyncResult.UpToDate(effectiveBase)
                            }
                            val normalized = incoming.copy(incremental = isInc)
                            val merged = MapDataset.merge(effectiveBase, normalized)
                            if (!store.save(merged)) {
                                store.noteFailure()
                                store.noteError("本地缓存写不进去（存储空间？）")
                                return@withContext SyncResult.Failed("本地缓存写不进去（存储空间？）")
                            }
                            store.noteSuccess()
                            store.clearError()
                            DebugLog.log(
                                "MAP",
                                "dataset 更新 rev=${merged.rev}（增量=$isInc，面数=${merged.features.size}）",
                            )
                            // 内容完全没变（比如未审补丁推进了 rev）时返回 UpToDate，避免界面误报「已更新 0 条」抖动
                            val changed = if (effectiveBase != null) MapDataset.updatedCount(effectiveBase, merged) else merged.features.values.sumOf { it.size }
                            return@withContext if (changed > 0 || effectiveBase == null || effectiveBase.mapVersion != mapVersion) {
                                SyncResult.Updated(merged, effectiveBase)
                            } else {
                                SyncResult.UpToDate(merged)
                            }
                        }
                        in 500..599 -> lastErr = "补丁服务器出错了（HTTP $code）"
                        else -> lastErr = "补丁服务器返回 HTTP $code"
                    }
                } catch (e: Exception) {
                    lastErr = MapUploader.describe(e)
                } finally {
                    runCatching { conn.disconnect() }
                }
            }
            store.noteFailure()
            store.noteError(lastErr)
            DebugLog.error("MAP", "dataset 拉取失败：$lastErr")
            SyncResult.Failed(lastErr)
        }

    private fun buildUrl(baseUrl: String, mapVersion: String, since: Long): String {
        val sb = StringBuilder(baseUrl)
        sb.append("?mapVersion=").append(java.net.URLEncoder.encode(mapVersion, "UTF-8"))
        if (since > 0) sb.append("&since=").append(since)
        return sb.toString()
    }

    companion object {
        /** 与上传同一套地址（见 [MapUploader.ENDPOINTS]） */
        val ENDPOINTS = listOf(
            "http://47.95.12.198:18082/map/api/dataset",
            "http://47.95.12.198:18081/map/api/dataset",
        )

        /**
         * ⚠️ **这一行不能删。**
         *
         * 2026-11-27 线上真机复验过：默认 `Java/1.x` 打 `/map/api/dataset` 会被 nginx 回 403
         * （带 App 的 UA 才是 200），删了这行拉取会以「403」失败、看着像权限问题。
         * 规则本身见 [MapUploader] 的 `UA` 常量注释。
         */
        private const val UA = "SYAU-Enroute (personal student test build; map dataset)"

        fun hostOf(url: String): String = runCatching { URI(url).host.orEmpty() }.getOrDefault("")
    }
}
