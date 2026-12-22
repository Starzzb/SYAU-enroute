package cn.dkarbon.enroute.ui.user

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cn.dkarbon.enroute.library.AttemptTicket
import cn.dkarbon.enroute.library.BookingOutcome
import cn.dkarbon.enroute.library.CreditSurplus
import cn.dkarbon.enroute.library.FeedbackPage
import cn.dkarbon.enroute.library.LibraryContactDetails
import cn.dkarbon.enroute.library.LibraryFeedbackItem
import cn.dkarbon.enroute.library.LibraryHelpSection
import cn.dkarbon.enroute.library.LibraryActionResult
import cn.dkarbon.enroute.library.LibraryApiException
import cn.dkarbon.enroute.library.LibraryException
import cn.dkarbon.enroute.library.LibraryOverview
import cn.dkarbon.enroute.library.LibraryRecord
import cn.dkarbon.enroute.library.LibraryReservation
import cn.dkarbon.enroute.library.LibraryReservationService
import cn.dkarbon.enroute.library.LibrarySeat
import cn.dkarbon.enroute.library.LibrarySession
import cn.dkarbon.enroute.library.LibrarySessionExpiredException
import cn.dkarbon.enroute.library.LibrarySessionStore
import cn.dkarbon.enroute.library.PrepareStage
import cn.dkarbon.enroute.library.RenewalQuote
import cn.dkarbon.enroute.library.RemoteSeatClient
import cn.dkarbon.enroute.library.RemoteSeatException
import cn.dkarbon.enroute.library.RemoteSeatJob
import cn.dkarbon.enroute.library.RemoteSeatJobStore
import cn.dkarbon.enroute.library.RemoteSeatPlan
import cn.dkarbon.enroute.library.RemoteSeatState
import cn.dkarbon.enroute.library.RemoteSeatTicket
import cn.dkarbon.enroute.library.RunState
import cn.dkarbon.enroute.library.SeatAvailability
import cn.dkarbon.enroute.library.SeatBookingRun
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener

enum class LibraryTab(val label: String) {
    Seats("选座"),
    Reservations("预约"),
    Credits("信用"),
    Help("帮助"),
    Feedback("反馈"),
    About("关于"),
}

data class LibraryUiState(
    val savedSession: Boolean = false,
    val sessionUsable: Boolean = false,
    val sessionExpired: Boolean = false,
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
    val selectedSeats: List<LibrarySeat> = emptyList(),
    val beginMinutes: Int = 14 * 60,
    val endMinutes: Int = 16 * 60,
    val run: RunState? = null,
    val runVisible: Boolean = false,
    val runFailure: String? = null,
    /** 开启后在本机离线识别图形验证码并自动提交；可逐张回退为手输。 */
    val autoCaptcha: Boolean = true,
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
    val remoteRunDate: LocalDate = LocalDate.now(),
    val remoteRunMinutes: Int = 0,
    val remoteConsent: Boolean = false,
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
    private val service = LibraryReservationService(store)
    private val _ui = MutableStateFlow(LibraryUiState())
    val ui: StateFlow<LibraryUiState> = _ui.asStateFlow()
    private var entered = false
    private var activeRun: SeatBookingRun? = null
    private val captchaRetries = mutableMapOf<Int, Int>()
    private var remoteTicket: RemoteSeatTicket? = null

    fun enter() {
        if (entered) return
        entered = true
        refreshLocalSession()
        refreshRemoteTicket()
        loadOverview()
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
        if (_ui.value.homeLoading) return
        _ui.update { it.copy(homeLoading = true, homeMsg = "") }
        viewModelScope.launch {
            try {
                val home = service.fetchHome()
                _ui.update { it.copy(overview = home, homeLoading = false, homeMsg = "") }
            } catch (e: Exception) {
                _ui.update { it.copy(homeLoading = false, homeMsg = failMessage(e)) }
            }
        }
    }

    fun openLogin() = _ui.update { it.copy(loginVisible = true, banner = "") }
    fun dismissLogin() = _ui.update { it.copy(loginVisible = false) }

    /**
     * [raw] 是 WebView evaluateJavascript 交给页面的一层 JSON 字符串，也接受已解包的 JSON 对象文本。
     * 只取门户本机会话并立即加密保存，不把 token 写入日志或 UI 状态。
     */
    fun acceptPortalSession(raw: String) {
        val parsed = runCatching {
            var text = raw.trim()
            if (text.startsWith("\"")) {
                val unquoted = JSONTokener(text).nextValue()
                if (unquoted is String) text = unquoted.trim()
            }
            val root = JSONObject(text)
            val obj = root.optJSONObject("userInfo") ?: root
            val token = stringField(obj, "token")?.trim()?.takeIf(String::isNotEmpty)
            val accNo = longField(obj, "accNo") ?: longField(obj, "appAccNo")
            if (token == null || accNo == null || accNo <= 0L) return@runCatching null
            LibrarySession(
                token = token,
                accNo = accNo,
                trueName = stringField(obj, "trueName")?.takeIf(String::isNotBlank),
                logonName = stringField(obj, "logonName")?.takeIf(String::isNotBlank),
                expired = false,
            )
        }.getOrNull() ?: return
        if (!store.save(parsed)) {
            _ui.update { it.copy(banner = "未能保存图书馆登录，请重试") }
            return
        }
        refreshLocalSession()
        _ui.update { it.copy(loginVisible = false, banner = "已连接图书馆门户，可手动读取实时余座",
            help = null, ownFeedback = null, contact = null, creditSurplus = null) }
    }

    private fun stringField(obj: JSONObject, wanted: String): String? {
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key.equals(wanted, ignoreCase = true)) {
                val value = obj.opt(key)
                if (value != null && value !== JSONObject.NULL) return value.toString()
            }
        }
        return null
    }

    private fun longField(obj: JSONObject, wanted: String): Long? {
        val raw = stringField(obj, wanted)?.trim() ?: return null
        return raw.toLongOrNull() ?: raw.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }?.toLong()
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
        _ui.update {
            it.copy(
                savedSession = false, sessionUsable = false, sessionExpired = false, sessionAccNo = null,
                displayName = "", areaId = null, areaName = "", boardSeats = emptyList(),
                selectedSeats = emptyList(), areaMsg = "", reservations = null,
                reservationsTotal = null, reservationsMsg = "", reservationsActionMsg = "",
                credits = null, creditsTotal = null, creditsMsg = "",
                help = null, helpMsg = "", ownFeedback = null, ownFeedbackMsg = "",
                contact = null, contactMsg = "", creditSurplus = null, creditSurplusMsg = "",
                renewalRecord = null, renewalQuote = null, renewalMsg = "",
                run = null, runVisible = false, runFailure = null,
                remoteDialogVisible = false, remoteBusy = false, remoteMsg = "",
                remoteJob = null, remoteHasTicket = remoteTicket != null, remoteConsent = false,
                banner = message,
            )
        }
    }

    fun selectTab(tab: LibraryTab) {
        _ui.update { it.copy(tab = tab, banner = "") }
        when (tab) {
            LibraryTab.Reservations -> if (_ui.value.reservations == null) loadReservations()
            LibraryTab.Credits -> {
                if (_ui.value.credits == null) loadCredits()
                if (_ui.value.creditSurplus == null) loadCreditSurplus()
            }
            LibraryTab.Help -> if (_ui.value.help == null) loadHelp()
            LibraryTab.Feedback -> if (_ui.value.ownFeedback == null) loadOwnFeedback()
            else -> Unit
        }
    }

    fun selectDate(date: LocalDate) {
        _ui.update {
            it.copy(date = date, areaId = null, areaName = "", boardSeats = emptyList(),
                selectedSeats = emptyList(), areaMsg = "")
        }
    }

    fun selectArea(id: Long, name: String) {
        _ui.update {
            it.copy(areaId = id, areaName = name, boardSeats = emptyList(),
                selectedSeats = emptyList(), areaMsg = "")
        }
        loadArea()
    }

    fun refreshArea() {
        val id = _ui.value.areaId
        if (id == null) {
            _ui.update { it.copy(areaMsg = "请先选择场馆区域") }
            return
        }
        loadArea()
    }

    private fun loadArea() {
        if (_ui.value.areaLoading) return
        val areaId = _ui.value.areaId ?: return
        if (!_ui.value.sessionUsable) {
            _ui.update { it.copy(areaMsg = "请先登录门户；实时座位与预约需要门户会话") }
            return
        }
        _ui.update { it.copy(areaLoading = true, areaMsg = "正在读取实时座位…", selectedSeats = emptyList()) }
        viewModelScope.launch {
            try {
                val board = service.fetchArea(areaId, _ui.value.date)
                if (_ui.value.areaId != areaId) return@launch
                _ui.update {
                    it.copy(boardSeats = board.seats, areaLoading = false,
                        areaMsg = if (board.seats.isEmpty()) "该区域没有返回座位数据" else "")
                }
            } catch (e: Exception) {
                refreshLocalSession()
                _ui.update { it.copy(areaLoading = false, areaMsg = failMessage(e)) }
            }
        }
    }

    fun toggleCandidate(seat: LibrarySeat) {
        val canSelect = !seat.onlyView &&
            seat.availability != SeatAvailability.UNAVAILABLE &&
            seat.availability != SeatAvailability.ON_SITE_ONLY
        if (!canSelect) return
        _ui.update { state ->
            val already = state.selectedSeats.any { it.id == seat.id }
            state.copy(
                selectedSeats = if (already) state.selectedSeats.filterNot { it.id == seat.id }
                else state.selectedSeats + seat,
                banner = "",
            )
        }
    }

    fun clearSelectedSeats() = _ui.update { it.copy(selectedSeats = emptyList()) }
    fun setBeginMinutes(minutes: Int) = _ui.update { it.copy(beginMinutes = minutes.coerceIn(0, 24 * 60)) }
    fun setEndMinutes(minutes: Int) = _ui.update { it.copy(endMinutes = minutes.coerceIn(0, 24 * 60)) }
    fun setAutoCaptcha(on: Boolean) = _ui.update { it.copy(autoCaptcha = on) }

    fun openRemoteDialog() {
        val suggested = LocalDateTime.now().plusMinutes(1)
        _ui.update {
            it.copy(
                remoteDialogVisible = true,
                remoteRunDate = suggested.toLocalDate(),
                remoteRunMinutes = suggested.hour * 60 + suggested.minute,
                remoteConsent = false,
                remoteMsg = "",
            )
        }
    }

    fun dismissRemoteDialog() {
        if (!_ui.value.remoteBusy) _ui.update { it.copy(remoteDialogVisible = false, remoteConsent = false, remoteMsg = "") }
    }

    fun setRemoteRunDate(date: LocalDate) {
        if (!_ui.value.remoteBusy) _ui.update { it.copy(remoteRunDate = date, remoteConsent = false) }
    }

    fun setRemoteRunMinutes(minutes: Int) {
        if (!_ui.value.remoteBusy) _ui.update { it.copy(remoteRunMinutes = minutes.coerceIn(0, 23 * 60 + 59)) }
    }

    fun setRemoteConsent(on: Boolean) {
        if (!_ui.value.remoteBusy) _ui.update { it.copy(remoteConsent = on) }
    }

    /**
     * Saves the client-owned ticket locally before sending. A lost response therefore still leaves
     * a recoverable handle for status/cancel instead of blindly creating a second booking job.
     */
    fun createRemoteJob() {
        val current = _ui.value
        if (current.remoteBusy) return
        fun refuse(message: String) = _ui.update { it.copy(remoteMsg = message, remoteConsent = false) }
        if (!current.remoteConsent) return refuse("请先阅读并确认下方托管说明")
        val session = runCatching { store.load() }.getOrNull()?.takeIf { it.isUsable }
            ?: return refuse("请先登录图书馆门户，再创建托管任务")
        val existing = remoteTicket ?: runCatching { remoteStore.load() }.getOrNull()
        if (existing != null && current.remoteJob?.state?.terminal != true) {
            return refuse("已有托管任务。请先刷新状态，确认结束或取消后再创建。")
        }
        val plan = when (val checked = cn.dkarbon.enroute.library.RemoteSeatPlanning.validate(
            areaId = current.areaId,
            candidateSeatIds = current.selectedSeats.map { it.id },
            date = current.date,
            beginMinutes = current.beginMinutes,
            endMinutes = current.endMinutes,
            runDate = current.remoteRunDate,
            runMinutes = current.remoteRunMinutes,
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
                remoteJob = null,
                remoteLastCheckedAt = null,
                remoteMsg = "任务凭据已加密留在本机，正在发送双层加密的托管计划…",
            )
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { remoteClient.create(session, plan, ticket) } }
            val error = result.exceptionOrNull()
            if (error == null) {
                _ui.update {
                    it.copy(
                        remoteBusy = false,
                        remoteJob = RemoteSeatJob(ticket.jobId, RemoteSeatState.Scheduled, ticket.runAt, System.currentTimeMillis()),
                        remoteLastCheckedAt = System.currentTimeMillis(),
                        remoteConsent = false,
                        remoteMsg = "托管任务已建立，将在设定时间由服务器尝试；届时 App 可以关闭。可随时刷新状态或取消。",
                    )
                }
            } else {
                val message = if (error is RemoteSeatException) error.message.orEmpty() else "托管请求失败"
                val definitivelyRejected = error is RemoteSeatException && error.error in setOf(
                    "session_required", "invalid_request", "invalid_plan", "invalid_session", "invalid_nonce",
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
        RemoteSeatState.Scheduled -> "托管任务将在设定时间执行，保持手机离线也可以；服务器仍需可访问学校门户。"
        RemoteSeatState.Running -> "托管任务正在逐座检查并尝试。"
        RemoteSeatState.Retrying -> "验证码未通过，托管任务正在按上限换图重试同一座位。"
        RemoteSeatState.Success -> "托管任务报告预约成功。请在“我的预约”中刷新，以图书馆门户最终记录为准。"
        RemoteSeatState.Exhausted -> "候选座位已逐个尝试，没有确认成功；请查看详情与门户记录。"
        RemoteSeatState.SessionExpired -> "图书馆会话已过期，托管停止；请重新登录后另建任务。"
        RemoteSeatState.Canceled -> "托管任务已取消；已发出的门户请求不能撤回。"
        RemoteSeatState.Error -> "托管任务因错误停止；请查看脱敏详情与门户记录。"
        RemoteSeatState.Uncertain -> "门户提交结果不明确，托管已停止且不会重试。请立即在门户核对，勿盲目重约。"
        RemoteSeatState.Unknown -> "服务器返回了尚未识别的状态，请稍后刷新并核对门户记录。"
    }

    fun startQueue() {
        val state = _ui.value
        if (!state.sessionUsable) {
            _ui.update { it.copy(banner = "请先登录门户，再开始预约") }
            return
        }
        val seats = state.selectedSeats.distinctBy { it.id }
        if (seats.isEmpty()) {
            _ui.update { it.copy(banner = "先从座位表中选出候选座位") }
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
        captchaRetries.clear()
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
                    if (activeRun === run && next is RunState.AwaitingCaptcha && _ui.value.autoCaptcha) {
                        val guess = withContext(Dispatchers.Default) {
                            runCatching { LibraryCaptchaOcr.recognize(context, next.captcha) }.getOrNull()
                        }
                        if (activeRun === run && run.state === next) {
                            if (guess != null && _ui.value.autoCaptcha) {
                                submitCaptcha(guess)
                            } else if (!_ui.value.autoCaptcha) {
                                // 识别途中用户关闭自动模式，保留当前图供手动输入。
                                _ui.update { it.copy(banner = "") }
                            } else {
                                _ui.update { it.copy(banner = "本机未能识别这张验证码，请手动输入") }
                            }
                        }
                    }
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
            val retryCaptcha = outcome is BookingOutcome.Failed &&
                _ui.value.autoCaptcha &&
                (captchaRetries[submitting.index] ?: 0) < MAX_CAPTCHA_RETRIES &&
                cn.dkarbon.enroute.library.LibraryRules.isCaptchaRejection(outcome.message)
            val next = if (retryCaptcha) {
                captchaRetries[submitting.index] = (captchaRetries[submitting.index] ?: 0) + 1
                run.onCaptchaRejected(outcome.message)
            } else {
                run.onSubmissionResult(outcome)
            }
            publish(run, next)
            if (activeRun === run && next is RunState.Preparing) drive(run)
        }
    }

    private companion object {
        /** 每个候座位最多因图形码拒绝换图重试三次；其他失败不原地重试。 */
        const val MAX_CAPTCHA_RETRIES = 3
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
            _ui.update { it.copy(reservationsMsg = "请先登录门户；已过期的会话不会发起请求") }
            return
        }
        _ui.update { it.copy(reservationsLoading = true, reservationsMsg = "") }
        viewModelScope.launch {
            try {
                val page = service.fetchReservations()
                _ui.update { it.copy(reservations = page.items, reservationsTotal = page.total,
                    reservationsLoading = false, reservationsMsg = "") }
            } catch (e: Exception) {
                refreshLocalSession()
                _ui.update { it.copy(reservationsLoading = false, reservationsMsg = failMessage(e)) }
            }
        }
    }

    fun loadCredits() {
        if (_ui.value.creditsLoading) return
        if (!_ui.value.sessionUsable) {
            _ui.update { it.copy(creditsMsg = "请先登录门户；已过期的会话不会发起请求") }
            return
        }
        _ui.update { it.copy(creditsLoading = true, creditsMsg = "") }
        viewModelScope.launch {
            try {
                val page = service.fetchCredits()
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
        _ui.update { it.copy(actionBusy = true, reservationsActionMsg = "正在提交暂离请求…") }
        viewModelScope.launch {
            val outcome = runCatching { service.tempLeave(id) }.getOrElse {
                LibraryActionResult.Uncertain(failMessage(it))
            }
            finishAction(outcome)
        }
    }

    /** Only own records whose server flags allow early end are offered this action. */
    fun canEarlyEnd(record: LibraryReservation): Boolean =
        _ui.value.sessionUsable && record.uuid.isNotBlank() && record.endEarly == true &&
            _ui.value.sessionAccNo != null && record.appAccNo == _ui.value.sessionAccNo

    private fun inSeatActivity(record: LibraryReservation): Boolean {
        val status = record.resvStatus ?: return false
        val id = record.resvId ?: return false
        return id > 0L && (status and 64) != 0 && (status and 128) == 0 && (status and 2048) == 0 &&
            _ui.value.sessionUsable && _ui.value.sessionAccNo != null &&
            record.appAccNo == _ui.value.sessionAccNo
    }

    fun canTempLeaveOrSignOff(record: LibraryReservation): Boolean = inSeatActivity(record)
    fun canRenew(record: LibraryReservation): Boolean = inSeatActivity(record)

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
        if (!canTempLeaveOrSignOff(record)) {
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
            val message = actionMessage(outcome)
            if (outcome is LibraryActionResult.Success) {
                _ui.update { it.copy(renewalRecord = null, renewalQuote = null,
                    renewalLoading = false, renewalMsg = "", reservationsActionMsg = message) }
                if (_ui.value.sessionAccNo != null) loadReservations()
            } else {
                if (outcome is LibraryActionResult.SessionExpired) refreshLocalSession()
                _ui.update { it.copy(renewalLoading = false, renewalMsg = message) }
            }
        }
    }

    fun loadHelp() {
        if (_ui.value.helpLoading) return
        if (!_ui.value.sessionUsable) {
            _ui.update { it.copy(helpMsg = "使用帮助需要登录门户后读取") }
            return
        }
        _ui.update { it.copy(helpLoading = true, helpMsg = "") }
        viewModelScope.launch {
            try {
                val sections = service.fetchHelp()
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
            _ui.update { it.copy(ownFeedbackMsg = "我的反馈需要登录门户后读取") }
            return
        }
        _ui.update { it.copy(ownFeedbackLoading = true, ownFeedbackMsg = "") }
        viewModelScope.launch {
            try {
                val page = service.fetchOwnFeedback()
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
            val message = actionMessage(outcome)
            if (outcome is LibraryActionResult.Success) {
                _ui.update { it.copy(feedbackBusy = false, feedbackActionMsg = message,
                    feedbackDraftReset = it.feedbackDraftReset + 1, ownFeedback = null) }
                loadOwnFeedback()
            } else {
                if (outcome is LibraryActionResult.SessionExpired) refreshLocalSession()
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
            val message = actionMessage(outcome)
            _ui.update { it.copy(feedbackBusy = false, feedbackActionMsg = message) }
            if (outcome is LibraryActionResult.Success) loadOwnFeedback()
            if (outcome is LibraryActionResult.SessionExpired) refreshLocalSession()
        }
    }

    fun loadContactDetails() {
        if (_ui.value.contactLoading) return
        if (!_ui.value.sessionUsable) {
            _ui.update { it.copy(contactMsg = "个人信息需要登录门户后读取") }
            return
        }
        _ui.update { it.copy(contactLoading = true, contactMsg = "") }
        viewModelScope.launch {
            try {
                val details = service.fetchContactDetails()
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
            val message = actionMessage(outcome)
            if (outcome is LibraryActionResult.Success) {
                _ui.update { it.copy(contactBusy = false, contactActionMsg = message, contact = null) }
                loadContactDetails()
            } else {
                if (outcome is LibraryActionResult.SessionExpired) refreshLocalSession()
                _ui.update { it.copy(contactBusy = false, contactActionMsg = message) }
            }
        }
    }

    fun loadCreditSurplus() {
        if (_ui.value.creditSurplusLoading) return
        if (!_ui.value.sessionUsable) {
            _ui.update { it.copy(creditSurplusMsg = "信用余量需要登录门户后读取") }
            return
        }
        _ui.update { it.copy(creditSurplusLoading = true, creditSurplusMsg = "") }
        viewModelScope.launch {
            try {
                val surplus = service.fetchCreditSurplus()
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
        LibraryActionResult.SessionExpired -> "登录已过期，请重新登录"
    }

    private suspend fun finishAction(outcome: LibraryActionResult) {
        if (outcome is LibraryActionResult.SessionExpired) refreshLocalSession()
        val message = actionMessage(outcome)
        _ui.update { it.copy(actionBusy = false, reservationsActionMsg = message) }
        if (outcome is LibraryActionResult.Success && _ui.value.sessionUsable) loadReservations()
    }
}
