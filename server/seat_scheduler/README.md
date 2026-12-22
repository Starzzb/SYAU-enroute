# 座位远端调度服务（协议 v1）

沈阳农业大学图书馆座位预约的**自托管调度端**。Android 端已固定
`kid=seat-2026-12-r1` 与 RSA-3072 公钥；本服务持有与固定公钥匹配的部署私钥。

安全边界是 **TLS + 应用层请求封装（客户端↔托管服务器）**，不是端到端加密/E2EE：
nginx 终止 TLS 后，本服务用 RSA-OAEP-256 + AES-256-GCM 解开业务请求才能执行预约，
因此**托管服务器可解密并看到 token、账号与完整计划**（运行时在内存中，落盘时再加密）。
它保护客户端到托管服务器的业务载荷免受沿途篡改/窥探，不等于对托管方保密，也不防服务器被
入侵或管理员查看；需要受信任的运维环境与主机权限控制。

本目录的实现只依据现有 App 代码和协议文档；没有登录、真实预约或写任何图书馆接口的
测试记录。所有单元测试使用临时 RSA 密钥、临时目录与 Fake HTTP/OCR。

## 文件

| 文件 | 职责 |
| --- | --- |
| `server.py` | 标准库 `ThreadingHTTPServer`，监听 `127.0.0.1:18091`，路径前缀 `/api/seat/v1/`，无管理接口 |
| `crypto_envelope.py` | 请求开封、响应加封、固定 SPKI 校验、时间窗、nonce 重放缓存、严格 JSON |
| `scheduler.py` | 持久化任务状态机、到期调度、取消、重启恢复、保守的不确定提交边界 |
| `portal.py` | 图书馆门户只读 GET、共享 CookieJar、串行验证码会话、唯一的预约 POST |
| `optical.py` | 本地 SYAUCAP2 权重推理（Pillow + numpy），不使用 torch/云 OCR |
| `store.py` | 每任务 AES-256-GCM 加密落盘、原子写入/fsync、实例锁、过期清理 |
| `assets/library_captcha_v2.bin` | 与 App 资源逐字节相同的权重（SHA-256 `6f00d1e2c99c0de76fc2c0b642c52536ac83430b87d12808cd5bc416aa71c2f5`） |
| `tests/` | 可独立运行的 `unittest`；仅 fake 门户/传输 |

协议与状态的完整说明见
[`docs/实现-座位远端托管协议-2026-12-22.md`](../../docs/实现-座位远端托管协议-2026-12-22.md)。

## 本机自测

在仓库根目录：

```powershell
cd server\seat_scheduler
python -m unittest discover -s tests -p "test_*.py" -v
```

Linux 下同样执行 `python3 -m unittest discover -s tests -p "test_*.py" -v`。
本机结果：**83 tests，OK（1 skipped：Windows 不验证 POSIX mode 位）**，耗时约 2.3 秒。
有 Pillow/numpy 时还会用 App 的 `raw_001.jpg` / `raw_002.jpg` 断言 `KF30` / `EFG6`。

## 运行前提

2026-12-22 起此版本已部署到 `wb.dkarbon.cn`：主机的 `enroute-seat-scheduler.service`
使用独立 `enroute-seat` 系统用户运行，nginx 只将 `/api/seat/v1/` 转发到回环 `18091`。
从 WSL 更新代码（不会打印或提交秘密）：

```bash
bash /mnt/o/dev/enroute-android/server/seat_scheduler/deploy.sh /mnt/o/dev/tools/tmp/seatkeys/seat_private.pem
```

部署脚本保留主机已有环境文件与主密钥；首次才随机生成 32 字节主密钥。RSA 私钥与主密钥
均不在仓库中。线上目前只验证了 `GET /api/seat/v1/public-key`、非法请求拒绝与服务存活，
没有用真实账号创建过任务或向真实门户提交预约。

- Python 3.10+；`pip install -r requirements.txt`（`cryptography`、`numpy`、`Pillow`）。
- 只监听回环地址；公共入口由现有 `wb.dkarbon.cn` nginx 做 TLS 并转发 `/api/seat/v1/`。
- `ENROUTE_SEAT_PRIVATE_KEY`：必填，PEM **私钥文件路径**，权属应为服务用户且不可被其他用户读取。
  服务启动时检查它对应的公钥与代码固定的部署 SPKI 完全一致，不匹配拒绝启动。
- `ENROUTE_SEAT_MASTER_KEY`：必填，base64url 编码的 32 字节主密钥（无填充也可，按严格 32 字节解码）。
  只从环境读取，不写日志；缺失/格式错拒绝启动，换错密钥无法解密旧任务。
- `ENROUTE_SEAT_DATA_DIR`：默认 `./data`；每任务加密 JSON、实例锁。POSIX 目录 0700、文件 0600。
- `ENROUTE_SEAT_CACHE_DIR`：默认 `./cache`；目录 0700，仅作权重缺失时的本地缓存位置，不保存 token。
- `ENROUTE_SEAT_OCR_MODEL`：可选权重路径；默认使用包内 `assets/library_captcha_v2.bin`。

可选调优（默认值已适合单实例）：`ENROUTE_SEAT_HOST=127.0.0.1`（只允许回环，否则拒绝启动）、
`ENROUTE_SEAT_PORT=18091`、`ENROUTE_SEAT_WORKERS=2`（1..8）、
`ENROUTE_SEAT_RATE_LIMIT=120` / `ENROUTE_SEAT_RATE_WINDOW=60`（每客户端滑动窗口）、
`ENROUTE_SEAT_MAX_BODY_BYTES=65536`（1024..65536）、`ENROUTE_SEAT_REQUEST_TIMEOUT=15`（1..300 秒）。

生产密钥由部署者注入临时文件/受限环境；不要放进仓库、命令历史、聊天或日志。下面是
**占位示例**，尖括号内容全部由部署环境提供：

```bash
cd /opt/enroute/seat_scheduler
python3 -m venv .venv
.venv/bin/pip install -r requirements.txt

# 示例：systemd 的 EnvironmentFile 或进程管理器注入以下变量，而非明文写在提交里
ENROUTE_SEAT_PRIVATE_KEY=/run/secrets/enroute_seat_private.pem
ENROUTE_SEAT_MASTER_KEY=<base64url-32-byte-key>
ENROUTE_SEAT_DATA_DIR=/var/lib/enroute-seat/data
ENROUTE_SEAT_CACHE_DIR=/var/lib/enroute-seat/cache
ENROUTE_SEAT_OCR_MODEL=/opt/enroute/seat_scheduler/assets/library_captcha_v2.bin

.venv/bin/python server.py
```

启动成功日志只包含监听地址和端口；失败返回码 2，并报告不包含秘密的固定配置/存储错误。
`Ctrl-C`（或服务管理器 SIGINT）会关闭监听、停止调度线程、取消尚未开始的执行项，并等待正在进行的
门户调用收尾（`scheduler.stop(wait=True)`），最后才释放实例锁；所以服务管理器的停止超时应留足
在途请求时间。硬杀/断电时锁由内核释放，下次启动按「数据与重启」的提交标记规则保守恢复。

## nginx 入口

现有 TLS 在 nginx 终止；本进程不监听公网，也没有 CORS/管理后台。示例片段（按现有 server 块合并，
不要覆盖其它 location）：

```nginx
location /api/seat/v1/ {
    proxy_pass http://127.0.0.1:18091;
    client_max_body_size 64k;
    proxy_read_timeout 30s;
    proxy_send_timeout 30s;
    proxy_set_header Host $host;
    # nginx 把实际对端追加到最右；服务只信任回环对端，并取最右有效地址做限速
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
}
```

`proxy_pass` 末尾没有斜杠，因此路径 `/api/seat/v1/...` 原样转给本服务；服务内部路由已含该前缀。
只有一个 nginx 可信跳点时使用上述配置；不要允许公网直接连接 18091。

## 数据与重启

- 单 `DATA_DIR` 单实例：`InstanceLock` 在 Windows 用 `msvcrt`、Linux 用 `fcntl` 非阻塞字节锁。
  第二个进程启动失败；崩溃后内核释放锁。不要把 DATA_DIR 放网络文件系统。
- 每个任务一个 `<jobId>.json` 密文记录（AES-256-GCM，AAD 绑定 jobId），随机 12 字节 IV；
  token、账号、计划、状态、尝试记录都在密文内。磁盘明文只有随机/客户端 jobId 文件名与锁文件。
  `jobSecret` 只存 SHA-256（也在密文记录内），服务端不保存原 secret。
- 写入：同目录 `O_EXCL` 临时文件、0600、写后 flush+fsync、`os.replace`、fsync 目录（POSIX）。
- 进程重启 `recover()`：`scheduled` 保留；`running/retrying` 且未进入提交标记的回到 `scheduled`
  并重新排队；已持久化 `phase=submitting` 的一律转 `uncertain`，不重发预约。
- 终态保留 `expiresAt = terminalAt + 24h`，调度线程每约 60 秒清理；取消立即转终态且不可恢复。
- 服务不持久化 nonce 缓存：内存重放窗口 600 秒，进程重启后仍受请求 `ts ±120 秒` 限制。
  当前 App 自行生成 `jobId/jobSecret`，重启后重发同一 create 仍由持久化记录幂等去重。

## 已知边界

- 门票 POST 字段来自 App 现有实现，见协议文档；**没有对真实门户做过提交验证**，生产可用性取决于
  门户当时接口、账号会话与验证码策略。服务不绕过登录、验证码或风控，仅 0.8 秒最小请求间隔、
  共享 CookieJar 串行、同候选最多 3 次提交，无并发猜测。
- 任何预约 POST 的网络中断、超时、5xx、坏 JSON 或结构异常都转 `uncertain`，绝不自动重试；
  需用户在门户自行核实。`success` 只在收到该次 POST 的 JSON `code==0` 时成立。
- 不实现 App 登录、token 刷新或密码管理；token 由 App 的既有会话提供，仅存加密任务记录，过期码 300
  转 `session_expired`。没有管理员/查询任意用户的接口。
- 速率限制在单进程内存中，重启清零；仅做抗滥用，不是授权边界。访问控制来自应用层信封与 jobSecret，
  而持有私钥的托管服务器能解密查看 token 与计划，必须由受信运维掌控。
- Windows 的 `chmod` 不等同 POSIX mode/ACL；权限 0700/0600 的断言在 Windows 跳过，部署 Linux 生效。
- 文件被外部篡改时记录按损坏拒绝（`StoreCorruptError`）；调度器不会自动删除损坏记录，需运维处理。
  主密钥/私钥轮换、崩溃到 POST 完成之间的精确外部对账、跨机高可用不在本组件范围。
- 本机用 Python 3.13 运行测试；代码保持 Python 3.10 语法/stdlib 兼容，未在本机额外跑 3.10 解释器。
