package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.UpdateCenter
import cn.dkarbon.enroute.data.UpdatePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 更新清单的源顺序与缓存绕行（2026-11-16）。
 *
 * 背景：真机上「检查更新」长期卡在「正在连接服务器…」。2026-11-16 实测发现
 * **主力源国内超时、两个自建回落全都是死的**（18082=连接被掐、18081=404，
 * nginx 里根本没配 `/app/` 这条路由）。改版后主力换成 jsDelivr（5 次全通 428–656ms）。
 *
 * 这组测试锁住三件容易在下次改动中被悄悄破坏的事：
 *   1. 顺序（jsDelivr 必须在最前，死掉的自建机必须在最后）
 *   2. 每条都带按小时变化的 cache-busting 参数（否则 jsDelivr 的 12 小时缓存会让用户半年看不到新版）
 *   3. 参数格式是 `yyyyMMddHH`（不能带 ':' 或 '-' 以外的怪字符，会破坏 URL）
 */
class UpdateSourceOrderTest {

    private val urls = UpdateCenter.MANIFEST_URLS

    @Test
    fun `镜像源优先于自建分发口兜底`() {
        assertTrue("首位必须是镜像源", urls.first().contains("gh-proxy.com"))
        val mirrorIdx = urls.indexOfFirst { it.contains("gh-proxy.com") || it.contains("ghproxy.net") }
        val selfIdx = urls.indexOfFirst { it.contains(UpdatePolicy.SELF_HOST_HOST) }
        assertTrue("镜像源必须排在自建分发口之前", mirrorIdx in 0 until selfIdx)
        assertTrue("自建分发口必须保留作兜底", selfIdx > 0)
    }

    @Test
    fun `清单源都通过白名单校验`() {
        assertTrue(urls.size >= 3)
        assertTrue(urls.all { it.startsWith("https://") || it.contains(UpdatePolicy.SELF_HOST_HOST) })
    }

    @Test
    fun `自建源排在镜像之后作兜底，且落在 app 前缀下`() {
        // 2026-12-28 m66 起：清单镜像优先、自建兜底。
        val selfIdx = urls.indexOfFirst { it.contains(UpdatePolicy.SELF_HOST_HOST) }
        assertTrue("自建源必须排在镜像源之后作兜底", selfIdx > urls.indexOfFirst { it.contains("gh-proxy.com") })
        assertEquals(
            "自建清单地址必须是那个常量（端口与前缀都钉死）",
            UpdatePolicy.SELF_HOST_MANIFEST_URL,
            urls[selfIdx],
        )
        assertTrue("自建清单必须在 /app/ 下", urls[selfIdx].endsWith("/app/latest.json"))
    }

    @Test
    fun `自建口只认那个主机端口和 app 前缀`() {
        assertTrue(UpdatePolicy.isAllowedSelfHost(UpdatePolicy.SELF_HOST_APK_URL))
        assertTrue(UpdatePolicy.isAllowedSelfHost(UpdatePolicy.SELF_HOST_MANIFEST_URL))
        // 端口、目录、协议、主机 —— 任一项不同就拒（明文口只开了这一个格子）
        assertTrue("18081 不走这条口", !UpdatePolicy.isAllowedSelfHost("http://47.95.12.198:18081/app/x.apk"))
        assertTrue("目录本身不是文件", !UpdatePolicy.isAllowedSelfHost("http://47.95.12.198:18082/app/"))
        assertTrue("别的路径应拒", !UpdatePolicy.isAllowedSelfHost("http://47.95.12.198:18082/map/api/dataset"))
        assertTrue("https 不走明文口", !UpdatePolicy.isAllowedSelfHost("https://47.95.12.198:18082/app/x.apk"))
        assertTrue("别的 IP 应拒", !UpdatePolicy.isAllowedSelfHost("http://47.95.12.199:18082/app/x.apk"))
    }

    @Test
    fun `下载候选镜像 Release 优先、自建分发口兜底`() {
        val original = "https://github.com/Starzzb/SYAU-enroute/releases/download/m22/SYAU-enroute-m22.apk"
        val candidates = UpdatePolicy.candidatesOf(original)
        assertEquals("第一项是 gh-proxy 镜像", "gh-proxy 镜像", UpdatePolicy.channelLabelOf(candidates.first()))
        assertEquals("第二项是 ghproxy 镜像", "ghproxy 镜像", UpdatePolicy.channelLabelOf(candidates[1]))
        assertEquals("倒数第二项是自建分发口兜底", UpdatePolicy.SELF_HOST_APK_URL, candidates[candidates.lastIndex - 1])
        assertEquals("最后一项是 GitHub 直连兜底", original, candidates.last())

        // 若入口本身就是自建口地址，候选就是单条自建口（不拼镜像前缀）
        assertEquals(listOf(UpdatePolicy.SELF_HOST_APK_URL), UpdatePolicy.candidatesOf(UpdatePolicy.SELF_HOST_APK_URL))
    }

    @Test
    fun `入口校验允许自建口 APK 但拒绝其它 http 地址`() {
        assertTrue(UpdatePolicy.isAllowedManifestUrl(UpdatePolicy.SELF_HOST_APK_URL))
        assertTrue(UpdatePolicy.isAllowedManifestUrl("https://github.com/Starzzb/SYAU-enroute/releases/download/m22/a.apk"))
        assertTrue(!UpdatePolicy.isAllowedManifestUrl("http://evil.example.com/a.apk"))
        assertTrue(!UpdatePolicy.isAllowedManifestUrl("http://47.95.12.198:18082/map/api/patches"))
    }

    @Test
    fun `清单地址都是 https 或已放行明文的自建机`() {
        urls.forEach { u ->
            val ok = u.startsWith("https://") || u.contains("47.95.12.198")
            assertTrue("清单地址 $u 既不是 https 也不是已放行明文的自建机", ok)
        }
    }

    // ── 下载镜像 ───────────────────────────────────────────

    @Test
    fun `镜像地址由已校验的入口地址拼出`() {
        val original = "https://github.com/Starzzb/SYAU-enroute/releases/download/m22/SYAU-enroute-m22.apk"
        val list = cn.dkarbon.enroute.data.UpdatePolicy.mirrorsOf(original)
        assertEquals("最后一项才是直连兜底（国内镜像首选）", original, list.last())
        assertTrue("应至少有一个镜像", list.size >= 2)
        list.dropLast(1).forEach {
            assertTrue("镜像 $it 必须以镜像域开头且原样包含原始地址", it.endsWith(original) && it != original)
        }
    }

    @Test
    fun `帮助与反馈链接指向公开 GitHub 而不是 403 的目录口`() {
        assertEquals("https://github.com/Starzzb/SYAU-enroute/issues", cn.dkarbon.enroute.ui.settings.ISSUES_PAGE)
    }

    @Test
    fun `入口地址校验拒绝镜像域（钉死只针对入口）`() {
        // latest.json 里的 url 必须是本仓库 Releases —— 镜像地址不许当入口
        val mirror = "https://gh-proxy.com/https://github.com/Starzzb/SYAU-enroute/releases/download/m22/a.apk"
        assertTrue("镜像地址不应通过入口校验", !cn.dkarbon.enroute.data.UpdatePolicy.isAllowedApkUrl(mirror))
    }

    @Test
    fun `镜像域允许作为下载跳转目标`() {
        assertTrue(
            "gh-proxy 应允许跳转",
            cn.dkarbon.enroute.data.UpdatePolicy.isAllowedRedirect("https://gh-proxy.com/x"),
        )
        assertTrue(
            "ghproxy.net 应允许跳转（国内镜像）",
            cn.dkarbon.enroute.data.UpdatePolicy.isAllowedRedirect("https://ghproxy.net/x"),
        )
        assertTrue(
            "ghfast.top 当前 DNS 解析失败，不再作为下载源",
            "ghfast.top" !in cn.dkarbon.enroute.data.UpdatePolicy.MIRROR_HOSTS,
        )
        assertTrue(
            "objects.githubusercontent.com 仍应允许",
            cn.dkarbon.enroute.data.UpdatePolicy.isAllowedRedirect("https://objects.githubusercontent.com/x"),
        )
        assertTrue(
            "无关域名仍应拒绝",
            !cn.dkarbon.enroute.data.UpdatePolicy.isAllowedRedirect("https://evil.com/x"),
        )
        // 2026-12-06 复测里给的是错误页（Content-Length 195 字节）的那两个，别再放进来
        assertTrue(
            "gh-proxy.net 给的是错误页，不放行",
            !cn.dkarbon.enroute.data.UpdatePolicy.isAllowedRedirect("https://gh-proxy.net/x"),
        )
        assertTrue(
            "gitproxy.click 给的是错误页，不放行",
            !cn.dkarbon.enroute.data.UpdatePolicy.isAllowedRedirect("https://gitproxy.click/x"),
        )
    }

    // ── 渠道名（浮层上要显示给用户） ────────────────────────

    @Test
    fun `每条候选都有能念给人听的渠道名`() {
        val original = "https://github.com/Starzzb/SYAU-enroute/releases/download/m22/SYAU-enroute-m22.apk"
        val candidates = UpdatePolicy.candidatesOf(original)
        val labels = candidates.map { UpdatePolicy.channelLabelOf(it) }
        assertEquals("第一项是 gh-proxy 镜像", "gh-proxy 镜像", labels.first())
        assertEquals("最后一项是 GitHub 直连", "GitHub 直连", labels.last())
        assertTrue("渠道名不许出现「未知渠道」", labels.none { it == "未知渠道" })
        assertTrue("渠道名不许为空", labels.none { it.isBlank() })
        // 认不出的地址回主机名，不编造
        assertEquals("evil.com", UpdatePolicy.channelLabelOf("https://evil.com/a.apk"))
    }

    // ── cache-busting ──────────────────────────────────────

    @Test
    fun `cache-busting 参数正确拼接`() {
        val u = "https://cdn.jsdelivr.net/gh/a/b@master/c/latest.json"
        assertEquals("$u?t=2026111613", UpdateCenter.cacheBusted(u, "2026111613"))
    }

    @Test
    fun `已有查询串时用 and 连接`() {
        val u = "https://example.com/x.json?foo=1"
        assertEquals("$u&t=2026111613", UpdateCenter.cacheBusted(u, "2026111613"))
    }

    @Test
    fun `空时间戳不改变原地址`() {
        val u = "https://example.com/x.json"
        assertEquals(u, UpdateCenter.cacheBusted(u, ""))
    }

    @Test
    fun `时间戳是 yyyyMMddHH 形态`() {
        // 用固定时间点，避免跨时区/跨日抖动
        val stamp = UpdateCenter.hourStamp(1_700_000_000_000L)
        assertEquals("长度应为 10 位", 10, stamp.length)
        assertTrue("应为纯数字，实际 $stamp", stamp.all { it.isDigit() })
        assertTrue("年份前四位应是 2023", stamp.startsWith("2023"))
        // 小时必须在 00..23 之间（SimpleDateFormat 的 HH 不含 AM/PM）
        val hour = stamp.substring(8).toInt()
        assertTrue("小时 $hour 超出 0..23", hour in 0..23)
    }

    @Test
    fun `每条源都能被 cache-busted 且不破坏原地址`() {
        val stamp = "2026111613"
        urls.forEach { u ->
            val busted = UpdateCenter.cacheBusted(u, stamp)
            assertTrue("$u 附加参数后应仍以原地址开头", busted.startsWith(u))
            assertTrue("$u 附加参数后应含 t=$stamp", busted.contains("t="))
        }
    }
}
