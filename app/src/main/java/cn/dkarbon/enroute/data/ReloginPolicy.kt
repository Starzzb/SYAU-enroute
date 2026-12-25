package cn.dkarbon.enroute.data

/**
 * 自动续期失败计数只保护「已经被学校明确拒绝的账号密码」。
 *
 * 离线、不在校园网、DNS/连接超时、页面暂时不可用都不是密码错误，不能消耗三次机会，
 * 更不能把用户的加密凭据永久锁到手动输入。旧版把每次登录失败（包括断网）都计数，
 * [FAILURE_POLICY_VERSION] 用于一次性清理旧口径留下的计数；真实拒绝仍会重新累计。
 * 版本 3：此前一版已经在真机消耗掉暂停额度的安装，升级后给当前有效密文一次重新验证的机会；
 * 若学校再次明确拒绝，仍会重新累计到 3 次并暂停，不清除或改写用户的密文。
 */
object ReloginPolicy {
    const val FAILURE_POLICY_VERSION: Int = 3

    fun countsTowardPause(error: Throwable?): Boolean =
        error is UrpClient.CredentialsRejectedException

    fun migratedFailureCount(policyVersion: Int, storedFailures: Int): Int =
        if (policyVersion < FAILURE_POLICY_VERSION) 0 else storedFailures.coerceAtLeast(0)
}
