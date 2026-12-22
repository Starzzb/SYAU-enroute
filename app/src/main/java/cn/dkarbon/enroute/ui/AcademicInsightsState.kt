package cn.dkarbon.enroute.ui

import cn.dkarbon.enroute.data.CourseOffering
import cn.dkarbon.enroute.data.CourseOfferingQuery
import cn.dkarbon.enroute.data.PlanCompletion
import cn.dkarbon.enroute.data.RichScores
import cn.dkarbon.enroute.data.ScoreInsightKind

/** 培养方案「完成情况」一次只保留最近一次成功结果；刷新失败时保留旧值并在 [msg] 说明。 */
data class PlanInsightSlot(
    val data: PlanCompletion? = null,
    val loading: Boolean = false,
    val msg: String = "",
    val fetchedAt: Long = 0L,
)

/** 细分成绩按分支各存一份，切换标签不重复联网；[fetchedAt] 只在该分支成功后更新。 */
data class ScoreInsightSlot(
    val data: RichScores? = null,
    val loading: Boolean = false,
    val msg: String = "",
    val fetchedAt: Long = 0L,
)

/**
 * 全校开课列表只放当前条件的结果。
 *
 * 新搜索先清旧结果，避免「换了条件还显示上一次课程」；
 * 加载下一页失败则保留当前页并单独报 [msg]。[exhausted] 表示教务已返回空页，不再假装还有下一页。
 */
data class CourseOfferingsState(
    val query: CourseOfferingQuery? = null,
    val records: List<CourseOffering> = emptyList(),
    val total: Int = 0,
    val pageNum: Int = 0,
    val pageSize: Int = 0,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val msg: String = "",
    val fetchedAt: Long = 0L,
    val exhausted: Boolean = false,
) {
    val hasMore: Boolean
        get() = !loading && !loadingMore && !exhausted && records.isNotEmpty() &&
            pageNum > 0 && records.size < total
}

data class AcademicInsightsState(
    val plan: PlanInsightSlot = PlanInsightSlot(),
    val scores: Map<ScoreInsightKind, ScoreInsightSlot> = emptyMap(),
    val courses: CourseOfferingsState = CourseOfferingsState(),
)
