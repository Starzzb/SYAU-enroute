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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import cn.dkarbon.enroute.ui.AppState
import cn.dkarbon.enroute.ui.TimetableViewModel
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

    // 进页面就试一次：已登录则抓数据；没登录则取验证码准备登录
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (ui.srunLoggedIn && ui.srunHome == null) {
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

        when {
            // 没登录 → 登录表单
            !ui.srunLoggedIn -> SrunLoginCard(
                t = t,
                captcha = ui.srunCaptcha,
                busy = ui.srunLoggingIn,
                msg = ui.srunLoginMsg,
                onSubmit = { u, p, c -> vm.srunLogin(u, p, c) },
                onRefreshCaptcha = vm::srunRefreshCaptcha,
            )

            // 登录了但一页都没拿到
            ui.srunHome == null && ui.srunSettlements.isEmpty() && ui.srunMsg.isNotBlank() ->
                SrunProblem(t = t, msg = ui.srunMsg, onRetry = vm::srunRefreshAll)

            else -> SrunBody(ui = ui, t = t)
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
                fontSize = 11.5.sp,
                color = t.inkFaint,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            if (loggedIn) {
                SrunTextButton("刷新", enabled = !loading, color = t.primary, onClick = onRefresh)
                SrunTextButton("退出", enabled = !loading, color = t.inkFaint, onClick = onForget)
            }
        }
        Box(Modifier.fillMaxWidth().height(Stroke.hairline).background(t.inkFaint))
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
    onSubmit: (String, String, String) -> Unit,
    onRefreshCaptcha: () -> Unit,
) {
    var user by rememberSaveable { mutableStateOf("") }
    var pass by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = Space.l)
            .padding(top = Space.l),
    ) {
        Text(
            "用校园网账号登录",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = t.ink,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "学号和密码跟教务系统是同一套。",
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = t.inkFaint,
        )
        Spacer(Modifier.height(18.dp))

        SrunField(t, "学号", user, singleLine = true, keyboard = KeyboardType.Number) { user = it }
        Spacer(Modifier.height(12.dp))
        SrunField(t, "密码", pass, singleLine = true, keyboard = KeyboardType.Password, password = true) { pass = it }
        Spacer(Modifier.height(12.dp))

        // 验证码：输入框 + 图片并排，点图片换一张
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                SrunField(t, "验证码", code, singleLine = true, keyboard = KeyboardType.Number) { code = it }
            }
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier
                    .size(width = 96.dp, height = 40.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(t.cardAlt)
                    .border(1.dp, t.outline.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                    .clickable(enabled = !busy, onClick = onRefreshCaptcha),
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

        if (msg.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(msg, fontSize = 11.5.sp, lineHeight = 17.sp, color = t.brick)
        }

        Spacer(Modifier.height(20.dp))
        SrunPrimaryButton(
            label = if (busy) "登录中…" else "登录",
            enabled = !busy && user.isNotBlank() && pass.isNotBlank() && code.isNotBlank(),
            t = t,
        ) { onSubmit(user, pass, code) }

        Spacer(Modifier.height(24.dp))
        Text(
            "只读取数据，不会替你改套餐、下线设备或扣费。",
            fontSize = 10.5.sp,
            lineHeight = 15.sp,
            color = t.inkFaint,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "需要校园网。校外连不上 a.syau.edu.cn:8800。",
            fontSize = 10.5.sp,
            lineHeight = 15.sp,
            color = t.inkFaint,
        )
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
            .border(1.dp, t.outline.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 14.dp),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) {
                    Text(placeholder, fontSize = 14.sp, color = t.inkFaint)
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
            color = if (enabled) (if (t.isDark) Color(0xFF141A17) else Color.White) else t.inkFaint,
        )
    }
}

// ── 数据区 ──────────────────────────────────────────────

private enum class SrunTab(val label: String) {
    Overview("概览"),
    Flow("流量"),
    Devices("明细"),
    Pay("缴费"),
}

@Composable
private fun SrunBody(ui: AppState, t: cn.dkarbon.enroute.ui.theme.InkTokenSet) {
    var tab by rememberSaveable { mutableStateOf(SrunTab.Overview) }

    Column(Modifier.fillMaxSize()) {
        LazyRow(
            Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(SrunTab.entries.toList()) { v ->
                SrunSeg(t, v.label, tab == v) { tab = v }
            }
        }
        if (ui.srunMsg.isNotBlank()) {
            Text(
                ui.srunMsg,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = t.brick,
                modifier = Modifier.padding(horizontal = Space.l, vertical = 4.dp),
            )
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.l, end = Space.l, bottom = 32.dp),
        ) {
            when (tab) {
                SrunTab.Overview -> {
                    item("who") { SrunWhoCard(ui, t) }
                    item("online") { SrunSectionTitle(t, "在线设备", "${ui.srunHome?.devices?.size ?: 0} 台") }
                    items(ui.srunHome?.devices.orEmpty()) { d ->
                        SrunDeviceRow(t, d)
                    }
                    item("prod") { SrunSectionTitle(t, "套餐", "${ui.srunHome?.products?.size ?: 0} 个") }
                    items(ui.srunHome?.products.orEmpty()) { p ->
                        SrunProductRow(t, p)
                    }
                }
                SrunTab.Flow -> {
                    item("flowhead") {
                        SrunSectionTitle(
                            t,
                            "结算周期流量",
                            if (ui.srunSettleTotal >= 0) "共 ${ui.srunSettleTotal} 条" else "",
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
                            if (ui.srunDetailTotal >= 0) "共 ${ui.srunDetailTotal} 条" else "",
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
            }
        }
    }
}

@Composable
private fun SrunSeg(
    t: cn.dkarbon.enroute.ui.theme.InkTokenSet,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .heightIn(min = 36.dp)
            .clip(RoundedCornerShape(50))
            .background(if (selected) t.primary else t.cardAlt)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = if (selected) (if (t.isDark) Color(0xFF141A17) else Color.White) else t.inkSoft,
        )
    }
}

@Composable
private fun SrunSectionTitle(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, title: String, right: String) {
    Row(
        Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = t.ink)
        Spacer(Modifier.weight(1f))
        if (right.isNotBlank()) {
            Text(right, fontSize = 10.5.sp, fontFamily = NumericFont, color = t.inkFaint)
        }
    }
}

@Composable
private fun SrunWhoCard(ui: AppState, t: cn.dkarbon.enroute.ui.theme.InkTokenSet) {
    val p = ui.srunHome?.profile
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(t.card)
            .border(1.dp, t.outline.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
            .padding(14.dp),
    ) {
        Text(
            p?.name.orEmpty().ifBlank { "—" },
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = t.ink,
        )
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p?.username.orEmpty().ifBlank { "—" }, fontSize = 12.sp, fontFamily = NumericFont, color = t.inkSoft)
            Spacer(Modifier.width(10.dp))
            Text(p?.status.orEmpty().ifBlank { "—" }, fontSize = 11.sp, color = t.inkFaint)
        }
        if (!p?.macAuth.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text("无感知认证：${p.macAuth}", fontSize = 11.sp, color = t.inkFaint)
        }
    }
}

@Composable
private fun SrunDeviceRow(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, d: cn.dkarbon.enroute.data.srun.SrunOnlineDevice) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(d.ipv4.ifBlank { "—" }, fontSize = 13.sp, fontFamily = NumericFont, color = t.ink)
            Spacer(Modifier.width(8.dp))
            Text(d.duration, fontSize = 10.5.sp, color = t.inkFaint)
        }
        Spacer(Modifier.height(2.dp))
        Text(
            listOf(d.productName, d.mac).filter { it.isNotBlank() }.joinToString(" · "),
            fontSize = 10.5.sp,
            color = t.inkFaint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(1.dp))
        Text("上线 ${d.onlineAt}", fontSize = 10.sp, fontFamily = NumericFont, color = t.inkFaint)
        SrunHairline(t)
    }
}

@Composable
private fun SrunProductRow(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, p: cn.dkarbon.enroute.data.srun.SrunProduct) {
    Column(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
        Text(p.name.ifBlank { "—" }, fontSize = 13.sp, color = t.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(3.dp))
        Text(
            "余额 ${p.balance.ifBlank { "—" }} · 已用 ${p.duration.ifBlank { "—" }} · 结算 ${p.settleDate.ifBlank { "—" }}",
            fontSize = 10.5.sp,
            color = t.inkFaint,
        )
        if (p.packs.isNotEmpty()) {
            Spacer(Modifier.height(5.dp))
            p.packs.forEach { pack ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(pack.name, fontSize = 10.5.sp, color = t.inkSoft, modifier = Modifier.weight(1f))
                    Text(
                        "${pack.remain.ifBlank { "—" }} · 至 ${pack.expireAt.ifBlank { "—" }}",
                        fontSize = 10.sp,
                        fontFamily = NumericFont,
                        color = t.inkFaint,
                    )
                }
            }
        }
        SrunHairline(t)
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
            Text(r.duration, fontSize = 11.sp, color = t.inkFaint)
            Spacer(Modifier.weight(1f))
            Text(r.settleAt, fontSize = 10.5.sp, fontFamily = NumericFont, color = t.inkFaint)
        }
        Spacer(Modifier.height(2.dp))
        Text(
            listOf(r.product, r.settleType).filter { it.isNotBlank() }.joinToString(" · "),
            fontSize = 10.5.sp,
            color = t.inkSoft,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        SrunHairline(t)
    }
}

@Composable
private fun SrunDetailRow(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, r: SrunDetailLog) {
    Column(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(r.startAt, fontSize = 11.5.sp, fontFamily = NumericFont, color = t.ink)
            Spacer(Modifier.weight(1f))
            Text(r.duration.ifBlank { "—" }, fontSize = 10.5.sp, color = t.inkFaint)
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
        if (r.isOpenEnded) {
            Spacer(Modifier.height(1.dp))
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
            fontSize = 15.sp,
            fontFamily = NumericFont,
            color = t.ink,
            modifier = Modifier.width(70.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(r.payType.ifBlank { "—" }, fontSize = 11.5.sp, color = t.inkSoft)
            Text(r.method.ifBlank { "—" }, fontSize = 10.sp, color = t.inkFaint)
        }
        Text(r.paidAt, fontSize = 10.5.sp, fontFamily = NumericFont, color = t.inkFaint)
    }
}

@Composable
private fun SrunHairline(t: cn.dkarbon.enroute.ui.theme.InkTokenSet) {
    Box(Modifier.fillMaxWidth().height(Stroke.hairline).background(t.rule.copy(alpha = 0.3f)))
}

@Composable
private fun SrunEmpty(t: cn.dkarbon.enroute.ui.theme.InkTokenSet, text: String) {
    Text(
        text,
        fontSize = 12.sp,
        color = t.inkFaint,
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
