package cn.dkarbon.enroute.ui.user

import android.app.Application
import android.graphics.BitmapFactory
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import cn.dkarbon.enroute.library.AttemptTicket
import cn.dkarbon.enroute.library.BookingOutcome
import cn.dkarbon.enroute.library.CreditSurplus
import cn.dkarbon.enroute.data.CredentialStore
import cn.dkarbon.enroute.library.FeedbackPage
import cn.dkarbon.enroute.library.LibraryAuthRecovery
import cn.dkarbon.enroute.library.LibraryContactDetails
import cn.dkarbon.enroute.library.LibraryFeedbackItem
import cn.dkarbon.enroute.library.LibraryHelpSection
import cn.dkarbon.enroute.library.LibraryActionResult
import cn.dkarbon.enroute.library.LibraryApiException
import cn.dkarbon.enroute.library.LibraryException
import cn.dkarbon.enroute.library.LibraryOverview
import cn.dkarbon.enroute.library.LibraryOpenRange
import cn.dkarbon.enroute.library.LibraryRecord
import cn.dkarbon.enroute.library.LibraryReservation
import cn.dkarbon.enroute.library.LibraryReservationService
import cn.dkarbon.enroute.library.LibraryRuntimePolicy
import cn.dkarbon.enroute.library.LibrarySeat
import cn.dkarbon.enroute.library.LibrarySeatRules
import cn.dkarbon.enroute.library.LibrarySession
import cn.dkarbon.enroute.library.LibrarySessionExpiredException
import cn.dkarbon.enroute.library.LibrarySessionStore
import cn.dkarbon.enroute.library.LibraryPortalClient
import cn.dkarbon.enroute.library.LibraryPortalCasAuthenticator
import cn.dkarbon.enroute.library.LibraryRecoveryResult
import cn.dkarbon.enroute.library.LibrarySessionCapture
import cn.dkarbon.enroute.library.PrepareStage
import cn.dkarbon.enroute.library.ReservationCapabilities
import cn.dkarbon.enroute.library.RenewalQuote
import cn.dkarbon.enroute.library.RemoteSeatClient
import cn.dkarbon.enroute.library.RemoteSeatException
import cn.dkarbon.enroute.library.RemoteSeatJob
import cn.dkarbon.enroute.library.RemoteSeatJobStore
import cn.dkarbon.enroute.library.RemoteSeatState
import cn.dkarbon.enroute.library.RemoteSeatTicket
import cn.dkarbon.enroute.library.RunState
import cn.dkarbon.enroute.library.SeatAvailability
import cn.dkarbon.enroute.library.SeatBookingRun
import cn.dkarbon.enroute.library.SeatMapTone
import cn.dkarbon.enroute.library.SeatRule
import cn.dkarbon.enroute.library.SeatSlotPlan
import cn.dkarbon.enroute.library.UnifiedLibraryCredentialSource
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class LibraryTab(val label: String) {
    Seats("选座"),
    TimedSeat("定时抢座"),
    Reservations("预约"),
    Credits("信用"),
    More("更多"),
    Help("帮助"),
    Feedback("反馈"),
    About("关于"),
}

data class LibraryUiState(
    val savedSession: Boolean = false,
    val sessionUsable: Boolean = false,
    val sessionExpired: Boolean = false,
    /** True while the app is using the shared encrypted campus credentials to obtain a library session. */
    val sessionConnecting: Boolean = false,
    val displayName: String = "",
    val overview: LibraryOverview? = null,
    val homeLoading: Boolean = false,
    val homeMsg: String = "",
    val tab: LibraryTab = LibraryTab.Seats,
    val date: LocalDate = LocalDate.now(),
    val areaId: Long? = null,
    val areaName: String = "",
    val boardSeats: List<LibrarySeat> = emptyList(),
    val areaLoading: Boolean = false,
    val areaMsg: String = "",
    /** Artwork published by the library for the selected area; null until decoded. */
    val seatBackground: ImageBitmap? = null,
    val seatBackgroundLoading: Boolean = false,
    val seatBackgroundAreaId: Long? = null,
    val seatBackgroundMsg: String = "",
    val selectedSeats: List<LibrarySeat> = emptyList(),
    /** 定时抢座专属候选座位（与现场手动预约的 selectedSeats 完全分开存储，互不覆盖） */
    val timedSelectedSeats: List<LibrarySeat> = emptyList(),
    /** 定时选座图独立日期（默认取首选时段日期，不影响现场选座图） */
    val timedBoardDate: LocalDate = LocalDate.now(),
    val beginMinutes: Int = 9 * 60,
    val endMinutes: Int = 11 * 60,
    val policy: LibraryRuntimePolicy = LibraryRuntimePolicy(),
    val slotPlan: SeatSlotPlan = SeatSlotPlan(emptyList(), emptyList(), null, null, null),
    val slotReason: String = "",
    val boardRule: SeatRule? = null,
    val boardOpenTimes: List<LibraryOpenRange> = emptyList(),
    val boardOpenStart: String? = null,
    val boardOpenEnd: String? = null,
    val sessionLogonName: String? = null,
    val reservationsNeedStatus: Int = 6,
    val signOffOnly: Boolean = false,
    val run: RunState? = null,
    val runVisible: Boolean = false,
    val runFailure: String? = null,
    val reservations: List<LibraryReservation>? = null,
    val reservationsTotal: Int? = null,
    val reservationsLoading: Boolean = false,
    val reservationsMsg: String = "",
    val reservationsActionMsg: String = "",
    val actionBusy: Boolean = false,
    val credits: List<LibraryRecord>? = null,
    val creditsTotal: Int? = null,
    val creditsLoading: Boolean = false,
    val creditsMsg: String = "",
    val sessionAccNo: Long? = null,
    val help: List<LibraryHelpSection>? = null,
    val helpLoading: Boolean = false,
    val helpMsg: String = "",
    val ownFeedback: FeedbackPage? = null,
    val ownFeedbackLoading: Boolean = false,
    val ownFeedbackMsg: String = "",
    val feedbackBusy: Boolean = false,
    val feedbackActionMsg: String = "",
    val feedbackDraftReset: Int = 0,
    val contact: LibraryContactDetails? = null,
    val contactLoading: Boolean = false,
    val contactMsg: String = "",
    val contactBusy: Boolean = false,
    val contactActionMsg: String = "",
    val creditSurplus: CreditSurplus? = null,
    val creditSurplusLoading: Boolean = false,
    val creditSurplusMsg: String = "",
    val renewalRecord: LibraryReservation? = null,
    val renewalQuote: RenewalQuote? = null,
    val renewalLoading: Boolean = false,
    val renewalMsg: String = "",
    /** Timed scheduling needs a deliberate consent because a portal session token leaves the phone. */
    val remoteDialogVisible: Boolean = false,
    val timedSeatVisible: Boolean = false,
    val remoteEditingPlan: Boolean = false,
    val remoteRunDate: LocalDate = LocalDate.now(),
    val remoteRunMinutes: Int = 0,
    val remoteConsent: Boolean = false,
    val remoteReloginConsent: Boolean = false,
    /** 定时抢座备选时段（最多 3 个；首选仍是上方 date/beginMinutes/endMinutes），按先后顺序依次尝试 */
    val backupSlots: List<Triple<LocalDate, Int, Int>> = emptyList(),
    /** 方案 B 选座抽屉展开档位：0 收起 / 1 半展开 */
    val seatDockExpanded: Boolean = false,
    val remoteBusy: Boolean = false,
    val remoteMsg: String = "",
    val remoteJob: RemoteSeatJob? = null,
    val remoteHasTicket: Boolean = false,
    val remoteLastCheckedAt: Long? = null,
    val loginVisible: Boolean = false,
    val banner: String = "",
)

/**
 * 图书馆子页的会话只在本机保存；页面进入只读取公开概况，不提交预约。
 * 每次真实预约尝试由 [SeatBookingRun] 手动驱动：一份验证码只提交一次。
 */
class LibrarySeatsViewModel(app: Application) : AndroidViewModel(app) {
    private val context = app.applicationContext
    private val store = LibrarySessionStore(context)
    private val remoteStore = RemoteSeatJobStore(context)
    private val remoteClient = RemoteSeatClient()
    private val unifiedCredentials = CredentialStore(context)
    private val recovery = LibraryAuthRecovery(
        sessions = store,
        credentials = UnifiedLibraryCredentialSource(unifiedCredentials),
        authenticator = LibraryPortalCasAuthenticator(),
    )
    private val service = LibraryReservationService(store, recovery = recovery)
    private val _ui = MutableStateFlow(LibraryUiState())
    val ui: StateFlow<LibraryUiState> = _ui.asStateFlow()
    private var entered = false
    private var activeRun: SeatBookingRun? = null
    private var autoRecovering = false
    /** An explicit library logout must not be undone by the next public overview refresh. */
    private var autoLoginSuppressed = false
    private var remoteTicket: RemoteSeatTicket? = null
    /** Loaders that were waiting for the automatic unified login, run once after success. */
    private val pendingAfterLogin = mutableListOf<() -> Unit>()
    private var captureInFlight = false
    private var acceptingToken: String? = null
    private var lastImportedCookieHash: Int? = null

    init {
        runCatching {
            cn.dkarbon.enroute.debug.DebugProbe.register("library") {
                val st = _ui.value
                mapOf(
                    "sessionUsable" to st.sessionUsable,
                    "sessionExpired" to st.sessionExpired,
                    "sessionConnecting" to st.sessionConnecting,
                    "savedSession" to st.savedSession,
                    "autoRecovering" to autoRecovering,
                    "autoLoginSuppressed" to autoLoginSuppressed,
                    "overviewLoaded" to (st.overview != null),
                    "boardSeatCount" to st.boardSeats.size,
                    "selectedCandidateCount" to st.selectedSeats.size,
                    "tab" to st.tab.name,
                    "loginVisible" to st.loginVisible,
                    "timedSeatVisible" to st.timedSeatVisible,
                    "remoteHasTicket" to st.remoteHasTicket,
                    "remoteJobState" to (st.remoteJob?.state?.name ?: "none"),
                    "remoteStepCount" to (st.remoteJob?.steps?.size ?: 0),
                    "remoteBusy" to st.remoteBusy,
                    "boardEarliestMin" to (st.boardRule?.earliestMinutes ?: -1),
                    "boardLatestMin" to (st.boardRule?.latestMinutes ?: -1),
                    "boardOpen" to (st.boardOpenStart + "-" + st.boardOpenEnd),
                    "boardDate" to st.date.toString(),
                    "remoteMsg" to st.remoteMsg,
                )
            }
        }
        // A verified replacement saved from Settings must take effect without waiting for the
        // user to find a refresh button or recreating this activity-scoped view model.
        viewModelScope.launch {
            CredentialStore.saveRevision.collect { revision ->
                if (revision > 0L && entered) {
                    autoLoginSuppressed = false
                    recovery.clearFailureLatch()
                    refreshLocalSession()
                    if (!_ui.value.sessionUsable) ensureUnifiedSession()
                }
            }
        }
    }

    fun enter() {
        // The view model is activity-scoped. Every new visit still refreshes live data instead
        // of showing the overview/seat balances and private tabs from the previous visit forever.
        entered = true
        refreshLocalSession()
        refreshRemoteTicket()
        loadOverview()
        ensureUnifiedSession()
        refreshVisibleLiveData()
    }

    /** Account records and live balances are re-read on activation; static help stays cached here. */
    private fun refreshVisibleLiveData() {
        val state = _ui.value
        when (state.tab) {
            LibraryTab.Reservations -> loadReservations()
            LibraryTab.Credits -> {
                loadCredits()
                loadCreditSurplus()
            }
            LibraryTab.Feedback -> loadOwnFeedback()
            LibraryTab.TimedSeat -> if (state.areaId != null) loadArea()
            LibraryTab.Seats -> if (state.areaId != null) loadArea()
            else -> Unit
        }
    }

    private fun refreshRemoteTicket() {
        val ticket = runCatching { remoteStore.load() }.getOrNull()
        remoteTicket = ticket
        _ui.update { it.copy(remoteHasTicket = ticket != null) }
    }

    private fun refreshLocalSession() {
        val session = runCatching { store.load() }.getOrNull()
        _ui.update {
            it.copy(
                savedSession = session != null,
                sessionUsable = session?.isUsable == true,
                sessionExpired = session?.expired == true,
                sessionAccNo = session?.takeIf { it.isUsable }?.accNo,
                sessionLogonName = session?.takeIf { it.isUsable }?.logonName?.takeIf(String::isNotBlank),
                displayName = session?.trueName?.takeIf(String::isNotBlank)
                    ?: session?.logonName?.takeIf(String::isNotBlank).orEmpty(),
            )
        }
    }

    fun clearBanner() = _ui.update { it.copy(banner = "") }

    private fun failMessage(error: Throwable): String = when (error) {
        is LibraryException -> error.message?.takeIf(String::isNotBlank) ?: "图书馆门户暂时没有返回可用数据"
        else -> "图书馆门户暂时无法访问，请稍后重试"
    }

    fun loadOverview() {
        if (!_ui.value.sessionUsable) {
            // This is also the user's top-of-page refresh. Let it retry a previously failed login,
            // even when the public overview request is still running.
            recovery.clearFailureLatch()
            ensureUnifiedSession()
        }
        if (_ui.value.homeLoading) return
        _ui.update { it.copy(homeLoading = true, homeMsg = "") }
        viewModelScope.launch {
            try {
                val home = service.fetchHome()
                _ui.update { it.copy(overview = home, homeLoading = false, homeMsg = "") }
                // 方案 B 沉浸选座默认直接铺满座位图：首次拿到场馆树且尚未选区域时自动选第一个区域
                if (_ui.value.areaId == null && (_ui.value.tab == LibraryTab.Seats || _ui.value.timedSeatVisible || _ui.value.tab == LibraryTab.TimedSeat)) {
                    val firstArea = home.buildings.firstOrNull { it.areas.isNotEmpty() }?.areas?.firstOrNull()
                    if (firstArea != null) selectArea(firstArea.id, firstArea.name, forTimed = _ui.value.timedSeatVisible || _ui.value.tab == LibraryTab.TimedSeat)
                }
            } catch (e: Exception) {
                _ui.update { it.copy(homeLoading = false, homeMsg = failMessage(e)) }
            }
        }
    }

    fun openLogin() {
        recovery.clearFailureLatch()
        lastImportedCookieHash = null
        _ui.update { it.copy(loginVisible = true, banner = "") }
    }
    fun dismissLogin() = _ui.update { it.copy(loginVisible = false) }

    /**
     * Obtain the library portal session from the SAME encrypted unified-identity credential used
     * by URP. A fresh install with no library token therefore does not require a second login.
     * CAS runs off the main thread; [LibraryAuthRecovery] makes concurrent callers share one login.
     */
    private fun ensureUnifiedSession(onReady: (() -> Unit)? = null) {
        if (autoLoginSuppressed) return
        if (_ui.value.sessionUsable) {
            onReady?.invoke()
            return
        }
        if (onReady != null) pendingAfterLogin.add(onReady)
        if (autoRecovering) return
        val enabled = runCatching { unifiedCredentials.isEnabled() }.getOrDefault(false)
        val blocked = runCatching { unifiedCredentials.autoReloginBlocked() }.getOrDefault(false)
        val available = enabled && !blocked &&
            runCatching { unifiedCredentials.read() != null }.getOrDefault(false)
        if (!available) {
            pendingAfterLogin.clear()
            if (_ui.value.sessionExpired) {
                val why = when {
                    !enabled -> "本机未开启统一身份凭据保存"
                    blocked -> "统一身份自动登录已暂停"
                    else -> "本机没有保存统一身份凭据"
                }
                _ui.update { it.copy(banner = "门户会话已过期，$why；请手动登录，或先到教务设置保存凭据。") }
            }
            return
        }
        autoRecovering = true
        _ui.update { it.copy(sessionConnecting = true, banner = "正在使用本机统一身份凭据登录图书馆…") }
        viewModelScope.launch {
            val result = runCatching { service.recoverSession() }.getOrNull()
            autoRecovering = false
            refreshLocalSession()
            _ui.update { state ->
                val message = when (result) {
                    is LibraryRecoveryResult.Recovered -> "已通过学校统一身份认证自动登录图书馆"
                    is LibraryRecoveryResult.AlreadyFresh ->
                        if (state.sessionUsable && state.banner.startsWith("正在使用本机统一身份")) "" else state.banner
                    is LibraryRecoveryResult.Unavailable -> when (result.reason) {
                        LibraryRecoveryResult.Reason.CREDENTIALS_DISABLED -> "本机未开启统一身份凭据保存；可手动登录图书馆。"
                        LibraryRecoveryResult.Reason.RETRY_BLOCKED -> "统一身份自动登录已暂停；请核对统一身份账号密码，或手动登录图书馆。"
                        LibraryRecoveryResult.Reason.CREDENTIALS_MISSING -> "本机没有保存统一身份凭据；请先登录教务，或手动登录图书馆。"
                        LibraryRecoveryResult.Reason.AUTHENTICATOR_NOT_CONFIGURED -> "本机未配置统一身份自动登录；请手动登录图书馆。"
                        else -> "未能自动登录图书馆；请稍后刷新重试，或手动登录。"
                    }
                    is LibraryRecoveryResult.Failed -> when (result.reason) {
                        LibraryRecoveryResult.Reason.PERSIST_FAILED -> "已取得图书馆登录，但未能安全保存；请重试。"
                        LibraryRecoveryResult.Reason.TOKEN_NOT_RENEWED -> "学校认证没有返回新的图书馆会话；请稍后刷新重试，或手动登录。"
                        else -> "未能自动登录图书馆；统一身份认证未通过或暂时不可用。请稍后刷新重试，或手动登录。"
                    }
                    null -> "自动登录未能完成；请稍后刷新重试，或手动登录。"
                }
                state.copy(sessionConnecting = false, banner = message)
            }
            if (_ui.value.sessionUsable) {
                val callbacks = pendingAfterLogin.toList()
                pendingAfterLogin.clear()
                callbacks.forEach { callback -> runCatching { callback() } }
                reloadAfterLogin()
            } else {
                pendingAfterLogin.clear()
            }
        }
    }

    /** Only fills views that were waiting for a session; already displayed data is not discarded. */
    private fun reloadAfterLogin() {
        val state = _ui.value
        if (state.areaId != null && state.boardSeats.isEmpty() && !state.areaLoading &&
            state.areaMsg.isNotBlank()
        ) loadArea()
        when (state.tab) {
            LibraryTab.Reservations -> if (state.reservations == null && !state.reservationsLoading) loadReservations()
            LibraryTab.Credits -> {
                if (state.credits == null && !state.creditsLoading) loadCredits()
                if (state.creditSurplus == null && !state.creditSurplusLoading) loadCreditSurplus()
            }
            LibraryTab.Help -> if (state.help == null && !state.helpLoading) loadHelp()
            LibraryTab.Feedback -> if (state.ownFeedback == null && !state.ownFeedbackLoading) loadOwnFeedback()
            else -> Unit
        }
    }

    /**
     * [raw] 是 WebView 探测脚本或 evaluateJavascript 交回的一层或多层 JSON 字符串；兼容
     * sessionStorage/localStorage 的 userInfo、独立 token 和已解包的 auth/userInfo 响应。
     * 只取门户本机会话并立即加密保存，不把 token 写入日志或 UI 状态。
     */
    fun acceptPortalSession(raw: String) {
        val captured = LibrarySessionCapture.parseProbe(raw)
        val session = captured.session
        if (session != null && session.isUsable) {
            val current = runCatching { store.load() }.getOrNull()
            if (current?.isUsable == true && current.token == session.token && _ui.value.sessionUsable) {
                _ui.update { it.copy(loginVisible = false) }
                return
            }
            if (acceptingToken == session.token) return
            acceptingToken = session.token
            syncWebViewCookiesIntoApi()
            viewModelScope.launch {
                val saved = runCatching { service.persistCapturedSession(session) }.getOrDefault(false)
                acceptingToken = null
                if (saved) finishPortalSessionUi()
                else _ui.update { it.copy(banner = "未能保存图书馆登录，请重试") }
            }
            return
        }
        if (captured.tokenOnly != null) {
            // A token without an account number is not yet a usable session: ask userInfo with
            // the portal-origin cookie that the WebView login has just established.
            syncWebViewCookiesIntoApi()
            capturePortalSessionFromCookies()
        }
    }

    /** Called by the WebView dialog on every page progress with only portal-origin cookies. */
    fun acceptPortalCookies(header: String?) {
        val trimmed = header?.trim().orEmpty()
        if (trimmed.isEmpty()) return
        val hash = trimmed.hashCode()
        if (lastImportedCookieHash != hash) {
            val imported = runCatching { LibraryPortalClient.importPortalCookieHeader(trimmed) }.getOrDefault(0)
            if (imported <= 0) return
            lastImportedCookieHash = hash
        }
        // Retry the cookie-only userInfo lookup until it yields a usable session (the callback
        // may set ic-cookie a moment after the first page event). In-flight guard prevents bursts.
        if (!_ui.value.sessionUsable) capturePortalSessionFromCookies()
    }

    private fun syncWebViewCookiesIntoApi() {
        val header = runCatching {
            android.webkit.CookieManager.getInstance().getCookie("http://58.154.100.28/")
        }.getOrNull()
        if (!header.isNullOrBlank()) {
            runCatching { LibraryPortalClient.importPortalCookieHeader(header) }
        }
    }

    private fun capturePortalSessionFromCookies() {
        if (captureInFlight || _ui.value.sessionUsable) return
        captureInFlight = true
        viewModelScope.launch {
            val session = runCatching { service.capturePortalSessionFromCookies() }.getOrNull()
            captureInFlight = false
            if (session != null) finishPortalSessionUi()
        }
    }

    private fun finishPortalSessionUi() {
        recovery.clearFailureLatch()
        autoLoginSuppressed = false
        refreshLocalSession()
        if (!_ui.value.sessionUsable) return
        _ui.update {
            it.copy(
                loginVisible = false,
                banner = "已连接图书馆门户，可读取实时余座",
                help = null, ownFeedback = null, contact = null, creditSurplus = null,
                reservations = null, reservationsTotal = null, reservationsMsg = "", reservationsActionMsg = "",
                credits = null, creditsTotal = null, creditsMsg = "", creditSurplusMsg = "",
                helpMsg = "", ownFeedbackMsg = "", contactMsg = "",
            )
        }
        // The dialog was opened over an already-visible tab: refresh that tab right away.
        refreshVisibleLiveData()
        reloadAfterLogin()
    }

    fun forgetLogin() {
        activeRun?.stop()
        activeRun = null
        val pending = remoteTicket ?: runCatching { remoteStore.load() }.getOrNull()
        val needsCancel = pending != null && _ui.value.remoteJob?.state?.terminal != true
        if (needsCancel && pending != null) {
            if (_ui.value.remoteBusy) return
            _ui.update { it.copy(remoteBusy = true, remoteMsg = "正在先取消服务器上的托管任务，再清除本机登录…") }
            viewModelScope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { remoteClient.cancel(pending) } }
                val job = result.getOrNull()
                if (job != null) {
                    if (job.state.terminal) {
                        runCatching { remoteStore.clear() }
                        remoteTicket = null
                        clearLocalLogin("已取消托管任务，并清除本机保存的图书馆登录")
                    } else {
                        _ui.update { it.copy(remoteBusy = false, remoteJob = job, remoteMsg = "托管任务尚未确认取消，已保留本机登录；请稍后重试。") }
                    }
                } else {
                    val error = result.exceptionOrNull()
                    if (error is RemoteSeatException && error.error == "not_found") {
                        runCatching { remoteStore.clear() }
                        remoteTicket = null
                        clearLocalLogin("托管服务已无此任务；已清除本机保存的图书馆登录")
                    } else {
                        _ui.update { it.copy(remoteBusy = false, remoteMsg = "无法确认取消托管任务，已保留本机登录；确认取消或任务结束后再退出。") }
                    }
                }
            }
            return
        }
        if (pending != null && _ui.value.remoteJob?.state?.terminal == true) {
            runCatching { remoteStore.clear() }
            remoteTicket = null
        } else if (pending == null) {
            runCatching { remoteStore.clear() }
            remoteTicket = null
        }
        clearLocalLogin("已清除本机保存的图书馆登录")
    }

    private fun clearLocalLogin(message: String) {
        runCatching { store.clear() }
        runCatching { LibraryPortalClient.clearPortalCookies() }
        autoLoginSuppressed = true
        pendingAfterLogin.clear()
        acceptingToken = null
        lastImportedCookieHash = null
        _ui.update {
            it.copy(
                savedSession = false, sessionUsable = false, sessionExpired = false, sessionAccNo = null,
                sessionConnecting = false,
                displayName = "", areaId = null, areaName = "", boardSeats = emptyList(),
                seatBackground = null, seatBackgroundLoading = false, seatBackgroundAreaId = null,
                seatBackgroundMsg = "",
                selectedSeats = emptyList(), areaMsg = "", reservations = null,
                reservationsTotal = null, reservationsMsg = "", reservationsActionMsg = "",
                credits = null, creditsTotal = null, creditsMsg = "",
                help = null, helpMsg = "", ownFeedback = null, ownFeedbackMsg = "",
                contact = null, contactMsg = "", creditSurplus = null, creditSurplusMsg = "",
                renewalRecord = null, renewalQuote = null, renewalMsg = "",
                run = null, runVisible = false, runFailure = null,
                remoteDialogVisible = false, remoteBusy = false, remoteMsg = "",
                remoteJob = null, remoteHasTicket = remoteTicket != null, remoteConsent = false,
                remoteReloginConsent = false,
                banner = message,
            )
        }
    }

    fun selectTab(tab: LibraryTab) {
        _ui.update { it.copy(tab = tab, banner = "") }
        when (tab) {
            LibraryTab.Reservations -> loadReservations()
            LibraryTab.Credits -> {
                loadCredits()
                loadCreditSurplus()
            }
            LibraryTab.Help -> if (_ui.value.help == null) loadHelp()
            LibraryTab.Feedback -> loadOwnFeedback()
            LibraryTab.TimedSeat -> {
                // 进入定时抢座标签时：预选明天作为想约日期（若当前首选日期已过），并读取该日座位图供定时选座
                val now = LocalDateTime.now()
                val targetDate = when {
                    LocalDateTime.of(_ui.value.date, LocalTime.of(_ui.value.beginMinutes / 60, _ui.value.beginMinutes % 60)).isAfter(now) -> _ui.value.date
                    else -> LocalDate.now().plusDays(1)
                }
                if (_ui.value.timedBoardDate != targetDate) _ui.update { it.copy(timedBoardDate = targetDate) }
                if (_ui.value.areaId == null) {
                    val first = _ui.value.overview?.buildings?.firstOrNull { it.areas.isNotEmpty() }?.areas?.firstOrNull()
                    if (first != null) selectArea(first.id, first.name)
                } else loadArea()
            }
            else -> Unit
        }
    }

    fun selectDate(date: LocalDate) {
        _ui.update {
            it.copy(date = date, boardSeats = emptyList(),
                selectedSeats = emptyList(), areaMsg = "", slotReason = "")
        }
        if (_ui.value.areaId != null) loadArea()
    }

    /** Date pills offered by the selector: portal `canReserve` window once a board rule is known. */
    fun reservableDates(): List<LocalDate> {
        val today = LocalDate.now()
        val rule = _ui.value.boardRule
        val range = rule?.let { LibrarySeatRules.reservableDateRange(it, _ui.value.boardOpenTimes.isNotEmpty(), LocalDateTime.now()) }
        if (range != null) {
            val days = java.time.temporal.ChronoUnit.DAYS.between(range.first, range.second).coerceIn(0, 30)
            return (0L..days).map { range.first.plusDays(it) }
        }
        return (0L..6L).map { today.plusDays(it) }
    }

    fun selectArea(id: Long, name: String, forTimed: Boolean = false) {
        val changedArea = _ui.value.areaId != id
        val clearedTimed = changedArea && _ui.value.timedSelectedSeats.isNotEmpty()
        _ui.update {
            it.copy(areaId = id, areaName = name, boardSeats = emptyList(),
                seatBackground = null, seatBackgroundLoading = false, seatBackgroundAreaId = null,
                seatBackgroundMsg = "",
                selectedSeats = emptyList(),
                timedSelectedSeats = if (clearedTimed) emptyList() else it.timedSelectedSeats,
                banner = if (clearedTimed) "切换分区已重置定时候选（每次定时任务对应一个分区）" else it.banner,
                areaMsg = "")
        }
        if (forTimed || _ui.value.timedSeatVisible || _ui.value.tab == LibraryTab.TimedSeat) {
            loadAreaForDate(_ui.value.date)
        } else {
            loadArea()
        }
    }

    fun refreshArea() {
        val id = _ui.value.areaId
        if (id == null) {
            _ui.update { it.copy(areaMsg = "请先选择场馆区域") }
            return
        }
        recovery.clearFailureLatch()
        loadArea()
    }

    private fun loadArea() {
        if (_ui.value.areaLoading) return
        val areaId = _ui.value.areaId ?: return
        if (!_ui.value.sessionUsable) {
            // Selecting an area or tapping 刷新座位 is also a login entry: try the shared
            // credential first, and replay this exact board read once the session is installed.
            ensureUnifiedSession { loadArea() }
            if (!_ui.value.sessionConnecting && !autoRecovering) {
                _ui.update { it.copy(areaLoading = false, areaMsg = "登录图书馆门户后读取实时座位") }
            }
            return
        }
        _ui.update {
            it.copy(areaLoading = true, areaMsg = "正在读取实时座位…", selectedSeats = emptyList())
        }
        loadRuntimePolicy()
        // The artwork for this area is reusable; the seat board above is always live.
        val cachedArtwork = _ui.value
        if (cachedArtwork.seatBackground == null || cachedArtwork.seatBackgroundAreaId != areaId) {
            loadAreaArtwork(areaId)
        }
        val requestedDate = _ui.value.date
        viewModelScope.launch {
            try {
                val board = service.fetchArea(areaId, requestedDate)
                if (_ui.value.areaId != areaId || _ui.value.date != requestedDate) {
                    _ui.update { it.copy(areaLoading = false, areaMsg = "") }
                    return@launch
                }
                refreshLocalSession()
                val now = LocalDateTime.now()
                val rule = board.seats.firstOrNull { it.rule != null }?.rule
                val openTimes = board.seats.firstOrNull { it.openTimes.isNotEmpty() }?.openTimes.orEmpty()
                val openStart = board.seats.firstOrNull { !it.openStart.isNullOrBlank() }?.openStart
                val openEnd = board.seats.firstOrNull { !it.openEnd.isNullOrBlank() }?.openEnd
                val plan = LibrarySeatRules.slotPlan(
                    rule = rule,
                    openTimes = openTimes,
                    openStart = openStart,
                    openEnd = openEnd,
                    resvInfo = emptyList(),
                    date = _ui.value.date,
                    preferredBegin = _ui.value.beginMinutes.takeIf { it > 0 },
                    preferredEnd = _ui.value.endMinutes.takeIf { it > 0 },
                    now = now,
                )
                val b = plan.beginMinute ?: 0
                val e = plan.endMinute ?: 0
                val toned = toneBoard(board.seats, rule, _ui.value.date, b, e, now)
                _ui.update {
                    it.copy(boardSeats = toned, boardRule = rule, boardOpenTimes = openTimes,
                        boardOpenStart = openStart, boardOpenEnd = openEnd,
                        slotPlan = plan, slotReason = plan.reason.orEmpty(),
                        beginMinutes = b, endMinutes = e,
                        selectedSeats = it.selectedSeats.filter { s -> toned.firstOrNull { t -> t.id == s.id }?.candidateSelectable == true },
                        areaLoading = false,
                        areaMsg = if (board.seats.isEmpty()) "该区域没有返回座位数据" else "")
                }
            } catch (e: Exception) {
                refreshLocalSession()
                _ui.update { it.copy(areaLoading = false, areaMsg = failMessage(e)) }
            }
        }
    }

    private fun toneBoard(
        seats: List<LibrarySeat>,
        rule: SeatRule?,
        date: LocalDate,
        begin: Int,
        end: Int,
        now: LocalDateTime,
    ): List<LibrarySeat> {
        if (rule == null) return seats.map { it.copy(mapToneOverride = SeatMapTone.UNKNOWN) }
        return seats.map { seat ->
            val tone = seat.evaluatedTone(date, begin, end, now)
            seat.copy(
                mapToneOverride = tone,
                blockReasonOverride = LibrarySeatRules.selectionBlockReason(seat, tone, seat.rule ?: rule, date, begin, end, now),
            )
        }
    }

    private fun recomputeSlot(seats: List<LibrarySeat>, state: LibraryUiState, begin: Int, end: Int): Pair<SeatSlotPlan, List<LibrarySeat>> {
        val now = LocalDateTime.now()
        val plan = LibrarySeatRules.slotPlan(
            rule = state.boardRule,
            openTimes = state.boardOpenTimes,
            openStart = state.boardOpenStart,
            openEnd = state.boardOpenEnd,
            resvInfo = emptyList(),
            date = state.date,
            preferredBegin = begin,
            preferredEnd = end,
            now = now,
        )
        val b = plan.beginMinute ?: begin
        val e = plan.endMinute ?: end
        return plan to toneBoard(seats, state.boardRule, state.date, b, e, now)
    }

    private fun loadRuntimePolicy() {
        if (!_ui.value.sessionUsable) return
        viewModelScope.launch {
            runCatching { service.fetchRuntimePolicy() }.onSuccess { policy ->
                _ui.update { it.copy(policy = policy) }
            }
        }
    }

    /** Independent of seat-list success: a missing artwork never hides the real coordinates. */
    private fun loadAreaArtwork(areaId: Long) {
        _ui.update {
            it.copy(
                seatBackground = null, seatBackgroundLoading = true,
                seatBackgroundAreaId = areaId, seatBackgroundMsg = "",
            )
        }
        viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { service.fetchSeatBackground(areaId) }
                if (_ui.value.areaId != areaId) return@launch
                refreshLocalSession()
                if (bytes == null) {
                    _ui.update {
                        it.copy(seatBackgroundLoading = false, seatBackground = null, seatBackgroundMsg = "")
                    }
                    return@launch
                }
                val bitmap: ImageBitmap? = withContext(Dispatchers.Default) {
                    runCatching {
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                    }.getOrNull()
                }
                if (_ui.value.areaId != areaId) return@launch
                _ui.update {
                    it.copy(
                        seatBackground = bitmap, seatBackgroundLoading = false,
                        seatBackgroundMsg = if (bitmap == null) "平面图图片无法解码，已保留座位坐标列表" else "",
                    )
                }
            } catch (e: Exception) {
                if (_ui.value.areaId != areaId) return@launch
                refreshLocalSession()
                _ui.update {
                    it.copy(
                        seatBackgroundLoading = false, seatBackground = null,
                        seatBackgroundMsg = "平面底图暂未读到：${failMessage(e)}",
                    )
                }
            }
        }
    }

    fun toggleCandidate(seat: LibrarySeat) {
        if (!seat.candidateSelectable) {
            seat.blockReasonOverride?.takeIf(String::isNotBlank)?.let { reason ->
                _ui.update { it.copy(banner = reason) }
            }
            return
        }
        _ui.update { state ->
            val already = state.selectedSeats.any { it.id == seat.id }
            state.copy(
                selectedSeats = if (already) state.selectedSeats.filterNot { it.id == seat.id }
                else state.selectedSeats + seat,
                banner = "",
            )
        }
    }

    /** 定时抢座专用点选切换：不校验当前 candidateSelectable，只按 timedCandidateEligible 判定 */
    fun toggleTimedCandidate(seat: LibrarySeat) {
        if (!seat.timedCandidateEligible) {
            _ui.update { it.copy(banner = "该座位为「不开放 / 仅现场」，不能用于定时抢座") }
            return
        }
        _ui.update { state ->
            val already = state.timedSelectedSeats.any { it.id == seat.id }
            if (!already && state.timedSelectedSeats.size >= 12) {
                state.copy(banner = "定时任务单次最多 12 个候选座位（服务器上限），已选满；点已选座位可移除", remoteMsg = state.remoteMsg)
            } else {
                state.copy(
                    timedSelectedSeats = if (already) state.timedSelectedSeats.filterNot { it.id == seat.id }
                        else state.timedSelectedSeats + seat,
                    banner = "",
                    remoteConsent = false,
                )
            }
        }
    }

    fun removeTimedCandidate(seatId: Long) {
        _ui.update { it.copy(timedSelectedSeats = it.timedSelectedSeats.filterNot { s -> s.id == seatId }, remoteConsent = false) }
    }

    fun selectTimedDate(date: LocalDate) {
        _ui.update {
            it.copy(date = date, timedBoardDate = date, remoteConsent = false, remoteMsg = "")
        }
        if (_ui.value.areaId != null) {
            loadAreaForDate(date)
        } else {
            ensureTimedAreaLoaded()
        }
    }

    /** 定时页打开/场馆为空时确保场馆与定时座位图就绪（与现场选座图互不覆盖日期） */
    fun ensureTimedAreaLoaded() {
        val st = _ui.value
        if (st.areaId == null) {
            val firstArea = st.overview?.buildings?.firstOrNull { it.areas.isNotEmpty() }?.areas?.firstOrNull()
            if (firstArea != null) {
                selectArea(firstArea.id, firstArea.name, forTimed = true)
            } else {
                loadOverview()
            }
            return
        }
        if (st.boardSeats.isEmpty() && !st.areaLoading) loadAreaForDate(st.date)
    }

    private fun loadAreaForDate(date: LocalDate) {
        if (_ui.value.areaLoading) return
        val areaId = _ui.value.areaId ?: run { ensureTimedAreaLoaded(); return }
        if (!_ui.value.sessionUsable) {
            _ui.update { it.copy(areaLoading = false) }
            ensureUnifiedSession { loadAreaForDate(date) }
            return
        }
        _ui.update { it.copy(areaLoading = true, areaMsg = "") }
        viewModelScope.launch {
            try {
                val board = service.fetchArea(areaId, date)
                if (_ui.value.areaId != areaId || _ui.value.date != date) {
                    _ui.update { it.copy(areaLoading = false) }
                    return@launch
                }
                refreshLocalSession()
                val rule = board.seats.firstOrNull { it.rule != null }?.rule
                val openTimes = board.seats.firstOrNull { it.openTimes.isNotEmpty() }?.openTimes.orEmpty()
                val openStart = board.seats.firstOrNull { !it.openStart.isNullOrBlank() }?.openStart
                val openEnd = board.seats.firstOrNull { !it.openEnd.isNullOrBlank() }?.openEnd
                // 保留用户设定的首选起止时刻，只用开放时段兜底；绝不因当前规则把未来时段改坏
                val b = _ui.value.beginMinutes.coerceIn(0, 23 * 60 + 50)
                val e = _ui.value.endMinutes.let { end -> if (end in (b + 1)..1439) end else (b + 120).coerceAtMost(1439) }
                val plan = LibrarySeatRules.slotPlan(rule, openTimes, openStart, openEnd, emptyList(), date, b, e, LocalDateTime.now())
                // 定时图给「可预点」座位独立色调（不因今天还没到放号期而变灰禁点）
                val toned = board.seats.map { s ->
                    val t = if (s.timedCandidateEligible) SeatMapTone.OPEN_HINT else SeatMapTone.UNAVAILABLE
                    s.copy(mapToneOverride = t, blockReasonOverride = null)
                }
                _ui.update {
                    it.copy(boardSeats = toned, boardRule = rule, boardOpenTimes = openTimes,
                        boardOpenStart = openStart, boardOpenEnd = openEnd,
                        slotPlan = plan, slotReason = "",
                        date = date, timedBoardDate = date,
                        beginMinutes = b, endMinutes = e, areaLoading = false, areaMsg = "")
                }
            } catch (e: Exception) {
                _ui.update { it.copy(areaLoading = false, areaMsg = "座位图读取失败：${failMessage(e)}") }
            }
        }
    }

    fun clearSelectedSeats() = _ui.update { it.copy(selectedSeats = emptyList()) }

    /** 「帮我挑空座」一键替换候选列表（只接受当前 candidateSelectable 的座位，去重并保持推荐顺序） */
    fun setRecommendedSeats(picked: List<LibrarySeat>) {
        val valid = picked.filter { it.candidateSelectable }.distinctBy { it.id }
        _ui.update { it.copy(selectedSeats = valid, banner = "") }
    }
    fun setBeginMinutes(minutes: Int) {
        val state = _ui.value
        val target = minutes.coerceIn(0, 23 * 60)
        if (state.timedSeatVisible || state.tab == LibraryTab.TimedSeat) {
            val end = if (state.endMinutes in (target + 1)..1439) state.endMinutes else (target + 120).coerceAtMost(1439)
            _ui.update { it.copy(beginMinutes = target, endMinutes = end, remoteConsent = false) }
            return
        }
        val targetStart = if (state.slotPlan.startOptions.isNotEmpty()) {
            state.slotPlan.startOptions.minByOrNull { kotlin.math.abs(it - minutes) } ?: minutes
        } else minutes.coerceIn(0, 23 * 60)
        val (plan, seats) = recomputeSlot(state.boardSeats, state, targetStart, state.endMinutes)
        _ui.update {
            it.copy(beginMinutes = plan.beginMinute ?: targetStart, endMinutes = plan.endMinute ?: it.endMinutes,
                boardSeats = seats, slotPlan = plan, slotReason = plan.reason.orEmpty())
        }
    }

    fun setEndMinutes(minutes: Int) {
        val state = _ui.value
        val target = minutes.coerceIn(0, 1439)
        if (state.timedSeatVisible || state.tab == LibraryTab.TimedSeat) {
            if (target <= state.beginMinutes) {
                _ui.update { it.copy(remoteMsg = "预约结束时间必须晚于开始时间") }
                return
            }
            _ui.update { it.copy(endMinutes = target, remoteConsent = false, remoteMsg = "") }
            return
        }
        val targetEnd = if (state.slotPlan.endOptions.isNotEmpty()) {
            state.slotPlan.endOptions.minByOrNull { kotlin.math.abs(it - minutes) } ?: minutes
        } else minutes.coerceIn(1, 24 * 60)
        val (plan, seats) = recomputeSlot(state.boardSeats, state, state.beginMinutes, targetEnd)
        _ui.update {
            it.copy(beginMinutes = plan.beginMinute ?: it.beginMinutes, endMinutes = plan.endMinute ?: targetEnd,
                boardSeats = seats, slotPlan = plan, slotReason = plan.reason.orEmpty())
        }
    }
    fun openRemoteDialog() {
        openTimedSeat()
    }

    /** 打开独立「定时抢座」页；已有任务时顺手拉一次服务器真实回报。 */
    fun openTimedSeat() {
        val suggested = LocalDateTime.now().plusMinutes(3)
        val now = LocalDateTime.now()
        var needBoardReload = false
        _ui.update { state ->
            val keepPlan = state.remoteHasTicket && !state.remoteEditingPlan
            // 未来时段保持用户已选时间；只有时段起点已过时才顺延到明天同档位（绝不加出 >1440 的跨日非法分钟）
            val curBegin = state.beginMinutes.coerceIn(0, 23 * 60)
            val curEnd = state.endMinutes.let { e -> if (e in (curBegin + 1)..1439) e else (curBegin + 120).coerceAtMost(1439) }
            val slotExpired = !keepPlan && LocalDateTime.of(state.date, LocalTime.of(curBegin / 60, curBegin % 60)) <= now
            val targetDate = if (slotExpired) LocalDate.now().plusDays(1) else state.date
            val targetBegin = curBegin.coerceAtMost(22 * 60 + 30)
            val targetEnd = if (curEnd <= targetBegin) (targetBegin + 120).coerceAtMost(1439) else curEnd
            val validRun = runCatching {
                LocalDateTime.of(state.remoteRunDate, LocalTime.of(state.remoteRunMinutes / 60, state.remoteRunMinutes % 60))
            }.getOrNull()?.isAfter(now.plusMinutes(1)) == true
            if (state.areaId != null && (state.date != targetDate || state.boardSeats.isEmpty())) needBoardReload = true
            state.copy(
                timedSeatVisible = true,
                remoteEditingPlan = if (keepPlan) state.remoteEditingPlan else false,
                remoteDialogVisible = false,
                date = targetDate,
                timedBoardDate = targetDate,
                beginMinutes = targetBegin,
                endMinutes = targetEnd,
                // 从现场带入候选：只在定时候选为空而现场有候选时复制一次
                timedSelectedSeats = state.timedSelectedSeats.ifEmpty {
                    if (keepPlan) emptyList() else state.selectedSeats
                },
                remoteRunDate = if (keepPlan || validRun) state.remoteRunDate else suggested.toLocalDate(),
                remoteRunMinutes = if (keepPlan || validRun) state.remoteRunMinutes else suggested.hour * 60 + suggested.minute,
                remoteConsent = false,
                remoteReloginConsent = false,
                remoteMsg = if (keepPlan) state.remoteMsg else "",
            )
        }
        ensureTimedAreaLoaded()
        if (needBoardReload) loadAreaForDate(_ui.value.date)
        if (_ui.value.remoteHasTicket) refreshRemoteJob()
    }

    fun closeTimedSeat() {
        _ui.update { it.copy(timedSeatVisible = false, remoteDialogVisible = false, remoteEditingPlan = false) }
    }

    /** 终态或取消后点「重新设置」：回到设置表单，再点「开始定时抢座」建新任务。 */
    fun resetTimedSeatForNewPlan() {
        val suggested = LocalDateTime.now().plusMinutes(3)
        _ui.update {
            it.copy(
                remoteEditingPlan = true,
                remoteJob = null,
                remoteConsent = false,
                remoteReloginConsent = false,
                remoteMsg = if (it.remoteHasTicket) "旧任务已结束；本机任务凭据会在建立新任务时替换。" else "",
                remoteRunDate = suggested.toLocalDate(),
                remoteRunMinutes = suggested.hour * 60 + suggested.minute,
            )
        }
    }

    /** 打开「原理与知情同意」底部浮层：同意之后才真正创建任务。 */
    fun openRemoteConsentSheet() {
        recovery.clearFailureLatch()
        if (!_ui.value.sessionUsable) {
            ensureUnifiedSession { openRemoteConsentSheet() }
            if (!_ui.value.sessionUsable && !_ui.value.sessionConnecting) {
                _ui.update { it.copy(loginVisible = true, remoteMsg = "请先用统一身份凭据自动登录图书馆门户") }
            }
            return
        }
        _ui.update {
            val now = LocalDateTime.now().plusMinutes(2)
            val proposed = runCatching { LocalDateTime.of(it.remoteRunDate, LocalTime.of(it.remoteRunMinutes / 60, it.remoteRunMinutes % 60)) }.getOrNull()
            val adjust = proposed == null || !proposed.isAfter(LocalDateTime.now().plusMinutes(1))
            it.copy(
                remoteDialogVisible = true,
                remoteRunDate = if (adjust) now.toLocalDate() else it.remoteRunDate,
                remoteRunMinutes = if (adjust) now.hour * 60 + now.minute else it.remoteRunMinutes,
                remoteConsent = false,
                remoteReloginConsent = false,
                remoteMsg = "",
            )
        }
    }

    fun dismissRemoteDialog() {
        if (!_ui.value.remoteBusy) _ui.update {
            it.copy(remoteDialogVisible = false, remoteConsent = false, remoteReloginConsent = false)
        }
    }

    fun remoteTicketDate(): LocalDate? = remoteTicket?.let { runCatching { java.time.Instant.ofEpochMilli(it.runAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }.getOrNull() }

    fun remoteTicketLabel(): String? = remoteTicket?.let { ticket ->
        val z = runCatching { java.time.Instant.ofEpochMilli(ticket.runAt).atZone(java.time.ZoneId.systemDefault()) }.getOrNull()
        val at = z?.format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm")) ?: "—"
        val df = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")
        "$at 执行 · 预约 ${runCatching { LocalDate.parse(ticket.date, java.time.format.DateTimeFormatter.BASIC_ISO_DATE).format(df) }.getOrElse { ticket.date }} ${runCatching { LocalTime.parse(ticket.beginTime.takeLast(8)) }.map { "%02d:%02d".format(it.hour, it.minute) }.getOrElse { "" }}–${runCatching { LocalTime.parse(ticket.endTime.takeLast(8)) }.map { "%02d:%02d".format(it.hour, it.minute) }.getOrElse { "" }}"
    }

    fun setRemoteRunDate(date: LocalDate) {
        if (!_ui.value.remoteBusy) _ui.update {
            it.copy(remoteRunDate = date, remoteConsent = false, remoteReloginConsent = false)
        }
    }

    fun setRemoteRunMinutes(minutes: Int) {
        if (!_ui.value.remoteBusy) _ui.update {
            it.copy(
                remoteRunMinutes = minutes.coerceIn(0, 23 * 60 + 59),
                remoteConsent = false,
                remoteReloginConsent = false,
            )
        }
    }

    fun setSeatDockExpanded(expanded: Boolean) {
        _ui.update { it.copy(seatDockExpanded = expanded) }
    }

    fun addBackupSlot() {
        val cur = _ui.value
        if (cur.backupSlots.size >= 3) return
        val last = cur.backupSlots.lastOrNull()
        val baseDate = last?.first ?: cur.date
        val lastEnd = last?.third ?: cur.endMinutes
        val fitsToday = lastEnd + 120 <= 22 * 60
        val nb: Int = if (fitsToday) lastEnd else 13 * 60
        val ne: Int = if (fitsToday) lastEnd + 120 else 15 * 60
        val nextDate: LocalDate = if (fitsToday) baseDate else baseDate.plusDays(1)
        val nextSlot: Triple<LocalDate, Int, Int> = Triple(nextDate, nb.coerceAtMost(21 * 60), maxOf(ne, nb + 60).coerceAtMost(23 * 60))
        _ui.update { it.copy(backupSlots = it.backupSlots + nextSlot, remoteConsent = false) }
    }

    fun removeBackupSlot(index: Int) {
        _ui.update { it.copy(backupSlots = it.backupSlots.filterIndexed { i, _ -> i != index }, remoteConsent = false) }
    }

    fun setBackupSlotDate(index: Int, date: LocalDate) {
        _ui.update { st ->
            if (index !in st.backupSlots.indices) st
            else st.copy(backupSlots = st.backupSlots.mapIndexed { i, v -> if (i == index) Triple(date, v.second, v.third) else v }, remoteConsent = false)
        }
    }

    fun setBackupSlotMinutes(index: Int, begin: Int, end: Int) {
        _ui.update { st ->
            if (index !in st.backupSlots.indices || end <= begin) st
            else st.copy(backupSlots = st.backupSlots.mapIndexed { i, v -> if (i == index) Triple(v.first, begin.coerceIn(0, 1430), end.coerceIn(60, 1439)) else v }, remoteConsent = false)
        }
    }

    fun setRemoteConsent(on: Boolean) {
        if (!_ui.value.remoteBusy) _ui.update {
            if (on) it.copy(remoteConsent = true)
            else it.copy(remoteConsent = false, remoteReloginConsent = false)
        }
    }

    /** Separate, per-task authorization for sending the locally saved unified credentials. */
    fun setRemoteReloginConsent(on: Boolean) {
        if (!_ui.value.remoteBusy) _ui.update {
            if (on && it.remoteConsent) it.copy(remoteReloginConsent = true)
            else if (!on) it.copy(remoteReloginConsent = false)
            else it
        }
    }

    /** 在同意浮层里给用户一个明确原因（不关闭浮层、不要求重进）。 */
    fun openRemoteConsentRefuse(message: String) {
        _ui.update { it.copy(remoteMsg = message) }
    }

    /**
     * Saves the client-owned ticket locally before sending. A lost response therefore still leaves
     * a recoverable handle for status/cancel instead of blindly creating a second booking job.
     */
    fun createRemoteJob() {
        val current = _ui.value
        if (current.remoteBusy) return
        fun refuse(message: String) = _ui.update {
            it.copy(remoteMsg = message, remoteConsent = false, remoteReloginConsent = false)
        }
        if (!current.remoteConsent) return refuse("请先在原理说明弹层中勾选知情同意")
        val session = runCatching { store.load() }.getOrNull()?.takeIf { it.isUsable }
            ?: return refuse("请先登录图书馆门户，再创建任务")
        val relogin = if (current.remoteReloginConsent) {
            runCatching { unifiedCredentials.read() }.getOrNull()
                ?: return refuse("本机没有可用的统一身份凭据，未向服务器发送密码。请先在本机登录并保存凭据，或不授权自动续登直接创建任务")
        } else null
        val existing = remoteTicket ?: runCatching { remoteStore.load() }.getOrNull()
        val plan = when (val checked = cn.dkarbon.enroute.library.RemoteSeatPlanning.validate(
            areaId = current.areaId,
            candidateSeatIds = current.timedSelectedSeats.map { it.id },
            date = current.date,
            beginMinutes = current.beginMinutes,
            endMinutes = current.endMinutes,
            runDate = current.remoteRunDate,
            runMinutes = current.remoteRunMinutes,
            backupSlots = current.backupSlots,
        )) {
            is cn.dkarbon.enroute.library.RemotePlanCheck.Invalid -> return refuse(checked.message)
            is cn.dkarbon.enroute.library.RemotePlanCheck.Ready -> checked.plan
        }
        val ticket = RemoteSeatClient.newTicket(plan)
        if (!remoteStore.save(ticket)) return refuse("本机未能安全保存任务凭据，未向服务器发送请求")
        remoteTicket = ticket
        _ui.update {
            it.copy(
                remoteHasTicket = true,
                remoteBusy = true,
                remoteEditingPlan = false,
                remoteJob = null,
                remoteLastCheckedAt = null,
                remoteMsg = "任务凭据已加密留在本机，正在发送双层加密的托管计划…",
            )
        }
        viewModelScope.launch {
            if (existing != null) {
                // Ensure no previous job is still active on the server before replacing the ticket.
                val st = withContext(Dispatchers.IO) { runCatching { remoteClient.status(existing) }.getOrNull() }
                if (st != null && !st.state.terminal) {
                    withContext(Dispatchers.IO) { runCatching { remoteClient.cancel(existing) } }
                }
            }
            val portalCookies = runCatching { cn.dkarbon.enroute.library.LibraryPortalClient.portalCookieHeader() }.getOrDefault("")
            val result = withContext(Dispatchers.IO) { runCatching { remoteClient.create(session, plan, ticket, relogin, portalCookies) } }
            val error = result.exceptionOrNull()
            if (error == null) {
                // create 返回后立刻拉一次 status，拿服务器真实落盘的 steps（不再用本地伪造的 Scheduled 代替）
                val fresh = withContext(Dispatchers.IO) { runCatching { remoteClient.status(ticket) }.getOrNull() }
                _ui.update {
                    it.copy(
                        remoteBusy = false,
                        remoteDialogVisible = false,
                        remoteJob = fresh ?: RemoteSeatJob(ticket.jobId, RemoteSeatState.Scheduled, ticket.runAt, System.currentTimeMillis()),
                        remoteLastCheckedAt = System.currentTimeMillis(),
                        remoteConsent = false,
                        remoteReloginConsent = false,
                        remoteMsg = fresh?.let { f -> remoteStateMessage(f) } ?: "任务已发送，尚未读到服务器状态；请刷新状态核对，不要重复创建。",
                    )
                }
            } else {
                val message = if (error is RemoteSeatException) error.message.orEmpty() else "托管请求失败"
                val definitivelyRejected = error is RemoteSeatException && error.error in setOf(
                    "session_required", "invalid_request", "invalid_plan", "invalid_session", "invalid_nonce", "relogin_invalid",
                )
                if (definitivelyRejected) {
                    runCatching { remoteStore.clear() }
                    remoteTicket = null
                    _ui.update { it.copy(remoteHasTicket = false) }
                }
                _ui.update {
                    it.copy(
                        remoteBusy = false,
                        remoteConsent = false,
                        remoteReloginConsent = false,
                        remoteMsg = if (error is RemoteSeatException && error.error == "network") {
                            "发送结果未知，但任务凭据已加密保存在本机。请先刷新状态确认是否建立，不要立即重复创建。"
                        } else message.ifBlank { "托管请求失败，请稍后刷新状态核对" },
                    )
                }
            }
        }
    }

    fun refreshRemoteJob() {
        if (_ui.value.remoteBusy) return
        val ticket = remoteTicket ?: runCatching { remoteStore.load() }.getOrNull()
        if (ticket == null) {
            _ui.update { it.copy(banner = "本机没有托管任务凭据") }
            return
        }
        remoteTicket = ticket
        _ui.update { it.copy(remoteBusy = true, remoteHasTicket = true, remoteMsg = "正在读取托管状态…") }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { remoteClient.status(ticket) } }
            val job = result.getOrNull()
            val error = result.exceptionOrNull()
            if (job != null) {
                _ui.update {
                    it.copy(
                        remoteBusy = false,
                        remoteJob = job,
                        remoteLastCheckedAt = System.currentTimeMillis(),
                        remoteMsg = remoteStateMessage(job),
                    )
                }
            } else if (error is RemoteSeatException && error.error == "not_found") {
                runCatching { remoteStore.clear() }
                remoteTicket = null
                _ui.update {
                    it.copy(
                        remoteBusy = false, remoteJob = null, remoteHasTicket = false, remoteLastCheckedAt = System.currentTimeMillis(),
                        remoteMsg = "托管服务没有这个任务，可能尚未建立、已取消或已清理；请查看门户预约记录后再决定是否重新创建。",
                    )
                }
            } else {
                _ui.update {
                    it.copy(
                        remoteBusy = false,
                        remoteMsg = if (error is RemoteSeatException) error.message.orEmpty().ifBlank { "状态读取失败" } else "状态读取失败，请稍后重试",
                    )
                }
            }
        }
    }

    fun cancelRemoteJob() {
        if (_ui.value.remoteBusy) return
        val ticket = remoteTicket ?: runCatching { remoteStore.load() }.getOrNull()
        if (ticket == null) {
            _ui.update { it.copy(banner = "本机没有可取消的托管任务凭据") }
            return
        }
        remoteTicket = ticket
        _ui.update { it.copy(remoteBusy = true, remoteMsg = "正在请求取消托管任务…") }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { remoteClient.cancel(ticket) } }
            val job = result.getOrNull()
            val error = result.exceptionOrNull()
            when {
                job != null -> _ui.update {
                    it.copy(
                        remoteBusy = false, remoteJob = job, remoteHasTicket = true,
                        remoteLastCheckedAt = System.currentTimeMillis(),
                        remoteMsg = if (job.state == RemoteSeatState.Canceled) "托管任务已取消；已发出的门户请求不能撤回，请以预约记录为准。"
                        else remoteStateMessage(job),
                    )
                }
                error is RemoteSeatException && error.error == "not_found" -> {
                    runCatching { remoteStore.clear() }
                    remoteTicket = null
                    _ui.update { it.copy(remoteBusy = false, remoteJob = null, remoteHasTicket = false, remoteMsg = "托管服务已无此任务，本机凭据已清除") }
                }
                else -> _ui.update {
                    it.copy(
                        remoteBusy = false,
                        remoteMsg = if (error is RemoteSeatException && error.error == "network") {
                            "取消请求结果未知，本机仍保留可核对的任务凭据；请刷新状态确认，不要直接假定已取消。"
                        } else if (error is RemoteSeatException) error.message.orEmpty().ifBlank { "取消未能确认" } else "取消未能确认",
                    )
                }
            }
        }
    }

    private fun remoteStateMessage(job: RemoteSeatJob): String = when (job.state) {
        RemoteSeatState.Scheduled -> "服务器已登记计划（逐步回报 plan=ok），到点才开始预约；当前尚未向门户提交。"
        RemoteSeatState.Running -> "服务器正在按候选顺序执行，下方展示服务器实时回报。"
        RemoteSeatState.Retrying -> "验证码未通过，服务器正在按上限换图重试同一座位。"
        RemoteSeatState.Success -> "服务器报告门户已接受预约（code=0）；请以「我的预约」最终记录为准。"
        RemoteSeatState.Exhausted -> "候选座位已逐个尝试，服务器未确认成功；可查看逐座记录与「我的预约」。"
        RemoteSeatState.SessionExpired -> "图书馆会话已过期，服务器已停止；请重新登录后另建任务。"
        RemoteSeatState.Canceled -> "任务已取消；取消前已发出的门户请求不能撤回。"
        RemoteSeatState.Error -> "服务器报告执行中断；请查看下方回报详情与门户记录。"
        RemoteSeatState.Uncertain -> "门户提交结果不明确，服务器已停止且不会重试。请立即在「我的预约」核对，勿盲目重约。"
        RemoteSeatState.Unknown -> "服务器返回了尚未识别的状态，请稍后刷新并核对门户记录。"
    }

    fun startQueue() {
        val state = _ui.value
        if (!state.sessionUsable) {
            recovery.clearFailureLatch()
            ensureUnifiedSession(onReady = { startQueue() })
            if (!autoRecovering && !_ui.value.sessionConnecting) {
                _ui.update { it.copy(banner = "请先使用统一身份自动登录，或手动登录图书馆门户") }
            }
            return
        }
        val seats = state.selectedSeats.distinctBy { it.id }
        if (seats.isEmpty()) {
            _ui.update { it.copy(banner = "先从座位表中选出候选座位") }
            return
        }
        if (state.slotPlan.startOptions.isEmpty() || state.beginMinutes !in state.slotPlan.startOptions ||
            state.endMinutes !in state.slotPlan.endOptions
        ) {
            _ui.update { it.copy(banner = state.slotReason.ifBlank { "所选时段不符合门户预约规则，请调整起止时间" }) }
            return
        }
        val begin = LocalDateTime.of(state.date, LocalTime.of(state.beginMinutes / 60, state.beginMinutes % 60))
        val end = LocalDateTime.of(state.date, LocalTime.of(state.endMinutes / 60, state.endMinutes % 60))
        if (!end.isAfter(begin)) {
            _ui.update { it.copy(banner = "预约结束时间必须晚于开始时间") }
            return
        }
        if (!begin.isAfter(LocalDateTime.now())) {
            _ui.update { it.copy(banner = "预约开始时间需晚于当前时间；请修改日期或时段") }
            return
        }
        val accNo = runCatching { service.currentSession()?.takeIf { it.isUsable }?.accNo }.getOrNull()
        if (accNo == null) {
            refreshLocalSession()
            _ui.update { it.copy(banner = "登录信息不完整，请重新登录门户") }
            return
        }
        val run = SeatBookingRun(seats, begin, end, accNo)
        activeRun = run
        val first = run.start()
        _ui.update { it.copy(run = first, runVisible = true, runFailure = null, banner = "") }
        if (first is RunState.Preparing) {
            viewModelScope.launch { drive(run) }
        }
    }

    private fun publish(run: SeatBookingRun, state: RunState) {
        if (activeRun !== run) return
        if (state is RunState.SessionExpired) refreshLocalSession()
        _ui.update { it.copy(run = state, runVisible = true, runFailure = run.lastFailure) }
    }

    /**
     * 只在 Preparing 状态继续当前候选；业务拒绝由控制器移到下一个座位，重新走 tips 并取新图。
     * Unknown / Uncertain 是终态，不换座也不重试，避免“已经预约成功但客户端超时”时重复下单。
     */
    private suspend fun drive(run: SeatBookingRun) {
        while (activeRun === run) {
            val state = run.state as? RunState.Preparing ?: return
            when (state.stage) {
                PrepareStage.CHECK_TIPS -> {
                    val ticket = try {
                        service.prepareAttempt(state.seat, run.begin, run.end)
                    } catch (e: Exception) {
                        AttemptTicket.Uncertain(failMessage(e))
                    }
                    val next = when (ticket) {
                        is AttemptTicket.Ready -> run.onTipsAccepted(ticket.tipsDataJson)
                        is AttemptTicket.Refused -> if (ticket.sessionExpired) run.onSessionExpired()
                        else run.onPreparationRejected(ticket.message, ticket.code)
                        is AttemptTicket.Uncertain -> run.onPreparationUncertain(ticket.message)
                    }
                    publish(run, next)
                }
                PrepareStage.LOAD_CAPTCHA -> {
                    val next = try {
                        val captcha = service.fetchCaptcha()
                        run.onCaptchaLoaded(captcha)
                    } catch (e: LibrarySessionExpiredException) {
                        run.onSessionExpired()
                    } catch (e: LibraryApiException) {
                        run.onPreparationRejected(e.message, e.code)
                    } catch (e: Exception) {
                        run.onPreparationUncertain(failMessage(e))
                    }
                    publish(run, next)
                }
            }
        }
    }

    fun submitCaptcha(raw: String) {
        val run = activeRun ?: return
        if (run.state !is RunState.AwaitingCaptcha) return
        val submitting = try {
            run.onCaptchaInput(raw)
        } catch (e: IllegalArgumentException) {
            _ui.update { it.copy(banner = e.message ?: "请输入四位字母或数字验证码") }
            return
        }
        publish(run, submitting)
        if (submitting !is RunState.Submitting) return
        viewModelScope.launch {
            val outcome = try {
                service.submitForCurrentSession(submitting.seat, run.begin, run.end, submitting.captcha)
            } catch (e: Exception) {
                BookingOutcome.Unknown("提交结果未得到确认，请先刷新“我的预约”核对，勿直接重试", e.message)
            }
            // Mobile is manual-only: one user-entered code for this image, no offline OCR
            // and no automatic captcha retry. Business refusals follow the existing seat flow.
            val next = run.onSubmissionResult(outcome)
            publish(run, next)
            if (activeRun === run && next is RunState.Preparing) drive(run)
        }
    }

    fun stopQueue() {
        val run = activeRun ?: return
        val next = run.stop()
        publish(run, next)
    }

    fun dismissRunResult() {
        val run = activeRun ?: return
        if (!run.isTerminal) run.stop()
        activeRun = null
        _ui.update { it.copy(run = null, runVisible = false, runFailure = null) }
        if (run.state is RunState.Success) {
            _ui.update { it.copy(selectedSeats = emptyList()) }
            _ui.update { it.copy(reservations = null) }
            if (_ui.value.tab == LibraryTab.Reservations) loadReservations()
        }
    }

    fun loadReservations() {
        if (_ui.value.reservationsLoading) return
        if (!_ui.value.sessionUsable) {
            ensureUnifiedSession { loadReservations() }
            if (!_ui.value.sessionConnecting && !autoRecovering) _ui.update { it.copy(reservationsLoading = false) }
            return
        }
        _ui.update { it.copy(reservationsLoading = true, reservationsMsg = "") }
        viewModelScope.launch {
            try {
                val snapshot = _ui.value
                val items: List<LibraryReservation>
                val total: Int?
                if (snapshot.signOffOnly) {
                    items = service.fetchPendingSignOff()
                    total = items.size
                } else {
                    val page = service.fetchReservations(
                        beginDate = LocalDate.now().minusDays(1),
                        endDate = LocalDate.now().plusDays(7),
                        needStatus = snapshot.reservationsNeedStatus,
                    )
                    items = page.items
                    total = page.total
                }
                refreshLocalSession()
                _ui.update { it.copy(reservations = items, reservationsTotal = total,
                    reservationsLoading = false, reservationsMsg = "") }
            } catch (e: Exception) {
                refreshLocalSession()
                _ui.update { it.copy(reservationsLoading = false, reservationsMsg = failMessage(e)) }
            }
        }
    }

    fun setReservationScope(signOffOnly: Boolean, needStatus: Int = _ui.value.reservationsNeedStatus) {
        _ui.update {
            if (it.signOffOnly == signOffOnly && it.reservationsNeedStatus == needStatus) it
            else it.copy(signOffOnly = signOffOnly, reservationsNeedStatus = needStatus, reservations = null, reservationsTotal = null)
        }
        loadReservations()
    }

    fun loadCredits() {
        if (_ui.value.creditsLoading) return
        if (!_ui.value.sessionUsable) {
            ensureUnifiedSession { loadCredits() }
            if (!_ui.value.sessionConnecting && !autoRecovering) _ui.update { it.copy(creditsLoading = false) }
            return
        }
        _ui.update { it.copy(creditsLoading = true, creditsMsg = "") }
        viewModelScope.launch {
            try {
                val page = service.fetchCredits()
                refreshLocalSession()
                _ui.update { it.copy(credits = page.items, creditsTotal = page.total,
                    creditsLoading = false, creditsMsg = "") }
            } catch (e: Exception) {
                refreshLocalSession()
                _ui.update { it.copy(creditsLoading = false, creditsMsg = failMessage(e)) }
            }
        }
    }

    fun cancelReservation(record: LibraryReservation) {
        if (_ui.value.actionBusy) return
        if (!_ui.value.sessionUsable) {
            _ui.update { it.copy(reservationsActionMsg = "请先重新登录门户") }
            return
        }
        if (record.uuid.isBlank()) {
            _ui.update { it.copy(reservationsActionMsg = "这条记录缺少预约标识，暂不能取消") }
            return
        }
        if (!canCancel(record)) {
            _ui.update { it.copy(reservationsActionMsg = "当前记录不满足门户显示的取消条件") }
            return
        }
        _ui.update { it.copy(actionBusy = true, reservationsActionMsg = "正在提交取消请求…") }
        viewModelScope.launch {
            val outcome = runCatching { service.cancelReservation(record.uuid) }.getOrElse {
                LibraryActionResult.Uncertain(failMessage(it))
            }
            finishAction(outcome)
        }
    }

    fun tempLeave(record: LibraryReservation) {
        if (_ui.value.actionBusy) return
        if (!_ui.value.sessionUsable) {
            _ui.update { it.copy(reservationsActionMsg = "请先重新登录门户") }
            return
        }
        val id = record.resvId
        if (id == null || id <= 0L) {
            _ui.update { it.copy(reservationsActionMsg = "这条记录缺少预约编号，暂不能暂离") }
            return
        }
        if (!canTempLeave(record)) {
            _ui.update { it.copy(reservationsActionMsg = "当前记录不满足门户显示的暂离条件") }
            return
        }
        _ui.update { it.copy(actionBusy = true, reservationsActionMsg = "正在提交暂离请求…") }
        viewModelScope.launch {
            val outcome = runCatching { service.tempLeave(id) }.getOrElse {
                LibraryActionResult.Uncertain(failMessage(it))
            }
            finishAction(outcome)
        }
    }

    /** Same gating as the portal's `我的预约` operation column (`isShowCancel` / `showStatus` / `showDelResv` / `showNextSeat` / `endList`). */
    fun reservationCapabilities(record: LibraryReservation): ReservationCapabilities {
        val state = _ui.value
        val caps = LibrarySeatRules.reservationCapabilities(
            row = record,
            accountAccNo = state.sessionAccNo,
            accountLogonName = state.sessionLogonName,
            policy = state.policy,
            inSignOffList = state.signOffOnly,
        )
        return if (state.sessionUsable) caps else ReservationCapabilities()
    }

    fun canCancel(record: LibraryReservation): Boolean = reservationCapabilities(record).canCancel
    fun canTempLeave(record: LibraryReservation): Boolean = reservationCapabilities(record).canTempLeave
    fun canSignOff(record: LibraryReservation): Boolean = reservationCapabilities(record).canSignOff
    fun canEarlyEnd(record: LibraryReservation): Boolean = reservationCapabilities(record).canEarlyEnd
    fun canTempLeaveOrSignOff(record: LibraryReservation): Boolean = canTempLeave(record)
    fun canRenew(record: LibraryReservation): Boolean = reservationCapabilities(record).canRenew

    fun earlyEnd(record: LibraryReservation) {
        if (_ui.value.actionBusy) return
        if (!canEarlyEnd(record)) {
            _ui.update { it.copy(reservationsActionMsg = "当前记录不满足门户显示的提前结束条件") }
            return
        }
        _ui.update { it.copy(actionBusy = true, reservationsActionMsg = "正在提交提前结束请求…") }
        viewModelScope.launch {
            val outcome = runCatching { service.earlyEnd(record.uuid) }.getOrElse {
                LibraryActionResult.Uncertain(failMessage(it))
            }
            finishAction(outcome)
        }
    }

    fun endReserve(record: LibraryReservation) {
        if (_ui.value.actionBusy) return
        if (!canSignOff(record)) {
            _ui.update { it.copy(reservationsActionMsg = "当前记录不满足门户显示的签离条件") }
            return
        }
        val id = record.resvId ?: return
        _ui.update { it.copy(actionBusy = true, reservationsActionMsg = "正在提交签离请求…") }
        viewModelScope.launch {
            val outcome = runCatching { service.endReserve(id) }.getOrElse {
                LibraryActionResult.Uncertain(failMessage(it))
            }
            finishAction(outcome)
        }
    }

    fun openRenewal(record: LibraryReservation) {
        if (_ui.value.renewalLoading || _ui.value.actionBusy) return
        if (!canRenew(record)) {
            _ui.update { it.copy(reservationsActionMsg = "当前记录不满足门户显示的续时条件") }
            return
        }
        val id = record.resvId ?: return
        _ui.update { it.copy(renewalRecord = record, renewalQuote = null, renewalLoading = true,
            renewalMsg = "正在读取可选时长…") }
        viewModelScope.launch {
            try {
                val quote = service.renewalQuote(id)
                if (_ui.value.renewalRecord?.resvId == id) {
                    _ui.update { it.copy(renewalQuote = quote, renewalLoading = false, renewalMsg = "") }
                }
            } catch (e: Exception) {
                if (e is LibrarySessionExpiredException) refreshLocalSession()
                if (_ui.value.renewalRecord?.resvId == id) {
                    _ui.update { it.copy(renewalLoading = false, renewalMsg = failMessage(e)) }
                }
            }
        }
    }

    fun dismissRenewal() {
        if (_ui.value.renewalLoading) return
        _ui.update { it.copy(renewalRecord = null, renewalQuote = null, renewalMsg = "") }
    }

    fun confirmRenewal(duration: Int) {
        val record = _ui.value.renewalRecord ?: return
        val quote = _ui.value.renewalQuote ?: return
        val id = record.resvId ?: return
        if (_ui.value.renewalLoading || duration !in quote.options) return
        _ui.update { it.copy(renewalLoading = true, renewalMsg = "正在提交续时请求…") }
        viewModelScope.launch {
            val outcome = runCatching { service.renewReservation(id, duration) }.getOrElse {
                LibraryActionResult.Uncertain(failMessage(it))
            }
            if (outcome is LibraryActionResult.SessionExpired) refreshLocalSession()
            val message = actionMessage(outcome)
            if (outcome is LibraryActionResult.Success) {
                _ui.update { it.copy(renewalRecord = null, renewalQuote = null,
                    renewalLoading = false, renewalMsg = "", reservationsActionMsg = message) }
                if (_ui.value.sessionAccNo != null) loadReservations()
            } else {
                _ui.update { it.copy(renewalLoading = false, renewalMsg = message) }
            }
        }
    }

    fun loadHelp() {
        if (_ui.value.helpLoading) return
        if (!_ui.value.sessionUsable) {
            ensureUnifiedSession { loadHelp() }
            if (!_ui.value.sessionConnecting && !autoRecovering) _ui.update { it.copy(helpLoading = false) }
            return
        }
        _ui.update { it.copy(helpLoading = true, helpMsg = "") }
        viewModelScope.launch {
            try {
                val sections = service.fetchHelp()
                refreshLocalSession()
                _ui.update { it.copy(help = sections, helpLoading = false, helpMsg = "") }
            } catch (e: Exception) {
                if (e is LibrarySessionExpiredException) refreshLocalSession()
                _ui.update { it.copy(helpLoading = false, helpMsg = failMessage(e)) }
            }
        }
    }

    fun loadOwnFeedback() {
        if (_ui.value.ownFeedbackLoading) return
        if (!_ui.value.sessionUsable) {
            ensureUnifiedSession { loadOwnFeedback() }
            if (!_ui.value.sessionConnecting && !autoRecovering) _ui.update { it.copy(ownFeedbackLoading = false) }
            return
        }
        _ui.update { it.copy(ownFeedbackLoading = true, ownFeedbackMsg = "") }
        viewModelScope.launch {
            try {
                val page = service.fetchOwnFeedback()
                refreshLocalSession()
                _ui.update { it.copy(ownFeedback = page, ownFeedbackLoading = false, ownFeedbackMsg = "") }
            } catch (e: Exception) {
                if (e is LibrarySessionExpiredException) refreshLocalSession()
                _ui.update { it.copy(ownFeedbackLoading = false, ownFeedbackMsg = failMessage(e)) }
            }
        }
    }

    fun submitFeedback(content: String) {
        if (_ui.value.feedbackBusy) return
        if (!_ui.value.sessionUsable) {
            _ui.update { it.copy(feedbackActionMsg = "请先登录门户，再提交反馈") }
            return
        }
        if (content.isBlank()) {
            _ui.update { it.copy(feedbackActionMsg = "请先填写反馈内容") }
            return
        }
        _ui.update { it.copy(feedbackBusy = true, feedbackActionMsg = "正在提交反馈…") }
        viewModelScope.launch {
            val outcome = runCatching { service.submitFeedback(content) }.getOrElse {
                LibraryActionResult.Uncertain(failMessage(it))
            }
            if (outcome is LibraryActionResult.SessionExpired) refreshLocalSession()
            val message = actionMessage(outcome)
            if (outcome is LibraryActionResult.Success) {
                _ui.update { it.copy(feedbackBusy = false, feedbackActionMsg = message,
                    feedbackDraftReset = it.feedbackDraftReset + 1, ownFeedback = null) }
                loadOwnFeedback()
            } else {
                _ui.update { it.copy(feedbackBusy = false, feedbackActionMsg = message) }
            }
        }
    }

    fun markFeedbackRead(item: LibraryFeedbackItem) {
        if (_ui.value.feedbackBusy) return
        if (!_ui.value.sessionUsable) {
            _ui.update { it.copy(feedbackActionMsg = "请先重新登录门户") }
            return
        }
        if (item.uuid.isBlank() || item.unread != true) return
        _ui.update { it.copy(feedbackBusy = true, feedbackActionMsg = "正在标记已读…") }
        viewModelScope.launch {
            val outcome = runCatching { service.markFeedbackRead(item.uuid) }.getOrElse {
                LibraryActionResult.Uncertain(failMessage(it))
            }
            if (outcome is LibraryActionResult.SessionExpired) refreshLocalSession()
            val message = actionMessage(outcome)
            _ui.update { it.copy(feedbackBusy = false, feedbackActionMsg = message) }
            if (outcome is LibraryActionResult.Success) loadOwnFeedback()
        }
    }

    fun loadContactDetails() {
        if (_ui.value.contactLoading) return
        if (!_ui.value.sessionUsable) {
            ensureUnifiedSession { loadContactDetails() }
            if (!_ui.value.sessionConnecting && !autoRecovering) _ui.update { it.copy(contactLoading = false) }
            return
        }
        _ui.update { it.copy(contactLoading = true, contactMsg = "") }
        viewModelScope.launch {
            try {
                val details = service.fetchContactDetails()
                refreshLocalSession()
                _ui.update { it.copy(contact = details, contactLoading = false, contactMsg = "") }
            } catch (e: Exception) {
                if (e is LibrarySessionExpiredException) refreshLocalSession()
                _ui.update { it.copy(contactLoading = false, contactMsg = failMessage(e)) }
            }
        }
    }

    fun updateContact(field: String, value: String) {
        if (_ui.value.contactBusy) return
        if (!_ui.value.sessionUsable) {
            _ui.update { it.copy(contactActionMsg = "请先登录门户") }
            return
        }
        if (field != "handPhone" && field != "email") return
        if (value.isBlank()) {
            _ui.update { it.copy(contactActionMsg = "资料内容不能为空") }
            return
        }
        _ui.update { it.copy(contactBusy = true, contactActionMsg = "正在提交资料修改…") }
        viewModelScope.launch {
            val outcome = runCatching { service.updateContact(field, value) }.getOrElse {
                LibraryActionResult.Uncertain(failMessage(it))
            }
            if (outcome is LibraryActionResult.SessionExpired) refreshLocalSession()
            val message = actionMessage(outcome)
            if (outcome is LibraryActionResult.Success) {
                _ui.update { it.copy(contactBusy = false, contactActionMsg = message, contact = null) }
                loadContactDetails()
            } else {
                _ui.update { it.copy(contactBusy = false, contactActionMsg = message) }
            }
        }
    }

    fun loadCreditSurplus() {
        if (_ui.value.creditSurplusLoading) return
        if (!_ui.value.sessionUsable) {
            ensureUnifiedSession { loadCreditSurplus() }
            if (!_ui.value.sessionConnecting && !autoRecovering) _ui.update { it.copy(creditSurplusLoading = false) }
            return
        }
        _ui.update { it.copy(creditSurplusLoading = true, creditSurplusMsg = "") }
        viewModelScope.launch {
            try {
                val surplus = service.fetchCreditSurplus()
                refreshLocalSession()
                _ui.update { it.copy(creditSurplus = surplus, creditSurplusLoading = false, creditSurplusMsg = "") }
            } catch (e: Exception) {
                if (e is LibrarySessionExpiredException) refreshLocalSession()
                _ui.update { it.copy(creditSurplusLoading = false, creditSurplusMsg = failMessage(e)) }
            }
        }
    }

    private fun actionMessage(outcome: LibraryActionResult): String = when (outcome) {
        is LibraryActionResult.Success -> outcome.message.ifBlank { "操作已被门户接受" }
        is LibraryActionResult.Failed -> outcome.message.ifBlank { "门户未接受本次操作" }
        is LibraryActionResult.Uncertain -> outcome.message.ifBlank { "结果未知，请刷新核对" }
        LibraryActionResult.SessionExpired -> if (_ui.value.sessionUsable) {
            "登录已过期，已自动重新登录；本次操作未执行，请重试"
        } else {
            "登录已过期，请重新登录"
        }
    }

    private suspend fun finishAction(outcome: LibraryActionResult) {
        if (outcome is LibraryActionResult.SessionExpired) refreshLocalSession()
        val message = actionMessage(outcome)
        _ui.update { it.copy(actionBusy = false, reservationsActionMsg = message) }
        if (outcome is LibraryActionResult.Success && _ui.value.sessionUsable) loadReservations()
    }
}
