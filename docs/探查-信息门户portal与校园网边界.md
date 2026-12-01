# 沈阳农业大学信息门户（portal）探查报告

> 实测日期：**2026-12-01**，本机在校园网内（`10.1.1.33` 可直连），Android App 视角。
> 所有结论都来自本次实测，未实测的地方明确标注「未验证」。
> 证据文件在 `.tmp/`（不入库）：`pass-login.html`、`login10.js`、`webvpn-login.html`。

---

## 1. 你给的那个 URL 是什么

```
https://portal.syau.edu.cn/tp_up/view;tp_up=UJowyxoe...!-1734051442?m=up#act=up/appstore/applist&pt=business
```

拆开看，这里有三层信息，**每一层都决定了后端能不能新增业务**。

| 片段 | 含义 |
|---|---|
| `;/tp_up/view` | **URL 重写后缀**（`;tp_up=...` 是 Java 容器把 JSESSIONID 塞进路径的写法）。说明门户后端是 Java（Tomcat/JBoss 一类），并且**会话靠 URL 承载**，不只是 Cookie |
| `tp_up=UJowyxoeJW0AXdWy...!-1734051442` | 门户自己的会话票据。`!-1734051442` 是负数时间戳编码（深信服/网瑞达这类网关常见），会过期 |
| `?m=up` | 微前端/子应用参数，`up` = 统一门户（Unified Portal）主应用 |
| `#act=up/appstore/applist` | **前端路由片段**（hash 路由），`appstore/applist` = 应用市场/应用列表页 |
| `&pt=business` | **`pt` = portal type**，`business` = 业务门户分区。这是门户内部的**分区标识**，不是鉴权参数 |

**关键判断**：`#act=up/appstore/applist&pt=business` 只是**前端路由**，服务端完全看不到（hash 不发回服务器）。所以「应用列表」这个页面本身是**门户子应用（appstore 微应用）**渲染出来的，不是服务端 HTML。

---

## 2. 实测的访问边界

### 2.1 未登录会怎样

```
GET https://portal.syau.edu.cn/tp_up/view          → 302
   Location: https://pass.syau.edu.cn/tpass/login?service=https%3A%2F%2Fportal.syau.edu.cn%2Ftp_up%2Fview
```

**整个 `/tp_up/*` 全部 302 到 CAS**，一个例外都没有：

| 路径 | 未登录 |
|---|---|
| `/tp_up/view` | 302 → CAS |
| `/tp_up/view?m=up` | 302 → CAS（`service` 带上 `%3Fm%3Dup`） |
| `/tp_up/`、`/tp_up/index`、`/tp_up/home`、`/tp_up/desktop` | 全 302 → CAS |
| `/tp_up/api`、`/tp_up/rest`、`/tp_up/userInfo`、`/tp_up/getMenus`、`/tp_up/getAppList` | 全 302 → CAS |
| `/tp_up/comm/`、`/tp_up/static/`、`/tp_up/js/`、`/tp_up/css/`、`/tp_up/images/`、`/tp_up/favicon.ico` | 全 302 → CAS（连静态资源都不给） |
| `/robots.txt` | 404（nginx 默认页，648 字节） |
| `http://` (80) | 301 → `https://` |

**结论**：门户**没有任何免登录接口**。静态资源也要登录，说明整个 `/tp_up` 都在 CAS 过滤器后面。想拿应用列表，必须先过 tpass。

### 2.2 CAS 登录页（`pass.syau.edu.cn`）

```
GET /tpass/login  → 200, 「统一身份认证」
```

表单结构（`loginForm`，POST 到 `/tpass/login?service=...`）：

| 字段 | 说明 |
|---|---|
| `#un` / `#pd` | 用户可见输入框（明文），提交前被 JS 替换 |
| `#ul` / `#pl` | **实际提交的隐藏字段**：`ul=RSA(账号)`、`pl=RSA(密码)` |
| `lt` | 一次性票据，形如 `LT-940886-bQ1rRMdcG3y6sXzyM3kZWqx6TaNgTZ-tpass` |
| `execution` | 固定 `e1s1` |
| `_eventId` | 固定 `submit` |

加密方式（`login10.js`）：

```js
$.ajax({ url: "rsa", dataType: "json", type: "POST", success: function (data) {
    var encrypt = new JSEncrypt();
    encrypt.setPublicKey(data.publicKey);
    $("#ul").val(encrypt.encrypt(u));   // 账号也加密
    $("#pl").val(encrypt.encrypt(p));   // 密码也加密
    $("#loginForm")[0].submit();
}});
```

- `POST https://pass.syau.edu.cn/tpass/rsa` → `{"publicKey":"MFwwDQYJKoZIhvcNAQEB..."}`（**实测 200，144 字节**）
- 加密是**标准 JSEncrypt = RSA/ECB/PKCS#1 v1.5**，1024 位（公钥 88 字符 base64 → 64 字节模长 + 指数）
- **账号和密码都加密**，不是只加密密码

**这四步与 App 里现成的 `UrpClient` 完全一致**（`data/UrpClient.kt:18-21` 的注释就写着这套三段式）。也就是说：**登录门户不需要写任何新代码，`UrpClient` 的 CAS 部分可以直接复用，只要换 `service` 参数**。

### 2.3 门户与 CAS 是同一台机器

```
portal.syau.edu.cn  → CNAME portal.can.syau.edu.cn → 10.1.1.33
pass.syau.edu.cn    → 10.1.1.33
```

同一 IP、同一 `nginx/1.31.0`。所以门户和认证中心是**同一套部署**，Cookie 域可以互通（同 `*.syau.edu.cn` 父子域）。

---

## 3. 这个网站的「标签页」，以及哪些要校园网

你问的「标签页」我按两种口径分别给：**（A）门户自己的功能分区**、**（B）全校域名清单的校园网归属**。

### 3.1 门户的功能分区（`#act=up/...` 路由）

`#act=up/appstore/applist&pt=business` 说明门户是**微前端架构**：主应用（`up`）+ 若干子应用（`appstore` 应用市场、待办、通知、日程…）。
**这些子应用的真实路由清单必须在登录后才拿得到**——未登录连 `/tp_up/` 首页都 302。

所以下面这张表里，**「校园网」一列是确定的，「功能」一列是根据 URL 命名与校内公开口径的推断**：

| 门户分区 | 判定依据 | 校园网 | 说明 |
|---|---|---|---|
| `/tp_up/view`（主壳） | 实测 302→CAS | **必须** | 整个门户的入口 |
| `appstore/applist`（应用市场） | hash 路由 + `pt=business` | **必须** | 你给的那个页面的实际内容页 |
| 所有 `/tp_up/*` API | 实测 302→CAS | **必须** | 没有任何免登录接口 |
| `pass.syau.edu.cn`（CAS） | 实测解析 `10.1.1.33`；公网 DNS 返回 `SERVFAIL` | **必须** | 认证本身也只在校内 DNS 里 |

**关键事实**：`portal` 与 `pass` 在公共 DNS 里**返回 `SERVFAIL`（Status=2）**，不是 `NXDOMAIN`——意思是**域名确实存在，但权威服务器只对校内来源应答**。校外查询直接被拒绝完成，校内查询才解出 `10.1.1.33`。用阿里 DoH 和 DNSPod DoH 两个端点交叉验证，结果一致。

> **门户和统一认证，校外连「域名都解析不出来」，不是「解析出来但连不上」。**

这是最硬的一条边界：校外必须走 WebVPN，没有第二条路。

### 3.2 全校 `.syau.edu.cn` 的校园网归属（**61 个去重域名实测**）

用**公共 DNS 判定**，因为本机在校园网内、本地 DNS 一定能解出内网 IP，不能用来判断「校外能不能解析」。

方法：阿里 DoH（`dns.alidns.com`）+ DNSPod DoH（`doh.pub`）**双端点交叉验证**，每个域名最多 4 轮重试，只在拿到确定的 `Status` 时才计数。这一步重要——单次 DoH 查询会抖动，第一版统计就把 9 个站群域名误判成了「校外不可达」。

结果分布（**合计 61**）：

| 分类 | 数量 | 含义 |
|---|---|---|
| 公网可解析 | **50** | 公网 DNS 有 A 记录，指向公网 IP |
| 公网 DNS 返回内网 IP | **3** | 记录在公网 DNS 里，但指向 `10.x` |
| `SERVFAIL` | **5** | 域名存在，权威服务器只对内网应答 |
| `NXDOMAIN` | **3** | 域名真的不存在 |

#### A. 校外可直连（50 个）

**站群 CMS（同一台 `zq.syau.edu.cn` → `210.47.162.3`）**
`www` `news` `jwc` `xsc` `tw` `job` `lib` `grs` `jw` `xy` `xxgk` `xxzx` `hqc` `gzc` `dag` `cwc` `gjjlc` `jxjy` `jjh` `xcb` `zhidu` `shpg` `tyb` `myxy` `lxy` `nxy` `spxy` `swxy` `thxy` `slxy` `wyb` `marx` `jgxy` `gcxy` `yyxy` `lin` `yy`

（这批就是 App 现在抓的资讯源，所以**资讯功能校外可用**。`zs` 也公网可达，但它 CNAME `www6` → `210.47.162.16`，不是站群那台。）

**独立公网服务**
| 域名 | 公网 IP | 用途 | 实测 |
|---|---|---|---|
| `webvpn` | `210.47.175.22` | 校外访问内网的唯一正路 | 302 → `/login` |
| `pay` / `epay` / `zs` | `210.47.162.16` | 缴费、招生 | 200 / 404 |
| `e` | `210.47.162.22` | 企业微信 | 302 |
| `net` / `guide` | `210.47.175.9` | 网络服务 | 000（该端不响应 HTTPS 探针） |
| `study` | `210.47.163.56` | 学习平台 | 000 |
| `live` | `210.47.164.1` | IPv6 直播 | 000 |
| `vod` | `210.47.163.146` | 点播 | 000 |
| `ppt` | `210.47.163.184` | 模板下载 | 000 |
| `pano` | `210.47.163.220` | 全景校园 | 000 |
| `ftp` | `210.47.162.28` | 软件下载（CNAME `cloud`） | 000 |
| `mail` | `117.135.207.42` | **学生邮箱，实际托管在网易企业邮**（`mail` → `mailhz.qiye.163.com` → `webcustv6gyhz.qiye.ntes53.netease.com`） | — |

> `000` 是 `curl` 没拿到 HTTP 响应的意思（端口/协议不匹配），**不代表校外不通**——它在公网 DNS 里有地址，只是探针方式不对。要判「功能是否可用」得单独测。

#### B. 仅校内（8 个）

关键是要区分**两种「校外解析不到」**，性质完全不同：

| 返回码 | 含义 | 域名 |
|---|---|---|
| `SERVFAIL`（Status=2） | **域名存在，但权威服务器只对内网应答**。公网查询被拒绝完成 | `portal` `pass` `oa` `exam` `spdt` |
| 公网 DNS 返回内网 IP | 记录被推到了公网 DNS，但地址是私有的（`10.x`），校外照样连不上 | `a`(10.11.1.2) `cxcy`(10.2.0.110) `ms`(10.1.0.66) |

（另外 3 个 `NXDOMAIN` —— `zhxy` `gjjl` `jjhl` —— 是域名**真的不存在**，校内也解析不出来，不算「校内专用」，是拼错或早已下线。已排除。）

**5 个 SERVFAIL 才是真正的「只在校内网」**：

| 域名 | 校内 IP | 是什么 | 对 App 的意义 |
|---|---|---|---|
| **`portal`** | `10.1.1.33` | **信息门户（本次探查对象）** | 待办/通知/应用入口 |
| **`pass`** | `10.1.1.33` | **CAS 统一认证** | 所有登录的总闸 |
| `oa` | `10.1.0.11` | 协同办公 | 学生用不上 |
| `exam` | `10.2.0.58` | FiF 智慧教学（口语/听力） | 英语作业 |
| `spdt` | `10.1.0.205` | 办事大厅（报修/申请） | 中 |

**3 个公网 DNS 里返回内网 IP 的**：

| 域名 | IP | 是什么 |
|---|---|---|
| `a` | `10.11.1.2` | 上网自助（流量/在线设备），端口 `:8800` |
| `cxcy` | `10.2.0.110` | 创新创业（竞赛报名）—— **App 已在用** |
| `ms` | `10.1.0.66` | 正版软件 |

> `cxcy` 是唯一「校内专用但已在用」的：App 的竞赛频道现在就能抓，因为抓取发生在用户手机上、用户在校内。这也说明一件事：**只要用户在校内，内网服务就能接**；一旦用户出校，这些功能全部失效。

---

## 4. WebVPN（校外唯一正路）

```
GET https://webvpn.syau.edu.cn/  → 302 → /login
Server: none
Set-Cookie: wengine_vpn_ticketwebvpn_syau_edu_cn=...
```

- 产品指纹：页面标题「**访问管控平台**」，`wengine-vpn` 路径、`wengine_vpn_ticket` cookie → **北京网瑞达（Wengine）** 的 WebVPN，不是深信服 EasyConnect
- 登录方式（页面原文）：**企业微信 APP 扫码**（电脑端浏览器访问 WebVPN 用企业微信扫码；手机端从企业微信工作台进）
- 有账号密码表单（`#user_name`），但页面的说明文案主推扫码
- 关键错误码：`INVALID_ACCOUNT`、`WEEK_PASSWORD_FORBID`

**对后端的含义**：WebVPN 是「网页反代」，登录后 URL 形如 `https://webvpn.syau.edu.cn/https/<base64>/<path>`。要在 App 里用它，等于要**自动化企业微信扫码**——不现实。所以：

> **校外访问内网，App 里没有可自动化的正路**。诚实的做法是在 UI 上说清「这些功能需要校园网」，而不是假装能连。

---

## 5. 后端能新增什么业务

按「**能不能做**」×「**学生是否真需要**」两维排序。所有结论都基于上面的实测边界。

### 5.1 可以做，且边界清楚

| 业务 | 数据来源 | 校园网 | 难度 | 说明 |
|---|---|---|---|---|
| **门户待办 / 通知聚合** | `portal/tp_up/*`（登录后 API） | 必须 | 中 | **本次探查的主要目标**。CAS 登录已现成，缺的是登录后 API 的逆向 |
| **门户应用列表（appstore）** | `#act=up/appstore/applist` 对应的接口 | 必须 | 中 | 就是「哪个系统在哪」的目录，可做成 App 内的「办事入口」页 |
| **竞赛报名状态** | `cxcy.syau.edu.cn`（列表页免登录） | 必须 | 低 | **已有基础**（竞赛频道在抓），可加「已报名组数/报名时间」 |
| **上网流量 / 在线设备** | `a.syau.edu.cn:8800` | 必须 | 中 | 宿舍刚需，但公网 DNS 也返回 `10.11.1.2`，校外行为不明 |
| **办事大厅（报修/申请）** | `spdt.syau.edu.cn/taskcenter/`（SPA） | 必须 | 高 | SPA + CAS，要摸接口 |
| **FiF 口语/听力作业** | `exam.syau.edu.cn`（SPA） | 必须 | 高 | 讯飞产品，接口不公开 |
| **缴费查询** | `pay.syau.edu.cn` | 公网可达 | 中 | 只读查询；**绝不做支付动作**（只读纪律） |
| **图书馆借阅/续借** | `lib.syau.edu.cn` | 公网可达 | 中 | 首页免登录，借阅需登录 |

### 5.2 不建议做

| 业务 | 原因 |
|---|---|
| 邮箱 | 有官方客户端；IMAP 要另开协议 |
| 企业微信 | 有官方客户端 |
| OA / 科研 / 财务 / 研究生 | 学生用不上（财务是教职工报销） |
| 全景/VOD/直播/PPT 模板 | 娱乐或素材向，与「在途」定位无关 |

### 5.3 落地路径（门户待办，最值得做的那条）

```
① 复用 UrpClient 的 CAS 三段式，把 service 换成
   https://portal.syau.edu.cn/tp_up/view
   → 拿到 portal 的会话（URL 里带 ;tp_up=... 的那个票据）

② 用带会话的请求摸 /tp_up/ 下的真实 API
   （现在未登录一律 302，登录后才看得出哪些是 JSON 接口）

③ 优先找「待办」「通知」「应用列表」三个
   —— 这三个是门户对学生唯一有增量价值的东西

④ 解析结果按数据诚实的规矩：拿不到就「暂缺」，不猜
```

**注意**：步骤 ②③ 需要**登录态**。我现在没有用户的账号密码，也没有用户授权用他的凭据做逆向，所以**登录后的接口清单是空白**。这一段的结论必须等你提供一个测试账号（或你自己登录后把 `/tp_up/` 的 XHR 抓下来给我）才能补齐。

---

## 6. 与现有代码的关系

| 已有 | 位置 | 能否复用 |
|---|---|---|
| CAS 三段式登录 | `data/UrpClient.kt:18-21`（注释）+ 实现 | **完全可复用**，只需换 `service` |
| RSA 加密 | `data/UrpClient.kt:574-580`（`RSA/ECB/PKCS1Padding`） | **直接可用** |
| `casLoginUrl(service)` | `data/UrpClient.kt:49` | **直接可用** |
| 会话 Cookie 持久化 | `UrpClient` 的 OkHttp 会话 | 可复用，但要**分开存**门户的 cookie（不同 `Path`） |
| 校内网不可达提示 | `ui/kit/CampusNetworkHint.kt` | 直接可用 |

**一个必须守住的边界**：`UrpClient.kt:33-41` 有硬编码的 `CAS_LOGIN_HOST`，并有单测断言「凭据只能发往 `pass.syau.edu.cn`」。接门户**不能**放宽这条——门户的登录也必须走 `pass.syau.edu.cn`，只是 `service` 参数不同。这条约束恰好保护了我们。

---

## 7. 未验证 / 需要你补的

1. **登录后的门户 API 清单** —— 完全空白（未登录一律 302）。需要测试账号或你抓的 XHR。
2. **`pt=business` 之外还有哪些 `pt`** —— 未知。
3. **门户会话有效期** —— `!-1734051442` 这个负数时间戳的编码规则未解（可能不是标准 Unix 时间）。
4. **`a.syau.edu.cn:8800` 校外的真实行为** —— 公网 DNS 返回内网 IP，需实测。
5. **WebVPN 是否有免扫码的账号密码登录** —— 页面有表单，但主推扫码；未试。
