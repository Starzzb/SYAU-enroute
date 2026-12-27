package cn.dkarbon.enroute.data.map

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 用户标注（票 12 §7 —— **本票的核心功能**）。
 *
 * 主人原话：「支持用户点击添加字段图层所属的属性和添加字段」。
 * 于是：
 * - 固定字段：`名称`（文本）、`分类`（从 `manifest.kindLabels` 里选，改的是官方 `kind`）；
 * - 动态字段：用户自己加（`层数` / `所属单位` / …），**字段名全局共享** ——
 *   一个要素加了「层数」，所有要素都有这一列（别的要素值为空）；
 * - 落盘 `filesDir/map/edits.json`，**绝不改 assets**；
 * - 导出合并结果（GeoJSON + CSV），否则用户手填的字就被锁在手机里。
 *
 * 全部是纯函数 / 纯数据（IO 在 [MapEditsStore]），单测直接打。
 */
data class MapEdits(
    val schema: Int = SCHEMA,
    /** 这批标注是在哪版地图上做的（换图后用于「按 id 合并」的说明） */
    val mapVersion: String = "",
    /** 自定义字段名，**全局有序**（添加顺序） */
    val fieldOrder: List<String> = emptyList(),
    /** 要素 id → 该要素的标注（`name` / `kind` + 自定义字段平铺） */
    val features: Map<String, MapEdit> = emptyMap(),
) {
    val isEmpty: Boolean get() = features.isEmpty() && fieldOrder.isEmpty()

    /** 这条要素有没有任何标注 */
    fun editOf(id: String): MapEdit? = features[id]

    companion object {
        const val SCHEMA = 1
        /** 固定字段的保留名（自定义字段不能叫这些，否则会和固定字段打架） */
        val RESERVED = listOf("name", "kind", "id", "colorGroup", "color", "areaPx")

    /**
     * **派生量**：由几何算出来、服务端没有的东西（票 13 阶段 B 修正）。
     *
     * 与 [RESERVED] 的区别必须说清，否则会自相矛盾（曾经就是）：
     * - [RESERVED] = 「**不是自定义字段**」的键 → 解析 `edits.json` 时排除、字段列表里不出现。
     *   其中 `name` / `kind` 是**固定槽位**，但它们**是**一等可上传字段（众包最缺的就是它们）。
     * - `DERIVED` = 「**连上传都不该传**」的键 → 面积/颜色/色组/id 都是本地从几何算的，
     *   服务端没有几何，传上去没有意义，还会污染数据。
     */
    val DERIVED = listOf("id", "colorGroup", "color", "areaPx")
    }
}

/** 单个要素的标注：固定字段 + 自定义字段（`fields` 的键必在 [MapEdits.fieldOrder] 里） */
data class MapEdit(
    val name: String = "",
    val kind: String = "",
    /** 自定义字段：**键存在 = 用户显式填写/修改过（含空串表示用户清空了它，不回落内置值）** */
    val fields: Map<String, String> = emptyMap(),
    /** 用户显式覆盖/清空过固定名称（nameDraft 为空时也表示显式置空，而不是回落旧值） */
    val nameTouched: Boolean = false,
) {
    val isEmpty: Boolean get() = name.isBlank() && kind.isBlank() && fields.isEmpty() && !nameTouched
}

/**
 * 标注的读写（**契约里的 JSON 形态**）：
 *
 * ```jsonc
 * {"schema":1,"mapVersion":"2026.11.14-1",
 *  "fieldOrder":["层数","所属单位"],
 *  "features":{"f19":{"name":"九州体育场","kind":"sport","层数":"3","所属单位":"体育部"}}}
 * ```
 *
 * 自定义字段是**平铺**在要素对象里的（不套一层 `fields`），所以在 [MapEdits.RESERVED] 之外的键都算自定义字段。
 */
object MapEditsCodec {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = false }

    fun toJson(edits: MapEdits): String {
        val root = LinkedHashMap<String, JsonElement>()
        root["schema"] = JsonPrimitive(edits.schema)
        root["mapVersion"] = JsonPrimitive(edits.mapVersion)
        root["fieldOrder"] = JsonArray(edits.fieldOrder.map { JsonPrimitive(it) })
        val feats = LinkedHashMap<String, JsonElement>()
        edits.features.forEach { (id, e) ->
            val obj = LinkedHashMap<String, JsonElement>()
            if (e.name.isNotBlank() || e.nameTouched) obj["name"] = JsonPrimitive(e.name)
            if (e.kind.isNotBlank()) obj["kind"] = JsonPrimitive(e.kind)
            // 键在 fields 里即写入（空串也保留：表示用户显式清空/删除了该值）
            edits.fieldOrder.forEach { f ->
                if (e.fields.containsKey(f)) obj[f] = JsonPrimitive(e.fields[f] ?: "")
            }
            if (obj.isNotEmpty()) feats[id] = JsonObject(obj)
        }
        root["features"] = JsonObject(feats)
        return JsonObject(root).toString()
    }

    fun fromJson(text: String): MapEdits? {
        val o = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val schema = (o["schema"] as? JsonPrimitive)?.content?.toIntOrNull() ?: MapEdits.SCHEMA
        if (schema != MapEdits.SCHEMA) return null
        val fieldOrder = (o["fieldOrder"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content?.trim() }
            ?.filter { it.isNotBlank() }
            ?.distinct()
            .orEmpty()
        val features = LinkedHashMap<String, MapEdit>()
        (o["features"] as? JsonObject)?.forEach { (id, v) ->
            val fo = v as? JsonObject ?: return@forEach
            val fields = LinkedHashMap<String, String>()
            fo.forEach { (k, fv) ->
                if (k in MapEdits.RESERVED) return@forEach
                fields[k] = (fv as? JsonPrimitive)?.content.orEmpty()
            }
            val rawName = (fo["name"] as? JsonPrimitive)?.content.orEmpty()
            features[id] = MapEdit(
                name = rawName,
                kind = (fo["kind"] as? JsonPrimitive)?.content.orEmpty(),
                fields = fields,
                nameTouched = fo.containsKey("name") && rawName.isBlank(),
            )
        }
        // 字段表兜底：老文件里出现了字段表没有的列，也补进来（不丢用户的数据）
        val extra = features.values.flatMap { it.fields.keys }.distinct().filter { it !in fieldOrder }
        return MapEdits(
            schema = schema,
            mapVersion = (o["mapVersion"] as? JsonPrimitive)?.content?.trim().orEmpty(),
            fieldOrder = fieldOrder + extra,
            features = features,
        )
    }
}

/** 标注的增删改与合并（纯函数） */
object MapEditsOps {

    /** 加一个自定义字段（全局）：名字去空白、去重、不能撞保留名 */
    fun addField(edits: MapEdits, name: String): MapEdits {
        val n = name.trim().take(20)
        if (n.isBlank()) return edits
        if (n in MapEdits.RESERVED) return edits
        if (n in edits.fieldOrder) return edits
        return edits.copy(fieldOrder = edits.fieldOrder + n)
    }

    /** 删一个自定义字段（连带删所有要素该列的值） */
    fun removeField(edits: MapEdits, name: String): MapEdits {
        if (name !in edits.fieldOrder) return edits
        return edits.copy(
            fieldOrder = edits.fieldOrder.filter { it != name },
            features = edits.features.mapValues { (_, e) -> e.copy(fields = e.fields - name) }
                .filterValues { !it.isEmpty },
        )
    }

    /**
     * 设置固定/自定义字段的原始值：传什么存什么（允许空串占位以表示「本地显式清空 / 待删除标记」由 op 队列负责）。
     * 用户正在打字输入空格时绝不能 trim 掉字符（旧版 setName 每敲一个字就 trim，导致输入法中间空格永远打不进去）。
     */
    fun setName(edits: MapEdits, id: String, name: String): MapEdits =
        put(edits, id) { it.copy(name = name.take(120), nameTouched = true) }

    fun setKind(edits: MapEdits, id: String, kind: String): MapEdits =
        put(edits, id) { it.copy(kind = kind.take(30)) }

    /**
     * 设某要素某字段的值：**始终保留键**（哪怕是空串），不立即删除。
     * 否则用户清空格子准备重输时会被立刻回退成内置/共享旧值，永远改不动。
     */
    fun setField(edits: MapEdits, id: String, field: String, value: String): MapEdits {
        if (field !in edits.fieldOrder) return edits
        return put(edits, id) {
            it.copy(fields = it.fields + (field to value.take(200)))
        }
    }

    /** 放弃名称的本地覆盖，回落共享/内置名称（UI 点「还原」按钮时调用） */
    fun clearNameOverride(edits: MapEdits, id: String): MapEdits {
        val cur = edits.features[id] ?: return edits
        if (!cur.nameTouched && cur.name.isEmpty()) return edits
        return put(edits, id, compactAfter = true) { it.copy(name = "", nameTouched = false) }
    }

    /** 真正「放弃/删除本机这一格覆盖」时显式调用（UI 上的撤销覆盖按钮才用） */
    fun clearFieldOverride(edits: MapEdits, id: String, field: String): MapEdits {
        val cur = edits.features[id] ?: return edits
        if (field !in cur.fields) return edits
        return put(edits, id, compactAfter = true) { it.copy(fields = it.fields - field) }
    }

    private fun put(edits: MapEdits, id: String, compactAfter: Boolean = false, f: (MapEdit) -> MapEdit): MapEdits {
        if (id.isBlank()) return edits
        val cur = edits.features[id] ?: MapEdit()
        val next = f(cur)
        val features = if (compactAfter && next.isEmpty) edits.features - id else edits.features + (id to next)
        return edits.copy(features = features)
    }

    /**
     * 「空壳」清理：保存到磁盘/导入后压缩掉**完全没改过**的空壳条目。
     * 用户显式清空过的字段（`fields` 里存在空串键）不会被删。
     */
    fun compact(edits: MapEdits): MapEdits =
        edits.copy(features = edits.features.filterValues { !it.isEmpty })

    /** 换图（版本变了）：标注按 id 保留，只更新「这批标注基于哪版」 */
    fun withVersion(edits: MapEdits, version: String): MapEdits =
        if (edits.mapVersion == version) edits else edits.copy(mapVersion = version)

    /**
     * 合并后的「要素 + 标注」视图（界面与导出都用它）。
     *
     * 优先级：**edits 覆盖 asset** 的同名字段（`name` / `kind`）；自定义字段只来自 edits。
     */
    data class Row(
        val feature: MapFeature,
        val name: String,
        val kind: String,
        /** 自定义字段（按 [MapEdits.fieldOrder] 顺序取值，空值也保留位置 = ""） */
        val fields: List<Pair<String, String>>,
    )

    fun merged(features: List<MapFeature>, edits: MapEdits): List<Row> = features.map { f ->
        val e = edits.features[f.id]
        Row(
            feature = f,
            name = if (e != null && (e.nameTouched || e.name.isNotBlank())) e.name else f.name,
            kind = e?.kind?.takeIf { it.isNotBlank() } ?: f.kind,
            fields = edits.fieldOrder.map { it to (e?.fields?.get(it).orEmpty()) },
        )
    }

    /** 合并后的一条（界面信息卡用）；控件要给未标注的要素也能编辑，所以缺省为空 */
    fun rowOf(feature: MapFeature, edits: MapEdits): Row {
        val e = edits.features[feature.id]
        return Row(
            feature = feature,
            name = e?.name.orEmpty(),
            kind = e?.kind?.takeIf { it.isNotBlank() } ?: feature.kind,
            fields = edits.fieldOrder.map { it to (e?.fields?.get(it).orEmpty()) },
        )
    }

    /**
     * **地图版本变了**：edits 里的 id 在新版 GeoJSON 里找不到 → 孤立标注。
     * 这些**不静默丢弃**，界面顶部提示 N 条，且它们继续留在 edits.json 里等用户处理。
     */
    fun orphans(features: List<MapFeature>, edits: MapEdits): List<String> {
        val ids = features.map { it.id }.toSet()
        return edits.features.keys.filter { it !in ids }.sorted()
    }

    // 属性面板的取值与来源判定**只有一处**：[MapDataset.rows]（待上传 / 共建 / 内置）。
    // 2026-11-14 删掉了这里原来的「按 official 布尔判定」那套旧口径：UI 早已改用上面那个，
    // 留着就是两套语义并存 —— 旧的那份还带着「官方」这个词，下一个人会以为它是权威，照着写就会打架。
}

/**
 * **同名覆盖**（m31 F2 第二层）：自己填的值优先，官方（asset `props`）的值让位；
 * 撤销覆盖（把这一格清空）就回落到官方值 —— 不是把官方值也抹掉。
 *
 * 面板上的取值与来源判定仍然**只有一处**（[MapDataset.rows]）；本对象只做三件事：
 * 1. 加自定义字段的弹层要判断「这个键会盖住官方值」，并把官方现值显示出来（义务告知）；
 * 2. 给「覆盖 / 回落」这条规则一个可测的入口（`MapEditsTest`）；
 * 3. 将来导出时若要按「覆盖优先」取单键值，从这里取，不另立口径。
 */
object MapFieldOverride {

    /** 这个键是不是官方基线自带的（`manifest.customFields`） */
    fun overridesOfficial(officialFields: List<String>, field: String): Boolean {
        val f = field.trim()
        return f.isNotEmpty() && officialFields.any { it.trim() == f }
    }

    /**
     * 折算后的现值：**edits 里的值优先**，没有（或只有空白）就回落官方 `props`。
     * 「撤销覆盖」＝把该键的值置空（见 [MapEditsOps.setField]，空串即删值），此处自然回落。
     */
    fun valueOf(feature: MapFeature, edits: MapEdits, field: String): String {
        val f = field.trim()
        if (f.isEmpty()) return ""
        val mine = edits.features[feature.id]?.fields?.get(f).orEmpty().trim()
        return mine.ifBlank { feature.props[f].orEmpty().trim() }
    }

    /** 现在是不是「覆盖中」：是官方字段，且自己确实填了非空值 */
    fun isOverriding(
        feature: MapFeature,
        edits: MapEdits,
        officialFields: List<String>,
        field: String,
    ): Boolean {
        val f = field.trim()
        if (!overridesOfficial(officialFields, f)) return false
        return edits.features[feature.id]?.fields?.get(f).orEmpty().isNotBlank()
    }
}

/**
 * 导入标注（m32）：把导出过的 `campus_annotated_*.geojson` 读回来。
 *
 * 为什么必须反向走一遍：2026-11-20 换了发布签名（私钥被误删），旧版只能卸载重装，
 * `filesDir/map/edits.json` 会被系统清掉 —— 用户手里唯一还能带走的东西，就是导出过的那个 GeoJSON。
 * 只有「能导出不能导入」，等于换个签名就把人家的标注全废了。
 *
 * 口径（不制造假数据）：
 * - 只认 `id`：官方图层里找不到的 id 计入 [Result.skipped]，不硬塞进任何相邻要素；
 * - `name` / `kind` 只在**与官方值不同**时才写成标注 —— 否则等于把官方值冻进 edits，将来换图会打架；
 * - 其它键（不在 [MapEdits.RESERVED] 里）当自定义字段，值空的不写；
 * - 与已有标注合并：同 id 以导入为准，其它要素保留；字段表取并集（已有顺序在前）。
 */
object MapAnnotationImport {

    data class Result(
        val edits: MapEdits = MapEdits(),
        val features: Int = 0,
        val fields: Int = 0,
        val skipped: Int = 0,
        val error: String = "",
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(
        text: String,
        official: List<MapFeature>,
        existing: MapEdits = MapEdits(),
        mapVersion: String = "",
    ): Result {
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: return Result(error = "不是 JSON 对象")
        val arr = root["features"] as? JsonArray ?: return Result(error = "没有 features 数组")
        val byId = official.associateBy { it.id }
        val fieldOrder = existing.fieldOrder.toMutableList()
        val merged = LinkedHashMap(existing.features)
        var written = 0
        var skipped = 0
        var learned = 0

        arr.forEach { el ->
            val f = el as? JsonObject ?: return@forEach
            val props = f["properties"] as? JsonObject ?: JsonObject(emptyMap())
            val id = (f["id"] as? JsonPrimitive)?.content
                ?: (props["id"] as? JsonPrimitive)?.content
            val key = id.orEmpty().trim()
            if (key.isBlank()) return@forEach
            val off = byId[key]
            if (off == null) {
                skipped++
                return@forEach
            }
            val prev = merged[key] ?: MapEdit()
            var name = prev.name
            var kind = prev.kind
            val fields = LinkedHashMap(prev.fields)
            (props["name"] as? JsonPrimitive)?.content?.trim()?.let { v ->
                if (v.isNotBlank() && v != off.name) name = v
            }
            (props["kind"] as? JsonPrimitive)?.content?.trim()?.let { v ->
                if (v.isNotBlank() && v != off.kind) kind = v
            }
            props.forEach { (k, v) ->
                if (k in MapEdits.RESERVED) return@forEach
                val s = (v as? JsonPrimitive)?.content?.trim().orEmpty()
                if (s.isBlank()) return@forEach
                if (k !in fieldOrder) {
                    fieldOrder += k
                    learned++
                }
                fields[k] = s
            }
            val next = MapEdit(name = name, kind = kind, fields = fields)
            if (!next.isEmpty) {
                merged[key] = next
                written++
            }
        }

        return Result(
            edits = MapEdits(
                schema = MapEdits.SCHEMA,
                mapVersion = mapVersion.ifBlank { existing.mapVersion },
                fieldOrder = fieldOrder,
                features = merged,
            ),
            features = written,
            fields = learned,
            skipped = skipped,
        )
    }
}

/**
 * 导出（票 12 §7「必须做」）：asset + edits 合并 → GeoJSON / CSV。
 *
 * CSV 带 **UTF-8 BOM**，否则 Excel 打开中文是乱码。
 */
object MapExport {

    const val BOM = "\uFEFF"

    /** 合并后的 GeoJSON（`campus_annotated.geojson`） */
    fun geoJson(features: List<MapFeature>, edits: MapEdits): String {
        val rows = MapEditsOps.merged(features, edits)
        val sb = StringBuilder()
        sb.append("{\"type\":\"FeatureCollection\",\"features\":[")
        rows.forEachIndexed { i, row ->
            if (i > 0) sb.append(',')
            val f = row.feature
            val props = LinkedHashMap<String, String>()
            props["id"] = f.id
            props["name"] = row.name
            props["kind"] = row.kind
            if (f.colorGroup > 0) props["colorGroup"] = f.colorGroup.toString()
            if (f.color.isNotBlank()) props["color"] = f.color
            if (f.areaPx > 0.0) props["areaPx"] = num(f.areaPx)
            row.fields.filter { it.second.isNotBlank() }.forEach { (k, v) -> props[k] = v }
            sb.append("{\"type\":\"Feature\",\"id\":").append(quote(f.id))
            sb.append(",\"properties\":{")
            props.entries.forEachIndexed { j, (k, v) ->
                if (j > 0) sb.append(',')
                sb.append(quote(k)).append(':').append(quote(v))
            }
            sb.append("},\"geometry\":{\"type\":\"Polygon\",\"coordinates\":[")
            f.rings.forEachIndexed { ri, ring ->
                if (ri > 0) sb.append(',')
                sb.append('[')
                ring.forEachIndexed { pi, p ->
                    if (pi > 0) sb.append(',')
                    sb.append('[').append(num(p.x)).append(',').append(num(p.y)).append(']')
                }
                sb.append(']')
            }
            sb.append("]}}")
        }
        sb.append("]}")
        return sb.toString()
    }

    /** 合并后的 CSV（带 BOM）：`id,name,kind,<自定义字段…>` */
    fun csv(features: List<MapFeature>, edits: MapEdits): String {
        val rows = MapEditsOps.merged(features, edits)
        val sb = StringBuilder(BOM)
        sb.append(listOf("id", "name", "kind") .plus(edits.fieldOrder).joinToString(",") { esc(it) }).append("\r\n")
        rows.forEach { row ->
            val cells = listOf(row.feature.id, row.name, row.kind)
                .plus(row.fields.map { it.second })
            sb.append(cells.joinToString(",") { esc(it) }).append("\r\n")
        }
        return sb.toString()
    }

    /** 文件名：`campus_annotated_<版本>_<yyyyMMdd-HHmm>.<ext>` */
    fun fileName(version: String, stamp: String, ext: String): String {
        val v = version.trim().ifBlank { "unknown" }.replace(Regex("""[^0-9A-Za-z._\-]"""), "_")
        return "campus_annotated_${v}_$stamp.$ext"
    }

    private fun quote(s: String): String {
        val sb = StringBuilder("\"")
        s.forEach { c ->
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c.code < 0x20) sb.append("\\u%04x".format(c.code)) else sb.append(c)
            }
        }
        return sb.append('"').toString()
    }

    /** 保留 3 位小数（坐标原始精度过高，会把导出文件撑大一倍） */
    private fun num(v: Double): String =
        BigDecimal(v).setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

    /** CSV 单元格转义：含逗号/引号/换行就加引号并把引号翻倍 */
    private fun esc(s: String): String {
        if (s.isBlank()) return ""
        val need = s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (!need) s else "\"" + s.replace("\"", "\"\"") + "\""
    }
}
