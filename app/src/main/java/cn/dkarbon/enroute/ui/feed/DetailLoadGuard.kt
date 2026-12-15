package cn.dkarbon.enroute.ui.feed

/**
 * 详情加载的**代次闸门**（2026-12-11）。
 *
 * 详情正文是「点开才抓」的异步操作。快速连点两条、或者点开后马上返回，
 * 先发出的请求可能后完成 —— 那时它拿着的已经是上一屏的状态。
 * 以前 `open()` 每次都起一个新协程、没有任何作废机制，于是会出现
 * 「点 A 又点 B，最后显示的是 A 的正文」或者「返回列表后详情自己又弹回来」。
 *
 * 这里只做一件事：给每次加载发一个递增的 token，回来时问一句「我还是当前那一次吗」。
 * 网络本身仍在 IO 线程跑（阻塞读不能被打断），只是**结果不再有权写入界面**。
 * 逻辑是纯内存的，JVM 单测直接打。
 */
internal class DetailLoadGuard {

    private var seq = 0L
    private var currentKey: String? = null

    /** 开始一次加载，返回本次 token */
    @Synchronized
    fun begin(key: String): Long {
        seq++
        currentKey = key
        return seq
    }

    /** 这次结果还能不能上屏 */
    @Synchronized
    fun isCurrent(token: Long, key: String): Boolean = token == seq && currentKey == key

    /** 关闭详情 / 主动作废：之后所有在途结果都不算当前 */
    @Synchronized
    fun cancel() {
        seq++
        currentKey = null
    }
}
