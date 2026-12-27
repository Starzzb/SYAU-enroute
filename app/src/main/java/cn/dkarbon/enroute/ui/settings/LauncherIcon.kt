package cn.dkarbon.enroute.ui.settings

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import cn.dkarbon.enroute.R

/**
 * 桌面图标（2026-12-26 图标换代）：
 *
 * 上一代 13 枚「在轨」图标（V01–V13）已全部退役、资源删除。
 * 新一代统一用「叶饰·鸟形」：**暖纸陶红（V16）为全局默认**，其余三枚配色供自定义选。
 *
 * 通过 `AndroidManifest` 中的 4 个 `activity-alias` 切换，任意时刻只启用一个 alias。
 * 默认启用 [DEFAULT]（对应 manifest 中 `Icon16` `enabled="true"`）。
 */
data class LauncherIcon(
    val code: String,
    val name: String,
    val note: String,
    val aliasSuffix: String,
    @DrawableRes val previewRes: Int,
)

object LauncherIcons {
    /** 默认图标：暖纸墨紫·陶土红首（V16） */
    const val DEFAULT_CODE = "V16"

    val ALL: List<LauncherIcon> = listOf(
        LauncherIcon("V16", "暖纸陶红", "默认主标 · 陶红首叶", "Icon16", R.drawable.ic_v16_preview),
        LauncherIcon("V14", "苍绿月白", "深苍绿底 · 月白叶", "Icon14", R.drawable.ic_v14_preview),
        LauncherIcon("V15", "暖纸竹青", "暖纸底 · 竹青叶", "Icon15", R.drawable.ic_v15_preview),
        LauncherIcon("V17", "松针陶红", "松针底 · 陶红首叶", "Icon17", R.drawable.ic_v17_preview),
    )

    val DEFAULT: LauncherIcon get() = ALL.first()

    fun aliasClass(pkg: String, item: LauncherIcon): String = "$pkg.launcher.${item.aliasSuffix}"

    /**
     * 读当前生效的图标代号。
     *
     * 优先看系统实际解析到的 launcher activity（兼容老安装里「Icon16 曾被手动禁用为 false」、
     * 其它 alias 处于 DEFAULT 的情况）；解析不到再按组件启用设置回落。
     */
    fun currentCode(context: Context): String {
        val pm = context.packageManager
        val pkg = context.packageName
        val resolved = runCatching {
            pm.resolveActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg),
                PackageManager.MATCH_DEFAULT_ONLY,
            )
        }.getOrNull()
        val cls = resolved?.activityInfo?.name
        val byResolve = ALL.firstOrNull { aliasClass(pkg, it) == cls }
        if (byResolve != null) return byResolve.code

        for (item in ALL) {
            val state = pm.getComponentEnabledSetting(ComponentName(pkg, aliasClass(pkg, item)))
            if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && item.code == DEFAULT_CODE)
            ) return item.code
        }
        return DEFAULT_CODE
    }

    /**
     * 启动时兜底校正（2026-12-26 图标换代安全网）：
     *
     * 换代前老用户可能在 App 里手动启用过 `Icon02` 或 `Icon06`（`ENABLED`），升级后那些 alias
     * 已被删除，而新的默认 `Icon16` 在旧包里曾被写死为 `COMPONENT_ENABLED_STATE_DISABLED` ——
     * 若不校正，桌面上会出现「没有任何可用图标」或仍是旧入口状态。
     *
     * 规则：
     *   1. 若 4 枚新 alias 中**恰好有一个**处于启用态（ENABLED，或 DEFAULT 的 Icon16），不动；
     *   2. 否则强制把目标 alias（优先当前显式 ENABLED 的新 alias，否则默认 Icon16）启用，
     *      其余显式禁用，保证桌面恰好一枚图标。
     */
    fun ensureSingleEnabled(context: Context) {
        runCatching {
            val pm = context.packageManager
            val pkg = context.packageName
            val resolved = runCatching {
                pm.resolveActivity(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg),
                    PackageManager.MATCH_DEFAULT_ONLY,
                )
            }.getOrNull()
            val cls = resolved?.activityInfo?.name
            val resolvedItem = ALL.firstOrNull { aliasClass(pkg, it) == cls }
            val explicitEnabled = ALL.filter {
                pm.getComponentEnabledSetting(ComponentName(pkg, aliasClass(pkg, it))) ==
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            }
            // 已经能解析到一枚新图标，且没有第二枚显式 ENABLED 的新图标：视为状态一致
            if (resolvedItem != null && explicitEnabled.size <= 1) return

            val keep = explicitEnabled.firstOrNull() ?: DEFAULT
            apply(context, keep.code)
        }
    }

    /** 只启用目标 alias、关闭其余全部；传 DONT_KILL_APP 避免切换时杀掉当前进程。 */
    fun apply(context: Context, code: String): Boolean {
        val pm = context.packageManager
        val pkg = context.packageName
        val target = ALL.firstOrNull { it.code == code } ?: return false
        val flags = PackageManager.DONT_KILL_APP
        for (item in ALL) {
            val cn = ComponentName(pkg, aliasClass(pkg, item))
            val desired = if (item.code == target.code) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            if (pm.getComponentEnabledSetting(cn) != desired) {
                pm.setComponentEnabledSetting(cn, desired, flags)
            }
        }
        return true
    }
}
