#!/usr/bin/env python3
"""简易冷文件用户系统（Cold-File User Store，2026-12-26 主人拍板）。

不建数据库、不引第三方依赖，所有上传系统在服务器上汇聚到同一个目录 `/var/lib/cold-users/`：
  inbox.jsonl        # 各服务追加写入的事件流（O_APPEND 原子追加，多进程互不抢锁）
  cursor.json        # inbox 已消费字节偏移
  index.json         # 用户档案索引摘要（管理列表秒开）
  users/<uid>.json   # 唯一用户档案（uid = SHA-256(学号)[:24]，学号加密存为 sid_enc）
  devices.json       # 匿名设备冷文件（来自遥测 installId 哈希，无学号）

学号唯一键：uid = sha256("enroute-cold-user-v1:" + sid.strip())[:24]。
密码、token、cookie 绝不落冷文件（写文件前白名单清洗）。
权限：只有持有服务器管理钥匙的管理员接口能读完整档案（可解出学号）；公网与普通用户拿不到。
"""

from __future__ import annotations

import base64
import hashlib
import hmac
import json
import os
import threading
from datetime import datetime, timezone, timedelta
from pathlib import Path
from typing import Any, Mapping

DATA_DIR = Path(os.environ.get("COLD_USERS_DIR", "/var/lib/cold-users"))
INBOX = DATA_DIR / "inbox.jsonl"
CURSOR_FILE = DATA_DIR / "cursor.json"
INDEX_FILE = DATA_DIR / "index.json"
USERS_DIR = DATA_DIR / "users"
DEVICE_MAP_FILE = DATA_DIR / "device_map.json"  # 遥测安装哈希 i → uid（用于遥测静默归类到用户）

BANNED_KEYS = {
    "password", "pass", "pwd", "token", "secret", "cookie", "cookies", "relogin",
    "authorization", "sessdata", "jsessionid", "ticket", "lt", "execution",
}

_lock = threading.RLock()
CST = timezone(timedelta(hours=8))


def now_iso() -> str:
    return datetime.now(CST).strftime("%Y-%m-%dT%H:%M:%S+08:00")


def ensure_dirs() -> None:
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    USERS_DIR.mkdir(parents=True, exist_ok=True)


def uid_of(sid: str) -> str:
    return hashlib.sha256(("enroute-cold-user-v1:" + (sid or "").strip()).encode("utf-8")).hexdigest()[:24]


def label_of(sid: str, label_secret: str) -> str:
    clean = (sid or "").strip()
    if not clean:
        return "#anon"
    mac = hmac.new(label_secret.encode("utf-8"), ("label|" + clean).encode("utf-8"), hashlib.sha256).hexdigest()
    return "#" + mac[:10]


def _strip_banned(obj: Any) -> Any:
    if isinstance(obj, dict):
        return {k: _strip_banned(v) for k, v in obj.items() if k.lower() not in BANNED_KEYS}
    if isinstance(obj, list):
        return [_strip_banned(x) for x in obj[:50]]
    if isinstance(obj, (str, int, float, bool)) or obj is None:
        return obj
    return str(obj)


def record_event(ev: Mapping[str, Any]) -> None:
    """把一条上传事件追加到 inbox（学号以密文 sid_enc 写入，明文绝不落盘）。"""
    ensure_dirs()
    e = _strip_banned(dict(ev))
    sid = str(e.pop("sid", "") or "").strip()
    ih = str(e.get("install_hash") or "").strip()
    ep = int(e.get("epoch") or 1)
    if sid:
        account_key = sid if ep <= 1 else f"{sid}#ep{ep}"
        e["uid"] = uid_of(account_key)
        e["sid_enc"] = seal_text(sid)
        if ih:
            link_device_to_uid(ih, e["uid"])
    elif not e.get("uid"):
        e.pop("uid", None)
    e["at"] = e.get("at") or now_iso()
    line = json.dumps(e, ensure_ascii=False, separators=(",", ":")) + "\n"
    with _lock:
        with open(INBOX, "a", encoding="utf-8") as f:
            f.write(line)


# 冷文件学号加密：一次性随机 nonce 派生密钥流 + Encrypt-then-MAC（HMAC-SHA256），纯标准库实现
def _cold_secret() -> bytes:
    s = os.environ.get("COLD_FILE_SECRET", "").strip()
    if not s:
        env_path = Path("/opt/campusmap/api/env")
        if env_path.exists():
            for line in env_path.read_text(encoding="utf-8").splitlines():
                if line.startswith("CMAP_SECRET="):
                    s = line.split("=", 1)[1].strip()
                    break
    if not s:
        s = "cold-file-fallback-secret-change-me"
    return hashlib.sha256(s.encode("utf-8")).digest()


def _keystream(key: bytes, nonce: bytes, n: int) -> bytes:
    out = bytearray()
    ctr = 0
    while len(out) < n:
        out.extend(hmac.new(key, nonce + ctr.to_bytes(4, "big"), hashlib.sha256).digest())
        ctr += 1
    return bytes(out[:n])


def seal_text(plain: str) -> str:
    key = _cold_secret()
    nonce = os.urandom(16)
    data = plain.encode("utf-8")
    ct = bytes(a ^ b for a, b in zip(data, _keystream(key, nonce, len(data))))
    tag = hmac.new(key, b"mac:" + nonce + ct, hashlib.sha256).digest()[:16]
    return "cf1:" + base64.b64encode(nonce + tag + ct).decode("ascii")


def open_text(token: str) -> str | None:
    if not token or not token.startswith("cf1:"):
        return None
    try:
        raw = base64.b64decode(token[4:])
        if len(raw) < 32:
            return None
        nonce, tag, ct = raw[:16], raw[16:32], raw[32:]
        key = _cold_secret()
        want = hmac.new(key, b"mac:" + nonce + ct, hashlib.sha256).digest()[:16]
        if not hmac.compare_digest(tag, want):
            return None
        return bytes(a ^ b for a, b in zip(ct, _keystream(key, nonce, len(ct)))).decode("utf-8")
    except Exception:
        return None


def _load_user(uid: str) -> dict:
    p = USERS_DIR / f"{uid}.json"
    if p.exists():
        try:
            return json.loads(p.read_text(encoding="utf-8"))
        except Exception:
            pass
    return {
        "uid": uid, "sid_enc": "", "label": "", "first_seen": "", "last_seen": "",
        "sources": {},
        "map": {"total_patches": 0, "features": {}, "fields": {}, "by_version": {}},
        "seat": {"created_jobs": 0, "cancelled_jobs": 0, "last_room_id": None},
        "models": [], "recent": [],
    }


def link_device_to_uid(install_hash: str, uid: str) -> None:
    """记录「设备 installId 哈希 i → 学号用户 uid」映射，供遥测静默归类。"""
    h = (install_hash or "").strip()
    if len(h) < 8 or not uid:
        return
    with _lock:
        ensure_dirs()
        m = {}
        if DEVICE_MAP_FILE.exists():
            try:
                m = json.loads(DEVICE_MAP_FILE.read_text(encoding="utf-8"))
            except Exception:
                m = {}
        m[h[:32]] = uid
        _save_json_atomic(DEVICE_MAP_FILE, m)


def uid_for_device_hash(install_hash: str) -> str | None:
    h = (install_hash or "").strip()[:32]
    if not h or not DEVICE_MAP_FILE.exists():
        return None
    try:
        m = json.loads(DEVICE_MAP_FILE.read_text(encoding="utf-8"))
        return m.get(h)
    except Exception:
        return None


def _save_json_atomic(path: Path, obj: Any) -> None:
    tmp = path.with_suffix(path.suffix + ".tmp")
    tmp.write_text(json.dumps(obj, ensure_ascii=False, indent=1), encoding="utf-8")
    os.replace(tmp, path)


def _apply_range(offset: int, end_size: int) -> int:
    """只把 [offset, end_size) 这一段未消费的事件重放一次，返回合并涉及的用户数。"""
    u_cache: dict[str, dict] = {}
    with open(INBOX, "rb") as f:
        f.seek(offset)
        data = f.read(max(0, end_size - offset)).decode("utf-8", errors="replace")
    for line in data.splitlines():
        try:
            ev = json.loads(line)
        except Exception:
            continue
        uid = str(ev.get("uid", "")).strip()
        if not uid:
            continue
        u = u_cache.get(uid) or _load_user(uid)
        u_cache[uid] = u
        if ev.get("sid_enc"):
            u["sid_enc"] = ev["sid_enc"]
        if ev.get("label"):
            u["label"] = ev["label"]
        at = str(ev.get("at", now_iso()))
        if not u["first_seen"] or at < u["first_seen"]:
            u["first_seen"] = at
        if at > u["last_seen"]:
            u["last_seen"] = at
        kind = str(ev.get("kind", ""))
        u["sources"][kind] = u["sources"].get(kind, 0) + 1
        model = ev.get("model")
        if model and str(model) not in u["models"]:
            u["models"].append(str(model)[:40])
            u["models"] = u["models"][-8:]
        if kind == "map_patch":
            fid, fld = str(ev.get("fid", "")), str(ev.get("field", ""))
            u["map"]["total_patches"] += 1
            if fid:
                u["map"]["features"][fid] = u["map"]["features"].get(fid, 0) + 1
            if fld:
                u["map"]["fields"][fld] = u["map"]["fields"].get(fld, 0) + 1
            u["recent"].append(f"{at[:16]} 地图 {fid}.{fld}={str(ev.get('value', ''))[:20]}")
        elif kind == "seat_job":
            action = str(ev.get("action", "create"))
            if action == "create":
                u["seat"]["created_jobs"] += 1
            elif action == "cancel":
                u["seat"]["cancelled_jobs"] += 1
            u["seat"]["last_room_id"] = ev.get("room_id") or u["seat"]["last_room_id"]
            u["recent"].append(f"{at[:16]} 抢座{action} room={ev.get('room_id')}")
        elif kind == "telemetry_stat":
            cnt = int(ev.get("count", 0) or 0)
            tel = u.setdefault("telemetry", {"events": 0, "last_day": ""})
            tel["events"] += cnt
            if ev.get("day"):
                tel["last_day"] = str(ev["day"])
            u.setdefault("features_used", {})
            for fname, fcnt in (ev.get("counts") or {}).items():
                u["features_used"][str(fname)[:40]] = u["features_used"].get(str(fname)[:40], 0) + int(fcnt or 0)
        u["recent"] = u["recent"][-30:]
    for uid, u in u_cache.items():
        _save_json_atomic(USERS_DIR / f"{uid}.json", u)
    return len(u_cache)


def consolidate() -> int:
    """把 inbox 里新追加的事件合并进用户冷文件（严格按字节游标推进，绝不重复计数）。"""
    with _lock:
        ensure_dirs()
        if not INBOX.exists():
            return 0
        offset = 0
        if CURSOR_FILE.exists():
            try:
                offset = int(json.loads(CURSOR_FILE.read_text(encoding="utf-8")).get("offset", 0))
            except Exception:
                offset = 0
        size = INBOX.stat().st_size
        if offset >= size:
            return 0
        with open(INBOX, "rb") as f:
            f.seek(offset)
            chunk = f.read(16 * 1024 * 1024)
        last_nl = chunk.rfind(b"\n")
        if last_nl < 0:
            return 0
        end_offset = offset + last_nl + 1
        n_users = _apply_range(offset, end_offset)
        _save_json_atomic(CURSOR_FILE, {"offset": end_offset, "at": now_iso()})
        _rebuild_index()
        return n_users


def _rebuild_index() -> None:
    items = []
    for p in sorted(USERS_DIR.glob("*.json")):
        try:
            u = json.loads(p.read_text(encoding="utf-8"))
        except Exception:
            continue
        items.append({
            "uid": u["uid"],
            "label": u.get("label", ""),
            "sidMasked": mask_sid(open_text(u.get("sid_enc", "")) or ""),
            "first_seen": u.get("first_seen", ""),
            "last_seen": u.get("last_seen", ""),
            "sources": u.get("sources", {}),
            "mapPatches": u.get("map", {}).get("total_patches", 0),
            "seatJobs": u.get("seat", {}).get("created_jobs", 0),
        })
    items.sort(key=lambda x: x.get("last_seen", ""), reverse=True)
    _save_json_atomic(INDEX_FILE, {"updatedAt": now_iso(), "count": len(items), "users": items})


def mask_sid(sid: str) -> str:
    if not sid:
        return ""
    if len(sid) <= 4:
        return "****"
    return sid[:2] + "*" * (len(sid) - 4) + sid[-2:]


def admin_list_users() -> dict:
    consolidate()
    if INDEX_FILE.exists():
        return json.loads(INDEX_FILE.read_text(encoding="utf-8"))
    _rebuild_index()
    return json.loads(INDEX_FILE.read_text(encoding="utf-8"))


def admin_user_detail(uid: str) -> dict | None:
    consolidate()
    p = USERS_DIR / f"{uid}.json"
    if not p.exists():
        return None
    u = json.loads(p.read_text(encoding="utf-8"))
    detail = dict(u)
    detail["sid"] = open_text(u.get("sid_enc", "")) or ""
    detail.pop("sid_enc", None)
    detail["sidMasked"] = mask_sid(detail["sid"])
    return detail
