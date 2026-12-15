package cn.dkarbon.enroute.data.feed

import android.content.Context
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 资讯的本地存储。
 *
 * 布局（就是「以后搬服务器」时最省事的形态 —— 每条正文一个文件，
 * 增删改都是 O(1)，不用重写整包）：
 * ```
 * filesDir/feed/
 *   ├── items.json          列表元数据（标题/摘要/日期/已读/是否已有正文）
 *   └── bodies/
 *       ├── jwc_1250_10666.txt     ← 正文，抓一次永久留着
 *       └── …
 * ```
 *
 * 为什么正文单独存文本文件而不是塞进一个大 JSON：
 *   · 一次刷新只重写 items.json（几十 KB），不动正文
 *   · 正文是「点进去才抓、抓完永久存」的东西，和下一个人共享 —— 天然适合当缓存
 *   · 以后搬到服务器，这一层换成 HTTP 就是同一个契约（key → text）
 */
class FeedStore(ctx: Context) {

    private val dir = File(ctx.applicationContext.filesDir, "feed")
    private val itemsFile = File(dir, "items.json")
    private val bodiesDir = File(dir, "bodies")
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

    init {
        runCatching { bodiesDir.mkdirs() }
    }

    // ── 列表 ──────────────────────────────────────────────

    suspend fun loadItems(): List<FeedItem> = mutex.withLock { readItems() }

    suspend fun saveItems(items: List<FeedItem>) = mutex.withLock {
        runCatching {
            cn.dkarbon.enroute.data.SafeWrite.text(
                itemsFile,
                json.encodeToString(kotlinx.serialization.builtins.ListSerializer(FeedItem.serializer()), items),
            )
        }
        Unit
    }

    private fun readItems(): List<FeedItem> = runCatching {
        if (!itemsFile.exists()) return emptyList()
        json.decodeFromString(
            kotlinx.serialization.builtins.ListSerializer(FeedItem.serializer()),
            itemsFile.readText(),
        )
    }.getOrDefault(emptyList())

    // ── 正文（永久缓存）──────────────────────────────────

    /** 读缓存文件并解码（不管 schema 版本）；没有返回 null */
    private fun readBody(key: String): BodyPayload? = runCatching {
        val f = bodyFile(key)
        if (!f.exists() || f.length() == 0L) return null
        json.decodeFromString(BodyPayload.serializer(), f.readText())
    }.getOrNull()

    /**
     * 取已存的正文包（文本 + 链接 + 附件）；没有返回 null。
     * 命中就是「下一个人直接能看」。
     */
    fun body(key: String): BodyPayload? {
        val p = readBody(key) ?: return legacyBody(key)
        // 解析能力升级后，旧缓存当作未命中 —— 否则新字段永远是空的，
        // 详情页会一直显示旧结果（真机踩过：PDF 卡片出不来）。
        if (p.schema < BodyPayload.SCHEMA) return null
        return p
    }

    /**
     * 旧 schema 的缓存正文，**只用作网络抓取失败时的兜底**（2026-12-15）。
     *
     * schema 升级不再等于旧正文直接作废：抓不到新的（离线 / 站点挂了）时总比空白强。
     * 不当命中（下次打开仍会重抓），也不冒充新 schema。
     */
    fun staleBody(key: String): BodyPayload? {
        val p = readBody(key) ?: return null
        if (p.schema >= BodyPayload.SCHEMA) return null
        return p.takeIf { it.hasUsableContent }
    }

    /**
     * 早期只存纯文本的 `.txt` 缓存：**一律视为未命中**，顺手删掉。
     *
     * 那种缓存只有正文，没有 images / pdfUrl / attachmentsBlocked，
     * 读出来会让详情页显示半套内容 —— 不如重抓一次。
     */
    private fun legacyBody(key: String): BodyPayload? {
        runCatching {
            val f = File(bodiesDir, key.replace(Regex("""[^\w\-]"""), "_") + ".txt")
            if (f.exists()) f.delete()
        }
        return null
    }

    suspend fun saveBody(key: String, payload: BodyPayload) = mutex.withLock {
        runCatching {
            bodiesDir.mkdirs()
            // 落盘前盖版本号：调用方（解析器）不需要关心这个字段，
            // 但缓存闸门认它 —— 漏盖就会让这条缓存下一版立刻失效。
            val stamped = payload.copy(schema = BodyPayload.SCHEMA)
            cn.dkarbon.enroute.data.SafeWrite.text(bodyFile(key), json.encodeToString(BodyPayload.serializer(), stamped))
        }
        Unit
    }

    /**
     * 有没有**当前 schema** 的正文缓存。
     *
     * 不能只看文件在不在：解析能力升级后旧文件还在，`body()` 会按未命中处理，
     * 但 `hasBody()` 若说「有」，详情页就不显示加载骨架，先闪一屏「解析不了」。
     * 这里只读文件尾部（`schema` 是 JSON 最后一个字段），不做整份解析 ——
     * 这个函数在点开详情时同步调用，不能做重 IO。
     */
    fun hasBody(key: String): Boolean = runCatching {
        val f = bodyFile(key)
        if (!f.exists() || f.length() == 0L) {
            false
        } else {
            BodyPayload.storedSchema(readTail(f))?.let { it >= BodyPayload.SCHEMA } == true
        }
    }.getOrDefault(false)

    /** 读文件末尾 [TAIL_BYTES] 字节（UTF-8；可能从多字节字符中间切开，不影响 ASCII 的 schema 字段） */
    private fun readTail(f: File): String = java.io.RandomAccessFile(f, "r").use { raf ->
        val len = raf.length()
        val start = (len - TAIL_BYTES).coerceAtLeast(0L)
        val buf = ByteArray((len - start).toInt())
        raf.seek(start)
        raf.readFully(buf)
        String(buf, Charsets.UTF_8)
    }

    /** 正文文件数（调试/统计用） */
    fun bodyCount(): Int = runCatching { bodiesDir.listFiles()?.size ?: 0 }.getOrDefault(0)

    private fun bodyFile(key: String): File =
        File(bodiesDir, key.replace(Regex("""[^\w\-]"""), "_") + ".json")

    private companion object {
        /** 只够装下末尾的 `"schema":N}` 与一点正文收尾 */
        const val TAIL_BYTES = 128L
    }

    // ── 清理 ──────────────────────────────────────────────

    suspend fun clear() = mutex.withLock {
        runCatching {
            itemsFile.delete()
            bodiesDir.deleteRecursively()
            bodiesDir.mkdirs()
        }
        Unit
    }
}
