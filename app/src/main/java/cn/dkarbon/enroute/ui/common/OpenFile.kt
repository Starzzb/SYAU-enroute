package cn.dkarbon.enroute.ui.common

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import cn.dkarbon.enroute.data.DebugLog
import cn.dkarbon.enroute.data.feed.FeedFiles
import java.io.File

/**
 * 打开本地已下载的附件（2026-12-13）。
 *
 * 走 `FileProvider` 把 `filesDir/feed/files/` 里的文件以 `content://` 交给系统查看器，
 * 不用申请存储权限，也不暴露整个私有目录（provider 只开了 `feed/files/` 与 `updates/`）。
 *
 * @return 真的交出去了返回 true（没有能打开的 App 时 false，调用方可以退回浏览器）
 */
fun openLocalFile(ctx: Context, file: File): Boolean {
    val uri = runCatching {
        FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
    }.getOrNull() ?: run {
        DebugLog.error("FEED", "拿不到本地文件的 content Uri：" + file.name)
        return false
    }
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, FeedFiles.mimeOf(file))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return runCatching {
        ctx.startActivity(intent)
    }.onFailure {
        DebugLog.error("FEED", "打不开本地文件 ${file.name} · ${it.javaClass.simpleName}: ${it.message}")
    }.isSuccess
}
