# 芒果 VPN 账户池（多账号轮询 + 网页管理 + 按需拉起 / 空闲自动断开）

## 网页后台地址（已确认使用 wb.dkarbon.cn 子域）
- 正式入口（复用已有证书）：`https://wb.dkarbon.cn/vpn-pool/`
  （首次带 `?token=<管理口令>` 写入 Cookie，Path=/vpn-pool，之后直接访问 `https://wb.dkarbon.cn/vpn-pool/`）
- 反代位置：`/etc/nginx/snippets/enroute-vpn-pool.conf`，在 `wb2api` 的 `server_name wb.dkarbon.cn`（443/8443 ssl）中 include。
- 校园网链路若拦截 `*.dkarbon.cn` 的 SNI，可退回 IP 直连 `http://47.95.12.198:18082/vpn-pool/`。
- 备用说明（下方 HTTPS 泛域名入口同样可用）：
  `https://wb.dkarbon.cn/vpn-pool/`（首次带 `?token=<管理口令>` 写入 Cookie，之后可不带）
- 校园网内说明：实测校园网链路会对 `*.dkarbon.cn` 的 TLS SNI 做 RST 拦截（HTTPS 直连域名可能打不开），
  且明文 HTTP 18082 带域名 Host 会被阿里云 ICP 检查拦截；因此在校园网里可用 IP 直连兜底：
  `http://47.95.12.198:18082/vpn-pool/`（同样支持带 `?token=` 首次换 Cookie）。
- 管理口令保存在服务器 `/etc/enroute-vpn-pool/admin_token`（0600），也可通过 Header `X-Vpn-Admin-Token` 调 API。

## 部署与运维
- 一键部署：`bash /mnt/o/dev/enroute-android/server/vpn/deploy_vpn_pool.sh`（WSL 内执行）
- systemd 服务：`enroute-vpn-pool.service`（监听 `127.0.0.1:18095` 与 Unix Socket `/run/enroute-vpn-pool.sock`）
- 密码存储：AES-GCM 加密落盘 `/etc/enroute-vpn-pool/pool.json`（密钥 `master.key` 0600），不回显明文。
- 分流：仅 `10.0.0.0/8` 与 `58.154.100.0/24` 进入 strongSwan `table 220`；隧道期间写 `/etc/hosts` 让
  `pass.syau.edu.cn` 解析到内网 `10.1.1.33`，断开即清除。
- 租约机制：seat_scheduler 执行 `_execute` 时通过 `vpn_lease.py`（线程局部 SOCKS5 代理 `127.0.0.1:11081`）
  申请租约；任务结束释放，租约归零且空闲 45 秒自动 `ipsec down` + 关 SOCKS5。

---

# 旧：单账号手动脚本接入说明（备用）

## 实测结论（2026-12-25）

1. **芒果 VPN 不是深信服 SSL VPN**，是学校自建的 **IKEv2/IPsec** VPN（官方文档原话：「基于 IKEv2 协议的自建 VPN」）。
2. 服务器地址：`mango.syau.edu.cn`（CNAME `mango.cdn.syau.edu.cn`）。从云服务器 `47.95.12.198` 实测
   `ipsec up syau_mango`：UDP 500 → NAT-T UDP 4500 全部可达，`mango.syau.edu.cn` 服务端证书认证成功，
   EAP 协商确认走 **EAP_MSCHAPV2**（服务器先尝试 EAP_MD5，客户端 NAK 后改 EAP_MSCHAPV2）。
   当前 `ipsec.conf` 的 `ike=aes256-sha256-modp2048!` / `esp=aes256-sha256!` 与对端提案完全匹配。
   当时未连上仅因 `/etc/ipsec.secrets` 缺少学号 `2024156048` 的 EAP 密码。
3. **认证凭据**：
   - 账号 = 学号（`eap_identity` 已是 `2024156048`）。
   - 密码 = 企业微信「VPN专用网络」里的 **VPN 专用密码**（不是统一身份认证密码；每周一凌晨自动重置）。
4. **使用限制（务必注意）**：
   - 单账号只允许 **1 台设备同时在线**（服务器连上会挤掉正在用同账号芒果 VPN 的手机/电脑）。
   - 每日累计在线 **≤5 小时**、流量 **≤2GB**，超出会封禁到次日。
   - 如果 `seat_scheduler` 24 小时长期挂 VPN 出口，可能频繁触发 5h/2GB 上限；建议仅在抢座窗口内连接，或按需断开。
5. **与 `seat_scheduler` 的联动**：
   - 图书馆门户是公网 IP `http://58.154.100.28`，CAS 是 `https://pass.syau.edu.cn`。
   - `/etc/ipsec.conf` 的 `syau_mango` 当前 `rightsubnet=10.0.0.0/8`。隧道起来后要先验证 `58.154.100.28`
     是否经 VPN 可达（若只有 `10.0.0.0/8` 进隧道，需把 `rightsubnet` 调整为 `0.0.0.0/0` 或用策略路由让目标流量走隧道）。
   - VPN 连上并确认可达后，若要让 `seat_scheduler` 走本机直连而不是工作站的 `127.0.0.1:11080` 反向 SSH 隧道，
     将 `/etc/enroute-seat.env` 里的 `ENROUTE_SEAT_SOCKS5` 清空（改为 `ENROUTE_SEAT_SOCKS5=`）并
     `systemctl restart enroute-seat-scheduler`（前提是流量路由已进隧道）。改前保留原值可一键回退。

## 使用方法

把当周密码通过标准输入传给脚本（避免留在 shell 历史）：

```bash
ssh -p 25894 root@47.95.12.198 'bash -s -- --stdin' < server/vpn/syau_mango_up.sh
# 或交互式执行后在提示时输入；也可直接：
ssh -p 25894 root@47.95.12.198
bash /path/to/syau_mango_up.sh --stdin
```

脚本只做三件事：备份 `/etc/ipsec.secrets` → 更新 `2024156048 : EAP "<密码>"`（权限 0600）→
`ipsec rereadsecrets && ipsec up syau_mango` 并验证校内 HTTP/HTTPS 状态码。
