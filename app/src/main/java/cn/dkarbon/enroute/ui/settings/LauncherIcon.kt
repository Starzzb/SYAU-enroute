package cn.dkarbon.enroute.ui.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import cn.dkarbon.enroute.R

/**
 * 「在轨」13 枚预设桌面图标（docs/design/icon-variants-2026-12-25）。
 * 通过 AndroidManifest 中的 13 个 activity-alias 切换：任意时刻只启用一个 alias，
 * 默认启用 Icon01（墨紫原版，对应 manifest 中 enabled=true）。
 */
data class LauncherIcon(
    val code: String,
    val name: String,
    val note: String,
    val aliasSuffix: String,
    @DrawableRes val previewRes: Int,
)

object LauncherIcons {
    val ALL: List<LauncherIcon> = listOf(
        LauncherIcon("V01", "墨紫原版", "默认主标", "Icon01", R.drawable.ic_v01_preview),
        LauncherIcon("V02", "暖纸墨紫", "浅底深标", "Icon02", R.drawable.ic_v02_preview),
        LauncherIcon("V03", "透底墨紫", "墨紫标·暖纸底", "Icon03", R.drawable.ic_v03_preview),
        LauncherIcon("V04", "透底暖白", "暖白标·墨紫底", "Icon04", R.drawable.ic_v04_preview),
        LauncherIcon("V05", "纯黑·白标", "最高对比", "Icon05", R.drawable.ic_v05_preview),
        LauncherIcon("V06", "纯白·黑标", "纯白底黑标", "Icon06", R.drawable.ic_v06_preview),
        LauncherIcon("V07", "单色墨", "单色墨标·暖纸底", "Icon07", R.drawable.ic_v07_preview),
        LauncherIcon("V08", "单色白", "单色白标·夜底", "Icon08", R.drawable.ic_v08_preview),
        LauncherIcon("V09", "松针·纸", "浅色强调", "Icon09", R.drawable.ic_v09_preview),
        LauncherIcon("V10", "松青双色·夜", "深色强调", "Icon10", R.drawable.ic_v10_preview),
        LauncherIcon("V11", "松青渐变", "晨昏渐变", "Icon11", R.drawable.ic_v11_preview),
        LauncherIcon("V12", "苔青·纸", "低存在感", "Icon12", R.drawable.ic_v12_preview),
        LauncherIcon("V13", "墨线·描边", "线稿细描", "Icon13", R.drawable.ic_v13_preview),
    )

    fun aliasClass(pkg: String, item: LauncherIcon): String = "$pkg.launcher.${item.aliasSuffix}"

    fun currentCode(context: Context): String {
        val pm = context.packageManager
        val pkg = context.packageName
        for (item in ALL) {
            val state = pm.getComponentEnabledSetting(ComponentName(pkg, aliasClass(pkg, item)))
            if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return item.code
        }
        return ALL.first().code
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
            if (pm.getComponentEnabledSetting(cn) != desired ||
                (item.code == target.code && desired == PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
            ) {
                pm.setComponentEnabledSetting(cn, desired, flags)
            }
        }
        return true
    }
}
