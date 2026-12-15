package cn.dkarbon.enroute.ui.common

import android.content.Context
import android.content.Intent
import android.net.Uri
import cn.dkarbon.enroute.data.DebugLog
import cn.dkarbon.enroute.data.feed.FeedUrls

/**
 * 打开外链的**唯一出口**（2026-12-11）。
 *
 * 详情正文里的链接、附件、PDF 直链、列表条目的「浏览器打开」都从这里走：
 *  · 只放行 http / https（[FeedUrls.safeWebUrl]），`javascript:` / `data:` / `file:` /
 *    `intent:` 这类地址一律不交给系统；
 *  · 打不开（没有浏览器、URI 坏掉）时留一条日志，不再静默吞掉 ——
 *    以前 `runCatching {}` 什么都不说，用户点了一下「没反应」。
 *
 * @return 真的交出去了返回 true
 */
fun openWebUrl(ctx: Context, url: String): Boolean {
    val safe = FeedUrls.safeWebUrl(url)
    if (safe == null) {
        DebugLog.error("FEED", "拒绝打开非网页地址：" + url.take(120))
        return false
    }
    return runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safe)))
    }.onFailure {
        DebugLog.error("FEED", "打不开 $safe · ${it.javaClass.simpleName}: ${it.message}")
    }.isSuccess
}
