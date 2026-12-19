package cn.dkarbon.enroute.ui.widget

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.data.MeritRules
import cn.dkarbon.enroute.data.MeritSound
import cn.dkarbon.enroute.data.Prefs
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.user.DeskGlyphs
import kotlinx.coroutines.launch

/**
 * 案头页脚的小木鱼（34×30 线稿）。
 *
 * 敲的逻辑与页面大木鱼一致：按学号分账（未登录挂 anon，首次登录合并 anon）、累计与今日都写入 Prefs、
 * 沿用用户的音效开关与触感。这里只把反馈收小：鱼身向下一缩、左侧浮一句「咚 +n」随即散掉。
 * n 是本次停留里连敲到第几下，不是功德数。
 */
@Composable
fun FootWoodfish(studentNo: String = "", modifier: Modifier = Modifier) {
    val t = InkTokens.current
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val prefs = remember { Prefs(ctx.applicationContext) }
    val accountKey = MeritRules.accountKey(studentNo)

    remember(accountKey) {
        prefs.migrateLegacyMerit(accountKey)
        if (!MeritRules.isAnonymous(accountKey)) {
            val anon = prefs.meritTotal(MeritRules.ANON)
            if (anon > 0) {
                prefs.setMeritTotal(
                    accountKey,
                    MeritRules.mergeAnon(prefs.meritTotal(accountKey), anon),
                )
                prefs.clearAnonMerit()
            }
        }
    }

    var knocks by rememberSaveable { mutableIntStateOf(0) }
    var bubble by remember { mutableStateOf(false) }
    val strike = remember { Animatable(0f) }
    val float = remember { Animatable(0f) }

    fun knock() {
        val today = MeritRules.today()
        val (day, tc) = MeritRules.rollDay(prefs.meritDay(accountKey), today, prefs.meritToday(accountKey))
        val (nt, ntc) = MeritRules.afterStrike(prefs.meritTotal(accountKey), tc)
        prefs.setMeritTotal(accountKey, nt)
        prefs.setMeritToday(accountKey, day, ntc)
        knocks += 1
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (prefs.meritSound) {
            MeritSound.ensure(ctx)
            MeritSound.play(ctx)
        }
        scope.launch {
            strike.stop()
            strike.snapTo(0f)
            strike.animateTo(1f, tween(110))
            strike.animateTo(0f, tween(170))
        }
        scope.launch {
            float.stop()
            float.snapTo(0f)
            bubble = true
            float.animateTo(1f, tween(900))
            bubble = false
        }
    }

    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(width = 82.dp, height = 36.dp)
            .clickable(interactionSource = interaction, indication = null) { knock() },
        contentAlignment = Alignment.CenterEnd,
    ) {
        if (bubble) {
            val p = float.value
            val alpha = if (p < 0.16f) p / 0.16f else ((1f - p) / 0.36f).coerceIn(0f, 1f)
            Text(
                text = "咚 +$knocks",
                color = t.brick.copy(alpha = alpha.coerceIn(0f, 1f)),
                fontFamily = NumericFont,
                fontSize = 9.5.sp,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 37.dp)
                    .graphicsLayer { translationY = (-6f * p).dp.toPx() },
            )
        }
        Icon(
            imageVector = DeskGlyphs.Fish,
            contentDescription = "木鱼，点一下加一功德",
            tint = t.brick,
            modifier = Modifier
                .padding(end = 7.dp)
                .size(width = 31.dp, height = 27.dp)
                .graphicsLayer {
                    val s = 1f - 0.08f * strike.value
                    scaleX = s
                    scaleY = s
                    translationY = 2.dp.toPx() * strike.value
                },
        )
    }
}
