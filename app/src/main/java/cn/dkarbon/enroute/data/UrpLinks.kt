package cn.dkarbon.enroute.data

/**
 * 需要交给浏览器打开的教务地址（只读、只给出口）。
 *
 * 为什么单独放这里：这些都是**用户必须亲自在网页上做**的事（评教要逐门打分提交），
 * AGENTS.md 的「只读教务」红线明令 App 不碰，所以 App 只负责把地址交出去。
 */
object UrpLinks {

    /** 教务主机（与 [AcademicApi.URP_HOST] 同一个） */
    private const val HOST = "http://10.2.0.47"

    /**
     * 教学评估入口。
     *
     * 2026-12-23 实测：本学期评估没做完时，教务对「学分进度 / 成绩统计 / 方案完成情况 /
     * 指导性教学计划」整页回 `<title>无权访问</title>`，正文写明
     * 「没有完成评估不能查询成绩、方案完成情况、指导性教学计划完成情况！」。
     * 菜单里这项的 href 就是下面这个。
     */
    const val EVALUATION: String = "$HOST/student/teachingEvaluation/newEvaluation/index"
}
