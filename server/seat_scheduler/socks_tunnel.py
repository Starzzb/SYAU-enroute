"""Optional SOCKS5 outbound tunnel for seat_scheduler (stdlib only).

The cloud host running ``seat_scheduler`` sits outside the campus network and cannot
reach ``58.154.100.28`` (library portal) or ``pass.syau.edu.cn`` (CAS). When the operator
starts an SSH reverse dynamic forward (``ssh -R 127.0.0.1:11080``) from an on-campus
workstation, the cloud service can reach those campus hosts through that loopback SOCKS5
endpoint by setting ``ENROUTE_SEAT_SOCKS5=127.0.0.1:11080``.

Rules:
- Disabled (empty env) by default -> direct TCP connections exactly as before.
- Only loopback proxy addresses (127.0.0.1 / localhost / ::1) are accepted so a remote
  untrusted proxy cannot be configured silently.
- SOCKS5 CONNECT with ATYP=DOMAIN only (remote DNS resolution on the tunnel side), no
  authentication (SSH loopback forward). Credentials are never written to the proxy.
"""
from __future__ import annotations

import http.client
import os
import socket
import ssl
from typing import Optional, Tuple


class SocksConfigError(ValueError):
    pass


def parse_socks5_from_env(env: Optional[dict] = None) -> Optional[Tuple[str, int]]:
    # 若当前工作线程已申请 VPN 池租约，优先走该租约的本地 SOCKS5（vpn_lease 线程局部上下文）
    if env is None:
        try:
            from . import vpn_lease as _vl
        except ImportError:
            try:
                import vpn_lease as _vl
            except ImportError:
                _vl = None
        if _vl is not None:
            local_proxy = _vl.get_thread_proxy()
            if local_proxy:
                e = {"ENROUTE_SEAT_SOCKS5": local_proxy}
                raw = local_proxy
                if raw.startswith("socks5://"):
                    raw = raw[len("socks5://"):]
                host, _, port_s = raw.partition(":")
                if host in ("127.0.0.1", "localhost", "::1"):
                    try:
                        port = int(port_s)
                        if 1 <= port <= 65535:
                            return host, port
                    except ValueError:
                        pass
    e = os.environ if env is None else env
    raw = str(e.get("ENROUTE_SEAT_SOCKS5", "") or "").strip()
    if not raw:
        return None
    if raw.startswith("socks5://"):
        raw = raw[len("socks5://"):]
    if "@" in raw or "/" in raw or ":" not in raw:
        raise SocksConfigError("invalid ENROUTE_SEAT_SOCKS5")
    host, port_s = raw.rsplit(":", 1)
    host = host.strip().strip("[]")
    if host not in ("127.0.0.1", "localhost", "::1"):
        raise SocksConfigError("SOCKS5 proxy must be loopback")
    try:
        port = int(port_s)
    except ValueError as exc:
        raise SocksConfigError("invalid SOCKS5 port") from exc
    if not (1 <= port <= 65535):
        raise SocksConfigError("invalid SOCKS5 port")
    return ("127.0.0.1" if host == "localhost" else host, port)


def socks5_connect(proxy_host: str, proxy_port: int, dest_host: str, dest_port: int, timeout: float) -> socket.socket:
    sock = socket.create_connection((proxy_host, proxy_port), timeout=timeout)
    try:
        sock.settimeout(timeout)
        # Greeting: version 5, 1 method (no auth)
        sock.sendall(b"\x05\x01\x00")
        resp = _recv_exact(sock, 2)
        if resp != b"\x05\x00":
            raise OSError("SOCKS5 method negotiation failed")
        host_bytes = dest_host.encode("idna") if all(ord(c) < 128 for c in dest_host) else dest_host.encode("utf-8")
        if not (1 <= len(host_bytes) <= 253):
            raise OSError("SOCKS5 domain name invalid")
        port_bytes = int(dest_port).to_bytes(2, "big")
        # CONNECT, ATYP=DOMAIN
        req = b"\x05\x01\x00\x03" + bytes([len(host_bytes)]) + host_bytes + port_bytes
        sock.sendall(req)
        head = _recv_exact(sock, 4)
        if head[0] != 5 or head[1] != 0:
            raise OSError("SOCKS5 CONNECT failed")
        atyp = head[3]
        if atyp == 1:
            _recv_exact(sock, 4 + 2)
        elif atyp == 3:
            ln = _recv_exact(sock, 1)[0]
            _recv_exact(sock, ln + 2)
        elif atyp == 4:
            _recv_exact(sock, 16 + 2)
        else:
            raise OSError("SOCKS5 bad ATYP in reply")
        return sock
    except Exception:
        sock.close()
        raise


def _recv_exact(sock: socket.socket, n: int) -> bytes:
    buf = b""
    while len(buf) < n:
        chunk = sock.recv(n - len(buf))
        if not chunk:
            raise OSError("SOCKS5 unexpected EOF")
        buf += chunk
    return buf


class SocksHTTPConnection(http.client.HTTPConnection):
    def __init__(self, host: str, port: int, proxy: Tuple[str, int], timeout: float = 20.0):
        super().__init__(host, port=port, timeout=timeout)
        self._proxy = proxy

    def connect(self) -> None:
        self.sock = socks5_connect(self._proxy[0], self._proxy[1], self.host, self.port, self.timeout)


class SocksHTTPSConnection(http.client.HTTPSConnection):
    def __init__(self, host: str, port: int, proxy: Tuple[str, int], timeout: float = 20.0, context: Optional[ssl.SSLContext] = None):
        super().__init__(host, port=port, timeout=timeout, context=context or ssl.create_default_context())
        self._proxy = proxy

    def connect(self) -> None:
        raw = socks5_connect(self._proxy[0], self._proxy[1], self.host, self.port, self.timeout)
        server_hostname = self.host
        self.sock = self._context.wrap_socket(raw, server_hostname=server_hostname)


def make_http_connection(host: str, port: int, scheme: str, timeout: float, ssl_context: Optional[ssl.SSLContext] = None):
    proxy = parse_socks5_from_env()
    if proxy is None:
        if scheme == "https":
            return http.client.HTTPSConnection(host, port=port, timeout=timeout, **({"context": ssl_context} if ssl_context is not None else {}))
        return http.client.HTTPConnection(host, port=port, timeout=timeout)
    if scheme == "https":
        return SocksHTTPSConnection(host, port=port, proxy=proxy, timeout=timeout, context=ssl_context)
    return SocksHTTPConnection(host, port=port, proxy=proxy, timeout=timeout)
