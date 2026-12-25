package cn.dkarbon.enroute.data.curriculum

import cn.dkarbon.enroute.data.Course
import cn.dkarbon.enroute.data.HistoryEntry
import cn.dkarbon.enroute.data.InstructionPlanCourse
import cn.dkarbon.enroute.data.SyllabusContentState
import cn.dkarbon.enroute.data.UrpOnlineSyllabus
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import java.io.File

/** 课程集合里的一门课（只带同步需要的课程号与课程名，不把别人的成绩/课表带进来）。 */
data class SyllabusCourseRef(
    val courseNo: String = "",
    val name: String = "",
)

/** 后台批量同步的护栏：串行、有间隔、每轮有上限，可中断可续传。 */
object SyllabusBatchPolicy {
    /** 单轮最多处理多少门新课程（计划 82 + 课表 + 历史课表一般够用；超出留到下次/手动） */
    const val MAX_COURSES_PER_RUN = 120

    /** 相邻两门之间的额外间隔（[cn.dkarbon.enroute.data.UrpThrottle] 之外再拉开的节奏） */
    const val GAP_MS = 350L
}

/** 课程集合的合并与去重（纯函数，JVM 单测直接打）。 */
object SyllabusCourseSet {

    fun fromTimetable(courses: List<Course>): List<SyllabusCourseRef> =
        courses.map { c ->
            SyllabusCourseRef(normalizeSyllabusCourseNo(c.courseNo), c.name.trim())
        }.filter { it.courseNo.isNotBlank() }

    fun fromPlan(courses: List<InstructionPlanCourse>): List<SyllabusCourseRef> =
        courses.map { c ->
            SyllabusCourseRef(normalizeSyllabusCourseNo(c.courseNo), c.courseName.trim())
        }.filter { it.courseNo.isNotBlank() }

    /**
     * 按课程号合并去重（保持第一次出现的顺序）。
     * 先课表 → 再培养计划 → 再历史课表；后面出现的同名课只用来补全前面缺的课程名，不覆盖已有名字。
     */
    fun merge(vararg sources: List<SyllabusCourseRef>): List<SyllabusCourseRef> {
        val out = LinkedHashMap<String, SyllabusCourseRef>()
        for (src in sources) {
            for (raw in src) {
                val no = normalizeSyllabusCourseNo(raw.courseNo)
                if (no.isBlank()) continue
                val name = raw.name.trim()
                val prev = out[no]
                if (prev == null) {
                    out[no] = SyllabusCourseRef(no, name)
                } else if (prev.name.isBlank() && name.isNotBlank()) {
                    out[no] = prev.copy(name = name)
                }
            }
        }
        return out.values.toList()
    }

    /**
     * 这一轮真正要下载的队列：
     * - 只处理中文 `dg`（英文 `ywdg` 由用户切英文时按需拉）；
     * - 已有正文（READY）或教务明确未填写（MISSING_ON_SERVER）→ 跳过，避免反复打扰教务；
     * - 没缓存过 / 上次失败（FAILED）→ 进入队列，最多 [max] 条。
     */
    fun pendingDg(
        all: List<SyllabusCourseRef>,
        cachedStates: Map<String, SyllabusCacheState>,
        max: Int = SyllabusBatchPolicy.MAX_COURSES_PER_RUN,
    ): List<SyllabusCourseRef> {
        if (max <= 0) return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<SyllabusCourseRef>()
        for (ref in all) {
            val no = normalizeSyllabusCourseNo(ref.courseNo)
            if (no.isBlank() || !seen.add(no)) continue
            val st = cachedStates[no]
            if (st != null && st.settledOnServer) continue
            out.add(SyllabusCourseRef(no, ref.name.trim()))
            if (out.size >= max) break
        }
        return out
    }
}

/** 历史课表缓存里的课程号（只读 history 目录下的 JSON 缓存，不发网络、不缓存他人课表）。 */
object HistorySyllabusCourses {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun read(historyDir: File): List<SyllabusCourseRef> {
        if (!historyDir.isDirectory) return emptyList()
        val files = historyDir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
            ?.sortedBy { it.name }.orEmpty()
        val all = ArrayList<SyllabusCourseRef>()
        for (f in files) {
            val entry = runCatching {
                json.decodeFromString(HistoryEntry.serializer(), f.readText())
            }.getOrNull() ?: continue
            all.addAll(SyllabusCourseSet.fromTimetable(entry.timetable.courses))
        }
        return SyllabusCourseSet.merge(all)
    }
}

/** 本机已缓存大纲的本地筛选（搜索不联网、不查内置全集，只查自己的缓存）。 */
object SyllabusCacheFilters {
    fun uiList(metas: List<SyllabusCacheMeta>, query: String): List<SyllabusCacheMeta> {
        val q = query.trim().lowercase()
        return metas.asSequence()
            .filter { it.lang == "dg" }
            .filter { it.state != SyllabusCacheState.DOWNLOADING && it.state != SyllabusCacheState.NOT_CACHED }
            .filter { m ->
                q.isBlank() ||
                    m.courseName.lowercase().contains(q) ||
                    m.kch.lowercase().contains(q)
            }
            .sortedWith(compareBy({ it.courseName.ifBlank { it.kch } }, { it.kch }))
            .toList()
    }
}

/** 缓存页 / 大纲浮层用的小文案。 */
object SyllabusCacheLabels {
    fun langLabel(lang: String): String = if (lang == "ywdg") "英文大纲" else "中文大纲"

    fun stateLabel(meta: SyllabusCacheMeta): String = when (meta.state) {
        SyllabusCacheState.READY ->
            if (meta.lang == "ywdg") "英文大纲已缓存" else "中文大纲已缓存"
        SyllabusCacheState.MISSING_ON_SERVER ->
            if (meta.lang == "ywdg") "英文大纲教务未填写" else "中文大纲教务未填写"
        SyllabusCacheState.FAILED -> "下载失败 · 可重试"
        SyllabusCacheState.DOWNLOADING -> "下载中"
        SyllabusCacheState.NOT_CACHED -> "未缓存"
    }

    fun sourceLabel(source: String): String = when {
        source.isBlank() -> "本机缓存"
        source == SyllabusCacheStore.SOURCE_URP -> "教务在线大纲 syllabus_show"
        else -> source
    }
}

sealed class SyllabusLoadResult {
    /** 有正文；[fromCache]=true 表示这次没发网络，直接读的本机缓存 */
    data class Content(
        val entry: CachedSyllabusEntry,
        val fromCache: Boolean,
    ) : SyllabusLoadResult()

    /** 教务明确未填写（MISSING_ON_SERVER）；也是有效结果，不重复抓 */
    data class EmptyOnServer(
        val entry: CachedSyllabusEntry,
        val fromCache: Boolean,
    ) : SyllabusLoadResult()

    /**
     * 失败。若 [cached] 非空（旧的有效缓存还在），界面应继续显示旧值并加一句刷新失败提示；
     * 否则界面显示明确失败与重试。
     */
    data class Failed(
        val message: String,
        val cached: CachedSyllabusEntry? = null,
        val corruptCache: Boolean = false,
    ) : SyllabusLoadResult()
}

/**
 * 大纲缓存的读写 + 单门加载编排（纯 Kotlin，网络动作由调用方以 lambda 注入，方便 JVM 单测）。
 *
 * 状态机：
 * - 缓存命中 READY → 直接返回正文，不发网络；
 * - 缓存命中 MISSING_ON_SERVER 且未强制刷新 → 返回明确空，不发网络；
 * - 未缓存 / FAILED / 强制刷新 → 调 [fetch]；
 *   - 返回解析结果 → 写盘并返回 READY 或 MISSING_ON_SERVER；
 *   - 返回 null（HTML 容器不认识）或抛异常 → 写 FAILED 标记（但不覆盖旧的有效正文），返回 [SyllabusLoadResult.Failed]。
 */
class UrpSyllabusRepository(
    private val store: SyllabusCacheStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    fun peek(kch: String, lang: String = "dg"): CacheEntryRead = store.readEntry(kch, lang)

    fun listMetas(): CacheIndexRead = store.readIndex()

    fun clear(): Boolean = store.clear()

    fun dirPath(): String = store.dirPath()

    suspend fun load(
        kch: String,
        lang: String,
        courseName: String,
        force: Boolean = false,
        fetch: suspend () -> UrpOnlineSyllabus?,
        describeError: (Throwable) -> String = { it.message ?: "下载失败" },
        /** 落盘前再确认一次账号/代次没变（换账号、清数据后旧请求返回不得写回上一个人的大纲） */
        shouldCommit: () -> Boolean = { true },
    ): SyllabusLoadResult {
        val k = normalizeSyllabusCourseNo(kch)
        val l = normalizeSyllabusLang(lang)
        if (k.isBlank()) return SyllabusLoadResult.Failed("课程号缺失，无法请求大纲")

        val read = store.readEntry(k, l)
        val old = read.entry
        val oldUsable = old != null && (
            old.state == SyllabusCacheState.MISSING_ON_SERVER ||
                (old.state == SyllabusCacheState.READY && old.body != null)
            )
        if (!force) {
            if (old != null && old.state == SyllabusCacheState.READY && old.body != null) {
                return SyllabusLoadResult.Content(old, fromCache = true)
            }
            if (old != null && old.state == SyllabusCacheState.MISSING_ON_SERVER) {
                return SyllabusLoadResult.EmptyOnServer(old, fromCache = true)
            }
        }

        val parsed: UrpOnlineSyllabus? = try {
            fetch()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (!shouldCommit()) return SyllabusLoadResult.Failed("已停止，未写入本机缓存")
            return fail(k, l, courseName, describeError(t), old, oldUsable, read.corrupt)
        }

        if (!shouldCommit()) return SyllabusLoadResult.Failed("已停止，未写入本机缓存")

        if (parsed == null) {
            val why = "教务返回的大纲页面无法识别（可能页面改版或登录失效）"
            return fail(k, l, courseName, why, old, oldUsable, read.corrupt)
        }

        val state = if (parsed.state == SyllabusContentState.MISSING_ON_SERVER) {
            SyllabusCacheState.MISSING_ON_SERVER
        } else {
            SyllabusCacheState.READY
        }
        val now = clock()
        val saved = store.saveParsed(k, l, courseName, parsed, now)
        if (!saved) {
            if (oldUsable && old != null) {
                return SyllabusLoadResult.Failed("写入本机缓存失败，仍显示旧缓存", cached = old)
            }
            return SyllabusLoadResult.Failed("大纲已取到但写入本机缓存失败（存储不可用）")
        }
        val entry = store.readEntry(k, l).entry ?: CachedSyllabusEntry(
            kch = k,
            lang = l,
            state = state,
            fetchedAt = now,
            lastAttemptAt = now,
            source = SyllabusCacheStore.SOURCE_URP,
            courseName = courseName.trim(),
            body = parsed,
        )
        return if (state == SyllabusCacheState.READY) {
            SyllabusLoadResult.Content(entry, fromCache = false)
        } else {
            SyllabusLoadResult.EmptyOnServer(entry, fromCache = false)
        }
    }

    private fun fail(
        k: String,
        l: String,
        courseName: String,
        reason: String,
        old: CachedSyllabusEntry?,
        oldUsable: Boolean,
        corrupt: Boolean,
    ): SyllabusLoadResult.Failed {
        if (oldUsable && old != null) {
            return SyllabusLoadResult.Failed("刷新失败，仍显示本机缓存：$reason", cached = old)
        }
        store.saveFailure(k, l, courseName, reason, clock())
        val msg = if (corrupt) "本机缓存读取失败，重新下载也失败：$reason" else reason
        return SyllabusLoadResult.Failed(msg, cached = null, corruptCache = corrupt)
    }
}
