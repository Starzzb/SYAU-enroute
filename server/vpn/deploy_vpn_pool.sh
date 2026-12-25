#!/usr/bin/env bash
# 部署芒果 VPN 账户池守护进程与 seat_scheduler 对接（在 WSL 中执行）。
set -euo pipefail
LOCAL_DIR=$(cd "$(dirname "$0")" && pwd)
SEAT_DIR=$(cd "$LOCAL_DIR/../seat_scheduler" && pwd)
SSH=(ssh -o StrictHostKeyChecking=no -p 25894 -i ~/.ssh/id_ed25519 root@47.95.12.198)
SCP=(scp -o StrictHostKeyChecking=no -P 25894 -i ~/.ssh/id_ed25519)

"${SSH[@]}" "install -d -m 700 /etc/enroute-vpn-pool /opt/enroute/vpn_pool"

"${SCP[@]}" "$LOCAL_DIR/vpn_pool.py" root@47.95.12.198:/opt/enroute/vpn_pool/vpn_pool.py
"${SSH[@]}" "chmod 644 /opt/enroute/vpn_pool/vpn_pool.py && chown root:root /opt/enroute/vpn_pool/vpn_pool.py"

# systemd unit（root 运行，负责操作 ipsec 与路由表 220）
"${SSH[@]}" "cat > /etc/systemd/system/enroute-vpn-pool.service <<'EOF'
[Unit]
Description=SYAU Mango VPN account pool (on-demand IKEv2 + account rotation)
After=network-online.target strongswan-starter.service ipsec.service
Wants=network-online.target

[Service]
Type=simple
User=root
Environment=VPN_POOL_DATA_DIR=/etc/enroute-vpn-pool
Environment=VPN_POOL_IDLE_GRACE_SEC=45
WorkingDirectory=/opt/enroute/vpn_pool
ExecStart=/usr/bin/python3 /opt/enroute/vpn_pool/vpn_pool.py
Restart=on-failure
RestartSec=5
LimitNOFILE=4096

[Install]
WantedBy=multi-user.target
EOF
systemctl daemon-reload
systemctl enable enroute-vpn-pool.service
systemctl restart enroute-vpn-pool.service
sleep 2
systemctl is-active enroute-vpn-pool.service
"

# seat_scheduler 代码同步（vpn_lease.py + scheduler.py + socks_tunnel.py）
tar -C "$SEAT_DIR" -czf - scheduler.py socks_tunnel.py vpn_lease.py \
  | "${SSH[@]}" "tar -xzf - -C /opt/enroute/seat_scheduler && chmod 644 /opt/enroute/seat_scheduler/scheduler.py /opt/enroute/seat_scheduler/socks_tunnel.py /opt/enroute/seat_scheduler/vpn_lease.py"
"${SSH[@]}" "chown -R root:root /opt/enroute/seat_scheduler/scheduler.py /opt/enroute/seat_scheduler/socks_tunnel.py /opt/enroute/seat_scheduler/vpn_lease.py"
echo "deployed."
