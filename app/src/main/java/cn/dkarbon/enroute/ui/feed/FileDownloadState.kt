package cn.dkarbon.enroute.ui.feed

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import cn.dkarbon.enroute.data.feed.FeedFiles
import cn.dkarbon.enroute.data.feed.FeedHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 一个附件地址的下载状态（2026-12-13）。
 *
 * 三态：本地已有（[file] 非空）/ 正在下（[downloading]）/ 下载失败（[failed]）。
 * 两种触发：
 *  · [autoDownload]：进详情时自动试一把，**只下小文件**（[AUTO_MAX_BYTES]），
 *    失败不报错、留给手动 —— 免得 20 MB 的附件在后台悄悄吃掉流量；
 *  · [download]：用户点了才下，按完整上限（20 MB）。
 */
@Stable
class FileDownloadState internal constructor(
    private val ctx: Context,
    val url: String,
) {
    var file by mutableStateOf<File?>(null)
        private set
    var downloading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    /** 自动预取只试一次，失败不重试（用户手动点仍可重试） */
    private var autoTried = false

    /** 进详情时先查一次本地缓存（IO） */
    suspend fun checkCache() {
        file = withContext(Dispatchers.IO) { FeedFiles.cached(ctx, url) }
    }

    /**
     * 小文件自动预取：成功就静默换成「已下载」，失败保持原状（不显示「下载失败」）。
     * 只在非计费网络下由调用方触发。
     */
    suspend fun autoDownload() {
        if (autoTried || file != null || downloading) return
        autoTried = true
        downloading = true
        val f = withContext(Dispatchers.IO) { FeedFiles.ensure(ctx, url, AUTO_MAX_BYTES) }
        downloading = false
        if (f != null) file = f
    }

    /** 下载（已存在直接返回）。失败置 [failed]，不抛。 */
    suspend fun download(maxBytes: Int = FeedHttp.MAX_FILE_BYTES): File? {
        if (downloading) return file
        downloading = true
        failed = false
        val f = withContext(Dispatchers.IO) { FeedFiles.ensure(ctx, url, maxBytes) }
        downloading = false
        if (f != null) {
            file = f
        } else {
            failed = true
        }
        return f
    }

    companion object {
        /** 自动预取的单文件上限：只够「一张图 / 一份短通知」 */
        const val AUTO_MAX_BYTES = 2 * 1024 * 1024
    }
}

@Composable
fun rememberFileDownload(url: String): FileDownloadState {
    val ctx = LocalContext.current
    val state = remember(url) { FileDownloadState(ctx, url) }
    LaunchedEffect(url) { state.checkCache() }
    return state
}
