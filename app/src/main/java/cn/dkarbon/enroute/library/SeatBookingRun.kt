package cn.dkarbon.enroute.library

import java.time.LocalDateTime

enum class PrepareStage {
    CHECK_TIPS,
    LOAD_CAPTCHA,
}

/**
 * State of a multi-seat failover run.
 *
 * Active states: Idle, Preparing, AwaitingCaptcha, Submitting.
 * Terminal states: Success, Exhausted, Stopped, SessionExpired, Uncertain.
 *
 * `Uncertain` is intentionally terminal: after an ambiguous submit the controller will not switch
 * seats or resubmit. The user must refresh own reservations before starting a new run.
 */
sealed class RunState {
    object Idle : RunState()
    data class Preparing(
        val index: Int,
        val seat: LibrarySeat,
        val stage: PrepareStage,
    ) : RunState()

    data class AwaitingCaptcha(
        val index: Int,
        val seat: LibrarySeat,
        val captcha: CaptchaImage,
    ) : RunState()

    data class Submitting(
        val index: Int,
        val seat: LibrarySeat,
        val captcha: String,
    ) : RunState()

    data class Success(
        val index: Int,
        val seat: LibrarySeat,
        val outcome: BookingOutcome.Success,
    ) : RunState()

    object Exhausted : RunState()
    object Stopped : RunState()
    object SessionExpired : RunState()
    data class Uncertain(
        val index: Int,
        val seat: LibrarySeat,
        val message: String? = null,
    ) : RunState()
}

/** Low-level events accepted by [SeatBookingRun.step]. Convenience methods wrap these. */
sealed class RunEvent {
    object Start : RunEvent()

    /** Tips returned code 0 for the current seat; next step is loading a fresh captcha. */
    data class TipsAccepted(val tipsDataJson: String? = null) : RunEvent()

    /**
     * A definite non-success while preparing: tips code != 0, captcha endpoint business error, or
     * another explicit seat-level refusal. Code 300 instead pauses as SessionExpired.
     * This event must never be emitted for a timeout or uncertain network response.
     */
    data class PreparationRejected(
        val message: String? = null,
        val code: Int? = null,
    ) : RunEvent()

    /** A new captcha image for the current seat; valid only after tips were accepted. */
    data class CaptchaLoaded(
        val captcha: CaptchaImage,
        val tipsDataJson: String? = null,
    ) : RunEvent()

    /** User-entered captcha. Trimmed/uppercased to four [A-Z0-9] characters. */
    data class CaptchaInput(val captcha: String) : RunEvent()

    /** Result of submitting the current seat with the captcha captured in Submitting. */
    data class SubmissionResult(val outcome: BookingOutcome) : RunEvent()

    /** 明确的图形码拒绝可回到同候选取新图；手机端不自动调用，手机端手输失败走普通业务结果。 */
    data class CaptchaRejected(val message: String? = null) : RunEvent()

    /** Ambiguous preparation/network failure; stops without switching seats. */
    data class PreparationUncertain(val message: String? = null) : RunEvent()

    /** Ambiguous submit result; stops without switching seats or retrying. */
    data class SubmissionUncertain(val message: String? = null) : RunEvent()

    object SessionExpired : RunEvent()
    object Stop : RunEvent()
}

/**
 * Pure-JVM, manually driven multi-seat attempt controller. It performs no network/Android work.
 *
 * Typical ViewModel loop:
 * ```kotlin
 * val run = SeatBookingRun(selectedSeats, begin, end, accNo)
 * run.setOnStateChanged { render(it) }
 * when (val s = run.start()) {
 *     is RunState.Preparing -> launch {
 *         if (s.stage == PrepareStage.CHECK_TIPS) {
 *             when (val ticket = service.prepareAttempt(s.seat, begin, end)) {
 *                 is AttemptTicket.Ready -> run.onTipsAccepted(ticket.tipsDataJson)
 *                 is AttemptTicket.Refused ->
 *                     if (ticket.sessionExpired) run.onSessionExpired()
 *                     else run.onPreparationRejected(ticket.message, ticket.code)
 *                 is AttemptTicket.Uncertain -> run.onPreparationUncertain(ticket.message)
 *             }
 *         } else {
 *             // Fetch a brand-new image for this seat. Only a definite business error should call
 *             // onPreparationRejected; timeout/ambiguous transport calls onPreparationUncertain.
 *             try { run.onCaptchaLoaded(service.fetchCaptcha()) }
 *             catch (e: LibraryApiException) { run.onPreparationRejected(e.message, e.code) }
 *             catch (e: LibrarySessionExpiredException) { run.onSessionExpired() }
 *             catch (e: LibraryException) { run.onPreparationUncertain(e.message) }
 *         }
 *     }
 *     is RunState.AwaitingCaptcha -> showCaptcha(s.captcha) // collect user input
 *     is RunState.Submitting -> launch {
 *         run.onSubmissionResult(service.submitBooking(
 *             s.seat, begin, end, s.captcha, memo, accNo))
 *     }
 *     else -> Unit
 * }
 * // After user enters four characters:
 * run.onCaptchaInput(input) // -> Submitting(index, seat, normalizedCaptcha)
 * // After a Failed business result the run enters Preparing(next, CHECK_TIPS) or Exhausted.
 * // After SessionExpired/Unknown/Uncertain it stops; refresh reservations before any new run.
 * ```
 *
 * Order is always the caller's order, duplicates by `devId` are removed keeping the first. Each
 * seat is attempted at most once, one captcha is used per submit, no timer/auto-retry is present.
 */
class SeatBookingRun(
    seats: List<LibrarySeat>,
    val begin: LocalDateTime,
    val end: LocalDateTime,
    val accNo: Long,
    onStateChanged: ((RunState) -> Unit)? = null,
) {
    val seats: List<LibrarySeat> = seats.distinctBy { it.id }

    var state: RunState = RunState.Idle
        private set

    var lastFailure: String? = null
        private set

    private var listener: ((RunState) -> Unit)? = onStateChanged

    val currentSeat: LibrarySeat?
        get() = when (val s = state) {
            is RunState.Preparing -> s.seat
            is RunState.AwaitingCaptcha -> s.seat
            is RunState.Submitting -> s.seat
            is RunState.Success -> s.seat
            is RunState.Uncertain -> s.seat
            else -> null
        }

    val currentIndex: Int?
        get() = when (val s = state) {
            is RunState.Preparing -> s.index
            is RunState.AwaitingCaptcha -> s.index
            is RunState.Submitting -> s.index
            is RunState.Success -> s.index
            is RunState.Uncertain -> s.index
            else -> null
        }

    val isTerminal: Boolean
        get() = when (state) {
            RunState.Idle, is RunState.Preparing, is RunState.AwaitingCaptcha, is RunState.Submitting -> false
            RunState.Exhausted, RunState.Stopped, RunState.SessionExpired,
            is RunState.Success, is RunState.Uncertain -> true
        }

    fun setOnStateChanged(listener: ((RunState) -> Unit)?) {
        this.listener = listener
    }

    /**
     * Ordered candidates eligible for automatic failover from the current state. Idle lists all;
     * active preparation states list those after the current seat. Every terminal state — including
     * Success and Uncertain — returns empty: no further automatic attempt is permitted.
     */
    fun planFailover(): List<LibrarySeat> = when (val s = state) {
        RunState.Idle -> seats
        is RunState.Preparing -> seats.drop(s.index + 1)
        is RunState.AwaitingCaptcha -> seats.drop(s.index + 1)
        is RunState.Submitting -> seats.drop(s.index + 1)
        else -> emptyList()
    }

    fun start(): RunState = step(RunEvent.Start)
    fun onTipsAccepted(tipsDataJson: String? = null): RunState = step(RunEvent.TipsAccepted(tipsDataJson))
    fun onPreparationRejected(message: String? = null, code: Int? = null): RunState =
        step(RunEvent.PreparationRejected(message, code))

    fun onCaptchaLoaded(captcha: CaptchaImage, tipsDataJson: String? = null): RunState =
        step(RunEvent.CaptchaLoaded(captcha, tipsDataJson))

    fun onCaptchaInput(input: String): RunState = step(RunEvent.CaptchaInput(input))
    fun onSubmissionResult(outcome: BookingOutcome): RunState = step(RunEvent.SubmissionResult(outcome))
    fun onCaptchaRejected(message: String? = null): RunState = step(RunEvent.CaptchaRejected(message))
    fun onPreparationUncertain(message: String? = null): RunState = step(RunEvent.PreparationUncertain(message))
    fun onSubmissionUncertain(message: String? = null): RunState = step(RunEvent.SubmissionUncertain(message))
    fun onSessionExpired(): RunState = step(RunEvent.SessionExpired)
    fun stop(): RunState = step(RunEvent.Stop)

    /** Single transition entry point. Events invalid for the current state are ignored. */
    fun step(event: RunEvent): RunState {
        val next = reduce(event)
        if (next !== state) {
            state = next
            listener?.invoke(next)
        }
        return state
    }

    private fun reduce(event: RunEvent): RunState {
        return when (event) {
            RunEvent.Start -> {
                if (state !== RunState.Idle) return state
                when {
                    seats.isEmpty() -> RunState.Exhausted
                    accNo <= 0L -> RunState.SessionExpired
                    else -> RunState.Preparing(0, seats[0], PrepareStage.CHECK_TIPS)
                }
            }
            is RunEvent.TipsAccepted -> {
                val s = state
                if (s is RunState.Preparing && s.stage == PrepareStage.CHECK_TIPS) {
                    s.copy(stage = PrepareStage.LOAD_CAPTCHA)
                } else {
                    state
                }
            }
            is RunEvent.PreparationRejected -> {
                val s = state
                if (s !is RunState.Preparing) return state
                if (event.code == 300) return RunState.SessionExpired
                lastFailure = event.message ?: "该候选座位未能通过预约前校验"
                nextCandidateAfter(s.index)
            }
            is RunEvent.CaptchaLoaded -> {
                val s = state
                if (s is RunState.Preparing && s.stage == PrepareStage.LOAD_CAPTCHA) {
                    RunState.AwaitingCaptcha(s.index, s.seat, event.captcha)
                } else {
                    state
                }
            }
            is RunEvent.CaptchaInput -> {
                val s = state
                if (s !is RunState.AwaitingCaptcha) return state
                val normalized = LibraryRules.normalizeCaptcha(event.captcha)
                if (!LibraryRules.isValidCaptcha(normalized)) {
                    throw IllegalArgumentException("请输入4位字母或数字验证码")
                }
                RunState.Submitting(s.index, s.seat, normalized)
            }
            is RunEvent.SubmissionResult -> {
                val s = state
                if (s !is RunState.Submitting) return state
                when (val outcome = event.outcome) {
                    is BookingOutcome.Success -> RunState.Success(s.index, s.seat, outcome)
                    BookingOutcome.SessionExpired -> RunState.SessionExpired
                    is BookingOutcome.Failed -> {
                        if (outcome.code == 300) {
                            RunState.SessionExpired
                        } else {
                            lastFailure = outcome.message
                            nextCandidateAfter(s.index)
                        }
                    }
                    is BookingOutcome.Unknown -> {
                        lastFailure = outcome.message
                        RunState.Uncertain(s.index, s.seat, outcome.message)
                    }
                }
            }
            is RunEvent.CaptchaRejected -> {
                val s = state
                if (s !is RunState.Submitting) return state
                lastFailure = event.message ?: "图形验证码未通过"
                RunState.Preparing(s.index, s.seat, PrepareStage.LOAD_CAPTCHA)
            }
            is RunEvent.PreparationUncertain -> {
                val s = state
                if (s !is RunState.Preparing) return state
                val message = event.message ?: "预约条件尚未确认，请稍后重试"
                lastFailure = message
                RunState.Uncertain(s.index, s.seat, message)
            }
            is RunEvent.SubmissionUncertain -> {
                val s = state
                if (s !is RunState.Submitting) return state
                val message = event.message ?: "预约结果未知，请刷新“我的预约”确认结果"
                lastFailure = message
                RunState.Uncertain(s.index, s.seat, message)
            }
            RunEvent.SessionExpired -> when (state) {
                RunState.Idle, is RunState.Preparing, is RunState.AwaitingCaptcha, is RunState.Submitting ->
                    RunState.SessionExpired
                else -> state
            }
            RunEvent.Stop -> when (state) {
                RunState.Idle, is RunState.Preparing, is RunState.AwaitingCaptcha, is RunState.Submitting ->
                    RunState.Stopped
                else -> state
            }
        }
    }

    private fun nextCandidateAfter(index: Int): RunState {
        val next = index + 1
        return if (next in seats.indices) {
            RunState.Preparing(next, seats[next], PrepareStage.CHECK_TIPS)
        } else {
            RunState.Exhausted
        }
    }
}

/** Compatibility alias for callers that prefer the queue-oriented name. */
typealias SeatAttemptQueue = SeatBookingRun
