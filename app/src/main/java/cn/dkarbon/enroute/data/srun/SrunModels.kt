package cn.dkarbon.enroute.data.srun

/**
 * 深澜（srun）认证计费系统的数据模型。
 *
 * 来源：`https://a.syau.edu.cn:8800/`，深澜认证计费系统 v5.3.0，自服务端。
 * 实测日期 **2026-12-01**，原始 HTML 见 `docs/实测-深澜网费系统.md`。
 *
 * ## 全是**只读**数据
 *
 * 这套系统的写操作（下线设备、禁用产品、改套餐、绑 MAC、转移余额）一律不碰 ——
 * 和 `AGENTS.md` 的「只读教务」同理，只取数不动账。
 *
 * ## 数据诚实的口径
 *
 * 所有「可能为空」的字段都用 `String` 且默认 `""`，不填 0、不猜；
 * 数值字段另给 `null` 表达「没取到」，由 UI 决定显示「暂缺」。
 * 深澜自己的空值就是 `--`（缴费清单里常见），解析时统一转成空串。
 */

/** 用户信息区（首页左栏那 4 行）。 */
data class SrunProfile(
    /** 学号。深澜叫「用户名」 */
    val username: String = "",
    /** 姓名 */
    val name: String = "",
    /** 账号状态，如「正常」 */
    val status: String = "",
    /** 无感知认证是否开启（页面上是「已开启 / 未开启」的按钮文字） */
    val macAuth: String = "",
) {
    val hasData: Boolean get() = username.isNotBlank() || name.isNotBlank()
}

/**
 * 一台在线设备 / 一条在线会话。
 *
 * 首页「在线信息」表，8 列。注意深澜把**当前在线**也放进同一张表，
 * 所以这里没有「是否在线」字段 —— 表里出现的就都是在线会话。
 */
data class SrunOnlineDevice(
    val username: String = "",
    val ipv4: String = "",
    val ipv6: String = "",
    /** 上线时间，形如 `2026-12-01 17:30:12`，原样保留 */
    val onlineAt: String = "",
    /** 已用时长，形如 `13时5分28秒`，原样保留 */
    val duration: String = "",
    val productName: String = "",
    /** MAC 地址，深澜用连字符大写，形如 `AA-BB-CC-DD-EE-FF` */
    val mac: String = "",
    /** 当前余额，原样字符串（"0" / "12.50"） */
    val balance: String = "",
)

/**
 * 一个已订购的产品（套餐）。
 *
 * 首页「产品信息」表，外层 6 列 + 内层套餐包。
 * 内外两层是**嵌套表格**，解析时不能简单按 `</table>` 切。
 */
data class SrunProduct(
    val id: String = "",
    val name: String = "",
    /** 已用时长 */
    val duration: String = "",
    /** 使用次数 */
    val usedTimes: String = "",
    /** 产品余额 */
    val balance: String = "",
    /** 结算日期，形如 `2026-12-25` */
    val settleDate: String = "",
    /** 套餐包明细（内层表格展开的那 8 个包） */
    val packs: List<SrunPack> = emptyList(),
)

/**
 * 套餐包（产品信息里展开的那一层）。
 *
 * 剩余流量与百分比从「统计」列的按钮文字里取：
 * `总流量：100.00M` / `可用流量：100.00M` / `100%`。
 */
data class SrunPack(
    val name: String = "",
    /** 剩余流量，如 `100.00M` */
    val remain: String = "",
    /** 过期时间，如 `2026-11-26` */
    val expireAt: String = "",
    /** 总流量，如 `100.00M` */
    val totalFlow: String = "",
    /** 可用流量，如 `100.00M` */
    val usableFlow: String = "",
    /** 用量百分比，如 `100%` */
    val percent: String = "",
)

/**
 * 一条结算记录（`/log/check-out`）。
 *
 * **这是查流量的地方**：深澜把「这个结算周期用了多少流量」放在这里，
 * 而不是放在首页。表里「总流量」和「时长」各有两列 ——
 * 一列是原始字节数（隐藏），一列是人类可读（显示）。
 * 解析取人类可读那列。
 */
data class SrunSettlement(
    val username: String = "",
    /** 费用，如 `0.00` */
    val fee: String = "",
    /** 实时费用，如 `0.00` */
    val realtimeFee: String = "",
    val product: String = "",
    /** 套餐，深澜这里给的是数字（0），含义未明，原样保留 */
    val pack: String = "",
    /** 总流量，人类可读，如 `2.164G` */
    val totalFlow: String = "",
    /** 时长，人类可读，如 `35时30分2秒` */
    val duration: String = "",
    /** 结算类型，如「产品结算」 */
    val settleType: String = "",
    /** 结算时间，如 `2026-11-25 00:00` */
    val settleAt: String = "",
)

/**
 * 一条上网明细（`/log/detail`）。
 *
 * `endAt` 为空表示这次会话还没结束（下线时间那列空着）。
 * `os` 是深澜从 User-Agent 猜的，如 `Windows 10`，可以为空。
 */
data class SrunDetailLog(
    val username: String = "",
    val startAt: String = "",
    val endAt: String = "",
    val mac: String = "",
    /** 终端操作系统，深澜猜的 */
    val os: String = "",
    val ipv4: String = "",
    val ipv6: String = "",
    /** NAS 设备 IP */
    val nasIp: String = "",
    val productName: String = "",
    /** 计费模式，如「后付费」 */
    val chargeMode: String = "",
    val balance: String = "",
    val carrierAccount: String = "",
    /** 时长，人类可读 */
    val duration: String = "",
) {
    /** 下线时间空着 = 会话还在，或异常掉线没写结束时间。两种情况都不猜。 */
    val isOpenEnded: Boolean get() = endAt.isBlank()
}

/**
 * 一条缴费记录（`/log/pay`）。
 *
 * 深澜的空值是 `--`，解析时转成空串，UI 上显示「暂缺」。
 */
data class SrunPayment(
    val amount: String = "",
    val payType: String = "",
    /** 支付方式，如「现金(cash)」 */
    val method: String = "",
    val product: String = "",
    val paidAt: String = "",
    /** 操作管理员，如 `srun` 或 `Api : 迪科一卡通测试` */
    val admin: String = "",
    val pack: String = "",
)

/**
 * 一条认证日志（`/log/auth`）。
 *
 * 只记失败的认证尝试，`error` 是深澜给的原因，如「已经在线了」。
 */
data class SrunAuthLog(
    val username: String = "",
    val ipv4: String = "",
    val mac: String = "",
    val error: String = "",
    val at: String = "",
)

/**
 * 首页的一次完整抓取结果。
 *
 * [fetchedAt] 是**本地**记录时间（毫秒），不是服务器给的 ——
 * 深澜首页没有「数据几时更新」这种字段，而缓存年龄必须让用户看见。
 */
data class SrunHome(
    val profile: SrunProfile = SrunProfile(),
    val devices: List<SrunOnlineDevice> = emptyList(),
    val products: List<SrunProduct> = emptyList(),
    val fetchedAt: Long = 0L,
) {
    val hasData: Boolean
        get() = profile.hasData || devices.isNotEmpty() || products.isNotEmpty()

    /** 当前在线会话里的主 IPv4；多台设备时取第一条，UI 要自己说清是「第一台」 */
    val primaryIp: String get() = devices.firstOrNull { it.ipv4.isNotBlank() }?.ipv4.orEmpty()
}

/** 分页信息。深澜的表格用 `?page=N&per-page=M` 翻页。 */
data class SrunPage(
    val page: Int = 1,
    val perPage: Int = 10,
    /** 「第1-11条，共11条数据.」里的总条数；取不到是 -1（不是 0） */
    val total: Int = -1,
)

/** 上网明细一页。 */
data class SrunDetailPage(
    val rows: List<SrunDetailLog> = emptyList(),
    val page: SrunPage = SrunPage(),
)

/**
 * 一条产品转移记录（`/product/change-product`）。
 *
 * 深澜的「转移产品」是**已发生的历史**，不是我们发起的操作 ——
 * 只读这一页是安全的，`POST` 那一侧不碰。
 */
data class SrunProductChange(
    val id: String = "",
    /** 转移前产品 */
    val from: String = "",
    /** 转移后产品 */
    val to: String = "",
    /** 转移状态，如「已转移」 */
    val status: String = "",
    /** 申请时间 */
    val appliedAt: String = "",
    /** 转移时间 */
    val changedAt: String = "",
)

/** 一条多运营商绑定（`/carriers`）。 */
data class SrunCarrier(
    /** 产品名称 */
    val product: String = "",
    /** 运营商账号；未绑定时深澜给「--」 */
    val account: String = "",
    /** 运营商在线状态，如「未上线」 */
    val onlineState: String = "",
    /** 绑定账号；未绑定时是「--」 */
    val boundAccount: String = "",
)

/** 一条 MAC 绑定（`/user/bind-mac`）。 */
data class SrunMacBind(
    val mac: String = "",
    /** 系统名称 */
    val systemName: String = "",
    val note: String = "",
    val at: String = "",
)

/** 一条无感知认证记录（`/user/mac-auth`）。 */
data class SrunMacAuth(
    val mac: String = "",
    val note: String = "",
    /** 过期时间 */
    val expireAt: String = "",
    val at: String = "",
    /** 是否锁定 MAC */
    val locked: String = "",
)

/** 结算清单一页。 */
data class SrunSettlePage(
    val rows: List<SrunSettlement> = emptyList(),
    val page: SrunPage = SrunPage(),
)

/** 缴费清单一页。 */
data class SrunPayPage(
    val rows: List<SrunPayment> = emptyList(),
    val page: SrunPage = SrunPage(),
)

/**
 * 抓取失败的原因分类。
 *
 * 为什么要分这么细：深澜的失败形态只有「200 但内容是登录页」和「302 回首页」
 * 两种，直接报「失败」用户不知道该怎么办。分类后才好给出一句真原因。
 */
enum class SrunFailure {
    /** 拿到了数据，没失败 */
    NONE,

    /** 会话过期，302 到登录页 */
    SESSION_EXPIRED,

    /** 200 但内容是登录页（Yii 的 filter 有时这么干） */
    LANDED_ON_LOGIN,

    /** 账号密码错 */
    BAD_CREDENTIALS,

    /** 验证码错 */
    BAD_CAPTCHA,

    /** 需要短信验证（深澜的 smsCode 分支，本校是否开启未知） */
    SMS_REQUIRED,

    /** 网络不通（校外连不上 10.11.1.2） */
    UNREACHABLE,

    /** 页面结构变了，解析不出来 */
    SCHEMA_CHANGED,
}
