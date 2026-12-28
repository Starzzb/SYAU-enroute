package cn.dkarbon.enroute.ui.map

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.data.map.MapEdits
import cn.dkarbon.enroute.data.map.MapEditsStore
import cn.dkarbon.enroute.data.map.MapDataset
import cn.dkarbon.enroute.data.map.MapEditsOps
import cn.dkarbon.enroute.data.map.MapFeature
import cn.dkarbon.enroute.data.map.MapFieldOverride
import cn.dkarbon.enroute.data.map.MapGeometry
import cn.dkarbon.enroute.data.map.MapHit
import cn.dkarbon.enroute.data.map.MapLayers
import cn.dkarbon.enroute.data.map.MapPackage
import cn.dkarbon.enroute.data.map.MapProjection
import cn.dkarbon.enroute.data.map.MapTransform
import cn.dkarbon.enroute.ui.AppState
import cn.dkarbon.enroute.ui.TimetableViewModel
import cn.dkarbon.enroute.ui.theme.InkTokenSet
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.theme.Space
import cn.dkarbon.enroute.ui.theme.Stroke as StrokeTokens
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * 校园地图 v1（票 12）—— Compose Canvas 自绘，**不引地图库**、不打网络、不做 GPS。
 *
 * ## 两件事
 * 1. **看图**：默认 B 模式（`base@1x.webp` 当底 + 极淡热区）；A 模式纯矢量（按要素 `color`/`colorGroup` 上色）。
 *    热区的 alpha / 描边全部读 `manifest.style`，**不写死**。
 * 2. **标注**（本票核心）：点要素 → 底部可编辑面板（名称 / 类别 / **自定义字段**）。
 *    改一次存一次，落 `filesDir/map/edits.json`；「导出标注」把 asset + edits 合并成 GeoJSON + CSV。
 *
 * ## 三个已踩过的坑（都在数据层处理）
 * y 轴翻转 [MapTransform.screenY]、等比映射 [MapProjection.fit]、小面点不中 [MapHit.pickOrNearest] 的 24dp 兜底。
 */

@Composable
fun CampusMapScreen(ui: AppState, vm: TimetableViewModel) {
    val t = InkTokens.current
    val ctx = LocalContext.current
    val density = LocalDensity.current

    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var showLegend by remember { mutableStateOf(true) }
    var vectorOnly by remember { mutableStateOf(false) }
    var baseBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var deletingField by remember { mutableStateOf<String?>(null) }
    var controlsVisible by remember { mutableStateOf(false) }
    var lastGestureAt by remember { mutableLongStateOf(0L) }

    // ── 浮层三档（m31 F1）──
    var sheetDetent by remember { mutableIntStateOf(MapSheet.DEFAULT) }
    var sheetDragging by remember { mutableStateOf(false) }
    var sheetDragFraction by remember { mutableFloatStateOf(MapSheet.DETENTS[MapSheet.DEFAULT]) }

    // ── 保存回执（F3）与导出致谢（F4）──
    var savedAt by remember { mutableStateOf("") }
    var thanksSeq by remember { mutableLongStateOf(0L) }
    var thanksOn by remember { mutableStateOf(false) }

    // 量出来的两个位置：画布底边、根布局顶边（都在 boundsInRoot 坐标系里）
    var rootTopPx by remember { mutableFloatStateOf(0f) }
    var canvasBottomPx by remember { mutableFloatStateOf(0f) }

    val sheetFraction by animateFloatAsState(
        targetValue = if (sheetDragging) sheetDragFraction else MapSheet.DETENTS[sheetDetent],
        animationSpec = tween(if (sheetDragging) 0 else MapSheet.SNAP_MS),
        label = "sheetFraction",
    )

    LaunchedEffect(Unit) { if (ui.mapPackage == null) vm.openCampusMap() }

    // 顶部控件：最后一次地图手势后 2.5s 无操作就淡出（重按手势会取消上一轮计时）
    LaunchedEffect(lastGestureAt) {
        if (lastGestureAt > 0L) {
            kotlinx.coroutines.delay(MapViewRules.CONTROLS_IDLE_MS)
            controlsVisible = false
        }
    }

    // 底图位图（只读一次；换包时重读）
    LaunchedEffect(ui.mapPackage?.manifest?.version, ui.mapPackage?.baseFile) {
        val name = ui.mapPackage?.baseFile.orEmpty()
        baseBitmap = if (name.isBlank()) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                cn.dkarbon.enroute.data.map.MapPackageLoader(ctx.applicationContext).openBase(name)?.use {
                    android.graphics.BitmapFactory.decodeStream(it)?.asImageBitmap()
                }
            }.getOrNull()
        }
    }

    // 导出：ACTION_CREATE_DOCUMENT 另存（GeoJSON / CSV 各一个）
    // 返回是否真的写成功 —— 写盘成功才算「导出成功」，才配得到那句谢谢。
    fun writeTo(uri: android.net.Uri?, content: String): Boolean {
        if (uri == null || content.isEmpty()) return false
        val ok = runCatching {
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
            true
        }.getOrDefault(false)
        if (ok) thanksSeq = thanksSeq + 1
        return ok
    }
    // ── 参与共建（票 23）：入口就在地图页，不用滚到设置里去翻 ──
    // 状态与设置页同一个 store，天然同步；上传走 MapUploader（一次同意，之后导出直接上云）
    val uploader = remember { cn.dkarbon.enroute.data.map.MapUploader(ctx.applicationContext) }
    var contributeOn by remember { mutableStateOf(uploader.isEnabled()) }
    var askContribute by remember { mutableStateOf(false) }
    var exportHint by remember { mutableStateOf("") }
    val exportScope = androidx.compose.runtime.rememberCoroutineScope()

    val saveGeo = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/geo+json"),
    ) { uri -> writeTo(uri, ui.mapExportGeoJson) }
    val saveCsv = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri -> writeTo(uri, ui.mapExportCsv) }

    // 导入标注（m32）：读导出过的 GeoJSON，合并进本机 edits —— 换签名卸载重装后靠它把标注带回来
    val openGeo = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val text = runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }.getOrNull()
            if (text.isNullOrBlank()) {
                exportHint = "这个文件读不出来（没权限或不是文本）"
            } else {
                vm.importMapAnnotations(text)
                cn.dkarbon.enroute.data.telemetry.Telemetry.record("map.edit.import", mapOf("ok" to "true"))
            }
        }
    }

    val pkg = ui.mapPackage
    val manifest = pkg?.manifest
    val selected = pkg?.features?.firstOrNull { it.id == ui.mapSelectedId }

    // ── 导出（F3/F4）：与原「导出标注」同一套动作，只是搬到常驻操作区 ──
    fun exportNow() {
        vm.exportMapAnnotations()
        val ver = manifest?.version.orEmpty()
        val count = ui.mapEdits.features.size
        when {
            !contributeOn -> {
                // 未开启共建：仍允许点「同步」拉取别人的共享标注；导出只存本地并给一句极简状态（不弹说明文）
                exportHint = "已存本地 · 共建未开启（点底部「同步」可拉取共享标注）"
                if (count > 0) thanksSeq = thanksSeq + 1
            }
            ver.isBlank() -> exportHint = "地图包还没加载完"
            else -> {
                exportHint = "正在上传并拉取共享…"
                if (count > 0) thanksSeq = thanksSeq + 1
                exportScope.launch {
                    val msg = vm.syncAndUploadMapAnnotations()
                    exportHint = msg
                    cn.dkarbon.enroute.data.telemetry.Telemetry.record(
                        "map.edit.export",
                        mapOf("format" to "geojson", "faces" to cn.dkarbon.enroute.data.telemetry.Telemetry.bucketCount(ui.mapEdits.features.size)),
                    )
                }
            }
        }
    }

    // ── 保存（F3）：写盘成功，按钮就地换成「已保存 · HH:mm」，5s 后回到可点 ──
    val editsStore = remember { MapEditsStore(ctx.applicationContext) }
    val saveScope = androidx.compose.runtime.rememberCoroutineScope()
    fun saveNow() {
        if (savedAt.isNotEmpty()) return
        val batch = ui.mapEdits
        saveScope.launch {
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                editsStore.write(batch)
            }
            if (ok) {
                // 保存 = 写本机；若共建已开启则顺手把标注上传服务器并拉取最新共享数据集（结果在浮层提示）
                if (contributeOn) {
                    exportScope.launch {
                        exportHint = vm.syncAndUploadMapAnnotations()
                    }
                }
                // 标注是用户真花时间画的东西：只记规模（面数/字段数/自定义类别数），坐标与文字一概不出门
                // features 是 Map<id, MapEdit>：kind 是标注类别，fields 是用户自己填的键值对
                val edits = batch.features.values
                val kinds = edits.map { it.kind }.filter { it.isNotBlank() }.distinct().size
                val fields = edits.flatMap { it.fields.keys }.distinct().size
                cn.dkarbon.enroute.data.telemetry.Telemetry.record(
                    "map.edit.save",
                    mapOf(
                        "faces" to cn.dkarbon.enroute.data.telemetry.Telemetry.bucketCount(batch.features.size),
                        "fields" to when {
                            fields <= 1 -> "1"
                            fields <= 5 -> "2-5"
                            else -> "6+"
                        },
                        "custom_kinds" to when {
                            kinds <= 0 -> "0"
                            kinds <= 2 -> "1-2"
                            else -> "3+"
                        },
                    ),
                )
                savedAt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA)
                    .format(java.util.Date())
            }
        }
    }

    LaunchedEffect(savedAt) {
        if (savedAt.isEmpty()) return@LaunchedEffect
        kotlinx.coroutines.delay(MapSaved.HOLD_MS)
        savedAt = ""
    }

    // 致谢浮行：一次导出触发一次，2.5s 自己淡出（再点导出会重新计时）
    LaunchedEffect(thanksSeq) {
        if (thanksSeq == 0L) return@LaunchedEffect
        thanksOn = true
        kotlinx.coroutines.delay(MapThanks.HOLD_MS)
        thanksOn = false
    }

    // ── 共享数据集：订阅 VM 的 StateFlow（拉完立即重组面板），初次进入读本地缓存并按 5 分钟窗口后台拉一次 ──
    val appCtx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val datasetClient = remember { cn.dkarbon.enroute.data.map.MapDatasetClient(appCtx) }
    val vmDataset by vm.mapDatasetState.collectAsStateWithLifecycle()
    var dataset by remember { mutableStateOf(vmDataset ?: datasetClient.current()) }
    LaunchedEffect(vmDataset) {
        if (vmDataset != null) dataset = vmDataset
    }
    var syncing by remember { mutableStateOf(false) }
    var syncNote by remember { mutableStateOf("") }
    val syncScope = androidx.compose.runtime.rememberCoroutineScope()

    LaunchedEffect(manifest?.version) {
        val ver = manifest?.version.orEmpty()
        if (ver.isNotBlank() && MapDataset.shouldPull(System.currentTimeMillis(), datasetClient.lastCheckAt())) {
            vm.syncMapDataset(force = false)
            dataset = vm.mapDatasetState.value ?: datasetClient.current()
        }
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().onGloballyPositioned {
            val top = it.boundsInRoot().top
            if (abs(rootTopPx - top) > 0.5f) rootTopPx = top
        },
    ) {
        val rootHPx = with(density) { maxHeight.toPx() }
        val barHPx = with(density) { MapActionBar.H.toPx() }
        val sheetBasisPx = (rootHPx - barHPx).coerceAtLeast(1f)

        // 拖动：跟手（tween(0)）→ 松手吸最近一档；拖动中不写 sheetDetent，免得每像素重建目标
        val onSheetDragStart: () -> Unit = {
            if (!sheetDragging) {
                sheetDragFraction = sheetFraction
                sheetDragging = true
            }
        }
        val onSheetDragBy: (Float) -> Unit = { dyPx ->
            // 起手基准是「当前动画值」；列表把余量让给浮层时 onDragStart 可能还没轮到
            // （同一个手势里 pre-scroll 先于 snapshotFlow 的回调），这里自愈一次
            val base = if (sheetDragging) sheetDragFraction else sheetFraction
            sheetDragFraction = (base - dyPx / sheetBasisPx)
                .coerceIn(MapSheet.DETENTS.first(), MapSheet.DETENTS.last())
            sheetDragging = true
        }
        val onSheetDragStop: () -> Unit = {
            sheetDetent = MapSheet.nearest(sheetDragFraction)
            sheetDragging = false
            cn.dkarbon.enroute.data.telemetry.Telemetry.record(
                "map.sheet.detent",
                mapOf("detent" to "%.2f".format(MapSheet.DETENTS[sheetDetent])),
            )
        }

        // 底部预留操作条的高度：地图/提示都落在操作条之上，不会被压住
        Column(Modifier.fillMaxSize().imePadding().padding(bottom = MapActionBar.H)) {
        // ── 顶栏 ──
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("校园地图", fontSize = 14.sp, color = t.ink, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(Space.s))
            Text(
                if (pkg != null && pkg.hasBase && !vectorOnly) "底图+热区" else "纯矢量",
                fontSize = 9.5.sp,
                color = t.inkFaint,
            )
            Spacer(Modifier.weight(1f))
            SmallButton(if (showLegend) "收起图例" else "图例") { showLegend = !showLegend }
            Spacer(Modifier.width(Space.xs))
            SmallButton(if (vectorOnly) "用底图" else "用矢量") { vectorOnly = !vectorOnly }
        }

        // 版本与来源：**常显**，样例/真数据一眼可辨
        Text(
            pkg?.creditLine ?: ui.mapMsg,
            fontSize = 9.sp,
            lineHeight = 13.sp,
            color = t.inkFaint,
            modifier = Modifier.padding(horizontal = Space.l, vertical = 1.dp),
        )
        if (ui.mapMsg.isNotBlank() && pkg != null) {
            Text(
                ui.mapMsg,
                fontSize = 9.5.sp,
                lineHeight = 14.sp,
                color = t.primary,
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = 1.dp),
            )
        }
        // 孤立标注：换图后 id 对不上 —— 绝不静默丢弃
        if (ui.mapOrphans.isNotEmpty()) {
            Text(
                "有 ${ui.mapOrphans.size} 条标注在新版地图里找不到对应要素（${ui.mapOrphans.take(4).joinToString("、")}" +
                    if (ui.mapOrphans.size > 4) "…" else "" + "）—— 已保留，不会被删",
                fontSize = 9.5.sp,
                lineHeight = 14.sp,
                color = t.primary,
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = 1.dp),
            )
        }

        Box(Modifier.fillMaxWidth().height(StrokeTokens.hairline).background(t.rule))

        // ── 地图区：高度锁成「宽度 ÷ 图幅宽高比」，不再撑满屏幕 ──
        // 竖屏把 1024×648 塞满整块剩余高度会上下各留一大片空白，所以按图幅比例定高，
        // 省下来的纵向空间给「图例」和一行操作提示。取 min()：宁可少留白，不让图溢出。
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val aspect = remember(manifest) {
                val b = manifest?.bbox.orEmpty()
                if (b.size == 4 && b[3] > b[1]) ((b[2] - b[0]) / (b[3] - b[1])).toFloat()
                else 1024f / 648f
            }
            val reserved = if (showLegend) 92.dp else 20.dp
            val mapH = minOf(maxWidth / aspect, (maxHeight - reserved).coerceAtLeast(140.dp))
            val cw = with(density) { maxWidth.toPx() }
            val ch = with(density) { mapH.toPx() }

            val base = remember(manifest, cw, ch) {
                MapProjection.fit(manifest?.bbox.orEmpty(), cw, ch, padding = 2f)
            }
            val transform = MapProjection.withUser(base, zoom.toDouble(), panX, panY, cw, ch)
            // 命中/双击回调里读「最新」的变换与要素：不能进 pointerInput 的 key（否则每帧重建，见下）
            val transformNow = androidx.compose.runtime.rememberUpdatedState(transform)
            val featuresNow = androidx.compose.runtime.rememberUpdatedState(pkg?.features.orEmpty())
            val features = pkg?.features.orEmpty()
            val paths = remember(pkg) { features.map { it to buildPath(it) } }
            val groups = remember(manifest, pkg) { manifest?.let { MapLayers.split(it, features) } }

            // 可拖边界 = (缩放后内容 − 画布)/2 + **视野余量 35%**
            //   · 前半段旧公式 cw*(zoom-1)/2 只在「内容正好铺满画布」时才对（fit 是留边居中的）
            //   · 后半段是 pan padding：让四角地块也能被拖到视野中部（主人 2026-11-14 的建议）
            val bboxW = (manifest?.bbox?.let { it[2] - it[0] } ?: 1024.0).toFloat()
            val bboxH = (manifest?.bbox?.let { it[3] - it[1] } ?: 648.0).toFloat()
            val limitX = MapViewRules.panLimit(
                bboxW * base.scale.toFloat() * zoom, cw, MapViewRules.viewMargin(cw),
            )
            val limitY = MapViewRules.panLimit(
                bboxH * base.scale.toFloat() * zoom, ch, MapViewRules.viewMargin(ch),
            )

            /** 越界衰减（拖过头只留 35%，松手再弹回） */
            fun overdrag() {
                panX = MapViewRules.applyOverdrag(panX, limitX)
                panY = MapViewRules.applyOverdrag(panY, limitY)
            }

            /** 立刻夹回边界（双击 / 重置视图用） */
            fun clampPan() {
                panX = MapViewRules.clampToBounds(panX, limitX)
                panY = MapViewRules.clampToBounds(panY, limitY)
            }

            // 回弹**只在所有手指抬起后**发生（见下面的 awaitEachGesture）：
            // 以前用「停手 140ms 近似手势结束」，慢速拖动会被误判 → 画面被拉回（主人报的"会回弹"）。
            val limitsNow = androidx.compose.runtime.rememberUpdatedState(limitX to limitY)

            // 点击门控（票 18 复测：双击会顺带选中地块、弹出属性面板）。
            // `detectTapGestures` 与我们自管的手势流同时存在时，第一下抬手就被判成单击 ——
            // 现在改成**自己判**：抬手后先等 300ms，期间有第二下 → 双击缩放且**不选中**。
            val tapLastAt = remember { androidx.compose.runtime.mutableLongStateOf(0L) }
            val tapLastPos = remember {
                androidx.compose.runtime.mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)
            }
            val tapPending = remember {
                androidx.compose.runtime.mutableStateOf<kotlinx.coroutines.Job?>(null)
            }
            val tapSlopPx = with(density) { MapViewRules.TAP_SLOP_DP.dp.toPx() }
            val doubleTapSlopPx = with(density) { MapViewRules.DOUBLE_TAP_SLOP_DP.dp.toPx() }

            /** 任何拖动 / 缩放 / 双击都算「碰过地图」→ 顶部控件淡入并重置 2.5s 倒计时 */
            fun noteGesture() {
                lastGestureAt = System.currentTimeMillis()
                controlsVisible = true
            }

            // 回弹动画必须跑在普通协程里：`awaitEachGesture` 的受限挂起作用域不能直接调 animate
            val uiScope = androidx.compose.runtime.rememberCoroutineScope()

            /** 轻推门槛：100dp/s 以下直接停，不做「漂移」 */
            val flingMinPx = with(density) { MapViewRules.FLING_MIN_SPEED_DP_S.dp.toPx() }


            // 所有后台位移任务（甩动 / 回弹 / 选中框选）统一放进同一个 Job 槽：
            // 新手指按下第一刻立刻 cancel，绝不出现「手指往左拖、后台惯性还在往右推」的反向拉扯。
            val motionJob = remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

            fun cancelMotion() {
                motionJob.value?.cancel()
                motionJob.value = null
            }

            /** 松手回弹：把越界的那点位移用 200ms 动画夹回边界（**只在所有手指抬起后调用**） */
            fun snapBack() {
                val (lx, ly) = limitsNow.value
                val cappedX = MapViewRules.rubberCap(panX, lx)
                val cappedY = MapViewRules.rubberCap(panY, ly)
                val tx = MapViewRules.snapBackTarget(cappedX, lx)
                val ty = MapViewRules.snapBackTarget(cappedY, ly)
                if (tx == panX && ty == panY) return
                val sx = panX
                val sy = panY
                cancelMotion()
                motionJob.value = uiScope.launch {
                    try {
                        androidx.compose.animation.core.animate(
                            initialValue = 0f,
                            targetValue = 1f,
                            animationSpec = androidx.compose.animation.core.tween(MapViewRules.SNAP_BACK_MS),
                        ) { v, _ ->
                            panX = sx + (tx - sx) * v
                            panY = sy + (ty - sy) * v
                        }
                    } finally {
                        if (motionJob.value?.isActive != true) motionJob.value = null
                    }
                }
            }

            /**
             * 惯性甩动（票 23 ②）：松手后按速度继续滑、逐帧减速，越界交给 [MapViewRules.panByDelta]
             * 对**增量**施阻尼（不再把累计 pan 反复乘 0.35），滑完再回弹。**最多** [MapViewRules.FLING_MAX_MS]。
             */
            fun startFling(vx: Float, vy: Float) {
                val speed = kotlin.math.hypot(vx.toDouble(), vy.toDouble()).toFloat()
                if (!MapViewRules.shouldFling(speed, flingMinPx)) {
                    snapBack()
                    return
                }
                cancelMotion()
                motionJob.value = uiScope.launch {
                    var velocity = androidx.compose.ui.geometry.Offset(vx, vy)
                    val startedAt = androidx.compose.runtime.withFrameNanos { it }
                    var last = startedAt
                    var elapsedMs = 0L
                    while (elapsedMs < MapViewRules.FLING_MAX_MS) {
                        val nowNanos = androidx.compose.runtime.withFrameNanos { it }
                        val dt = ((nowNanos - last) / 1_000_000f).coerceIn(1f, 40f)
                        last = nowNanos
                        elapsedMs = (nowNanos - startedAt) / 1_000_000L
                        val (lx, ly) = limitsNow.value
                        velocity *= MapViewRules.flingDecay(dt)
                        panX = MapViewRules.flingStep(panX, velocity.x, dt, lx)
                        panY = MapViewRules.flingStep(panY, velocity.y, dt, ly)
                        if (!MapViewRules.shouldFling(velocity.getDistance(), flingMinPx)) break
                    }
                    snapBack()
                }
            }

            // ── 选中后把要素框进「还没被浮层盖住」的那条带（F1）──
            // 浮层越矮让位越少；92% 档画布基本被盖住，退到画布 10% 处，往下拖一档即恢复
            // 选中后把要素框进「还没被浮层盖住」的那条带（F1）──
            // 选中后把要素框进「还没被浮层盖住」的那条带（F1）。
            // 把 userGestureTick 放进 key：手指一按下就自增 → 立即取消本动画，绝不在用户拖动时改 pan。
            var userGestureTick by remember { mutableIntStateOf(0) }
            LaunchedEffect(ui.mapSelectedId, sheetDetent) {
                val id = ui.mapSelectedId
                if (id.isEmpty()) return@LaunchedEffect
                val f = pkg?.features?.firstOrNull { it.id == id } ?: return@LaunchedEffect
                kotlinx.coroutines.delay(MapViewRules.DOUBLE_TAP_MS + 60)
                val z0 = zoom
                val px0 = panX
                val py0 = panY
                val tf = MapProjection.withUser(base, z0.toDouble(), px0, py0, cw, ch)
                val sheetTopPx = rootTopPx + rootHPx - barHPx - sheetBasisPx * MapSheet.DETENTS[sheetDetent]
                val coveredPx = (canvasBottomPx - sheetTopPx).coerceAtLeast(0f)
                val targetY = MapSheet.targetYRatio(ch, coveredPx)
                val plan = MapViewRules.frameFeature(
                    z0, px0, py0, tf, f.bounds, cw, ch, targetYRatio = targetY,
                )
                val lx = MapViewRules.panLimit(
                    bboxW * base.scale.toFloat() * plan.zoom, cw, MapViewRules.viewMargin(cw),
                )
                val ly = MapViewRules.panLimit(
                    bboxH * base.scale.toFloat() * plan.zoom, ch, MapViewRules.viewMargin(ch),
                )
                val tx = MapViewRules.clampToBounds(plan.panX, lx)
                val ty = MapViewRules.clampToBounds(plan.panY, ly)
                if (plan.zoom == z0 && tx == px0 && ty == py0) return@LaunchedEffect
                androidx.compose.animation.core.animate(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = androidx.compose.animation.core.tween(MapViewRules.FRAME_ANIM_MS),
                ) { v, _ ->
                    zoom = z0 + (plan.zoom - z0) * v
                    panX = px0 + (tx - px0) * v
                    panY = py0 + (ty - py0) * v
                }
            }
            Column(Modifier.fillMaxWidth()) {
                // clipToBounds：放大后画面会超出地图块（Canvas 默认不裁剪，会溢到图例上）
                Box(
                    Modifier.fillMaxWidth().height(mapH).clipToBounds().onGloballyPositioned {
                        // 浮层盖掉多少，要看画布真实底边 —— 缩窗/图例展开都会变
                        val bottom = it.boundsInRoot().bottom
                        if (abs(canvasBottomPx - bottom) > 0.5f) canvasBottomPx = bottom
                    },
                ) {
                    // 重写手势（2026-12-27）：单一流处理，单击零延迟同步选中（无 300ms 协程、不触发 userGestureTick 重组取消），
                    // 单指拖动与双指捏合缩放实时改 pan/zoom。位移未超 touchSlop 才判为点击。
                    fun handleTapAt(pos: androidx.compose.ui.geometry.Offset) {
                        val tf = transformNow.value
                        val visible = featuresNow.value.filter {
                            MapGeometry.visibleInScreen(it, tf, cw, ch)
                        }
                        val hit = MapHit.pickOrNearest(
                            candidates = visible,
                            x = tf.sourceX(pos.x),
                            y = tf.sourceY(pos.y),
                            transform = tf,
                            maxScreenDistance = (24.dp.value * density.density).toDouble(),
                        )
                        vm.selectMapFeature(hit?.id.orEmpty())
                    }

                    Canvas(
                        Modifier.fillMaxSize().background(t.paper)
                            .pointerInput(pkg) {
                                val touchSlop = viewConfiguration.touchSlop
                                awaitEachGesture {
                                    val firstDown = awaitFirstDown(requireUnconsumed = false)
                                    cancelMotion()
                                    var maxPointerCount = 1
                                    var totalMove = 0f
                                    var prevCentroid = firstDown.position
                                    var prevSpread = 0f
                                    var activeIds = setOf(firstDown.id.value)
                                    var lastTapAt = 0L
                                    val curZoom = { zoom }
                                    val curPanX = { panX }
                                    val curPanY = { panY }

                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val pressed = event.changes.filter { it.pressed }
                                        if (pressed.isEmpty()) break
                                        if (pressed.size > maxPointerCount) maxPointerCount = pressed.size

                                        val cx = pressed.map { it.position.x }.average().toFloat()
                                        val cy = pressed.map { it.position.y }.average().toFloat()
                                        val curCentroid = androidx.compose.ui.geometry.Offset(cx, cy)
                                        val curIds = pressed.map { it.id.value }.toSet()
                                        val spread = if (pressed.size >= 2) {
                                            kotlin.math.hypot(
                                                (pressed[0].position.x - pressed[1].position.x).toDouble(),
                                                (pressed[0].position.y - pressed[1].position.y).toDouble(),
                                            ).toFloat()
                                        } else 0f

                                        val dx = if (curIds == activeIds) curCentroid.x - prevCentroid.x else 0f
                                        val dy = if (curIds == activeIds) curCentroid.y - prevCentroid.y else 0f
                                        totalMove += kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()

                                        if (totalMove > touchSlop || pressed.size >= 2) {
                                            noteGesture()
                                            val zf = if (prevSpread > 10f && spread > 10f) (spread / prevSpread).coerceIn(0.85f, 1.18f) else 1f
                                            val oldZ = curZoom()
                                            val newZoom = (oldZ * zf).coerceIn(MapViewRules.MIN_ZOOM, MapViewRules.MAX_ZOOM)
                                            val k = if (oldZ > 0f) newZoom / oldZ else 1f
                                            val ax = curCentroid.x - cw / 2f
                                            val ay = curCentroid.y - ch / 2f
                                            val zx = MapViewRules.panAfterZoomAt(ax, curPanX(), k) - curPanX()
                                            val zy = MapViewRules.panAfterZoomAt(ay, curPanY(), k) - curPanY()
                                            zoom = newZoom
                                            panX = MapViewRules.clampToBounds(curPanX() + zx + dx, limitX)
                                            panY = MapViewRules.clampToBounds(curPanY() + zy + dy, limitY)
                                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                                        }
                                        prevCentroid = curCentroid
                                        prevSpread = spread
                                        activeIds = curIds
                                    }

                                    // 松手：单指且位移很小 → 立即选中（零协程延迟）
                                    if (maxPointerCount <= 1 && totalMove <= touchSlop) {
                                        val nowMs = System.currentTimeMillis()
                                        handleTapAt(firstDown.position)
                                        lastTapAt = nowMs
                                    } else if (maxPointerCount <= 1) {
                                        snapBack()
                                    }
                                }
                            }
                    ) {
                        // ① 底图（B 模式）：2.2×→3.0× 线性淡出，**=0 就根本不画**
                        //    以前是 `if (zoom > 2.5f) 0.35f` —— 半透明位图压在纸白上就是那层「灰色模糊遮罩」，
                        //    而且是突变台阶（票 18 问题 B 的根因）。
                        val bmp = baseBitmap
                        val bitmapAlpha =
                            if (bmp != null && !vectorOnly) MapViewRules.bitmapAlpha(zoom) else 0f
                        if (bmp != null && bitmapAlpha > 0f) {
                            val w = (manifest?.bbox?.let { it[2] - it[0] } ?: 1.0) * transform.scale
                            val h = (manifest?.bbox?.let { it[3] - it[1] } ?: 1.0) * transform.scale
                            drawImage(
                                image = bmp,
                                dstOffset = IntOffset(transform.offsetX.roundToInt(), transform.offsetY.roundToInt()),
                                dstSize = IntSize(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1)),
                                alpha = bitmapAlpha,
                                // Low 比 None 少锯齿、比 Medium/High 少振铃，且更快
                                filterQuality = androidx.compose.ui.graphics.FilterQuality.Low,
                            )
                        }
                        // ② 矢量层：位图淡到一半以下时**自己上色**（A 模式配色），
                        //    否则只剩 3% 填充的灰白线框
                        drawFeatures(
                            paths = paths,
                            groups = groups,
                            selectedId = ui.mapSelectedId,
                            hasBitmap = !MapViewRules.vectorTakesOver(bitmapAlpha),
                            transform = transform,
                            theme = t,
                            style = manifest?.style ?: cn.dkarbon.enroute.data.map.MapStyle(),
                            layerFill = groups?.groups?.firstOrNull()?.layer?.fill.orEmpty(),
                        )
                    }

                    // 浮标（贴在地图块内部，不占版面高度）：2.5s 不碰地图就淡出
                    FloatingMapControls(
                        visible = controlsVisible,
                        resetModifier = Modifier.align(Alignment.BottomStart),
                        zoomModifier = Modifier.align(Alignment.BottomEnd),
                        zoomLabel = "%.1f".format(zoom) + "×",
                        onReset = {
                            cancelMotion()
                            tapPending.value?.cancel()
                            tapLastAt.longValue = 0L
                            userGestureTick++
                            zoom = 1f; panX = 0f; panY = 0f; vm.clearMapSelection()
                            controlsVisible = true
                            lastGestureAt = System.currentTimeMillis()
                        },
                    )

                    // 包坏了：绝不白屏
                    if (pkg != null && !pkg.ok) {
                        Box(
                            Modifier.align(Alignment.Center).padding(Space.xl)
                                .clip(RoundedCornerShape(12.dp)).background(t.key).padding(Space.m),
                        ) {
                            Text(
                                "地图包读不出来：${cn.dkarbon.enroute.data.map.MapPackageRules.describe(pkg.issue)}\n" +
                                    "已回退到内置地图；若内置也不可用，请重装。",
                                fontSize = 11.sp,
                                lineHeight = 17.sp,
                                color = t.inkSoft,
                            )
                        }
                    }
                }

                // ── 图例（顶栏按钮控显示/隐藏，默认显示）──
                // 只列「本图实际出现过的 kind」；一个都没有就整块不显示。
                val present = features.filter { it.kind.isNotBlank() }.groupBy { it.kind }
                if (showLegend && present.isNotEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = 4.dp)
                            .heightIn(max = 84.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text("图例", fontSize = 10.sp, color = t.ink, fontWeight = FontWeight.Bold)
                        present.entries.sortedByDescending { it.value.size }.chunked(2).forEach { row ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(Space.m),
                            ) {
                                row.forEach { (k, list) ->
                                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            Modifier.size(9.dp)
                                                .background(parseColor(list.firstOrNull()?.color.orEmpty(), t.cardAlt))
                                                .border(StrokeTokens.hairline, t.outline),
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            "${kindLabel(k, manifest)} ${list.size}",
                                            fontSize = 9.sp,
                                            color = t.inkSoft,
                                        )
                                    }
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // ── 参与共建的同意弹窗（票 23）：与设置页**同一个** composable / 同一份文案 ──
        if (askContribute) {
            cn.dkarbon.enroute.ui.settings.MapContributeConsentDialog(
                onDismiss = { askContribute = false },
                onConfirm = {
                    askContribute = false
                    contributeOn = true
                    exportHint = "正在上传本地标注并拉取共享…"
                    // 开启共建立即把本机已填标注补传上去，并拉取服务器共享数据集（以前只开了开关、旧标注永远不传）
                    vm.enableContributeAndSync { on -> contributeOn = on }
                    exportScope.launch {
                        kotlinx.coroutines.delay(1800)
                        dataset = vm.mapDatasetState.value ?: datasetClient.current()
                    }
                },
            )
        }

        // ── 共建与另存（导出/保存不在这儿，见底部常驻操作区）──
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 未开启 → 去开启（与设置页同一个 `MapContributeConsentDialog`，一次同意）
            // 已开启 → 只显示状态；之后「导出」直接上传，不再二次确认
            if (contributeOn) {
                Text("共建已开", fontSize = 9.sp, color = t.inkFaint)
                Spacer(Modifier.width(Space.s))
                SmallButton(if (syncing) "上传中…" else "上传标注") {
                    if (syncing) return@SmallButton
                    syncing = true
                    exportHint = "正在上传本地标注…"
                    exportScope.launch {
                        exportHint = vm.syncAndUploadMapAnnotations()
                        dataset = vm.mapDatasetState.value ?: datasetClient.current()
                        syncing = false
                    }
                }
            } else {
                SmallButton("去开启") { askContribute = true }
            }
            Spacer(Modifier.width(Space.s))
            // 导入与导出成对出现：能带走、也要能带回来（换签名重装时是唯一通路）
            SmallButton("导入标注") {
                openGeo.launch(arrayOf("application/geo+json", "application/json", "text/plain", "*/*"))
            }
            if (ui.mapExportGeoJson.isNotEmpty()) {
                Spacer(Modifier.width(Space.xs))
                SmallButton("另存 GeoJSON") { saveGeo.launch(ui.mapExportGeoName) }
                Spacer(Modifier.width(Space.xs))
                SmallButton("另存 CSV") { saveCsv.launch(ui.mapExportCsvName) }
            }
            Spacer(Modifier.weight(1f))
        }
        if (exportHint.isNotBlank()) {
            Text(
                exportHint,
                fontSize = 9.sp,
                lineHeight = 13.sp,
                color = t.primary,
                modifier = Modifier.padding(horizontal = Space.l).padding(bottom = 4.dp),
            )
        }
        if (syncNote.isNotBlank()) {
            Text(
                "共享数据同步：$syncNote",
                fontSize = 8.5.sp,
                color = t.inkFaint,
                modifier = Modifier.padding(horizontal = Space.l).padding(bottom = 4.dp),
            )
        }
        if (ui.mapExportMsg.isNotBlank()) {
            Text(
                ui.mapExportMsg,
                fontSize = 9.sp,
                lineHeight = 13.sp,
                color = t.inkFaint,
                modifier = Modifier.padding(horizontal = Space.l).padding(bottom = 4.dp),
            )
        }
        }

        // ── 属性面板（T071 地图点地物 → 底部属性面板）：底部上滑 + 淡入/淡出（约 260ms，与相机框选协调） ──
        val reducedMotion = cn.dkarbon.enroute.ui.motion.rememberEnrReducedMotion()
        androidx.compose.animation.AnimatedVisibility(
            visible = selected != null && manifest != null,
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(if (reducedMotion) 0 else 240)) +
                androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(if (reducedMotion) 0 else 280)) { it / 3 },
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(if (reducedMotion) 0 else 170)) +
                androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(if (reducedMotion) 0 else 210)) { it / 2 },
            label = "mapPropertyPanel",
        ) {
            PropertyPanel(
                feature = selected ?: return@AnimatedVisibility,
                features = pkg?.features.orEmpty(),
                selectedId = ui.mapSelectedId,
                // 把本地 edits 的实时快照合并进显示（滑 Pager 头部时标题也要跟 dataset 共享名称走）
                onSelect = { vm.selectMapFeature(it) },
                edits = ui.mapEdits,
                kindOptions = manifest?.kindOptions().orEmpty(),
                officialFields = manifest?.customFields.orEmpty(),
                dataset = dataset,
                sheetFraction = sheetFraction,
                onChangeName = { vm.setMapFeatureName(selected.id, it) },
                onChangeKind = { vm.setMapFeatureKind(selected.id, it) },
                onChangeField = { f, v -> vm.setMapFeatureField(selected.id, f, v) },
                onRestoreField = { f -> vm.restoreMapFieldOverride(selected.id, f) },
                onAddCustomField = { key, value ->
                    val k = key.trim()
                    if (k.isNotEmpty()) {
                        // 新键先立列（全局共享），再写这个要素的值
                        if (!ui.mapEdits.fieldOrder.contains(k)) vm.addMapField(k)
                        vm.setMapFeatureField(selected.id, k, value)
                    }
                },
                onDeleteField = { deletingField = it },
                onDragStart = onSheetDragStart,
                onDragBy = onSheetDragBy,
                onDragStop = onSheetDragStop,
                onClose = { vm.clearMapSelection() },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .imePadding()
                    .padding(bottom = MapActionBar.H),
            )
        }

        // ── 底部常驻操作区（F3）：浮层拉到哪一档，「导出」和「保存」都在原位 ──
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(t.card),
        ) {
            Box(Modifier.fillMaxWidth().height(StrokeTokens.hairline).background(t.rule.copy(alpha = 0.25f)))
            Row(
                Modifier.fillMaxWidth().height(MapActionBar.H).padding(horizontal = Space.m),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "已标注 ${ui.mapEdits.features.size} 个面",
                    fontSize = 10.sp,
                    color = t.inkFaint,
                )
                Spacer(Modifier.width(Space.s))
                SmallButton(if (syncing) "同步中…" else "同步") {
                    if (syncing || manifest?.version.isNullOrBlank()) return@SmallButton
                    syncing = true
                    syncScope.launch {
                        syncNote = if (contributeOn) vm.syncAndUploadMapAnnotations() else vm.syncMapDataset(force = true)
                        dataset = vm.mapDatasetState.value ?: datasetClient.current()
                        syncing = false
                    }
                }
                Spacer(Modifier.weight(1f))
                BarAction(label = "导出", primary = false) { exportNow() }
                Spacer(Modifier.width(Space.s))
                BarAction(
                    label = if (savedAt.isEmpty()) "保存" else "已保存 · $savedAt",
                    primary = true,
                    enabled = savedAt.isEmpty(),
                ) { saveNow() }
            }
        }

        // ── 导出后的致谢浮行（F4）：浮在浮层与操作条之上，2.5s 淡出，不挡操作 ──
        AnimatedVisibility(
            visible = thanksOn,
            enter = fadeIn(tween(MapThanks.IN_MS)),
            exit = fadeOut(tween(MapThanks.OUT_MS)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = Space.m)
                .padding(
                    bottom = MapActionBar.H + with(density) {
                        (sheetBasisPx * sheetFraction).toDp()
                    } + Space.s,
                ),
        ) {
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(t.key)
                    .padding(horizontal = Space.m, vertical = Space.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(StrokeTokens.accentBar).height(14.dp).background(t.primary))
                Spacer(Modifier.width(Space.s))
                Text("谢谢，这份标注会帮到后来的人", fontSize = 10.5.sp, color = t.ink)
            }
        }

    }

    deletingField?.let { field ->
        AlertDialog(
            shape = RoundedCornerShape(17.dp),
            containerColor = t.paper,
            onDismissRequest = { deletingField = null },
            title = { Text("删除字段「$field」？", fontSize = 14.sp) },
            text = { Text("会连带删掉所有要素这一列的值，不能撤销。", fontSize = 12.sp) },
            confirmButton = {
                TextButton(onClick = {
                    vm.removeMapField(field)
                    deletingField = null
                }) { Text("删除", fontSize = 12.sp) }
            },
            dismissButton = { TextButton(onClick = { deletingField = null }) { Text("取消", fontSize = 12.sp) } },
        )
    }
}

/**
 * 编辑浮层三档高度（m31 轨道 F）。比例按**根布局高度**算；浮层落在底部操作条之上，
 * 所以浮层实际高度是 `fraction × (根高 − 操作条高)`。
 */
private object MapSheet {
    val DETENTS = floatArrayOf(0.30f, 0.62f, 0.92f)
    const val DEFAULT = 0
    const val SNAP_MS = 240
    private const val MIN_VISIBLE = 0.34f
    private const val MIN_TARGET_Y = 0.10f

    /** 松手后吸最近的一档。 */
    fun nearest(fraction: Float): Int =
        DETENTS.indices.minByOrNull { abs(DETENTS[it] - fraction) } ?: DEFAULT

    /**
     * 浮层盖掉画布下半截 → 相机把选中的要素放进**还没被盖住的那条带**的中间。
     * 92% 档画布基本整块被盖住，这里退回 [MIN_VISIBLE] 的乐观值、最多把要素顶到画布 10% 处；
     * 往下拖一档就恢复。
     */
    fun targetYRatio(canvasH: Float, coveredPx: Float): Float {
        if (canvasH <= 0f) return MapViewRules.FRAME_TARGET_Y_RATIO
        val visible = (canvasH - coveredPx).coerceIn(canvasH * MIN_VISIBLE, canvasH)
        return ((visible / canvasH) / 2f).coerceIn(MIN_TARGET_Y, 0.5f)
    }
}

/** 底部常驻操作区：浮层拉到哪一档，导出/保存都在原位。 */
private object MapActionBar {
    val H = 56.dp
}

/** 导出后的致谢浮行：2.5s 淡出，不阻塞、不弹窗。 */
private object MapThanks {
    const val HOLD_MS = 2500L
    const val IN_MS = 220
    const val OUT_MS = 600
}

/** 保存成功的回执：就地换字，5s 后自己回到可点。 */
private object MapSaved {
    const val HOLD_MS = 5000L
}

// ── 属性面板 ────────────────────────────────────────────────

@Composable
private fun PropertyPanel(
    feature: MapFeature,
    features: List<MapFeature>,
    selectedId: String,
    onSelect: (String) -> Unit,
    edits: MapEdits,
    kindOptions: List<Pair<String, String>>,
    /** 官方基线自带的字段名（`manifest.customFields`）；空表＝这一版没有官方标注 */
    officialFields: List<String> = emptyList(),
    /** 服务器共享数据集（票 22）：三档来源里的「共建」层 */
    dataset: MapDataset.Dataset? = null,
    /** 浮层高度占屏高的比例：0.30 / 0.62 / 0.92 三档，拖动时连续 */
    sheetFraction: Float = MapSheet.DETENTS[MapSheet.DEFAULT],
    onChangeName: (String) -> Unit,
    onChangeKind: (String) -> Unit,
    onChangeField: (String, String) -> Unit,
    onRestoreField: (String) -> Unit = {},
    /**
     * 加自定义字段（m31 F2 的第二层）：键 + 值，只落 `edits.json`。
     * 键与官方字段同名时 = 覆盖官方值（`MapFieldOverride` 同名优先，删掉即回落官方）。
     */
    onAddCustomField: (String, String) -> Unit = { _, _ -> },
    onDeleteField: (String) -> Unit,
    onDragStart: () -> Unit = {},
    onDragBy: (Float) -> Unit = {},
    onDragStop: () -> Unit = {},
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    // 名称三档合并（本地 > 共享共建 > 内置）+ 来源徽标；外部 dataset 更新时若用户没在改，同步刷新文本框
    val nameInfo = MapDataset.effectiveName(feature, edits, dataset)
    val kindInfo = MapDataset.effectiveKind(feature, edits, dataset)
    var nameDraft by remember(feature.id) { mutableStateOf(nameInfo.first) }
    var nameFocused by remember(feature.id) { mutableStateOf(false) }
    LaunchedEffect(nameInfo.first, dataset?.rev) {
        if (!nameFocused) nameDraft = nameInfo.first
    }
    val initialPage = features.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { features.size })

    // 地图点选 → 头部翻到对应页
    LaunchedEffect(selectedId, features) {
        val idx = features.indexOfFirst { it.id == selectedId }
        if (idx >= 0 && pagerState.currentPage != idx) pagerState.animateScrollToPage(idx)
    }
    // 头部滑动 → 选中同步（地图高亮由同一份 selectedId 驱动）
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            if (page in features.indices && features[page].id != selectedId) onSelect(features[page].id)
        }
    }

    // 两个入口各开各的层：分类只改官方 kind，自定义字段只写 edits.json
    var showKinds by remember { mutableStateOf(false) }
    var showCustom by remember(feature.id) { mutableStateOf(false) }

    // 抓手与列表共用一根手指：列表先吃，滚到顶/底之后余下的那点才交给浮层
    val contentScroll = rememberScrollState()
    val scrollBridge = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.Drag) return Offset.Zero
            val dy = available.y
            if (dy == 0f) return Offset.Zero
            val atTop = contentScroll.value <= 0
            val atBottom = contentScroll.value >= contentScroll.maxValue
            // 往下拉(dy>0)且已在顶、或往上拉(dy<0)且已在底 → 这根手指是冲着浮层来的
            if ((dy > 0f && atTop) || (dy < 0f && atBottom)) {
                onDragBy(dy)
                return Offset(0f, dy)
            }
            return Offset.Zero
        }
    }
    // 列表自己的「在拖 / 松手」就是浮层的起止信号，不靠计时器猜松手
    LaunchedEffect(contentScroll) {
        snapshotFlow { contentScroll.isScrollInProgress }.collect { active ->
            if (active) onDragStart() else onDragStop()
        }
    }

    val sheetShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    Box(
        modifier
            .fillMaxWidth()
            .fillMaxHeight(sheetFraction.coerceIn(MapSheet.DETENTS.first(), MapSheet.DETENTS.last()))
            .clip(sheetShape)
            .background(t.paper),
    ) {
        Column(Modifier.fillMaxSize()) {
            // 抓手：28×3dp、不写字；竖向可拖，松手吸最近一档
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(24.dp)
                    .draggable(
                        state = rememberDraggableState { onDragBy(it) },
                        orientation = Orientation.Vertical,
                        onDragStarted = { onDragStart() },
                        onDragStopped = { onDragStop() },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.width(28.dp).height(3.dp).background(t.outline.copy(alpha = 0.55f)))
            }

            Row(
                Modifier.fillMaxWidth().padding(start = Space.m, end = Space.s, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.weight(1f),
                    beyondViewportPageCount = 1,
                ) { page ->
                    val f = features[page]
                    val nm = MapDataset.effectiveName(f, edits, dataset).first
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            nm.ifBlank { "未命名要素" },
                            fontSize = 13.sp,
                            color = t.ink,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(Space.s))
                        Text("id ${f.id}", fontSize = 9.sp, color = t.inkFaint, fontFamily = NumericFont, maxLines = 1)
                    }
                }
                Spacer(Modifier.width(Space.s))
                Text(
                    "✕",
                    fontSize = 12.sp,
                    color = t.inkFaint,
                    modifier = Modifier.clickable(onClick = onClose).padding(horizontal = Space.xs, vertical = Space.xs),
                )
            }

            Column(
                Modifier.weight(1f)
                    .nestedScroll(scrollBridge)
                    .verticalScroll(contentScroll)
                    .padding(horizontal = Space.m, vertical = Space.s),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // 名称：本地草稿优先（正在输入不被外部刷新覆盖）+ 还原按钮 + 来源徽标
                Column(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("名称", fontSize = 10.sp, color = t.inkFaint)
                        Spacer(Modifier.width(5.dp))
                        Box(
                            Modifier.background(t.paper.copy(alpha = 0.8f), RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                        ) {
                            Text(MapDataset.label(nameInfo.second), fontSize = 8.sp, color = t.inkFaint)
                        }
                        Spacer(Modifier.weight(1f))
                        if (nameInfo.third || nameInfo.second == MapDataset.Source.PENDING || edits.features[feature.id]?.nameTouched == true) {
                            Text(
                                "还原",
                                fontSize = 10.sp,
                                color = t.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onRestoreField("name") }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                    TextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it; onChangeName(it) },
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp, color = t.ink),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { nameFocused = it.isFocused },
                        shape = RoundedCornerShape(10.dp),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = t.key,
                            unfocusedContainerColor = t.key,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            cursorColor = t.primary,
                        ),
                    )
                }

                // 分类（kind）：本地 > 服务器共建 > 内置，同样三档同源；分类是 kind 码，点击直接改（不写说明书）
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("分类", fontSize = 10.sp, color = t.inkFaint)
                    Spacer(Modifier.width(5.dp))
                    Box(
                        Modifier.background(t.paper.copy(alpha = 0.8f), RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        Text(MapDataset.label(kindInfo.second), fontSize = 8.sp, color = t.inkFaint)
                    }
                    Spacer(Modifier.width(Space.s))
                    Text(
                        kindOptions.firstOrNull { it.first == kindInfo.first }?.second
                            ?: kindInfo.first.ifBlank { "—" },
                        fontSize = 11.5.sp,
                        color = if (kindInfo.first.isBlank()) t.inkFaint else t.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    SmallButton("改分类") { showKinds = true }
                }

                // 字段（第二层）：自定义字段 + 内置字段 + 共建字段 —— 全部直接可编辑（2026-12-27 重写）。
                // 编辑规则明确：
                //  - 本地 edits 优先于服务器共建、服务器共建优先于内置；
                //  - 用户正在输入时以本地输入框草稿为准，外部拉取共享数据不覆盖正在输入的内容；
                //  - 点「还原」才放弃本地覆盖、回到服务器/内置值。
                val rows = MapDataset.rows(feature, edits, dataset, officialFields + dataset?.fields.orEmpty())
                rows.forEach { field ->
                    FieldEditRow(
                        key = "${feature.id}:${field.name}",
                        label = field.name,
                        value = field.value,
                        badge = MapDataset.label(field.source) + if (field.byLabel.isNotBlank() && field.source == MapDataset.Source.SHARED) " · ${field.byLabel}" else "",
                        canRestore = field.source == MapDataset.Source.PENDING || field.source == MapDataset.Source.SHARED && ui_fieldOrderContains(edits, field.name) && edits.features[feature.id]?.fields?.containsKey(field.name) == true,
                        onChange = { newVal -> onChangeField(field.name, newVal) },
                        onRestore = { onRestoreField(field.name) },
                        onDelete = if (field.editable) ({ onDeleteField(field.name) }) else null,
                    )
                }
                SmallButton("加自定义字段") { showCustom = true }
            }
        }
    }

    if (showKinds) {
        KindPickerDialog(
            options = kindOptions,
            current = kindInfo.first,
            onPick = { code ->
                onChangeKind(code)
                showKinds = false
            },
            onDismiss = { showKinds = false },
        )
    }
    if (showCustom) {
        CustomFieldDialog(
            feature = feature,
            edits = edits,
            existing = edits.fieldOrder,
            officialFields = officialFields,
            onConfirm = { key, value ->
                onAddCustomField(key, value)
                showCustom = false
            },
            onDismiss = { showCustom = false },
        )
    }
}

/** 属性面板单个字段编辑行：带本地草稿防回弹 + 还原覆盖按钮（供 Robolectric 直接测） */
@Composable
internal fun FieldEditRow(
    key: String,
    label: String,
    value: String,
    badge: String,
    canRestore: Boolean,
    onChange: (String) -> Unit,
    onRestore: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    val t = InkTokens.current
    var draft by remember(key) { mutableStateOf(value) }
    var focused by remember(key) { mutableStateOf(false) }
    // 外部数据（同步完成 / 切其它地块）变化且用户没在打字时才同步进草稿
    LaunchedEffect(value, key) {
        if (!focused) draft = value
    }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                fontSize = 9.5.sp,
                color = t.inkFaint,
                modifier = Modifier.padding(vertical = 2.dp),
            )
            Spacer(Modifier.width(6.dp))
            Box(Modifier.background(t.keyPress, RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 1.dp)) {
                Text(badge, fontSize = 7.5.sp, color = t.inkFaint)
            }
            Spacer(Modifier.weight(1f))
            if (canRestore) {
                Text(
                    "还原",
                    fontSize = 10.sp,
                    color = t.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            onRestore()
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            if (onDelete != null) {
                Spacer(Modifier.width(4.dp))
                IconButton(onClick = onDelete, modifier = Modifier.size(24.dp)) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "删除字段",
                        tint = t.inkFaint,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
        TextField(
            value = draft,
            onValueChange = { newVal ->
                draft = newVal
                onChange(newVal)
            },
            singleLine = label.length <= 6,
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp, color = t.ink),
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
            shape = RoundedCornerShape(10.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = t.key,
                unfocusedContainerColor = t.key,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                cursorColor = t.primary,
            ),
        )
    }
}

@Composable
private fun LabeledInput(
    label: String,
    value: String,
    singleLine: Boolean,
    onChange: (String) -> Unit,
    onLongPressLabel: (() -> Unit)? = null,
    /** 只读（官方基线字段）：显示值但不给编辑 —— 让「谁填的」一目了然 */
    readOnly: Boolean = false,
    /** 标签右侧的小徽（「官方」） */
    badge: String? = null,
) {
    val t = InkTokens.current
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                fontSize = 9.5.sp,
                color = t.inkFaint,
                modifier = (if (onLongPressLabel != null) {
                    Modifier.combinedLongClick(onLongPressLabel)
                } else Modifier).padding(vertical = 2.dp),
            )
            if (badge != null) {
                Spacer(Modifier.width(5.dp))
                Box(
                    Modifier
                        .background(t.keyPress, RoundedCornerShape(5.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Text(badge, fontSize = 7.5.sp, color = t.inkFaint)
                }
            }
            if (onLongPressLabel != null) {
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onLongPressLabel) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "删除字段",
                        tint = t.inkFaint,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
        if (readOnly) {
            // 官方值：不可编辑。要改它 → 用「加自定义字段」自建同名列（同名覆盖优先，删掉即回落）
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(t.key)
                    .padding(horizontal = 10.dp, vertical = 9.dp),
            ) {
                Text(
                    value.ifBlank { "—" },
                    fontSize = 12.sp,
                    color = t.inkSoft,
                )
            }
        } else {
            TextField(
                value = value,
                onValueChange = onChange,
                singleLine = singleLine,
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp, color = t.ink),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = t.key,
                    unfocusedContainerColor = t.key,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    cursorColor = t.primary,
                ),
            )
        }
    }
}

/** 长按手势（Compose 没有现成的 combinedClickable 在非 material 组件上，这里手搓一个） */
private fun Modifier.combinedLongClick(onLongClick: () -> Unit): Modifier =
    this.then(
        Modifier.pointerInput(onLongClick) {
            detectTapGestures(onLongPress = { onLongClick() })
        },
    )

/**
 * 分类选择（m31 F2 的第一层）：只改要素的官方 `kind`，不往 `edits.json` 加列。
 * 选项全部来自 `manifest.kindOptions()`，一个也不写死。
 */
@Composable
private fun KindPickerDialog(
    options: List<Pair<String, String>>,
    current: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val t = InkTokens.current
    AlertDialog(
        shape = RoundedCornerShape(17.dp),
        containerColor = t.paper,
        onDismissRequest = onDismiss,
        title = { Text("分类", fontSize = 15.sp) },
        text = {
            Column(
                Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                // 三列等宽：一屏扫完 19 个码，不用左右翻
                options.chunked(3).forEach { trio ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        trio.forEach { (code, label) ->
                            val on = current == code
                            Box(
                                Modifier.weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (on) t.ink else t.key)
                                    .clickable { onPick(if (on) "" else code) }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    label,
                                    fontSize = 10.5.sp,
                                    color = if (on) t.paper else t.inkSoft,
                                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        repeat(3 - trio.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        },
        // 「清除」＝这个要素不归任何一类（kind 空串），与点已选中的码等价
        confirmButton = { TextButton(onClick = { onPick("") }) { Text("清除", fontSize = 12.sp) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消", fontSize = 12.sp) } },
    )
}

/**
 * 加自定义字段（m31 F2 的第二层）：键自由、值自由，只落 `edits.json`。
 * 键与官方字段同名时标「会覆盖官方值」——这是义务告知：不说清就等于悄悄改掉了官方数据。
 */
@Composable
private fun CustomFieldDialog(
    feature: MapFeature,
    edits: MapEdits,
    existing: List<String>,
    officialFields: List<String>,
    onConfirm: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val t = InkTokens.current
    var key by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    val k = key.trim()
    val dup = k.isNotEmpty() && existing.contains(k)
    val overrides = MapFieldOverride.overridesOfficial(officialFields, k)
    val officialValue = MapFieldOverride.valueOf(feature, edits, k)
    val fieldColors = TextFieldDefaults.colors(
        focusedContainerColor = t.key,
        unfocusedContainerColor = t.key,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
        cursorColor = t.primary,
    )
    AlertDialog(
        shape = RoundedCornerShape(17.dp),
        containerColor = t.paper,
        onDismissRequest = onDismiss,
        title = { Text("加自定义字段", fontSize = 15.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                TextField(
                    value = key,
                    onValueChange = { key = it.take(20) },
                    singleLine = true,
                    placeholder = { Text("字段名", fontSize = 12.sp) },
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp),
                    shape = RoundedCornerShape(10.dp),
                    colors = fieldColors,
                )
                // 快捷片：三个最常填的键，点一下落到键位
                Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                    listOf("楼号", "层数", "备注").forEach { quick ->
                        val on = k == quick
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (on) t.ink else t.key)
                                .clickable { key = quick }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(quick, fontSize = 10.5.sp, color = if (on) t.paper else t.inkSoft)
                        }
                    }
                }
                TextField(
                    value = value,
                    onValueChange = { value = it.take(60) },
                    singleLine = true,
                    placeholder = {
                        Text(
                            if (overrides && officialValue.isNotBlank()) "现为「$officialValue」" else "值",
                            fontSize = 12.sp,
                        )
                    },
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp),
                    shape = RoundedCornerShape(10.dp),
                    colors = fieldColors,
                )
                if (overrides) {
                    // 义务告知：同名键会盖住官方值
                    Text("会覆盖官方值", fontSize = 10.sp, color = t.primary)
                }
                if (dup) {
                    Text("已经有这个字段了", fontSize = 10.sp, color = Color(0xFFC74E17))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(k, value.trim()) }, enabled = k.isNotEmpty() && !dup) {
                Text("添加", fontSize = 12.sp)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消", fontSize = 12.sp) } },
    )
}

// ── 绘制 ────────────────────────────────────────────────────

private fun buildPath(f: MapFeature): Path {
    val p = Path()
    f.rings.forEach { ring ->
        if (ring.size < 3) return@forEach
        p.moveTo(ring[0].x.toFloat(), ring[0].y.toFloat())
        for (i in 1 until ring.size) p.lineTo(ring[i].x.toFloat(), ring[i].y.toFloat())
        p.close()
    }
    p.fillType = PathFillType.EvenOdd   // 洞自动挖空
    return p
}

private fun DrawScope.drawFeatures(
    paths: List<Pair<MapFeature, Path>>,
    groups: MapLayers.Result?,
    selectedId: String,
    hasBitmap: Boolean,
    transform: MapTransform,
    theme: InkTokenSet,
    style: cn.dkarbon.enroute.data.map.MapStyle,
    /** 逻辑层自带配色（真数据没给，靠要素自身的 color / colorGroup 兜底） */
    layerFill: String = "",
) {
    val minX = transform.bbox[0]
    val maxY = transform.bbox[3]
    // 层自带配色（可能没有）→ 兜底用要素自身的 color（矢量化聚类色）
    val layerFill = groups?.groups?.firstOrNull()?.layer?.fill.orEmpty()
    val layerStroke = groups?.groups?.firstOrNull()?.layer?.stroke.orEmpty()

    withTransform({
        translate(transform.offsetX.toFloat(), transform.offsetY.toFloat())
        scale(transform.scale.toFloat(), -transform.scale.toFloat(), pivot = Offset.Zero)
        translate(-minX.toFloat(), -maxY.toFloat())
    }) {
        val strokeSrc = (style.strokeWidth * 2f / transform.scale).toFloat().coerceAtLeast(0.05f)
        // 选中外发光：由内到外 2dp 实描边 + 4dp α0.35 + 7dp α0.15，主色（农械橘）。
        // 宽都除以 scale：让发光在**屏幕**上是恒定 dp，不随缩放变粗。
        val scalePx = transform.scale.toFloat().coerceAtLeast(0.0001f)
        val glowInner = 2.dp.toPx() / scalePx
        val glowMid = 4.dp.toPx() / scalePx
        val glowOuter = 7.dp.toPx() / scalePx
        val glowColor = theme.primary
        paths.forEach { (f, path) ->
            val isSel = f.id == selectedId
            if (hasBitmap) {
                // B 模式：统一淡色热区，透出底图
                val fillColor = parseColor(style.fill, theme.cardAlt)
                val strokeColor = parseColor(layerStroke.ifBlank { style.stroke }, theme.outline)
                if (isSel) {
                    drawPath(path, color = fillColor.copy(alpha = style.selectedFillAlpha))
                    drawPath(path, color = glowColor.copy(alpha = 0.15f), style = Stroke(width = glowOuter))
                    drawPath(path, color = glowColor.copy(alpha = 0.35f), style = Stroke(width = glowMid))
                    drawPath(path, color = glowColor, style = Stroke(width = glowInner))
                } else {
                    drawPath(path, color = fillColor.copy(alpha = style.fillAlpha))
                    drawPath(
                        path,
                        color = strokeColor.copy(alpha = style.strokeAlpha),
                        style = Stroke(width = strokeSrc),
                    )
                }
            } else {
                // A 模式：按要素自己的颜色（真数据每条都带 #RRGGBB）；
                // 缺色时用层配色，再缺按 colorGroup 兜底（票 18 问题 B 第 2 步）
                val baseColor = parseColor(MapViewRules.vectorFillHex(f, layerFill), theme.cardAlt)
                if (isSel) {
                    drawPath(path, color = baseColor)
                    drawPath(path, color = glowColor.copy(alpha = 0.15f), style = Stroke(width = glowOuter))
                    drawPath(path, color = glowColor.copy(alpha = 0.35f), style = Stroke(width = glowMid))
                    drawPath(path, color = glowColor, style = Stroke(width = glowInner))
                } else {
                    drawPath(path, color = baseColor.copy(alpha = 0.9f))
                    drawPath(path, color = parseColor(style.stroke, theme.outline).copy(alpha = 0.45f), style = Stroke(width = strokeSrc))
                }
            }
        }
    }
}

// ── 小组件 ──────────────────────────────────────────────────

@Composable
private fun FloatingMapControls(
    visible: Boolean,
    resetModifier: Modifier,
    zoomModifier: Modifier,
    zoomLabel: String,
    onReset: () -> Unit,
) {
    val t = InkTokens.current
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(MapViewRules.CONTROLS_FADE_MS)),
        exit = fadeOut(animationSpec = tween(MapViewRules.CONTROLS_FADE_MS)),
        modifier = resetModifier,
    ) {
        Box(
            Modifier.padding(start = Space.m, bottom = Space.s)
                .clip(RoundedCornerShape(50)).background(t.key)
                .clickable(onClick = onReset)
                .padding(horizontal = 12.dp, vertical = 7.dp),
        ) { Text("重置视图", fontSize = 10.5.sp, color = t.inkSoft) }
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(MapViewRules.CONTROLS_FADE_MS)),
        exit = fadeOut(animationSpec = tween(MapViewRules.CONTROLS_FADE_MS)),
        modifier = zoomModifier,
    ) {
        Box(
            Modifier.padding(end = Space.m, bottom = Space.s)
                .clip(RoundedCornerShape(50)).background(t.key)
                .padding(horizontal = 8.dp, vertical = 5.dp),
        ) {
            Text(zoomLabel, fontSize = 10.sp, color = t.inkFaint, fontFamily = NumericFont)
        }
    }
}

/** 小工具：避免在 onChange 闭包里读不到非局部 ui 变量 */
private fun ui_fieldOrderContains(edits: MapEdits, field: String): Boolean = edits.fieldOrder.contains(field)

@Composable
private fun SmallButton(label: String, onClick: () -> Unit) {
    val t = InkTokens.current
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(t.key, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 11.sp, color = t.ink, fontWeight = FontWeight.Medium)
    }
}

/**
 * 底部常驻操作区的按钮（m31 F3）：主（主色实底）/ 次（描边）两态。
 * 主按钮 `enabled = false` 就是「已保存」回执态：主色描边 + 卡面底 + 主色字，
 * 一眼看出刚落盘，5 秒后自己回到可点的主色「保存」。
 */
@Composable
private fun BarAction(
    label: String,
    primary: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val t = InkTokens.current
    val filled = primary && enabled
    val shape = RoundedCornerShape(10.dp)
    val bg = when {
        filled -> t.primary
        !enabled -> t.key
        else -> t.key
    }
    val fg = when {
        filled -> if (t.isDark) Color(0xFF121413) else Color.White
        !enabled -> t.inkFaint
        else -> t.ink
    }
    Box(
        Modifier
            .heightIn(min = 38.dp)
            .clip(shape)
            .background(bg, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = Space.l),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 12.sp,
            color = fg,
            fontWeight = if (primary) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/** `kind` 码 → 中文：**优先读 manifest.kindLabels**（数据驱动），未知码原样显示 */
internal fun kindLabel(kind: String, manifest: cn.dkarbon.enroute.data.map.MapManifest?): String {
    if (kind.isBlank()) return ""
    manifest?.kindLabels?.get(kind)?.let { return it }
    return kind
}

/** `#RRGGBB` → Color；解析不出用兜底色（**配色从数据读，不写死**） */
internal fun parseColor(hex: String, fallback: Color): Color {
    val s = hex.trim().removePrefix("#")
    if (s.length != 6) return fallback
    val v = s.toLongOrNull(16) ?: return fallback
    return Color((0xFF000000L or v).toInt())
}
