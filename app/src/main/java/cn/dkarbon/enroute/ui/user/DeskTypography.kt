package cn.dkarbon.enroute.ui.user

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import cn.dkarbon.enroute.R

/**
 * 案头的宋体题签。
 *
 * 系统 `FontFamily.Serif` 在本机的中文回退是无衬线体，题签会失去原型的编辑部气质，所以在包内放了一份
 * Noto Serif SC Bold 的**字形子集**（约 9 KB，只收案头页固定标题里出现的字；OFL 见 assets/licenses）。
 * 不拿它排正文或动态文字——那些没有任何字形可用，仍交给系统字体。
 */
val DeskSerifFont: FontFamily = FontFamily(
    Font(R.font.noto_serif_sc_subset_bold, weight = FontWeight.Bold),
)
