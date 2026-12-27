package cn.dkarbon.enroute.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.data.map.MapDataset
import cn.dkarbon.enroute.data.map.MapDatasetClient
import cn.dkarbon.enroute.data.map.MapUploader
import cn.dkarbon.enroute.ui.TimetableViewModel
import cn.dkarbon.enroute.ui.AppState
import cn.dkarbon.enroute.ui.theme.Form
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.Space
import kotlinx.coroutines.launch

/**
 * 设置页「参与共建」区块（票 13 阶段 B）。
 *
 * ## 2026-11-16 简化：一次同意，之后直接上云
 * 旧流程在每次导出/上传前都再确认一遍（首次弹窗 + 预览 + shouldSend 多重闸门），
 * 主人真机反馈「服务共建过于谨慎」。现在：
 * - 开关**常驻**：开 → 弹一次同意说明（如实列出会传学号）；关 → 一行状态。
 * - 之后点「导出标注」＝本地导出 + 直接上传，这里不再重复问。
 * - 另提供「拉取最新标注」入口（按需，不自动拉）。
 */
@Composable
internal fun ContributeSection(ui: AppState, vm: TimetableViewModel) {
    val t = InkTokens.current
    val ctx = LocalContext.current
    val uploader = remember { MapUploader(ctx) }
    val datasetClient = remember { MapDatasetClient(ctx) }
    val scope = rememberCoroutineScope()

    var enabled by remember { mutableStateOf(uploader.isEnabled()) }
    var confirmEnable by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf(uploader.lastMessage()) }
    var anonKey by remember { mutableStateOf(uploader.anonymousKey()) }
    var pulling by remember { mutableStateOf(false) }
    var pullNote by remember { mutableStateOf("") }

    val mapVersion = ui.mapPackage?.manifest?.version.orEmpty()
    val sid = ui.profile.studentNo
    val hasName = ui.profile.name.isNotBlank()

    // 退避重试只在**进设置页**时触发；队列只会在「导出标注」时被填充，不会偷偷传新东西
    LaunchedEffect(enabled, mapVersion) {
        if (enabled && mapVersion.isNotBlank()) {
            uploader.uploadAsync(mapVersion, sid = sid, hasName = hasName)
            uploader.lastMessage().takeIf { it.isNotBlank() }?.let { status = it }
        }
    }

    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "参与共建",
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                    color = t.ink,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    if (enabled) "已开启 · 上传本地标注，审核通过后全员共享"
                    else "未开启 · 导出标注只存本地，不上传",
                    fontSize = 11.1.sp,
                    lineHeight = 16.sp,
                    color = t.inkFaint,
                )
            }
            PaperSwitch(
                checked = enabled,
                onCheckedChange = { on ->
                    if (!on) {
                        enabled = false
                        uploader.setEnabled(false)
                        status = "已关闭：不会再上传任何内容"
                    } else {
                        confirmEnable = true   // 每次开启都先看一遍「会传什么」（一次同意，含学号）
                    }
                },
            )
        }

        if (status.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(status, fontSize = 11.5.sp, lineHeight = 19.sp, color = t.inkSoft)
        }

        // ── 按需拉取最新标注（2026-11-16）：不自动，点了才拉 ──
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "共享标注数据",
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                    color = t.ink,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    pullNote.ifBlank { "上传本地差异并拉取全员已审标注" },
                    fontSize = 11.1.sp,
                    lineHeight = 16.sp,
                    color = t.inkFaint,
                )
            }
            SmallPill(
                text = if (pulling) "拉取中…" else "拉取最新标注",
                enabled = !pulling && mapVersion.isNotBlank(),
                onClick = {
                    pulling = true
                    pullNote = ""
                    scope.launch {
                        pullNote = vm.syncAndUploadMapAnnotations()
                        pulling = false
                    }
                },
            )
        }

        // 匿名身份管理（保留：重置身份与历史脱钩）
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "匿名身份 ${anonKey.take(13)}…",
                fontSize = 10.5.sp,
                lineHeight = 17.sp,
                fontFamily = cn.dkarbon.enroute.ui.theme.NumericFont,
                color = t.inkFaint,
                modifier = Modifier.weight(1f),
            )
            PaperButton(
                text = "重置",
                color = t.inkSoft,
                onClick = {
                    anonKey = uploader.resetAnonymousKey()
                    uploader.clearQueue()
                    status = "已重置身份：待传队列已清空、后续换用全新贡献代号独立归档（不并入原档案；本机已填标注保留）"
                },
            )
        }
    }

    if (confirmEnable) {
        MapContributeConsentDialog(
            onDismiss = { confirmEnable = false },
            onConfirm = {
                confirmEnable = false
                enabled = true
                status = "已开启：正在上传本地标注并拉取共享数据…"
                vm.enableContributeAndSync()
            },
        )
    }
}

/** 小按钮：视觉紧凑，触区 48dp */
@Composable
private fun SmallPill(
    text: String,
    onClick: () -> Unit,
    primary: Boolean = false,
    enabled: Boolean = true,
) {
    val t = InkTokens.current
    PaperButton(
        text = text,
        onClick = onClick,
        color = if (primary) t.primary else null,
        filled = primary,
        enabled = enabled,
    )
}


/**
 * 「参与共建」的开启同意弹窗（票 23 / 2026-11-16 更新）。
 *
 * 为什么单独抽出来：隐私决策点的说明必须**就地**给（AGENTS.md 的例外条款），
 * 而入口有两个 —— 设置页的开关、地图页的「开启共建」按钮。两处必须看到**同一段话**，
 * 否则会出现「一个入口讲清楚了、另一个入口糊里糊涂」。文案只在这里维护一份。
 *
 * 2026-11-16 起这段说明**如实列出会传学号**：这是知情同意的底线，不能省。
 */
@Composable
internal fun MapContributeConsentDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("开启「参与共建」？", fontSize = 15.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "开启后，填好的属性会随「导出标注」一并上报到地图补丁服务，" +
                        "审核通过后其他同学也能看到。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
                Spacer(Modifier.height(8.dp))
                Text("会传这些：", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Text(
                    "· 地块编号（如 f19）\n· 字段名（如 层数）\n· 你填的值\n" +
                        "· 学号（在本机用 RSA 公钥信封加密后发送，网络上是密文；服务器私钥解开后只存密文与贡献代号）\n" +
                        "· 贡献者代号（由学号派生的公开代号，如 #a1b2c3d4e5，用于标注字段由谁贡献，不含明文姓名学号）\n" +
                        "· 姓名可用标记（不传姓名本身）\n" +
                        "· 本地随机串（用于限流与归并，可重置）\n" +
                        "· 机型与系统版本（如 vivo V2301A / Android 16）\n" +
                        "· 应用级设备标识（Android ID；重置身份不会更换）",
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                )
                Spacer(Modifier.height(8.dp))
                Text("不会传这些：", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Text(
                    "· 明文姓名、明文密码、手机号\n" +
                        "· 定位、通讯录、相册、任何文件\n" +
                        "· 课表、成绩、登录凭据\n" +
                        "· 你的专属查询密钥（加密随行，服务器只存哈希）",
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "随时可以在设置里关掉；关掉后一个字节都不会上传。",
                    fontSize = 10.5.sp,
                    color = InkTokens.current.inkFaint,
                )
            }
        },
        shape = androidx.compose.foundation.shape.RoundedCornerShape(17.dp),
        containerColor = InkTokens.current.paper,
        tonalElevation = 0.dp,
        confirmButton = {
            androidx.compose.material3.Button(
                onClick = onConfirm,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
            ) { Text("我了解，开启", fontSize = 13.sp) }
        },
        dismissButton = {
            androidx.compose.material3.OutlinedButton(
                onClick = onDismiss,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                border = null,
                colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                    containerColor = InkTokens.current.key,
                    contentColor = InkTokens.current.ink,
                ),
            ) { Text("先不开", fontSize = 13.sp) }
        },
    )
}
