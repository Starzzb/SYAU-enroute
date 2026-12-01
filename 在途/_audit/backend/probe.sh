#!/usr/bin/env bash
# 线上端点实测：状态码 / 耗时 / 响应体首段
OUT=""
probe() { # name url extra...
  local name="$1" url="$2"; shift 2
  local body code t
  body=$(mktemp)
  read -r code t < <(curl -sS -m 8 -o "$body" -w '%{http_code} %{time_total}' "$@" "$url" 2>/dev/null)
  local head
  head=$(head -c 220 "$body" | tr '\n' ' ' )
  printf '%-34s %-3s %-7s %s\n' "$name" "$code" "$t" "$head"
  rm -f "$body"
}
echo "== 端口 18081 (cet6-http) =="
probe "18081 health"            http://47.95.12.198:18081/api/telemetry/health
probe "18081 stats(无钥匙)"     http://47.95.12.198:18081/api/telemetry/stats
probe "18081 stats.txt(无钥匙)" http://47.95.12.198:18081/api/telemetry/stats.txt
probe "18081 public"            http://47.95.12.198:18081/api/telemetry/public
probe "18081 /"                 http://47.95.12.198:18081/
probe "18081 /nope-2026"        http://47.95.12.198:18081/nope-2026
echo "== 端口 18082 (campusmap) =="
probe "18082 health"            http://47.95.12.198:18082/api/telemetry/health
probe "18082 stats(无钥匙)"     http://47.95.12.198:18082/api/telemetry/stats
probe "18082 stats.txt(无钥匙)" http://47.95.12.198:18082/api/telemetry/stats.txt
probe "18082 public"            http://47.95.12.198:18082/api/telemetry/public
probe "18082 /"                 http://47.95.12.198:18082/
probe "18082 /nope-2026"        http://47.95.12.198:18082/nope-2026
echo "== 18090 直连 =="
probe "18090 health"            http://47.95.12.198:18090/api/telemetry/health
echo "== 443 / wb.dkarbon.cn =="
probe "443 /enroute/"           https://wb.dkarbon.cn/enroute/
probe "443 /enroute (301?)"     https://wb.dkarbon.cn/enroute
probe "443 /api/telemetry/public" https://wb.dkarbon.cn/api/telemetry/public
probe "443 /api/telemetry/health" https://wb.dkarbon.cn/api/telemetry/health
probe "443 /"                   https://wb.dkarbon.cn/
echo "== POST /api/telemetry =="
probe "POST 无自定UA"           http://47.95.12.198:18082/api/telemetry -X POST -H 'Content-Type: application/x-ndjson' --data-binary '{"v":1,"e":"no.such.event","t":1764168000}'
probe "POST 带UA 非法事件"      http://47.95.12.198:18082/api/telemetry -X POST -H 'User-Agent: SYAU-Enroute probe' -H 'Content-Type: application/x-ndjson' --data-binary '{"v":1,"e":"no.such.event","t":1764168000}'
probe "POST 带UA 版本不符"      http://47.95.12.198:18082/api/telemetry -X POST -H 'User-Agent: SYAU-Enroute probe' -H 'Content-Type: application/x-ndjson' --data-binary '{"v":99,"e":"app.start","t":1764168000}'
echo "== 延迟重测 (health x3) =="
for i in 1 2 3; do probe "18082 health #$i" http://47.95.12.198:18082/api/telemetry/health; done
for i in 1 2 3; do probe "18081 health #$i" http://47.95.12.198:18081/api/telemetry/health; done
