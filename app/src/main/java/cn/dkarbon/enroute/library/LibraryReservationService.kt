package cn.dkarbon.enroute.library

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * High-level façade intended for the UI/ViewModel.
 *
 * Public data and captcha calls are read-only. Booking is always an explicit chain chosen by the
 * caller: `prepareAttempt` (tips must be Ready) -> `fetchCaptcha` -> user types captcha ->
 * `submitBooking`. The service never retries, submits concurrently or calls a profile-update API.
 *
 * Typical seat-attempt loop:
 * ```kotlin
 * val service = LibraryReservationService(sessionStore)
 * val session = sessionStore.load()?.takeIf { it.isUsable }
 * val run = SeatBookingRun(selectedSeats, begin, end, session?.accNo ?: 0L)
 * run.start()
 * // While state is Preparing:
 * //   - CHECK_TIPS: call service.prepareAttempt(run.currentSeat!!, begin, end)
 * //     Ready -> run.onTipsAccepted(ticket.tipsDataJson)
 * //     Refused(sessionExpired) -> run.onSessionExpired(); Refused(other) -> run.onPreparationRejected(...)
 * //     Uncertain -> run.onPreparationUncertain(...)
 * //   - LOAD_CAPTCHA: call service.fetchCaptcha()
 * //     success -> run.onCaptchaLoaded(image); failure of definite business -> onPreparationRejected
 * //     ambiguous network -> onPreparationUncertain
 * // While state is AwaitingCaptcha, show state.captcha in the UI, collect four characters and call
 * // run.onCaptchaInput(input) to receive Submitting(index, seat, normalizedCaptcha).
 * // Submit only that seat's normalizedCaptcha, then pass BookingOutcome to run.onSubmissionResult().
 * // Failed (not 300) moves to the next seat and requires a brand-new captcha image.
 * // code 300 pauses as SessionExpired; Unknown/Uncertain pauses the whole run for manual checking.
 * ```
 */
class LibraryReservationService(
    private val store: LibrarySessionStore,
    val client: LibraryPortalClient = LibraryPortalClient.from(store),
) {
    suspend fun fetchHome(): LibraryOverview = client.fetchHome()

    suspend fun fetchArea(areaId: Long, date: LocalDate): AreaBoard = client.fetchArea(areaId, date)

    suspend fun fetchReservations(
        page: Int = 1,
        pageSize: Int = 20,
        beginDate: LocalDate? = null,
        endDate: LocalDate? = null,
    ): ReservationPage = client.fetchReservations(page, pageSize, beginDate, endDate)

    suspend fun fetchCredits(page: Int = 1, pageSize: Int = 20): RecordPage =
        client.fetchCredits(page, pageSize)

    /**
     * Read-only account view from the locally captured session. This does not call `account/info`
     * and does not claim that trueName/logonName were re-verified by the server.
     */
    fun fetchAccount(): LibraryAccount? {
        val session = store.load() ?: return null
        return LibraryAccount(
            accNo = session.accNo,
            trueName = session.trueName,
            logonName = session.logonName,
            expired = session.expired,
        )
    }

    /** Current restored session, including an expired marker; null means no usable local data. */
    fun currentSession(): LibrarySession? = store.load()

    /**
     * Calls `device/tips` first. Only a code-0 tips answer returns [AttemptTicket.Ready]; a nonzero
     * business code refuses this seat, while an ambiguous transport failure is Uncertain.
     */
    suspend fun prepareAttempt(
        seat: LibrarySeat,
        begin: LocalDateTime,
        end: LocalDateTime,
    ): AttemptTicket {
        val session = store.load()
        if (session == null || session.token.isBlank() || session.expired) {
            return AttemptTicket.Refused(300, "登录已过期，请重新登录", sessionExpired = true)
        }
        if (session.accNo == null) {
            return AttemptTicket.Refused(null, "登录信息不完整，请重新登录", sessionExpired = true)
        }
        if (seat.ruleId == null) {
            return AttemptTicket.Refused(null, "该座位缺少预约规则，暂不能预约")
        }
        if (!begin.truncatedTo(ChronoUnit.MINUTES).isBefore(end.truncatedTo(ChronoUnit.MINUTES))) {
            return AttemptTicket.Refused(null, "预约结束时间必须晚于开始时间")
        }
        return when (val check = client.checkTips(seat, begin)) {
            is TipsCheck.Allowed -> AttemptTicket.Ready(
                seat = seat,
                begin = begin,
                end = end,
                tipsDataJson = check.dataJson,
                message = check.message,
            )
            is TipsCheck.Refused -> AttemptTicket.Refused(check.code, check.message, check.sessionExpired)
            is TipsCheck.Uncertain -> AttemptTicket.Uncertain(check.message)
        }
    }

    /** Fetches a new captcha image bound to the shared cookie session. Does not perform OCR. */
    suspend fun fetchCaptcha(): CaptchaImage = client.fetchCaptcha()

    /**
     * Submits the eleven-field JSON reservation request using the caller-supplied app account
     * number. The caller must have obtained a Ready ticket and a fresh captcha for this attempt.
     */
    suspend fun submitBooking(
        seat: LibrarySeat,
        begin: LocalDateTime,
        end: LocalDateTime,
        captcha: String,
        memo: String = "",
        appAccNo: Long,
    ): BookingOutcome = client.submitBooking(seat, begin, end, captcha, memo, appAccNo)

    /** Convenience overload that takes appAccNo from the currently usable local session. */
    suspend fun submitForCurrentSession(
        seat: LibrarySeat,
        begin: LocalDateTime,
        end: LocalDateTime,
        captcha: String,
        memo: String = "",
    ): BookingOutcome {
        val session = store.load()?.takeIf { it.isUsable } ?: return BookingOutcome.SessionExpired
        val accNo = session.accNo ?: return BookingOutcome.SessionExpired
        return client.submitBooking(seat, begin, end, captcha, memo, accNo)
    }

    /** Cancel one record by its non-empty UUID. Only `uuid` is sent as a query parameter. */
    suspend fun cancelReservation(uuid: String): LibraryActionResult = client.cancelReservation(uuid)

    /** Temporarily leave one reservation. Only `{"resvId":...}` is sent. */
    suspend fun tempLeave(resvId: Long): LibraryActionResult = client.tempLeave(resvId)

    suspend fun earlyEnd(uuid: String): LibraryActionResult = client.earlyEnd(uuid)
    suspend fun endReserve(resvId: Long): LibraryActionResult = client.endReserve(resvId)
    suspend fun renewalQuote(resvId: Long): RenewalQuote = client.renewalQuote(resvId)
    suspend fun renewReservation(resvId: Long, duration: Int): LibraryActionResult =
        client.renewReservation(resvId, duration)
    suspend fun fetchSignRecords(resvId: Long, page: Int = 1, pageSize: Int = 20): RecordPage =
        client.fetchSignRecords(resvId, page, pageSize)
    suspend fun fetchHelp(): List<LibraryHelpSection> = client.fetchHelp()
    suspend fun fetchOwnFeedback(page: Int = 1, pageSize: Int = 20): FeedbackPage =
        client.fetchOwnFeedback(page, pageSize)
    suspend fun submitFeedback(content: String): LibraryActionResult = client.submitFeedback(content)
    suspend fun markFeedbackRead(uuid: String): LibraryActionResult = client.markFeedbackRead(uuid)
    suspend fun fetchContactDetails(): LibraryContactDetails = client.fetchContactDetails()
    suspend fun fetchCreditSurplus(): CreditSurplus = client.fetchCreditSurplus()
    suspend fun updateContact(field: String, value: String): LibraryActionResult =
        client.updateContact(field, value)

    /**
     * No endpoint is invented for check-in from reservation, resuming after temporary leave,
     * or a separate punished-record page. Those are not exposed until their contracts are verified.
     */
}
