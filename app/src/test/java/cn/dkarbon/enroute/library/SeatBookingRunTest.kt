package cn.dkarbon.enroute.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class SeatBookingRunTest {
    private val begin = LocalDateTime.of(2026, 12, 22, 10, 0)
    private val end = LocalDateTime.of(2026, 12, 22, 12, 0)

    private fun seat(id: Long, name: String = "测试座位$id"): LibrarySeat = LibrarySeat(
        id = id,
        label = name,
        devSn = "SN-$id",
        devName = name,
        rawStatus = "1",
        rule = SeatRule(ruleId = id + 1000),
        rawOpenState = "1",
        rawRuleId = id + 1000,
    )

    private fun captcha(tag: Int): CaptchaImage = CaptchaImage(
        bytes = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, tag.toByte(),
        ),
        mime = "image/png",
    )

    private fun newRun(vararg ids: Long, accNo: Long = 10001L): SeatBookingRun =
        SeatBookingRun(ids.map { seat(it) }, begin, end, accNo)

    private fun SeatBookingRun.reachAwaiting(captchaTag: Int = 1): RunState.AwaitingCaptcha {
        start()
        onTipsAccepted("{\"ok\":true}")
        onCaptchaLoaded(captcha(captchaTag))
        return state as RunState.AwaitingCaptcha
    }

    private fun SeatBookingRun.reachSubmitting(captchaTag: Int = 1): RunState.Submitting {
        reachAwaiting(captchaTag)
        onCaptchaInput("ab12")
        return state as RunState.Submitting
    }

    @Test
    fun emptyQueueStartsExhausted() {
        val run = SeatBookingRun(emptyList(), begin, end, 10001L)
        assertSame(RunState.Idle, run.state)
        assertTrue(run.planFailover().isEmpty())
        assertSame(RunState.Exhausted, run.start())
        assertTrue(run.isTerminal)
    }

    @Test
    fun duplicatesAreRemovedByDevIdKeepingUserOrderAndFirstInstance() {
        val firstA = seat(1L, "用户先选的A")
        val b = seat(2L, "用户第二选的B")
        val duplicateA = seat(1L, "重复的A")
        val c = seat(3L, "用户第三选的C")
        val run = SeatBookingRun(listOf(firstA, b, duplicateA, c), begin, end, 10001L)
        assertEquals(listOf(1L, 2L, 3L), run.seats.map { it.id })
        assertEquals("用户先选的A", run.seats[0].label)
        assertEquals(listOf(1L, 2L, 3L), run.planFailover().map { it.id })
        val preparing = run.start() as RunState.Preparing
        assertEquals(0, preparing.index)
        assertEquals(firstA, preparing.seat)
        assertEquals(PrepareStage.CHECK_TIPS, preparing.stage)
        assertEquals(listOf(2L, 3L), run.planFailover().map { it.id })
        assertEquals(0, run.currentIndex)
        assertEquals(firstA, run.currentSeat)
        assertFalse(run.isTerminal)
    }

    @Test
    fun fullSuccessTransitionsUseFreshCaptchaAndEmitOrderedStates() {
        val run = newRun(1L, 2L, 3L)
        val observed = mutableListOf<RunState>()
        run.setOnStateChanged { observed += it }
        val preparing = run.start() as RunState.Preparing
        assertEquals(PrepareStage.CHECK_TIPS, preparing.stage)
        val loadCaptcha = run.onTipsAccepted() as RunState.Preparing
        assertEquals(PrepareStage.LOAD_CAPTCHA, loadCaptcha.stage)
        val image = captcha(1)
        val awaiting = run.onCaptchaLoaded(image) as RunState.AwaitingCaptcha
        assertEquals(0, awaiting.index)
        assertEquals(image, awaiting.captcha)
        val submitting = run.onCaptchaInput(" ab12 ") as RunState.Submitting
        assertEquals("AB12", submitting.captcha)
        val outcome = BookingOutcome.Success("预约成功", "{\"resvId\":88}")
        val success = run.onSubmissionResult(outcome) as RunState.Success
        assertEquals(0, success.index)
        assertEquals("测试座位1", success.seat.label)
        assertEquals(outcome, success.outcome)
        assertSame(success, run.state)
        assertTrue(run.isTerminal)
        assertTrue(run.planFailover().isEmpty())
        assertEquals(listOf(2L, 3L), run.seats.drop(1).map { it.id })
        assertEquals(5, observed.size)
        assertEquals(listOf(true, true, true, true), listOf(
            observed[0] is RunState.Preparing,
            observed[1] is RunState.Preparing,
            observed[2] is RunState.AwaitingCaptcha,
            observed[3] is RunState.Submitting,
        ))
        assertSame(observed.last(), run.state)
    }

    @Test
    fun businessFailureMovesToNextSeatAndRequiresAnotherTipsAndFreshCaptcha() {
        val run = newRun(1L, 2L)
        val first = run.reachSubmitting(captchaTag = 1)
        assertEquals("AB12", first.captcha)
        val failed = BookingOutcome.Failed(500, "该时段已被预约")
        val next = run.onSubmissionResult(failed) as RunState.Preparing
        assertEquals(1, next.index)
        assertEquals(2L, next.seat.id)
        assertEquals(PrepareStage.CHECK_TIPS, next.stage)
        assertEquals("该时段已被预约", run.lastFailure)
        assertTrue(run.planFailover().isEmpty())
        assertTrue(run.isTerminal.not())
        assertSame(next, run.onCaptchaLoaded(captcha(2)))
        val nextPreparing = run.onTipsAccepted() as RunState.Preparing
        assertEquals(1, nextPreparing.index)
        assertEquals(PrepareStage.LOAD_CAPTCHA, nextPreparing.stage)
        val awaiting = run.onCaptchaLoaded(captcha(2)) as RunState.AwaitingCaptcha
        assertEquals(1, awaiting.index)
        assertEquals(2, awaiting.captcha.bytes.last().toInt())
        val submitting = run.onCaptchaInput("z9y8") as RunState.Submitting
        assertEquals("Z9Y8", submitting.captcha)
        val success = run.onSubmissionResult(BookingOutcome.Success("预约成功")) as RunState.Success
        assertEquals(1, success.index)
        assertTrue(run.isTerminal)
    }

    @Test
    fun singleSeatBusinessFailureBecomesExhausted() {
        val run = newRun(1L)
        run.reachSubmitting()
        assertSame(RunState.Exhausted, run.onSubmissionResult(BookingOutcome.Failed(500, "不可预约")))
        assertTrue(run.isTerminal)
        assertTrue(run.planFailover().isEmpty())
        assertEquals("不可预约", run.lastFailure)
    }

    @Test
    fun tipsRejectionSkipsOnlyThatSeatButCode300PausesAsSessionExpired() {
        val run = newRun(1L, 2L)
        run.start()
        val next = run.onPreparationRejected("未到预约时间", code = 400) as RunState.Preparing
        assertEquals(1, next.index)
        assertEquals(PrepareStage.CHECK_TIPS, next.stage)
        assertEquals("未到预约时间", run.lastFailure)
        assertSame(RunState.SessionExpired, run.onPreparationRejected("登录已失效", code = 300))
        assertTrue(run.isTerminal)
        assertTrue(run.planFailover().isEmpty())

        val single = newRun(5L)
        single.start()
        assertSame(RunState.Exhausted, single.onPreparationRejected("不可预约", 500))
    }

    @Test
    fun sessionExpiredOnSubmittingImmediatelyStopsWithoutAdvancing() {
        val run = newRun(1L, 2L, 3L)
        run.reachSubmitting()
        val waiting = run.planFailover().map { it.id }
        assertEquals(listOf(2L, 3L), waiting)
        assertSame(RunState.SessionExpired, run.onSubmissionResult(BookingOutcome.SessionExpired))
        assertTrue(run.isTerminal)
        assertTrue(run.planFailover().isEmpty())
        assertNull(run.currentIndex)
        assertSame(RunState.SessionExpired, run.onSubmissionResult(BookingOutcome.Success("迟到的成功不改变终态")))
        assertSame(RunState.SessionExpired, run.onCaptchaInput("AB12"))
    }

    @Test
    fun failedOutcomeWithCode300IsAlsoSessionExpiredNotSeatFailure() {
        val run = newRun(1L, 2L)
        run.reachSubmitting()
        assertSame(RunState.SessionExpired, run.onSubmissionResult(BookingOutcome.Failed(300, "请重新登录")))
        assertTrue(run.isTerminal)
        assertTrue(run.planFailover().isEmpty())
    }

    @Test
    fun directSessionExpiredEventPausesFromAwaitingCaptchaAndIdle() {
        val awaiting = newRun(1L, 2L)
        awaiting.reachAwaiting()
        assertSame(RunState.SessionExpired, awaiting.onSessionExpired())
        assertTrue(awaiting.planFailover().isEmpty())

        val idle = newRun(1L)
        assertSame(RunState.SessionExpired, idle.onSessionExpired())
        assertTrue(idle.isTerminal)
    }

    @Test
    fun unknownSubmissionDoesNotSwitchSeatsOrPermitBlindRetry() {
        val run = newRun(1L, 2L, 3L)
        run.reachSubmitting()
        val uncertain = run.onSubmissionResult(BookingOutcome.Unknown("请求超时，结果未知")) as RunState.Uncertain
        assertEquals(0, uncertain.index)
        assertEquals(1L, uncertain.seat.id)
        assertEquals("请求超时，结果未知", uncertain.message)
        assertEquals(3, run.seats.size)
        assertTrue(run.isTerminal)
        assertTrue(run.planFailover().isEmpty())
        assertSame(uncertain, run.start())
        assertSame(uncertain, run.onCaptchaInput("CD34"))
        assertSame(uncertain, run.onPreparationRejected("不应被处理", 500))
        assertSame(uncertain, run.onSubmissionUncertain("again"))
    }

    @Test
    fun submissionUncertainEventBehavesLikeUnknownOutcome() {
        val run = newRun(1L, 2L)
        run.reachSubmitting()
        val state = run.onSubmissionUncertain("连接被重置") as RunState.Uncertain
        assertEquals(0, state.index)
        assertEquals("连接被重置", state.message)
        assertTrue(run.planFailover().isEmpty())
    }

    @Test
    fun uncertainPreparationNeverSwitchesToNextSeat() {
        val fromTips = newRun(1L, 2L)
        fromTips.start()
        val u1 = fromTips.onPreparationUncertain("校验接口超时") as RunState.Uncertain
        assertEquals(0, u1.index)
        assertTrue(fromTips.planFailover().isEmpty())
        assertTrue(fromTips.isTerminal)

        val fromCaptcha = newRun(1L, 2L)
        fromCaptcha.start()
        fromCaptcha.onTipsAccepted()
        val u2 = fromCaptcha.onPreparationUncertain("验证码图片下载中断") as RunState.Uncertain
        assertEquals(0, u2.index)
        assertTrue(fromCaptcha.planFailover().isEmpty())
    }

    @Test
    fun invalidCaptchaThrowsWithoutLeavingAwaitingState() {
        val run = newRun(1L)
        val awaiting = run.reachAwaiting()
        assertThrows(IllegalArgumentException::class.java) { run.onCaptchaInput("ab") }
        assertSame(awaiting, run.state)
        assertThrows(IllegalArgumentException::class.java) { run.onCaptchaInput("A-B1") }
        assertSame(awaiting, run.state)
        assertThrows(IllegalArgumentException::class.java) { run.onCaptchaInput("ABCDE") }
        assertSame(awaiting, run.state)
        val submitting = run.onCaptchaInput(" z9y8 ") as RunState.Submitting
        assertEquals("Z9Y8", submitting.captcha)
    }

    @Test
    fun eventsOutOfOrderAreIgnored() {
        val run = newRun(1L, 2L)
        assertSame(RunState.Idle, run.onTipsAccepted())
        assertSame(RunState.Idle, run.onCaptchaLoaded(captcha(1)))
        assertSame(RunState.Idle, run.onCaptchaInput("AB12"))
        val first = run.start() as RunState.Preparing
        assertSame(first, run.onCaptchaLoaded(captcha(1)))
        assertSame(first, run.onCaptchaInput("AB12"))
        assertSame(first, run.onSubmissionResult(BookingOutcome.Success("early")))
        val load = run.onTipsAccepted() as RunState.Preparing
        assertEquals(PrepareStage.LOAD_CAPTCHA, load.stage)
        assertSame(load, run.onTipsAccepted())
        assertSame(load, run.onSubmissionResult(BookingOutcome.Success("early")))
    }

    @Test
    fun stopIsTerminalAndNoCallbackOccursForIgnoredEvents() {
        val run = newRun(1L, 2L)
        val observed = mutableListOf<RunState>()
        run.setOnStateChanged { observed += it }
        run.start()
        assertEquals(1, observed.size)
        assertSame(RunState.Stopped, run.stop())
        assertEquals(2, observed.size)
        assertSame(RunState.Stopped, run.stop())
        assertSame(RunState.Stopped, run.start())
        assertSame(RunState.Stopped, run.onSessionExpired())
        assertEquals(2, observed.size)
        assertTrue(run.planFailover().isEmpty())
        assertTrue(run.isTerminal)

        val idle = newRun(1L)
        assertSame(RunState.Stopped, idle.stop())
        assertTrue(idle.isTerminal)
        idle.setOnStateChanged(null)
        assertSame(RunState.Stopped, idle.start())
    }

    @Test
    fun nonPositiveAccNoPausesForSessionInsteadOfPreparing() {
        val run = SeatBookingRun(listOf(seat(1L)), begin, end, accNo = 0L)
        assertSame(RunState.SessionExpired, run.start())
        assertTrue(run.isTerminal)
        assertNull(run.currentSeat)
        assertNull(run.currentIndex)
    }

    @Test
    fun captchaRejectedReloadsOnlySameSeatAndCannotReuseOldInput() {
        val run = newRun(1L, 2L)
        val oldSubmitting = run.reachSubmitting(captchaTag = 7)
        val reload = run.onCaptchaRejected("验证码错误") as RunState.Preparing
        assertEquals(0, reload.index)
        assertEquals(1L, reload.seat.id)
        assertEquals(PrepareStage.LOAD_CAPTCHA, reload.stage)
        assertEquals("验证码错误", run.lastFailure)
        assertFalse(run.isTerminal)
        assertEquals(listOf(2L), run.planFailover().map { it.id })
        // 旧票据的键盘输入或提交结果不能再次驱动状态机。
        assertSame(reload, run.onCaptchaInput("AB12"))
        assertSame(reload, run.onSubmissionResult(BookingOutcome.Success("旧票据不应成功")))
        val fresh = run.onCaptchaLoaded(captcha(8)) as RunState.AwaitingCaptcha
        assertEquals(8, fresh.captcha.bytes.last().toInt())
        assertEquals("AB12", oldSubmitting.captcha)
    }

    @Test
    fun captchaRejectedIgnoredOutsideSubmittingAndDefaultMessageIsHonest() {
        val awaiting = newRun(1L)
        val state = awaiting.reachAwaiting()
        assertSame(state, awaiting.onCaptchaRejected("验证码错误"))
        awaiting.onCaptchaInput("AB12")
        val preparing = awaiting.onCaptchaRejected(null) as RunState.Preparing
        assertEquals("图形验证码未通过", awaiting.lastFailure)
        assertEquals(PrepareStage.LOAD_CAPTCHA, preparing.stage)
    }

    @Test
    fun onlyExplicitCaptchaMessagesAreClassifiedForRetry() {
        assertTrue(LibraryRules.isCaptchaRejection("验证码错误"))
        assertTrue(LibraryRules.isCaptchaRejection(" 图形验证碼不正确 "))
        assertTrue(LibraryRules.isCaptchaRejection("Invalid CAPTCHA"))
        assertFalse(LibraryRules.isCaptchaRejection(null))
        assertFalse(LibraryRules.isCaptchaRejection(""))
        assertFalse(LibraryRules.isCaptchaRejection("该座位已被预约"))
        assertFalse(LibraryRules.isCaptchaRejection("账号被锁定"))
        assertFalse(LibraryRules.isCaptchaRejection("预约过于频繁，请稍后再试"))
    }
}
