package cn.dkarbon.enroute.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * 调试桥广播入口（2026-12-25）—— 按需触发、只读、仅本机，**不是常驻服务**。
 *
 * 清单里 `exported=true` 只为让 `adb shell am broadcast`（uid 2000）能触发；
 * 不加任何后台服务、不开端口、不联网。两个动作：
 *
 * - `cn.dkarbon.enroute.DEBUG_DUMP`
 *   把 `DebugLog.dump()`（已脱敏的内存日志）+ [DebugProbe] 状态快照写到
 *   `context.getExternalFilesDir("debug")/bridge/latest.txt`
 *   → adb 路径 `/sdcard/Android/data/cn.dkarbon.enroute/files/debug/bridge/latest.txt`；
 *   同时保留最近 [DebugSnapshotFiles.KEEP] 份在 `history/`。
 * - `cn.dkarbon.enroute.DEBUG_CLEAR`
 *   只清 `DebugLog` 的内存缓冲；落盘日志、课表、登录态、偏好一律不动。
 *
 * 调用（**必须带 `-p cn.dkarbon.enroute`**：Android 8+ 的隐式广播限制下，
 * 只有显式指定包的广播才保证送达清单声明的 receiver）：
 *
 * ```powershell
 * adb shell am broadcast -a cn.dkarbon.enroute.DEBUG_DUMP -p cn.dkarbon.enroute
 * adb shell am broadcast -a cn.dkarbon.enroute.DEBUG_CLEAR -p cn.dkarbon.enroute
 * adb pull /sdcard/Android/data/cn.dkarbon.enroute/files/debug/bridge/latest.txt
 * ```
 *
 * 确认渠道有三条：`am broadcast` 的 `result` / `data`（result=0 成功）、
 * logcat `EnRouteDebugBridge`（`adb logcat -s EnRouteDebugBridge:I`）、
 * `DEBUG_DUMP` 后下一次快照里的 `[BRIDGE]` 日志行。
 *
 * 注意：`force-stop` 过的应用收不到广播，需先让进程活着（打开一次 App 或 `adb shell monkey -p … 1`）。
 * 这里不用 `goAsync()`：写的是几十 KB 的本地文件，同步写完就返回，不拖住广播。
 */
class DebugBridgeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val outcome: DebugBridge.BroadcastOutcome = try {
            when (action) {
                DebugBridge.ACTION_DUMP -> DebugBridge.handleDump(context)
                DebugBridge.ACTION_CLEAR -> DebugBridge.handleClear()
                else -> return
            }
        } catch (t: Throwable) {
            DebugBridge.BroadcastOutcome(false, 1, "err=${t.javaClass.simpleName}")
        }

        // am broadcast 默认按有序广播派发；若调用方用的是普通 sendBroadcast，
        // setResult* 会抛异常 —— 吞掉，不影响已完成的写入，logcat 仍有确认。
        runCatching { setResultCode(outcome.resultCode) }
        runCatching { setResultData(outcome.resultData) }
        runCatching { Log.i(DebugBridge.TAG, "$action code=${outcome.resultCode} ${outcome.resultData}") }
    }
}
