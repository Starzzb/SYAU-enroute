# 座位远端调度服务（协议 v1，含可选统一身份续登）

沈阳农业大学图书馆座位预约的**自托管调度端**。Android 端固定
`kid=seat-2026-12-r1` 与 RSA-3072 公钥；本服务持有与固定公钥匹配的部署私钥。

安全边界是 **TLS + 应用层请求封装（客户端↔托管服务器）**，不是端到端加密/E2EE，也不是零知识。
nginx 终止 TLS 后，本服务用 RSA-OAEP-256 + AES-256-GCM 解开业务请求并执行预约。若用户明确开启
统一身份续登，**托管服务器能在内存中看到学号、密码、门户 token、账号与完整计划**；密码只是作为
加密业务载荷的一部分传输，并不对服务器保密。落盘时整条任务记录用另一把
`ENROUTE_SEAT_MASTER_KEY` 做 AES-256-GCM 静态加密。请只在受信任的设备、运维和主机权限下使用；
不要使用他人的账号或密码。

本目录的实现依据仓库内 App、既有协议文档与匿名页面证据；自动化测试**没有用真实账号登录/续登、
提交真实预约或向真实门户发写请求**（真实 CAS 登录 POST 等只在 2026-12-22/25 的独立只读探针里
用测试账号验证过登录与查座，见下；预约成功/拒绝的真实响应仍未实测）。所有测试只用临时 RSA 密钥、
临时目录、Fake HTTP/OCR 与进程内假传输。

## 文件

| 文件 | 职责 |
| --- | --- |
| `server.py` | 标准库 `ThreadingHTTPServer`，监听 `127.0.0.1:18091`，路由前缀 `/api/seat/v1/`，无管理接口 |
| `crypto_envelope.py` | 请求/响应信封、固定 SPKI 校验、时间窗、nonce 重放缓存、严格 JSON |
| `scheduler.py` | 持久化任务状态机、到期调度、取消、重启恢复、可选统一身份续登、保守提交边界 |
| `portal.py` | 图书馆门户只读 GET、共享 CookieJar、串行验证码会话、唯一的预约 POST |
| `optical.py` | 本地 `SYAUCQ03` q8 权重推理（Pillow + numpy），不使用 torch/云 OCR |
| `relogin.py` | 进程内单飞续登：同一账号并发失效只触发一次登录，不落盘凭据 |
| `unified_auth.py` | 普通 CAS 表单登录（固定学校 CAS 与门户 origin），成功后仅以门户实际返回的 token 为准 |
| `store.py` | 每任务 AES-256-GCM 静态加密、原子写入/fsync、实例锁、过期清理 |
| `assets/library_captcha_q8.bin` | 服务端独立保留的 q8 权重（484324 字节，SHA-256 `88b173d496ed2e397bc0bf63cc1c8de85beea2e396b6b2e1656cb5be5d8d48b3`）；Android 已移除 OCR 模型，改手输验证码，APK 不携带此文件 |
| `tests/` | 可独立运行的 `unittest`；只使用 fake 门户/传输/OCR，除真实 App 测试图外不访问外部资产 |
| `deploy.sh` | lead 的 WSL 部署脚本；本子代理只更新文件清单、权重名与既有环境文件的安全迁移，不执行部署 |

协议、隐私与状态机的完整说明见
[`docs/实现-座位远端托管协议-2026-12-22.md`](../../docs/实现-座位远端托管协议-2026-12-22.md)。

## 本机自测

在仓库根目录：

```powershell
cd server\seat_scheduler
python -X utf8 -m unittest discover -s tests -p "test_*.py" -v
```

Linux 下同样执行 `python3 -m unittest discover -s tests -p "test_*.py" -v`。
本机 Windows、Python 3.13.15 结果：**163 tests，OK（1 skipped：Windows 不验证 POSIX mode 位）**，
约 6.5 秒（含新增 `test_time_options_retry.py` 16 项；所有等待均用虚拟时钟/假 `sleep`，测试不真睡
120 秒）。有 Pillow/numpy 时，`test_optical.py` 用 App 的 `raw_001.jpg` / `raw_002.jpg` 断言
`KF30` / `EFG6`（实际已执行并通过）。`test_unified_auth.py` / `test_relogin.py` 使用内存假传输，
不发真实登录请求；`test_server.py` 只在回环临时端口做 HTTP 集成；`test_steps.py` 覆盖真实事件
步骤轨迹、续登、未知/脏步骤过滤、旧存档兼容与长度上界（全部 fake 门户/CAS）。

## 状态回报与步骤轨迹（steps）

`status`/`cancel` 返回的脱敏 `job` 在既有 `id,state,runAt,updatedAt,currentIndex,total,message,attempts`
之外新增有序 `steps` 数组；旧字段与旧客户端完全兼容。带 `timeOptions` 的任务或已进入执行的任务还会
只读返回 `activeTimeIndex`（int，从 0 起）、`activeTimeLabel`（`"首选"` / `"备选1"` / `"备选2"`…）
和 `windowPollCount`（本次任务实际发出的 `list_seats` 查询次数，含首查、窗口重查与网络重查；跨时段
累计）。`create` 响应仍严格只有 `{id,state,runAt}`，旧任务未传 `timeOptions` 且尚未执行时 status
不出现这三个新字段。每项 step 为
`{seq, step, status, seatId?, at?, detail?}`：`seq` 是视图内从 1 递增的序号，`at` 为调度器真实
事件时刻（毫秒），`detail` 为固定安全码。`steps` 由调度器在真实事件点写入任务记录并随整条记录
AES-256-GCM 加密落盘，重启/终态后仍可读；不含门户 `message` 原文、token、Cookie、学号/密码、
验证码文本、memo/title。

| `step` | 何时出现、什么算成功 |
| --- | --- |
| `plan` | 任务登记并成功落盘：`ok`/`scheduled` |
| `wait` | 等待到点：`pending`/`scheduled`；执行开始 `ok`/`due`；重启回队另有 `skipped`/`requeued` 与新的 `pending`/`requeued` |
| `session` | 进入执行时 `pending`/`checking`；查座得到明确 `code=0` 才 `ok`/`verified`；明确 `code=300` 才 `failed`/`session_expired`；其他终止性读取失败为 `failed`/`inconclusive`。显式续登另起 `pending`/`refresh_pending`（登录前落盘）→ `ok`/`refreshed` 或 `failed`/`refresh_failed`；无协调器/未授权为 `failed`/`session_expired`、`failed`/`refresh_unavailable` |
| `seat_list` | 每次 `list_seats` 查询前 `running`（同一轮重查复用该步，不逐轮追加）；仅 `code=0` 且列表解析成功才 `ok`/`loaded`；窗口等待中为 `running`/`waiting_window`，网络/5xx/坏响应重试中为 `running`/`network_retry`；窗口耗尽切备选前为 `failed`/`window_exhausted`；最终失败为 `session_expired`/`refused`/`network_error`/`http_error`/`bad_response`/`portal_error` |
| `rule` | 逐候选预检：通过为 `ok`；真实列表依据为 `skipped`/`seat_missing`、`only_view`、`unavailable`、`no_rule`（旧 `attempts` 仍记 `rule/rule_refused`；窗口耗尽后才记录一次逐候选跳过，不在每次重查时重复追加） |
| `tips` | 每次规则提示 GET 前 `running`；`code=0` 才 `ok`；明确拒绝 `failed`/`rule_refused` 并换座（不等待窗口）；`code=300` 为 `failed`/`session_expired`；网络/5xx 读取失败在预算内 `running`/`network_retry` 重试 |
| `captcha` | 每次取图/识别前 `running`；取到图且 OCR 得到合法四位才 `ok`/`recognized`（验证码文本从不写入）；失败为 `fetch_failed`/`ocr_failed`/`session_expired` 等；提交被门户以验证码拒绝时该次 `captcha` 置 `failed`/`rejected` |
| `submit` | 与 `phase=submitting` 一起在 POST 前落盘的 `running`；只有预约 POST 返回 JSON `code=0` 才 `ok`/`accepted`；明确拒绝为 `failed`/`rejected`、明确 `code=300` 为 `failed`/`session_expired`；网络/超时/HTTP/坏响应、在途取消、崩溃恢复一律 `uncertain`/`network_uncertain`，绝不重试、不写成成功 |

状态枚举 `pending/running/ok/failed/skipped/uncertain`；`skipped` 只用于真实不可尝试（如 `only_view`）
和取消后未完成步骤，`uncertain` 只用于无结果的预约提交。完整状态机映射、detail 白名单与旧存档
派生规则见 [`docs/实现-座位步骤回报与验证-2026-12-25.md`](../../docs/实现-座位步骤回报与验证-2026-12-25.md)。

持久化上限 `MAX_STEPS=192`（正常最坏 12 候选 × 3 次提交约 109 项），超出丢最旧；视图再次按
白名单重建并重编 `seq`，未知 step/status/detail、非法 `seatId`/`at` 和额外字段全部丢弃。没有
`steps` 字段的旧记录按 `state/timestamps/attempts` 保守派生（旧 attempts 无逐条时间戳就不补 `at`，
不凭请求推断成功）；`steps` 被损坏为非数组时同样回退派生。终态仍按原规则立即清除
`token/relogin/accNo`，保留的 `steps` 只含上述安全码/座位号/时间，并随记录在 `expiresAt` 删除。
Android 端 `RemoteSeat.kt` 新增 `RemoteSeatStep` 与 `RemoteSeatJob.steps`（默认空）；未知或脏
条目忽略，`attempts` 与 `RemoteSeatAttempt.summary` 保持不变。

## 多时段方案与放号窗口重试（2026-12-25 增强）

### `plan.timeOptions` 字段契约

`plan` 原有必填字段 `roomId,date,beginTime,endTime,runAt,candidateDevIds` 不变；新增**可选**
`timeOptions`（1~4 项、按优先级排列，`[0]` 是首选时段，其余是备选 1、备选 2…）。每项必须严格为：

```json
{"date":"YYYYMMDD","beginTime":"YYYY-MM-DD HH:mm:ss","endTime":"YYYY-MM-DD HH:mm:ss"}
```

- 只允许这三个键；每项复用现有 `date`/`beginTime`/`endTime` 的字符串格式、真实日历日期、
  同日且 `endTime > beginTime` 校验。`timeOptions` 非数组、空数组、超过 4 项、缺键/多键、
  日期时间非法、跨日或时长非正均返回 `RequestError("invalid_plan")`；不落盘半成品任务。
- 不传 `timeOptions` 时内部归一化为只含顶层 `date/beginTime/endTime` 的单元素列表；存回的
  `plan` 不添加 `timeOptions` 键，旧任务/旧记录/旧客户端 100% 兼容。
- 尝试顺序固定为**外层按 `timeOptions` 优先级、内层按 `candidateDevIds` 顺序**：首选时段先试完
  全部候选座位，首选彻底无果才进入备选 1，再依次尝试。换备选时 `currentIndex` 归零、该时段
  `captchaAttempts` 归零，`activeTimeIndex` 加一并持久化；终态 `exhausted` 只会在最后一个时段
  也彻底无果后出现。公开 `status` 的 `activeTimeIndex/activeTimeLabel` 标识当前时段。

### 放号窗口重试

- 进入一个时段先做 `list_seats` 首查。若首查解析出的候选座位**全部**为 `seat is None` 或
  `not seat.available_for_attempt`（未放号、关闭、仅查看、缺规则），且此时 `currentIndex==0`，
  在该时段内进入**放号窗口重试期**：每 `3` 秒（配置可调）再查一次 `list_seats`，直到某轮出现
  任一 `available_for_attempt` 的候选，随即进入该候选的正常 `rule → tips → captcha → submit`。
- 默认单时段窗口 `120` 秒（`ENROUTE_SEAT_WINDOW_RETRY_SEC`，硬上限 `180` 秒）；默认整任务所有
  时段的窗口总预算 `150` 秒（`ENROUTE_SEAT_WINDOW_TOTAL_SEC`，默认不超过 150，环境可调到 300
  作为运维余量），因此备选时段只在剩余总预算内继续等待，不会每段各白等 120 秒。默认轮询间隔
  `ENROUTE_SEAT_WINDOW_POLL_SEC=3`（0.05~30 秒）。等待使用 `0.2` 秒切片（或注入的假 `sleep`），
  `cancel` 会立即置唤醒事件，`stop()` 置全局停止事件，等待中取消/停机不会发 POST。
- 门户**明确规则拒绝**（`tips` 非 0 非 300、`submit` 非 0 非 300、验证码拒绝等）不是放号等待：
  继续同段下一候选或立即切下一备选，不会再为已明确拒绝的时段空等 120 秒。
- 窗口期内的每次重查只更新**同一个** `seat_list` step（`running/waiting_window` ↔
  `ok/loaded`），不逐轮追加 `steps`；重查次数累加到公开 `windowPollCount`（每发一次
  `list_seats` 加 1，含首查与网络重查）。窗口耗尽仍无可用座位时，该 `seat_list` 置
  `failed/window_exhausted`，逐候选记录一次 `rule/skipped` + 旧 `attempts` 的
  `rule/rule_refused`，然后切下一备选或 `exhausted`。**未耗尽窗口预算（且未出现明确拒绝/取消）
  前不会提前 `exhausted`。**

### 暂时性读取/登录失败恢复（只读阶段）

- `list_seats`（GET）与 `tips`（GET）遇到网络异常/超时、HTTP 5xx/408/429、响应格式坏、
  `list_seats` 的非 0 非 300 服务端拒绝时，在独立**网络重试预算 120 秒**内重试
  （`ENROUTE_SEAT_NET_RETRY_SEC`，上限 300 秒），退避 `4, 5, 5, …` 秒（`4~5` 秒）；重试期间
  对应 step 维持 `running` 且 `detail="network_retry"`，成功则恢复为 `ok`；预算耗尽才按最后
  错误码失败（未发 POST，不会 `uncertain`）。窗口等待期间的网络重试也不追加 step，`windowPollCount`
  照常计数；`ENROUTE_SEAT_WINDOW_*` / `ENROUTE_SEAT_NET_RETRY_SEC` 只影响时长，校验上限仍为
  0（关闭重试）到各自硬上限，非法/负数回落默认值。
- 明确 `code=300` 时：未开启 `relogin` 维持诚实终态 `session_expired`（`门户会话已失效，请重新登录 App`），
  `portal.py` 没有纯 Cookie 续期接口，不伪造刷新请求。已开启 `relogin` 走 `_relogin_or_expire`；
  登录成功的新 token **和**新门户 CookieJar 同批采用（生产协调器激活基础门户 jar 后复制到该任务
  的隔离 `PortalClient`，并把脱敏后的 cookie 头留在加密任务记录里供重启继续），后续 `list/tips/captcha/submit`
  使用新 token；终态仍立即擦除凭据。
- 续登失败分两类：密码错误、登录返回非法/同 token、CookieJar 激活失败等**确定性失败**立即
  `session_expired` 并保持原 `MAX_RELOGIN_ATTEMPTS=3` 上限（失败负缓存按 rejected token 共享，
  防止并发撞密码锁号）；网络/超时/HTTP 5xx 等**暂时性失败**不写入密码负缓存、回滚本次
  `reloginAttempts`，在网络重试预算内按同一 `4~5` 秒退避重试登录，仍受总预算上限约束。此增强
  不改变已持久化 `phase="submitting"` 的预约 POST 铁律：POST 抛出任何网络/超时/HTTP/格式异常
  仍一次性终态 `uncertain`，绝不重发、绝不因读重试或续登重放。

## 运行与部署状态

`server/seat_scheduler/deploy.sh` 是唯一部署脚本，目标主机 `47.95.12.198:25894`（WSL 用 SSH/SCP），
安装到 `/opt/enroute/seat_scheduler`；systemd 单元 `enroute-seat-scheduler.service`，运行用户
`enroute-seat`，密钥 `/etc/enroute-seat/seat_private.pem`，主密钥与其它环境在
`/etc/enroute-seat.env`，数据 `/var/lib/enroute-seat/data`，缓存在 `/var/lib/enroute-seat/cache`。
nginx 同时把 `https://wb.dkarbon.cn/api/seat/v1/`（443/8443）与 `http://47.95.12.198:18082/api/seat/v1/`（2026-12-25 起，
应对校园网链路对 TLS 握手的 RST；App `RemoteSeatCrypto.ENDPOINT` 现用此口）转发到回环 `18091`；应用路由前缀是 `/api/seat/v1/`，
对外业务路径为 `/api/seat/v1/public-key`、`/api/seat/v1/create`、`/status`、`/cancel`。
`portal.py` 访问的图书馆 origin 是固定 `http://58.154.100.28/ic-web/`；续登模块访问的学校 CAS
origin 是固定 `https://pass.syau.edu.cn`。

**2026-12-22 已在当前任务明确授权范围内执行 `deploy.sh`，只更新座位调度服务与既有座位 nginx 路由；
未修改 Android、版本或其它服务，部署及自动测试阶段未做真实登录或预约。** 部署后 `enroute-seat-scheduler.service`
与 `nginx` 均 active，PID 属 `enroute-seat`、`NRestarts=0`；远端
`assets/library_captcha_q8.bin` 为 484324 字节、SHA-256 `88b173d496ed2e397bc0bf63cc1c8de85beea2e396b6b2e1656cb5be5d8d48b3`。
经公网 HTTPS 读取公钥并与钉扎 SPKI 核对后，用临时信封做了一次**不含凭据、仅含假 token** 的可逆冒烟：
create→status 为 `scheduled`，cancel→status 为 `canceled`，响应未回显 token/jobSecret。该任务排在未来
且已取消，没有触发门户或 CAS 请求。随后 lead 用本地提供的测试账号完成独立真实只读验证：统一认证成功、
故意无效旧令牌触发同一协调器重新登录取得不同新令牌、刷新前后读取最新座位均为 `code=0`/152 条；
未做真实预约写入或验证码提交，详见 `docs/实现-手动验证码与可选续登-2026-12-22.md`。
`deploy.sh` 的 tar 清单已包含新模块与
`assets/library_captcha_q8.bin`，已有环境文件仅将 `ENROUTE_SEAT_OCR_MODEL` 的旧权重文件名替换为
q8（只匹配单行，不打印其它环境值）。部署脚本不安装旧 `library_captcha_v2.bin`，本地已删除该旧副本。

**2026-12-25 工作树状态（尚未重新部署）**：本次在 `scheduler.py` 增加 `steps` 事件轨迹、在
`RemoteSeat.kt` 增加步骤模型与解析（未改 LibrarySeats UI/ViewModel），新增 `tests/test_steps.py`。
真实只读探针（仓库外脚本，不打印秘密、不提交预约）：测试账号统一认证成功（0.35 s，令牌长度 32）、
`roomId=100489476`、`date=20261225` 查座 `code=0`（0.20 s），解析 152 条座位；未调用预约 POST。
线上 `enroute-seat-scheduler.service` 仍是 2026-12-22 部署版本；要让新 App 收到 `steps`，由 lead
按下方同一 `deploy.sh` 流程重新部署并核对服务 active/日志无错，Android 侧另按 lead 的构建节奏验证。

```bash
# 本次已执行的命令（仅记录用法，不包含私钥内容）；以后仅供有权限的部署者使用。
bash /mnt/o/dev/enroute-android/server/seat_scheduler/deploy.sh /mnt/o/dev/tools/tmp/seatkeys/seat_private.pem
```

脚本保留主机已有环境文件与主密钥；首次才生成 32 字节主密钥。RSA 私钥与主密钥均不入库、不打印。

## 运行前提与配置

- Python 3.10+；`pip install -r requirements.txt`（`cryptography`、`numpy`、`Pillow`）。
- 只监听回环地址；公共入口由 `wb.dkarbon.cn` nginx 终止 TLS 并转发 `/api/seat/v1/`。
- `ENROUTE_SEAT_PRIVATE_KEY`：必填，PEM **私钥文件路径**。启动时检查其公钥与代码钉扎的 SPKI
  完全一致，否则拒绝启动；权限应只允许服务用户读取。
- `ENROUTE_SEAT_MASTER_KEY`：必填，规范 base64url 的 32 字节。只从环境读取；缺失/错误拒绝启动，
  换错密钥无法解密旧任务；轮换不在本次范围。
- `ENROUTE_SEAT_DATA_DIR`：默认 `./data`；每任务密文、`.instance.lock`。POSIX 目录 0700、文件 0600。
- `ENROUTE_SEAT_CACHE_DIR`：默认 `./cache`；0700，仅权重回退缓存位置，不存 token/密码。
- `ENROUTE_SEAT_OCR_MODEL`：可选权重路径；默认包内 `assets/library_captcha_q8.bin`。
- 可选调优：`ENROUTE_SEAT_HOST=127.0.0.1`（只允许回环）、`ENROUTE_SEAT_PORT=18091`、
  `ENROUTE_SEAT_WORKERS=2`（1..8）、`ENROUTE_SEAT_RATE_LIMIT=120` / `ENROUTE_SEAT_RATE_WINDOW=60`、
  `ENROUTE_SEAT_MAX_BODY_BYTES=65536`（1024..65536）、`ENROUTE_SEAT_REQUEST_TIMEOUT=15`（1..300 秒）、
  `ENROUTE_SEAT_WINDOW_RETRY_SEC=120`（0..180 秒）、`ENROUTE_SEAT_WINDOW_POLL_SEC=3`（0.05..30 秒）、
  `ENROUTE_SEAT_WINDOW_TOTAL_SEC=150`（0..300 秒）、`ENROUTE_SEAT_NET_RETRY_SEC=120`（0..300 秒）。
- **没有服务器级“自动上传密码”开关**。是否续登由每次 create 的可选顶层 `relogin` 明确选择；
  旧 v1 请求/App 不传时行为完全兼容，code300 仍只终止为 `session_expired`。

```bash
# 示例：由 systemd EnvironmentFile 或秘密挂载提供，不在仓库/聊天/日志写真实值
ENROUTE_SEAT_PRIVATE_KEY=/run/secrets/enroute_seat_private.pem
ENROUTE_SEAT_MASTER_KEY=<base64url-32-byte-key>
ENROUTE_SEAT_DATA_DIR=/var/lib/enroute-seat/data
ENROUTE_SEAT_CACHE_DIR=/var/lib/enroute-seat/cache
# 默认已是包内 q8，可省略；如显式设置：
# ENROUTE_SEAT_OCR_MODEL=/opt/enroute/seat_scheduler/assets/library_captcha_q8.bin
.venv/bin/python server.py
```

启动成功日志只包含监听地址/端口；失败返回码 2，只报告固定/不含秘密的错误。收到 SIGINT/终止时关闭
监听、停止调度线程、等待正在进行的门户调用收尾，再释放实例锁；硬杀后由内核释放锁，下次按提交标记恢复。

## 显式开启的统一身份续登（可选）

目的是让已排程任务在云端执行过程里遇到门户 `code=300`（会话过期）时，能够重新走普通 CAS 登录，
用新 token/新 CookieJar 继续当前尚未完成的尝试；**不能绕过登录验证码，也不把验证码 OCR 当作登录
绕过**。若 CAS 要求额外验证/验证码或学校改了页面，续登失败是正常结果。

- 开启方式：create 顶层加 `"relogin":{"enabled":true,"username":"<学号>","password":"<密码>"}`；
  关闭/不传即旧版。校验：仅允许 `enabled`（真 bool）；启用时只允许 `enabled/username/password`，
  学号 1..64 个可见 ASCII（0x21..0x7E），密码非空 str、无 NUL、UTF-8 不超过 256 字节。无效为
  `invalid_request`。明文业务体仍整体在既有应用层信封内，密码不单独发送到别处，不写日志、不返回
  status/create 响应，不进入错误信息。
- 落盘：整条任务（包含该可选字段、token、accNo）用现有主密钥 AES-256-GCM 加密；磁盘无密码/token
  明文。内存中调度器与 `ReloginCoordinator` 会持有凭据/新 token；无单独凭据文件或管理查询接口。
- 流程（仅为依据 App 与匿名页面实现，真实成功未验证）：GET 门户 `auth/address` 取跳转地址 →
  跟到固定 CAS `/tpass/login?service=http://58.154.100.28/authcenter/doAuth/<hex>` → 解析 `lt`、
  `execution` → 向固定 `https://pass.syau.edu.cn/tpass/rsa` 取公钥 → 用 RSA PKCS#1 v1.5 分别加密
  `ul/pl/lt/execution` 后以表单 POST 回同一 CAS 登录 URL → 仅 301/302/303 变无体 GET 获取学校
  票据回调（拒绝跨源、拒绝把加密表单重放给 307/308）→ 用新 CookieJar GET 门户
  `/ic-web/auth/userInfo`（头 `lan:1`）→ **只有 JSON `code==0` 且返回合法非空 token 才算成功**。
  仅 CAS 页面 200/跳转不算成功；不解析/提交登录图形验证码，不伪造 refresh-token API。
- 单飞、锁序与次数：协调器把刷新结果短期保存在进程内，同账号并发失效共享一次登录结果，缓存可清除。
  缓存键是**每进程随机密钥的 HMAC-SHA-256 摘要**，不存账号/密码明文；不同账号的协调器登录也会排队。
  协调器在自身锁内串行执行真实登录并发布结果；会取门户锁的 CookieJar 换入则在释放协调器锁后进行，
  避免与验证码段已持有的门户串行锁形成等待环。每任务最多 **3 次密码续登**，尝试数在登录前加密
  持久化，重启/同 token 拒绝不绕过；密码错误、激活失败或同 token 返回即终态 `session_expired`。
  网络/超时/5xx 等暂时性登录失败不消耗这 3 次密码上限，改由 120 秒读恢复预算内的 `4~5` 秒退避
  重试（仍不无限重试），成功的新 token 与新 CookieJar 一并生效，见上文「暂时性读取/登录失败恢复」。
- 何时续登：到期执行中 list/tips/captcha 的明确 code300 可续登后用新 token/新 CookieJar 继续当前
  候选/当前阶段。预约 POST 只有收到明确 JSON `code=300`（已知未受理的过期拒绝）才可续登；续登后
  必须重新取验证码，同候选总提交数仍最多 3 次。**若 POST 网络故障/超时/5xx/坏响应/其他未知结果，
  一律 `uncertain`，绝不续登重放该次预约 POST，也不自动再提交。**
- 取消/删除：终态（含取消）立即从任务记录移除 `token`、`relogin` 凭据、`accNo` 并加密写回；保留的
  脱敏状态、尝试记录、计划元数据、jobSecret 哈希最迟在 `expiresAt=terminalAt+24h` 被清理删除。
  无法在取消正在 POST 的瞬间撤回已发请求；该情况仍保守标 `uncertain`。关闭 App 本身不会通知服务器；
  要清理请调用 cancel 或等待终态 24h 自动删除。备份/已抓取内存/运行日志不在此保证范围内。

## nginx、数据与重启

示例片段（按现有 server 块合并，勿覆盖其它 location）：

```nginx
location /api/seat/v1/ {
    proxy_pass http://127.0.0.1:18091;
    client_max_body_size 64k;
    proxy_read_timeout 30s;
    proxy_send_timeout 30s;
    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
}
```

`proxy_pass` 无尾斜杠，路径原样转发；服务仅信任回环对端的 XFF，并取最右有效地址做限速。不要允许公网
直连 18091；限速是进程内抗滥用，不是授权边界。

- 单 `DATA_DIR` 单实例：`InstanceLock`（Windows `msvcrt` / Linux `fcntl` 非阻塞）；第二实例失败，
  崩溃后内核释放。不要放网络文件系统。
- 每任务 `<jobId>.json`：整条记录 AES-256-GCM（随机 12B IV，AAD 绑定 jobId），磁盘明文只有
  jobId 文件名/锁；`jobSecret` 只存 SHA-256。写入用同目录 `O_EXCL` 临时文件、0600、fsync、
  `os.replace`、POSIX fsync 目录。加载失败/被篡改按损坏拒绝，不自动删除。
- 进程重启 `recover()`：`scheduled` 保留；`running/retrying` 且 `phase=idle`（未开始 POST）回
  `scheduled` 重新排队，保留原续登/验证码计数；`phase=submitting` 一律 `uncertain`，不自动重发。
- 终态保留 24h，调度线程约每 60s 清理。nonce 缓存只在内存（600s、容量 200000，满时不驱逐活
  nonce）；重启后仍受 `ts ±120s` 限制，create 由持久化记录与 jobSecret 幂等去重。

## 已知边界

- q8 OCR 用真实 App 的两张图回归 `KF30`/`EFG6`，但没有真实图书馆验证码识别率、风控或 3 次上限
  的实测；仅本地 OCR 遇非法/非四位结果就失败不提交，不猜。q8 解码按实际二进制 `int8 权重后置
  f32 scale`（lead 已同步修正 Android）；旧 `SYAUCAP2`/v2 权重被明确拒绝。
- 真实门户预约 11 字段沿用 App；是否成功/拒绝的实际响应结构未经本子代理验证。`success` 只由
  该次 POST 的 JSON `code==0` 得出；不把未知当成功。
- 自动测试中的 CAS 响应使用 fake transport。其后真实只读探针已用提供的测试账号走通普通登录、
  协调器在旧令牌被拒后的重新登录、Cookie 换入与最新座位读取；未做真实预约写入。CAS 若对其他账号
  要求额外验证或变更页面，续登会失败并诚实显示 `session_expired`。
- 日志只保留 jobId/动作/固定说明/异常类或短错误码，不打凭据、token、Cookie、验证码、请求体、
  门户原文或 IP；host 管理员/内存抓取仍是信任边界。测试覆盖明文响应/密文文件不泄漏。
- **当前是单账号串行使用设计**：一个服务进程只装配一个 `PortalClient`/CookieJar，不是多租户凭据仓库；
  不要同时给多个学校账号排任务或共用同一部署，否则 Cookie/会话会互相影响。未实现按账号隔离会话。
- 启用续登的待执行任务必须在内存/静态密文里保留凭据；关闭 App 不会删除远端任务，需调用 cancel。
  任务成功/失败/取消/不确定等终态会立即擦除凭据字段，但已排程未取消的凭据可保留到执行或最长一周窗口。
- Windows 0700/0600 断言跳过；本机 Python 3.13，代码保持 3.10 语法/stdlib 兼容但未用 3.10 复跑。
  主密钥/私钥轮换、跨机高可用、崩溃到门户最终状态的外部对账不在范围；预约结果未知时请到门户核实。
