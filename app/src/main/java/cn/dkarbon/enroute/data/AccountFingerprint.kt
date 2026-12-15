package cn.dkarbon.enroute.data

import java.security.MessageDigest

/**
 * 登录账号的**本机指纹**（2026-12-15，票 03）。
 *
 * 为什么需要：换账号时如果不清上一份的派生数据（课表文件、历年课表、成绩缓存），
 * 一旦新一轮抓取失败，界面/磁盘上还摆着上一个人的课表与成绩 —— 这是红线。
 * 但「上次登录的是谁」不能明文存学号，所以存单向指纹，只用于本机比对。
 *
 * 口径：SHA-256(账号去空白，小写) 前 8 字节 → 16 位 hex。不可逆、不可跨账号碰撞（实用意义上）。
 * 纯函数，JVM 单测直接打。
 */
object AccountFingerprint {

    fun of(user: String): String {
        val n = user.trim().lowercase()
        if (n.isEmpty()) return ""
        val d = MessageDigest.getInstance("SHA-256").digest(n.toByteArray(Charsets.UTF_8))
        return d.take(8).joinToString("") { "%02x".format(it) }
    }
}
