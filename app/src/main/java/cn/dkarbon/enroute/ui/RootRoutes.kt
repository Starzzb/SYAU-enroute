package cn.dkarbon.enroute.ui

/**
 * 根级官方 Navigation Compose 路由表（2026-12-28 引入 `androidx.navigation:navigation-compose`）。
 *
 * 仅覆盖根壳路由：三栏主页 + 三个根级整页详情（资讯正文 / 考试详情 / 课程大纲）。
 * 「我的」内部 `UserPage` 栈保持原自研 `AnimatedContent`（已有方向滑入与 A 纸页平推同源）。
 */
object RootRoutes {
    const val TIMETABLE = "timetable"
    const val FEED = "feed"
    const val USER = "user"
    const val FEED_ARTICLE = "feed_article"
    const val EXAM_DETAIL = "exam_detail"
    const val SYLLABUS = "syllabus"

    val TOP_TABS = listOf(TIMETABLE, FEED, USER)

    fun tabIndexOf(route: String?): Int = when (route) {
        TIMETABLE -> 0
        FEED -> 1
        USER -> 2
        else -> -1
    }

    fun routeOfTab(index: Int): String = when (index) {
        0 -> TIMETABLE
        1 -> FEED
        else -> USER
    }

    /** 目标是否为底部三栏之一（决定底栏 InkNavBar 是否可见）。 */
    fun isTopLevel(route: String?): Boolean = tabIndexOf(route) >= 0
}
