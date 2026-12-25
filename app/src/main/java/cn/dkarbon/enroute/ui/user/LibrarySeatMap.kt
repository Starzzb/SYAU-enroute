package cn.dkarbon.enroute.ui.user

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.library.DEFAULT_SEAT_MAP_ASPECT_RATIO
import cn.dkarbon.enroute.library.LibrarySeat
import cn.dkarbon.enroute.library.SEAT_MAP_REFERENCE_WIDTH
import cn.dkarbon.enroute.library.SeatMapFrame
import cn.dkarbon.enroute.library.SeatMapPoint
import cn.dkarbon.enroute.library.SeatMapTone
import cn.dkarbon.enroute.library.centerIn
import cn.dkarbon.enroute.library.topLeftIn
import cn.dkarbon.enroute.library.fitSeatMapFrame
import cn.dkarbon.enroute.library.hitSeat
import cn.dkarbon.enroute.library.scaledSeatDiameter
import cn.dkarbon.enroute.ui.theme.InkTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Background state supplied by the integration layer. The map never fetches a URL itself.
 * Loading, failure and absence all render the same honest schematic backdrop, while the real
 * seats remain visible and tappable.
 */
sealed interface LibrarySeatBackground {
    data class Loading(val aspectRatio: Float? = null) : LibrarySeatBackground
    data class Ready(val image: ImageBitmap) : LibrarySeatBackground
    data class Failed(
        val aspectRatio: Float? = null,
        val detail: String? = null,
    ) : LibrarySeatBackground
    data object Absent : LibrarySeatBackground
}

/**
 * Optional bridge for an existing authenticated transport. [load] should return a decoded
 * [ImageBitmap]; exceptions are contained as [LibrarySeatBackground.Failed]. Pass a stable [key]
 * (for example the room id) so a different room reloads, and keep URL / token handling outside UI.
 */
@Composable
fun rememberLibrarySeatBackground(
    key: Any?,
    placeholderAspectRatio: Float? = null,
    load: suspend () -> ImageBitmap?,
): State<LibrarySeatBackground> {
    val latestLoad by rememberUpdatedState(load)
    val state = remember(key, placeholderAspectRatio) {
        mutableStateOf<LibrarySeatBackground>(LibrarySeatBackground.Loading(placeholderAspectRatio))
    }
    LaunchedEffect(key, placeholderAspectRatio) {
        state.value = LibrarySeatBackground.Loading(placeholderAspectRatio)
        state.value = try {
            val image = withContext(Dispatchers.IO) { latestLoad() }
            if (image != null && image.width > 0 && image.height > 0) {
                LibrarySeatBackground.Ready(image)
            } else {
                LibrarySeatBackground.Failed(placeholderAspectRatio)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            LibrarySeatBackground.Failed(placeholderAspectRatio)
        }
    }
    return state
}

private data class SeatPalette(
    val fill: Color,
    val stroke: Color,
    val strokeWidthDp: Float,
)

/**
 * Draws the portal's real floor plan on a Compose Canvas. Seats without a valid coordinate are
 * never moved to `(0, 0)`; they appear in the fallback list below the map. Mapped seats keep the
 * existing candidate semantics: [selectedIds] and [onToggle] can be wired directly to
 * `LibrarySeatsViewModel` state, and [canSelect] defaults to the conservative class/status gate.
 */
@Composable
fun LibrarySeatMap(
    seats: List<LibrarySeat>,
    selectedIds: Set<Long>,
    background: LibrarySeatBackground,
    onToggle: (LibrarySeat) -> Unit,
    modifier: Modifier = Modifier,
    canSelect: (LibrarySeat) -> Boolean = { it.candidateSelectable },
    showLabels: Boolean? = null,
    selectedOrder: List<Long> = emptyList(),
    fallbackPointSize: Float = 12f,
    fallbackAspectRatio: Float = DEFAULT_SEAT_MAP_ASPECT_RATIO,
) {
    val tokens = InkTokens.current
    val density = LocalDensity.current
    val latestCanSelect by rememberUpdatedState(canSelect)
    val latestOnToggle by rememberUpdatedState(onToggle)
    val placed = remember(seats) { seats.filter { it.coordinate?.isValid == true } }
    val unplaced = remember(seats) { seats.filter { it.coordinate?.isValid != true } }
    val firstSeat = seats.firstOrNull()
    val labelsEnabled = showLabels ?: (firstSeat?.pointProperty == 1)
    val designPoint = firstSeat?.pointSize?.toFloat()?.takeIf { it.isFinite() && it > 0f }
    val designText = firstSeat?.textSize?.toFloat()?.takeIf { it.isFinite() && it > 0f }
    val ratio = resolvedSeatMapAspectRatio(background, fallbackAspectRatio)
    val eligibleIds = placed.asSequence().filter(canSelect).map { it.id }.toSet()

    Column(modifier) {
        if (placed.isNotEmpty()) {
            BoxWithConstraints(
                Modifier.fillMaxWidth()
                    .aspectRatio(ratio)
                    .clip(RoundedCornerShape(16.dp))
                    .background(tokens.cardAlt.copy(alpha = 0.52f))
                    .border(1.dp, tokens.rule.copy(alpha = 0.42f), RoundedCornerShape(16.dp))
                    .semantics {
                        contentDescription = "图书馆座位平面图，共 ${placed.size} 个已定位座位"
                    },
            ) {
                val canvasWidth = constraints.maxWidth.toFloat()
                val canvasHeight = constraints.maxHeight.toFloat()
                val frame = remember(canvasWidth, canvasHeight, ratio) {
                    fitSeatMapFrame(canvasWidth, canvasHeight, ratio)
                }
                val pillMetrics = remember(placed, frame) {
                    val xs = placed.mapNotNull { c -> c.coordinate?.topLeftIn(frame)?.x }.distinct().sorted()
                    var minDx = Float.MAX_VALUE
                    for (i in 1 until xs.size) {
                        val dx = xs[i] - xs[i - 1]
                        if (dx > 2f) minDx = minOf(minDx, dx)
                    }
                    val maxPill = with(density) { 32.dp.toPx() }
                    val minPill = with(density) { 18.dp.toPx() }
                    val pw = (if (minDx.isFinite() && minDx > 0f) (minDx * 0.92f) else with(density) { 23.dp.toPx() }).coerceIn(minPill, maxPill)
                    Pair(pw, pw * 0.74f)
                }
                val pillW = pillMetrics.first
                val pillH = pillMetrics.second
                val pillCornerPx = with(density) { 3.5.dp.toPx() }
                val extraHitPx = with(density) { 4.dp.toPx() }
                val labelPx = remember(pillW, pillH) { (pillH * 0.52f).coerceAtLeast(with(density) { 7.5.sp.toPx() }) }

                Canvas(
                    Modifier.fillMaxSize().pointerInput(placed, frame, pillW, pillH, extraHitPx) {
                        detectTapGestures { tap ->
                            val hit = hitSeat(
                                seats = placed,
                                frame = frame,
                                point = SeatMapPoint(tap.x, tap.y),
                                diameterPx = { maxOf(pillW, pillH) },
                                extraHitRadiusPx = extraHitPx,
                                predicate = { latestCanSelect(it) },
                            )
                            if (hit != null) latestOnToggle(hit)
                        }
                    },
                ) {
                    drawSeatMapBackdrop(background, frame, tokens, ratio)
                    clipRect(left = frame.left, top = frame.top, right = frame.right, bottom = frame.bottom) {
                        val ordered = placed.sortedBy { if (it.id in selectedIds) 1 else 0 }
                        ordered.forEach { seat ->
                            val tl = seat.coordinate?.topLeftIn(frame) ?: return@forEach
                            val selected = seat.id in selectedIds
                            val enabled = seat.id in eligibleIds
                            val center = Offset(tl.x, tl.y)
                            val fill = when {
                                selected -> tokens.ink
                                seat.mapTone == SeatMapTone.OPEN_HINT -> tokens.olive.copy(alpha = if (enabled) 0.88f else 0.45f)
                                seat.mapTone == SeatMapTone.PARTIAL_HINT -> tokens.amber.copy(alpha = if (enabled) 0.85f else 0.45f)
                                else -> tokens.cardAlt.copy(alpha = 0.92f)
                            }
                            val border = when {
                                selected -> tokens.ink
                                seat.mapTone == SeatMapTone.OCCUPIED_HINT -> tokens.amber.copy(alpha = 0.85f)
                                seat.mapTone == SeatMapTone.OPEN_HINT -> tokens.olive
                                else -> tokens.rule.copy(alpha = 0.7f)
                            }
                            val roundRect = androidx.compose.ui.geometry.RoundRect(
                                rect = androidx.compose.ui.geometry.Rect(Offset(center.x - pillW / 2f, center.y - pillH / 2f), androidx.compose.ui.geometry.Size(pillW, pillH)),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(pillCornerPx, pillCornerPx),
                            )
                            val p = androidx.compose.ui.graphics.Path().apply { addRoundRect(roundRect) }
                            drawPath(p, color = fill)
                            drawPath(p, color = border, style = Stroke(width = (if (selected) 1.6.dp else 1.dp).toPx()))

                            // 每个座位小牌中心显示编号（自动缩字号装得下），选中牌角标序号
                            val rawName = seat.label.trim().ifBlank { seat.devName.trim() }.ifBlank { seat.devSn.trim() }
                            val shortName = seatBadgeText(rawName)
                            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                textAlign = Paint.Align.CENTER
                                textSize = labelPx
                                typeface = Typeface.create(Typeface.DEFAULT, android.graphics.Typeface.BOLD)
                            }
                            val availW = pillW - with(density) { 2.dp.toPx() }
                            var ts = labelPx
                            while (paint.measureText(shortName) > availW && ts > 5.5.sp.toPx()) {
                                ts *= 0.92f
                                paint.textSize = ts
                            }
                            paint.style = Paint.Style.FILL
                            paint.color = (if (selected) tokens.paper else if (seat.mapTone == SeatMapTone.OPEN_HINT || seat.mapTone == SeatMapTone.PARTIAL_HINT) tokens.paper else tokens.ink).let { c ->
                                if (seat.mapTone == SeatMapTone.OCCUPIED_HINT && !selected) tokens.inkSoft else c
                            }.toArgb()
                            val baseline = center.y - (paint.ascent() + paint.descent()) / 2f
                            drawContext.canvas.nativeCanvas.drawText(shortName, center.x, baseline, paint)

                            if (selected) {
                                val selIdx = selectedOrder.indexOf(seat.id).let { if (it >= 0) it + 1 else 0 }
                                if (selIdx > 0) {
                                    val r = 6.5.dp.toPx()
                                    val bx = center.x + pillW / 2f - 1.dp.toPx()
                                    val by = center.y - pillH / 2f + 1.dp.toPx()
                                    drawCircle(tokens.brick, r, Offset(bx, by))
                                    val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 8.dp.toPx(); color = android.graphics.Color.WHITE; typeface = Typeface.DEFAULT_BOLD }
                                    drawContext.canvas.nativeCanvas.drawText("$selIdx", bx, by - (bp.ascent() + bp.descent()) / 2f, bp)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (unplaced.isNotEmpty()) {
            LibrarySeatMapFallback(
                seats = unplaced,
                selectedIds = selectedIds,
                canSelect = canSelect,
                onToggle = onToggle,
            )
        }
    }
}

private fun resolvedSeatMapAspectRatio(background: LibrarySeatBackground, fallback: Float): Float {
    val safeFallback = fallback.takeIf { it.isFinite() && it > 0f } ?: DEFAULT_SEAT_MAP_ASPECT_RATIO
    val candidate = when (background) {
        is LibrarySeatBackground.Ready ->
            background.image.width.toFloat() / background.image.height.toFloat()
        is LibrarySeatBackground.Loading -> background.aspectRatio
        is LibrarySeatBackground.Failed -> background.aspectRatio
        LibrarySeatBackground.Absent -> null
    }
    return candidate?.takeIf { it.isFinite() && it > 0f } ?: safeFallback
}

private fun DrawScope.drawSeatMapBackdrop(
    background: LibrarySeatBackground,
    frame: SeatMapFrame,
    tokens: cn.dkarbon.enroute.ui.theme.InkTokenSet,
    fallbackAspect: Float,
) {
    if (!frame.isValid) return
    when (background) {
        is LibrarySeatBackground.Ready -> {
            val dstWidth = max(1, frame.width.roundToInt())
            val dstHeight = max(1, frame.height.roundToInt())
            drawImage(
                image = background.image,
                dstOffset = IntOffset(frame.left.roundToInt(), frame.top.roundToInt()),
                dstSize = IntSize(dstWidth, dstHeight),
                filterQuality = FilterQuality.Medium,
            )
        }
        else -> {
            drawRect(
                color = tokens.cardAlt.copy(alpha = 0.48f),
                topLeft = Offset(frame.left, frame.top),
                size = Size(frame.width, frame.height),
            )
            val guide = tokens.rule.copy(alpha = 0.24f)
            val guideWidth = 0.8.dp.toPx()
            clipRect(left = frame.left, top = frame.top, right = frame.right, bottom = frame.bottom) {
                val cols = 10
                val rows = max(4, (cols / fallbackAspect).roundToInt())
                for (i in 1 until cols) {
                    val x = frame.left + frame.width * i / cols
                    drawLine(guide, Offset(x, frame.top), Offset(x, frame.bottom), guideWidth)
                }
                for (i in 1 until rows) {
                    val y = frame.top + frame.height * i / rows
                    drawLine(guide, Offset(frame.left, y), Offset(frame.right, y), guideWidth)
                }
            }
            drawRect(
                color = tokens.rule.copy(alpha = 0.50f),
                topLeft = Offset(frame.left, frame.top),
                size = Size(frame.width, frame.height),
                style = Stroke(width = 1.dp.toPx()),
            )
        }
    }
}


private fun seatBadgeText(raw: String): String {
    val t = raw.trim()
    if (t.length <= 3) return t
    val tailDigits = t.takeLastWhile { it.isDigit() }
    return when {
        tailDigits.length in 2..3 -> tailDigits
        tailDigits.length > 3 -> tailDigits.takeLast(3)
        else -> t.takeLast(3)
    }
}

private fun seatPalette(
    tone: SeatMapTone,
    tokens: cn.dkarbon.enroute.ui.theme.InkTokenSet,
    selected: Boolean,
    enabled: Boolean,
): SeatPalette {
    if (selected) {
        return SeatPalette(tokens.ink, tokens.paper, 2f)
    }
    val alpha = if (enabled) 1f else 0.56f
    return when (tone) {
        SeatMapTone.OPEN_HINT -> SeatPalette(
            fill = tokens.olive.copy(alpha = alpha),
            stroke = tokens.ink.copy(alpha = if (enabled) 0.26f else 0.16f),
            strokeWidthDp = 1.2f,
        )
        SeatMapTone.PARTIAL_HINT -> SeatPalette(
            fill = tokens.amber.copy(alpha = alpha),
            stroke = tokens.ink.copy(alpha = 0.26f),
            strokeWidthDp = 1.2f,
        )
        SeatMapTone.OCCUPIED_HINT -> SeatPalette(
            fill = tokens.cardAlt.copy(alpha = 0.94f),
            stroke = tokens.amber.copy(alpha = 0.90f),
            strokeWidthDp = 1.4f,
        )
        SeatMapTone.UNAVAILABLE -> SeatPalette(
            fill = tokens.cardAlt.copy(alpha = 0.80f),
            stroke = tokens.inkFaint.copy(alpha = 0.55f),
            strokeWidthDp = 1.1f,
        )
        SeatMapTone.ON_SITE_ONLY -> SeatPalette(
            fill = tokens.rust.copy(alpha = 0.14f),
            stroke = tokens.rust.copy(alpha = 0.90f),
            strokeWidthDp = 1.5f,
        )
        SeatMapTone.UNKNOWN -> SeatPalette(
            fill = tokens.paper.copy(alpha = if (enabled) 0.96f else 0.65f),
            stroke = tokens.inkSoft.copy(alpha = 0.75f),
            strokeWidthDp = 1.2f,
        )
    }
}

private fun DrawScope.drawSeatStateMark(
    tone: SeatMapTone,
    center: Offset,
    radius: Float,
    tokens: cn.dkarbon.enroute.ui.theme.InkTokenSet,
) {
    if (radius <= 0f) return
    when (tone) {
        SeatMapTone.OCCUPIED_HINT -> drawLine(
            color = tokens.amber,
            start = Offset(center.x - radius * 0.48f, center.y + radius * 0.48f),
            end = Offset(center.x + radius * 0.48f, center.y - radius * 0.48f),
            strokeWidth = max(1.dp.toPx(), radius * 0.22f),
            cap = StrokeCap.Round,
        )
        SeatMapTone.UNAVAILABLE -> drawLine(
            color = tokens.inkFaint.copy(alpha = 0.80f),
            start = Offset(center.x - radius * 0.42f, center.y),
            end = Offset(center.x + radius * 0.42f, center.y),
            strokeWidth = max(1.dp.toPx(), radius * 0.20f),
            cap = StrokeCap.Round,
        )
        SeatMapTone.ON_SITE_ONLY -> drawCircle(
            color = tokens.rust,
            radius = radius * 0.42f,
            center = center,
            style = Stroke(width = max(1.dp.toPx(), radius * 0.16f)),
        )
        else -> Unit
    }
}

private fun DrawScope.drawSelectionMark(
    center: Offset,
    radius: Float,
    tokens: cn.dkarbon.enroute.ui.theme.InkTokenSet,
) {
    if (radius <= 0f) return
    val path = Path().apply {
        moveTo(center.x - radius * 0.44f, center.y + radius * 0.02f)
        lineTo(center.x - radius * 0.10f, center.y + radius * 0.34f)
        lineTo(center.x + radius * 0.46f, center.y - radius * 0.32f)
    }
    drawPath(
        path = path,
        color = tokens.paper,
        style = Stroke(
            width = max(1.5.dp.toPx(), radius * 0.18f),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        ),
    )
}

private fun DrawScope.drawSeatLabel(
    seat: LibrarySeat,
    center: Offset,
    fill: Color,
    diameter: Float,
    textSizePx: Float,
    maxTextWidth: Float,
    tokens: cn.dkarbon.enroute.ui.theme.InkTokenSet,
) {
    val raw = seat.devName.trim().ifBlank { seat.label.trim() }.ifBlank { seat.devSn.trim() }
    if (raw.isEmpty() || !textSizePx.isFinite() || textSizePx <= 0f) return
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = textSizePx
        typeface = Typeface.DEFAULT
        strokeJoin = Paint.Join.ROUND
    }
    val text = ellipsizeSeatLabel(raw, paint, maxTextWidth)
    if (text.isEmpty()) return
    val luminance = fill.luminance()
    val ink = if (luminance > 0.48f) tokens.ink else tokens.paper
    val halo = if (luminance > 0.48f) tokens.paper else tokens.ink
    val baseline = center.y - (paint.ascent() + paint.descent()) / 2f
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = max(2.dp.toPx(), textSizePx * 0.30f)
    paint.color = halo.copy(alpha = 0.92f).toArgb()
    drawContext.canvas.nativeCanvas.drawText(text, center.x, baseline, paint)
    paint.style = Paint.Style.FILL
    paint.color = ink.toArgb()
    drawContext.canvas.nativeCanvas.drawText(text, center.x, baseline, paint)
}

private fun ellipsizeSeatLabel(raw: String, paint: Paint, maxWidth: Float): String {
    if (maxWidth <= 0f || !maxWidth.isFinite()) return ""
    if (paint.measureText(raw) <= maxWidth) return raw
    val suffix = "…"
    val suffixWidth = paint.measureText(suffix)
    var end = raw.length
    while (end > 1 && paint.measureText(raw, 0, end) + suffixWidth > maxWidth) end--
    return raw.substring(0, end) + suffix
}

@Composable
private fun LibrarySeatMapFallback(
    seats: List<LibrarySeat>,
    selectedIds: Set<Long>,
    canSelect: (LibrarySeat) -> Boolean,
    onToggle: (LibrarySeat) -> Unit,
) {
    val tokens = InkTokens.current
    Column(
        Modifier.fillMaxWidth().padding(top = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "${seats.size} 个座位无有效坐标，保留在列表兜底中",
            color = tokens.inkFaint,
            fontSize = 11.sp,
            lineHeight = 16.sp,
        )
        seats.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { seat ->
                    val selected = seat.id in selectedIds
                    val enabled = canSelect(seat)
                    val toneColor = when (seat.mapTone) {
                        SeatMapTone.OPEN_HINT -> tokens.olive
                        SeatMapTone.PARTIAL_HINT -> tokens.amber
                        SeatMapTone.OCCUPIED_HINT -> tokens.amber
                        SeatMapTone.ON_SITE_ONLY -> tokens.rust
                        else -> tokens.rule
                    }
                    val bg = if (selected) tokens.ink else tokens.paper
                    val fg = when {
                        selected -> tokens.paper
                        enabled -> tokens.ink
                        else -> tokens.inkFaint
                    }
                    val label = seat.devName.trim().ifBlank { seat.label.trim() }.ifBlank { "—" }
                    Box(
                        modifier = Modifier.weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(bg)
                            .border(
                                1.dp,
                                if (selected) tokens.ink else toneColor.copy(alpha = if (enabled) 0.60f else 0.32f),
                                RoundedCornerShape(9.dp),
                            )
                            .clickable(enabled = enabled) { onToggle(seat) }
                            .padding(horizontal = 7.dp, vertical = 8.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = label,
                            color = fg,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
