package cn.dkarbon.enroute.ui.insights

import cn.dkarbon.enroute.data.CourseOffering
import cn.dkarbon.enroute.data.PlanCompletion
import cn.dkarbon.enroute.data.RichScoreCourse
import java.text.NumberFormat
import java.util.Locale

/**
 * 学业细览的展示规则：只排版教务已经给出的字段，不补值、不反推。
 * 这些函数保持纯函数，单测直接锁住「缺值 / 0 分 / 等级制 / 未排课」的口径。
 */
internal const val InsightMissing = "暂缺"

internal fun insightClean(raw: String?): String {
    val s = raw?.trim().orEmpty()
    return if (s in setOf("-", "--", "—", "null", "NULL")) "" else s
}

internal data class ScoreReading(
    val value: String,
    val pending: Boolean,
    val numeric: Boolean,
    val failed: Boolean,
)

/** 已出分就显示分数；尚未出分只显示教务给的状态，状态也没给则显示「暂缺」。 */
internal fun scoreReading(course: RichScoreCourse): ScoreReading {
    val raw = insightClean(course.score)
    if (raw.isEmpty()) {
        val status = insightClean(course.status).ifEmpty { InsightMissing }
        return ScoreReading(value = status, pending = true, numeric = false, failed = false)
    }
    val number = raw.toDoubleOrNull()
    val failed = when {
        number != null -> number < 60.0
        else -> raw == "不及格" || raw == "不合格"
    }
    return ScoreReading(value = raw, pending = false, numeric = number != null, failed = failed)
}

/** 原始百分比没有百分号时补上；空值保持空，由界面决定显示「暂缺」。 */
internal fun percentDisplay(raw: String?): String? {
    val s = insightClean(raw)
    if (s.isEmpty() || s == "null") return null
    if (s.endsWith("%")) return s
    return if (s.toDoubleOrNull() != null) "$s%" else s
}

/** 进度条只接受纯数字（可带 %）；无法识别时返回 null，不画假进度。 */
internal fun percentFraction(raw: String?): Float? {
    val s = insightClean(raw).removeSuffix("%").trim()
    val n = s.toFloatOrNull() ?: return null
    if (!n.isFinite()) return null
    return (n / 100f).coerceIn(0f, 1f)
}

internal fun percentIsPositive(raw: String?): Boolean =
    (insightClean(raw).removeSuffix("%").toDoubleOrNull() ?: 0.0) > 0.0

/** 及格率只认教务的百分比字段；及格门数说明是另一回事，缺百分比就老实写暂缺。 */
internal fun planPassRate(plan: PlanCompletion): String =
    percentDisplay(insightClean(plan.passRatePercent).takeIf { it.isNotEmpty() }) ?: InsightMissing

internal fun planPassNote(plan: PlanCompletion): String = insightClean(plan.passDetail)

internal fun insightValue(raw: String?): String =
    insightClean(raw).ifEmpty { InsightMissing }

internal fun passFailPair(pass: String?, fail: String?): String {
    val p = insightClean(pass)
    val f = insightClean(fail)
    if (p.isEmpty() && f.isEmpty()) return InsightMissing
    return "${p.ifEmpty { InsightMissing }} / ${f.ifEmpty { InsightMissing }}"
}

internal fun creditTag(raw: String?): String? {
    val s = insightClean(raw)
    if (s.isEmpty()) return null
    return if (s.contains("学分")) s else "$s 学分"
}

internal fun offeringCodeLine(offering: CourseOffering): String {
    val parts = ArrayList<String>(2)
    insightClean(offering.courseNo).takeIf { it.isNotEmpty() }?.let { parts += "课程号 $it" }
    insightClean(offering.sequence).takeIf { it.isNotEmpty() }?.let { parts += "序号 $it" }
    return parts.joinToString(" · ")
}

private val weekdays = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

/** 时间只由教务给出的星期、起始节、连堂长度、周次拼出。 */
internal fun meetingLabel(offering: CourseOffering): String {
    val day = offering.weekday?.takeIf { it in 1..7 }?.let { weekdays[it - 1] } ?: return "时间未排"
    val weeks = insightClean(offering.weeks)
    val tail = if (weeks.isNotEmpty()) " · $weeks" else ""
    val start = offering.startSection?.takeIf { it > 0 } ?: return day + tail
    val span = (offering.span ?: 1).coerceAtLeast(1)
    val sections = if (span > 1) "第$start-${start + span - 1}节" else "第${start}节"
    return "$day $sections$tail"
}

internal fun placeLabel(offering: CourseOffering): String {
    val parts = listOf(offering.campus, offering.building, offering.room)
        .mapNotNull { insightClean(it).takeIf { s -> s.isNotEmpty() } }
    return parts.joinToString(" · ").ifEmpty { "地点未排" }
}

internal fun formatCount(n: Int): String = NumberFormat.getIntegerInstance(Locale.CHINA).format(n)
