package cn.dkarbon.enroute.ui.user

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.ui.theme.InkTokens
import java.time.LocalDate
import java.util.Calendar
import java.util.Locale

internal fun fmtHm(minutes: Int): String = String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60)
internal fun fmtDuration(begin: Int, end: Int): String {
    val m = (end - begin).coerceAtLeast(0)
    val h = m / 60
    val r = m % 60
    return when {
        h > 0 && r > 0 -> "${h}小时${r}分"
        h > 0 -> "${h}小时"
        else -> "${r}分钟"
    }
}

/**
 * 「首选 + 备选时段（含各自持续时间）」编辑器。
 * 首选时段由调用方在上方编辑，这里展示其摘要并管理最多 3 个备选时段。
 */
@Composable
internal fun BackupSlotsEditor(ui: LibraryUiState, vm: LibrarySeatsViewModel, compact: Boolean = false) {
    val t = InkTokens.current
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 9.dp)) {
        // 首选行
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(t.key.copy(alpha = 0.7f)).padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("首选", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = t.ink, modifier = Modifier.width(34.dp))
            Text(
                "${ui.date.monthValue}/${ui.date.dayOfMonth} ${fmtHm(ui.beginMinutes)}–${fmtHm(ui.endMinutes)}",
                fontSize = 12.sp, color = t.ink, modifier = Modifier.weight(1f),
            )
            Text(fmtDuration(ui.beginMinutes, ui.endMinutes), fontSize = 10.5.sp, color = t.inkSoft)
        }
        ui.backupSlots.forEachIndexed { idx, slot ->
            val (d, b, e) = slot
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(t.cardAlt).padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("备选${idx + 1}", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = t.inkSoft, modifier = Modifier.width(42.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "${d.monthValue}/${d.dayOfMonth} 改期", fontSize = 11.sp, color = t.ink,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(t.paper).clickable(enabled = !ui.remoteBusy) {
                                val cal = Calendar.getInstance().apply { set(d.year, d.monthValue - 1, d.dayOfMonth) }
                                DatePickerDialog(
                                    context, { _, y, m, day ->
                                        vm.setBackupSlotMinutes(idx, b, e)
                                        // 更新日期通过重新构造：沿用当前起止分钟
                                        vm.setBackupSlotDate(idx, LocalDate.of(y, m + 1, day))
                                    },
                                    cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH),
                                ).show()
                            }.padding(horizontal = 7.dp, vertical = 4.dp),
                        )
                        Text(
                            "${fmtHm(b)}–${fmtHm(e)}", fontSize = 11.sp, color = t.ink,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(t.paper).clickable(enabled = !ui.remoteBusy) {
                                TimePickerDialog(context, { _, h1, m1 ->
                                    TimePickerDialog(context, { _, h2, m2 ->
                                        vm.setBackupSlotMinutes(idx, h1 * 60 + m1, h2 * 60 + m2)
                                    }, (b / 60 + 2).coerceAtMost(23), b % 60, true).show()
                                }, b / 60, b % 60, true).show()
                            }.padding(horizontal = 7.dp, vertical = 4.dp),
                        )
                    }
                    Text("持续 ${fmtDuration(b, e)}", fontSize = 10.sp, color = t.inkFaint)
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    "×", fontSize = 16.sp, color = t.inkFaint,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = !ui.remoteBusy) { vm.removeBackupSlot(idx) }.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        if (ui.backupSlots.size < 3) {
            Text(
                "＋ 添加备选时段（首选抢不到再按顺序试备选）",
                fontSize = 11.sp, color = t.inkSoft,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = !ui.remoteBusy) { vm.addBackupSlot() }.padding(vertical = 7.dp),
            )
        } else {
            Text("已设首选 + 3 个备选，服务器按此顺序依次尝试；每个时段支持放号窗口重试。", fontSize = 10.sp, color = t.inkFaint, lineHeight = 15.sp)
        }
    }
}
