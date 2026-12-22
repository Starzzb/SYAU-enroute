"""End-to-end envelope for the seat relay (protocol v1).

Only the Python standard library and ``cryptography`` are required.  Private
booking data lives exclusively inside AES-256-GCM ciphertext; the outer JSON
is a compact transport envelope.
"""

from __future__ import annotations

import base64
import binascii
import hashlib
import hmac
import json
import os
import re
import threading
import time
from dataclasses import dataclass
from typing import Any, Mapping

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, rsa
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

KID = "seat-2026-12-r1"
ENVELOPE_VERSION = 1
ALGORITHM = "RSA-OAEP-256+AES-256-GCM"
ACTIONS = ("create", "status", "cancel")

# Canonical SPKI DER (422 bytes) used for the deployment.  The private half is
# deliberately absent from the repository.  Tests generate their own keys.
DEPLOYMENT_SPKI_B64 = (
    "MIIBojANBgkqhkiG9w0BAQEFAAOCAY8AMIIBigKCAYEA2ai3TOnzDi9sVppR+6nNjedYjXMH8L3bYaFBsXkPC45yx2thhI5tpU9i"
    "jeAFbz6PkMHFi1ZQTIvbiGKNvSZQMRPktR8G9qXMlyk7Fh7nbtY4GrBWEbpq/pCJhg42l+IRq2sSYH6oQ+f+S+/F1KxH/GOXMMqp"
    "kIszuAZaw5jKX6uhuEHM0VT61XSXb0z2SekjPUPicvolhPw0jHLNZjcF5Et33k1vSCToyNE3zX1R0zS7N7kACaeSQ7kG177jHob3"
    "6rbOUnxsj6DqK4lVc+N/oD2Mj+2lWHj8Ik2Cc9ZXs8LbJB+ozivHpQ6+gLXzhqJAlgVenekiuMQAtg4tz4NMnAznFRicBtBtNtKW"
    "zAwRqkUwRBQrH0Pkk5PBEET2tz+dP0onBsjjxVLITa+dv5mKw6UyPazUyueEXOT1n+srVASThX8VvLTRmgFcdZGR3o15VL5qaFCo"
    "z3AZrJvUtjte/V4Umzttlt6kwtdYXyn1gO9Vh62VemG/1rZvHlDVyCH/AgMBAAE="
)

CEK_BYTES = 32
IV_BYTES = 12
TAG_BYTES = 16
NONCE_BYTES = 16
RSA_BITS = 3072
MIN_RSA_BITS = 3072
MAX_ENVELOPE_BYTES = 64 * 1024
TS_WINDOW_MS = 120_000
REPLAY_TTL_SECONDS = 600.0
RESPONSE_KEY_INFO = b"enroute-seat-v1:response-key"
_REQUEST_AAD_PREFIX = "enroute-seat-v1:request:"
_RESPONSE_AAD_PREFIX = "enroute-seat-v1:response:"
_NONCE_RE = re.compile(r"^[0-9a-f]{32}$")
_B64_RE = re.compile(r"^[A-Za-z0-9+/]+={0,2}$")


class EnvelopeError(Exception):
    """Authentication/format error with a deliberately coarse error code.

    ``cek``/``n`` are populated only after the envelope's RSA layer has
    authenticated the client-supplied content-key, so the HTTP layer may
    return a sealed error to the holder of that key.
    """

    def __init__(self, code: str, *, cek: bytes | None = None, n: str | None = None):
        super().__init__(code)
        self.code = code
        self.cek = cek
        self.n = n


@dataclass(frozen=True)
class OpenedRequest:
    cek: bytes
    n: str
    body: dict[str, Any]


def _b64decode_strict(value: Any, *, expected_len: int | None = None, min_len: int = 0) -> bytes:
    if not isinstance(value, str) or not value or len(value) > 4096 or not _B64_RE.fullmatch(value):
        raise ValueError("bad base64")
    if len(value) % 4:
        raise ValueError("bad base64")
    try:
        raw = base64.b64decode(value.encode("ascii"), validate=True)
    except (binascii.Error, ValueError) as exc:
        raise ValueError("bad base64") from exc
    # Re-encoding rejects non-canonical trailing bits and stray padding.
    if base64.b64encode(raw).decode("ascii") != value:
        raise ValueError("bad base64")
    if expected_len is not None and len(raw) != expected_len:
        raise ValueError("bad length")
    if len(raw) < min_len:
        raise ValueError("bad length")
    return raw


def _reject_duplicate_keys(pairs: list[tuple[str, Any]]) -> dict[str, Any]:
    result: dict[str, Any] = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("duplicate json key")
        result[key] = value
    return result


def _reject_constant(_: str) -> Any:
    raise ValueError("non-finite json number")


def strict_json_loads(data: str | bytes) -> Any:
    """Parse JSON without duplicate keys or NaN/Infinity extensions."""
    if isinstance(data, bytes):
        data = data.decode("utf-8")
    return json.loads(
        data,
        object_pairs_hook=_reject_duplicate_keys,
        parse_constant=_reject_constant,
    )


def canonical_json_bytes(payload: Mapping[str, Any]) -> bytes:
    return json.dumps(
        payload,
        ensure_ascii=False,
        separators=(",", ":"),
        sort_keys=True,
        allow_nan=False,
    ).encode("utf-8")


def _request_aad(action: str, nonce: str) -> bytes:
    if action not in ACTIONS:
        raise ValueError("bad action")
    return (_REQUEST_AAD_PREFIX + action + ":" + nonce).encode("ascii")


def _response_aad(action: str, nonce: str) -> bytes:
    if action not in ACTIONS:
        raise ValueError("bad action")
    return (_RESPONSE_AAD_PREFIX + action + ":" + nonce).encode("ascii")


def validate_public_spki_der(der: bytes) -> rsa.RSAPublicKey:
    if not isinstance(der, (bytes, bytearray)) or len(der) == 0 or len(der) > 4096:
        raise ValueError("invalid public key")
    key = serialization.load_der_public_key(bytes(der))
    if not isinstance(key, rsa.RSAPublicKey):
        raise ValueError("not an RSA public key")
    numbers = key.public_numbers()
    if numbers.n.bit_length() != RSA_BITS:
        raise ValueError("unexpected RSA modulus size")
    if numbers.e != 65537:
        raise ValueError("unexpected RSA exponent")
    return key


def load_public_key_spki_b64(b64: str) -> rsa.RSAPublicKey:
    if not isinstance(b64, str):
        raise ValueError("invalid public key encoding")
    der = _b64decode_strict(" ".join(b64.split()), min_len=1)
    return validate_public_spki_der(der)


def public_spki_b64(key: rsa.RSAPublicKey) -> str:
    der = key.public_bytes(
        encoding=serialization.Encoding.DER,
        format=serialization.PublicFormat.SubjectPublicKeyInfo,
    )
    return base64.b64encode(der).decode("ascii")


def load_private_key(path: str | os.PathLike[str]) -> rsa.RSAPrivateKey:
    """Load an unencrypted RSA private key PEM and validate its size/exponent."""
    with open(path, "rb") as handle:
        raw = handle.read(32 * 1024 + 1)
    if len(raw) > 32 * 1024:
        raise ValueError("private key file too large")
    key = serialization.load_pem_private_key(raw, password=None)
    if not isinstance(key, rsa.RSAPrivateKey):
        raise ValueError("not an RSA private key")
    public = key.public_key()
    numbers = public.public_numbers()
    if numbers.n.bit_length() != RSA_BITS or numbers.e != 65537:
        raise ValueError("unexpected RSA key parameters")
    return key


def public_key_matches_spki(key: rsa.RSAPublicKey, expected_spki_b64: str) -> bool:
    try:
        expected = load_public_key_spki_b64(expected_spki_b64)
    except Exception:
        return False
    return public_spki_b64(key) == public_spki_b64(expected)


def _rsa_encrypt_cek(public_key: rsa.RSAPublicKey, cek: bytes) -> bytes:
    return public_key.encrypt(
        cek,
        padding.OAEP(
            mgf=padding.MGF1(algorithm=hashes.SHA256()),
            algorithm=hashes.SHA256(),
            label=None,
        ),
    )


def _rsa_decrypt_cek(private_key: rsa.RSAPrivateKey, ek: bytes) -> bytes:
    return private_key.decrypt(
        ek,
        padding.OAEP(
            mgf=padding.MGF1(algorithm=hashes.SHA256()),
            algorithm=hashes.SHA256(),
            label=None,
        ),
    )


def derive_response_key(cek: bytes) -> bytes:
    if not isinstance(cek, bytes) or len(cek) != CEK_BYTES:
        raise ValueError("bad cek")
    return hmac.new(cek, RESPONSE_KEY_INFO, hashlib.sha256).digest()


def build_request_envelope(
    public_key: rsa.RSAPublicKey,
    action: str,
    body: Mapping[str, Any],
    *,
    cek: bytes | None = None,
    n: str | None = None,
    iv: bytes | None = None,
    kid: str = KID,
    version: int = ENVELOPE_VERSION,
) -> tuple[dict[str, Any], bytes]:
    """Client-side helper used by tests/tools.  Returns (envelope, cek)."""
    if action not in ACTIONS:
        raise ValueError("bad action")
    if not isinstance(body, Mapping):
        raise ValueError("bad body")
    cek = os.urandom(CEK_BYTES) if cek is None else cek
    if len(cek) != CEK_BYTES:
        raise ValueError("bad cek")
    n = os.urandom(NONCE_BYTES).hex() if n is None else n
    if not isinstance(n, str) or not _NONCE_RE.fullmatch(n):
        raise ValueError("bad nonce")
    iv = os.urandom(IV_BYTES) if iv is None else iv
    if len(iv) != IV_BYTES:
        raise ValueError("bad iv")
    plaintext = json.dumps(
        dict(body),
        ensure_ascii=False,
        separators=(",", ":"),
        allow_nan=False,
    ).encode("utf-8")
    ciphertext = AESGCM(cek).encrypt(iv, plaintext, _request_aad(action, n))
    envelope = {
        "v": version,
        "kid": kid,
        "ek": base64.b64encode(_rsa_encrypt_cek(public_key, cek)).decode("ascii"),
        "n": n,
        "iv": base64.b64encode(iv).decode("ascii"),
        "ct": base64.b64encode(ciphertext).decode("ascii"),
    }
    return envelope, cek


def _validate_envelope_shape(envelope: Any) -> tuple[int, str, str, str, str]:
    if not isinstance(envelope, dict):
        raise EnvelopeError("bad_envelope")
    # Exact shape: unknown fields are rejected rather than smuggled through.
    if set(envelope.keys()) != {"v", "kid", "ek", "n", "iv", "ct"}:
        raise EnvelopeError("bad_envelope")
    version = envelope["v"]
    if type(version) is not int or version != ENVELOPE_VERSION:
        raise EnvelopeError("bad_envelope")
    if envelope["kid"] != KID:
        raise EnvelopeError("bad_envelope")
    n = envelope["n"]
    if not isinstance(n, str) or not _NONCE_RE.fullmatch(n):
        raise EnvelopeError("bad_envelope")
    # Shape of ek/iv/ct is checked; lengths are checked in the opener where
    # the RSA modulus size is known.
    for field in ("ek", "iv", "ct"):
        try:
            _b64decode_strict(envelope[field], min_len=1)
        except ValueError as exc:
            raise EnvelopeError("bad_envelope") from exc
    return version, envelope["kid"], envelope["ek"], n, envelope["iv"]


def open_request(
    private_key: rsa.RSAPrivateKey,
    envelope: Any,
    *,
    expected_action: str,
    now_ms: int,
    maximum_bytes: int = MAX_ENVELOPE_BYTES,
) -> OpenedRequest:
    """Authenticate and decrypt a request envelope.

    The operation is ordered so that replay cache insertion can happen only
    after this function returns successfully (which includes timestamp and
    body validation).
    """
    if expected_action not in ACTIONS:
        raise EnvelopeError("bad_action")
    _, _, ek_b64, n, iv_b64 = _validate_envelope_shape(envelope)
    try:
        encoded_size = len(
            json.dumps(envelope, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
        )
    except (TypeError, ValueError) as exc:
        raise EnvelopeError("bad_envelope") from exc
    if encoded_size > maximum_bytes:
        raise EnvelopeError("bad_envelope")

    modulus_bytes = (private_key.key_size + 7) // 8
    try:
        ek = _b64decode_strict(ek_b64, expected_len=modulus_bytes)
        iv = _b64decode_strict(iv_b64, expected_len=IV_BYTES)
        ct = _b64decode_strict(envelope["ct"], min_len=TAG_BYTES)
    except ValueError as exc:
        raise EnvelopeError("bad_envelope") from exc

    try:
        cek = _rsa_decrypt_cek(private_key, ek)
    except Exception as exc:
        raise EnvelopeError("bad_envelope") from exc
    if len(cek) != CEK_BYTES:
        raise EnvelopeError("bad_envelope")

    try:
        plaintext = AESGCM(cek).decrypt(iv, ct, _request_aad(expected_action, n))
    except (InvalidTag, ValueError) as exc:
        raise EnvelopeError("bad_envelope", cek=cek, n=n) from exc

    try:
        body = strict_json_loads(plaintext)
    except (UnicodeDecodeError, json.JSONDecodeError, ValueError) as exc:
        raise EnvelopeError("invalid_request", cek=cek, n=n) from exc
    if not isinstance(body, dict):
        raise EnvelopeError("invalid_request", cek=cek, n=n)

    ts = body.get("ts")
    if type(ts) is not int or abs(int(now_ms) - ts) > TS_WINDOW_MS:
        raise EnvelopeError("invalid_request", cek=cek, n=n)
    return OpenedRequest(cek=cek, n=n, body=body)


def seal_response(
    cek: bytes,
    action: str,
    n: str,
    payload: Mapping[str, Any],
    *,
    kid: str = KID,
    iv: bytes | None = None,
) -> dict[str, Any]:
    """Encrypt a response payload under the per-request response key."""
    if action not in ACTIONS:
        raise ValueError("bad action")
    if not isinstance(n, str) or not _NONCE_RE.fullmatch(n):
        raise ValueError("bad nonce")
    if not isinstance(payload, Mapping):
        raise ValueError("bad payload")
    iv = os.urandom(IV_BYTES) if iv is None else iv
    if len(iv) != IV_BYTES:
        raise ValueError("bad iv")
    key = derive_response_key(cek)
    plaintext = json.dumps(
        dict(payload),
        ensure_ascii=False,
        separators=(",", ":"),
        allow_nan=False,
    ).encode("utf-8")
    ciphertext = AESGCM(key).encrypt(iv, plaintext, _response_aad(action, n))
    return {
        "v": ENVELOPE_VERSION,
        "kid": kid,
        "iv": base64.b64encode(iv).decode("ascii"),
        "ct": base64.b64encode(ciphertext).decode("ascii"),
    }


def open_response(
    cek: bytes,
    action: str,
    n: str,
    envelope: Any,
) -> dict[str, Any]:
    """Decrypt and validate a response envelope (used by tests/tools)."""
    if not isinstance(envelope, dict) or set(envelope.keys()) != {"v", "kid", "iv", "ct"}:
        raise EnvelopeError("bad_envelope")
    if type(envelope["v"]) is not int or envelope["v"] != ENVELOPE_VERSION:
        raise EnvelopeError("bad_envelope")
    if envelope["kid"] != KID:
        raise EnvelopeError("bad_envelope")
    try:
        iv = _b64decode_strict(envelope["iv"], expected_len=IV_BYTES)
        ct = _b64decode_strict(envelope["ct"], min_len=TAG_BYTES)
        plaintext = AESGCM(derive_response_key(cek)).decrypt(
            iv, ct, _response_aad(action, n)
        )
        payload = strict_json_loads(plaintext)
    except (ValueError, InvalidTag, UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise EnvelopeError("bad_envelope") from exc
    if not isinstance(payload, dict):
        raise EnvelopeError("bad_envelope")
    return payload


class ReplayCache:
    """In-memory (action, nonce) cache with a configurable TTL >= five minutes."""

    def __init__(self, ttl_seconds: float = REPLAY_TTL_SECONDS, max_entries: int = 200_000):
        if ttl_seconds < 300:
            raise ValueError("replay TTL must be at least five minutes")
        self._ttl = float(ttl_seconds)
        self._max_entries = int(max_entries)
        self._entries: dict[tuple[str, str], float] = {}
        self._lock = threading.Lock()
        self._last_prune = 0.0

    def _prune_locked(self, now_s: float) -> None:
        expired = [key for key, expiry in self._entries.items() if expiry <= now_s]
        for key in expired:
            self._entries.pop(key, None)
        self._last_prune = now_s

    def accept(self, action: str, n: str, now_s: float | None = None) -> bool:
        """Return True and record (action, nonce), or False for a replay."""
        if action not in ACTIONS or not isinstance(n, str) or not _NONCE_RE.fullmatch(n):
            return False
        now_s = time.monotonic() if now_s is None else float(now_s)
        key = (action, n)
        with self._lock:
            expiry = self._entries.get(key)
            if expiry is not None and expiry > now_s:
                return False
            if len(self._entries) >= self._max_entries:
                self._prune_locked(now_s)
                if len(self._entries) >= self._max_entries:
                    # The cache is an anti-replay floor, not a best-effort
                    # cache.  Evicting a live nonce would let it be replayed.
                    # Refuse new work at capacity instead; expired entries were
                    # already pruned above.
                    return False
            self._entries[key] = now_s + self._ttl
            if now_s - self._last_prune >= 30.0:
                self._prune_locked(now_s)
            return True

    def __len__(self) -> int:
        with self._lock:
            return len(self._entries)
