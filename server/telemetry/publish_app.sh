#!/usr/bin/env bash
# 把 releases/latest.json 对应的那一版 APK 与清单推到自建分发口 /var/www/app/。
# 18082 与 18081 的 /app/ 都 alias 到同一个 /var/www/app/，传一次两个口同时生效。
#
# 用法（本机 WSL，免密已配）：
#   wsl bash -lc 'bash /mnt/o/dev/enroute-android/server/telemetry/publish_app.sh'
#
# 当前更新顺序（2026-12-28 m66 起）：
#   清单：国内镜像 gh-proxy → ghproxy.net → 自建 18082 → 自建 18081
#   APK ：镜像 Release → 自建分发口 enroute-latest.apk → GitHub 直连兜底
# 所以自建口的 enroute-latest.apk 必须与 latest.json 指向同一版：
# m65→m66 时曾因按 mtime 挑最新 APK 漏传 m66，导致兜底口拿着旧 APK 过不了 sha256。
# 现在脚本按 latest.json 里的 versionName（+mNN）精确选文件，并在上传前后各验一次 sha256。
set -euo pipefail

cd "$(dirname "$0")/../.."

readarray -t META < <(python3 - <<'PY'
import json, re
m = json.load(open('releases/latest.json', encoding='utf-8'))
vn = m['versionName']
mt = re.search(r'\+m(\d+)', vn)
if not mt:
    raise SystemExit('latest.json versionName 缺少 +mNN：' + vn)
print(mt.group(1))
print(m['versionCode'])
print(m['sha256'].lower())
print(m['size'])
PY
)
MNN="${META[0]}"
VCODE="${META[1]}"
MJ_SHA="${META[2]}"
MJ_SIZE="${META[3]}"
APK="releases/SYAU-enroute-m${MNN}.apk"

if [ ! -f "$APK" ]; then
  echo "!! 找不到 latest.json 对应的发版包：$APK" >&2
  exit 2
fi

SIZE=$(stat -c%s "$APK")
SHA=$(sha256sum "$APK" | awk '{print tolower($1)}')

echo "== local =="
echo "apk=$APK (m$MNN, versionCode=$VCODE) size=$SIZE sha256=$SHA"
echo "manifest sha256=$MJ_SHA size=$MJ_SIZE"
if [ "$SIZE" != "$MJ_SIZE" ] || [ "$SHA" != "$MJ_SHA" ]; then
  echo '!! APK 与 releases/latest.json 的 sha256/size 对不上，拒绝上传' >&2
  exit 3
fi

SSH_OPTS=(-o StrictHostKeyChecking=no -o BatchMode=yes -p 25894)
SCP_OPTS=(-o StrictHostKeyChecking=no -P 25894)

echo "== upload (atomic rename) =="
scp "${SCP_OPTS[@]}" "$APK" root@47.95.12.198:/var/www/app/enroute-latest.apk.uploading
scp "${SCP_OPTS[@]}" releases/latest.json root@47.95.12.198:/var/www/app/latest.json.uploading
ssh "${SSH_OPTS[@]}" root@47.95.12.198 \
  "chmod 644 /var/www/app/enroute-latest.apk.uploading /var/www/app/latest.json.uploading && mv /var/www/app/enroute-latest.apk.uploading /var/www/app/enroute-latest.apk && mv /var/www/app/latest.json.uploading /var/www/app/latest.json"

echo "== remote verify =="
REMOTE_SHA=$(ssh "${SSH_OPTS[@]}" root@47.95.12.198 "sha256sum /var/www/app/enroute-latest.apk | awk '{print tolower(\$1)}'")
echo "remote sha256=$REMOTE_SHA"
if [ "$REMOTE_SHA" != "$MJ_SHA" ]; then
  echo '!! 服务器文件 sha256 与清单不一致' >&2
  exit 4
fi

echo "== http verify =="
HTTP_JSON_SHA=$(curl -fsS --max-time 15 http://47.95.12.198:18082/app/latest.json | python3 -c "import sys,json;print(json.load(sys.stdin)['sha256'].lower())")
if [ "$HTTP_JSON_SHA" != "$MJ_SHA" ]; then
  echo "!! HTTP latest.json sha256 不符：$HTTP_JSON_SHA" >&2
  exit 5
fi
for PORT in 18082 18081; do
  code=$(curl -s --max-time 20 -r 0-1023 -o /dev/null -w '%{http_code}' "http://47.95.12.198:${PORT}/app/enroute-latest.apk")
  echo "port $PORT apk range http=$code"
  if [ "$code" != "200" ] && [ "$code" != "206" ]; then
    echo "!! $PORT 端口 APK 拉取失败" >&2
    exit 6
  fi
done
echo "done: m$MNN ($VCODE) 已同步到自建分发口并通过 sha256 核对"
