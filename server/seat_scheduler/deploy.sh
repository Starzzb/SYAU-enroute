#!/usr/bin/env bash
# 把座位托管服务同步到 wb.dkarbon.cn 所在主机（幂等；不打印密钥）。
#
# 用法（WSL，参数是客户端固定公钥对应的私钥文件）：
#   bash /mnt/o/dev/enroute-android/server/seat_scheduler/deploy.sh /mnt/o/dev/tools/tmp/seatkeys/seat_private.pem
#
# 密钥只在主机：/etc/enroute-seat/seat_private.pem（root:enroute-seat，0440）。
# 主密钥首次部署随机生成后保留；更换它会让已有任务密文无法解密。
# 代码不包含部署私钥、主密钥、真实会话或账号。
set -euo pipefail

KEY_SOURCE=${1:?usage: deploy.sh <seat_private.pem>}
LOCAL_DIR=$(cd "$(dirname "$0")" && pwd)
REMOTE=root@47.95.12.198
PORT=25894
SSH=(ssh -o StrictHostKeyChecking=no -o BatchMode=yes -p "$PORT" "$REMOTE")
SCP=(scp -o StrictHostKeyChecking=no -o BatchMode=yes -P "$PORT")

APP_DIR=/opt/enroute/seat_scheduler
DATA_ROOT=/var/lib/enroute-seat
SECRET_DIR=/etc/enroute-seat
ENV_FILE=/etc/enroute-seat.env
UNIT=/etc/systemd/system/enroute-seat-scheduler.service
SNIPPET=/etc/nginx/snippets/enroute-seat-tls.conf
WB_SITE=/etc/nginx/sites-available/wb2api

test -s "$KEY_SOURCE"

echo '== prepare host =='
"${SSH[@]}" "
set -eu
id enroute-seat >/dev/null 2>&1 || useradd --system --home-dir '$DATA_ROOT' --shell /usr/sbin/nologin enroute-seat
install -d -m 755 '$APP_DIR' '$APP_DIR/assets'
install -d -m 700 -o enroute-seat -g enroute-seat '$DATA_ROOT' '$DATA_ROOT/data' '$DATA_ROOT/cache'
install -d -m 750 -o root -g enroute-seat '$SECRET_DIR'
"

# 仅传运行需要的源码、权重与说明；测试与 __pycache__ 不进服务器。
echo '== sync code =='
tar -C "$LOCAL_DIR" -czf - \
  server.py crypto_envelope.py scheduler.py portal.py store.py optical.py relogin.py unified_auth.py socks_tunnel.py vpn_lease.py requirements.txt \
  assets/library_captcha_q8.bin \
  | "${SSH[@]}" "tar -xzf - -C '$APP_DIR'"
"${SSH[@]}" "chown -R root:root '$APP_DIR' && chmod 755 '$APP_DIR' '$APP_DIR/assets' && chmod 644 '$APP_DIR'/*.py '$APP_DIR'/requirements.txt '$APP_DIR'/assets/library_captcha_q8.bin"

echo '== sync deployment key =='
"${SCP[@]}" "$KEY_SOURCE" "$REMOTE:$SECRET_DIR/seat_private.pem"
"${SSH[@]}" "chown root:enroute-seat '$SECRET_DIR/seat_private.pem' && chmod 440 '$SECRET_DIR/seat_private.pem'"

echo '== runtime and persistent master key =='
"${SSH[@]}" "
set -eu
if [ ! -x '$APP_DIR/.venv/bin/pip' ]; then
  rm -rf '$APP_DIR/.venv'
  python3 -m venv '$APP_DIR/.venv'
fi
'$APP_DIR/.venv/bin/python' -m pip install --quiet --disable-pip-version-check -r '$APP_DIR/requirements.txt'
if [ ! -s '$ENV_FILE' ]; then
  umask 077
  MASTER=\$(python3 -c 'import base64,secrets; print(base64.urlsafe_b64encode(secrets.token_bytes(32)).decode().rstrip(\"=\"))')
  {
    echo 'ENROUTE_SEAT_PRIVATE_KEY=$SECRET_DIR/seat_private.pem'
    echo \"ENROUTE_SEAT_MASTER_KEY=\$MASTER\"
    echo 'ENROUTE_SEAT_DATA_DIR=$DATA_ROOT/data'
    echo 'ENROUTE_SEAT_CACHE_DIR=$DATA_ROOT/cache'
    echo 'ENROUTE_SEAT_OCR_MODEL=$APP_DIR/assets/library_captcha_q8.bin'
  } > '$ENV_FILE'
  unset MASTER
fi
# 从使用旧 SYAUCAP2 权重升级时，只改权重路径这一行；不读取或输出其它环境值。
if grep -q '^ENROUTE_SEAT_OCR_MODEL=.*library_captcha_v2\\.bin$' '$ENV_FILE'; then
  sed -i 's#library_captcha_v2\\.bin#library_captcha_q8.bin#' '$ENV_FILE'
fi
chown root:enroute-seat '$ENV_FILE'
chmod 440 '$ENV_FILE'
if ! grep -q '^ENROUTE_SEAT_SOCKS5=' '$ENV_FILE'; then
  echo 'ENROUTE_SEAT_SOCKS5=' >> '$ENV_FILE'
fi
"

echo '== systemd unit =='
"${SSH[@]}" "cat > '$UNIT' <<'EOF'
[Unit]
Description=SYAU Enroute library seat remote scheduler (protocol v1)
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
User=enroute-seat
Group=enroute-seat
WorkingDirectory=/opt/enroute/seat_scheduler
EnvironmentFile=/etc/enroute-seat.env
ExecStart=/opt/enroute/seat_scheduler/.venv/bin/python /opt/enroute/seat_scheduler/server.py
Restart=on-failure
RestartSec=5
TimeoutStopSec=45
NoNewPrivileges=true
PrivateTmp=true
PrivateDevices=true
ProtectSystem=strict
ProtectHome=true
ReadWritePaths=/var/lib/enroute-seat
RestrictAddressFamilies=AF_INET AF_INET6 AF_UNIX
MemoryMax=256M

[Install]
WantedBy=multi-user.target
EOF
systemctl daemon-reload
systemctl enable enroute-seat-scheduler.service
systemctl restart enroute-seat-scheduler.service
"

echo '== nginx =='
"${SSH[@]}" "cat > '$SNIPPET' <<'EOF'
# 图书馆座位调度：TLS 在 nginx 终止；只转发到回环 18091。
# 应用层信封仍由客户端与 seat_scheduler 端到端（至托管服务）校验。
location ^~ /api/seat/v1/ {
    proxy_pass http://127.0.0.1:18091;
    proxy_http_version 1.1;
    proxy_set_header Host \$host;
    proxy_set_header X-Forwarded-For \$remote_addr;
    client_max_body_size 64k;
    proxy_read_timeout 30s;
    proxy_send_timeout 30s;
}
EOF
python3 - <<'PY'
from pathlib import Path
site = Path('/etc/nginx/sites-available/wb2api')
text = site.read_text()
include = 'include /etc/nginx/snippets/enroute-seat-tls.conf;'
if include not in text:
    anchor = 'include /etc/nginx/snippets/enroute-telemetry-tls.conf;'
    if text.count(anchor) != 1:
        raise SystemExit('unexpected nginx anchor count')
    Path('/etc/nginx/sites-available/wb2api.before-seat').write_text(text)
    site.write_text(text.replace(anchor, anchor + '\n    ' + include, 1))
PY
nginx -t
systemctl reload nginx
"

# 手机校园网到 443/8443 的 TLS 握手常被链路 RST，同步在 18082 明文口挂同一前缀（内层 RSA-OAEP+AES-GCM 信封不变）。
cat <<'EOF' | "${SSH[@]}" "cat > /etc/nginx/snippets/enroute-seat-http.conf"
location ^~ /api/seat/v1/ {
    proxy_pass http://127.0.0.1:18091;
    proxy_http_version 1.1;
    proxy_set_header Host \$host;
    proxy_set_header X-Real-IP \$remote_addr;
    proxy_set_header X-Forwarded-For \$proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto http;
    client_max_body_size 64k;
    proxy_read_timeout 30s;
    proxy_send_timeout 30s;
    add_header Cache-Control "no-store" always;
}
EOF
"${SSH[@]}" "python3 - <<'PY'
from pathlib import Path
p = Path('/etc/nginx/sites-enabled/campusmap')
s = p.read_text()
inc = '    include /etc/nginx/snippets/enroute-seat-http.conf;\n'
if inc not in s:
    anchor = '    include /etc/nginx/snippets/enroute-app.conf;\n'
    assert anchor in s, 'campusmap anchor missing'
    p.write_text(s.replace(anchor, anchor + inc, 1))
PY
nginx -t
systemctl reload nginx
"

echo '== verify =='
sleep 1
"${SSH[@]}" "systemctl is-active enroute-seat-scheduler.service; systemctl show enroute-seat-scheduler.service -p MainPID -p User -p NRestarts"
curl -fsS --max-time 15 -A 'SYAU-Enroute (seat scheduler deploy verify)' http://47.95.12.198:18082/api/seat/v1/public-key | python3 -c 'import json,sys; d=json.load(sys.stdin); print({k:d.get(k) for k in ("kid","v","alg","publicKey")})'
echo 'deployed'
