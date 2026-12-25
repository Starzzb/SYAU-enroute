package cn.dkarbon.enroute.data.curriculum

import android.content.Context
import cn.dkarbon.enroute.data.DebugLog
import kotlinx.serialization.json.JsonElement
import org.brotli.dec.BrotliInputStream

/**
 * 内置培养方案资产的读取层（票 09 / 2026-11-17 合包改造）。
 *
 * 2026-12-25 起**课程大纲不再内置**：`assets/curriculum/syllabus/`（14 个学院 2066 门，
 * 4,185,043 B ≈ 4.19 MB）已删除，大纲改为登录后从教务 `syllabus_show` 按需下载到
 * `filesDir/curriculum_cache/syllabus/`（见 [SyllabusCacheStore] / [UrpSyllabusRepository]）。
 *
 * ## 保留下来的资产形态（`assets/curriculum/`）
 * ```
 * plans/index.json.br               168 份方案索引（按年份分组，带 line）
 * plans/pool.json.br                5574 条课程行共享池（一整行 JSON 数组）
 * plans/<年>.jsonl.br               2023/2024/2025 年包，一行一份方案，课程只存池下标
 * ```
 * 全部 brotli q11 压过（171 KB）。为什么这么切见 `docs/规划-课程大纲内嵌压缩.md`。
 *
 * ## 纪律
 * 1. **按需读**：索引读一次留内存；方案包按行取，一年包留内存；
 * 2. **只在 IO 线程调**：主线程调用直接拒绝并记日志，绝不卡帧；
 * 3. 读不到就返回 null / 空，由界面说「没读到」，不抛异常；
 * 4. 数据诚实：池下标越界就保留原值（该行解析成空课程），**不拿相邻行冒充**。
 */
class CurriculumAssets(private val ctx: Context) {

    private val appCtx = ctx.applicationContext
    private val dir = "curriculum"

    private var cachedPlanIndex: PlanIndex? = null
    private var planLineByKey: Map<String, Int>? = null

    /** 课程行池（解压后是 5574 个 JsonElement，约 3 MB；只在读方案时才有） */
    private var poolRows: List<JsonElement>? = null

    private var yearCacheYear: String = ""
    private var yearCacheLines: List<String> = emptyList()

    // ── 索引 ──────────────────────────────────────────────

    /** 读培养方案索引（168 份，按年份分组） */
    fun index(): PlanIndex? = synchronized(this) {
        cachedPlanIndex?.takeIf { !it.isEmpty }?.let { return it }
        val idx = readText("plans/index.json.br")?.let(CurriculumParse::index)
            ?: return null
        if (idx.isEmpty) return null
        cachedPlanIndex = idx
        planLineByKey = buildMap {
            idx.byYear.forEach { (year, list) ->
                list.forEach { e -> if (e.line >= 0) put("$year|${e.id}", e.line) }
            }
        }
        idx
    }

    /**
     * 读某个专业的方案。
     *
     * @param id 索引里的 id（`CurriculumParse` 的命名口径，含实验班后缀）
     */
    fun plan(year: String, id: String): CurriculumPlan? {
        val y = year.trim()
        val key = id.trim()
        if (y.isBlank() || key.isBlank()) return null

        val line = synchronized(this) { planLineByKey?.get("$y|$key") } ?: planLineOf(y, key)
        if (line != null && line >= 0) {
            val text = yearLines(y)?.getOrNull(line)
            if (text != null) {
                val pool = pool() ?: emptyList()
                return CurriculumParse.plan(text, pool).takeIf { !it.isEmpty }
            }
        }
        // 兼容旧资产（`plan_<年>_<id>.json`）：换了包但文件名还在时仍能读
        val legacy = readText(CurriculumParse.fileName(y, key)) ?: return null
        return CurriculumParse.plan(legacy).takeIf { !it.isEmpty }
    }

    // ── 包读取 ────────────────────────────────────────────

    /** 某年方案包的行（只缓存一年；切年就重解，1 MB 级的活儿） */
    private fun yearLines(year: String): List<String>? = synchronized(this) {
        if (yearCacheYear == year && yearCacheLines.isNotEmpty()) return yearCacheLines
        val text = readText("plans/$year.jsonl.br") ?: return null
        val lines = text.split('\n')
        yearCacheYear = year
        yearCacheLines = lines
        lines
    }

    private fun pool(): List<JsonElement>? = synchronized(this) {
        poolRows?.let { return it }
        val text = readText("plans/pool.json.br") ?: return null
        val rows = CurriculumParse.pool(text)
        if (rows.isEmpty()) return null
        poolRows = rows
        rows
    }

    private fun planLineOf(year: String, id: String): Int? {
        index() ?: return null
        return synchronized(this) { planLineByKey?.get("$year|$id") }
    }

    /**
     * 读一个 brotli 资产并解成文本。
     *
     * 资产是 `.br` 且 `build.gradle.kts` 里声明了 `noCompress("br")` —— 进包时不再 deflate，
     * 所以这里拿到的是**原始 brotli 流**，必须走 [BrotliInputStream]。
     */
    private fun readText(name: String): String? {
        // 主线程守卫：宁可这次不显示，也不要为了解压卡帧
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            DebugLog.error("CURRICULUM", "在主线程读资产 $name —— 已拒绝（必须在 IO 线程）")
            return null
        }
        val startedAt = System.currentTimeMillis()
        val text = runCatching {
            appCtx.assets.open("$dir/$name").use { input ->
                BrotliInputStream(input).use { br ->
                    br.readBytes().toString(Charsets.UTF_8)
                }
            }
        }.onFailure {
            DebugLog.error("CURRICULUM", "读资产失败 $name：${it.javaClass.simpleName} ${it.message}")
        }.getOrNull()
        // 粗粒度耗时：只报档位，不报毫秒数（毫秒数能和别的数据对上号）
        cn.dkarbon.enroute.data.telemetry.Telemetry.record(
            "perf.asset_read",
            mapOf(
                "asset" to assetBucket(name),
                "ms" to cn.dkarbon.enroute.data.telemetry.Telemetry.bucketAssetMs(
                    System.currentTimeMillis() - startedAt,
                ),
            ),
        )
        return text
    }

    private fun assetBucket(name: String): String = when {
        name.contains("pool") -> "pool"
        else -> "plan"
    }
}
