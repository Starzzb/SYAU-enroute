#!/usr/bin/env bash
# 把当前版本的 APK 与清单推到自建分发口 /app/（幂等，可重复跑）。
#
# 用法（本机 WSL，免密已配）：
#   wsl bash -lc 'bash /mnt/o/dev/enroute-android/server/telemetry/publish_app.sh'
#
# 为什么需要它：客户端 UpdateCenter.MANIFEST_URLS 第一顺位就是这里
# （UpdatePolicy.SELF_HOST_MANIFEST_URL），拿到就收工、不走后面的公共源。
# 只换 latest.json 不换 APK、或干脆忘了传，结果都是「所有人都只看到上一版」。
# m45、m53 连着两次踩过，所以把核对写进脚本：清单与包不一致就拒绝上传。
#
# nginx 站点与 /app/ 目录由 server/telemetry/deploy.sh 装配，本脚本只负责换文件。
set -euo pipefail

cd "$(dirname "$0")/../.."

APK=$(ls -t releases/SYAU-enroute-m*.apk | head -1)
SIZE=$(stat -c%s "$APK")
SHA=$(sha256sum "$APK" | cut -d' ' -f1)
MJ_SIZE=$(python3 -c "import json;print(json.load(open('releases/latest.json'))['size'])")
MJ_SHA=$(python3 -c "import json;print(json.load(open('releases/latest.json'))['sha256'])")
MJ_VER=$(python3 -c "import json;print(json.load(open('releases/latest.json'))['versionName'])")
MJ_CODE=$(python3 -c "import json;print(json.load(open('releases/latest.json'))['versionCode'])")

echo '== local =='
echo "apk=$APK size=$SIZE sha256=$SHA"
echo "manifest version=$MJ_VER code=$MJ_CODE size=$MJ_SIZE sha256=$MJ_SHA"
if [ "$SIZE" != "$MJ_SIZE" ] || [ "$SHA" != "$MJ_SHA" ]; then
  echo '!! releases/latest.json 与 releases/ 里的包对不上，拒绝上传（先改清单或重打）' >&2
  exit 3
fi

echo '== upload =='
scp -o StrictHostKeyChecking=no -P 25894 "$APK" root@47.95.12.198:/var/www/app/enroute-latest.apk
scp -o StrictHostKeyChecking=no -P 25894 releases/latest.json root@47.95.12.198:/var/www/app/latest.json

echo '== remote =='
ssh -o StrictHostKeyChecking=no -p 25894 root@47.95.12.198 'ls -l /var/www/app/; sha256sum /var/www/app/enroute-latest.apk'

echo '== http =='
curl -s --max-time 15 http://47.95.12.198:18082/app/latest.json
echo
curl -s --max-time 20 -I -o /dev/null -w 'apk http=%{http_code}\n' http://47.95.12.198:18082/app/enroute-latest.apk
echo "done: $MJ_VER ($MJ_CODE)"
