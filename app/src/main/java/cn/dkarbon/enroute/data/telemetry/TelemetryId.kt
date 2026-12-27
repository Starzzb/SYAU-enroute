package cn.dkarbon.enroute.data.telemetry

import java.security.MessageDigest

/**
 * 事件里的几个「不是身份的身份」。
 *
 * ## `i` 安装标识：跨天可拼
 *
 * `i = SHA-256(installId).take(16)`，64 bit。`installId` 是 128 位随机数，只存在本机 Prefs 里，
 * 一次都不出门；出门的是它的哈希前 16 位 —— 反推不回 installId，两台设备也不会撞。
 *
 * 为什么要跨天可拼：活跃统计需要「同一台设备的连续多天」，否则连「一共多少人用过」都答不出来。
 * 早先设计的每日轮换 `d` 跨天拼不起来、现已退役移除，客户端不再生成也不再发送 `d`。
 *
 * 隐私边界没有变：不传学号、姓名、课程名、搜索词、设备硬件标识。`i` 与本机安装绑定，
 * 卸载重装即换新身份，服务端拿不到任何能回指到人的东西。
 *
 * ## `s` 会话标识
 *
 * 进程内随机 4 位十六进制，只用于把同一次使用里的事件串起来。它跟着进程死，
 * 不进 Prefs、不跨重启 —— 重启就是新的 `s`。
 */
object TelemetryId {

    /** 安装标识：`SHA-256(installId)` 的前 16 位十六进制（64 bit） */
    fun install(installId: String): String {
        if (installId.isBlank()) return ""
        val digest = MessageDigest.getInstance("SHA-256").digest(installId.toByteArray(Charsets.UTF_8))
        return hex(digest).take(16)
    }

    /** 会话标识：4 位十六进制，进程内一次 */
    fun newSession(): String {
        val bytes = ByteArray(2)
        java.security.SecureRandom().nextBytes(bytes)
        return hex(bytes)
    }

    /** 安装标识的原像：128 位随机，本地生成、永不上传 */
    fun newInstallId(): String {
        val bytes = ByteArray(16)
        java.security.SecureRandom().nextBytes(bytes)
        return hex(bytes)
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
}
