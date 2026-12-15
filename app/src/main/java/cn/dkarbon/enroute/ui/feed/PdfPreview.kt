package cn.dkarbon.enroute.ui.feed

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.theme.Space
import cn.dkarbon.enroute.ui.theme.Stroke
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File

/**
 * 下载后的 PDF 内嵌预览（2026-12-13，主人要求「不加库」）。
 *
 * 用系统自带的 [PdfRenderer]（API 21+）把每页渲染成位图，`LazyColumn` 按页懒加载 ——
 * 不引任何 PDF 库，也不把整份文档一次画进内存。
 *
 * 边界（如实）：
 *  · 没有文字选择、搜索、目录、链接跳转；
 *  · 加密 PDF 打不开（PdfRenderer 本身不支持）；
 *  · 每页按屏宽渲染（上限 1080 px），放大看细节请用系统查看器。
 *
 * 线程：PdfRenderer 同一时刻只能开一页，渲染用 [Mutex] 串行。
 */
@Composable
fun PdfPreview(file: File, title: String, onClose: () -> Unit) {
    BackHandler { onClose() }
    val t = InkTokens.current
    val doc = remember(file.path) { PdfDocument.open(file) }
    DisposableEffect(doc) { onDispose { doc?.close() } }

    val density = LocalDensity.current
    val screenW = LocalConfiguration.current.screenWidthDp.dp
    val pageWidthPx = with(density) { screenW.toPx() }.toInt().coerceIn(320, 1080)

    Box(Modifier.fillMaxSize().background(t.paper)) {
        Column(Modifier.fillMaxSize()) {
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
                if (doc != null) {
                    Text(
                        "${doc.pageCount} 页",
                        fontSize = 10.5.sp,
                        color = t.inkFaint,
                        fontFamily = NumericFont,
                        modifier = Modifier.padding(end = Space.l),
                    )
                }
            }
            Box(Modifier.fillMaxWidth().height(Stroke.hairline).background(t.rule))

            if (doc == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("这份 PDF 打不开", fontSize = 12.sp, color = t.inkFaint)
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(Space.s),
                    verticalArrangement = Arrangement.spacedBy(Space.s),
                ) {
                    items(count = doc.pageCount) { index ->
                        PdfPage(doc, index, pageWidthPx)
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfPage(doc: PdfDocument, index: Int, widthPx: Int) {
    val t = InkTokens.current
    var bitmap by remember(doc, index) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(doc, index, widthPx) {
        bitmap = doc.render(index, widthPx)
    }
    val bmp = bitmap
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth().border(Stroke.hairline, t.outline),
        )
    } else {
        // 占位与渲染后的高度差不多，滚动时不至于整页跳
        Box(
            Modifier.fillMaxWidth().height(420.dp).background(t.cardAlt)
                .border(Stroke.hairline, t.outline),
            contentAlignment = Alignment.Center,
        ) {
            Text("第 ${index + 1} 页", fontSize = 11.sp, color = t.inkFaint, fontFamily = NumericFont)
        }
    }
}

/** PdfRenderer 的薄壳：持文件描述符 + 渲染器，按需渲染单页 */
private class PdfDocument private constructor(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
) : Closeable {

    private val lock = Mutex()

    val pageCount: Int = renderer.pageCount

    companion object {
        /** 打不开（加密 / 坏文件）返回 null；描述符不泄漏 */
        fun open(file: File): PdfDocument? {
            val pfd = runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            }.getOrNull() ?: return null
            val renderer = runCatching { PdfRenderer(pfd) }.getOrNull()
            if (renderer == null) {
                runCatching { pfd.close() }
                return null
            }
            return PdfDocument(pfd, renderer)
        }
    }

    suspend fun render(index: Int, targetWidthPx: Int): ImageBitmap? = lock.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                if (index !in 0 until pageCount) return@runCatching null
                val page = renderer.openPage(index)
                try {
                    val scale = targetWidthPx.toFloat() / page.width.toFloat()
                    val w = targetWidthPx.coerceAtLeast(1)
                    val h = (page.height * scale).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    // PDF 页默认透明底，不先铺白会得到一张黑底图
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    val matrix = Matrix().apply { setScale(scale, scale) }
                    page.render(bmp, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp.asImageBitmap()
                } finally {
                    page.close()
                }
            }.getOrNull()
        }
    }

    override fun close() {
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }
}
