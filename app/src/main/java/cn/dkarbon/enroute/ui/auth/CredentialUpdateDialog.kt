package cn.dkarbon.enroute.ui.auth

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.ui.TimetableViewModel

/**
 * Explicit, verified replacement of the single local credential used for automatic login.
 * The password exists only in this dialog's transient state and the verification coroutine.
 */
@Composable
fun CredentialUpdateDialog(vm: TimetableViewModel, busy: Boolean, message: String) {
    var account by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val t = cn.dkarbon.enroute.ui.theme.InkTokens.current
    AlertDialog(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(17.dp),
        containerColor = t.paper,
        onDismissRequest = { if (!busy) vm.dismissCredentialUpdate() },
        title = { Text("更新自动登录凭据") },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "填写当前统一身份账号和密码。先向学校认证服务验证，通过后才覆盖本机加密凭据；失败或离线不保存。更新后，教务、图书馆和校园网共用这份新凭据。",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
                Spacer(Modifier.height(8.dp))
                InkLoginField(
                    value = account,
                    onValueChange = { account = it },
                    label = "统一身份账号",
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Next,
                    enabled = !busy,
                )
                Spacer(Modifier.height(12.dp))
                InkLoginField(
                    value = password,
                    onValueChange = { password = it },
                    label = "当前密码",
                    password = true,
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                    enabled = !busy,
                )
                if (message.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(message, fontSize = 11.sp, lineHeight = 16.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && account.isNotBlank() && password.isNotBlank(),
                onClick = { vm.verifyAndSaveCredentials(account, password) },
            ) {
                Text(if (busy) "正在验证…" else "验证并更新")
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = vm::dismissCredentialUpdate) {
                Text("取消")
            }
        },
    )
}
