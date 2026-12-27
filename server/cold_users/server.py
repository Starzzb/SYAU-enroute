#!/usr/bin/env python3
"""冷文件用户系统 · 本机汇聚与管理员查询服务（仅监听 127.0.0.1:7875，不经公网直连）。

接口：
  POST /cold/local/event    内部服务调用（地图 Bun / 抢座 Python），{kind, sid?, label?, ...}
  POST /cold/local/label    内部调用：{sid} → {uid, label}
  GET  /cold/admin/users?key=<ADMIN_KEY>          管理员：全部用户档案索引（需 X-Admin-Key）
  GET  /cold/admin/users/<uid>?key=<ADMIN_KEY>    管理员：单个用户完整档案（含解密学号，需 X-Admin-Key）

管理员鉴权：必须同时满足「请求头 X-Admin-Key == CMAP_ADMIN_KEY」。公网想访问只能走 nginx 挂了管理钥匙校验的入口，
这里仍再校验一次，双保险。普通用户没有任何接口能读用户档案。
"""

from __future__ import annotations

import base64
import json
import os
import sys
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import cold_user_store as store  # noqa: E402


def _load_admin_key() -> str:
    k = os.environ.get("CMAP_ADMIN_KEY", "").strip()
    if k:
        return k
    for envp in ("/opt/cold-users/env", "/opt/campusmap/api/env"):
        p = Path(envp)
        if p.exists():
            for line in p.read_text(encoding="utf-8").splitlines():
                if line.startswith("CMAP_ADMIN_KEY="):
                    return line.split("=", 1)[1].strip()
    return ""


ADMIN_KEY = _load_admin_key()
PORT = int(os.environ.get("COLD_USERS_PORT", "7875"))
PRIVATE_KEY_PATH = os.environ.get("CMAP_ID_PRIVATE_KEY", "/opt/cold-users/map_private.pem")

_pk_cache = None


def _private_key():
    global _pk_cache
    if _pk_cache is None:
        from cryptography.hazmat.primitives.serialization import load_pem_private_key
        _pk_cache = load_pem_private_key(Path(PRIVATE_KEY_PATH).read_bytes(), password=None)
    return _pk_cache


def open_envelope(env: dict, expected_purpose: str) -> tuple[str, int]:
    """解开客户端 MapIdentityCrypto.seal 信封，返回 (学号 sid, 代次 epoch)。"""
    from cryptography.hazmat.primitives import hashes
    from cryptography.hazmat.primitives.asymmetric import padding
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM

    if not isinstance(env, dict) or int(env.get("v", 0)) != 1:
        raise ValueError("bad_envelope")
    p = str(env.get("p") or "")
    if p != expected_purpose:
        raise ValueError("bad_envelope")
    nonce_hex = str(env.get("n") or "")
    ek = base64.b64decode(str(env.get("ek") or ""))
    iv = base64.b64decode(str(env.get("iv") or ""))
    ct_all = base64.b64decode(str(env.get("ct") or ""))
    cek = _private_key().decrypt(
        ek,
        padding.OAEP(mgf=padding.MGF1(algorithm=hashes.SHA256()), algorithm=hashes.SHA256(), label=None),
    )
    aad = f"enroute-map-v1:{p}:{nonce_hex}".encode("utf-8")
    pt = AESGCM(cek).decrypt(iv, ct_all, aad)
    inner = json.loads(pt.decode("utf-8"))
    if str(inner.get("p") or "") != p:
        raise ValueError("bad_envelope")
    ts = float(inner.get("ts") or 0)
    if abs(time.time() * 1000 - ts) > 7 * 24 * 3600 * 1000:
        raise ValueError("bad_envelope")
    sid = str(inner.get("sid") or "").strip()
    if not sid or len(sid) > 32:
        raise ValueError("bad_envelope")
    ep = int(inner.get("ep") or 1)
    return sid, max(1, min(1000000, ep))


def _label_for(sid: str, epoch: int = 1) -> str:
    sec = _default_label_secret() or "cold-label"
    key = sid if epoch <= 1 else f"{sid}#ep{epoch}"
    return store.label_of(key, sec)


class Handler(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        pass  # 不把路径里的学号/查询串打进日志

    def _json(self, code: int, obj) -> None:
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _body(self) -> dict:
        n = int(self.headers.get("Content-Length") or 0)
        if n <= 0 or n > 262144:
            return {}
        raw = self.rfile.read(n)
        return json.loads(raw.decode("utf-8"))

    def _check_admin(self) -> bool:
        key = (self.headers.get("X-Admin-Key") or "").strip()
        if not ADMIN_KEY or key != ADMIN_KEY:
            self._json(403, {"error": "forbidden"})
            return False
        return True

    def do_GET(self):
        path = self.path.split("?", 1)[0]
        if path == "/cold/health":
            return self._json(200, {"ok": True})
        if path == "/cold/admin/users":
            if not self._check_admin():
                return
            return self._json(200, store.admin_list_users())
        if path.startswith("/cold/admin/users/"):
            if not self._check_admin():
                return
            uid = path.rsplit("/", 1)[-1].strip()
            if not uid.isalnum() or len(uid) > 32:
                return self._json(400, {"error": "bad_uid"})
            u = store.admin_user_detail(uid)
            if not u:
                return self._json(404, {"error": "not_found"})
            return self._json(200, u)
        return self._json(404, {"error": "not_found"})

    def do_POST(self):
        path = self.path.split("?", 1)[0]
        try:
            o = self._body()
        except Exception:
            return self._json(400, {"error": "bad_json"})
        if path == "/cold/local/event":
            kind = str(o.get("kind") or "")
            if kind not in ("map_patch", "seat_job", "telemetry_stat"):
                return self._json(400, {"error": "bad_kind"})
            store.record_event(o)
            return self._json(200, {"ok": True})
        if path == "/cold/local/seat-event":
            # 抢座通道：学号在内存里用完即弃，只把 uid 与计数推入冷文件（密码/token 绝不收）
            sid = str(o.get("sid") or "").strip()
            if not sid:
                return self._json(200, {"ok": True, "linked": False})
            ev = dict(o)
            ev["kind"] = "seat_job"
            store.record_event(ev)
            return self._json(200, {"ok": True, "linked": True})
        if path == "/cold/local/link-device":
            uid = str(o.get("uid") or "").strip()
            ih = str(o.get("i") or "").strip()
            store.link_device_to_uid(ih, uid)
            return self._json(200, {"ok": True})
        if path == "/cold/local/resolve-device":
            uid = store.uid_for_device_hash(str(o.get("i") or ""))
            return self._json(200, {"uid": uid})
        if path == "/cold/local/telemetry-rollup":
            # 遥测批量静默归并：{i, count, counts:{...}, day} → 查设备对应的 uid 写入该用户冷文件
            ih = str(o.get("i") or "").strip()
            uid = store.uid_for_device_hash(ih)
            if uid:
                store.record_event({
                    "kind": "telemetry_stat",
                    "uid": uid,
                    "count": int(o.get("count") or 0),
                    "counts": o.get("counts") or {},
                    "day": str(o.get("day") or "")[:10],
                })
            return self._json(200, {"ok": True, "linked": bool(uid)})
        if path == "/cold/local/label":
            sid = str(o.get("sid") or "").strip()
            ep = int(o.get("epoch") or 1)
            uid = store.uid_of(sid if ep <= 1 else f"{sid}#ep{ep}")
            return self._json(200, {"uid": uid, "label": _label_for(sid, ep)})
        if path == "/cold/local/decode-envelope":
            try:
                sid, ep = open_envelope(o.get("env"), str(o.get("purpose") or "map_contribute"))
            except Exception:
                return self._json(400, {"error": "bad_envelope"})
            uid = store.uid_of(sid if ep <= 1 else f"{sid}#ep{ep}")
            return self._json(200, {"sid": sid, "epoch": ep, "label": _label_for(sid, ep), "uid": uid})
        if path == "/cold/local/ingest-telemetry":
            # 遥测静默绑定：解出学号与代次 → uid → 建立 i→uid 映射并把本批计数记进该用户档案
            try:
                env_b64 = str(o.get("env_b64") or "")
                env_json = json.loads(base64.b64decode(env_b64).decode("utf-8"))
                sid, ep = open_envelope(env_json, "map_contribute")
            except Exception:
                return self._json(200, {"ok": False, "linked": False})
            uid = store.uid_of(sid if ep <= 1 else f"{sid}#ep{ep}")
            label = _label_for(sid, ep)
            # 为没有 sid_enc 的纯遥测用户建档：补一份加密学号进用户档案
            items = o.get("items") or []
            u = store._load_user(uid)
            u["sid_enc"] = store.seal_text(sid)
            u["label"] = label
            store._save_json_atomic(store.USERS_DIR / f"{uid}.json", u)
            for it in items[:10]:
                ih = str(it.get("i") or "").strip()
                if ih:
                    store.link_device_to_uid(ih, uid)
                if ih and store.uid_for_device_hash(ih):
                    store.record_event({
                        "kind": "telemetry_stat",
                        "uid": uid,
                        "count": int(it.get("count") or 0),
                        "counts": it.get("counts") or {},
                        "day": str(it.get("day") or "")[:10],
                    })
            return self._json(200, {"ok": True, "linked": True})
        return self._json(404, {"error": "not_found"})


def _default_label_secret() -> str:
    envp = Path("/opt/campusmap/api/env")
    if envp.exists():
        for line in envp.read_text(encoding="utf-8").splitlines():
            if line.startswith("CMAP_SECRET="):
                return line.split("=", 1)[1].strip()
    return ""


if __name__ == "__main__":
    store.ensure_dirs()
    srv = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
    print(f"[ready] cold-users on 127.0.0.1:{PORT}", flush=True)
    srv.serve_forever()
