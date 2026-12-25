#!/usr/bin/env bash
# 沈阳农业大学「芒果 VPN」在云服务器上的凭据注入与连通性自检脚本。
#
# 背景（2026-12-25 实测）：
# - 芒果 VPN = 学校自建 IKEv2（strongSwan/charon 即可接入），服务器名 mango.syau.edu.cn
#   （DNS CNAME 到 mango.cdn.syau.edu.cn，实际协商地址 211.137.1.162:500/4500）。
# - 云服务器已有 conn syau_mango（/etc/ipsec.conf）：keyexchange=ikev2，aes256-sha256-modp2048，
#   leftauth=eap-mschapv2，eap_identity=2024156048。实测 ipsec up syau_mango 能完成
#   IKE_SA_INIT、证书校验（RSA_EMSA_PKCS1_SHA2_256）、EAP 协商到 EAP_MSCHAPV2，
#   之前失败仅因为 /etc/ipsec.secrets 里没有该学号的 EAP 密码。
# - 密码规则（官方公众号说明）：账号 = 学号，密码在企业微信「VPN专用网络」查询，
#   每周一凌晨自动重置；单账号仅允许 1 台设备同时在线，每日最多 5 小时 / 2GB（超出封号至次日）。
#   因此连接时若本人手机/电脑正连着芒果 VPN，会互相挤下线。
#
# 用法（root）：
#   sudo bash server/vpn/syau_mango_up.sh '<当周芒果VPN密码>'
# 或从标准输入读（避免密码留在 shell history）：
#   echo '密码' | sudo bash server/vpn/syau_mango_up.sh --stdin
set -euo pipefail

CONN="${CONN:-syau_mango}"
IDENT="${IDENT:-2024156048}"
SECRETS_FILE="/etc/ipsec.secrets"

if [[ "${1:-}" == "--stdin" ]]; then
  IFS= read -r VPN_PASS
else
  VPN_PASS="${1:-}"
fi
if [[ -z "$VPN_PASS" ]]; then
  echo "缺少芒果 VPN 密码（企业微信「VPN专用网络」中的当周密码）" >&2
  exit 2
fi
if [[ "$VPN_PASS" == *\"* || "$VPN_PASS" == *$'\n'* ]]; then
  echo "密码包含双引号或换行，请检查输入" >&2
  exit 2
fi

backup="${SECRETS_FILE}.bak.$(date +%Y%m%d%H%M%S)"
cp -p "$SECRETS_FILE" "$backup"
chmod 600 "$SECRETS_FILE"
# 去掉该学号已有的 EAP 行，追加新密码（保留文件里其它 darkinb 等凭据不动）
tmp_secrets="$(mktemp)"
awk -v id="$IDENT" '$0 !~ "^[[:space:]]*"id"[[:space:]]*:[[:space:]]*EAP"' "$SECRETS_FILE" > "$tmp_secrets"
printf '%s : EAP "%s"\n' "$IDENT" "$VPN_PASS" >> "$tmp_secrets"
cat "$tmp_secrets" > "$SECRETS_FILE"
rm -f "$tmp_secrets"
chmod 600 "$SECRETS_FILE"

ipsec rereadsecrets >/dev/null 2>&1 || ipsec restart
sleep 1
ipsec down "$CONN" >/dev/null 2>&1 || true
if ! timeout 25 ipsec up "$CONN"; then
  echo "FAIL: ipsec up $CONN 未建立；原配置备份在 $backup" >&2
  exit 1
fi
sleep 2
ipsec statusall | grep -E "$CONN|ESTABLISHED|INSTALLED" | head -20

echo "== 检查隧道分配的虚拟 IP 与校内资源可达性 =="
VIRT_IP="$(ip -4 addr show | awk '/inet /{print $2}' | cut -d/ -f1 | grep -E '^10\.' | head -5 || true)"
echo "IPv4 addresses: $(ip -4 -o addr show | awk '{print $2"="$4}' | tr '\n' ' ')"
for url in http://58.154.100.28/ https://pass.syau.edu.cn/ https://webvpn.syau.edu.cn/; do
  code="$(curl -k -s -o /dev/null -w '%{http_code}' --connect-timeout 8 --max-time 12 "$url" || true)"
  echo "$url -> HTTP $code"
done
echo "DONE: $CONN 已启动。注意与 seat_scheduler 的 ENROUTE_SEAT_SOCKS5 配合方式见 server/vpn/README.md"
