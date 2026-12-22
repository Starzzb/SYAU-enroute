"""Durable per-job encrypted storage.

Each job is one AES-256-GCM encrypted JSON file under ``DATA_DIR``.  The
master key is read from ``ENROUTE_SEAT_MASTER_KEY`` and never persisted by
this module.  The on-disk filename is the (non-secret) job id; the file body
is only ``{v,iv,ct}``.  Writes are flushed + fsynced and atomically renamed.
"""

from __future__ import annotations

import base64
import binascii
import json
import os
import re
import secrets
import threading
from pathlib import Path
from typing import Any, Mapping

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

try:  # package import (python -m seat_scheduler.server)
    from .crypto_envelope import canonical_json_bytes, strict_json_loads
except ImportError:  # direct execution with this directory on sys.path
    from crypto_envelope import canonical_json_bytes, strict_json_loads

STORE_VERSION = 1
MASTER_KEY_BYTES = 32
STORE_IV_BYTES = 12
STORE_TAG_BYTES = 16
MAX_RECORD_BYTES = 2 * 1024 * 1024
_JOB_ID_RE = re.compile(r"^[A-Za-z0-9_-]{1,80}$")
_B64_RE = re.compile(r"^[A-Za-z0-9+/]+={0,2}$")
_STORE_AAD_PREFIX = b"enroute-seat-store-v1:"


class StoreError(RuntimeError):
    """Base class for storage configuration, integrity, and write failures."""


class StoreConfigError(StoreError):
    """Missing/invalid master key or unusable data directory."""


class StoreCorruptError(StoreError):
    """An encrypted record failed format/authentication checks."""


class StoreWriteError(StoreError):
    """A durable write/delete failed."""


class StoreNotFound(StoreCorruptError):
    """Reserved for future use; normal missing records return None."""


def parse_master_key(raw: str | None) -> bytes:
    """Parse a base64url (unpadded or padded) 32-byte key, strictly."""
    if not isinstance(raw, str) or not raw:
        raise StoreConfigError("ENROUTE_SEAT_MASTER_KEY is required")
    if any(ch.isspace() for ch in raw):
        raise StoreConfigError("ENROUTE_SEAT_MASTER_KEY has invalid format")
    if len(raw) == 43:
        padded = raw + "="
    elif len(raw) == 44 and raw.endswith("="):
        padded = raw
    else:
        raise StoreConfigError("ENROUTE_SEAT_MASTER_KEY must encode 32 bytes")
    try:
        key = base64.b64decode(padded.encode("ascii"), altchars=b"-_", validate=True)
    except (ValueError, binascii.Error, UnicodeEncodeError) as exc:
        raise StoreConfigError("ENROUTE_SEAT_MASTER_KEY has invalid format") from exc
    if len(key) != MASTER_KEY_BYTES:
        raise StoreConfigError("ENROUTE_SEAT_MASTER_KEY must encode 32 bytes")
    canonical = base64.urlsafe_b64encode(key).rstrip(b"=").decode("ascii")
    if canonical != raw.rstrip("="):
        raise StoreConfigError("ENROUTE_SEAT_MASTER_KEY is not canonical")
    return key


def data_dir_from_env(value: str | None = None) -> Path:
    if value is None:
        value = os.environ.get("ENROUTE_SEAT_DATA_DIR", "./data")
    if not isinstance(value, str) or not value.strip():
        value = "./data"
    return Path(value).expanduser()


def _decode_b64(value: Any, *, expected_len: int | None = None, min_len: int = 0) -> bytes:
    if not isinstance(value, str) or not value or len(value) > 4 * MAX_RECORD_BYTES:
        raise ValueError("bad base64")
    if len(value) % 4 or not _B64_RE.fullmatch(value):
        raise ValueError("bad base64")
    raw = base64.b64decode(value.encode("ascii"), validate=True)
    if base64.b64encode(raw).decode("ascii") != value:
        raise ValueError("bad base64")
    if expected_len is not None and len(raw) != expected_len:
        raise ValueError("bad length")
    if len(raw) < min_len:
        raise ValueError("bad length")
    return raw


def _chmod_best_effort(path: Path, mode: int) -> None:
    try:
        os.chmod(path, mode)
    except OSError:
        # Windows does not implement POSIX permission bits; POSIX deployments do.
        pass


class EncryptedJobStore:
    def __init__(self, data_dir: str | os.PathLike[str], master_key: bytes):
        if not isinstance(master_key, (bytes, bytearray)) or len(master_key) != MASTER_KEY_BYTES:
            raise StoreConfigError("master key must be exactly 32 bytes")
        self._dir = Path(data_dir)
        try:
            self._dir.mkdir(parents=True, exist_ok=True, mode=0o700)
            if not self._dir.is_dir():
                raise StoreConfigError("data directory is not a directory")
        except OSError as exc:
            raise StoreConfigError("data directory cannot be created") from exc
        _chmod_best_effort(self._dir, 0o700)
        self._aead = AESGCM(bytes(master_key))
        self._lock = threading.RLock()

    @property
    def data_dir(self) -> Path:
        return self._dir

    @staticmethod
    def _validate_job_id(job_id: str) -> str:
        if not isinstance(job_id, str) or not _JOB_ID_RE.fullmatch(job_id):
            raise ValueError("invalid job id for storage")
        return job_id

    def _path(self, job_id: str) -> Path:
        return self._dir / (self._validate_job_id(job_id) + ".json")

    def _aad(self, job_id: str) -> bytes:
        return _STORE_AAD_PREFIX + job_id.encode("ascii")

    def _fsync_dir(self) -> None:
        if os.name != "posix":
            return
        flags = os.O_RDONLY
        if hasattr(os, "O_DIRECTORY"):
            flags |= os.O_DIRECTORY
        try:
            fd = os.open(self._dir, flags)
        except OSError:
            return
        try:
            try:
                os.fsync(fd)
            except OSError:
                # Some filesystems do not permit fsync on a directory.
                pass
        finally:
            os.close(fd)

    def _atomic_write(self, job_id: str, data: bytes) -> None:
        final = self._path(job_id)
        temp_name = f".{job_id}.{os.getpid()}.{secrets.token_hex(8)}.tmp"
        temp = self._dir / temp_name
        fd: int | None = None
        try:
            fd = os.open(temp, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
            _chmod_best_effort(temp, 0o600)
            with os.fdopen(fd, "wb") as handle:
                fd = None
                handle.write(data)
                handle.flush()
                os.fsync(handle.fileno())
            os.replace(temp, final)
            _chmod_best_effort(final, 0o600)
            self._fsync_dir()
        except Exception as exc:
            if fd is not None:
                try:
                    os.close(fd)
                except OSError:
                    pass
            try:
                temp.unlink(missing_ok=True)
            except OSError:
                pass
            raise StoreWriteError("failed to persist job record") from exc

    def save(self, job_id: str, payload: Mapping[str, Any]) -> None:
        job = self._validate_job_id(job_id)
        if not isinstance(payload, Mapping):
            raise TypeError("payload must be a mapping")
        try:
            plaintext = canonical_json_bytes(payload)
        except (TypeError, ValueError, UnicodeEncodeError) as exc:
            raise StoreWriteError("job payload is not JSON serializable") from exc
        iv = os.urandom(STORE_IV_BYTES)
        ciphertext = self._aead.encrypt(iv, plaintext, self._aad(job))
        blob = {
            "v": STORE_VERSION,
            "iv": base64.b64encode(iv).decode("ascii"),
            "ct": base64.b64encode(ciphertext).decode("ascii"),
        }
        data = json.dumps(blob, separators=(",", ":"), sort_keys=True).encode("ascii")
        with self._lock:
            self._atomic_write(job, data)

    def load(self, job_id: str) -> dict[str, Any] | None:
        job = self._validate_job_id(job_id)
        with self._lock:
            path = self._path(job)
            try:
                size = path.stat().st_size
            except FileNotFoundError:
                return None
            except OSError as exc:
                raise StoreCorruptError("job record cannot be read") from exc
            if size <= 0 or size > MAX_RECORD_BYTES:
                raise StoreCorruptError("job record has invalid size")
            try:
                raw = path.read_bytes()
            except OSError as exc:
                raise StoreCorruptError("job record cannot be read") from exc
            try:
                blob = strict_json_loads(raw)
                if not isinstance(blob, dict) or set(blob.keys()) != {"v", "iv", "ct"}:
                    raise ValueError("bad record shape")
                if type(blob["v"]) is not int or blob["v"] != STORE_VERSION:
                    raise ValueError("bad record version")
                iv = _decode_b64(blob["iv"], expected_len=STORE_IV_BYTES)
                ct = _decode_b64(blob["ct"], min_len=STORE_TAG_BYTES)
                plaintext = self._aead.decrypt(iv, ct, self._aad(job))
                payload = strict_json_loads(plaintext)
            except (ValueError, UnicodeDecodeError, json.JSONDecodeError, InvalidTag) as exc:
                raise StoreCorruptError("job record failed authentication") from exc
            if not isinstance(payload, dict):
                raise StoreCorruptError("job record payload is not an object")
            return payload

    def delete(self, job_id: str) -> None:
        job = self._validate_job_id(job_id)
        with self._lock:
            path = self._path(job)
            try:
                path.unlink()
            except FileNotFoundError:
                return
            except OSError as exc:
                raise StoreWriteError("failed to delete job record") from exc
            self._fsync_dir()

    def list_job_ids(self) -> list[str]:
        with self._lock:
            try:
                entries = list(os.scandir(self._dir))
            except OSError as exc:
                raise StoreCorruptError("data directory cannot be listed") from exc
            result: list[str] = []
            for entry in entries:
                name = entry.name
                if not name.endswith(".json") or not entry.is_file(follow_symlinks=False):
                    continue
                stem = name[:-5]
                if _JOB_ID_RE.fullmatch(stem):
                    result.append(stem)
            result.sort()
            return result

    def load_all(self) -> list[tuple[str, dict[str, Any]]]:
        with self._lock:
            records: list[tuple[str, dict[str, Any]]] = []
            for job_id in self.list_job_ids():
                payload = self.load(job_id)
                if payload is None:
                    continue
                records.append((job_id, payload))
            return records


class InstanceLock:
    """Advisory, process-lifetime single-instance lock for one DATA_DIR.

    Two schedulers sharing a data directory could otherwise both dispatch the
    same due job.  The lock is released by the kernel when the process exits,
    so a crash never leaves a stale lock that needs manual cleanup.
    """

    def __init__(self, data_dir: str | os.PathLike[str]):
        self._path = Path(data_dir) / ".instance.lock"
        self._handle: Any | None = None

    @property
    def held(self) -> bool:
        return self._handle is not None

    def acquire(self) -> None:
        if self._handle is not None:
            return
        handle = None
        try:
            self._path.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
            _chmod_best_effort(self._path.parent, 0o700)
            handle = open(self._path, "a+b")
            _chmod_best_effort(self._path, 0o600)
            handle.seek(0, os.SEEK_END)
            if handle.tell() == 0:
                handle.write(b"\0")
                handle.flush()
                os.fsync(handle.fileno())
            handle.seek(0)
            if os.name == "nt":
                import msvcrt

                msvcrt.locking(handle.fileno(), msvcrt.LK_NBLCK, 1)
            else:
                import fcntl

                fcntl.flock(handle.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
        except (OSError, ImportError) as exc:
            if handle is not None:
                try:
                    handle.close()
                except OSError:
                    pass
            raise StoreWriteError("another scheduler instance holds the data directory lock") from exc
        self._handle = handle

    def release(self) -> None:
        handle = self._handle
        if handle is None:
            return
        self._handle = None
        try:
            if os.name == "nt":
                import msvcrt

                handle.seek(0)
                msvcrt.locking(handle.fileno(), msvcrt.LK_UNLCK, 1)
            else:
                import fcntl

                fcntl.flock(handle.fileno(), fcntl.LOCK_UN)
        except (OSError, ImportError):
            pass
        finally:
            handle.close()

    def __enter__(self) -> "InstanceLock":
        self.acquire()
        return self

    def __exit__(self, exc_type: Any, exc: Any, tb: Any) -> None:
        self.release()


def store_from_env(environ: Mapping[str, str] | None = None) -> EncryptedJobStore:
    env = os.environ if environ is None else environ
    if "ENROUTE_SEAT_MASTER_KEY" not in env:
        raise StoreConfigError("ENROUTE_SEAT_MASTER_KEY is required")
    key = parse_master_key(env.get("ENROUTE_SEAT_MASTER_KEY"))
    return EncryptedJobStore(data_dir_from_env(env.get("ENROUTE_SEAT_DATA_DIR")), key)
