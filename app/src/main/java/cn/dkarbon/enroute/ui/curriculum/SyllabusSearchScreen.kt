package cn.dkarbon.enroute.ui.curriculum

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.data.curriculum.SyllabusCacheLabels
import cn.dkarbon.enroute.data.curriculum.SyllabusCacheMeta
import cn.dkarbon.enroute.data.curriculum.SyllabusCacheState
import cn.dkarbon.enroute.ui.AppState
import cn.dkarbon.enroute.ui.TimetableViewModel
import cn.dkarbon.enroute.ui.kit.InkTinyLoader
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.theme.Space
import cn.dkarbon.enroute.ui.theme.Stroke

/**
 * 课程大纲 —— 「我的已缓存大纲」列表/搜索（2026-12-25 起）。
 *
 * 旧的 2066 门内置索引（拉高 APK 4.19 MB、还可能显示别课旧版正文）已移除。
 * 这里**只展示本机已缓存的本人课程大纲**（来源：登录后按需从教务 `syllabus_show` 下载）：
 * - 搜到/列出的每一门都是自己的课程，正文是该课在教务系统里的真实在线大纲；
 * - 教务明确未填写的条目也列出并标注「教务未填写」，不伪造正文；
 * - 下载失败的条目列出并标注「下载失败 · 可重试」，点进去重试；
 * - 英文大纲默认不批量下载，只在查看时切换英文按需缓存；
 * - 本地搜索不联网、不查全校课程库（未实现全校在线检索，界面如实说明范围）。
 */
@Composable
fun SyllabusSearchScreen(ui: AppState, vm: TimetableViewModel) {
    val t = InkTokens.current
    LaunchedEffect(Unit) { vm.ensureSyllabusCache() }

    val all = ui.syllabusCache.filter { it.lang == "dg" }
    val cachedCount = all.count { it.state == SyllabusCacheState.READY }
    val missingCount = all.count { it.state == SyllabusCacheState.MISSING_ON_SERVER }
    val failedCount = all.count { it.state == SyllabusCacheState.FAILED }
    val rows = ui.syllabusList

    // 打成一片的逐键筛选：停手 600 ms 才记一条（仅长度档与结果档，搜索词原文不入遥测）
    LaunchedEffect(ui.syllabusQuery, rows.size) {
        if (ui.syllabusQuery.isBlank()) return@LaunchedEffect
        kotlinx.coroutines.delay(600)
        cn.dkarbon.enroute.data.telemetry.Telemetry.record(
            "syllabus.search",
            mapOf(
                "qlen" to cn.dkarbon.enroute.data.telemetry.Telemetry.bucketQueryLength(ui.syllabusQuery.length),
                "results" to cn.dkarbon.enroute.data.telemetry.Telemetry.bucketResults(rows.size),
            ),
        )
    }

    Column(Modifier.fillMaxSize()) {
        // ── 搜索（只筛本机缓存）──
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextField(
                value = ui.syllabusQuery,
                onValueChange = vm::setSyllabusQuery,
                singleLine = true,
                placeholder = {
                    Text(
                        "在我的已缓存大纲里搜索：课程名或课程号",
                        fontSize = 12.sp, color = t.inkFaint,
                    )
                },
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, color = t.ink),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = t.card,
                    unfocusedContainerColor = t.card,
                    focusedIndicatorColor = t.primary,
                    unfocusedIndicatorColor = t.outline,
                    cursorColor = t.primary,
                ),
            )
            Spacer(Modifier.width(Space.xs))
            if (ui.syllabusSyncRunning) {
                TextButton(onClick = { vm.cancelSyllabusSync() }) {
                    Text("停止", fontSize = 11.5.sp, color = t.inkSoft)
                }
            } else {
                TextButton(onClick = { vm.startSyllabusSync(manual = true) }) {
                    Text("同步", fontSize = 11.5.sp, color = t.primary, fontWeight = FontWeight.Bold)
                }
            }
        }

        // ── 缓存/同步状态行 ──
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                when {
                    ui.syllabusSyncRunning -> Text(
                        ui.syllabusSyncMsg.ifBlank { "正在后台下载你的课程大纲…" },
                        fontSize = 10.5.sp, lineHeight = 15.sp, color = t.inkSoft,
                    )
                    ui.syllabusSyncMsg.isNotBlank() -> Text(
                        ui.syllabusSyncMsg,
                        fontSize = 10.5.sp, lineHeight = 15.sp, color = t.inkSoft,
                    )
                    ui.syllabusCacheMsg.isNotBlank() -> Text(
                        ui.syllabusCacheMsg,
                        fontSize = 10.5.sp, lineHeight = 15.sp, color = t.inkSoft,
                    )
                    else -> Text(
                        "本机已缓存 $cachedCount 门 · 教务未填写 $missingCount 门" +
                            if (failedCount > 0) " · 失败 $failedCount 门" else "",
                        fontSize = 10.5.sp, lineHeight = 15.sp, color = t.inkFaint,
                    )
                }
            }
            if (ui.syllabusSyncRunning && ui.syllabusSyncTotal > 0) {
                Text(
                    "${ui.syllabusSyncDone} / ${ui.syllabusSyncTotal}",
                    fontSize = 10.sp, color = t.inkFaint, fontFamily = NumericFont,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth().height(Stroke.hairline).background(t.rule))

        // ── 列表 ──
        when {
            ui.syllabusCacheLoading && rows.isEmpty() -> Box(
                Modifier.fillMaxSize().padding(Space.xxl),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    InkTinyLoader()
                    Spacer(Modifier.width(8.dp))
                    Text("正在读本机大纲缓存…", fontSize = 11.5.sp, color = t.inkSoft)
                }
            }

            rows.isEmpty() -> Box(
                Modifier.fillMaxSize().padding(Space.xxl),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (ui.syllabusQuery.isNotBlank()) {
                        "本机已缓存的大纲里没有匹配的课程。\n这里只搜索我的已缓存内容，不查全校课程库，也不会显示别人的大纲。"
                    } else {
                        "本机还没有缓存任何大纲。\n登录成功后会自动在后台下载你的课程大纲；也可以点右上角「同步」立即开始。"
                    },
                    fontSize = 11.5.sp,
                    lineHeight = 18.sp,
                    color = t.inkSoft,
                    textAlign = TextAlign.Center,
                )
            }

            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = Space.l, end = Space.l, top = Space.s, bottom = Space.xxl,
                ),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                items(rows, key = { it.kch + "|" + it.lang }) { m ->
                    CachedSyllabusRow(m) { vm.openSyllabus(m.kch, m.courseName, from = "search") }
                }
                item(key = "scope") {
                    Spacer(Modifier.height(Space.s))
                    Text(
                        "范围：只列本机已缓存的本人课程大纲（中文）。来源：教务在线大纲 syllabus_show；" +
                            "英文大纲在查看时切到英文才按需下载。教务未填写的课程如实标注，不借用别课正文。",
                        fontSize = 9.5.sp,
                        lineHeight = 14.sp,
                        color = t.inkFaint,
                    )
                }
            }
        }
    }
}

@Composable
private fun CachedSyllabusRow(m: SyllabusCacheMeta, onClick: () -> Unit) {
    val t = InkTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(t.key)
            .clickable(onClickLabel = "打开 ${m.courseName.ifBlank { m.kch }} 的大纲", onClick = onClick)
            .padding(horizontal = Space.m, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                m.courseName.ifBlank { "（课程名暂缺）" },
                fontSize = 13.sp, color = t.ink, fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    listOfNotNull(
                        m.kch,
                        SyllabusCacheLabels.stateLabel(m),
                        m.gradeLabel.takeIf { it.isNotBlank() },
                    ).joinToString(" · "),
                    fontSize = 9.5.sp,
                    color = if (m.state == SyllabusCacheState.FAILED) t.inkSoft else t.inkFaint,
                    fontFamily = NumericFont,
                )
            }
        }
        Spacer(Modifier.width(Space.xs))
        Text("›", fontSize = 15.sp, color = t.inkFaint)
    }
}
