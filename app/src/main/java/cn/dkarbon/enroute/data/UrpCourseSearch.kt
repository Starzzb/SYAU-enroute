package cn.dkarbon.enroute.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 本学期全校开课检索。2026-12-20 登录态实测：
 * 入口 GET /student/integratedQuery/course/courseSchdule/index；
 * 查询 POST /student/integratedQuery/course/courseSchdule/courseInfo（XHR、表单）。
 * 一次请求会返回数千条，所以 App 固定分页（默认 20），不在本地拉全校再筛。
 */

data class CourseOfferingQuery(
    val term: String,
    val departmentId: String = "",
    val departmentName: String = "",
    val campusId: String = "",
    val campusName: String = "",
    val buildingId: String = "",
    val buildingName: String = "",
    val roomId: String = "",
    val roomName: String = "",
    val weekday: String = "",
    val startSection: String = "",
    val courseNo: String = "",
    val keyword: String = "",
    val categoryId: String = "",
    val teacher: String = "",
    val pageNum: Int = 1,
    val pageSize: Int = 20,
) {
    /** 字段名对齐教务真实表单；空条件也保留键，服务端按默认不筛选处理。 */
    fun toForm(): List<Pair<String, String>> = listOf(
        "zxjxjhh" to term,
        "kkxsh" to departmentId,
        "kkxqh" to campusId,
        "jxlh" to buildingId,
        "jash" to roomId,
        "skxq" to weekday,
        "skjc" to startSection,
        "kch" to courseNo,
        "kcm" to keyword,
        "kclb" to categoryId,
        "skjs" to teacher,
        "xqname" to campusName,
        "jcname" to buildingName,
        "jxlname" to buildingName,
        "jasname" to roomName,
        "pageNum" to pageNum.coerceAtLeast(1).toString(),
        "pageSize" to pageSize.coerceIn(1, 50).toString(),
    )
}

data class CourseOffering(
    val courseNo: String? = null,
    val sequence: String? = null,
    val name: String,
    val credits: String? = null,
    val hours: String? = null,
    val teacher: String? = null,
    val department: String? = null,
    val campus: String? = null,
    val building: String? = null,
    val room: String? = null,
    val weekday: Int? = null,
    val startSection: Int? = null,
    val span: Int? = null,
    val weeks: String? = null,
    val category: String? = null,
    val assessment: String? = null,
)

data class CourseOfferingPage(
    val totalCount: Int,
    val pageNum: Int,
    val pageSize: Int,
    val records: List<CourseOffering>,
)

object UrpCourseSearchParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun text(o: JsonObject, key: String): String? {
        val p = o[key] as? JsonPrimitive ?: return null
        if (p is JsonNull) return null
        return p.content.trim().takeIf { it.isNotEmpty() && it != "null" }
    }

    private fun int(o: JsonObject, key: String): Int? = text(o, key)?.toIntOrNull()

    /** 响应根、分页或任一记录缺关键字段就返回 null，界面报格式异常而不是「没有开课」。 */
    fun parse(raw: String): CourseOfferingPage? {
        val root = runCatching { json.parseToJsonElement(raw) }.getOrNull() as? JsonObject ?: return null
        if (text(root, "pfcx")?.toIntOrNull() != 0) return null
        val list = root["list"] as? JsonObject ?: return null
        val page = list["pageContext"] as? JsonObject ?: return null
        val total = int(page, "totalCount") ?: return null
        val pageNum = int(list, "pageNum") ?: return null
        val pageSize = int(list, "pageSize") ?: return null
        val rows = list["records"] as? JsonArray ?: return null
        val out = ArrayList<CourseOffering>(rows.size)
        for (e in rows) {
            val o = e as? JsonObject ?: return null
            val name = text(o, "kcm") ?: return null
            out += CourseOffering(
                courseNo = text(o, "kch"),
                sequence = text(o, "kxh"),
                name = name,
                credits = text(o, "xf"),
                hours = text(o, "xs"),
                teacher = text(o, "skjs"),
                department = text(o, "kkxsjc") ?: text(o, "kkxsm"),
                campus = text(o, "kkxqm") ?: text(o, "xqm"),
                building = text(o, "jxlm"),
                room = text(o, "jasm"),
                weekday = int(o, "skxq")?.takeIf { it in 1..7 },
                startSection = int(o, "skjc")?.takeIf { it > 0 },
                span = int(o, "cxjc")?.takeIf { it > 0 },
                weeks = text(o, "zcsm"),
                category = text(o, "kclbmc"),
                assessment = text(o, "kslxmc"),
            )
        }
        return CourseOfferingPage(total, pageNum, pageSize, out)
    }
}

object UrpCourseSearchApi {
    internal const val OFFERINGS_INDEX = "/student/integratedQuery/course/courseSchdule/index"
    internal const val OFFERINGS_QUERY = "/student/integratedQuery/course/courseSchdule/courseInfo"

    suspend fun searchOfferings(session: UrpClient.Session, query: CourseOfferingQuery): CourseOfferingPage =
        withContext(Dispatchers.IO) {
            val raw = UrpHomeApi.postForm(OFFERINGS_QUERY, query.toForm(), session)
            UrpCourseSearchParser.parse(raw)
                ?: throw UrpSchemaException("全校开课查询没有返回可识别的分页结果（可能已改版）")
        }
}
