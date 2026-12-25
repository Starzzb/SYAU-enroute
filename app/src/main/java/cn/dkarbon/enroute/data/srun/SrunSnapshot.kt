package cn.dkarbon.enroute.data.srun

/**
 * 深澜网费「上次成功读取」的只读快照。
 *
 * 口径（AGENTS.md 数据诚实）：
 * - 字段只取自真实接口字段：余额取在线设备 / 套餐余额原文；流量取最近一条结算记录 `totalFlow`，
 *   标签如实写「最近结算流量」，不冒充「本月已用」；剩余流量取套餐包 `remain`；日期取套餐 `settleDate`。
 * - 取不到的字符串字段留空串，界面显示「—」，不填 0。
 * - 不存姓名、学号明文、cookie、密码；存在 Prefs 中，退出登录保留，「清除所有数据」连带清空。
 */
data class SrunSnapshot(
    val balance: String,
    val usedFlow: String,
    val remainFlow: String,
    val deviceCount: Int,
    val settleDate: String,
    val plan: String,
    val status: String,
    val fetchedAt: Long,
) {
    fun toFields(): List<String> = listOf(
        balance,
        usedFlow,
        remainFlow,
        settleDate,
        plan,
        status,
        deviceCount.toString(),
        fetchedAt.toString(),
    )

    companion object {
        fun from(home: SrunHome, settlements: List<SrunSettlement>, fallbackFetchedAt: Long): SrunSnapshot {
            val balance = home.devices.firstOrNull { it.balance.isNotBlank() }?.balance
                ?: home.products.firstOrNull { it.balance.isNotBlank() }?.balance.orEmpty()
            val used = settlements.firstOrNull { it.totalFlow.isNotBlank() }?.totalFlow.orEmpty()
            val remain = home.products.asSequence().flatMap { it.packs.asSequence() }
                .firstOrNull { it.remain.isNotBlank() }?.remain.orEmpty()
            val settleDate = home.products.firstOrNull { it.settleDate.isNotBlank() }?.settleDate.orEmpty()
            return SrunSnapshot(
                balance = balance,
                usedFlow = used,
                remainFlow = remain,
                deviceCount = home.devices.size,
                settleDate = settleDate,
                plan = home.products.firstOrNull()?.name.orEmpty(),
                status = home.profile.status,
                fetchedAt = if (home.fetchedAt > 0L) home.fetchedAt else fallbackFetchedAt,
            )
        }

        fun fromFields(fields: List<String>): SrunSnapshot? {
            if (fields.size < 8) return null
            val at = fields[7].toLongOrNull() ?: return null
            if (at <= 0L) return null
            return SrunSnapshot(
                balance = fields[0],
                usedFlow = fields[1],
                remainFlow = fields[2],
                deviceCount = fields[6].toIntOrNull() ?: 0,
                settleDate = fields[3],
                plan = fields[4],
                status = fields[5],
                fetchedAt = at,
            )
        }
    }
}
