package cn.dkarbon.enroute.ui.user

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.ui.theme.InkTokens

/** 根页一行：标题 + 可选的行尾徽标；徽标只放真实状态（见 [MyPageModel]）。 */
data class DeskAction(
    val title: String,
    val badge: String = "",
    val onClick: () -> Unit,
)

/**
 * 无外框的题签分组：小号字距题签 + 一条拉到右侧的细线 + 行。
 * 根页不用整盒描边，分组只靠这条题签线呼吸。
 */
@Composable
fun DeskGroup(title: String, rows: List<DeskAction>) {
    val t = InkTokens.current
    Column(Modifier.fillMaxWidth().padding(top = 11.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp).padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                color = t.inkSoft,
                fontSize = 11.2.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.2.em,
                maxLines = 1,
            )
            Spacer(Modifier.size(12.dp))
            Box(
                Modifier
                    .weight(1f)
                    .height(1.dp)
                    .background(t.rule.copy(alpha = 0.28f)),
            )
        }
        rows.forEachIndexed { index, row ->
            if (index > 0) InsetRule()
            DeskRow(row)
        }
    }
}

@Composable
private fun InsetRule() {
    val t = InkTokens.current
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 3.dp)
            .height(1.dp)
            .background(t.rule.copy(alpha = 0.25f)),
    )
}

@Composable
private fun DeskRow(row: DeskAction) {
    val t = InkTokens.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(47.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (pressed) t.cardAlt else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, onClick = row.onClick)
            .padding(start = 3.dp, end = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = row.title,
            color = t.ink,
            fontSize = 14.6.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.025.em,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (row.badge.isNotBlank()) {
            Spacer(Modifier.size(8.dp))
            Text(
                text = row.badge,
                color = t.inkFaint,
                fontSize = 11.2.sp,
                letterSpacing = 0.02.em,
                maxLines = 1,
            )
        }
        Spacer(Modifier.size(6.dp))
        Icon(
            imageVector = DeskGlyphs.ChevronRight,
            contentDescription = null,
            tint = t.inkFaint,
            modifier = Modifier.size(14.dp),
        )
    }
}

/**
 * 「课表与教学」的唯一索引行：全页唯一一看就知道「后面还有一层」的行。
 * 上下两条通栏线把它从前后题签里拎出来，右端用叠纸而不是尖角说「里面是一叠东西」。
 */
@Composable
fun DeskIndexRow(title: String, onClick: () -> Unit) {
    val t = InkTokens.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val line = t.outline.copy(alpha = if (t.isDark) 0.5f else 0.42f)
    Spacer(Modifier.height(10.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(line))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .background(if (pressed) t.brick.copy(alpha = 0.10f) else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(start = 4.dp, end = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = t.ink,
            fontFamily = DeskSerifFont,
            fontSize = 16.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.06.em,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = DeskGlyphs.Stack,
            contentDescription = null,
            tint = t.inkSoft,
            modifier = Modifier.size(width = 27.dp, height = 23.dp),
        )
        Spacer(Modifier.size(10.dp))
        Icon(
            imageVector = DeskGlyphs.ChevronRight,
            contentDescription = null,
            tint = t.inkFaint,
            modifier = Modifier.size(14.dp),
        )
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(line))
}
