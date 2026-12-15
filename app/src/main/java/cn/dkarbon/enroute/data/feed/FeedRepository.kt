package cn.dkarbon.enroute.data.feed

import android.content.Context
import cn.dkarbon.enroute.data.DebugLog
import cn.dkarbon.enroute.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 资讯仓库：刷列表 + 按需抓正文 + 永久缓存。
 *
 * ## 核心策略（2026-11-10 主人定）
 *
 * **列表**：一次刷新把各源列表页抓下来，合并入库（几百条量级）。
 * **正文**：**点进去才抓**，抓完写进 `feed/bodies/` **永久保存** ——
 *         下一个人（或你自己第二次）点开直接命中缓存，0 请求。
 *
 * ## 并发契约（2026-11-13 代码评审 A1 修复）
 *
 * 刷新期间列表**可点可收藏**（规格 §6.4），所以：
 * · 抓取阶段只产出解析结果，**不碰** `_items`；
 * · 「读最新快照 → 合并 → 赋值 → 写盘」整体在 [stateMutex] 里做，
 *   [updateItem]/[markReadBatch]/[markUnreadBatch] 共用同一把锁 ——
 *   刷新结束不会把期间发生的已读/收藏/正文标记冲掉。
 */
class FeedRepository(private val ctx: Context) {

    private val store = FeedStore(ctx)
    private val prefs = Prefs(ctx)

    private val _items = MutableStateFlow<List<FeedItem>>(emptyList())
    val items: StateFlow<List<FeedItem>> = _items.asStateFlow()

    /** 保护「读快照→改→赋值→写盘」整段；网络请求一律在锁外 */
    private val stateMutex = Mutex()

    suspend fun loadLocal() = withContext(Dispatchers.IO) {
        val loaded = store.loadItems()
        stateMutex.withLock { _items.value = loaded }
    }

    // ── 刷新列表 ──────────────────────────────────────────

    /**
     * 抓所有启用的源，合并入库。
     *
     * 铁律：**单源失败不影响其他源**。一个栏目改版不能把整次刷新变成失败。
     *
     * ## 提速四招（m57，2026-12-06，主人拍板）
     * ① **按主机分组并发**：19 个源散在十几台主机上。同主机的源串行（[FeedGuard] 守 1s 间隔），
     *    不同主机并行 —— 整轮从「19 次串行」变成「最慢那台主机的耗时」。
     * ② **条件请求**：带 ETag / Last-Modified，304 直接算成功，不下载不解析。
     * ③ **每源 TTL**：[useTtl] 为真时（静默刷新）刚抓过的源整轮跳过；手动下拉不跳过。
     * ④ **增量入库**：每抓完一个源就合并上屏，不再等整轮结束。
     *
     * 竞赛平台**不再**逐条补详情（比赛窗口改由点开正文时顺手补），刷新不再拖 6×400ms。
     */
    suspend fun refresh(
        useTtl: Boolean = false,
        onPlan: (Int) -> Unit = {},
        onProgress: (SyncProgress) -> Unit = {},
    ): SyncReport = withContext(Dispatchers.IO) {
        // 票 20 / D1：整次刷新计时（给「抓取优化」留基线）
        val refreshStart = System.nanoTime()

        // 先探网络身份：校外时校内源**没有路**（教育网 IPv6 出不去），直接跳过，
        // 不让 9 个源各等 15 秒超时 —— 那是「一片红」的真正来源（2026-11-20 实测）。
        val campusOk = CampusZone.detect() == CampusZone.Zone.Campus
        val now = System.currentTimeMillis()

        val results = mutableListOf<SourceResult>()
        val skipped = mutableListOf<SourceResult>()
        val plan = mutableListOf<FeedSource>()
        for (src in FeedSources.ALL.filter { it.enabled }) {
            if (src.campusOnly && !campusOk) {
                DebugLog.log("FEED", src.name + "：校外网络，跳过（需校园网 / 学校 WebVPN）")
                skipped += SourceResult(src.key, 0, 0, skipped = "需校园网")
                continue
            }
            if (useTtl) {
                val lastOk = prefs.feedSourceOkAt(src.key)
                val ttl = if (src.campusOnly) TTL_CAMPUS_MS else TTL_REMOTE_MS
                if (lastOk > 0L && now - lastOk < ttl) {
                    DebugLog.log("FEED", src.name + "：" + ((now - lastOk) / 1000) + "s 前刚抓过，TTL 内跳过")
                    // 记一条「本轮没请求」，而不是悄悄消失：否则界面只能说「已是最新」，
                    // 把「没检查」说成了「检查过且没变化」（2026-12-11）
                    results += SourceResult(src.key, 0, 0, ttlSkipped = true)
                    continue
                }
            }
            plan += src
        }

        val total = plan.size
        val indexOf = plan.withIndex().associate { it.value.key to it.index }
        onPlan(total)
        var done = 0
        val chan = Channel<Triple<Int, FeedSource, Fetched>>(Channel.UNLIMITED)

        coroutineScope {
            // 单一消费者：合并 + 上报进度都串行做，StateFlow 不会被并发写花
            val consumer = launch {
                for ((idx, src, f) in chan) {
                    val added = if (f.items.isEmpty()) 0 else mergeInto(f.items)
                    results += f.result.copy(added = added)
                    done++
                    onProgress(SyncProgress(done, total, idx, src.name, f.result.error == null))
                }
            }
            val jobs = plan.groupBy { hostOf(it.listUrl) }.map { (_, srcs) ->
                async(Dispatchers.IO) {
                    for (src in srcs) chan.send(Triple(indexOf.getValue(src.key), src, fetchOne(src)))
                }
            }
            jobs.awaitAll()
            chan.close()
            consumer.join()
        }
        results += skipped

        val totalMs = (System.nanoTime() - refreshStart) / 1_000_000
        val okCount = results.count { it.error == null && it.skipped == null && !it.ttlSkipped }
        val ttlCount = results.count { it.ttlSkipped }
        DebugLog.log(
            "FEED",
            "刷新总计 " + totalMs + "ms · " + results.size + " 源（成功 " + okCount +
                " / 失败 " + results.count { it.error != null } + " / 跳过 " + skipped.size +
                " / 缓存期内跳过 " + ttlCount +
                "）· 新增 " + results.sumOf { it.added } + " 条，本地共 " + _items.value.size + " 条",
        )
        SyncReport(results, System.currentTimeMillis(), totalMs)
    }

    /** 单源抓取产物：解析出的条目 + 该源的结果行（失败时条目为空） */
    private data class Fetched(val items: List<FeedItem>, val result: SourceResult)

    /** 负状态翻译成能看懂的失败原因（界面据此分档，不要把解压失败说成没连网） */
    private fun statusText(status: Int): String = when (status) {
        FeedHttp.STATUS_BLOCKED -> "地址被拦下"
        FeedHttp.STATUS_TOO_LARGE -> "响应超过大小上限"
        FeedHttp.STATUS_BAD_ENCODING -> "响应解压失败"
        else -> "HTTP " + status
    }

    /** 取列表页地址的主机名（分组并发用；解析不了就归到空串组，一样能跑） */
    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url).host.orEmpty().lowercase() }.getOrDefault("")

    /** 抓一个源：条件请求 → 翻页 → 解析。**永不抛**，失败写成 [SourceResult.error]。 */
    private suspend fun fetchOne(src: FeedSource): Fetched {
        val srcStart = System.nanoTime()
        val attemptAt = System.currentTimeMillis()
        return runCatching {
            // 注意：TTL 跳过（静默刷新）不写 feedSourceAttemptAt ——
            // 没发请求就不算「尝试」，否则「上次尝试」会被误读成刚抓过
            prefs.setFeedSourceAttemptAt(src.key, attemptAt)
            val first = FeedHttp.get(
                src.listUrl,
                etag = prefs.feedEtag(src.key),
                lastModified = prefs.feedLastModified(src.key),
            )
            if (first.status == 304) {
                // 内容没变：不算失败、不下载、不解析
                prefs.setFeedSourceOkAt(src.key, System.currentTimeMillis())
                prefs.setFeedSourceFailStreak(src.key, 0)
                val ms = (System.nanoTime() - srcStart) / 1_000_000
                DebugLog.log("FEED", src.name + "：304 未改动（" + ms + "ms）")
                return Fetched(emptyList(), SourceResult(src.key, 0, 0, notModified = true))
            }
            require(first.status in 200..299) { statusText(first.status) }
            prefs.setFeedEtag(src.key, first.etag)
            prefs.setFeedLastModified(src.key, first.lastModified)

            // 主页 + 已实测翻页语义的额外页（串行、页间 400ms，单页失败不拖垮整源）
            val pages = mutableListOf(first)
            for (u in src.extraPages) {
                delay(400)
                val resp = runCatching { FeedHttp.get(u) }.getOrNull()
                if (resp != null && resp.status in 200..299) pages += resp
            }

            val list = LinkedHashMap<String, FeedItem>()
            for (resp in pages) {
                val parsed = when (src.kind) {
                    "generic" -> FeedParser.parseListGeneric(resp.body, resp.finalUrl, src)
                    "cxcy" -> FeedParser.parseListCxcy(resp.body, resp.finalUrl, src)
                    "tw" -> FeedParser.parseListTw(resp.body, resp.finalUrl, src)
                    "cahe" -> FeedParser.parseListCahe(resp.body, resp.finalUrl, src)
                    "jingsai" -> FeedParser.parseListJingsai(resp.body, resp.finalUrl, src)
                    else -> FeedParser.parseList(resp.body, resp.finalUrl, src)
                }
                parsed.forEach { list.putIfAbsent(it.key, it) }
            }
            val items = list.values.toList()
            require(items.isNotEmpty()) { "解析出 0 条（页面结构可能变了）" }

            // 解析质量哨兵（2026-12-15）：条数骤降 / 日期全空 / 标题塔缩 / cxcy 字段漂移。
            // 只报警、不补数据、不删旧数据
            val findings = FeedQuality.inspect(src.kind, items, prefs.feedSourceLastCount(src.key))
            findings.forEach { DebugLog.warn("FEED", src.name + "：" + it.message) }
            prefs.setFeedSourceLastCount(src.key, items.size)

            prefs.setFeedSourceOkAt(src.key, System.currentTimeMillis())
            prefs.setFeedSourceFailStreak(src.key, 0)
            val ms = (System.nanoTime() - srcStart) / 1_000_000
            DebugLog.log("FEED", src.name + "：" + ms + "ms · " + pages.size + " 页 · " + items.size + " 条")
            Fetched(
                items,
                SourceResult(
                    src.key,
                    items.size,
                    0,
                    warning = findings.joinToString("；") { it.message }.ifBlank { null },
                ),
            )
        }.getOrElse { e ->
            val m = e.message ?: e.javaClass.simpleName
            val ms = (System.nanoTime() - srcStart) / 1_000_000
            val streak = prefs.feedSourceFailStreak(src.key) + 1
            prefs.setFeedSourceFailStreak(src.key, streak)
            // 重定向到白名单外 / 非 2xx / 超时 / 解析出 0 条都会走到这里
            DebugLog.error("FEED", src.name + " 失败（" + ms + "ms，连续 " + streak + " 次）：" + m)
            Fetched(emptyList(), SourceResult(src.key, 0, 0, m))
        }
    }

    /**
     * 把一批新解析的条目并进本地快照并写盘。
     *
     * 整段持 [stateMutex]（A1 修复核心）：刷新期间用户点开的已读/收藏/正文标记不会被冲掉。
     * @return 本批真正新增的条数
     */
    private suspend fun mergeInto(items: List<FeedItem>): Int = stateMutex.withLock {
        val existing = _items.value.associateBy { it.key }.toMutableMap()
        var fresh = 0
        for (item in items) {
            val old = existing[item.key]
            if (old == null) {
                existing[item.key] = item
                fresh++
            } else {
                // 保留本地状态（已读/收藏/正文/补全过的标题）；
                // 平台自报状态会随时间变（比赛中→已结束），以最新抓取为准
                existing[item.key] = old.copy(
                    title = if (old.bodyFetched) old.title else item.title,
                    summary = item.summary.ifBlank { old.summary },
                    publishedAt = item.publishedAt.ifBlank { old.publishedAt },
                    url = item.url.ifBlank { old.url },
                    urlAlt = item.urlAlt.ifBlank { old.urlAlt },
                    deadline = item.deadline.ifBlank { old.deadline },
                    regStart = item.regStart.ifBlank { old.regStart },
                    contestStart = item.contestStart.ifBlank { old.contestStart },
                    contestEnd = item.contestEnd.ifBlank { old.contestEnd },
                    organizer = item.organizer.ifBlank { old.organizer },
                    platformState = item.platformState.ifBlank { old.platformState },
                )
            }
        }
        val sorted = existing.values
            .sortedWith(
                // 无日期条目（我爱竞赛网）按首见时间参与主排序，不永远沉底（评审 C7）
                compareByDescending<FeedItem> { it.publishedAt.ifBlank { "0000" } }
                    .thenByDescending { it.firstSeenAt },
            )
            .take(MAX_ITEMS)
        _items.value = sorted
        store.saveItems(sorted)
        fresh
    }

    // ── 正文（按需 + 永久缓存）───────────────────────────

    /**
     * 取正文：**先查本地缓存，没有再抓**。
     *
     * @return 正文纯文本；抓不到返回空串（正文可能是 PDF，需要用户点「查看原文」）
     */
    suspend fun ensureBody(item: FeedItem): BodyPayload = withContext(Dispatchers.IO) {
        // ① 命中缓存 —— 这就是「下一个人直接能看」
        store.body(item.key)?.let { cached ->
            if (!item.bodyFetched) updateItem(item.key) { it.copy(bodyFetched = true) }
            return@withContext cached
        }

        // ② 没命中，抓。先试静态页，失败再试备用地址
        // tw 也是博达 VSB 站群（vsb_content 正文）；其余非 vsb 族走通用正文提取
        val kind = FeedSources.byKey(item.sourceKey)?.kind
        val generic = kind != null && kind != "vsb" && kind != "tw"
        val candidates = listOf(item.url, item.urlAlt).filter { it.isNotBlank() }.distinct()
        for (u in candidates) {
            val resp = runCatching { FeedHttp.get(u) }.getOrNull() ?: continue
            if (resp.status !in 200..299) continue

            val payload = when {
                // 我爱竞赛网：精确切 article_content，别让侧栏推荐混进正文
                kind == "jingsai" -> FeedParser.parseBodyJingsai(resp.body, resp.finalUrl)
                generic -> {
                    // 就业信息网正文藏在 base64→zlib→base64 里（2026-11-21 实测），
                    // 先解包再当 HTML 解析；解不开自然退回普通提取。
                    val decoded = if (item.sourceKey == "jy") FeedParser.decodeJyBody(resp.body) else ""
                    if (decoded.isNotBlank()) {
                        FeedParser.parseBodyGeneric(decoded, resp.finalUrl)
                    } else {
                        FeedParser.parseBodyGeneric(resp.body, resp.finalUrl)
                    }
                }
                else -> FeedParser.parseBody(resp.body, resp.finalUrl)
            }
            if (!payload.hasUsableContent) continue

            store.saveBody(item.key, payload)

            // 顺带把被 CMS 截断的标题补全；竞赛条目顺手捞一下报名截止日
            val fullTitle = FeedParser.parseArticleTitle(resp.body)
            // 列表只显示「12-02」这种月日、拿不到年份的源（教务处），进详情补全
            val detailDate = if (item.publishedAt.isBlank()) FeedParser.parseArticleDate(resp.body) else ""
            val deadline = if (item.category == "竞赛") FeedParser.extractDeadline(payload.text) else ""
            // 竞赛平台详情：补「比赛窗口」（列表只有报名窗口）
            val comp = if (kind == "cxcy") {
                runCatching { FeedParser.parseCxcyDetail(resp.body) }.getOrDefault(FeedParser.CompInfo())
            } else null
            // 我爱竞赛网：列表没日期，进详情才拿得到发布时间与摘要
            val jm = if (kind == "jingsai") FeedParser.parseJingsaiMeta(resp.body) else null
            updateItem(item.key) { old ->
                val bodySummary = FeedSummary.clean(payload.text)
                old.copy(
                    title = if (old.titleTruncated && fullTitle.length > old.title.length) fullTitle else old.title,
                    summary = if (old.summary.length < 12) {
                        FeedSummary.clean(jm?.first.orEmpty()).ifBlank { bodySummary }
                    } else old.summary,
                    publishedAt = old.publishedAt.ifBlank { jm?.second.orEmpty() }.ifBlank { detailDate },
                    bodyFetched = true,
                    deadline = old.deadline.ifBlank { deadline },
                    contestStart = old.contestStart.ifBlank { comp?.contestStart.orEmpty() },
                    contestEnd = old.contestEnd.ifBlank { comp?.contestEnd.orEmpty() },
                    organizer = old.organizer.ifBlank { comp?.organizer.orEmpty() },
                )
            }
            DebugLog.log("FEED", "抓正文成功：${item.title.take(20)}… (${payload.text.length} 字 / 附件 ${payload.attachments.size} / 链接 ${payload.links.size})")
            FeedQuality.bodyWarnings(payload).forEach {
                DebugLog.warn("FEED", item.title.take(20) + "…：" + it.message)
            }
            return@withContext payload
        }

        // 抓不到新的：退回旧 schema 的缓存正文（2026-12-15）—— 总比空白强；下次打开仍会重抓
        store.staleBody(item.key)?.let { stale ->
            DebugLog.log("FEED", "抓正文失败，用旧版缓存兜底：${item.title.take(20)}…（${stale.text.length} 字）")
            if (!item.bodyFetched) updateItem(item.key) { it.copy(bodyFetched = true) }
            return@withContext stale
        }

        DebugLog.error("FEED", "抓正文失败：${item.title.take(20)}…（正文可能是 PDF 或页面改版）")
        BodyPayload()
    }

    fun hasBody(key: String): Boolean = store.hasBody(key)

    fun bodyCount(): Int = store.bodyCount()

    // ── 已读 / 收藏 ───────────────────────────────────────

    suspend fun markRead(key: String) = updateItem(key) {
        // 已读重读不刷新时间戳（评审 B8）：已读是状态，不是「最近读过」
        if (it.readAt == null) it.copy(readAt = System.currentTimeMillis()) else it
    }

    /**
     * 批量置已读（频道级 / 全局级共用）。
     * **一次状态发布 + 一次写盘** —— 逐条循环调 [updateItem] 会 N 次重写 items.json。
     * @param category null = 全部频道
     * @return 本次真正被标记的 key 集合（撤销用；空集合 = 没有未读）
     */
    suspend fun markReadBatch(category: String?): Set<String> = withContext(Dispatchers.IO) {
        stateMutex.withLock {
            val now = System.currentTimeMillis()
            val hit = mutableSetOf<String>()
            val updated = _items.value.map {
                if (it.readAt == null && (category == null || it.category == category)) {
                    hit += it.key
                    it.copy(readAt = now)
                } else it
            }
            if (hit.isNotEmpty()) {
                _items.value = updated
                store.saveItems(updated)
            }
            hit
        }
    }

    /** 批量恢复未读（撤销 / 长按「标为未读」）。同样一次写盘。 */
    suspend fun markUnreadBatch(keys: Set<String>) = withContext(Dispatchers.IO) {
        if (keys.isEmpty()) return@withContext
        stateMutex.withLock {
            val updated = _items.value.map { if (it.key in keys) it.copy(readAt = null) else it }
            _items.value = updated
            store.saveItems(updated)
        }
    }

    suspend fun markAllRead() = withContext(Dispatchers.IO) {
        markReadBatch(null)
        Unit
    }

    suspend fun toggleStar(key: String) = updateItem(key) { it.copy(starred = !it.starred) }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        stateMutex.withLock {
            store.clear()
            _items.value = emptyList()
        }
    }

    // ── 内部 ──────────────────────────────────────────────

    private suspend fun updateItem(key: String, block: (FeedItem) -> FeedItem) = withContext(Dispatchers.IO) {
        stateMutex.withLock {
            val updated = _items.value.map { if (it.key == key) block(it) else it }
            _items.value = updated
            store.saveItems(updated)
        }
    }

    companion object {
        /** 本地最多留多少条（几百 KB，够了；更老的靠正文缓存仍在） */
        private const val MAX_ITEMS = 800

        /** 静默刷新时校内源的 TTL：20 分钟内刚抓过就跳过 */
        private const val TTL_CAMPUS_MS = 20 * 60 * 1000L

        /** 静默刷新时校外源的 TTL：一小时内刚抓过就跳过 */
        private const val TTL_REMOTE_MS = 60 * 60 * 1000L
    }
}
