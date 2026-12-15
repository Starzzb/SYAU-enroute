package cn.dkarbon.enroute.ui.feed

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.data.feed.FeedFiles
import cn.dkarbon.enroute.data.feed.FeedImages
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.theme.Space
import cn.dkarbon.enroute.ui.theme.Stroke
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 已下载附件的**软件内预览**（2026-12-13，主人要求「图片/文本也要能直接看」）。
 *
 * 不加任何库，靠系统能力：
 *  · PDF —— `PdfRenderer`（见 [PdfPreview]）；
 *  · 图片 —— `BitmapFactory` 按目标宽度采样；
 *  · txt / csv —— 读前 512 KB、按行懒加载，等宽字体。
 *
 * Office / 压缩包这类没有内置渲染的，仍交系统查看器（调用方判断）。
 */
enum class LocalPreviewKind { PDF, IMAGE, TEXT, OTHER }

fun previewKindOf(file: File): LocalPreviewKind = when (file.extension.lowercase()) {
    "pdf" -> LocalPreviewKind.PDF
    "jpg", "jpeg", "png", "gif", "webp" -> LocalPreviewKind.IMAGE
    "txt", "csv" -> LocalPreviewKind.TEXT
    else -> LocalPreviewKind.OTHER
}

@Composable
fun LocalPreviewScreen(file: File, title: String, onClose: () -> Unit) {
    when (previewKindOf(file)) {
        LocalPreviewKind.PDF -> PdfPreview(file = file, title = title, onClose = onClose)
        LocalPreviewKind.IMAGE -> ImagePreview(file = file, title = title, onClose = onClose)
        LocalPreviewKind.TEXT -> TextPreview(file = file, title = title, onClose = onClose)
        // 理论上走不到：调用方把 OTHER 交给系统查看器。兜底直接关掉，不留白屏。
        LocalPreviewKind.OTHER -> LaunchedEffect(Unit) { onClose() }
    }
}

/** 图片预览：按屏宽采样解码，不裁切，纵向滚动看长图 */
@Composable
private fun ImagePreview(file: File, title: String, onClose: () -> Unit) {
    BackHandler { onClose() }
    val t = InkTokens.current
    val density = LocalDensity.current
    val screenW = LocalConfiguration.current.screenWidthDp.dp
    val targetPx = with(density) { screenW.toPx() }.toInt().coerceIn(320, 1600)

    var bitmap by remember(file.path) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(file.path, targetPx) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                val sample = FeedImages.sampleSizeFor(bounds.outWidth, bounds.outHeight, targetPx)
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(file.path, opts)?.asImageBitmap()
            }.getOrNull()
        }
    }

    Box(Modifier.fillMaxSize().background(t.paper)) {
        Column(Modifier.fillMaxSize()) {
            PreviewTopBar(title = title, onClose = onClose)
            Box(Modifier.fillMaxWidth().height(Stroke.hairline).background(t.rule))
            val bmp = bitmap
            if (bmp == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("正在读取图片…", fontSize = 12.sp, color = t.inkFaint)
                }
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Image(
                        bitmap = bmp,
                        contentDescription = null,
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** 文本预览：读前 512 KB，按行懒加载；等宽字体，长行自动折行 */
@Composable
private fun TextPreview(file: File, title: String, onClose: () -> Unit) {
    BackHandler { onClose() }
    val t = InkTokens.current
    var text by remember(file.path) { mutableStateOf<String?>(null) }
    LaunchedEffect(file.path) {
        text = withContext(Dispatchers.IO) { FeedFiles.readText(file) }
    }

    val body = text
    val lines = remember(body) { body?.split('\n').orEmpty() }
    val shown = lines.take(MAX_TEXT_LINES)
    val truncated = lines.size > MAX_TEXT_LINES || file.length() > FeedFiles.TEXT_PREVIEW_BYTES

    Box(Modifier.fillMaxSize().background(t.paper)) {
        Column(Modifier.fillMaxSize()) {
            PreviewTopBar(
                title = title,
                onClose = onClose,
                trailing = if (truncated) "前 ${shown.size} 行" else null,
            )
            Box(Modifier.fillMaxWidth().height(Stroke.hairline).background(t.rule))
            when {
                body == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("正在读取…", fontSize = 12.sp, color = t.inkFaint)
                }
                body.isBlank() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("这个文件没有可读文字", fontSize = 12.sp, color = t.inkFaint)
                }
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = Space.l, vertical = Space.m),
                ) {
                    items(count = shown.size) { i ->
                        SelectionContainer {
                            Text(
                                // 空行也给一点高度，否则整篇挤在一起
                                shown[i].ifEmpty { " " },
                                fontSize = 11.5.sp,
                                lineHeight = 18.sp,
                                fontFamily = FontFamily.Monospace,
                                color = t.ink,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 预览页共用顶栏：返回 + 标题 + 可选右侧计数 */
@Composable
private fun PreviewTopBar(title: String, onClose: () -> Unit, trailing: String? = null) {
    val t = InkTokens.current
    Row(
        Modifier.fillMaxWidth().height(44.dp).padding(start = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = "返回",
                tint = t.inkSoft,
            )
        }
        Text(
            title,
            fontSize = 12.sp,
            color = t.inkSoft,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Text(
                trailing,
                fontSize = 10.5.sp,
                color = t.inkFaint,
                fontFamily = NumericFont,
                modifier = Modifier.padding(end = Space.l),
            )
        }
    }
}

/** 单次渲染的行数上限：再多也不是「看一眼前言」 */
private const val MAX_TEXT_LINES = 5_000
