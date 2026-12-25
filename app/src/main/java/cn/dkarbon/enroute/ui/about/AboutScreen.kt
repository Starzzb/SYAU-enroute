package cn.dkarbon.enroute.ui.about

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import cn.dkarbon.enroute.BuildConfig
import cn.dkarbon.enroute.R
import cn.dkarbon.enroute.ui.kit.EnrCornerBracketCard
import cn.dkarbon.enroute.ui.kit.EnrDashedBorderBox
import cn.dkarbon.enroute.ui.kit.EnrSectionReplayHeader
import cn.dkarbon.enroute.ui.kit.enrDotPattern
import cn.dkarbon.enroute.ui.kit.enrSoftShadow
import cn.dkarbon.enroute.ui.settings.UpdateSection
import cn.dkarbon.enroute.ui.theme.InkLevel
import cn.dkarbon.enroute.ui.theme.InkTokenSet
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.theme.SerifFont
import cn.dkarbon.enroute.ui.theme.Space
import cn.dkarbon.enroute.ui.theme.Stroke
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 关于页（青途 EnRoute 轻量化版，2026-12-24）。
 *
 * 性能取舍：去掉常驻 Tesseract 超立方体逐帧背景与十个章节圆盘的无限自转动画，
 * 只保留刊头一圈小红点低速公转（8s/圈，静态几何零重组）与必要的信息展示；
 * 「青途星系」彩蛋已按主人 2026-12-24 决定搁置：不挂载任何入口，源码与测试已删除（从未入库的本地草稿），仅保留规划文档与 HTML 原型作历史记录；装饰几何统一走 ui/kit 的 Enr* 公共组件。
 */
private class AboutSection(val title: String, val content: @Composable () -> Unit) {
    val glyph: String get() = when (title) {
        "版本" -> "版"; "使用统计" -> "数"; "更新" -> "更"; "数据来源" -> "源"
        "凭据与隐私" -> "隐"; "许可证", "免责" -> "许"; "源代码", "开源依赖" -> "源"
        else -> "档"
    }
}

@Composable
fun AboutScreen(
) {
    val t = InkTokens.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = "https://github.com/Starzzb/SYAU-enroute"
    val scroll = rememberScrollState()

    fun open(url: String) {
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    var sectionHeightHint by remember { mutableFloatStateOf(0f) }

    val sectionTops = remember { mutableStateListOf(*FloatArray(12) { 0f }.toTypedArray()) }
    var tocHeightPx by remember { mutableFloatStateOf(0f) }
    val expandedSecs = remember { mutableStateListOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9) }
    val rippleTokens = remember { mutableStateListOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0) }
    fun triggerReplay(index: Int) {
        if (index in rippleTokens.indices) rippleTokens[index] = rippleTokens[index] + 1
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
        AboutSection("使用统计") {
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
            Line()
            KvRow("使用边界", "个人非官方项目，数据以教务与学院通知原文为准")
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
                    "课程大纲：教务系统在线教学大纲（首次登录后后台下载本人课程并只存本机缓存，点开时也可按需下载；教务未填写时如实提示）。\n" +
                    "教师公开信息：各学院官网（西安博达 VSB 站群）。\n" +
                    "校园地图：校园规划示意图矢量化后的图块，标注由使用者共同补充。",
                fontSize = 11.sp, lineHeight = 17.sp, color = t.inkSoft,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        },
        AboutSection("凭据与隐私") {
            Text(
                    "· 学校统一身份学号与密码默认经设备密钥加密保存在本机，用于教务、校园网及图书馆会话过期后的自动重登尝试；" +
                    "可在设置里关闭并删除，关闭后不再保存。需要认证时只发往学校认证页 pass.syau.edu.cn。" +
                    "这是本机加密存储，不是免认证：首次登录、清除数据或换设备后仍需成功认证一次。\n" +
                    "· 登录会话（cookie）同样加密后只存本机，用于冷启动免重登；" +
                    "「清除所有数据」会连密钥一起销毁。\n" +
                    "· 图书馆门户会话令牌独立加密保存；本机重登使用同一份加密统一身份凭据，不另存一份图书馆密码。" +
                    "门户自动重登流程已用本地模拟验证，尚未用真实账号端到端验证，失败时会保留手动登录入口。\n" +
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
    val animScaleOff = rememberAnimScaleOff()
    Box(Modifier.fillMaxSize().background(t.paper)) {
        // 静态纸面点纹（与原型 .phone .screen 一致的极淡点阵，公共组件零动画状态）
        Box(Modifier.fillMaxSize().enrDotPattern(spacing = 10.dp, radius = 0.7.dp, color = t.rule.copy(alpha = 0.06f)))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 28.dp),
        ) {
            QingtuMasthead(animScaleOff = animScaleOff)

            // 常驻数字目录条（对齐原型 .astro-hud 1..10）
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 2.dp)
                    .height(40.dp)
                    .clip(RoundedCornerShape(19.dp))
                    .background(t.paper)
                    .border(1.dp, t.rule.copy(alpha = 0.15f), RoundedCornerShape(19.dp))
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                for (i in 0 until 10) {
                    Box(
                        Modifier.size(27.dp).clip(CircleShape).clickable {
                            scope.launch { jumpToSection(scroll, sectionTops, i, 0f) }
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("${i + 1}", fontSize = 10.sp, fontFamily = NumericFont, color = t.inkFaint)
                    }
                }
            }

            sections.forEachIndexed { i, s ->
                val isCollapsed = i !in expandedSecs
                Column(
                    Modifier.fillMaxWidth().onGloballyPositioned { sectionTops[i] = it.positionInParent().y },
                ) {
                    // 与原型一致：整行点击折叠/展开，点圆盘图标本身只重播图标动效不折叠
                    Box(
                        Modifier
                            .testTag("AboutSectionRow_${s.title}")
                            .clickable {
                                if (isCollapsed) expandedSecs.add(i) else expandedSecs.remove(i)
                            },
                    ) {
                        EnrSectionReplayHeader(
                            index = i,
                            title = s.title,
                            animScaleOff = animScaleOff,
                            enterP = 1f,
                            rippleToken = rippleTokens[i],
                            onIconReplay = { triggerReplay(i) },
                        )
                    }
                    if (!isCollapsed) {
                        if (s.title == "更新") {
                            s.content()
                        } else {
                            EnrCornerBracketCard(modifier = Modifier.testTag("AboutSectionCard_${s.title}")) { s.content() }
                        }
                    }
                }
            }

            Column(
                Modifier.fillMaxWidth().onGloballyPositioned { sectionTops[9] = it.positionInParent().y },
            ) {
                Box(Modifier.testTag("AboutSectionRow_数据去向").clickable {
                    val i = 9
                    if (i !in expandedSecs) expandedSecs.add(i) else expandedSecs.remove(i)
                }) {
                    EnrSectionReplayHeader(
                        index = 9,
                        title = "数据去向",
                        animScaleOff = animScaleOff,
                        enterP = 1f,
                        rippleToken = rippleTokens[9],
                        onIconReplay = { triggerReplay(9) },
                    )
                }
                if (9 in expandedSecs) {
                    EnrCornerBracketCard(modifier = Modifier.testTag("AboutSectionCard_数据去向")) {
                        DataFlowLanes(onLaneTap = {})
                    }
                }
            }

            Colophon(animScaleOff = true)
        }
    }
}

/** 刊头：严格对齐 docs/prototype/index.html#about（.qtg-brand-mast） */
@Composable
private fun QingtuMasthead(animScaleOff: Boolean) {
    val t = InkTokens.current
    Column(
        Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EnrDashedBorderBox(
            modifier = Modifier.size(102.dp).testTag("AboutMastheadDashBox"),
            radius = 30.dp,
            color = t.brick.copy(alpha = 0.42f),
            strokeWidth = 1.dp,
            dash = 2.6.dp,
            gap = 2.6.dp,
            spinPeriodMs = if (animScaleOff) null else 26_000,
        ) {
            Box(
                Modifier
                    .size(84.dp)
                    .enrSoftShadow(color = Color(0x331D1830), blur = 14.dp, offsetY = 6.dp, cornerRadius = 24.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF1D1830)),
            ) {
                Image(
                    painter = painterResource(R.drawable.qingtu_logo),
                    contentDescription = "青途 Logo",
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(Modifier.height(13.dp))
        Text("青途", fontFamily = SerifFont, fontSize = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = 6.sp, color = t.ink, modifier = Modifier.padding(start = 6.dp), lineHeight = 34.sp)
        Spacer(Modifier.height(3.dp))
        Text("EnRoute", fontFamily = NumericFont, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.4.sp, color = t.brick)
        Spacer(Modifier.height(7.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(18.dp).height(1.dp).background(t.rule.copy(alpha = 0.6f)))
            Spacer(Modifier.width(8.dp))
            Text("${BuildConfig.VERSION_NAME} · ${BuildConfig.VERSION_CODE}", fontFamily = NumericFont, fontSize = 11.sp, color = t.inkFaint)
            Spacer(Modifier.width(8.dp))
            Spacer(Modifier.width(18.dp).height(1.dp).background(t.rule.copy(alpha = 0.6f)))
        }
        Spacer(Modifier.height(8.dp))
        Text("青苗向上，步履在途\n课表、资讯与校园服务的本机助手", fontSize = 11.5.sp, lineHeight = 18.sp, color = t.inkSoft, textAlign = TextAlign.Center)
    }
}

@Composable
private fun rememberAnimScaleOff(): Boolean {
    val ctx = LocalContext.current
    return remember(ctx) {
        runCatching {
            android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f) == 0f
    }
}

private suspend fun jumpToSection(scroll: androidx.compose.foundation.ScrollState, tops: List<Float>, index: Int, inset: Float) {
    if (index !in tops.indices) return
    fun target() = (tops[index] - inset - 48f).coerceAtLeast(0f)
    scroll.scrollTo(target().toInt())
    withFrameNanos { }
    val t2 = target()
    if (kotlin.math.abs(t2 - scroll.value) > 8f) scroll.scrollTo(t2.toInt())
}

private enum class FlowSide { LOCAL, OUT, PULL }

/** 一条泳道：名字 / 落到哪 / 属于本机还是出手机 */
private class FlowLane(val name: String, val to: String, val side: FlowSide)

private val FLOW_LANES = listOf(
    FlowLane("课表 · 成绩 · 考试", "本机缓存", FlowSide.LOCAL),
    FlowLane("登录会话 cookie", "设备密钥加密后存本机", FlowSide.LOCAL),
    FlowLane("地图标注", "默认只存本机", FlowSide.LOCAL),
    FlowLane("匿名使用统计", "计数 / 失败数 / 版本号 / 机型 ABI", FlowSide.OUT),
    FlowLane("账号密码", "仅在学校认证（登录或自动重登）时发往 pass.syau.edu.cn", FlowSide.OUT),
    FlowLane("地图标注导出", "你主动发送后才离开手机", FlowSide.OUT),
    FlowLane("更新包", "下载后交系统安装器校验", FlowSide.OUT),
    FlowLane("教务系统 URP", "只读拉取（10.2.0.47）", FlowSide.PULL),
    FlowLane("学院官网 · 教务处 PDF", "只读拉取", FlowSide.PULL),
)

@Composable
private fun DataFlowLanes(onLaneTap: () -> Unit = {}) {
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
                Modifier.fillMaxWidth().clickable(onClick = onLaneTap).padding(vertical = 9.dp),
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

@Composable
private fun KvRow(k: String, v: String) {
    val t = InkTokens.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 38.dp)
            .padding(vertical = 8.dp),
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
            .background(t.rule.copy(alpha = 0.18f * InkLevel.scaledAlpha(lv.rule, 1f))),
    )
}
