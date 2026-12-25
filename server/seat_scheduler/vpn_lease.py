"""按需向本机 VPN 账户池（vpn_pool）申请芒果 VPN 隧道租约（stdlib only）。

- 非特权服务用户 `enroute-seat` 通过 `/run/enroute-vpn-pool.sock`（root:enroute-seat 0660）
  发送 JSON 行 `{"action":"acquire"}` / `{"action":"release","leaseId":"..."}`。
- 成功获取租约后，把代理 `127.0.0.1:11081` 写入 **线程局部上下文**，
  `socks_tunnel.parse_socks5_from_env()` 优先读取线程局部代理，因此只有当前任务的线程
  （及其内部创建的连接）走 VPN，其它并发直连流量不受影响。
- 如果环境变量 `ENROUTE_VPN_POOL_DISABLE=1` 或 Unix Socket 不存在（VPN 池未部署），
  静默回退到原有直连/ENROUTE_SEAT_SOCKS5 行为，绝不阻断抢座任务。
"""
from __future__ import annotations

import json
import os
import socket
import threading

_TLS = threading.local()
SOCK_PATH = os.environ.get("ENROUTE_VPN_POOL_SOCK", "/run/enroute-vpn-pool.sock")


def get_thread_proxy() -> str | None:
    return getattr(_TLS, "proxy", None)


def _set_thread_proxy(proxy: str | None) -> None:
    _TLS.proxy = proxy


def _call(payload: dict, timeout: float = 45.0) -> dict:
    with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as s:
        s.settimeout(timeout)
        s.connect(SOCK_PATH)
        s.sendall((json.dumps(payload) + "\n").encode())
        buf = b""
        while b"\n" not in buf and len(buf) < 262144:
            chunk = s.recv(65536)
            if not chunk:
                break
            buf += chunk
    return json.loads(buf.decode("utf-8").strip() or "{}")


class VpnTaskLease:
    """上下文管理器：with VpnTaskLease(): 业务代码..."""

    def __init__(self) -> None:
        self.lease_id: str | None = None

    def __enter__(self):
        _set_thread_proxy(None)
        if os.environ.get("ENROUTE_VPN_POOL_DISABLE", "").strip() == "1":
            return self
        if not os.path.exists(SOCK_PATH):
            return self
        try:
            resp = _call({"action": "acquire", "purpose": "seat"})
        except Exception:
            return self
        if resp.get("ok") and resp.get("leaseId"):
            self.lease_id = str(resp["leaseId"])
            socks = str(resp.get("socks5") or "")
            if socks.startswith("127.0.0.1:"):
                _set_thread_proxy(socks)
        return self

    def __exit__(self, exc_type, exc, tb) -> None:
        _set_thread_proxy(None)
        if self.lease_id:
            try:
                _call({"action": "release", "leaseId": self.lease_id}, timeout=10.0)
            except Exception:
                pass
            self.lease_id = None
