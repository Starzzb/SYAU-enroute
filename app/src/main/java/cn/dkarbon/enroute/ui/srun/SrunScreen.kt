package cn.dkarbon.enroute.ui.srun

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.data.srun.SrunDetailLog
import cn.dkarbon.enroute.data.srun.SrunPayment
import cn.dkarbon.enroute.data.srun.SrunSettlement
import cn.dkarbon.enroute.data.srun.SrunSnapshot
import cn.dkarbon.enroute.ui.AppState
import cn.dkarbon.enroute.ui.TimetableViewModel
import cn.dkarbon.enroute.ui.kit.InkTabStrip
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.theme.Space
import cn.dkarbon.enroute.ui.theme.Stroke

/**
 * 网费（深澜认证计费系统）。
 *
 * ## 为什么要有这个页面
 *
 * 企业微信里那个「网费查询」只能在企业微信内置浏览器打开；深澜这套自服务端
 * 用**学号 + 密码 + 验证码**就能进，而且给的数据更全：这个结算周期用了多少流量、
 * 连过哪些设备、缴过几次费。
 *
 * ## 会话只活半小时（实测 26–31 分钟）
 *
 * 所以：
 * - 页顶常驻「数据取自 X 分钟前」，不许让用户以为这是实时的
 * - 过期时明说「请重新登录」，不显示「暂无数据」这种把人往错方向引的话
 *
 * ## 验证码
 *
 * 四位纯数字，90×34 的图片。**不 OCR** —— 直接画给用户看、让用户手输。
 * 这既是正常登录流程（验证码本来就是给人看的），也避免把绕过当功能。
 *
 * ## 页眉不画标题
 *
 * `UserScreen` 的子页栈已经有一条 `‹ 网费` 返回栏。这里再画一个「网费」
 * 就是同一个标题连着出现两次 —— 所以本页只画**右侧的动作**（数据年龄 / 刷新 / 退出），
 * 标题交给上层。
 */
@Composable
fun SrunScreen(
    ui: AppState,
    vm: TimetableViewModel,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current

    // 余额、在线状态、终端与流量都是实时值：每次进入已登录页面都重新读取。
    // srunRefreshAll 自带 in-flight guard，并发激活不会重复发同一轮请求。
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (ui.srunLoggedIn) {
            vm.srunRefreshAll()
        } else if (!ui.srunLoggedIn && ui.srunCaptcha == null && !ui.srunLoggingIn) {
            vm.srunPrepareLogin()
        }
    }

    Column(modifier.fillMaxSize().background(t.paper)) {
        SrunActionBar(
            t = t,
            loggedIn = ui.srunLoggedIn,
            loading = ui.srunLoading || ui.srunLoggingIn,
            fetchedAt = ui.srunFetchedAt,
            onRefresh = { if (ui.srunLoggedIn) vm.srunRefreshAll() else vm.srunPrepareLogin() },
            onForget = vm::srunForget,
        )

        // T139 网费登录态切换：B 宣纸淡墨（只按 loggedIn / problem 边沿触发，普通刷新 loading 不重播）
        androidx.compose.animation.AnimatedContent(
            targetState = !ui.srunLoggedIn || (ui.srunHome == null && ui.srunSettlements.isEmpty() && ui.srunMsg.isNotBlank()),
            modifier = Modifier.fillMaxSize(),
            transitionSpec = { cn.dkarbon.enroute.ui.motion.enrFadeRiseTransform() },
            label = "srunAuthSwitch",
        ) { loginOrProblem ->
            when {
                !ui.srunLoggedIn -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                ) {
                    SrunLoginCard(
                        t = t,
                        captcha = ui.srunCaptcha,
                        busy = ui.srunLoggingIn,
                        msg = ui.srunLoginMsg,
                        credAvailable = ui.srunCredAvailable,
                        onSubmit = { u, p, c -> vm.srunLogin(u, p, c) },
                        onSubmitCaptchaOnly = { c -> vm.srunLoginWithStoredCredential(c) },
                        onUseManual = vm::srunUseManualLogin,
                        onRefreshCaptcha = vm::srunRefreshCaptcha,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SrunSnapshotSection(t = t, snap = ui.srunSnapshot, loggedIn = false)
                    Spacer(Modifier.height(28.dp))
                }

                ui.srunHome == null && ui.srunSettlements.isEmpty() && ui.srunMsg.isNotBlank() ->
                    SrunProblem(t = t, msg = ui.srunMsg, onRetry = vm::srunRefreshAll)

                else -> SrunBody(ui = ui, t = t, vm = vm)
            }
        }
    }
}

// ── 动作条（不画标题，标题由上层返回栏负责）──────────────────

@Composable
private fun SrunActionBar(
    t: cn.dkarbon.enroute.ui.theme.InkTokenSet,
    loggedIn: Boolean,
    loading: Boolean,
    fetchedAt: Long,
    onRefresh: () -> Unit,
    onForget: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = Space.l, end = Space.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 数据年龄：会话只活半小时，这一行是必需品不是装饰
            Text(
                when {
                    loading -> "读取中…"
                    !loggedIn -> "未登录"
                    fetchedAt == 0L -> ""
                    else -> srunAge(fetchedAt)
                },
                fontSize = 12.sp,
                color = t.inkSoft,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            if (loggedIn) {
                SrunTextButton("刷新", enabled = !loading, color = t.primary, onClick = onRefresh)
                SrunTextButton("退出", enabled = !loading, color = t.inkSoft, onClick = onForget)
            }
        }
        Box(Modifier.fillMaxWidth().height(Stroke.hairline).background(t.rule.copy(alpha = 0.5f)))
    }
}

@Composable
private fun SrunTextButton(
    label: String,
    enabled: Boolean,
    color: Color,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .height(48.dp)
            .padding(horizontal = 10.dp)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 13.sp, color = if (enabled) color else color.copy(alpha = 0.35f))
    }
}

// ── 登录卡 ──────────────────────────────────────────────

@Composable
private fun SrunLoginCard(
    t: cn.dkarbon.enroute.ui.theme.InkTokenSet,
    captcha: ByteArray?,
    busy: Boolean,
    msg: String,
    credAvailable: Boolean,
    onSubmit: (String, String, String) -> Unit,
    onSubmitCaptchaOnly: (String) -> Unit,
    onUseManual: () -> Unit,
    onRefreshCaptcha: () -> Unit,
    modifier: Modifier = Modifier.fillMaxSize(),
) {
    var user by rememberSaveable { mutableStateOf("") }
    var pass by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }

    // 换过验证码（失败后重建、或点图刷新）就把输入框清空：
    // 旧码对不上新图，留着只会让人再失败一次。
    LaunchedEffect(captcha) { code = "" }

    Column(
        modifier
            .padding(horizontal = Space.l)
            .padding(top = Space.l),
    ) {
        Text(
            if (credAvailable) "输入验证码" else "用校园网账号登录",
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = t.ink,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            if (credAvailable) {
                "已用本机保存的账号（和教务同一套）。"
            } else {
                "学号和密码跟教务系统是同一套。"
            },
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = t.inkSoft,
        )
        Spacer(Modifier.height(18.dp))

        // 有凭据时不显示学号/密码输入框 —— 那是这次要省掉的东西
        if (!credAvailable) {
            SrunField(t, "学号", user, singleLine = true, keyboard = KeyboardType.Number) { user = it }
            Spacer(Modifier.height(12.dp))
            SrunField(t, "密码", pass, singleLine = true, keyboard = KeyboardType.Password, password = true) { pass = it }
            Spacer(Modifier.height(12.dp))
        }

        // 验证码：输入框 + 图片并排，点图片换一张
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                SrunField(t, "验证码", code, singleLine = true, keyboard = KeyboardType.Number) { code = it }
            }
            Spacer(Modifier.width(10.dp))
            SrunCaptchaImage(t = t, captcha = captcha, busy = busy, onClick = onRefreshCaptcha)
        }

        if (msg.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(msg, fontSize = 12.sp, lineHeight = 18.sp, color = t.brick)
        }

        Spacer(Modifier.height(20.dp))
        val canSubmit = !busy && code.isNotBlank() &&
            (credAvailable || (user.isNotBlank() && pass.isNotBlank()))
        SrunPrimaryButton(
            label = if (busy) "登录中…" else "登录",
            enabled = canSubmit,
            t = t,
        ) {
            if (credAvailable) onSubmitCaptchaOnly(code) else onSubmit(user, pass, code)
        }

        // 有凭据时给一条退路：存档登不上就手动填
        if (credAvailable) {
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(enabled = !busy, onClick = onUseManual),
                contentAlignment = Alignment.Center,
            ) {
                Text("改用其他账号", fontSize = 12.sp, color = t.inkSoft)
            }
        }
    }
}

/** 验证码图片（96×40，点一下换一张）。两处复用，抽出来。 */
@Composable
private fun SrunCaptchaImage(
    t: cn.dkarbon.enroute.ui.theme.InkTokenSet,
    captcha: ByteArray?,
    busy: Boolean,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(width = 96.dp, height = 40.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(t.cardAlt)
            .border(1.5.dp, t.outline.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
            .clickable(enabled = !busy, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = remember(captcha) {
            captcha?.let {
                runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull()
            }
        }
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                if (busy) "…" else "获取验证码",
                fontSize = 10.sp,
                color = t.inkFaint,
            )
        }
    }
}

@Composable
private fun SrunField(
    t: cn.dkarbon.enroute.ui.theme.InkTokenSet,
    placeholder: String,
    value: String,
    singleLine: Boolean,
    keyboard: KeyboardType,
    password: Boolean = false,
    onValue: (String) -> Unit,
) {
    BasicTextField(
        value = value,
        onValueChange = onValue,
        singleLine = singleLine,
        textStyle = TextStyle(fontSize = 14.sp, color = t.ink),
        cursorBrush = SolidColor(t.primary),
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Next),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(t.card)
            .border(1.5.dp, t.outline.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 14.dp),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) {
                    Text(placeholder, fontSize = 14.sp, color = t.inkSoft)
                }
                inner()
            }
        },
    )
}

@Composable
private fun SrunPrimaryButton(
    label: String,
    enabled: Boolean,
    t: cn.dkarbon.enroute.ui.theme.InkTokenSet,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (enabled) t.primary else t.cardAlt)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = if (enabled) (t.paper) else t.inkFaint,
        )
    }
}

// ── 数据区 ──────────────────────────────────────────────

private enum class SrunTab(val label: String) {
    Overview("概览"),
    Flow("流量"),
    Devices("明细"),
    Pay("缴费"),
    Auth("认证"),
    More("其他"),
}

@Composable
private fun SrunBody(
    ui: AppState,
    t: cn.dkarbon.enroute.ui.theme.InkTokenSet,
    vm: TimetableViewModel,
) {
    var tab by rememberSaveable { mutableStateOf(SrunTab.Overview) }

    // 双步确认的待办动作：非 null 时弹确认卡
    var pending by remember { mutableStateOf<SrunConfirm?>(null) }

    val srunRegistry = remember { cn.dkarbon.enroute.ui.motion.EnrTabAnchorRegistry() }
    androidx.compose.runtime.CompositionLocalProvider(
        cn.dkarbon.enroute.ui.motion.LocalEnrTabAnchors provides srunRegistry,
    ) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
        // T140 六个页面级标签：D 承物标签栏（常驻不卸载，源 tab 不消失）
        cn.dkarbon.enroute.ui.motion.EnrSharedTabStrip(
            labels = SrunTab.entries.map { it.label },
            selectedIndex = tab.ordinal,
            onSelect = { index ->
                val next = SrunTab.entries[index]
                cn.dkarbon.enroute.data.DebugLog.ui("网费切页", next.label)
                tab = next
            },
            equalWidth = true,
            scrollable = false,
            modifier = Modifier.padding(horizontal = Space.s, vertical = 2.dp),
        )
        if (ui.srunMsg.isNotBlank()) {
            Text(
                ui.srunMsg,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = t.brick,
                modifier = Modifier.padding(horizontal = Space.l, vertical = 4.dp),
            )
        }
        androidx.compose.animation.AnimatedContent(
            targetState = tab,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = { cn.dkarbon.enroute.ui.motion.enrSharedTabContentTransform() },
            label = "srunTabSwitch",
        ) { targetTab ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.l, end = Space.l, bottom = 32.dp),
        ) {
            item(key = "srunLandingBadge") {
                cn.dkarbon.enroute.ui.motion.EnrSubTabLandingBadge(label = targetTab.label)
            }
            when (targetTab) {
                SrunTab.Overview -> {
                    item("who") { SrunWhoCard(ui, t) }

                    // 在线设备这一组：标题 → 「下线全部设备」→ 设备清单。
                    // 一键下线归属于在线设备（它是「把这一组清空」），所以放在标题下面，
                    // 而不是像以前那样飘在身份卡和分组标题之间——那样读起来像是身份卡的动作。
                    val devices = ui.srunHome?.devices.orEmpty()
                    item("online") { SrunSectionTitle(t, "在线设备", "${devices.size} 台") }
                    if (devices.isEmpty()) {
                        item("onempty") { SrunEmpty(t, "当前没有在线设备") }
                    } else {
                        item("onekey") {
                            SrunDangerRow(
                                t = t,
                                label = "下线全部设备",
                                detail = "${devices.size} 台在线",
                                onClick = {
                                    pending = SrunConfirm(
                                        title = "下线全部设备？",
                                        body = "会把 ${devices.map { it.ipv4.ifBlank { it.mac } }.joinToString("、")} 全部断开。断开后要重新认证才能上网。",
                                        action = "下线",
                                    ) { vm.srunOfflineAll(true) }
                                },
                            )
                        }
                    }
                    items(devices) { d ->
                        SrunDeviceRow(
                            t = t,
                            d = d,
                            onOfflineOne = {
                                // 深澜没有「下线单台」，只有一键全部 —— 这里直说，不假装能
                                pending = SrunConfirm(
                                    title = "下线全部设备？",
                                    body = "深澜只提供「一键下线」，没有单台下线。这会把所有在线设备一起断开。",
                                    action = "下线全部",
                                ) { vm.srunOfflineAll(true) }
                            },
                        )
                    }

                    item("prod") { SrunSectionTitle(t, "套餐", "${ui.srunHome?.products?.size ?: 0} 个") }
                    if (ui.srunHome?.products.isNullOrEmpty()) {
                        item("pempty") { SrunEmpty(t, "没有查套餐") }
                    }
                    items(ui.srunHome?.products.orEmpty()) { p ->
                        SrunProductRow(
                            t = t,
                            p = p,
                            onChange = {
                                pending = SrunConfirm(
                                    title = "把「${p.name}」设为当前套餐？",
                                    body = "套餐切换可能涉及费用，具体以深澜侧的计费规则为准。切换后原套餐会被停用。",
                                    action = "确认切换",
                                ) { vm.srunChangeProduct(p.id, true) }
                            },
                            onDisable = {
                                pending = SrunConfirm(
                                    title = "禁用「${p.name}」？",
                                    body = "禁用后这条线路会断开，要重新启用才能上网。",
                                    action = "禁用",
                                ) { vm.srunDisableProduct(p.id, true) }
                            },
                        )
                    }
                    item("snap") { SrunSnapshotSection(t = t, snap = ui.srunSnapshot, loggedIn = true) }
                }
                SrunTab.Flow -> {
                    item("flowhead") {
                        SrunSectionTitle(
                            t,
                            "结算周期流量",
                            if (ui.srunSettleTotal > ui.srunSettlements.size) {
                                // 说清「只显示前 N 条」，不让「共 27 条」和 10 行打架
                                "共 ${ui.srunSettleTotal} 条 · 显示前 ${ui.srunSettlements.size} 条"
                            } else if (ui.srunSettleTotal >= 0) {
                                "共 ${ui.srunSettleTotal} 条"
                            } else {
                                ""
                            },
                        )
                    }
                    if (ui.srunSettlements.isEmpty()) {
                        item("flowempty") { SrunEmpty(t, "还没有结算记录") }
                    }
                    items(ui.srunSettlements) { r -> SrunSettleRow(t, r) }
                }
                SrunTab.Devices -> {
                    item("dhead") {
                        SrunSectionTitle(
                            t,
                            "上网明细",
                            if (ui.srunDetailTotal > ui.srunDetails.size) {
                                "共 ${ui.srunDetailTotal} 条 · 显示前 ${ui.srunDetails.size} 条"
                            } else if (ui.srunDetailTotal >= 0) {
                                "共 ${ui.srunDetailTotal} 条"
                            } else {
                                ""
                            },
                        )
                    }
                    if (ui.srunDetails.isEmpty()) {
                        item("dempty") { SrunEmpty(t, "还没有上网记录") }
                    }
                    items(ui.srunDetails) { r -> SrunDetailRow(t, r) }
                }
                SrunTab.Pay -> {
                    item("phead") { SrunSectionTitle(t, "缴费记录", "${ui.srunPayments.size} 条") }
                    if (ui.srunPayments.isEmpty()) {
                        item("pempty") { SrunEmpty(t, "还没有缴费记录") }
                    }
                    items(ui.srunPayments) { r -> SrunPayRow(t, r) }
                }
                SrunTab.Auth -> {
                    item("ahead") { SrunSectionTitle(t, "认证失败记录", "${ui.srunAuthLogs.size} 条") }
                    if (ui.srunAuthLogs.isEmpty()) {
                        item("aempty") { SrunEmpty(t, "没有认证失败记录") }
                    }
                    items(ui.srunAuthLogs) { r -> SrunAuthRow(t, r) }
                }
                SrunTab.More -> {
                    item("chhead") { SrunSectionTitle(t, "产品转移", "${ui.srunProductChanges.size} 条") }
                    if (ui.srunProductChanges.isEmpty()) {
                        item("chempty") { SrunEmpty(t, "没有转移记录") }
                    }
                    items(ui.srunProductChanges) { r -> SrunChangeRow(t, r) }

                    item("carhead") { SrunSectionTitle(t, "运营商绑定", "${ui.srunCarriers.size} 条") }
                    if (ui.srunCarriers.isEmpty()) {
                        item("carempty") { SrunEmpty(t, "没有运营商绑定") }
                    }
                    items(ui.srunCarriers) { r -> SrunCarrierRow(t, r) }

                    item("mbhead") { SrunSectionTitle(t, "MAC 绑定", "${ui.srunMacBinds.size} 条") }
                    if (ui.srunMacBinds.isEmpty()) {
                        item("mbempty") { SrunEmpty(t, "没有绑定 MAC") }
                    }
                    items(ui.srunMacBinds) { r -> SrunMacBindRow(t, r) }

                    item("mahead") { SrunSectionTitle(t, "无感知认证", "${ui.srunMacAuths.size} 条") }
                    if (ui.srunMacAuths.isEmpty()) {
                        item("maempty") { SrunEmpty(t, "没有无感知认证记录") }
                    }
                    items(ui.srunMacAuths) { r -> SrunMacAuthRow(t, r) }

                    // 无感知认证开关（读自首页 profile 的 macAuth 文本）
                    val macOn = ui.srunHome?.profile?.macAuth.orEmpty().contains("已开启")
                    item("matoggle") {
                        SrunDangerRow(
                            t = t,
                            label = if (macOn) "关闭无感知认证" else "开启无感知认证",
                            detail = if (macOn) "当前已开启" else "当前未开启",
                            onClick = {
                                pending = SrunConfirm(
                                    title = if (macOn) "关闭无感知认证？" else "开启无感知认证？",
                                    body = if (macOn) {
                                        "关闭后每次上网都要手动认证，不会自动登录。"
                                    } else {
                                        "开启后这台设备在有效期内会自动认证上网。"
                                    },
                                    action = if (macOn) "关闭" else "开启",
                                ) { vm.srunToggleMacAuth(true) }
                            },
                        )
                    }
                }
            }
        }
        }
        }
        // D 承物飞行层：覆盖在整个网费数据区最上层
        cn.dkarbon.enroute.ui.motion.EnrTabFlightOverlay(
            registry = srunRegistry,
            activeLabel = tab.label,
            modifier = Modifier.matchParentSize(),
        )
    }
    }  // CompositionLocalProvider(LocalEnrTabAnchors)

    // 双步确认卡
    pending?.let { c ->
        SrunConfirmSheet(
            t = t,
            title = c.title,
            body = c.body,
            action = c.action,
            onConfirm = {
                cn.dkarbon.enroute.data.DebugLog.ui("网费操作确认", c.title)
                c.run()
                pending = null
            },
            onCancel = {
                cn.dkarbon.enroute.data.DebugLog.ui("网费操作取消", c.title)
                pending = null
            },
        )
    }
}

/** 待确认的动作 */
private class SrunConfirm(
    val title: String,
    val body: String,
    val action: String,
    val run: () -> Unit,
)

/**
 * 双步确认卡。
 *
 * 为什么用整屏遮罩 + 明确写出后果：
 * 下线 / 改套餐会真的断网或产生费用，用户需要看清「点下去会发生什么」，
 * 而不是一个「确定/取消」的系统弹窗。
 *
 * 为什么贴底而不是居中：居中的弹窗会把背后的余额和在线设备全挡掉，
 * 用户正是要对着那些数据判断「要不要点」。贴底时上半屏还看得见。
 */
@Composable
private fun SrunConfirmSheet(
    t: cn.dkarbon.enroute.ui.theme.InkTokenSet,
    title: String,
    body: String,
    action: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onCancel,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.38f))
                .clickable(
                    indication = null,
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    onClick = onCancel,
                ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable(
                        indication = null,
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        onClick = {},
                    )
                    .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                    .background(t.paper)
                    .border(
                        1.5.dp,
                        t.outline.copy(alpha = 0.5f),
                        RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                    )
                    .padding(horizontal = 20.dp, vertical = 22.dp),
            ) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = t.ink)
                Spacer(Modifier.height(10.dp))
                Text(body, fontSize = 12.5.sp, lineHeight = 19.sp, color = t.inkSoft)
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Box(
                        Modifier
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.dp, t.outline, RoundedCornerShape(8.dp))
                            .clickable(onClick = onCancel)
                            .padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("取消", fontSize = 13.sp, color = t.inkSoft) }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        Modifier
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(t.brick)
                            .clickable(onClick = onConfirm)
                            .padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            action,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = t.paper,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 一行危险动作入口。
 *
 * 原来是「一行红字混在正文里」——扫一眼根本看不出它是会断网的操作。
 * 现在整块淡红底 + 左侧红脊 + 右侧箭头，和普通信息行在形态上就分得开。
 */
@Composable
private fun SrunDangerRow(
    t: cn.dkarbon.enroute.ui.theme.InkTokenSet,
    label: String,
    detail: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(t.brick.copy(alpha = 0.07f))
            .clickable(onClick = onClick)
            .padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 红脊：这一行是危险操作，不是信息
        Box(
            Modifier
                .width(3.dp)
                .heightIn(min = 44.dp)
                .background(t.brick),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.brick)
            if (detail.isNotBlank()) {
                Spacer(Modifier.height(1.dp))
                Text(detail, fontSize = 10.5.sp, color = t.inkSoft)
            }
        }
        Text("›", fontSize = 18.sp, color = t.brick)
    }
}

@Composable
private fun SrunSectionTitle(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, title: String, right: String) {
    Row(
        Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 分组标题要能立起来：加粗、放大、不再和正文同一档墨色
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = t.ink)
        Spacer(Modifier.weight(1f))
        if (right.isNotBlank()) {
            Text(right, fontSize = 10.5.sp, fontFamily = NumericFont, color = t.inkSoft)
        }
    }
}

@Composable
private fun SrunWhoCard(ui: AppState, t: cn.dkarbon.enroute.ui.theme.InkTokenSet) {
    val p = ui.srunHome?.profile
    val devices = ui.srunHome?.devices.orEmpty()
    val products = ui.srunHome?.products.orEmpty()
    // 余额取第一台在线设备的；没有在线设备就取第一个产品的余额。都拿不到就留空，绝不填 0。
    val balance = devices.firstOrNull { it.balance.isNotBlank() }?.balance
        ?: products.firstOrNull { it.balance.isNotBlank() }?.balance
        ?: ""
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(t.card)
            .border(1.5.dp, t.outline.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .padding(14.dp),
    ) {
        // ── 主数据：姓名与学号是这一页最该被先看到的东西，给最重的一档 ──
        Text(
            p?.name.orEmpty().ifBlank { "—" },
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            color = t.ink,
        )
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                p?.username.orEmpty().ifBlank { "—" },
                fontSize = 12.5.sp,
                fontFamily = NumericFont,
                color = t.inkSoft,
            )
            Spacer(Modifier.width(10.dp))
            val status = p?.status.orEmpty()
            if (status.isNotBlank()) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(t.cardAlt)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(status, fontSize = 10.5.sp, color = t.inkSoft)
                }
            }
        }

        // ── 三枚大数：余额 / 在线 / 套餐。扫一眼就知道要不要续费 ──
        Spacer(Modifier.height(12.dp))
        SrunHairline(t)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            SrunKpi(
                t = t,
                label = "余额",
                value = balance.ifBlank { "—" },
                modifier = Modifier.weight(1f),
            )
            SrunKpi(
                t = t,
                label = "在线设备",
                value = "${devices.size}",
                unit = "台",
                modifier = Modifier.weight(1f),
            )
            SrunKpi(
                t = t,
                label = "套餐",
                value = "${products.size}",
                unit = "个",
                modifier = Modifier.weight(1f),
            )
        }

        if (!p?.macAuth.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            SrunHairline(t)
            Spacer(Modifier.height(8.dp))
            Text("无感知认证：${p.macAuth}", fontSize = 11.sp, color = t.inkSoft)
        }
    }
}

/** 一枚大数：标签小而淡，数值大而重 —— 层级靠尺寸与墨色差，不靠装饰 */
@Composable
private fun SrunKpi(
    t: cn.dkarbon.enroute.ui.theme.InkTokenSet,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    unit: String = "",
) {
    Column(modifier) {
        Text(label, fontSize = 10.sp, color = t.inkFaint)
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                value,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = NumericFont,
                color = t.ink,
            )
            if (unit.isNotBlank()) {
                Spacer(Modifier.width(2.dp))
                Text(unit, fontSize = 10.sp, color = t.inkFaint, modifier = Modifier.padding(bottom = 2.dp))
            }
        }
    }
}

@Composable
private fun SrunDeviceRow(
    t: cn.dkarbon.enroute.ui.theme.InkTokenSet,
    d: cn.dkarbon.enroute.data.srun.SrunOnlineDevice,
    onOfflineOne: () -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val cb = androidx.compose.ui.platform.LocalClipboardManager.current
    fun copy(label: String, v: String) {
        if (v.isBlank()) return
        cb.setText(androidx.compose.ui.text.AnnotatedString(v))
        cn.dkarbon.enroute.data.DebugLog.ui("复制网费地址", "$label=$v")
        android.widget.Toast.makeText(ctx, "已复制 $label", android.widget.Toast.LENGTH_SHORT).show()
    }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // IPv4 是这一行的主数据：放大加粗
            Text(
                d.ipv4.ifBlank { "—" },
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = NumericFont,
                color = t.ink,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(enabled = d.ipv4.isNotBlank()) { copy("IPv4", d.ipv4) }
                    .padding(horizontal = 2.dp, vertical = 1.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(d.duration, fontSize = 11.sp, color = t.inkSoft)
            Spacer(Modifier.weight(1f))
            if (d.balance.isNotBlank()) {
                Text("余额 ${d.balance}", fontSize = 11.sp, fontFamily = NumericFont, color = t.inkSoft)
            }
        }
        if (d.ipv6.isNotBlank()) {
            Spacer(Modifier.height(1.dp))
            // IPv6 是长地址，主数据是 IPv4 —— 这一行整体降到最淡一档
            Text(
                d.ipv6,
                fontSize = 9.5.sp,
                fontFamily = NumericFont,
                color = t.inkFaint,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { copy("IPv6", d.ipv6) }
                    .padding(horizontal = 2.dp, vertical = 1.dp),
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            listOf(d.productName, d.username).filter { it.isNotBlank() }.joinToString(" · "),
            fontSize = 11.sp,
            color = t.inkSoft,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (d.mac.isNotBlank()) {
            // MAC 也可复制 —— 绑定 / 报修时要用
            Text(
                d.mac,
                fontSize = 9.5.sp,
                fontFamily = NumericFont,
                color = t.inkFaint,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { copy("MAC", d.mac) }
                    .padding(horizontal = 2.dp, vertical = 1.dp),
            )
        }
        Spacer(Modifier.height(1.dp))
        Text("上线 ${d.onlineAt}", fontSize = 10.sp, fontFamily = NumericFont, color = t.inkFaint)
        SrunHairline(t)
    }
}

@Composable
private fun SrunProductRow(
    t: cn.dkarbon.enroute.ui.theme.InkTokenSet,
    p: cn.dkarbon.enroute.data.srun.SrunProduct,
    onChange: () -> Unit,
    onDisable: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
        Text(
            p.name.ifBlank { "—" },
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = t.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            "余额 ${p.balance.ifBlank { "—" }} · 已用 ${p.duration.ifBlank { "—" }} · 使用 ${p.usedTimes.ifBlank { "—" }} 次 · 结算 ${p.settleDate.ifBlank { "—" }}",
            fontSize = 10.5.sp,
            color = t.inkSoft,
        )
        if (p.id.isNotBlank()) {
            Spacer(Modifier.height(1.dp))
            Text("产品 ID ${p.id}", fontSize = 9.5.sp, fontFamily = NumericFont, color = t.inkFaint)
        }
        if (p.packs.isNotEmpty()) {
            Spacer(Modifier.height(5.dp))
            p.packs.forEach { pack ->
                Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(pack.name, fontSize = 10.5.sp, color = t.inkSoft, modifier = Modifier.weight(1f))
                        Text(
                            "${pack.remain.ifBlank { "—" }} · 至 ${pack.expireAt.ifBlank { "—" }}",
                            fontSize = 10.sp,
                            fontFamily = NumericFont,
                            color = t.inkFaint,
                        )
                    }
                    // 统计：总流量 / 可用流量 / 百分比
                    val stat = listOf(
                        pack.totalFlow.takeIf { it.isNotBlank() }?.let { "总 $it" } ?: "",
                        pack.usableFlow.takeIf { it.isNotBlank() }?.let { "可用 $it" } ?: "",
                        pack.percent,
                    ).filter { it.isNotBlank() }.joinToString(" · ")
                    if (stat.isNotBlank()) {
                        Text(stat, fontSize = 9.5.sp, fontFamily = NumericFont, color = t.inkFaint)
                    }
                }
            }
        }
        // 两个写操作入口：都要走双步确认。做成带描边的小按钮，危险动作不能只靠红字提示
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SrunMiniAction("设为当前套餐", t.brick, t, onChange)
            Spacer(Modifier.width(10.dp))
            SrunMiniAction("禁用", t.brick, t, onDisable)
        }
        SrunHairline(t)
    }
}

/** 带描边的小号动作按钮：危险动作不能只靠红字区分 —— 形状也要读得出来 */
@Composable
private fun SrunMiniAction(
    label: String,
    color: Color,
    t: cn.dkarbon.enroute.ui.theme.InkTokenSet,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .heightIn(min = 34.dp)
            .clip(RoundedCornerShape(6.dp))
            .border(1.dp, color.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 11.sp, color = color)
    }
}

@Composable
private fun SrunSettleRow(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, r: SrunSettlement) {
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                r.totalFlow.ifBlank { "—" },
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = NumericFont,
                color = t.ink,
            )
            Spacer(Modifier.width(8.dp))
            Text(r.duration, fontSize = 11.sp, color = t.inkSoft)
            Spacer(Modifier.weight(1f))
            Text(r.settleAt, fontSize = 10.5.sp, fontFamily = NumericFont, color = t.inkSoft)
        }
        Spacer(Modifier.height(2.dp))
        Text(
            listOf(r.product, r.settleType).filter { it.isNotBlank() }.joinToString(" · "),
            fontSize = 11.sp,
            color = t.inkSoft,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // 费用与实时费用：0.00 也要显示（这是真实数据，不是缺失）
        Spacer(Modifier.height(1.dp))
        Text(
            listOf(
                r.fee.takeIf { it.isNotBlank() }?.let { "费用 $it" } ?: "",
                r.realtimeFee.takeIf { it.isNotBlank() }?.let { "实时 $it" } ?: "",
                r.pack.takeIf { it.isNotBlank() }?.let { "套餐 $it" } ?: "",
            ).filter { it.isNotEmpty() }.joinToString(" · "),
            fontSize = 10.sp,
            fontFamily = NumericFont,
            color = t.inkFaint,
        )
        SrunHairline(t)
    }
}

@Composable
private fun SrunDetailRow(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, r: SrunDetailLog) {
    Column(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                r.startAt,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = NumericFont,
                color = t.ink,
            )
            Spacer(Modifier.weight(1f))
            Text(r.duration.ifBlank { "—" }, fontSize = 11.sp, color = t.inkSoft)
        }
        Spacer(Modifier.height(2.dp))
        Text(
            listOf(
                r.ipv4.ifBlank { "" },
                r.os.ifBlank { "" },
                r.productName.ifBlank { "" },
            ).filter { it.isNotEmpty() }.joinToString(" · "),
            fontSize = 10.5.sp,
            color = t.inkSoft,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // 补齐：MAC / IPv6 / NAS / 计费模式 / 余额 / 运营商账号
        Spacer(Modifier.height(1.dp))
        Text(
            listOf(
                r.mac.takeIf { it.isNotBlank() } ?: "",
                r.nasIp.takeIf { it.isNotBlank() }?.let { "NAS $it" } ?: "",
                r.chargeMode.takeIf { it.isNotBlank() } ?: "",
                r.balance.takeIf { it.isNotBlank() }?.let { "余额 $it" } ?: "",
                r.carrierAccount.takeIf { it.isNotBlank() }?.let { "运营商 $it" } ?: "",
            ).filter { it.isNotBlank() }.joinToString(" · "),
            fontSize = 9.5.sp,
            fontFamily = NumericFont,
            color = t.inkFaint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (r.ipv6.isNotBlank()) {
            Text(r.ipv6, fontSize = 9.sp, fontFamily = NumericFont, color = t.inkFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (r.isOpenEnded) {
            Text("下线时间未记录", fontSize = 10.sp, color = t.inkFaint)
        }
        SrunHairline(t)
    }
}

@Composable
private fun SrunPayRow(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, r: SrunPayment) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            r.amount.ifBlank { "—" },
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = NumericFont,
            color = t.ink,
            modifier = Modifier.width(74.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(r.payType.ifBlank { "—" }, fontSize = 12.sp, color = t.inkSoft)
            Text(
                listOf(
                    r.method.takeIf { it.isNotBlank() } ?: "",
                    r.admin.takeIf { it.isNotBlank() }?.let { "· $it" } ?: "",
                ).filter { it.isNotBlank() }.joinToString(" "),
                fontSize = 10.sp,
                color = t.inkFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // 产品与套餐：深澜常给 `--`，解析后是空串
            val extra = listOf(
                r.product.takeIf { it.isNotBlank() } ?: "",
                r.pack.takeIf { it.isNotBlank() }?.let { "套餐 $it" } ?: "",
            ).filter { it.isNotBlank() }.joinToString(" · ")
            if (extra.isNotBlank()) Text(extra, fontSize = 10.sp, color = t.inkSoft)
        }
        Text(r.paidAt, fontSize = 10.5.sp, fontFamily = NumericFont, color = t.inkSoft)
    }
}

@Composable
private fun SrunAuthRow(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, r: cn.dkarbon.enroute.data.srun.SrunAuthLog) {
    Column(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 失败原因才是这一行的主数据
            Text(r.error.ifBlank { "—" }, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.ink, modifier = Modifier.weight(1f))
            Text(r.at, fontSize = 10.5.sp, fontFamily = NumericFont, color = t.inkSoft)
        }
        Spacer(Modifier.height(2.dp))
        Text(
            listOf(r.ipv4, r.mac, r.username).filter { it.isNotBlank() }.joinToString(" · "),
            fontSize = 10.5.sp,
            fontFamily = NumericFont,
            color = t.inkSoft,
        )
        SrunHairline(t)
    }
}

@Composable
private fun SrunChangeRow(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, r: cn.dkarbon.enroute.data.srun.SrunProductChange) {
    Column(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
        Text(
            "${r.from.ifBlank { "—" }} → ${r.to.ifBlank { "—" }}",
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = t.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            listOf(
                r.status.takeIf { it.isNotBlank() } ?: "",
                r.appliedAt.takeIf { it.isNotBlank() }?.let { "申请 $it" } ?: "",
                r.changedAt.takeIf { it.isNotBlank() }?.let { "转移 $it" } ?: "",
            ).filter { it.isNotBlank() }.joinToString(" · "),
            fontSize = 10.5.sp,
            fontFamily = NumericFont,
            color = t.inkSoft,
        )
        SrunHairline(t)
    }
}

@Composable
private fun SrunCarrierRow(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, r: cn.dkarbon.enroute.data.srun.SrunCarrier) {
    Column(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
        Text(
            r.product.ifBlank { "—" },
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = t.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            listOf(
                r.account.takeIf { it.isNotBlank() } ?: "未绑定",
                r.onlineState.takeIf { it.isNotBlank() } ?: "",
                r.boundAccount.takeIf { it.isNotBlank() } ?: "",
            ).filter { it.isNotBlank() }.joinToString(" · "),
            fontSize = 10.sp,
            color = t.inkFaint,
        )
        SrunHairline(t)
    }
}

@Composable
private fun SrunMacBindRow(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, r: cn.dkarbon.enroute.data.srun.SrunMacBind) {
    Column(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
        Text(
            r.mac.ifBlank { "—" },
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = NumericFont,
            color = t.ink,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            listOf(r.systemName, r.note, r.at).filter { it.isNotBlank() }.joinToString(" · "),
            fontSize = 10.5.sp,
            color = t.inkSoft,
        )
        SrunHairline(t)
    }
}

@Composable
private fun SrunMacAuthRow(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, r: cn.dkarbon.enroute.data.srun.SrunMacAuth) {
    Column(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
        Text(
            r.mac.ifBlank { "—" },
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = NumericFont,
            color = t.ink,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            listOf(
                r.note.takeIf { it.isNotBlank() } ?: "",
                r.expireAt.takeIf { it.isNotBlank() }?.let { "至 $it" } ?: "",
                r.at.takeIf { it.isNotBlank() } ?: "",
                r.locked.takeIf { it.isNotBlank() }?.let { "锁定 $it" } ?: "",
            ).filter { it.isNotBlank() }.joinToString(" · "),
            fontSize = 10.5.sp,
            color = t.inkSoft,
        )
        SrunHairline(t)
    }
}

@Composable
private fun SrunHairline(t: cn.dkarbon.enroute.ui.theme.InkTokenSet) {
    Box(Modifier.fillMaxWidth().height(Stroke.hairline).background(t.rule.copy(alpha = 0.5f)))
}

@Composable
private fun SrunEmpty(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, text: String) {
    Text(
        text,
        fontSize = 12.5.sp,
        color = t.inkSoft,
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
    )
}

@Composable
private fun SrunProblem(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, msg: String, onRetry: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(Space.l)) {
        Text(msg, fontSize = 12.5.sp, lineHeight = 18.sp, color = t.brick)
        Spacer(Modifier.height(12.dp))
        SrunPrimaryButton("重试", enabled = true, t = t, onClick = onRetry)
    }
}

/**
 * 本机只读缓存快照（对齐原型 `srunCacheHtml`）：
 * 登录时只在「概览」底部显示「本机缓存」，退出后显示在登录卡下方「上次登录缓存」。
 */
@Composable
private fun SrunSnapshotSection(
    t: cn.dkarbon.enroute.ui.theme.InkTokenSet,
    snap: SrunSnapshot?,
    loggedIn: Boolean,
) {
    if (snap == null) {
        if (!loggedIn) {
            Text(
                "登录成功后，这里会保留一份余额、流量与套餐快照。",
                fontSize = 11.5.sp,
                lineHeight = 18.sp,
                color = t.inkFaint,
                modifier = Modifier
                    .padding(horizontal = Space.l)
                    .padding(top = 14.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(t.card)
                    .border(1.dp, t.rule.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            )
        }
        return
    }

    val timeText = remember(snap.fetchedAt) {
        runCatching {
            java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(snap.fetchedAt))
        }.getOrDefault("")
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.l).padding(top = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (loggedIn) "本机缓存" else "上次登录缓存",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = t.ink,
            )
            Spacer(Modifier.weight(1f))
            Text(
                if (loggedIn) "登录时写入 · $timeText" else "$timeText · 只读快照",
                fontSize = 10.5.sp,
                color = t.inkFaint,
            )
        }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(13.dp))
                .background(t.card)
                .border(1.dp, t.rule.copy(alpha = 0.45f), RoundedCornerShape(13.dp))
                .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(5.dp).clip(RoundedCornerShape(3.dp)).background(t.olive))
                Spacer(Modifier.width(5.dp))
                Text(
                    if (loggedIn) "已同步到本机" else "退出后仍可查看",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = t.olive,
                )
                Spacer(Modifier.weight(1f))
                Text(timeText, fontSize = 10.sp, color = t.inkFaint, fontFamily = NumericFont)
            }
            Spacer(Modifier.height(7.dp))
            if (snap.balance.isNotBlank()) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("¥", fontSize = 13.sp, color = t.ink.copy(alpha = 0.7f), fontFamily = NumericFont)
                    Spacer(Modifier.width(2.dp))
                    Text(
                        snap.balance,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = NumericFont,
                        color = t.ink,
                    )
                }
            } else {
                Text("余额暂缺", fontSize = 16.sp, color = t.inkFaint)
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(t.rule.copy(alpha = 0.4f)))
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth()) {
                SnapCell("最近结算流量", snap.usedFlow.ifBlank { "—" }, Modifier.weight(1f), t)
                SnapCell("套餐剩余", snap.remainFlow.ifBlank { "—" }, Modifier.weight(1f), t)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth()) {
                SnapCell("在线设备", "${snap.deviceCount} 台", Modifier.weight(1f), t)
                SnapCell("结算日期", snap.settleDate.ifBlank { "—" }, Modifier.weight(1f), t)
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(t.rule.copy(alpha = 0.4f)))
            Spacer(Modifier.height(8.dp))
            Text(
                (listOf(snap.plan, snap.status).filter { it.isNotBlank() }.joinToString(" · ")
                    .takeIf { it.isNotBlank() }?.plus("\n") ?: "") +
                    "缓存为上次登录时取到的数据；重新登录后会重新同步并覆盖。",
                fontSize = 10.5.sp,
                lineHeight = 16.sp,
                color = t.inkFaint,
            )
        }
    }
}

@Composable
private fun SnapCell(
    label: String,
    value: String,
    modifier: Modifier,
    t: cn.dkarbon.enroute.ui.theme.InkTokenSet,
) {
    Column(modifier) {
        Text(label, fontSize = 10.sp, color = t.inkFaint)
        Spacer(Modifier.height(2.dp))
        Text(value, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = t.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ── 工具 ────────────────────────────────────────────────

/** 「数据取自 12 分钟前」。会话只活半小时，这个必须精确到分钟。 */
private fun srunAge(fetchedAt: Long): String {
    if (fetchedAt <= 0L) return ""
    val min = (System.currentTimeMillis() - fetchedAt) / 60000L
    return when {
        min < 1 -> "刚刚取回"
        min < 60 -> "$min 分钟前"
        else -> "${min / 60} 小时前"
    }
}
