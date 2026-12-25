package cn.dkarbon.enroute.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.ui.icons.AppIcons
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont

/**
 * 底部导航（2026-12-24 对齐原型 `.nav` / `.tab`）：
 * - 纸白底平铺、无顶部深边线；
 * - 选中项 `--key` 浅底 14dp 圆角 + 墨色粗体字（无朱点）；
 * - 资讯未读角标用砖红底白字胶囊。
 */
@Composable
fun InkNavBar(
    selected: Int,
    unread: Int = 0,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    val items = listOf(
        NavItem("课表", Icons.Default.DateRange),
        NavItem("资讯", AppIcons.Article),
        NavItem("我的", Icons.Default.Person),
    )
    Column(
        modifier
            .fillMaxWidth()
            .background(t.paper)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEachIndexed { i, item ->
                InkNavTab(
                    label = item.label,
                    icon = item.icon,
                    selected = i == selected,
                    badge = if (i == 1 && selected != 1) unread else 0,
                    modifier = Modifier.weight(1f),
                ) { onSelect(i) }
            }
        }
    }
}

private data class NavItem(val label: String, val icon: ImageVector)

@Composable
private fun InkNavTab(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    badge: Int,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val t = InkTokens.current
    // 选中态互斥立即落到状态：避免 Crossfade 切换期间旧 tab 仍在 180ms 褪色，
    // 造成「新旧两枚底栏按钮同时亮起」。只给目标选中项做 120ms 淡入底色。
    val bg = if (selected) t.key else Color.Transparent
    Column(
        modifier
            .height(50.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (badge > 0) {
            BadgedBox(
                badge = {
                    Badge(
                        containerColor = t.brick,
                        contentColor = Color.White,
                    ) {
                        Text(
                            if (badge > 99) "99+" else "$badge",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = NumericFont,
                        )
                    }
                },
            ) {
                Icon(icon, contentDescription = label, tint = if (selected) t.ink else t.inkFaint, modifier = Modifier.size(19.dp))
            }
        } else {
            Icon(icon, contentDescription = label, tint = if (selected) t.ink else t.inkFaint, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.height(3.dp))
        Text(
            label,
            fontSize = 10.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) t.ink else t.inkFaint,
        )
    }
}
