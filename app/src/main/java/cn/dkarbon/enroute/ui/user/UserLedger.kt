package cn.dkarbon.enroute.ui.user

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.ui.theme.InkTokens

/** 列表一行：标题 + 副行徽标（真实状态/计数）；缺数据就留空。 */
data class DeskAction(
    val title: String,
    val badge: String = "",
    val onClick: () -> Unit,
)

/** 常用功能的一枚按钮：图标 + 名称 + 副行 + 右侧 ›。 */
data class DeskTileAction(
    val title: String,
    val icon: ImageVector,
    val badge: String = "",
    val onClick: () -> Unit,
)

/**
 * 「常用」两列功能键（对齐原型 `.grid2` + `.key`）：
 * 12dp 圆角、`--key` 浅底填充无描边、按下变 `--key-press`、行尾 › 小箭头。
 */
@Composable
fun DeskTileGrid(actions: List<DeskTileAction>, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        actions.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { action ->
                    DeskTile(action = action, modifier = Modifier.weight(1f))
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun DeskTile(action: DeskTileAction, modifier: Modifier = Modifier) {
    val t = InkTokens.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 68.dp)
            .clip(shape)
            .background(if (pressed) t.keyPress else t.key, shape)
            .clickable(interactionSource = interaction, indication = null, onClick = action.onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = action.icon,
            contentDescription = null,
            tint = t.brick,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = action.title,
                color = t.ink,
                fontSize = 14.4.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.3.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (action.badge.isNotBlank()) {
                Text(
                    text = action.badge,
                    color = t.inkFaint,
                    fontSize = 10.5.sp,
                    lineHeight = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = DeskGlyphs.ChevronRight,
            contentDescription = null,
            tint = t.inkFaint,
            modifier = Modifier.size(14.dp),
        )
    }
}

/** 分组小标签（原型 `.glabel`：11sp SemiBold inkFaint、字距 1.6、上 20 下 8 左 2）。 */
@Composable
fun DeskGroupLabel(text: String, modifier: Modifier = Modifier) {
    val t = InkTokens.current
    Text(
        text = text,
        color = t.inkFaint,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.6.sp,
        maxLines = 1,
        modifier = modifier.padding(start = 2.dp, top = 20.dp, bottom = 8.dp),
    )
}

/**
 * 教务「本学期教学评估未完成」提示（原型 `.notice`）：
 * 11dp 圆角砖红 7.5% 淡底、无描边无左竖条；只有动作行与右上角 × 可点。
 */
@Composable
fun DeskEvalNotice(
    text: String,
    onOpenEvaluation: () -> Unit,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null,
) {
    val t = InkTokens.current
    val shape = RoundedCornerShape(11.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(shape)
            .background(t.brick.copy(alpha = if (t.isDark) 0.12f else 0.075f), shape),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 13.dp, end = 40.dp, top = 11.dp, bottom = 11.dp),
        ) {
            Text(
                text = text,
                color = t.inkSoft,
                fontSize = 12.2.sp,
                lineHeight = 19.sp,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onOpenEvaluation)
                    .padding(vertical = 3.dp),
            ) {
                Text(
                    text = "去完成教学评估",
                    color = t.brick,
                    fontSize = 12.2.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = DeskGlyphs.ChevronRight,
                    contentDescription = null,
                    tint = t.brick,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
        if (onDismiss != null) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Text("×", color = t.inkFaint, fontSize = 17.sp, lineHeight = 20.sp)
            }
        }
    }
}

/** 「其它」分组：小标签 + 两张 `keywide` 卡（11dp 圆角、key 浅底、无描边、无行间横线）。 */
@Composable
fun DeskMoreList(title: String, rows: List<DeskAction>, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        DeskGroupLabel(title)
        rows.forEachIndexed { i, row ->
            if (i > 0) Spacer(Modifier.height(8.dp))
            DeskRow(row)
        }
    }
}

@Composable
private fun DeskRow(row: DeskAction) {
    val t = InkTokens.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(11.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(shape)
            .background(if (pressed) t.keyPress else t.key, shape)
            .clickable(interactionSource = interaction, indication = null, onClick = row.onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = row.title,
            color = t.ink,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.3.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (row.badge.isNotBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = row.badge,
                color = t.inkFaint,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        Icon(
            imageVector = DeskGlyphs.ChevronRight,
            contentDescription = null,
            tint = t.inkFaint,
            modifier = Modifier.size(14.dp),
        )
    }
}
