package cn.dkarbon.enroute.data.curriculum

import cn.dkarbon.enroute.data.SafeWrite
import cn.dkarbon.enroute.data.SyllabusContentState
import cn.dkarbon.enroute.data.UrpOnlineSyllabus
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 课程在线大纲的本机缓存层（2026-12-25）。
 *
 * ## 为什么不再用内置资产
 *
 * 旧版把全校 14 个学院 2066 门 2021 版大纲（4.19 MB `.br`）打进 APK，既占体积，
 * 又可能让学生看到**别课/别版本**的正文。现在只缓存**本人课程**、从教务
 * `GET /student/courseSelect/calendarSemesterCurriculum/syllabus_show` 按需取回的真实大纲。
 *
 * ## 落盘形态（`filesDir/curriculum_cache/syllabus/`）
 * ```
 * <kch>.json          中文大纲（dg）的结构化正文 + 元数据
 * <kch>.ywdg.json     英文大纲（ywdg，仅切英文时按需缓存）
 * meta.json           索引：kch / lang / state / fetchedAt / source / courseName / gradeLabel…
 * ```
 * 每个条目文件里同时带 [CachedSyllabusEntry] 的 kch/state/fetchedAt/source，独立可读；
 * `meta.json` 只是列表索引，坏了可以扫描条目文件重建。
 *
 * ## 状态诚实
 * - [SyllabusCacheState.READY]：正则解析出正文，`body` 就是该课自己的结构化大纲；
 * - [SyllabusCacheState.MISSING_ON_SERVER]：教务页面明确写「当前课程尚未填写教学大纲」，
 *   **照样落盘标记**，批量同步不会反复打接口；用户手动重新检查才重拉；
 * - [SyllabusCacheState.FAILED]：超时 / 未登录 / HTML 容器不认识等，不猜正文；
 *   下次同步会重试，绝不把失败写成空大纲；
 * - [SyllabusCacheState.NOT_CACHED] / [SyllabusCacheState.DOWNLOADING]：仅内存里的瞬时状态，不落盘。
 *
 * 纯 Kotlin（只用 `java.io.File` + kotlinx.serialization），JVM 单测直接跑真实临时目录。
 */
@Serializable
enum class SyllabusCacheState {
    /** 不在本机、也没有发起过下载（仅内存状态） */
    NOT_CACHED,

    /** 正在下载（仅内存状态，不落盘） */
    DOWNLOADING,

    /** 有正文 */
    READY,

    /** 教务明确未填写该语言的大纲（落盘标记，避免反复请求） */
    MISSING_ON_SERVER,

    /** 下载/解析失败，可重试；不会覆盖已有的有效正文 */
    FAILED;

    /** 磁盘上可以作为「已处理」跳过的状态：有正文或教务明确未填写 */
    val settledOnServer: Boolean get() = this == READY || this == MISSING_ON_SERVER
}

/** `meta.json` 里的一条 + 缓存页/搜索列表用的摘要；不携带正文。 */
@Serializable
data class SyllabusCacheMeta(
    val kch: String = "",
    val lang: String = "dg",
    val state: SyllabusCacheState = SyllabusCacheState.FAILED,
    /** 成功取得正文或明确未填写的时间（epoch ms；失败为 0） */
    val fetchedAt: Long = 0L,
    /** 最近一次尝试时间（成功/失败都记） */
    val lastAttemptAt: Long = 0L,
    /** 来源：`urp_syllabus_show`（教务在线大纲） */
    val source: String = "",
    val courseName: String = "",
    val gradeLabel: String = "",
    val sectionCount: Int = 0,
)

/** 单门课单个语言的缓存文件（结构化正文 + 元数据）。 */
@Serializable
data class CachedSyllabusEntry(
    val version: Int = 1,
    val kch: String = "",
    val lang: String = "dg",
    val state: SyllabusCacheState = SyllabusCacheState.FAILED,
    val fetchedAt: Long = 0L,
    val lastAttemptAt: Long = 0L,
    val source: String = "",
    val courseName: String = "",
    /** 失败时给人看的一句话（不含 cookie、URL 查询串、学号姓名） */
    val error: String = "",
    /** 有正文或明确未填写时的结构化结果；失败时为 null */
    val body: UrpOnlineSyllabus? = null,
) {
    fun toMeta(): SyllabusCacheMeta = SyllabusCacheMeta(
        kch = kch,
        lang = lang,
        state = state,
        fetchedAt = fetchedAt,
        lastAttemptAt = lastAttemptAt,
        source = source,
        courseName = courseName,
        gradeLabel = body?.gradeLabel.orEmpty(),
        sectionCount = body?.sections?.size?.takeIf { it > 0 } ?: body?.sectionTitles?.size ?: 0,
    )
}

@Serializable
data class SyllabusCacheIndex(
    val version: Int = 1,
    val updatedAt: Long = 0L,
    val entries: List<SyllabusCacheMeta> = emptyList(),
)

/** 单条读取结果：miss（无文件）/ corrupt（文件在但读不懂或不是这门课）/ hit。 */
data class CacheEntryRead(
    val entry: CachedSyllabusEntry? = null,
    val corrupt: Boolean = false,
)

/** 索引读取结果：corrupt=true 时上层保留旧列表并如实提示，不把空列表当「没有大纲」。 */
data class CacheIndexRead(
    val entries: List<SyllabusCacheMeta> = emptyList(),
    val corrupt: Boolean = false,
    val exists: Boolean = false,
)

/** 课程号归一：课表侧偶尔带课序号（`901040302_01`），缓存键只用课程号。 */
fun normalizeSyllabusCourseNo(raw: String): String {
    val t = raw.trim()
    if (t.isEmpty()) return ""
    return t.substringBefore('_').substringBefore(' ').trim()
}

/** 只接受 dg / ywdg，其余按 dg 处理（调用方本就不会传别的）。 */
fun normalizeSyllabusLang(lang: String): String = if (lang.trim() == "ywdg") "ywdg" else "dg"

class SyllabusCacheStore(root: File) {

    private val rootDir: File = root
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    companion object {
        const val DIR_NAME = "curriculum_cache/syllabus"
        const val SOURCE_URP = "urp_syllabus_show"
    }

    fun dirPath(): String = rootDir.absolutePath

    fun metaPath(): String = metaFile().absolutePath

    /**
     * 读一条缓存。
     *
     * 文件不存在 → miss；文件为空/坏 JSON/课程号或语言对不上 → `corrupt=true`。
     * 最后一条尤其重要：**绝不把别的课的文件当成这门课的大纲展示**。
     */
    @Synchronized
    fun readEntry(kch: String, lang: String = "dg"): CacheEntryRead {
        val k = normalizeSyllabusCourseNo(kch)
        val l = normalizeSyllabusLang(lang)
        if (k.isBlank()) return CacheEntryRead()
        val f = entryFile(k, l)
        val bak = File(f.parentFile, f.name + ".bak")
        if (!f.exists() && !bak.exists()) return CacheEntryRead()
        val text = SafeWrite.read(f)
        if (text.isNullOrBlank()) return CacheEntryRead(corrupt = true)
        val entry = runCatching {
            json.decodeFromString(CachedSyllabusEntry.serializer(), text)
        }.getOrNull() ?: return CacheEntryRead(corrupt = true)
        if (entry.kch != k || entry.lang != l) return CacheEntryRead(corrupt = true)
        return CacheEntryRead(entry = entry)
    }

    /** 写「有正文」或「教务明确未填写」。返回是否成功落盘。 */
    @Synchronized
    fun saveParsed(
        kch: String,
        lang: String,
        courseName: String,
        parsed: UrpOnlineSyllabus,
        fetchedAt: Long,
        source: String = SOURCE_URP,
    ): Boolean {
        val k = normalizeSyllabusCourseNo(kch)
        val l = normalizeSyllabusLang(lang)
        if (k.isBlank()) return false
        val state = if (parsed.state == SyllabusContentState.MISSING_ON_SERVER) {
            SyllabusCacheState.MISSING_ON_SERVER
        } else {
            SyllabusCacheState.READY
        }
        val oldName = readEntry(k, l).entry?.courseName.orEmpty()
        val entry = CachedSyllabusEntry(
            kch = k,
            lang = l,
            state = state,
            fetchedAt = fetchedAt,
            lastAttemptAt = fetchedAt,
            source = source,
            courseName = courseName.trim().ifBlank { oldName },
            error = "",
            body = parsed,
        )
        return writeEntry(entry, fetchedAt)
    }

    /**
     * 写失败标记。**不覆盖**已有的 READY / MISSING_ON_SERVER —— 刷新失败时旧正文仍可读。
     * @return 是否写了失败标记（旧有效缓存存在时返回 false，不落盘）
     */
    @Synchronized
    fun saveFailure(
        kch: String,
        lang: String,
        courseName: String,
        error: String,
        nowMs: Long,
        source: String = SOURCE_URP,
    ): Boolean {
        val k = normalizeSyllabusCourseNo(kch)
        val l = normalizeSyllabusLang(lang)
        if (k.isBlank()) return false
        val old = readEntry(k, l).entry
        if (old != null && old.state.settledOnServer) return false
        val entry = CachedSyllabusEntry(
            kch = k,
            lang = l,
            state = SyllabusCacheState.FAILED,
            fetchedAt = 0L,
            lastAttemptAt = nowMs,
            source = source,
            courseName = courseName.trim().ifBlank { old?.courseName.orEmpty() },
            error = error.trim().take(300),
            body = null,
        )
        return writeEntry(entry, nowMs)
    }

    /**
     * 读 `meta.json`。
     *
     * - 文件缺失（全新安装/清空后）→ 扫描目录（通常为空），`corrupt=false, exists=false`；
     * - 文件存在但读不懂 → `corrupt=true`，**不返回空列表冒充成功**；
     * - 正常 → entries 原样返回。
     */
    @Synchronized
    fun readIndex(): CacheIndexRead {
        val f = metaFile()
        val bak = File(f.parentFile, f.name + ".bak")
        if (!f.exists() && !bak.exists()) {
            return CacheIndexRead(entries = scanEntries().map { it.toMeta() }, corrupt = false, exists = false)
        }
        val text = SafeWrite.read(f)
        if (text.isNullOrBlank()) return CacheIndexRead(corrupt = true, exists = true)
        val idx = runCatching {
            json.decodeFromString(SyllabusCacheIndex.serializer(), text)
        }.getOrNull() ?: return CacheIndexRead(corrupt = true, exists = true)
        return CacheIndexRead(entries = idx.entries, corrupt = false, exists = true)
    }

    /** 目录里有多少个条目文件（不含 meta.json）。 */
    @Synchronized
    fun count(): Int = listEntryFiles().size

    /** 清空整个大纲缓存目录（含 .bak/.tmp 与 meta.json）。 */
    @Synchronized
    fun clear(): Boolean = runCatching {
        if (!rootDir.exists()) true else rootDir.deleteRecursively()
    }.getOrDefault(false)

    // ── 内部 ─────────────────────────────────────────────

    private fun metaFile(): File = File(rootDir, "meta.json")

    private fun entryFile(kch: String, lang: String): File {
        var key = kch.replace(Regex("[^A-Za-z0-9_-]"), "_")
        if (key.isBlank() || key == "meta") key = "_$key"
        val name = if (lang == "ywdg") "$key.ywdg.json" else "$key.json"
        return File(rootDir, name)
    }

    private fun writeEntry(entry: CachedSyllabusEntry, nowMs: Long): Boolean {
        val file = entryFile(entry.kch, entry.lang)
        val ok = SafeWrite.text(
            file,
            json.encodeToString(CachedSyllabusEntry.serializer(), entry),
        )
        if (!ok) return false
        // 索引失败不影响正文可读（readIndex 在 meta 缺失时会扫描条目文件）；
        // 但正常路径仍尽量把 meta.json 同步好。
        runCatching { upsertMeta(entry.toMeta(), nowMs) }
        return true
    }

    private fun upsertMeta(meta: SyllabusCacheMeta, nowMs: Long) {
        val current = entriesForWrite()
        val next = (current.filterNot { it.kch == meta.kch && it.lang == meta.lang } + meta)
            .sortedWith(compareBy({ if (it.lang == "dg") 0 else 1 }, { it.kch }))
        val idx = SyllabusCacheIndex(updatedAt = nowMs, entries = next)
        SafeWrite.text(metaFile(), json.encodeToString(SyllabusCacheIndex.serializer(), idx))
    }

    private fun entriesForWrite(): List<SyllabusCacheMeta> {
        val f = metaFile()
        val bak = File(f.parentFile, f.name + ".bak")
        if (f.exists() || bak.exists()) {
            val text = SafeWrite.read(f)
            val idx = text?.let {
                runCatching { json.decodeFromString(SyllabusCacheIndex.serializer(), it) }.getOrNull()
            }
            if (idx != null) return idx.entries
        }
        return scanEntries().map { it.toMeta() }
    }

    private fun listEntryFiles(): List<File> =
        rootDir.listFiles { f ->
            f.isFile && f.name.endsWith(".json") && f.name != "meta.json"
        }?.toList().orEmpty()

    private fun scanEntries(): List<CachedSyllabusEntry> =
        listEntryFiles().mapNotNull { f ->
            val text = SafeWrite.read(f) ?: return@mapNotNull null
            runCatching {
                json.decodeFromString(CachedSyllabusEntry.serializer(), text)
            }.getOrNull()?.takeIf { it.kch.isNotBlank() }
        }.distinctBy { it.kch to it.lang }
}
