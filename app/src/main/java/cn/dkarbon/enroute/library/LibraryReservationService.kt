package cn.dkarbon.enroute.library

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    /**
     * Optional single-flight recovery gate. The app wires [LibraryAuthRecovery] to the unified
     * encrypted credential and [LibraryPortalCasAuthenticator]; without a gate, [recoverSession]
     * reports that automatic reauthentication is not configured. No failed recovery fabricates
     * a session, and writes rejected with code 300 are never replayed automatically.
     */
    private val recovery: LibraryAuthRecovery? = null,
) {
    /**
     * Recovery hand-off for a rejected library token (including the `code=300` session-expired
     * path). It never manufactures a token: the result is only Recovered/AlreadyFresh when a real
     * injected authenticator returned and persisted a different usable session.
     */
    /**
     * Manual WebView fallback: the portal cookie was just imported into the API client, so ask
     * `auth/userInfo` for the real token/accNo and persist it only when usable. This does not
     * touch the unified credential store and never invents a session from a redirect alone.
     */
    suspend fun capturePortalSessionFromCookies(): LibrarySession? {
        val session = runCatching { client.fetchUserInfoSession() }.getOrNull() ?: return null
        if (!session.isUsable) return null
        return if (withContext(Dispatchers.IO) { runCatching { store.save(session) }.getOrDefault(false) }) {
            session
        } else null
    }

    /** Persists a session parsed from the portal SPA's own storage after WebView login. */
    suspend fun persistCapturedSession(session: LibrarySession): Boolean {
        if (!session.isUsable) return false
        return withContext(Dispatchers.IO) { runCatching { store.save(session) }.getOrDefault(false) }
    }

    suspend fun recoverSession(
        rejectedToken: String? = store.load()?.token,
    ): LibraryRecoveryResult =
        recovery?.recover(rejectedToken) ?: LibraryRecoveryResult.Unavailable(
            LibraryRecoveryResult.Reason.AUTHENTICATOR_NOT_CONFIGURED,
        )

    private suspend fun recoverRejected(rejectedToken: String?): Boolean {
        val result = recovery?.recover(rejectedToken) ?: return false
        return result is LibraryRecoveryResult.Recovered || result is LibraryRecoveryResult.AlreadyFresh
    }

    /**
     * A read-only request rejected with the explicit session-expired signal may be replayed once
     * after the single-flight gate installs a different usable token. Network errors and unknown
     * write outcomes never enter this path.
     */
    private suspend fun <T> renewedRead(block: suspend () -> T): T {
        val before = runCatching { store.load()?.token }.getOrNull()
        return try {
            block()
        } catch (e: LibrarySessionExpiredException) {
            if (!recoverRejected(before)) throw e
            block()
        }
    }

    /** Refresh a rejected token after a definite code-300 write refusal; never replay the write. */
    private suspend fun recoverAfterWrite(outcome: LibraryActionResult): LibraryActionResult {
        if (outcome is LibraryActionResult.SessionExpired) {
            recoverRejected(runCatching { store.load()?.token }.getOrNull())
        }
        return outcome
    }

    suspend fun fetchHome(): LibraryOverview = client.fetchHome()

    suspend fun fetchArea(areaId: Long, date: LocalDate): AreaBoard =
        renewedRead { client.fetchArea(areaId, date) }

    suspend fun fetchSeatBackground(areaId: Long): ByteArray? =
        renewedRead { client.fetchSeatBackground(areaId) }

    suspend fun fetchReservations(
        page: Int = 1,
        pageSize: Int = 20,
        beginDate: LocalDate? = null,
        endDate: LocalDate? = null,
        needStatus: Int = 6,
    ): ReservationPage = renewedRead { client.fetchReservations(page, pageSize, beginDate, endDate, needStatus) }

    suspend fun fetchRuntimePolicy(): LibraryRuntimePolicy = renewedRead { client.fetchRuntimePolicy() }
    suspend fun fetchPendingSignOff(): List<LibraryReservation> = renewedRead { client.fetchPendingSignOff() }

    suspend fun fetchCredits(page: Int = 1, pageSize: Int = 20): RecordPage =
        renewedRead { client.fetchCredits(page, pageSize) }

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
        var session = store.load()
        if (session == null || session.token.isBlank() || session.expired) {
            if (!recoverRejected(session?.token)) {
                return AttemptTicket.Refused(300, "登录已过期，请重新登录", sessionExpired = true)
            }
            session = store.load()?.takeIf { it.isUsable }
                ?: return AttemptTicket.Refused(300, "登录已过期，请重新登录", sessionExpired = true)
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
        val rejectedToken = session.token
        var check = try {
            client.checkTips(seat, begin)
        } catch (_: LibrarySessionExpiredException) {
            TipsCheck.Refused(300, "登录已过期，请重新登录", sessionExpired = true)
        }
        if (check is TipsCheck.Refused && check.sessionExpired && recoverRejected(rejectedToken)) {
            check = try {
                client.checkTips(seat, begin)
            } catch (_: LibrarySessionExpiredException) {
                TipsCheck.Refused(300, "登录已过期，请重新登录", sessionExpired = true)
            }
        }
        return when (check) {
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
    suspend fun fetchCaptcha(): CaptchaImage = renewedRead { client.fetchCaptcha() }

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
        val outcome = client.submitBooking(seat, begin, end, captcha, memo, accNo)
        if (outcome is BookingOutcome.SessionExpired) recoverRejected(session.token)
        return outcome
    }

    /** Cancel one record by its non-empty UUID. Only `uuid` is sent in the JSON body. */
    suspend fun cancelReservation(uuid: String): LibraryActionResult =
        recoverAfterWrite(client.cancelReservation(uuid))

    /** Temporarily leave one reservation. Only `{"resvId":...}` is sent. */
    suspend fun tempLeave(resvId: Long): LibraryActionResult =
        recoverAfterWrite(client.tempLeave(resvId))

    suspend fun earlyEnd(uuid: String): LibraryActionResult = recoverAfterWrite(client.earlyEnd(uuid))
    suspend fun endReserve(resvId: Long): LibraryActionResult = recoverAfterWrite(client.endReserve(resvId))
    suspend fun renewalQuote(resvId: Long): RenewalQuote = renewedRead { client.renewalQuote(resvId) }
    suspend fun renewReservation(resvId: Long, duration: Int): LibraryActionResult =
        recoverAfterWrite(client.renewReservation(resvId, duration))
    suspend fun fetchSignRecords(resvId: Long, page: Int = 1, pageSize: Int = 20): RecordPage =
        renewedRead { client.fetchSignRecords(resvId, page, pageSize) }
    suspend fun fetchHelp(): List<LibraryHelpSection> = renewedRead { client.fetchHelp() }
    suspend fun fetchOwnFeedback(page: Int = 1, pageSize: Int = 20): FeedbackPage =
        renewedRead { client.fetchOwnFeedback(page, pageSize) }
    suspend fun submitFeedback(content: String): LibraryActionResult =
        recoverAfterWrite(client.submitFeedback(content))
    suspend fun markFeedbackRead(uuid: String): LibraryActionResult =
        recoverAfterWrite(client.markFeedbackRead(uuid))
    suspend fun fetchContactDetails(): LibraryContactDetails = renewedRead { client.fetchContactDetails() }
    suspend fun fetchCreditSurplus(): CreditSurplus = renewedRead { client.fetchCreditSurplus() }
    suspend fun updateContact(field: String, value: String): LibraryActionResult =
        recoverAfterWrite(client.updateContact(field, value))

    /**
     * No endpoint is invented for check-in from reservation, resuming after temporary leave,
     * or a separate punished-record page. Those are not exposed until their contracts are verified.
     */
}
