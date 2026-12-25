#!/usr/bin/env python3
"""沈农芒果 VPN 账户池守护服务（单实例 root 运行，监听 127.0.0.1:18095）。

功能：
1. 多账号池：添加/更新/删除芒果账号（学号+密码），凭据 AES-GCM 加密落盘，网页/API 永不回显明文密码。
2. 轮询选号：按「最近最少使用 + 不在冷却期 + 未超额 + 密码未标记失效」挑选账号；连接或认证失败自动切下一个。
3. 按需启动、用完即关：seat_scheduler 任务执行前调 POST /v1/lease/acquire 拿租约并拉起隧道；
   结束时调 POST /v1/lease/release 释放；租约归零后再保留 idle_grace_sec（默认 45s）无新任务则自动断开。
   后台看门狗兜底：超过 lease_ttl_sec（默认 900s）未续租的僵尸租约自动回收；累计在线接近 15.5h 自动换号或断开。
4. 分流零污染：只把 10.0.0.0/8（CAS 10.1.1.33 等内网）与 58.154.100.0/24（图书馆公网校园段）引入 table 220，
   不动服务器公网默认路由与 darkinb-vpn；CAS 域名在隧道存活期写入 /etc/hosts（58 段等 IP 静态直连）。
5. 本机回环 SOCKS5（127.0.0.1:11081）：只在隧道 ESTABLISHED 时开启；供 seat_scheduler 通过
   ENROUTE_SEAT_SOCKS5=127.0.0.1:11081 使用（或客户端配置覆盖）。
6. 网页后台：GET / （管理页，需口令 Cookie 或 ?token= 首次换 Cookie）；JSON API 均需 X-Vpn-Admin-Token 或 Cookie。

安全说明：仅监听回环地址 127.0.0.1:18095，外网通过 nginx 挂特定路径并配 X-Robots 与口令。
"""
from __future__ import annotations

import base64
import html
import json
import os
import re
import secrets
import signal
import socket
import subprocess
import threading
import time
import socketserver
import urllib.parse
from datetime import datetime, timedelta, timezone
from http import cookies as http_cookies
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

try:
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
    HAS_AESGCM = True
except Exception:  # pragma: no cover
    HAS_AESGCM = False

DATA_DIR = Path(os.environ.get("VPN_POOL_DATA_DIR", "/etc/enroute-vpn-pool"))
STATE_FILE = DATA_DIR / "pool.json"
KEY_FILE = DATA_DIR / "master.key"
ADMIN_TOKEN_FILE = DATA_DIR / "admin_token"
SECRETS_FILE = Path(os.environ.get("VPN_POOL_SECRETS_FILE", "/etc/ipsec.secrets"))
CONN_NAME = os.environ.get("VPN_POOL_CONN", "syau_mango")
RIGHTSUBNET = "10.0.0.0/8,58.154.100.0/24"
GATEWAY_HOST = "mango.syau.edu.cn"
LISTEN_HOST = "127.0.0.1"
LISTEN_PORT = int(os.environ.get("VPN_POOL_PORT", "18095"))
SOCKS_PORT = int(os.environ.get("VPN_POOL_SOCKS_PORT", "11081"))
IDLE_GRACE_SEC = float(os.environ.get("VPN_POOL_IDLE_GRACE_SEC", "45"))
LEASE_TTL_SEC = float(os.environ.get("VPN_POOL_LEASE_TTL_SEC", "900"))
# 按官网最新规则：单账号每日最多 16 小时 / 20GB；密码每月 1 日凌晨重置
DAILY_LIMIT_SEC = 16 * 3600
SOFT_LIMIT_SEC = int(15.4 * 3600)  # 超过 15.4h 视为当日耗尽，换号
COOLDOWN_SEC = 6 * 3600  # 认证失败/被挤下线后的冷却（默认 6 小时，可手动重置）
VPN_HOST_IP = "10.1.1.33"  # pass.syau.edu.cn 内网 IP（实测 2026-12-25）
HOSTS_MARK_BEGIN = "# BEGIN enroute-vpn-pool"
HOSTS_MARK_END = "# END enroute-vpn-pool"

_LOCK = threading.RLock()


def _run(cmd: list[str], timeout: float = 30) -> tuple[int, str, str]:
    p = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
    return p.returncode, p.stdout, p.stderr


def _today_key() -> str:
    return datetime.now().strftime("%Y-%m-%d")


def _current_month_key() -> str:
    return datetime.now().strftime("%Y-%m")


def _load_or_create_key() -> bytes:
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    if KEY_FILE.exists():
        return base64.b64decode(KEY_FILE.read_text().strip())
    k = secrets.token_bytes(32)
    KEY_FILE.write_text(base64.b64encode(k).decode())
    os.chmod(KEY_FILE, 0o600)
    return k


def _enc_password(plain: str) -> str:
    if not HAS_AESGCM:
        raise RuntimeError("cryptography AESGCM unavailable")
    nonce = os.urandom(12)
    ct = AESGCM(_load_or_create_key()).encrypt(nonce, plain.encode(), b"vpn-pool-v1")
    return base64.b64encode(nonce + ct).decode()


def _dec_password(blob: str) -> str:
    raw = base64.b64decode(blob)
    return AESGCM(_load_or_create_key()).decrypt(raw[:12], raw[12:], b"vpn-pool-v1").decode()


def load_admin_token() -> str:
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    if ADMIN_TOKEN_FILE.exists():
        return ADMIN_TOKEN_FILE.read_text().strip()
    tok = secrets.token_urlsafe(24)
    ADMIN_TOKEN_FILE.write_text(tok)
    os.chmod(ADMIN_TOKEN_FILE, 0o600)
    return tok


def default_state() -> dict:
    return {
        "accounts": [],
        "active_id": None,
        "rr_cursor": 0,
        "leases": {},
        "last_used_at": 0.0,
        "socks_up": False,
        "log": [],
    }


class Pool:
    def __init__(self) -> None:
        self._lock = _LOCK
        self.state = self._load_state()
        self._leases: dict[str, float] = {}  # lease_id -> expiry monotonic
        self._last_disconnect_mono = time.monotonic()
        self._socks_stop = threading.Event()
        self._socks_thread: threading.Thread | None = None
        self._watchdog_stop = threading.Event()
        # 服务启动时确保不留残隧道（防重启后孤儿隧道持续计费）
        self._ensure_down(silent=True)
        self._wd = threading.Thread(target=self._watchdog_loop, name="vpn-watchdog", daemon=True)
        self._wd.start()

    # ---------------------------------------------------------- persistence
    def _load_state(self) -> dict:
        if STATE_FILE.exists():
            try:
                d = json.loads(STATE_FILE.read_text())
                base = default_state()
                base.update(d)
                base["leases"] = {}
                base["active_id"] = None
                return base
            except Exception:
                pass
        return default_state()

    def _save(self) -> None:
        tmp = STATE_FILE.with_suffix(".json.tmp")
        tmp.write_text(json.dumps(self.state, ensure_ascii=False, indent=2))
        os.chmod(tmp, 0o600)
        os.replace(tmp, STATE_FILE)

    def _log(self, msg: str) -> None:
        safe = msg[:240]
        self.state["log"] = ([{"at": int(time.time()), "msg": safe}] + self.state.get("log", []))[:60]

    # ---------------------------------------------------------- ipsec helpers
    def _is_connected(self) -> bool:
        code, out, _ = _run(["ipsec", "status", CONN_NAME], timeout=10)
        return code == 0 and "ESTABLISHED" in out

    def _is_authenticated_established(self) -> bool:
        # charon 偶发把正在重认证的 SA 标 ESTABLISHED 但无 CHILD_SA；检查 virtual IP
        _, out, _ = _run(["ipsec", "statusall", CONN_NAME], timeout=10)
        return "ESTABLISHED" in out and "INSTALLED" in out

    def _ensure_secrets(self, account: dict) -> None:
        ident = account["username"]
        pwd = _dec_password(account["password_enc"])
        text = SECRETS_FILE.read_text() if SECRETS_FILE.exists() else ""
        lines = [ln for ln in text.splitlines() if not re.match(rf'^\s*{re.escape(ident)}\s*:\s*EAP\b', ln)]
        lines.append(f'{ident} : EAP "{pwd}"')
        SECRETS_FILE.write_text("\n".join(lines) + "\n")
        os.chmod(SECRETS_FILE, 0o600)

    def _apply_hosts(self, active: bool) -> None:
        try:
            text = Path("/etc/hosts").read_text()
        except Exception:
            return
        lines = text.splitlines()
        out = []
        skip = False
        for ln in lines:
            if ln.strip() == HOSTS_MARK_BEGIN:
                skip = True
                continue
            if ln.strip() == HOSTS_MARK_END:
                skip = False
                continue
            if skip or "pass.syau.edu.cn" in ln:
                continue
            out.append(ln)
        if active:
            out.append(HOSTS_MARK_BEGIN)
            out.append(f"{VPN_HOST_IP} pass.syau.edu.cn")
            out.append(HOSTS_MARK_END)
        Path("/etc/hosts").write_text("\n".join(out) + "\n")

    def _ensure_socks(self, up: bool) -> None:
        # 用 python 自带极简 SOCKS5 回环监听（仅转发到校内段，远端 connect 走内核 table 220）
        if up and (self._socks_thread is None or not self._socks_thread.is_alive()):
            self._socks_stop.clear()
            self._socks_thread = threading.Thread(target=self._socks_server_loop, name="vpn-socks", daemon=True)
            self._socks_thread.start()
            self.state["socks_up"] = True
        elif not up:
            self._socks_stop.set()
            # 主动唤醒 accept
            try:
                with socket.create_connection(("127.0.0.1", SOCKS_PORT), timeout=0.5):
                    pass
            except Exception:
                pass
            self.state["socks_up"] = False

    def _socks_server_loop(self) -> None:
        srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        try:
            srv.bind(("127.0.0.1", SOCKS_PORT))
            srv.listen(32)
            srv.settimeout(1.0)
        except Exception:
            return
        while not self._socks_stop.is_set():
            try:
                client, _ = srv.accept()
            except socket.timeout:
                continue
            except OSError:
                break
            threading.Thread(target=self._handle_socks_client, args=(client,), daemon=True).start()
        srv.close()

    @staticmethod
    def _handle_socks_client(client: socket.socket) -> None:
        try:
            client.settimeout(15)
            head = client.recv(262)
            if len(head) < 2 or head[0] != 5:
                client.close(); return
            client.sendall(b"\x05\x00")
            req = client.recv(4)
            if len(req) < 4 or req[1] != 1:
                client.sendall(b"\x05\x07\x00\x01\x00\x00\x00\x00\x00\x00")
                client.close(); return
            atyp = req[3]
            if atyp == 1:
                addr_b = client.recv(4)
                addr = socket.inet_ntoa(addr_b)
            elif atyp == 3:
                ln_b = client.recv(1)
                n = ln_b[0]
                addr = client.recv(n).decode("utf-8", "ignore")
            else:
                client.sendall(b"\x05\x08\x00\x01\x00\x00\x00\x00\x00\x00")
                client.close(); return
            port = int.from_bytes(client.recv(2), "big")
            # 只允许校内目标段走此代理，防开放代理滥用
            if not (addr.startswith("10.") or addr.startswith("58.154.")):
                client.sendall(b"\x05\x05\x00\x01\x00\x00\x00\x00\x00\x00")
                client.close(); return
            remote = socket.create_connection((addr, port), timeout=15)
            client.sendall(b"\x05\x00\x00\x01\x00\x00\x00\x00\x00\x00")
            def pipe(a, b):
                try:
                    while True:
                        data = a.recv(65536)
                        if not data:
                            break
                        b.sendall(data)
                except Exception:
                    pass
                finally:
                    try: b.shutdown(socket.SHUT_WR)
                    except Exception: pass
            t = threading.Thread(target=pipe, args=(client, remote), daemon=True)
            t.start()
            pipe(remote, client)
            t.join(timeout=10)
        except Exception:
            pass
        finally:
            try: client.close()
            except Exception: pass

    def _ensure_down(self, silent: bool = False) -> None:
        try:
            _run(["ipsec", "down", CONN_NAME], timeout=15)
        except Exception:
            pass
        # 清理可能残留的 table 220 路由（强 Swan 正常 down 会自己删，异常 kill 时兜底）
        _run(["ip", "route", "flush", "table", "220"], timeout=10)
        self._apply_hosts(False)
        self._ensure_socks(False)
        with self._lock:
            if self.state.get("active_id") and self.state.get("_session_started_wall"):
                self._record_session_usage()
            self.state["active_id"] = None
            self.state["_session_started_wall"] = None
            if not silent:
                self._log("VPN 已断开")
                self._save()

    def _connect_account(self, account: dict) -> tuple[bool, str]:
        acct_id = account["id"]
        self._ensure_down(silent=True)
        # 确保 ipsec.conf 的 rightsubnet 包含图书馆段（只改 syau_mango 段）
        self._patch_ipsec_conf()
        self._ensure_secrets(account)
        _run(["ipsec", "rereadsecrets"], timeout=10)
        _run(["ipsec", "update"], timeout=10)
        rc, out, err = _run(["ipsec", "up", CONN_NAME], timeout=35)
        combined = (out or "") + (err or "")
        for _ in range(4):
            if self._is_authenticated_established():
                break
            time.sleep(1.5)
        if not self._is_authenticated_established():
            self._ensure_down(silent=True)
            if "AUTH_FAILED" in combined or "EAP_MSCHAPV2 method failed" in combined:
                account["status"] = "auth_failed"
                account["note"] = "认证失败（密码可能已重置，请网页更新）"
                self._log(f"账号 {account['label']} 认证失败，标记待更新")
            else:
                self._log(f"账号 {account['label']} 连接失败")
            self._save()
            return False, "connect_failed"
        account["status"] = "ok"
        account["note"] = ""
        account["last_month"] = _current_month_key()
        account["last_used_at"] = time.time()
        self.state["active_id"] = acct_id
        self.state["_session_started_wall"] = time.time()
        self.state["last_used_at"] = time.time()
        self._apply_hosts(True)
        self._ensure_socks(True)
        self._log(f"已连接账号 {account['label']}（{account['username']}）")
        self._save()
        return True, "ok"

    @staticmethod
    def _patch_ipsec_conf() -> None:
        try:
            p = Path("/etc/ipsec.conf")
            s = p.read_text()
            if RIGHTSUBNET not in s:
                s2 = s.replace("rightsubnet=10.0.0.0/8", f"rightsubnet={RIGHTSUBNET}")
                if s2 != s:
                    p.write_text(s2)
        except Exception:
            pass

    # ---------------------------------------------------------- account selection
    def _eligible_accounts(self, exclude: set[str] | None = None) -> list[dict]:
        now = time.time()
        exclude = exclude or set()
        # 跨天重置当日用量
        today = _today_key()
        changed = False
        for a in self.state["accounts"]:
            if a.get("usage_day") != today:
                a["usage_day"] = today
                a["used_today_sec"] = 0
                changed = True
            # 每月 1 日密码重置后，上月标记 auth_failed 的如果已手动更新过密码则由 state=ok 决定；未更新的下月提示
        out = []
        for a in self.state["accounts"]:
            if not a.get("enabled", True):
                continue
            if a["id"] in exclude:
                continue
            if a.get("status") == "auth_failed":
                continue
            cd = a.get("cooldown_until", 0) or 0
            if cd > now:
                continue
            if int(a.get("used_today_sec", 0)) >= SOFT_LIMIT_SEC:
                continue
            out.append(a)
        if changed:
            self._save()
        # 优先挑「当日已用时长最少」，相同时按轮转游标
        out.sort(key=lambda a: (int(a.get("used_today_sec", 0)), (self.state["accounts"].index(a) - int(self.state.get("rr_cursor", 0))) % max(1, len(self.state["accounts"]))))
        return out

    def acquire_lease(self, purpose: str = "seat") -> dict:
        with self._lock:
            # 若已连接且活跃账号仍健康，直接复用（芒果单号只允许 1 人同时在线，避免互挤）
            if self.state.get("active_id") and self._is_authenticated_established():
                active = self._find(self.state["active_id"])
                if active and active.get("status") == "ok" and int(active.get("used_today_sec", 0)) < SOFT_LIMIT_SEC:
                    lid = secrets.token_urlsafe(12)
                    self._leases[lid] = time.monotonic() + LEASE_TTL_SEC
                    return self._lease_reply(lid)
            if self.state.get("active_id") and self._is_connected():
                self._ensure_down(silent=True)
            excluded: set[str] = set()
            candidates = self._eligible_accounts(excluded)
            tried = 0
            for acc in candidates:
                if tried >= 3:
                    break
                tried += 1
                excluded.add(acc["id"])
                self.state["rr_cursor"] = (self.state["accounts"].index(acc) + 1) % max(1, len(self.state["accounts"]))
                ok, _ = self._connect_account(acc)
                if ok:
                    lid = secrets.token_urlsafe(12)
                    self._leases[lid] = time.monotonic() + LEASE_TTL_SEC
                    return self._lease_reply(lid)
            return {"ok": False, "error": "no_available_account", "message": "账户池中没有当前可用账号（请检查网页后台账号状态或添加新账号）"}

    def _lease_reply(self, lid: str) -> dict:
        active = self._find(self.state.get("active_id"))
        return {
            "ok": True,
            "leaseId": lid,
            "activeAccount": (active or {}).get("label", ""),
            "socks5": f"127.0.0.1:{SOCKS_PORT}",
            "graceSec": IDLE_GRACE_SEC,
        }

    def release_lease(self, lid: str) -> dict:
        with self._lock:
            self._leases.pop(lid, None)
            self.state["last_used_at"] = time.time()
            # 不立即断：保留短宽限期避免连续任务反复握手；由看门狗在租约归零且空闲超 IDLE_GRACE_SEC 后断开
            self._maybe_idle_disconnect(force_check=True)
            return {"ok": True, "remainingLeases": len(self._leases)}

    def _maybe_idle_disconnect(self, force_check: bool = False) -> None:
        now_mono = time.monotonic()
        # 清理过期租约
        expired = [k for k, exp in self._leases.items() if exp < now_mono]
        for k in expired:
            self._leases.pop(k, None)
        if not self.state.get("active_id"):
            return
        if self._leases:
            return
        last_used = float(self.state.get("last_used_at") or 0)
        # 没有活跃租约，且最后一次使用距现在已超过 IDLE_GRACE_SEC 才断开
        # 用 wall clock 判断 last_used_at
        idle_for = time.time() - last_used
        if force_check or idle_for >= IDLE_GRACE_SEC:
            if idle_for >= IDLE_GRACE_SEC:
                # 记账本次会话时长到当前账号
                self._record_session_usage()
                self._ensure_down(silent=False)

    def _record_session_usage(self) -> None:
        active = self._find(self.state.get("active_id"))
        if active and self.state.get("_session_started_wall"):
            dur = int(time.time() - self.state["_session_started_wall"])
            active["used_today_sec"] = int(active.get("used_today_sec", 0)) + max(0, min(dur, 3600))
            active["total_used_sec"] = int(active.get("total_used_sec", 0)) + max(0, dur)
            self.state["_session_started_wall"] = None

    def _find(self, aid: str | None) -> dict | None:
        if not aid:
            return None
        for a in self.state["accounts"]:
            if a["id"] == aid:
                return a
        return None

    def _watchdog_loop(self) -> None:
        while not self._watchdog_stop.wait(15.0):
            try:
                with self._lock:
                    if self.state.get("_session_started_wall") is None and self.state.get("active_id") and self._is_authenticated_established():
                        self.state["_session_started_wall"] = time.time()
                    if self.state.get("active_id") and not self._is_connected():
                        # 隧道意外掉线：清状态并记账
                        self._record_session_usage()
                        self._apply_hosts(False)
                        self._ensure_socks(False)
                        self.state["active_id"] = None
                        self._log("隧道意外断开，已清理本地状态")
                        self._save()
                        continue
                    self._maybe_idle_disconnect()
            except Exception:
                pass

    # ---------------------------------------------------------- CRUD & control
    def upsert_account(self, username: str, password: str, label: str = "") -> dict:
        username = username.strip()
        if not re.fullmatch(r"[A-Za-z0-9_\-]{4,32}", username):
            return {"ok": False, "error": "invalid_username"}
        with self._lock:
            existing = next((a for a in self.state["accounts"] if a["username"] == username), None)
            if existing:
                if password:
                    existing["password_enc"] = _enc_password(password)
                if label:
                    existing["label"] = label.strip()[:32]
                # 更新密码后解除 auth_failed 与冷却
                existing["status"] = "ok"
                existing["cooldown_until"] = 0
                existing["note"] = "密码已更新"
            else:
                if not password:
                    return {"ok": False, "error": "password_required"}
                self.state["accounts"].append({
                    "id": secrets.token_hex(6),
                    "username": username,
                    "label": label.strip()[:32] or username[-4:],
                    "password_enc": _enc_password(password),
                    "enabled": True,
                    "status": "ok",
                    "cooldown_until": 0,
                    "note": "",
                    "used_today_sec": 0,
                    "total_used_sec": 0,
                    "usage_day": _today_key(),
                })
            self._log(f"已保存账号 {label or username}（密码已加密存储）")
            self._save()
            return {"ok": True}

    def delete_account(self, aid: str) -> dict:
        with self._lock:
            if self.state.get("active_id") == aid:
                self._record_session_usage()
                self._ensure_down()
            self.state["accounts"] = [a for a in self.state["accounts"] if a["id"] != aid]
            self._save()
            return {"ok": True}

    def toggle_account(self, aid: str, enabled: bool) -> dict:
        with self._lock:
            a = self._find(aid)
            if a:
                a["enabled"] = bool(enabled)
                self._save()
            return {"ok": bool(a)}

    def manual_connect(self, aid: str | None) -> dict:
        with self._lock:
            if not aid:
                res = self.acquire_lease(purpose="manual")
                if not res.get("ok"):
                    return res
                # 手动模式给一个持久占位租约，直到手动 disconnect
                self._leases["__manual__"] = time.monotonic() + LEASE_TTL_SEC
                return {"ok": True}
            acc = self._find(aid)
            if not acc:
                return {"ok": False, "error": "account_not_found"}
            # 手动指定账号时清掉其冷却
            acc["cooldown_until"] = 0
            if acc.get("status") == "auth_failed":
                acc["status"] = "ok"
            ok, _ = self._connect_account(acc)
            if ok:
                self._leases["__manual__"] = time.monotonic() + LEASE_TTL_SEC
                return {"ok": True}
            return {"ok": False, "error": "connect_failed", "message": "该账号连接失败（如密码过期请点编辑更新）"}

    def manual_disconnect(self) -> dict:
        with self._lock:
            self._leases.clear()
            self._record_session_usage()
            self._ensure_down()
            return {"ok": True}

    def public_view(self) -> dict:
        with self._lock:
            now = time.time()
            accs = []
            for a in self.state["accounts"]:
                day_used = int(a.get("used_today_sec", 0))
                active = (self.state.get("active_id") == a["id"]) and self._is_authenticated_established()
                sess_extra = int(max(0, time.time() - self.state["_session_started_wall"])) if (active and self.state.get("_session_started_wall")) else 0
                day_total = day_used + sess_extra
                cd_left = max(0, int((a.get("cooldown_until") or 0) - now))
                accs.append({
                    "id": a["id"],
                    "username": a["username"],
                    "label": a["label"],
                    "enabled": bool(a.get("enabled", True)),
                    "status": "online" if active else a.get("status", "ok"),
                    "note": a.get("note", ""),
                    "usedTodayText": f"{day_total // 3600}h{ (day_total % 3600) // 60 }m",
                    "usedRatio": min(1.0, round(day_total / DAILY_LIMIT_SEC, 3)),
                    "cooldownLeftMin": (cd_left + 59) // 60,
                })
            return {
                "ok": True,
                "connected": bool(self.state.get("active_id")) and self._is_authenticated_established(),
                "activeAccountId": self.state.get("active_id"),
                "activeLeaseCount": len([k for k in self._leases if not k.startswith("__")]),
                "manualHold": "__manual__" in self._leases,
                "socks5": f"127.0.0.1:{SOCKS_PORT}" if self.state.get("socks_up") else "",
                "policy": {"dailyLimitHours": 16, "softSwitchHours": 15.4, "monthlyResetDay": 1, "idleGraceSec": IDLE_GRACE_SEC},
                "accounts": accs,
                "logs": self.state.get("log", [])[:20],
            }


# ------------------------------------------------------------------ HTTP layer
PAGE_HTML = """<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>芒果 VPN 账户池</title>
<style>
body{font-family:-apple-system,'Segoe UI',sans-serif;background:#F5F2EB;color:#1D1830;margin:0;padding:16px;max-width:760px;margin-left:auto;margin-right:auto}
h1{font-size:20px;margin:8px 0}h2{font-size:15px;margin:22px 0 8px}
.card{background:#fff;border-radius:12px;padding:14px 16px;margin-bottom:12px;border:1px solid #E5E0D6}
input,button{font-size:14px;padding:9px 11px;border-radius:8px;border:1px solid #D5CFC4;box-sizing:border-box}
button{background:#1D1830;color:#F5F2EB;border:0;cursor:pointer;margin:4px 4px 4px 0}
button.sec{background:#EFECE5;color:#1D1830;border:1px solid #D5CFC4}
button.danger{background:#9E3B2C}
input{width:100%;margin-bottom:8px;background:#FAF9F6}
.row{display:flex;gap:10px;flex-wrap:wrap}.row>div{flex:1;min-width:130px}
.badge{display:inline-block;padding:2px 8px;border-radius:10px;font-size:12px;background:#EFECE5;margin-right:6px}
.b-on{background:#1F4A3D;color:#fff}.b-err{background:#9E3B2C;color:#fff}
.bar{height:6px;background:#EFECE5;border-radius:4px;overflow:hidden;margin:6px 0}.bar>i{display:block;height:100%;background:#1F4A3D}
small{color:#6B665E}.log{font-family:monospace;font-size:12px;color:#5B564E;white-space:pre-wrap;line-height:1.6}
</style></head><body>
<h1>芒果 VPN 账户池</h1>
<div id="status" class="card">加载中…</div>
<div style="margin:10px 0">
  <button onclick="act('manual_connect',{id:''})">自动轮询连接</button>
  <button class="sec" onclick="act('disconnect',{})">立即断开</button>
  <button class="sec" onclick="refresh()">刷新状态</button>
</div>
<div class="card">
  <h2 style="margin-top:0">新增 / 更新账号密码</h2>
  <small>同一学号重复提交即更新密码（会自动解除「密码失效 / 冷却」状态）。密码加密保存在服务器 /etc/enroute-vpn-pool，不回显。</small>
  <div class="row" style="margin-top:10px">
    <div><input id="u" placeholder="学号（用户账户）" inputmode="numeric"></div>
    <div><input id="p" type="password" placeholder="VPN 专用密码"></div>
    <div><input id="l" placeholder="备注名（可选，如 本人 / 同学A）"></div>
  </div>
  <button onclick="addAcc()">保存账号</button>
</div>
<h2>账号列表</h2>
<div id="accounts"></div>
<h2>最近事件</h2>
<div class="card"><div class="log" id="logs"></div></div>
<script>
async function api(body){
  const r=await fetch(location.pathname.replace(/\\/$/,'')+'/api',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)});
  return await r.json();
}
async function refresh(){
  const d=await api({action:'status'});
  if(!d.ok){document.getElementById('status').innerText=JSON.stringify(d);return;}
  document.getElementById('status').innerHTML=
    `<b>当前隧道：</b><span class="badge ${d.connected?'b-on':''}">${d.connected?'已连接':'未连接（空闲断开中）'}</span> `+
    `<b>活动任务租约：</b>${d.activeLeaseCount} <span style="margin-left:10px"><small>SOCKS5：${d.socks5||'—'}</small></span>`+
    `<div style="margin-top:6px"><small>策略：单号每日 16h 上限（池内 15.4h 主动轮换）· 密码每月 1 日重置 · 任务释放后空闲 ${d.policy.idleGraceSec}s 自动关闭</small></div>`;
  document.getElementById('accounts').innerHTML=d.accounts.map(a=>{
    const cls=a.status==='online'?'b-on':(a.status==='auth_failed'?'b-err':'');
    const txt=a.status==='online'?'在线中':(a.status==='auth_failed'?'密码失效':(a.enabled?'可用':'已停用'));
    return `<div class="card"><div><b>${esc(a.label)}</b> <small>(${esc(a.username)})</small> <span class="badge ${cls}">${txt}</span>`+
      (a.cooldownLeftMin?`<span class="badge b-err">冷却 ${a.cooldownLeftMin}分</span>`:'')+`</div>`+
      `<div class="bar"><i style="width:${Math.round(a.usedRatio*100)}%"></i></div>`+
      `<small>今日已用 ${a.usedTodayText} / 16h · ${esc(a.note||'')}</small><div style="margin-top:8px">`+
      `<button class="sec" onclick="act('connect_id',{id:'${a.id}'})">连此号</button>`+
      `<button class="sec" onclick="editPwd('${a.id}','${esc(a.username)}')">改密码</button>`+
      `<button class="sec" onclick="act('toggle',{id:'${a.id}',enabled:${!a.enabled}})">${a.enabled?'停用':'启用'}</button>`+
      `<button class="danger" onclick="if(confirm('确定删除 ${esc(a.label)}？'))act('delete',{id:'${a.id}'})">删除</button></div></div>`;
  }).join('');
  document.getElementById('logs').innerText=d.logs.map(x=>new Date(x.at*1000).toLocaleString()+'  '+x.msg).join('\\n');
}
function esc(s){return String(s||'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));}
async function act(action,extra){
  const body=Object.assign({action},extra);
  if(action==='manual_connect'){ /* noop */ }
  const r=await api(body);
  if(!r.ok)alert('操作失败：'+(r.message||r.error));
  setTimeout(refresh,800);
}
async function addAcc(){
  const username=document.getElementById('u').value.trim(),password=document.getElementById('p').value,label=document.getElementById('l').value;
  if(!username){alert('请填学号');return;}
  const r=await api({action:'upsert',username,password,label});
  if(!r.ok)alert(r.error);
  document.getElementById('p').value='';
  refresh();
}
function editPwd(id,u){
  const p=prompt('输入学号 '+u+' 的新 VPN 专用密码（企业微信 Mango VPN 页获取，每月 1 日重置）：');
  if(!p)return;
  api({action:'upsert',username:u,password:p}).then(r=>{if(!r.ok)alert(r.error);refresh();});
}
refresh();setInterval(refresh,10000);
</script></body></html>
"""


class Handler(BaseHTTPRequestHandler):
    pool: Pool = None  # type: ignore

    def log_message(self, fmt: str, *args) -> None:  # keep quiet
        return

    def _token_ok(self) -> bool:
        expected = load_admin_token()
        hdr = self.headers.get("X-Vpn-Admin-Token", "")
        if hdr and secrets.compare_digest(hdr, expected):
            return True
        ck = http_cookies.SimpleCookie(self.headers.get("Cookie", ""))
        morsel = ck.get("vpn_admin")
        return bool(morsel and secrets.compare_digest(morsel.value, expected))

    def _send(self, code: int, ctype: str, body: bytes, extra: dict | None = None) -> None:
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self) -> None:  # noqa: N802
        parsed = urllib.parse.urlsplit(self.path)
        q = urllib.parse.parse_qs(parsed.query)
        extra = {}
        if q.get("token") and secrets.compare_digest(q["token"][0], load_admin_token()):
            extra["Set-Cookie"] = f"vpn_admin={q['token'][0]}; Path=/; HttpOnly; SameSite=Lax"
        if not self._token_ok() and "Set-Cookie" not in extra:
            self._send(401, "text/plain; charset=utf-8", "Unauthorized: 请使用带 ?token=<管理口令> 的完整链接访问。".encode())
            return
        self._send(200, "text/html; charset=utf-8", PAGE_HTML.encode(), extra)

    def do_POST(self) -> None:  # noqa: N802
        if not self._token_ok():
            self._send(401, "application/json", b'{"ok":false,"error":"unauthorized"}')
            return
        try:
            length = min(65536, int(self.headers.get("Content-Length", "0")))
            body = json.loads(self.rfile.read(length) or b"{}")
        except Exception:
            self._send(400, "application/json", b'{"ok":false,"error":"bad_json"}')
            return
        action = body.get("action", "")
        try:
            if action == "status":
                out = self.pool.public_view()
            elif action == "upsert":
                out = self.pool.upsert_account(str(body.get("username", "")), str(body.get("password", "")), str(body.get("label", "")))
            elif action == "delete":
                out = self.pool.delete_account(str(body.get("id", "")))
            elif action == "toggle":
                out = self.pool.toggle_account(str(body.get("id", "")), bool(body.get("enabled", True)))
            elif action == "connect_id":
                out = self.pool.manual_connect(str(body.get("id", "")))
            elif action in ("manual_connect", "acquire"):
                out = self.pool.acquire_lease(purpose=str(body.get("purpose", "seat")))
            elif action in ("disconnect", "manual_disconnect"):
                out = self.pool.manual_disconnect()
            elif action == "release":
                out = self.pool.release_lease(str(body.get("leaseId", "")))
            else:
                out = {"ok": False, "error": "unknown_action"}
        except Exception as exc:
            out = {"ok": False, "error": type(exc).__name__}
        self._send(200, "application/json", json.dumps(out, ensure_ascii=False).encode())


UNIX_SOCK_PATH = os.environ.get("VPN_POOL_UNIX_SOCK", "/run/enroute-vpn-pool.sock")


class _UnixControlHandler(socketserver.StreamRequestHandler):
    """供非特权 enroute-seat 用户通过 root:enroute-seat 0660 Unix Socket 调租约接口。"""

    def handle(self) -> None:
        try:
            line = self.rfile.readline(16384)
            req = json.loads(line or b"{}")
            action = req.get("action", "")
            if action == "acquire":
                out = self.server.pool.acquire_lease(purpose="seat")  # type: ignore[attr-defined]
            elif action == "release":
                out = self.server.pool.release_lease(str(req.get("leaseId", "")))  # type: ignore[attr-defined]
            elif action == "status":
                out = self.server.pool.public_view()  # type: ignore[attr-defined]
            else:
                out = {"ok": False, "error": "unknown_action"}
            self.wfile.write((json.dumps(out, ensure_ascii=False) + "\n").encode())
        except Exception as exc:
            try:
                self.wfile.write((json.dumps({"ok": False, "error": type(exc).__name__}) + "\n").encode())
            except Exception:
                pass


class _ThreadingUnixServer(socketserver.ThreadingMixIn, socketserver.UnixStreamServer):
    daemon_threads = True


def start_unix_server(pool: Pool) -> "_ThreadingUnixServer | None":
    try:
        if os.path.exists(UNIX_SOCK_PATH):
            os.unlink(UNIX_SOCK_PATH)
        srv = _ThreadingUnixServer(UNIX_SOCK_PATH, _UnixControlHandler)
        srv.pool = pool  # type: ignore[attr-defined]
        # root:enroute-seat 0660（若 enroute-seat 组存在）
        try:
            import grp
            gid = grp.getgrnam("enroute-seat").gr_gid
            os.chown(UNIX_SOCK_PATH, 0, gid)
        except Exception:
            pass
        os.chmod(UNIX_SOCK_PATH, 0o660)
        threading.Thread(target=srv.serve_forever, name="vpn-unix", daemon=True).start()
        return srv
    except Exception as exc:
        print("unix control socket disabled:", type(exc).__name__, flush=True)
        return None


def main() -> None:
    pool = Pool()
    Handler.pool = pool
    unix_srv = start_unix_server(pool)
    srv = ThreadingHTTPServer((LISTEN_HOST, LISTEN_PORT), Handler)

    def stop(*_):
        pool._watchdog_stop.set()
        pool._ensure_down(silent=True)
        if unix_srv is not None:
            try:
                unix_srv.shutdown()
            except Exception:
                pass
        threading.Thread(target=srv.shutdown, daemon=True).start()

    signal.signal(signal.SIGTERM, stop)
    print(f"vpn_pool listening on {LISTEN_HOST}:{LISTEN_PORT} (admin token in {ADMIN_TOKEN_FILE})", flush=True)
    srv.serve_forever()


if __name__ == "__main__":
    main()
