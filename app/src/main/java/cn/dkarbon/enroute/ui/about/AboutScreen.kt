package cn.dkarbon.enroute.ui.about

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.dkarbon.enroute.BuildConfig
import cn.dkarbon.enroute.R
import cn.dkarbon.enroute.ui.common.Tesseract4D
import cn.dkarbon.enroute.ui.home.CardGap
import cn.dkarbon.enroute.ui.settings.UpdateSection
import cn.dkarbon.enroute.ui.theme.Form
import cn.dkarbon.enroute.ui.theme.InkLevel
import cn.dkarbon.enroute.ui.theme.InkTokenSet
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.theme.Space
import cn.dkarbon.enroute.ui.theme.Stroke
import cn.dkarbon.enroute.ui.theme.cardFloat
import cn.dkarbon.enroute.ui.timetable.TesseractBuffers
import cn.dkarbon.enroute.ui.timetable.drawTesseract4D
import cn.dkarbon.enroute.ui.timetable.tesseractAlpha
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 关于 / 开源信息。
 *
 * 为什么要有独立一页而不是塞在设置底部的两行小字：
 * 这个 App 的数据全部来自学校系统、接口是探测出来的，使用者有权知道
 * 「它是什么、代码在哪、许可怎么算、出了事找谁」。开源软件的「关于」页就是承担这件事的。
 *
 * 三条自律：
 *  1. **仓库地址只写真实的一个**，不写「即将开源」这种空话；
 *  2. **许可证写实际的**（见仓库根 LICENSE），没加就不写；
 *  3. **免责与数据来源必须显式**，不藏在折叠里 —— 这是唯一能解释「数字可能不准」的地方。
 *
 * 视觉原型：docs/design/关于页-合并效果-2026-12-05.html
 * 主人 2026-12-05 拍板：「要票根缺口，另外注意卡片透明度高一点看到背景的动画。
 * 之外的你来决定就好。」
 */

// ═══════════════════════════════════════════════════════════
// 常量区
// ═══════════════════════════════════════════════════════════

/** 静态姿态（关动画 / 首帧）用的相位：0.31 是三条棱都不与视线重合的角度，最不「扁」 */
private const val ABOUT_INITIAL_PHASE = 0.31f

/**
 * 单帧步长上限（秒）。
 *
 * 掉帧、从后台回来、调试器断点之后，now - last 可能是几百毫秒；不夹的话
 * 相位一步跨掉大半个姿态，视觉上就是「瞬移」而不是「转过去」。
 * 50ms = 20fps，比这更长的间隔一律当成 20fps 处理（慢一点，但不跳）。
 */
private const val ABOUT_MAX_FRAME_SECONDS = 0.05f

/** 背景入场时长（毫秒）：线框从刊头位置张开到位 */
private const val BACKDROP_ENTER_MS = 2600

/** 背景入场起始半径倍率：缩在刊头后面的一小团 */
private const val BACKDROP_ENTER_RADIUS_FROM = 0.35f

/** 每滚多少像素给背景加 0.1 圈相位、放大到 1.19 倍、alpha 降到 0.72 倍 */
private const val BACKDROP_SCROLL_SPAN_PX = 2600f

/** 触点影响圈半径（像素）：手指落点附近整体外推 + 提亮 */
private const val BACKDROP_TOUCH_RADIUS_PX = 440f

/** 触点提亮上限（alpha 增量封顶） */
private const val BACKDROP_TOUCH_BOOST = 0.18f

/** 触点外推上限（半径倍率增量） */
private const val BACKDROP_TOUCH_PUSH = 0.06f

/** 刊头入场总时长（毫秒）：报头线 → 四字落版 → 副题收字距 → 版本号 → commit → 日期 */
private const val MASTHEAD_ENTER_MS = 1950

/** 刊头高度加这个值之后，吸顶目录条出现 */
private const val TOC_REVEAL_SCROLL_PX = 96f

/** 票根缺口半径 */
private val TicketNotchRadius = 7.dp

/** 票根上下齿孔线离卡边的距离 */
private val TicketPerfInset = 5.dp

/** 齿孔线左右留白（不顶到缺口） */
private val TicketPerfMargin = 12.dp

/** 罗马数字：九节一一对应 */
private val ROMAN = listOf("I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X")

// ═══════════════════════════════════════════════════════════
// 页面
// ═══════════════════════════════════════════════════════════

/** 一节的标题与内容 */
private class AboutSection(val title: String, val content: @Composable () -> Unit)

@Composable
fun AboutScreen() {
    val t = InkTokens.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = "https://github.com/Starzzb/SYAU-enroute"
    val scroll = rememberScrollState()

    // 系统「动画时长 = 0」：所有入场编排直接落到终态，不空跑一遍
    val animScaleOff = rememberAnimScaleOff()

    // 每节在 Column 里的纵向位置（内容坐标），吸顶目录靠它跳转与高亮
    // 用 SnapshotStateList 而不是裸 FloatArray：derivedStateOf 必须能观测到测量结果的写入
    val sectionTops = remember { mutableStateListOf(*FloatArray(10) { 0f }.toTypedArray()) }
    var mastheadHeight by remember { mutableFloatStateOf(0f) }
    // 吸顶目录的实测高度：跳转要把它让出来，否则目标节的标题正好被目录压住
    var tocHeight by remember { mutableFloatStateOf(0f) }

    fun open(url: String) {
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    val sections = listOf(
        AboutSection("版本") {
            KvRow("版本号", BuildConfig.VERSION_NAME)
            Line()
            KvRow("构建号", "${BuildConfig.VERSION_CODE}")
            Line()
            KvRow("commit", BuildConfig.GIT_COMMIT.takeIf { it.isNotBlank() }?.take(7) ?: "—")
            Line()
            KvRow("构建日期", BuildConfig.BUILD_TIME.takeIf { it.isNotBlank() } ?: "—")
        },
        AboutSection("隐私") {
            Text(
                "没有账号体系，课表、成绩、登录凭据都只存在这台手机上。",
                fontSize = 11.5.sp, lineHeight = 18.sp, color = t.inkFaint,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "匿名使用统计默认开启：只上传功能被用了多少次、失败了多少次，以及版本号与机型 ABI。" +
                    "不含学号、姓名、课程名、搜索词、坐标，也不含可长期追踪的设备标识。" +
                    "可在「设置 → 数据」里随时关掉，关掉即清空本机排队的记录。",
                fontSize = 11.5.sp, lineHeight = 18.sp, color = t.inkFaint,
            )
        },
        AboutSection("更新") {
            // 复用设置页那个自带状态机的区块：查 → 下载 → 校验 → 交系统安装器
            UpdateSection()
        },
        AboutSection("源代码") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = Space.minTouch)
                    .clickable { open(repo) }
                    .padding(vertical = 10.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_github),
                    contentDescription = "GitHub",
                    colorFilter = ColorFilter.tint(t.ink),
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Starzzb / SYAU-enroute", fontSize = 13.sp, color = t.ink)
                    Text(
                        "github.com/Starzzb/SYAU-enroute",
                        fontSize = 11.sp, fontFamily = NumericFont, color = t.inkFaint,
                    )
                }
                Text("打开 ›", fontSize = 12.sp, color = t.accent)
            }
        },
        AboutSection("许可证") {
            KvRow("项目许可", "MIT License")
            Line()
            KvRow("怎么用都行", "可自由使用/修改/分发，请保留版权声明")
            Line()
            KvRow("不提供担保", "作者不对使用后果负责（MIT 原文）")
        },
        AboutSection("开源依赖") {
            listOf(
                "Kotlin · JetBrains · Apache-2.0",
                "Jetpack Compose · Google · Apache-2.0",
                "kotlinx.serialization · JetBrains · Apache-2.0",
                "IBM Plex Mono · IBM · OFL-1.1",
            ).forEachIndexed { i, s ->
                if (i > 0) Line()
                Text(s, fontSize = 11.5.sp, color = t.inkSoft, modifier = Modifier.padding(vertical = 7.dp))
            }
        },
        AboutSection("数据来源") {
            Text(
                "课表 / 考试 / 成绩 / 空闲教室 / 教师：沈阳农业大学本科教务系统（URP，校内网 10.2.0.47）。\n" +
                    "培养方案：教务处《2023 级 / 2024 级 / 2025 级本科人才培养方案》PDF。\n" +
                    "课程大纲：14 个学院《本科课程大纲（2021 版）》PDF（14 册 11,146 页）。\n" +
                    "教师公开信息：各学院官网（西安博达 VSB 站群）。\n" +
                    "校园地图：校园规划示意图矢量化后的图块，标注由使用者共同补充。",
                fontSize = 11.sp, lineHeight = 17.sp, color = t.inkSoft,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        },
        AboutSection("隐私") {
            Text(
                "· 账号密码只在登录那一次使用，不写入任何文件。\n" +
                    "· 登录会话（cookie）用设备密钥加密后只存本机，用于冷启动免重登；" +
                    "「清除所有数据」会连密钥一起销毁。\n" +
                    "· 若你主动开启「保持登录」，学号与密码同样以设备密钥加密后只存本机，" +
                    "且只会发往学校认证页 pass.syau.edu.cn。\n" +
                    "· 地图标注默认只存本机；导出并发送后才会离开手机。" +
                    "若你开启共建上传，只上传「地块 + 字段 + 值」，不含学号姓名与位置。\n" +
                    "· 本 App 不申请定位权限。",
                fontSize = 11.sp, lineHeight = 17.sp, color = t.inkSoft,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        },
        AboutSection("免责") {
            Text(
                "本 App 是非官方的个人项目，与沈阳农业大学及其任何部门无关，未获授权或认可。\n" +
                    "所有数据取自公开可访问的校内页面，解析结果可能有误、可能因学校改版失效；" +
                    "一切以教务系统与学院官网原文为准。涉及考试、学分、毕业等事项请勿据此决策。\n" +
                    "项目按学术/个人学习用途开发并提供，分发与使用请遵守学校相关规定。",
                fontSize = 11.sp, lineHeight = 17.sp, color = t.inkFaint,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        },
    )

    // 触点：手指按在哪，背景线框就在哪外推 + 提亮（原型：鼠标悬停手机框）
    val touch = remember { mutableStateOf(Offset.Unspecified) }

    Box(Modifier.fillMaxSize()) {
        /*
         * 背景：四维超立方体（票 29 / m31 轨道 E）。1.4 物理像素线宽 + 0.085~0.14 不透明度，
         * 只当纸纹 —— 它一旦和正文抢注意力就说明画重了。
         *
         * 三条叠在自转之上的行为（原型「背景」四档，2026-12-05）：
         *  1. 入场：从刊头后面张开（半径 ×0.35 → ×1），2600ms；
         *  2. 滚动视差：每滚 2600px 相位 +0.1 圈、半径放大到 1.19、alpha 缓降到 0.72；
         *  3. 触点：影响圈内整体外推 + alpha 增量封顶 +0.18。
         * 都不新增绘制循环 —— 全部经 drawTesseract4D 的形参生效，所以线宽、近实远虚、
         * 外接半径仍是与课表页同一套数。
         *
         * 为什么卡片要半透明（m31 新增，2026-12-05 主人要「更透一点」）：
         * 全不透明的卡把线框压得一条不剩，背景等于付了电费没交货。透出档来自
         * tesseractCardAlpha()，与 tesseractAlpha() 是同一族数（线框强度与卡片透出
         * 程度必须成对调），对比度算式见 ticketStub 的 KDoc。
         */
        TesseractBackdrop(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull()
                            touch.value = if (c == null || !c.pressed) Offset.Unspecified else c.position
                        }
                    }
                },
            color = t.ink,
            alpha = tesseractAlpha(Form.current.editorial, t.isDark),
            scroll = scroll,
            touch = touch,
            enter = !animScaleOff,
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 32.dp),
        ) {
            Masthead(
                animScaleOff = animScaleOff,
                onHeight = { mastheadHeight = it },
            )

            sections.forEachIndexed { i, s ->
                CardGap()
                AboutSectionHeader(index = i, title = s.title, onTop = { sectionTops[i] = it })
                if (s.title == "更新") {
                    // UpdateSection 自带容器与状态机，不套票根卡
                    s.content()
                } else {
                    AboutCard(content = s.content)
                }
            }

            // ── 数据去向轨：九条泳道（原型图 A）──
            CardGap()
            AboutSectionHeader(index = 9, title = "数据去向", onTop = { sectionTops[9] = it })
            AboutCard { DataFlowLanes() }

            Colophon(animScaleOff = animScaleOff)
        }

        // ── 吸顶目录：滚过刊头后出现，点哪一节滚到哪一节 ──
        val tocVisible by remember {
            derivedStateOf { mastheadHeight > 0f && scroll.value > mastheadHeight + TOC_REVEAL_SCROLL_PX }
        }
        if (tocVisible) {
            val current by remember {
                derivedStateOf {
                    var idx = 0
                    for (k in sectionTops.indices) if (sectionTops[k] in 1f..(scroll.value + 8f)) idx = k
                    idx
                }
            }
            TocBar(
                titles = sections.map { it.title },
                current = current,
                modifier = Modifier.onSizeChanged { tocHeight = it.height.toFloat() },
                onJump = { k -> scope.launch { jumpTo(scroll, sectionTops, k, tocHeight) } },
            )
        }
    }
}

/**
 * 跳到第 k 节：两段收敛。
 *
 * 一次 scrollTo 不够 —— 前半段准（版本节实测贴顶 336px），但「更新」节的内容是异步长出来的
 * （查版本、下载状态机），它一变高，后面所有节的坐标就过时了，实测点「免责」会冲过头约 480px。
 * 所以：先滚到记录值 → 让一帧（布局重排、onGloballyPositioned 重新回调）→ 再按新值补一次。
 * 第二段平常差 0，只在异步高度刚变化时起作用。
 */
private suspend fun jumpTo(
    scroll: ScrollState,
    tops: List<Float>,
    index: Int,
    inset: Float,
) {
    if (index !in tops.indices) return
    // 减去吸顶目录高度：目标是「标题行落在目录下沿」，不是「对齐视口顶」（对齐顶部会被目录整行盖掉）
    fun target() = (tops[index] - inset).coerceAtLeast(0f)
    scroll.scrollTo(target().toInt())
    withFrameNanos { }
    val t2 = target()
    if (abs(t2 - scroll.value) > 8f) scroll.scrollTo(t2.toInt())
}

// ═══════════════════════════════════════════════════════════
// 刊头（入场编排）
// ═══════════════════════════════════════════════════════════

/** 读一次系统「动画时长」开关；会话中不变，不值得挂监听 */
@Composable
private fun rememberAnimScaleOff(): Boolean {
    val ctx = LocalContext.current
    return remember(ctx) {
        runCatching {
            android.provider.Settings.Global.getFloat(
                ctx.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        }.getOrDefault(1f) == 0f
    }
}

/** 把 0..1 的总进度切出某一段的局部进度（区间外夹到 0 / 1） */
private fun seg(p: Float, from: Float, to: Float): Float =
    ((p - from) / (to - from)).coerceIn(0f, 1f)

@Composable
private fun Masthead(animScaleOff: Boolean, onHeight: (Float) -> Unit) {
    val t = InkTokens.current
    val p = remember { Animatable(if (animScaleOff) 1f else 0f) }
    LaunchedEffect(animScaleOff) {
        if (!animScaleOff) p.animateTo(1f, tween(MASTHEAD_ENTER_MS, easing = FastOutSlowInEasing))
    }
    val v = p.value

    Column(Modifier.onGloballyPositioned { onHeight(it.size.height.toFloat()) }) {
        // ① 报头线：从中点向两侧展开
        val rule = seg(v, 0f, 0.27f)
        Box(
            Modifier
                .fillMaxWidth()
                .height(Stroke.emphasis)
                .drawWithContent {
                    val w = size.width * rule
                    drawRect(t.ink, topLeft = Offset((size.width - w) / 2f, 0f), size = Size(w, size.height))
                },
        )
        Spacer(Modifier.height(10.dp))

        // ② 四字逐字落版：下移 9dp → 0，同时淡入；字间错峰
        Row {
            "沈农在途".forEachIndexed { i, ch ->
                val start = 0.27f + i * 0.046f
                val lp = seg(v, start, start + 0.215f)
                Text(
                    ch.toString(),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = t.ink.copy(alpha = lp),
                    modifier = Modifier.padding(top = ((1f - lp) * 9f).dp),
                )
            }
        }

        // ③ 拉丁副题：字距从 3.4sp 收到 1.2sp
        val lat = seg(v, 0.53f, 0.84f)
        Text(
            "SYAU En Route",
            fontSize = 12.sp,
            color = t.inkFaint.copy(alpha = lat),
            letterSpacing = (3.4f + (1.2f - 3.4f) * lat).sp,
        )

        Spacer(Modifier.height(10.dp))

        // ④ 版本号淡入 ⑤ commit / 日期打字机
        Row(verticalAlignment = Alignment.CenterVertically) {
            val ver = seg(v, 0.6f, 0.9f)
            Text(
                BuildConfig.VERSION_NAME,
                fontSize = 13.sp,
                fontFamily = NumericFont,
                fontWeight = FontWeight.Bold,
                color = t.ink.copy(alpha = ver),
            )
            val tail = seg(v, 0.7f, 1f)
            val full = "  build ${BuildConfig.VERSION_CODE}" +
                (BuildConfig.GIT_COMMIT.takeIf { it.isNotBlank() }?.let { " · ${it.take(7)}" } ?: "") +
                (BuildConfig.BUILD_TIME.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
            Text(
                full.take((full.length * tail).toInt()),
                fontSize = 11.sp,
                fontFamily = NumericFont,
                color = t.inkFaint,
            )
        }
    }
}

// ═══════════════════════════════════════════════════════════
// 章节标识（罗马数字 + 标题 + 一条发丝线）
// ═══════════════════════════════════════════════════════════

@Composable
private fun AboutSectionHeader(index: Int, title: String, onTop: (Float) -> Unit) {
    val t = InkTokens.current
    val lv = InkLevel.current
    Row(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { onTop(it.positionInParent().y) }
            .padding(top = Space.l, bottom = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            ROMAN.getOrElse(index) { "${index + 1}" },
            fontSize = 11.sp,
            fontFamily = NumericFont,
            fontWeight = FontWeight.Bold,
            color = t.accent,
        )
        Spacer(Modifier.width(8.dp))
        Text(title, fontSize = 11.sp, color = t.inkFaint, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .weight(1f)
                .height(Stroke.hairline)
                .background(t.rule.copy(alpha = 0.35f * InkLevel.scaledAlpha(lv.rule, 1f))),
        )
    }
}

// ═══════════════════════════════════════════════════════════
// 票根缺口卡片
// ═══════════════════════════════════════════════════════════

/**
 * 票根形态：卡底 cardAlt 半透明 + 两侧半圆缺口 + 上下齿孔虚线，**不画方格描边**。
 *
 * ## 缺口怎么挖
 * 用 clipPath(ClipOp.Difference) 把卡底和内容一起裁掉 —— 缺口里露出来的是**背景线框本身**，
 * 不是补一块纸色盖上去（后者在背景动起来时会露馅）。
 *
 * ## 透明度（2026-12-05 主人要「高一点，看到背景的动画」）
 * 档位取自 tesseractCardAlpha()：亮 0.50 / 暗 0.44（m31 是 0.62 / 0.58）。
 * 合成顺序是**先画线、后叠卡**，所以最深的那一像素是：
 *     bg   = a·cardAlt + (1-a)·line
 *     line = α·ink + (1-α)·paper        （α = tesseractAlpha 的档位）
 * 四套主题实算（相对亮度 L，WCAG 2.x）：
 *
 * | 主题 | 卡片 α | 合成面 L | ink | inkFaint | 结论 |
 * |---|---|---|---|---|---|
 * | HARD 亮 | 0.50 | 0.78189 | 11.1:1 | **4.55:1** | ✅ 全表最低，仍过线 |
 * | HARD 暗 | 0.44 | 0.03073 | 10.6:1 | **4.67:1** | ✅ |
 * | 账页 亮 | 0.50 | 0.81119 | 13.6:1 | **4.70:1** | ✅ |
 * | 账页 暗 | 0.44 | 0.02730 | 11.8:1 | **5.38:1** | ✅ |
 *
 * 再往下探就掉线：α=0.38 时 HARD 亮算到 4.47:1。所以 0.50 / 0.44 是
 * 「线框透得出来」与「小字仍然读得清」的交点，不是随手取的好看数。
 * 顺带记一笔错法：若按「卡先叠纸、线再压上去」算（把顺序弄反），暗色会算出假失败。
 */
private fun Modifier.ticketStub(t: InkTokenSet): Modifier = this.drawWithContent {
    // clipPath 的 lambda 是普通 DrawScope，drawContent 只在 ContentDrawScope 上 —— 先把接收者存下来
    val cds = this
    val r = TicketNotchRadius.toPx()
    val cy = size.height / 2f
    val notch = Path().apply {
        addOval(Rect(Offset(-r, cy - r), Size(r * 2f, r * 2f)))
        addOval(Rect(Offset(size.width - r, cy - r), Size(r * 2f, r * 2f)))
    }
    clipPath(notch, ClipOp.Difference) {
        drawRect(t.cardAlt.copy(alpha = Tesseract4D.tesseractCardAlpha(t.isDark)))
        cds.drawContent()
    }
    // 上下齿孔：4dp 实 + 4dp 空 的虚线，两端让开缺口
    val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()), 0f)
    val y1 = TicketPerfInset.toPx()
    val y2 = size.height - TicketPerfInset.toPx()
    val x0 = TicketPerfMargin.toPx()
    val x1 = size.width - TicketPerfMargin.toPx()
    val perf = t.rule.copy(alpha = 0.55f)
    val sw = Stroke.hairline.toPx()
    drawLine(perf, Offset(x0, y1), Offset(x1, y1), sw, pathEffect = dash)
    drawLine(perf, Offset(x0, y2), Offset(x1, y2), sw, pathEffect = dash)
}

@Composable
private fun AboutCard(content: @Composable () -> Unit) {
    val t = InkTokens.current
    val spec = Form.current
    Column(
        Modifier
            .fillMaxWidth()
            // 浮影减一档：账页主题的纸片投影 alpha 减半（HARD 本来就不投影，这一行空转）
            .cardFloat(spec.copy(shadowAlpha = spec.shadowAlpha * 0.5f), t.hardShadow)
            .ticketStub(t)
            .padding(horizontal = Space.cardPad, vertical = Space.m),
    ) {
        content()
    }
}

// ═══════════════════════════════════════════════════════════
// 数据去向轨（原型图 A）
// ═══════════════════════════════════════════════════════════

private enum class FlowSide { LOCAL, OUT, PULL }

/** 一条泳道：名字 / 落到哪 / 属于本机还是出手机 */
private class FlowLane(val name: String, val to: String, val side: FlowSide)

private val FLOW_LANES = listOf(
    FlowLane("课表 · 成绩 · 考试", "本机缓存", FlowSide.LOCAL),
    FlowLane("登录会话 cookie", "设备密钥加密后存本机", FlowSide.LOCAL),
    FlowLane("地图标注", "默认只存本机", FlowSide.LOCAL),
    FlowLane("匿名使用统计", "计数 / 失败数 / 版本号 / 机型 ABI", FlowSide.OUT),
    FlowLane("账号密码", "只在登录那一次发往 pass.syau.edu.cn", FlowSide.OUT),
    FlowLane("地图标注导出", "你主动发送后才离开手机", FlowSide.OUT),
    FlowLane("更新包", "下载后交系统安装器校验", FlowSide.OUT),
    FlowLane("教务系统 URP", "只读拉取（10.2.0.47）", FlowSide.PULL),
    FlowLane("学院官网 · 教务处 PDF", "只读拉取", FlowSide.PULL),
)

@Composable
private fun DataFlowLanes() {
    val t = InkTokens.current
    val lv = InkLevel.current
    val hair = t.rule.copy(alpha = 0.26f * InkLevel.scaledAlpha(lv.rule, 1f))
    Column(Modifier.padding(vertical = 4.dp)) {
        // 图例：三档去向
        Row(verticalAlignment = Alignment.CenterVertically) {
            FlowLegend("本机", FlowSide.LOCAL, t)
            Spacer(Modifier.width(12.dp))
            FlowLegend("出手机", FlowSide.OUT, t)
            Spacer(Modifier.width(12.dp))
            FlowLegend("只读拉取", FlowSide.PULL, t)
        }
        Spacer(Modifier.height(8.dp))
        FLOW_LANES.forEachIndexed { i, lane ->
            if (i > 0) {
                Spacer(Modifier.fillMaxWidth().height(Stroke.hairline).background(hair))
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FlowMark(lane.side, t)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(lane.name, fontSize = 12.sp, color = t.ink)
                    Text(lane.to, fontSize = 10.5.sp, color = t.inkFaint, lineHeight = 15.sp)
                }
            }
        }
    }
}

@Composable
private fun FlowLegend(label: String, side: FlowSide, t: InkTokenSet) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FlowMark(side, t)
        Spacer(Modifier.width(5.dp))
        Text(label, fontSize = 10.5.sp, color = t.inkFaint)
    }
}

/** 去向标记：一条短线 + 端点。形状区分 —— 本机实心方 / 出手机空心圆 / 只读拉取实心圆 */
@Composable
private fun FlowMark(side: FlowSide, t: InkTokenSet) {
    val c = when (side) {
        FlowSide.LOCAL -> t.accent
        FlowSide.OUT -> t.brick
        FlowSide.PULL -> t.inkFaint
    }
    Canvas(Modifier.size(width = 16.dp, height = 12.dp)) {
        val cy = size.height / 2f
        val tip = size.width - 6.dp.toPx()
        drawLine(c.copy(alpha = 0.6f), Offset(0f, cy), Offset(tip, cy), 1.dp.toPx())
        when (side) {
            FlowSide.LOCAL -> drawRect(
                c,
                topLeft = Offset(tip, cy - 3.dp.toPx()),
                size = Size(6.dp.toPx(), 6.dp.toPx()),
            )
            FlowSide.OUT -> drawCircle(
                c,
                radius = 3.dp.toPx(),
                center = Offset(size.width - 3.dp.toPx(), cy),
                style = DrawStroke(1.2.dp.toPx()),
            )
            FlowSide.PULL -> drawCircle(c, radius = 3.dp.toPx(), center = Offset(size.width - 3.dp.toPx(), cy))
        }
    }
}

// ═══════════════════════════════════════════════════════════
// 落款
// ═══════════════════════════════════════════════════════════

@Composable
private fun Colophon(animScaleOff: Boolean) {
    val t = InkTokens.current
    val p = remember { Animatable(if (animScaleOff) 1f else 0f) }
    LaunchedEffect(animScaleOff) {
        if (!animScaleOff) p.animateTo(1f, tween(800, easing = FastOutSlowInEasing))
    }
    val v = p.value
    Spacer(Modifier.height(18.dp))
    // 线展：从左起笔
    Box(
        Modifier
            .fillMaxWidth()
            .height(Stroke.hairline)
            .drawWithContent { drawRect(t.rule, size = Size(size.width * v, size.height)) },
    )
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                "Made with Kotlin & Jetpack Compose",
                fontSize = 10.5.sp,
                color = t.inkFaint.copy(alpha = v),
                letterSpacing = ((1f - v) * 3f).sp,
            )
            Text(
                "GitHub 图标为 GitHub, Inc. 商标，仅用于指向本仓库链接。",
                fontSize = 10.sp,
                color = t.inkFaint.copy(alpha = v),
            )
        }
        // 骑缝方章：核到这一版的构建号
        Box(
            Modifier
                .border(Stroke.hairline, t.accent.copy(alpha = v))
                .padding(horizontal = 5.dp, vertical = 2.dp),
        ) {
            Text(
                "核 · m${BuildConfig.VERSION_CODE}",
                fontSize = 9.5.sp,
                fontFamily = NumericFont,
                color = t.accent.copy(alpha = v),
                textAlign = TextAlign.Center,
            )
        }
    }
}

// ═══════════════════════════════════════════════════════════
// 吸顶目录
// ═══════════════════════════════════════════════════════════

@Composable
private fun TocBar(
    titles: List<String>,
    current: Int,
    onJump: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    Box(
        modifier
            .fillMaxWidth()
            .background(t.paper)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            titles.forEachIndexed { i, s ->
                Text(
                    s,
                    fontSize = 10.5.sp,
                    color = if (i == current) t.accent else t.inkFaint,
                    fontWeight = if (i == current) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .clickable { onJump(i) }
                        .padding(vertical = 4.dp),
                )
            }
        }
        // 进度线：当前节走到哪
        Box(
            Modifier
                .fillMaxWidth()
                .height(Stroke.hairline)
                .background(t.rule.copy(alpha = 0.3f))
                .align(Alignment.BottomCenter),
        )
        Box(
            Modifier
                .fillMaxWidth((current + 1f) / titles.size)
                .height(2.dp)
                .background(t.accent)
                .align(Alignment.BottomStart),
        )
    }
}

// ═══════════════════════════════════════════════════════════
// 小件
// ═══════════════════════════════════════════════════════════

@Composable
private fun KvRow(k: String, v: String) {
    val t = InkTokens.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Space.minTouch)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(k, fontSize = 12.5.sp, color = t.inkSoft)
        Text(v, fontSize = 12.sp, color = t.ink)
    }
}

@Composable
private fun Line() {
    val t = InkTokens.current
    val lv = InkLevel.current
    Spacer(
        Modifier
            .fillMaxWidth()
            .height(Stroke.hairline)
            .background(t.rule.copy(alpha = 0.34f * InkLevel.scaledAlpha(lv.rule, 1f))),
    )
}

// ═══════════════════════════════════════════════════════════
// 背景层：自驱变速的四维超立方体（m31 轨道 E）
// ═══════════════════════════════════════════════════════════

/**
 * 「关于」页背景：逐帧推进相位的四维超立方体 + 入场张开 + 滚动视差 + 触点响应。
 *
 * ## 为什么不直接用 MathBackdropMotion
 * 那个封装只有两种模式：匀速自转、手势驱动。这一版要的是**速度自己变**
 * （加速一阵、再松下来），相位循环只能另起；而且它所在的 ui/timetable 不归本轨改。
 * 绘制仍然复用同一个 drawTesseract4D —— 线宽、近实远虚、外接半径全是同一套数，
 * 换掉的只是「相位怎么长出来」和「半径/alpha 怎么被页面行为调制」，
 * 所以两页的线看起来是同一支笔画的。
 *
 * ## 省电（四条，代码里都能看出来）
 * 1. **不可见就不跑**：LaunchedEffect 的 key 里有 visible，不到 STARTED 直接不进循环。
 * 2. **关动画就静止**：ANIMATOR_DURATION_SCALE == 0 时不进循环，停在 ABOUT_INITIAL_PHASE 的姿态。
 * 3. **每帧零分配**：顶点/棱/角度在 TesseractBuffers 里复用。
 * 4. **不逐帧重组**：相位、滚动量、触点都只在 Canvas 的绘制 lambda 里读 ——
 *    Compose 会把它算成「绘制阶段依赖」，只重绘、不重组。
 */
@Composable
private fun TesseractBackdrop(
    modifier: Modifier,
    color: Color,
    alpha: Float,
    scroll: ScrollState,
    touch: State<Offset>,
    enter: Boolean,
) {
    val phase = remember { mutableFloatStateOf(Tesseract4D.normalizePhase(ABOUT_INITIAL_PHASE)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var visible by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    // 入场进度：关动画时直接是 1（首帧即完整线框）
    val reveal = remember { Animatable(if (enter) 0f else 1f) }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> visible = true
                Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_PAUSE -> visible = false
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(visible, enter) {
        if (enter && visible) reveal.animateTo(1f, tween(BACKDROP_ENTER_MS, easing = FastOutSlowInEasing))
    }

    LaunchedEffect(visible, enter) {
        // 离开组合（换页 / 退出）时 Compose 直接取消这个协程 —— 不需要额外的 onDispose 收尾
        if (!visible || !enter) return@LaunchedEffect

        var clock = 0f
        var lastFrame = withFrameMillis { it }
        while (true) {
            val now = withFrameMillis { it }
            val dt = ((now - lastFrame) / 1000f).coerceIn(0f, ABOUT_MAX_FRAME_SECONDS)
            lastFrame = now
            clock += dt
            // 速度不固定：基准 1/26 圈每秒 × (1 + 0.55·sin0.17t + 0.25·sin(0.53t+1.1))
            phase.floatValue = Tesseract4D.advancePhase(phase.floatValue, clock, dt)
        }
    }

    val buffers = remember { TesseractBuffers() }
    Canvas(modifier) {
        // 以下全部在绘制阶段读：只触发重绘，不重组
        val rv = reveal.value
        val scrolled = (scroll.value / BACKDROP_SCROLL_SPAN_PX).coerceIn(0f, 1f)

        // 触点强度：落点越靠近线框中心越强，线性衰减到 0
        val tp = touch.value
        val touchK = if (tp == Offset.Unspecified) 0f else {
            val cx = size.width / 2f
            val cy = size.height * 0.52f
            (1f - hypot(tp.x - cx, tp.y - cy) / BACKDROP_TOUCH_RADIUS_PX).coerceIn(0f, 1f)
        }

        drawTesseract4D(
            color = color,
            // 滚动视差：每 2600px 多转 0.1 圈
            phase = Tesseract4D.normalizePhase(phase.floatValue + scrolled * 0.1f),
            alpha = alpha * rv * (1f - 0.28f * scrolled) * (1f + BACKDROP_TOUCH_BOOST * touchK),
            // 1.4 物理像素，不乘 density：要的是「纸上一根细线」，不是 1dp 的 UI 元素
            strokeWidth = 1.4f + 0.9f * touchK,
            buffers = buffers,
            // 入场从刊头后面张开；滚动放大到 1.19；触点整体外推
            radiusFactor = 0.55f *
                (BACKDROP_ENTER_RADIUS_FROM + (1f - BACKDROP_ENTER_RADIUS_FROM) * rv) *
                (1f + 0.19f * scrolled) *
                (1f + BACKDROP_TOUCH_PUSH * touchK),
        )
    }
}
