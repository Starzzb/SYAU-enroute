package cn.dkarbon.enroute.ui.user

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.data.SessionState
import cn.dkarbon.enroute.ui.TimetableViewModel
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.Stroke

/**
 * 登录页（2026-11-10 主人要求：未登录状态点一下就能唤起）。
 *
 * 三条不变的红线：
 *   · 账号密码默认用设备密钥加密存本机，供会话过期时自动续期；用户关闭后不保存。
 *     明文不写日志、不上传，认证只发 pass.syau.edu.cn；本机加密不等于免认证。
 *   · 只在校内网可用（URP 是 10.2.0.47 内网地址）
 *   · 只读：只拉课表/考试/成绩，不调用任何写接口
 *
 * 票 04 起：同一个页面承担「首次登录」和「会话过期后的一键续期」两件事，
 * 靠 [sessionState] 换一句话说清楚 —— 过期时先告诉学生**数据没丢，只是要再登一次**，
 * 免得他以为课表被清空了。
 */
@Composable
fun LoginScreen(
    vm: TimetableViewModel,
    sessionState: SessionState = SessionState.None,
    onDone: () -> Unit,
) {
    val t = InkTokens.current
    var user by rememberSaveable { mutableStateOf("") }
    var pass by rememberSaveable { mutableStateOf("") }
    var busy by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        Text(
            if (sessionState == SessionState.Expired) "续期登录" else "登录教务系统",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = t.ink,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "仅校园网可用 · 学号密码默认加密存本机，可在设置关闭并删除",
            fontSize = 10.5.sp,
            lineHeight = 16.sp,
            color = t.inkFaint,
        )

        if (sessionState == SessionState.Expired) {
            Spacer(Modifier.height(10.dp))
            Text(
                "上次的会话过期了（教务系统那边超时）。课表、成绩都还在本机，再登一次就能继续用。",
                fontSize = 10.5.sp,
                lineHeight = 16.sp,
                color = t.brick,
            )
        }

        Spacer(Modifier.height(20.dp))
        cn.dkarbon.enroute.ui.auth.InkLoginField(
            value = user,
            onValueChange = { user = it },
            label = "学号",
            keyboardType = KeyboardType.Number,
            imeAction = androidx.compose.ui.text.input.ImeAction.Next,
        )
        Spacer(Modifier.height(16.dp))
        cn.dkarbon.enroute.ui.auth.InkLoginField(
            value = pass,
            onValueChange = { pass = it },
            label = "密码",
            password = true,
            keyboardType = KeyboardType.Password,
            imeAction = androidx.compose.ui.text.input.ImeAction.Done,
        )

        Spacer(Modifier.height(20.dp))
        // 硬朗风主按钮：方角 + 实心农械橘。登录期间留在本页，等真实结果回来再决定返回；
        // 以前点一下立刻 onDone，回到课表/我的时异步登录还没写完，界面仍显示未登录。
        val canSubmit = user.isNotBlank() && pass.isNotBlank() && !busy
        Column(
            Modifier
                .fillMaxWidth()
                .background(if (canSubmit) t.primary else t.cardAlt)
                .clickable(enabled = canSubmit) {
                    busy = true
                    error = ""
                    vm.login(user.trim(), pass) { ok, message ->
                        busy = false
                        if (ok) onDone() else error = message.ifBlank { "登录未成功，请稍后重试" }
                    }
                }
                .padding(vertical = 14.dp),
        ) {
            Text(
                if (busy) "正在登录…" else "登录",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = if (canSubmit) {
                    androidx.compose.ui.graphics.Color.White
                } else {
                    t.inkFaint
                },
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        if (error.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(error, fontSize = 11.sp, lineHeight = 16.sp, color = t.brick, modifier = Modifier.fillMaxWidth())
        }

        Spacer(Modifier.height(30.dp))
    }
}
