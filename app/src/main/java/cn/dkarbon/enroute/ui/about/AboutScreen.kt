package cn.dkarbon.enroute.ui.about

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.BuildConfig
import cn.dkarbon.enroute.ui.common.MathFigure
import cn.dkarbon.enroute.ui.kit.ENR_LEAF_TOTAL_MS
import cn.dkarbon.enroute.ui.kit.EnrLeafBirdIcon
import cn.dkarbon.enroute.ui.kit.enrLeafRevealAt
import cn.dkarbon.enroute.ui.settings.LauncherIcons
import cn.dkarbon.enroute.ui.settings.UpdateSection
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.theme.SerifFont
import cn.dkarbon.enroute.ui.timetable.MathBackdropMotion
import cn.dkarbon.enroute.ui.timetable.TtAxis
import cn.dkarbon.enroute.ui.timetable.TtPresets
import cn.dkarbon.enroute.ui.timetable.mathFigureAlpha

/**
 * 关于页（2026-12-26 视觉升级：叶鸟动画保留 + 页面排布与全内容动效）。
 *
 * ## 主人这轮的要求
 * 1. 图标动画本身「设计的可以了」——**图标本体动画原样保留**，不改动它的轨迹与落点；
 * 2. 「整体样式排布不太好，box 之间不要用黑色边框隔离」——全部去掉卡片外框描边，
 *    改用**留白、纸色微差（card 浮在 paper 上）与极淡底影**分层；
 * 3. 「背景也得要有课程表背景的图形」——全页底层挂与课程表同一套 [MathBackdropMotion] 数学图形
 *    （在透明背景上绘制，绝不铺不透明色块挡住它），上面叠一层极淡暖纸薄雾只压近视线而不盖死图形；
 * 4. 「整体的内容设计都要有动效包括折叠打开的效果」：
 *    - 折叠展开/收起全部走 [AnimatedVisibility]（`expandVertically + fadeIn` / `shrinkVertically + fadeOut`）；
 *    - 展开符号 `+` 用 [animateFloatAsState] 平滑旋转 45° 变 `×`；
 *    - 卡片底面与标题颜色随展开平滑过渡（`animateColorAsState`）；
 *    - 统计格、标题与卡片进场错峰浮起；
 * 5. 「图标周围设计动态效果」——围绕图标持续轻柔运转的**双层反向虚线轨道环 + 巡轨小光点 + 呼吸光晕**。
 *
 * ## 重播契约（不变）
 * 图标入场与周围光效只在进入本页这一次推进；页内展开/收起卡片只改 `openCards`，**绝不重播图标动画**。
 */
private val HERO_TINTS = listOf(Color(0xFFFBF8F2), Color(0xFFFAF5EE), Color(0xFFF7F7F0), Color(0xFFFCF7F1))

internal object AboutSessionSeed {
    private var counter: Long = 0L

    @Synchronized
    fun next(): Long {
        counter += 1L
        val mix = System.nanoTime() xor (System.currentTimeMillis() shl 13) xor (counter * 0x9E3779B1L)
        return mix and 0x7FFFFFFFFFFFFFFFL
    }
}

@Composable
fun AboutScreen() {
    val seed = remember { AboutSessionSeed.next() }
    key(seed) {
        AboutLeafSession(seed = seed)
    }
}

@Composable
private fun AboutLeafSession(seed: Long) {
    val t = InkTokens.current
    val ctx = LocalContext.current
    val repo = "https://github.com/Starzzb/SYAU-enroute"
    val scroll = rememberScrollState()

    val animScaleOff = remember(ctx) {
        runCatching {
            android.provider.Settings.Global.getFloat(
                ctx.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        }.getOrDefault(1f) == 0f
    }

    // 图标入场时钟（进入本页播一次即停，页内任何操作不动它）
    val animState = remember { androidx.compose.animation.core.Animatable(if (animScaleOff) ENR_LEAF_TOTAL_MS else 0f) }
    LaunchedEffect(seed, animScaleOff) {
        if (animScaleOff) {
            animState.snapTo(ENR_LEAF_TOTAL_MS)
        } else {
            animState.snapTo(0f)
            animState.animateTo(
                targetValue = ENR_LEAF_TOTAL_MS,
                animationSpec = tween(durationMillis = ENR_LEAF_TOTAL_MS.toInt(), easing = LinearEasing),
            )
        }
    }

    var openCards by remember { mutableStateOf(setOf(0)) }

    fun open(url: String) {
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    val anim = animState.value
    val figureCount = MathFigure.entries.size - 1

    // 用与课程表一致的全页底层背景图形：底层铺纸色（透明部分由外层纸色透出），数学图形画在纸色之上
    Box(
        Modifier
            .fillMaxSize()
            .background(t.paper)
            .testTag("AboutLeafRoot"),
    ) {
        // ① 课程表同款数学图形背景（与课表默认超立方体同一渲染器，淡浓 = 1「中」档，全程自转、不占输入）
        MathBackdropMotion(
            modifier = Modifier.fillMaxSize(),
            color = if (t.isDark) t.ink else t.outlineStrong,
            alpha = mathFigureAlpha(1, t.isDark),
            figure = MathFigure.TESSERACT,
            periodSeconds = 30f,
        )

        // ② 顶部标题（浮在背景图形之上）
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.height(2.dp))
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(scroll)
                    .padding(horizontal = 18.dp)
                    .padding(top = 8.dp, bottom = 36.dp),
            ) {
                // ── Hero：无框留白舞台 + 图标周围持续运转的双层轨道光晕 ──
                HeroStage(seed = seed, anim = anim, heroTint = HERO_TINTS[(seed % HERO_TINTS.size).toInt()], animScaleOff = animScaleOff)

                // ── 本版更新说明（直接展示当前版本 changelog，点卡片无动作，纯展示） ──
                SectionLabel("本版更新说明", anim, startMs = 1320f)
                ReleaseNoteCard(anim = anim)

                // ── 这一代成果：无框四列数字栏 ──
                SectionLabel("这一代成果", anim, startMs = 1380f)
                StatRow(
                    stats = listOf(
                        "${TtAxis.sizes.size}" to "形态轴",
                        "${TtPresets.ALL.size}" to "外观预设",
                        "$figureCount" to "数学图形",
                        "${LauncherIcons.ALL.size}" to "图标配色",
                    ),
                    reveal = enrLeafRevealAt(anim, 1440f),
                )

                // ── 关于与说明：无边框折叠卡（展开/收起全走 AnimatedVisibility） ──
                SectionLabel("关于与说明", anim, startMs = 1560f)

                FoldCard(
                    no = "01", title = "版本与构建",
                    open = 0 in openCards, onToggle = { openCards = toggleSet(openCards, 0) },
                    tag = "AboutLeafCard_0", reveal = enrLeafRevealAt(anim, 1640f),
                ) {
                    Kv("版本号", BuildConfig.VERSION_NAME)
                    Kv("构建号", "${BuildConfig.VERSION_CODE}")
                    Kv("commit", BuildConfig.GIT_COMMIT.takeIf { it.isNotBlank() }?.take(7) ?: "—")
                    Kv("构建日期", BuildConfig.BUILD_TIME.takeIf { it.isNotBlank() } ?: "—")
                    Kv("项目许可", "MIT License")
                }

                FoldCard(
                    no = "02", title = "更新与源代码",
                    open = 1 in openCards, onToggle = { openCards = toggleSet(openCards, 1) },
                    tag = "AboutLeafCard_1", reveal = enrLeafRevealAt(anim, 1700f),
                ) {
                    Text(
                        "检查应用内更新：查询 → 下载 → 校验 → 交系统安装器安装。",
                        fontSize = 11.5.sp, lineHeight = 18.sp, color = t.inkSoft,
                    )
                    Spacer(Modifier.height(6.dp))
                    UpdateSection()
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "github.com/Starzzb/SYAU-enroute（开源 MIT） ›",
                        fontSize = 11.5.sp, fontFamily = NumericFont, color = t.brick, fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(t.brick.copy(alpha = 0.08f))
                            .clickable { open(repo) }
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                            .fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                }

                FoldCard(
                    no = "03", title = "数据来源",
                    open = 2 in openCards, onToggle = { openCards = toggleSet(openCards, 2) },
                    tag = "AboutLeafCard_2", reveal = enrLeafRevealAt(anim, 1760f),
                ) {
                    BodyText(
                        "课表 / 考试 / 成绩 / 空闲教室 / 教师：沈阳农业大学本科教务系统（URP，校内网 10.2.0.47）。\n" +
                            "培养方案：教务处《2023 / 2024 / 2025 级本科人才培养方案》PDF。\n" +
                            "课程大纲：教务系统在线教学大纲（首次登录后后台按需下载本人课程并只存本机缓存；点开也可单门下载；教务未填写时如实提示）。\n" +
                            "教师公开信息：各学院官网（VSB 站群）。\n" +
                            "校园地图：校园规划示意图矢量化后的图块，标注由使用者共同补充。",
                    )
                }

                FoldCard(
                    no = "04", title = "凭据与隐私",
                    open = 3 in openCards, onToggle = { openCards = toggleSet(openCards, 3) },
                    tag = "AboutLeafCard_3", reveal = enrLeafRevealAt(anim, 1820f),
                ) {
                    BodyText(
                        "· 学校统一身份学号与密码默认经设备密钥加密保存在本机，用于教务、校园网及图书馆会话过期后的自动重登尝试；可在设置里关闭并删除。需要认证时只发往学校认证页 pass.syau.edu.cn。\n" +
                            "· 登录会话（Cookie）与图书馆门户会话令牌同样加密后只存本机；「清除所有数据」会连密钥一起销毁。\n" +
                            "· 地图标注默认只存本机；只有你主动导出发送后才离开手机。本 App 不申请定位权限。\n" +
                            "· 匿名使用统计默认开启：只上传功能使用次数、失败次数、版本号与机型 ABI，不含学号、姓名、课程名、搜索词或坐标；可在「设置 → 数据」随时关闭并清空排队记录。",
                    )
                }

                FoldCard(
                    no = "05", title = "免责与许可",
                    open = 4 in openCards, onToggle = { openCards = toggleSet(openCards, 4) },
                    tag = "AboutLeafCard_4", reveal = enrLeafRevealAt(anim, 1880f),
                ) {
                    BodyText(
                        "本 App 是非官方的个人项目，与沈阳农业大学及其任何部门无关，未获授权或认可。\n" +
                            "所有数据取自公开可访问的校内页面，解析结果可能有误、可能因学校改版失效；一切以教务系统与学院官网原文为准。涉及考试、学分、毕业等事项请勿据此决策。\n\n" +
                            "许可：项目采用 MIT License（可自由使用、修改与分发，请保留版权声明；不提供担保）。个人非官方项目，数据以教务与学院通知原文为准。\n" +
                            "开源依赖与素材：Kotlin · Jetpack Compose · kotlinx.serialization · kotlinx-coroutines（Apache-2.0）；Brotli（Apache-2.0）；木鱼图形来自 IvanHanloth/wooden-fish（MIT）；食物图标来自 Twemoji / jdecked/twemoji（CC-BY 4.0）；IBM Plex Mono（OFL-1.1）；题签字形 Noto Serif SC（OFL-1.1）。GitHub 名称与图标归 GitHub, Inc. 所有，仅用于指向本仓库链接。",
                    )
                }

                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Made with Kotlin & Jetpack Compose", fontSize = 10.5.sp, color = t.inkFaint)
                    Spacer(Modifier.weight(1f))
                    Text("核 · m${BuildConfig.VERSION_CODE}", fontSize = 10.sp, fontFamily = NumericFont, color = t.brick)
                }
            }
        }
    }
}

internal fun toggleSet(current: Set<Int>, index: Int): Set<Int> =
    if (index in current) current - index else current + index

/**
 * 无框留白 Hero 舞台：
 * - 中央是图标本体（三叶随风飘来，落位后不改动）；
 * - 图标**周围**有持续轻柔动态：外层慢转正虚线轨道 + 反向慢转墨点虚线环 + 3 颗巡轨小光点（陶红/墨紫）+ 呼吸光晕；
 * - 合成瞬间一圈微光环向外扩散淡出。
 */
@Composable
private fun HeroStage(seed: Long, anim: Float, heroTint: Color, animScaleOff: Boolean) {
    val t = InkTokens.current
    val inf = rememberInfiniteTransition(label = "iconAura")
    val spinA by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(28_000, easing = LinearEasing)), label = "spinA")
    val spinB by inf.animateFloat(360f, 0f, infiniteRepeatable(tween(19_000, easing = LinearEasing)), label = "spinB")
    val breathe by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(3_400, easing = LinearEasing), RepeatMode.Reverse), label = "breathe")

    val cardIn = enrLeafRevealAt(anim, 0f, 420f)
    val nameIn = enrLeafRevealAt(anim, 1040f)
    val subIn = enrLeafRevealAt(anim, 1120f)
    val tagIn = enrLeafRevealAt(anim, 1200f)

    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().height(214.dp),
            contentAlignment = Alignment.Center,
        ) {
            // 图标周围持续动态效果：双轨道环 + 巡轨光点 + 呼吸晕（画在图标底下的一层）
            Canvas(Modifier.matchParentSize()) {
                val c = Offset(size.width / 2f, size.height / 2f - 2.dp.toPx())
                val rOuter = 92.dp.toPx()
                val rInner = 74.dp.toPx()

                // 呼吸光晕（暖陶红 + 墨紫极淡径向光）
                val pulse = if (animScaleOff) 0.5f else breathe
                drawCircle(
                    brush = androidx.compose.ui.graphics.Brush.radialGradient(
                        colors = listOf(
                            t.brick.copy(alpha = 0.07f + 0.04f * pulse),
                            Color.Transparent,
                        ),
                        center = c,
                        radius = rOuter * (1.05f + 0.08f * pulse),
                    ),
                    radius = rOuter * 1.2f,
                    center = c,
                )

                // 外圈：缓转正虚线轨道 + 巡轨光点
                rotate(degrees = if (animScaleOff) 12f else spinA, pivot = c) {
                    drawCircle(
                        color = t.inkFaint.copy(alpha = 0.30f),
                        radius = rOuter,
                        center = c,
                        style = Stroke(width = 0.9.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 7.dp.toPx()), 0f)),
                    )
                    // 两颗对称小卫星点
                    drawCircle(t.brick.copy(alpha = 0.75f), 2.6.dp.toPx(), center = Offset(c.x + rOuter, c.y))
                    drawCircle(t.brick.copy(alpha = 0.28f), 1.8.dp.toPx(), center = Offset(c.x - rOuter, c.y))
                }

                // 内圈：反向慢转墨点虚线环
                rotate(degrees = if (animScaleOff) 35f else spinB, pivot = c) {
                    drawCircle(
                        color = t.inkSoft.copy(alpha = 0.22f),
                        radius = rInner,
                        center = c,
                        style = Stroke(width = 0.8.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 8.dp.toPx()), 0f)),
                    )
                    drawCircle(t.inkSoft.copy(alpha = 0.45f), 2.dp.toPx(), center = Offset(c.x, c.y - rInner))
                }

                // 合成瞬间的扩散光环（只出现一次，随 anim 结束而消散，不影响后续）
                val flashP = ((anim - 860f) / 700f).coerceIn(0f, 1f)
                if (flashP in 0.001f..0.999f) {
                    drawCircle(
                        color = t.brick.copy(alpha = (1f - flashP) * 0.32f),
                        radius = (58f + 56f * flashP).dp.toPx(),
                        center = c,
                        style = Stroke(width = (2.2f - 1.4f * flashP).dp.toPx()),
                    )
                }
            }

            // 图标本体（104dp 暖纸底圆角徽标，无描边、柔浮在背景图形之上）
            Box(
                Modifier
                    .size(104.dp)
                    .graphicsLayer {
                        val s = 0.95f + 0.05f * cardIn
                        scaleX = s
                        scaleY = s
                        alpha = cardIn
                        transformOrigin = TransformOrigin(0.5f, 0.5f)
                    }
                    .clip(RoundedCornerShape(27.dp))
                    .background(heroTint),
            ) {
                // 徽标本体底色固定为图标配色 #F5F2EB，由 EnrLeafBirdIcon 内部绘制（保留原图标色）
                EnrLeafBirdIcon(ms = anim, seed = seed, modifier = Modifier.fillMaxSize())
            }
        }

        Spacer(Modifier.height(4.dp))
        Text(
            "青途",
            fontFamily = SerifFont,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 8.sp,
            color = t.ink,
            modifier = Modifier
                .padding(start = 8.dp)
                .graphicsLayer { alpha = nameIn; translationY = (1f - nameIn) * 10.dp.toPx() },
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "EnRoute · ${BuildConfig.VERSION_NAME}",
            fontFamily = NumericFont,
            fontSize = 10.5.sp,
            letterSpacing = 2.sp,
            color = t.brick,
            modifier = Modifier.graphicsLayer { alpha = subIn; translationY = (1f - subIn) * 10.dp.toPx() },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "青苗向上，步履在途",
            fontSize = 11.sp,
            color = t.inkSoft,
            modifier = Modifier.graphicsLayer { alpha = tagIn; translationY = (1f - tagIn) * 10.dp.toPx() },
        )
    }
}

/**
 * 当前版本更新说明卡：内容取自 CHANGELOG.md 对应 `0.26.0+m63` 条目（真实发布记录）
 * 与本轮开发版已落地的改动（如实标明「本机构建增量」），不写无源数据。
 */
@Composable
private fun ReleaseNoteCard(anim: Float) {
    val t = InkTokens.current
    val reveal = enrLeafRevealAt(anim, 1380f)
    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = reveal; translationY = (1f - reveal) * 16.dp.toPx() }
            .clip(RoundedCornerShape(16.dp))
            .background(t.card.copy(alpha = 0.88f))
            .padding(horizontal = 16.dp, vertical = 13.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(BuildConfig.VERSION_NAME, fontSize = 12.sp, fontFamily = NumericFont, fontWeight = FontWeight.Bold, color = t.brick)
            Spacer(Modifier.width(8.dp))
            Text("当前版本更新说明", fontSize = 10.sp, color = t.inkFaint)
        }
        Spacer(Modifier.height(8.dp))
        NoteItem("占用明细", "修正源站隐藏预约人姓名时的展示说明（有姓名则原样展示），修复详情底部按钮折行与文字截断。")
        NoteItem("分时占用", "点任意座位可看当天分时占用时间轴与源站实时预约明细，支持空档一键填入与快捷加入候选。")
        NoteItem("组合定时", "定时抢座支持多日期、多时段与每周几/每月几号周期组合：同一波内前一个成功后面不再试，组合模式任一成功后面波次全停。")
        NoteItem("放号对齐", "定时任务对未放号日期自动排到放号日前一日 06:29 执行，支持开启续登跨天周期抢座。")
    }
}

@Composable
private fun NoteItem(tag: String, text: String) {
    val t = InkTokens.current
    Row(Modifier.fillMaxWidth().padding(vertical = 3.5.dp), verticalAlignment = Alignment.Top) {
        Text(tag, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = t.ink, modifier = Modifier.width(62.dp))
        Text(text, fontSize = 11.sp, lineHeight = 17.sp, color = t.inkSoft, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun SectionLabel(title: String, ms: Float, startMs: Float) {    val t = InkTokens.current
    val p = enrLeafRevealAt(ms, startMs)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 16.dp, bottom = 6.dp)
            .graphicsLayer { alpha = p; translationY = (1f - p) * 16.dp.toPx() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, color = t.inkFaint)
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(4.dp).clip(RoundedCornerShape(2.dp)).background(t.brick.copy(alpha = 0.45f)))
    }
}

/** 无框四列统计：只铺纸色微差（半透明纸雾让数字在背景图形上读得清），不画任何黑框/边线 */
@Composable
private fun StatRow(stats: List<Pair<String, String>>, reveal: Float) {
    val t = InkTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = reveal; translationY = (1f - reveal) * 18.dp.toPx() },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        stats.forEach { (n, label) ->
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(t.card.copy(alpha = 0.82f))
                    .padding(vertical = 10.dp, horizontal = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(n, fontSize = 19.sp, fontFamily = NumericFont, fontWeight = FontWeight.Bold, color = t.ink)
                Spacer(Modifier.height(3.dp))
                Text(label, fontSize = 10.sp, color = t.inkFaint, textAlign = TextAlign.Center)
            }
        }
    }
}

/**
 * 无边框折叠卡：
 * - 不画 border，只用半透明纸雾与圆角层次在背景图形上区分；
 * - 展开/收起用 [AnimatedVisibility]（`expandVertically + fadeIn` / `shrinkVertically + fadeOut`）平滑过渡；
 * - 行内 `+` 图标平滑旋转 45° 变 `×`；卡片底面与编号颜色随展开平滑过渡。
 */
@Composable
private fun FoldCard(
    no: String,
    title: String,
    open: Boolean,
    onToggle: () -> Unit,
    tag: String,
    reveal: Float,
    content: @Composable () -> Unit,
) {
    val t = InkTokens.current
    val bgColor by animateColorAsState(
        targetValue = if (open) t.card.copy(alpha = 0.95f) else t.card.copy(alpha = 0.78f),
        animationSpec = tween(240),
        label = "foldBg",
    )
    val rot by animateFloatAsState(
        targetValue = if (open) 45f else 0f,
        animationSpec = tween(260),
        label = "plusRot",
    )
    val titleColor by animateColorAsState(
        targetValue = if (open) t.brick else t.ink,
        animationSpec = tween(240),
        label = "foldTitleColor",
    )

    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 9.dp)
            .graphicsLayer { alpha = reveal; translationY = (1f - reveal) * 18.dp.toPx() }
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .testTag(tag),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(50.dp)
                .clickable(onClick = onToggle)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(no, fontSize = 10.5.sp, fontFamily = NumericFont, fontWeight = FontWeight.Bold, color = t.brick)
            Spacer(Modifier.width(12.dp))
            Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = titleColor)
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .size(24.dp)
                    .graphicsLayer { rotationZ = rot }
                    .drawBehind {
                        val c = size.width / 2f
                        val r = 6.5.dp.toPx()
                        val col = if (open) t.brick else t.inkFaint
                        val sw = 1.5.dp.toPx()
                        drawLine(col, Offset(c - r, c), Offset(c + r, c), sw)
                        drawLine(col, Offset(c, c - r), Offset(c, c + r), sw)
                    },
            )
        }
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(tween(280)) + fadeIn(tween(240)),
            exit = shrinkVertically(tween(220)) + fadeOut(tween(180)),
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun Kv(k: String, v: String) {
    val t = InkTokens.current
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(k, fontSize = 11.5.sp, color = t.inkFaint)
        Text(v, fontSize = 11.5.sp, fontFamily = NumericFont, color = t.ink)
    }
}

@Composable
private fun BodyText(text: String) {
    val t = InkTokens.current
    Text(text, fontSize = 11.5.sp, lineHeight = 18.sp, color = t.inkSoft)
}
