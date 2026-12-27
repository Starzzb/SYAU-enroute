package cn.dkarbon.enroute.data.map

import java.net.URI
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * 地图共建：**上传补丁的纯逻辑**（票 13 阶段 B）。
 *
 * 这一层不碰网络、不碰磁盘、不碰 Android，所以「传什么、不传什么」能被单测钉死 ——
 * 隐私红线不该靠人工 review 保证。
 *
 * ## 与服务器实现对齐（**以 `tools/map/server.js` 为准，不是文档**）
 * | 规则 | 代码实际 | 本层怎么做 |
 * |---|---|---|
 * | 端点 | `POST /map/api/patches`，需 `X-Api-Key`（配了才校验） | [MapUploader] |
 * | `mapVersion` | `^\d{4}\.\d{1,2}\.\d{1,2}(-\d+)?$` | [isValidMapVersion] 先本地挡住 |
 * | `featureId` | **`^f\d{1,6}$`（不接受 `f0_1` 这种带下标的）** | [featureIdError] |
 * | `field` | 非空、≤20 字 | [fieldError] |
 * | `value` | ≤200 字 | 截断并记账 |
 * | 单次 | ≤200 条、body ≤256KB | [MAX_PATCHES] / [MAX_BODY_BYTES] |
 * | 响应 | `{accepted, rejected, reasons:[{featureId, field, reasons:[…]}], keys}` | [MapPatchResponse] |
 * | 拉增量 | `GET /map/api/dataset?mapVersion=&since=`（增量 + ETag） | [MapDatasetClient] 按需拉 |
 *
 * ## 为什么从「多重确认」改成「一次同意」（2026-11-16 主人反馈）
 * 旧流程在**每次导出**前都要过确认弹窗 / 预览 / 多重闸门（shouldSend + hasAcknowledged），
 * 真机上「服务共建过于谨慎」。现在：
 * - 唯一的闸门是**同意开关本身**（[MapContributeStore.isEnabled]）；开关开着 + 有可传内容就发。
 * - 开启开关那一刻弹一次同意说明（列出会传学号），同意后即生效；
 *   之后点「导出标注」＝本地导出 + 直接上传，中间不再问第二遍。
 *
 * ## 隐私：客户端**发什么**
 * 服务器愿意收 `client.sid`（学号）与 `client.did`，并只落 HMAC/AES 派生值：
 * - `sid`：**随补丁发送**，但只从内存态学籍取、**绝不落本地盘**；
 *   服务端收到后只落 `sid_enc`（AES-256-GCM）与 `ch`（HMAC），明文不落盘、不进日志。
 * - `model`：只发**机型**（如 V2301A，票 22 主人要求收集）。
 * - `did`：本地随机 UUID，**不是**硬件标识（不是 ANDROID_ID/IMEI/序列号），设置页可重置。
 * - 不发定位、不发姓名本身（只发「有没有姓名」的标记 `hasName`）、不发时间以外的任何环境信息。
 *
 * 这样服务端算出来的 `ch`（`sid|did` 的 HMAC）既稳定又限流有效；
 * 磁盘上只有 `ch`（HMAC）、`did_h`（HMAC 前 16 位）、`sid_enc`（AES-256-GCM）、`model`（机型明文）。
 */
object MapContribute {

    /** 单次上限（与服务端一致；超了自己分批，别让服务端悄悄截断） */
    const val MAX_PATCHES = 200
    const val MAX_BODY_BYTES = 256 * 1024
    const val MAX_VALUE = 200
    const val MAX_FIELD = 20

    /** 与服务端同一条正则：`f` + 1..6 位数字 */
    private val FID_RE = Regex("""^f\d{1,6}$""")
    private val MV_RE = Regex("""^\d{4}\.\d{1,2}\.\d{1,2}(-\d+)?$""")

    fun isValidMapVersion(v: String): Boolean = MV_RE.matches(v.trim())

    /** 不合法的 featureId 返回人话原因；合法返回 null */
    fun featureIdError(fid: String): String? {
        val f = fid.trim()
        if (f.isEmpty()) return "缺地块 id"
        if (!FID_RE.matches(f)) {
            return if (f.contains("_")) {
                "地块 id「$f」是旧命名（带下标的兜底 id），服务端不接受；请用 UID 重新出图"
            } else {
                "地块 id「$f」格式不对（服务端只认 f1…f999999）"
            }
        }
        return null
    }

    /**
     * 上传前的字段名校验。
     *
     * ⚠️ **不能复用 [MapEdits.RESERVED]**：那里面含 `name` / `kind`，
     * 而这两个恰恰是众包最缺的一等信息（界面自己写着「仅 1 个有名称、0 个有类别」）。
     * 曾经的写法在生成侧要传 `name`/`kind`、在校验侧又把它们拒掉 ——
     * 用户标完类别点上传，提示「没有可上传的内容」，功能看起来在、实际什么都没发生。
     *
     * 现在只拒 [MapEdits.DERIVED]（面积/颜色/色组/id：服务端没有几何，传了没意义）。
     */
    fun fieldError(field: String): String? {
        val f = field.trim()
        if (f.isEmpty()) return "字段名为空"
        if (f.length > MAX_FIELD) return "字段名超过 $MAX_FIELD 字"
        if (f in MapEdits.DERIVED) return "「$f」是按几何算出来的派生量，服务端没有几何，不需要上传"
        return null
    }

    // ── 时间戳 ───────────────────────────────────────────

    private val TS_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX")

    /** 服务端按字符串比较 ts，所以统一用**带时区**的 ISO8601（本机 +08:00） */
    fun nowTs(): String = OffsetDateTime.now().format(TS_FMT)

    // ── 一条补丁 ─────────────────────────────────────────

    /** 一条待上传补丁（字段名与服务器记录对齐） */
    data class Patch(
        val featureId: String,
        val field: String,
        val value: String,
        val op: String = "set",
        val ts: String,
    ) {
        /** 去重键：同一地块同一字段只保留最新一条（不参与 equals，故放 body 里） */
        val key: String = featureId + "|" + field
    }

    /**
     * **上传随行的设备/应用信息**（票 22：主人明确要求收集机型与设备标识）。
     *
     * ⚠️ 这些是**可识别信息**，不再是匿名数据。
     * ⚠️ 里面没有真正的硬件序列号 —— Android 10+ 普通应用读不到 IMEI/序列号。
     *    能拿到的只有机型 + 系统版本 + **应用级**标识（见 [MapDeviceIdentity]）。
     */
    data class ClientInfo(
        /** 本地随机串（可重置）。发给服务端当 `did`，只为让限流与归并有效 */
        val did: String,
        val appVer: String = "",
        val manufacturer: String = "",
        val model: String = "",
        val device: String = "",
        /** 0 = 取不到（不发这个键） */
        val sdkInt: Int = 0,
        val release: String = "",
        /** `Settings.Secure.ANDROID_ID`；取不到就是空串 —— **绝不填占位串** */
        val ssaid: String = "",
        /** 本地生成的安装级 UUID（重置身份时一并更换） */
        val installId: String = "",
        /**
         * 学号（2026-11-16 起随补丁发送）。
         *
         * ⚠️ 只从**内存态学籍**（`AppState.profile.studentNo`）取，**绝不落本地盘**；
         * 服务端收到后只落 `sid_enc`（AES-256-GCM）与 `ch`（HMAC），明文不落盘、不进日志。
         * 空串 = 未登录/取不到 → 不发这个键。
         */
        val sid: String = "",
        /** 姓名**可用性**：只传「有没有」，不传姓名本身 */
        val hasName: Boolean = false,
    )

    /**
     * 从「用户的标注」生成补丁列表。
     *
     * @param serverDataset 本地已拉到的服务器数据集：如果服务器上某格已有共享值、而用户把它清空了，
     *   光「不传空值」服务器旧值会永远留着 → 这里补 `op=delete` 补丁把删除也共享出去（真正可同步清除）。
     * @param mapVersion 当前地图版本；服务端按 `(mapVersion, fid, field)` 聚合，跨版本标注同步需要明确映射。
     *   默认只传当前版本内置特征表里的 id，且 fid 必须是 `f\d+`（新版整理地图含 f1..f190）。
     */
    /**
     * 从「本地 edits」生成待上传补丁（2026-12-27 重写契约）：
     * - **只上传用户填写了非空值的字段**（`name` / `kind` / 自定义字段）；
     * - 用户把某个格子清空（本地留空）**绝不自动上传 `delete`**——
     *   普通用户在本地清空一个输入框是为了重输或隐藏本地值，绝不能替服务器删掉所有人在用的共享字段！
     *   （旧版就是因为本地留空自动发 `delete`，导致线上全是删除墓碑、共享数据被删光。）
     */
    fun patchesFrom(
        edits: MapEdits,
        ts: String = nowTs(),
        serverDataset: MapDataset.Dataset? = null,
        validFeatureIds: Set<String>? = null,
    ): List<Patch> {
        val out = LinkedHashMap<String, Patch>()
        edits.features.forEach { (fid, e) ->
            if (validFeatureIds != null && fid !in validFeatureIds) return@forEach
            val n = e.name.trim()
            if (n.isNotBlank()) out["$fid|name"] = Patch(fid, "name", n, "set", ts)
            val k = e.kind.trim()
            if (k.isNotBlank()) out["$fid|kind"] = Patch(fid, "kind", k, "set", ts)
            edits.fieldOrder.forEach { f ->
                val v = e.fields[f].orEmpty().trim()
                if (v.isNotBlank()) out["$fid|$f"] = Patch(fid, f, v, "set", ts)
            }
        }
        return out.values.sortedWith(compareBy({ it.featureId }, { it.field }))
    }

    /**
     * 把队列里的补丁与本地当前标注对齐（入队新值、去掉本地已经改回与服务器一致的旧队项）：
     * 否则用户在点上传前连续改 3 次，队列里会同时堆 3 个不同 ts 的同格补丁，全部落盘污染审计日志。
     */
    fun reconcileQueue(existing: List<Patch>, fresh: List<Patch>): List<Patch> {
        val freshKeys = fresh.map { it.key }.toSet()
        // 保留不在本次 fresh 里、且尚未被新 fresh 覆盖的**其它地块/字段**队列项；本次 fresh 里的同格直接覆盖（含 op）
        val merged = LinkedHashMap<String, Patch>()
        existing.forEach { if (it.key !in freshKeys) merged[it.key] = it }
        fresh.forEach { merged[it.key] = it }
        return merged.values.sortedWith(compareBy({ it.featureId }, { it.field }))
    }

    /**
     * 判断「这格是不是还没同步到服务器」：
     * 本地非空且 ≠ 服务器值（还没传/刚改未传/待审核），或本地为空但服务器有值（本地删除了，待上传 delete）。
     * 与 [MapDataset.rows] 的 PENDING 判定严格一致，避免「面板标共建，其实还没上传」。
     */
    fun isCellPending(fid: String, field: String, localValue: String, serverDataset: MapDataset.Dataset?): Boolean {
        val l = localValue.trim()
        val s = serverDataset?.valueOf(fid, field)?.trim()
        return if (l.isNotBlank()) l != s else s != null
    }

    /**
     * 上传前**清理**：不合法的直接剔除并记账（不静默、也不让服务端替我们拒）。
     * 返回 (可上传, 预览提示行, 被剔除原因)
     */
    data class Sanitized(
        val ok: List<Patch>,
        val dropped: List<Pair<Patch, String>>,
    )

    fun sanitize(patches: List<Patch>, mapVersion: String, filterFeatureIds: Boolean = false): Sanitized {
        val mvErr = if (isValidMapVersion(mapVersion)) null else
            "地图版本「$mapVersion」格式不对（要 2026.11.14-1 这种），服务端会整批拒绝"
        val ok = ArrayList<Patch>()
        val dropped = ArrayList<Pair<Patch, String>>()
        patches.forEach { p ->
            // delete / addField 是传输指令：即使本地当前标注里这条字段已被删空（字段名很长或已不在 fieldOrder），
            // 上传通道也要能把它发出去清掉服务器上的旧值；只有 set 值需要严格过滤字段名/派生量。
            val fieldCheck = if (p.op == "set") fieldError(p.field) else if (p.field.isBlank() || p.field.length > MAX_FIELD) fieldError(p.field) else null
            val err = when {
                mvErr != null -> mvErr
                else -> featureIdError(p.featureId) ?: fieldCheck
            }
            if (err != null) {
                dropped += p to err
                return@forEach
            }
            val v = if (p.value.length > MAX_VALUE) p.value.take(MAX_VALUE) else p.value
            val op = if (p.op in setOf("set", "delete", "addField")) p.op else "set"
            ok += p.copy(value = v, op = op)
        }
        return Sanitized(ok, dropped)
    }

    /** 按 200 条/批切分（服务端超过就丢，我们主动切） */
    fun chunk(patches: List<Patch>): List<List<Patch>> =
        if (patches.isEmpty()) emptyList() else patches.chunked(MAX_PATCHES)

    // ── 请求体（**这是唯一决定"传什么"的地方**）────────────

    /**
     * 组装请求体（2026-12-26 公钥信封版）：
     * `{schema, mapVersion, client:{did, …不含明文 sid}, patches:[…], env?}`
     *
     * 学号不再以明文 `"sid"` 出现在请求里，而是放进 RSA-3072 公钥信封 `env`（私钥只在服务器）。
     * [sealedEnv] 非空时写出 `"env": {...}`（对象，不是转义字符串）。
     */
    fun body(
        mapVersion: String,
        client: ClientInfo,
        patches: List<Patch>,
        sealedEnv: String? = null,
    ): String {
        val sb = StringBuilder()
        sb.append("{\"schema\":2")
        sb.append(",\"mapVersion\":").append(q(mapVersion))
        sb.append(",\"client\":{")
        sb.append("\"did\":").append(q(client.did))
        // 红线：明文 sid 绝不写进 client（即使调用方误传 client.sid 也不发，必须走 sealedEnv）
        sb.append(",\"hasName\":").append(client.hasName)
        sb.append(",\"manufacturer\":").append(q(client.manufacturer))
        sb.append(",\"model\":").append(q(client.model))
        sb.append(",\"device\":").append(q(client.device))
        if (client.sdkInt > 0) sb.append(",\"sdkInt\":").append(client.sdkInt)
        sb.append(",\"release\":").append(q(client.release))
        // 取不到就是空串：**不填占位串**，服务端落盘的也是空
        sb.append(",\"ssaid\":").append(q(client.ssaid))
        sb.append(",\"installId\":").append(q(client.installId))
        if (client.appVer.isNotBlank()) sb.append(",\"appVer\":").append(q(client.appVer.take(20)))
        sb.append("}")
        sb.append(",\"patches\":[")
        patches.forEachIndexed { i, p ->
            if (i > 0) sb.append(',')
            sb.append("{\"featureId\":").append(q(p.featureId))
            sb.append(",\"field\":").append(q(p.field))
            sb.append(",\"value\":").append(q(p.value))
            sb.append(",\"op\":").append(q(p.op))
            sb.append(",\"ts\":").append(q(p.ts))
            sb.append('}')
        }
        sb.append(']')
        if (!sealedEnv.isNullOrBlank()) {
            // sealedEnv 是 MapIdentityCrypto.seal 产出的合法 JSON 对象，直接嵌入为 "env":{…}
            sb.append(",\"env\":").append(sealedEnv)
        }
        sb.append('}')
        return sb.toString()
    }

    /** 新的匿名设备键（随机 UUID，可重置；**不是**硬件号） */
    fun newAnonymousKey(): String = "anon-" + UUID.randomUUID().toString()

    // ── 响应 ─────────────────────────────────────────────

    /**
     * `{accepted, rejected, reasons:[{featureId, field, reasons:[…]}], keys}`
     *
     * 注意 `reasons` 是**数组**（文档里写成 map 是错的，以 server.js 为准）。
     */
    data class MapPatchResponse(
        val accepted: Int,
        val rejected: Int,
        val reasons: List<Rejected>,
        val keys: Int,
    ) {
        data class Rejected(val featureId: String, val field: String, val reasons: List<String>)

        val isRateLimited: Boolean get() = accepted == 0 && rejected == 0 && keys == 0

        /** 人话总结（UI 直接显示） */
        fun summary(): String = when {
            accepted > 0 && rejected == 0 -> "已上传 $accepted 条（审核通过后全员可见）"
            accepted > 0 -> "已上传 $accepted 条，另有 $rejected 条被拒：${reasons.firstOrNull()?.let { "${it.field}（${it.reasons.joinToString("、")}）" } ?: "格式问题"}"
            else -> "服务器没有接收任何一条：${reasons.firstOrNull()?.let { "${it.field}（${it.reasons.joinToString("、")}）" } ?: "格式不合规"}"
        }
    }

    private val json = kotlinx.serialization.json.Json { isLenient = true }

    fun parseResponse(text: String): MapPatchResponse? {
        val o = runCatching {
            json.parseToJsonElement(text) as? kotlinx.serialization.json.JsonObject
        }.getOrNull() ?: return null

        fun prim(key: String): String =
            (o[key] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()

        // 注意：服务端的 `reasons` 是**数组**（文档写成 map 是错的，以 server.js 为准）
        val reasonsArr = o["reasons"] as? kotlinx.serialization.json.JsonArray ?: return null
        val reasons = reasonsArr
            .mapNotNull { it as? kotlinx.serialization.json.JsonObject }
            .map { r ->
                fun rs(key: String): String =
                    (r[key] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
                MapPatchResponse.Rejected(
                    featureId = rs("featureId"),
                    field = rs("field"),
                    reasons = (r["reasons"] as? kotlinx.serialization.json.JsonArray)
                        ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                        .orEmpty(),
                )
            }
        return MapPatchResponse(
            accepted = prim("accepted").toIntOrNull() ?: 0,
            rejected = prim("rejected").toIntOrNull() ?: 0,
            reasons = reasons,
            keys = prim("keys").toIntOrNull() ?: 0,
        )
    }

    // ── 退避 ─────────────────────────────────────────────

    /**
     * 失败退避：1 分钟 → 5 → 15 → 60 → 180（封顶）。**不入死循环**，
     * 也不做「每分钟重试」那种烧电行为。
     *
     * @param failures 连续失败次数（0 = 下一次立刻可试）
     */
    fun backoffMillis(failures: Int): Long {
        val table = longArrayOf(0L, 60_000L, 5 * 60_000L, 15 * 60_000L, 60 * 60_000L, 3 * 60 * 60_000L)
        return table[failures.coerceIn(0, table.size - 1)]
    }

    fun shouldTryNow(nowMs: Long, nextTryAtMs: Long): Boolean = nowMs >= nextTryAtMs

    // ── 杂项 ─────────────────────────────────────────────

    /** 主机名（错误提示里用，不打印完整 URL —— 里面没有秘密，但少打点少泄露） */
    fun hostOf(url: String): String = runCatching { URI(url).host.orEmpty() }.getOrDefault("")

    private fun q(s: String): String {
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
}
