package cn.dkarbon.enroute.library

/**
 * 定时抢座：把服务端真实回报的 [RemoteSeatJob.steps] 与 [RemoteSeatJob.state] 映射为
 * 用户可读的 6 个阶段卡片。纯 Kotlin、零 Android 依赖，供 JVM 单测直接锁定。
 *
 * 数据诚实铁律：
 * - 只有服务端步骤状态为 `ok` 时阶段才显示成功；未收到步骤绝不预亮成功。
 * - 任务处于 `scheduled`（未到执行时刻）时，明确标为「尚未开始预约」，六步均为等待态。
 * - `uncertain` 单独展示为「结果未知」，绝不当失败自动重试、也不当成功。
 */
data class SeatPhaseItem(
    val key: String,
    val title: String,
    /** `wait` 等待 / `active` 进行中 / `ok` 成功 / `fail` 失败 / `skip` 跳过 / `unknown` 结果未知 */
    val state: String,
    val statusLabel: String,
    val detail: String,
    val seatId: Long? = null,
    val at: Long? = null,
)

object RemoteSeatProgress {

    val phaseTitles: List<String> = listOf(
        "核验会话", "读取余座", "规则校验", "图形验证码", "提交预约", "核对结果",
    )

    private val stepNames = mapOf(
        "plan" to "任务登记",
        "wait" to "等待到点",
        "session" to "会话核验",
        "seat_list" to "实时查座",
        "rule" to "座位规则预检",
        "tips" to "门户规则提示",
        "captcha" to "图形验证码",
        "submit" to "提交预约",
    )

    fun phaseStatusLabel(state: String): String = when (state) {
        "wait" -> "等待"
        "active" -> "进行中"
        "ok" -> "成功"
        "fail" -> "未通过"
        "skip" -> "跳过"
        "unknown" -> "结果未知"
        else -> "等待"
    }

    fun stepLabel(step: String): String = stepNames[step] ?: step

    fun statusLabel(status: String): String = when (status) {
        "pending" -> "等待"
        "running" -> "进行中"
        "ok" -> "成功"
        "failed" -> "失败"
        "skipped" -> "跳过"
        "uncertain" -> "结果未知"
        else -> "未知"
    }

    fun detailLabel(detail: String?): String = when (detail.orEmpty()) {
        "scheduled" -> "已登记，等待执行"
        "requeued" -> "服务重启后已重新排队"
        "due" -> "已到设定执行时刻"
        "canceled" -> "已取消"
        "checking" -> "正在核验门户会话"
        "verified" -> "会话有效"
        "session_expired" -> "门户会话已过期"
        "inconclusive" -> "未能确认结果"
        "refresh_pending" -> "正在尝试自动续登"
        "refreshed" -> "自动续登成功"
        "refresh_failed" -> "自动续登未成功"
        "refresh_network_timeout" -> "连接认证服务器超时（未验证密码）"
        "refresh_unavailable" -> "未授权自动续登"
        "loaded" -> "已取回实时座位列表"
        "refused" -> "门户未允许本次请求"
        "network_error" -> "网络连接异常"
        "http_error" -> "服务器返回错误状态"
        "bad_response" -> "返回内容无法解析"
        "portal_error" -> "门户返回业务错误"
        "seat_missing" -> "实时列表中无此座位"
        "only_view" -> "该座仅支持现场使用"
        "unavailable" -> "该座位当前不可预约"
        "no_rule" -> "缺少预约规则"
        "rule_refused" -> "门户规则校验未通过"
        "recognized" -> "已取得验证码"
        "fetch_failed" -> "获取验证码失败"
        "ocr_failed" -> "验证码识别未通过"
        "rejected" -> "门户明确拒绝"
        "accepted" -> "门户接受预约"
        "network_uncertain" -> "提交请求结果未知"
        "waiting_window" -> "暂未放号，窗口内持续盯抢"
        "network_retry" -> "网络波动，退避后重试中"
        "window_exhausted" -> "本轮窗口结束，切换下一时段"
        else -> ""
    }

    fun phaseOf(step: RemoteSeatStep): SeatPhaseItem? {
        val s = when (step.status) {
            "ok" -> "ok"
            "running" -> "active"
            "failed" -> "fail"
            "skipped" -> "skip"
            "uncertain" -> "unknown"
            else -> "wait"
        }
        return SeatPhaseItem(
            key = step.step,
            title = stepLabel(step.step),
            state = s,
            statusLabel = statusLabel(step.status),
            detail = detailLabel(step.detail).ifBlank { phaseStatusLabel(s) },
            seatId = step.seatId,
            at = step.at,
        )
    }

    private fun phaseItem(key: String, title: String, step: RemoteSeatStep?): SeatPhaseItem {
        if (step == null) {
            return SeatPhaseItem(key, title, "wait", "等待", "尚未执行")
        }
        val s = when (step.status) {
            "ok" -> "ok"
            "running" -> "active"
            "failed" -> "fail"
            "skipped" -> "skip"
            "uncertain" -> "unknown"
            else -> "wait"
        }
        return SeatPhaseItem(
            key = key,
            title = title,
            state = s,
            statusLabel = phaseStatusLabel(s),
            detail = detailLabel(step.detail).ifBlank { phaseStatusLabel(s) },
            seatId = step.seatId,
            at = step.at,
        )
    }

    /**
     * Build the six top-level phases. When [job] is null, everything is waiting.
     * Only portal `code=0` (`submit ok` + `Success`) marks submission and final result as success.
     */
    fun phases(job: RemoteSeatJob?): List<SeatPhaseItem> {
        if (job == null) {
            return phaseTitles.mapIndexed { i, title -> SeatPhaseItem("p$i", title, "wait", "等待", "尚未开始") }
        }
        val scheduledOnly = job.state == RemoteSeatState.Scheduled
        if (scheduledOnly) {
            return phaseTitles.mapIndexed { i, title ->
                SeatPhaseItem("p$i", title, "wait", "等待", if (i == 0) "计划已登记，尚未开始预约" else "等待执行")
            }
        }
        val lastOf: (Set<String>) -> RemoteSeatStep? = { keys ->
            job.steps.lastOrNull { it.step in keys }
        }

        val sessionStep = lastOf(setOf("session"))
        val seatsStep = lastOf(setOf("seat_list"))
        val ruleStep = lastOf(setOf("rule", "tips"))
        val captchaStep = lastOf(setOf("captcha"))
        val submitStep = lastOf(setOf("submit"))

        val p1 = phaseItem("session", phaseTitles[0], sessionStep)
        val p2 = phaseItem("seat_list", phaseTitles[1], seatsStep)
        val p3 = phaseItem("rule", phaseTitles[2], ruleStep)
        val p4 = phaseItem("captcha", phaseTitles[3], captchaStep)

        // 未发生验证码阶段的任务（例如规则直接拒绝换座）如实保持未触发/跳过，不硬造成功。
        val p5 = when {
            submitStep != null -> phaseItem("submit", phaseTitles[4], submitStep)
            job.state.terminal -> SeatPhaseItem("submit", phaseTitles[4], "skip", "未提交", "未走到提交步骤")
            else -> SeatPhaseItem("submit", phaseTitles[4], "wait", "等待", "等待提交预约")
        }

        val p6 = when (job.state) {
            RemoteSeatState.Success -> SeatPhaseItem("portal", phaseTitles[5], "ok", "成功", "预约已被门户接受；可到「我的预约」再次核对", at = job.updatedAt)
            RemoteSeatState.Uncertain -> SeatPhaseItem("portal", phaseTitles[5], "unknown", "结果未知", "提交结果不明确，请到「我的预约」核对，勿盲目重约", at = job.updatedAt)
            RemoteSeatState.Exhausted -> SeatPhaseItem("portal", phaseTitles[5], "fail", "未成功", "候选座位均已尝试，未确认预约成功", at = job.updatedAt)
            RemoteSeatState.SessionExpired -> SeatPhaseItem("portal", phaseTitles[5], "fail", "已停止", "会话已失效，任务停止；请以门户记录为准", at = job.updatedAt)
            RemoteSeatState.Canceled -> SeatPhaseItem("portal", phaseTitles[5], "skip", "已取消", "任务已取消，已发出的请求不能撤回", at = job.updatedAt)
            RemoteSeatState.Error -> SeatPhaseItem("portal", phaseTitles[5], "fail", "中断", "任务因错误中断，请查看下方服务器回报", at = job.updatedAt)
            else -> SeatPhaseItem("portal", phaseTitles[5], "wait", "等待", "最终结果以图书馆门户预约记录为准")
        }
        return listOf(p1, p2, p3, p4, p5, p6)
    }

    /** 主状态区一句话：未来任务绝不写成「正在预约成功」。 */
    fun headline(job: RemoteSeatJob?): String = when (job?.state) {
        null -> "尚未开始"
        RemoteSeatState.Scheduled -> "计划已登记，等待到点执行"
        RemoteSeatState.Running -> "服务器正在执行定时抢座"
        RemoteSeatState.Retrying -> "验证码未通过，正在按规则换图重试"
        RemoteSeatState.Success -> "预约成功（以门户记录为准）"
        RemoteSeatState.Exhausted -> "候选已尝试，未确认预约成功"
        RemoteSeatState.SessionExpired -> "会话已过期，任务已停止"
        RemoteSeatState.Canceled -> "定时任务已取消"
        RemoteSeatState.Error -> "任务执行中断"
        RemoteSeatState.Uncertain -> "提交结果未知，请到门户核对"
        RemoteSeatState.Unknown -> "状态暂不可识别，请刷新核对"
    }

    fun subline(job: RemoteSeatJob?): String = when (job?.state) {
        null -> "在下方设置执行时刻与候选座位后，点击「开始定时抢座」。"
        RemoteSeatState.Scheduled -> "预约是未来时刻才发生的事：现在只登记了计划，尚未向门户提交任何预约。"
        RemoteSeatState.Success -> "服务器收到门户明确接受（code=0）；最终有效预约请以「我的预约」记录为准。"
        RemoteSeatState.Uncertain -> "请求已发出但没拿到明确答复。服务器不会自动重试；请立即到「我的预约」核对。"
        RemoteSeatState.Canceled -> "未发出的尝试已被阻止；若取消前已提交且结果被接受，请以门户记录为准。"
        else -> job.message.ifBlank { "每一步的真实执行结果见下方服务器回报。" }
    }
}
