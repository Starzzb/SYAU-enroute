"""HTTP entrypoint for the seat relay.

The HTTP hop from nginx is plaintext inside loopback.  This is TLS terminated
at nginx plus an application-layer request wrapper between the client and this
hosted server: this server holds the deployment private key, opens every
create/status/cancel payload to execute it, and can see the session token and
plan in memory.  It is not end-to-end encryption and requires trusted
operators.  Only the public key endpoint is plaintext on the wire.
"""

from __future__ import annotations

import ipaddress
import json
import logging
import os
import threading
import time
from collections import deque
from dataclasses import dataclass, field
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any, Callable, Mapping
from urllib.parse import urlsplit

try:  # package import
    from .crypto_envelope import (
        ACTIONS,
        ALGORITHM,
        DEPLOYMENT_SPKI_B64,
        ENVELOPE_VERSION,
        KID,
        MAX_ENVELOPE_BYTES,
        EnvelopeError,
        ReplayCache,
        load_private_key,
        open_request,
        public_key_matches_spki,
        seal_response,
        strict_json_loads,
    )
    from .portal import PortalClient
    from .scheduler import RequestError, SeatScheduler
    from .store import (
        EncryptedJobStore,
        InstanceLock,
        StoreConfigError,
        StoreError,
        data_dir_from_env,
        parse_master_key,
    )
except ImportError:  # direct execution / flat sys.path
    from crypto_envelope import (
        ACTIONS,
        ALGORITHM,
        DEPLOYMENT_SPKI_B64,
        ENVELOPE_VERSION,
        KID,
        MAX_ENVELOPE_BYTES,
        EnvelopeError,
        ReplayCache,
        load_private_key,
        open_request,
        public_key_matches_spki,
        seal_response,
        strict_json_loads,
    )
    from portal import PortalClient
    from scheduler import RequestError, SeatScheduler
    from store import (
        EncryptedJobStore,
        InstanceLock,
        StoreConfigError,
        StoreError,
        data_dir_from_env,
        parse_master_key,
    )

API_PREFIX = "/api/seat/v1/"
PUBLIC_KEY_PATH = API_PREFIX + "public-key"
ACTION_PATHS = {action: API_PREFIX + action for action in ACTIONS}
PUBLIC_KEY_RESPONSE_KEYS = ("kid", "v", "alg", "publicKey")
DEFAULT_RATE_LIMIT = 120
DEFAULT_RATE_WINDOW_SECONDS = 60.0
JSON_CONTENT_TYPE = "application/json; charset=utf-8"


class ConfigError(RuntimeError):
    """Missing or unsafe startup configuration (never contains secret values)."""


@dataclass(frozen=True)
class ServerConfig:
    host: str = "127.0.0.1"
    port: int = 18091
    private_key_path: Path = Path("")
    data_dir: Path = Path("./data")
    master_key: bytes = field(default=b"", repr=False)
    cache_dir: Path = Path("./cache")
    ocr_model_path: Path = Path("")
    max_body_bytes: int = MAX_ENVELOPE_BYTES
    request_timeout: float = 15.0
    rate_limit: int = DEFAULT_RATE_LIMIT
    rate_window_seconds: float = DEFAULT_RATE_WINDOW_SECONDS
    executor_workers: int = 2


@dataclass(frozen=True)
class HttpResponse:
    status: int
    headers: dict[str, str]
    body: bytes


def _json_bytes(obj: Any) -> bytes:
    return json.dumps(obj, ensure_ascii=False, separators=(",", ":"), allow_nan=False).encode("utf-8")


def _json_response(status: int, payload: Any, *, extra_headers: Mapping[str, str] | None = None) -> HttpResponse:
    headers = {
        "Content-Type": JSON_CONTENT_TYPE,
        "Cache-Control": "no-store",
        "X-Content-Type-Options": "nosniff",
    }
    if extra_headers:
        headers.update(extra_headers)
    return HttpResponse(status=status, headers=headers, body=_json_bytes(payload))


def _plain_error(status: int, code: str, *, extra_headers: Mapping[str, str] | None = None) -> HttpResponse:
    return _json_response(status, {"ok": False, "error": code}, extra_headers=extra_headers)


def _media_type(value: Any) -> str:
    if not isinstance(value, str):
        return ""
    return value.split(";", 1)[0].strip().lower()


class RateLimiter:
    """Sliding-window per-client limiter in memory; never logs client keys."""

    def __init__(
        self,
        limit: int = DEFAULT_RATE_LIMIT,
        window_seconds: float = DEFAULT_RATE_WINDOW_SECONDS,
        *,
        mono: Callable[[], float] = time.monotonic,
        max_clients: int = 10000,
    ):
        if int(limit) < 1 or float(window_seconds) <= 0:
            raise ValueError("invalid rate limit")
        self._limit = int(limit)
        self._window = float(window_seconds)
        self._mono = mono
        self._max_clients = int(max_clients)
        self._events: dict[str, deque[float]] = {}
        self._lock = threading.Lock()

    def allow(self, client: str, now: float | None = None) -> bool:
        now = self._mono() if now is None else float(now)
        with self._lock:
            events = self._events.get(client)
            if events is None:
                if len(self._events) >= self._max_clients:
                    # Drop stale/empty buckets only; never grow without bound.
                    for key in list(self._events.keys()):
                        bucket = self._events.get(key)
                        if not bucket or bucket[-1] <= now - self._window:
                            self._events.pop(key, None)
                    if len(self._events) >= self._max_clients:
                        self._events.pop(next(iter(self._events)), None)
                events = deque()
                self._events[client] = events
            cutoff = now - self._window
            while events and events[0] <= cutoff:
                events.popleft()
            if len(events) >= self._limit:
                return False
            events.append(now)
            return True


def _normalise_ip(value: str) -> str | None:
    try:
        ip = ipaddress.ip_address(value.strip())
    except (ValueError, AttributeError):
        return None
    if isinstance(ip, ipaddress.IPv6Address) and ip.ipv4_mapped is not None:
        ip = ip.ipv4_mapped
    return str(ip)


def _is_loopback(value: str) -> bool:
    try:
        ip = ipaddress.ip_address(value)
    except ValueError:
        return False
    if isinstance(ip, ipaddress.IPv6Address) and ip.ipv4_mapped is not None:
        ip = ip.ipv4_mapped
    return ip.is_loopback


def extract_client_ip(peer_ip: str, x_forwarded_for: str | None) -> str:
    """Trust X-Forwarded-For only when the TCP peer is loopback (nginx).

    nginx appends the address it observed to the right of X-Forwarded-For
    (``$proxy_add_x_forwarded_for``); everything to its left is client
    controlled.  Use the rightmost valid address, never the leftmost.
    """
    peer = _normalise_ip(peer_ip) or str(peer_ip)
    if _is_loopback(peer) and isinstance(x_forwarded_for, str) and x_forwarded_for.strip():
        for part in reversed(x_forwarded_for.split(",")):
            forwarded = _normalise_ip(part)
            if forwarded is not None:
                return forwarded
    return peer


class SeatApplication:
    """Transport-independent request handler, also used directly by tests."""

    def __init__(
        self,
        private_key: Any,
        public_key_b64: str,
        scheduler: SeatScheduler,
        *,
        replay_cache: ReplayCache | None = None,
        rate_limiter: RateLimiter | None = None,
        now_ms: Callable[[], int] | None = None,
        mono: Callable[[], float] = time.monotonic,
        max_body_bytes: int = MAX_ENVELOPE_BYTES,
        logger: logging.Logger | None = None,
    ):
        self.private_key = private_key
        self.public_key_b64 = public_key_b64
        self.scheduler = scheduler
        self.replay_cache = replay_cache if replay_cache is not None else ReplayCache()
        self.rate_limiter = rate_limiter if rate_limiter is not None else RateLimiter(mono=mono)
        self._now_ms = now_ms or (lambda: int(time.time() * 1000))
        self._mono = mono
        self.max_body_bytes = int(max_body_bytes)
        self._logger = logger or logging.getLogger("enroute.seat")

    def handle(
        self,
        method: str,
        raw_path: str,
        headers: Mapping[str, str] | None,
        body: bytes,
        client_ip: str,
    ) -> HttpResponse:
        headers_l = {str(k).lower(): str(v) for k, v in (headers or {}).items()}
        try:
            parts = urlsplit(raw_path)
        except ValueError:
            return _plain_error(400, "invalid_request")
        if parts.scheme or parts.netloc or parts.fragment or parts.query:
            return _plain_error(404, "not_found")
        path = parts.path
        if path == PUBLIC_KEY_PATH:
            if method != "GET":
                return _plain_error(405, "method_not_allowed", extra_headers={"Allow": "GET"})
            if not self.rate_limiter.allow(client_ip):
                return _plain_error(429, "too_many_requests", extra_headers={"Retry-After": "60"})
            payload = {
                "kid": KID,
                "v": ENVELOPE_VERSION,
                "alg": ALGORITHM,
                "publicKey": self.public_key_b64,
            }
            return _json_response(200, payload)
        action = None
        for name, route in ACTION_PATHS.items():
            if path == route:
                action = name
                break
        if action is None:
            return _plain_error(404, "not_found")
        if method != "POST":
            return _plain_error(405, "method_not_allowed", extra_headers={"Allow": "POST"})
        if not self.rate_limiter.allow(client_ip):
            return _plain_error(429, "too_many_requests", extra_headers={"Retry-After": "60"})
        if len(body) > self.max_body_bytes:
            return _plain_error(413, "payload_too_large")
        if _media_type(headers_l.get("content-type")) != "application/json":
            return _plain_error(415, "unsupported_media_type")
        try:
            envelope = strict_json_loads(body)
        except Exception:
            return _plain_error(400, "invalid_request")
        if not isinstance(envelope, dict):
            return _plain_error(400, "invalid_request")
        now = int(self._now_ms())
        try:
            opened = open_request(
                self.private_key,
                envelope,
                expected_action=action,
                now_ms=now,
                maximum_bytes=self.max_body_bytes,
            )
        except EnvelopeError as exc:
            code = exc.code if exc.code in ("bad_envelope", "bad_action", "invalid_request") else "bad_envelope"
            if exc.cek is not None and exc.n is not None:
                try:
                    sealed = seal_response(exc.cek, action, exc.n, {"ok": False, "error": code})
                    return _json_response(200, sealed)
                except Exception:
                    return _plain_error(400, "invalid_request")
            status = 400
            return _plain_error(status, code)
        except Exception:
            return _plain_error(400, "invalid_request")

        # Authenticated ciphertext + acceptable ts.  Record the nonce only now.
        if not self.replay_cache.accept(action, opened.n, now_s=float(self._mono())):
            try:
                sealed = seal_response(opened.cek, action, opened.n, {"ok": False, "error": "invalid_nonce"})
                return _json_response(200, sealed)
            except Exception:
                return _plain_error(400, "invalid_request")

        try:
            if action == "create":
                payload = self.scheduler.create(opened.body, now_ms=now)
            elif action == "status":
                payload = self.scheduler.status(opened.body, now_ms=now)
            else:
                payload = self.scheduler.cancel(opened.body, now_ms=now)
        except RequestError as exc:
            code = exc.code if isinstance(exc.code, str) and len(exc.code) <= 64 else "internal_error"
            self._logger.info("seat api %s rejected: %s", action, code)
            payload = {"ok": False, "error": code}
        except Exception as exc:
            # Log only the action and exception class, never request content.
            self._logger.error("seat api %s internal error: %s", action, type(exc).__name__)
            payload = {"ok": False, "error": "internal_error"}
        # 汇入简易冷文件用户系统：学号只在内存提取后立即 POST 给本机冷文件服务（其加密落盘），密码/token 绝不传
        try:
            relogin_info = (opened.body or {}).get("relogin") or {}
            sid = str(relogin_info.get("username") or "").strip()
            plan_info = (opened.body or {}).get("plan") or {}
            if sid:
                _relay_seat_to_cold_users({
                    "sid": sid,
                    "action": action if action in ("create", "cancel") else "status",
                    "room_id": plan_info.get("roomId"),
                    "run_at": plan_info.get("runAt"),
                })
        except Exception:
            pass
        try:
            sealed = seal_response(opened.cek, action, opened.n, payload)
            return _json_response(200, sealed)
        except Exception as exc:
            self._logger.error("seat api %s response sealing failed: %s", action, type(exc).__name__)
            return _plain_error(500, "internal_error")


def _relay_seat_to_cold_users(payload: dict) -> None:
    """异步把一条抢座事件（仅学号与计数）推到本机冷文件用户服务。"""
    import threading
    import urllib.request

    def _post():
        try:
            body = json.dumps(payload).encode("utf-8")
            url = os.environ.get("COLD_USERS_URL", "http://127.0.0.1:7875") + "/cold/local/seat-event"
            req = urllib.request.Request(url, data=body, headers={"Content-Type": "application/json"}, method="POST")
            urllib.request.urlopen(req, timeout=2.5).read()
        except Exception:
            pass

    threading.Thread(target=_post, daemon=True).start()


class SeatHTTPServer(ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = True

    def __init__(
        self,
        server_address: tuple[str, int],
        app: SeatApplication,
        *,
        request_timeout: float = 15.0,
        max_body_bytes: int = MAX_ENVELOPE_BYTES,
    ):
        self.app = app
        self.request_timeout = float(request_timeout)
        self.max_body_bytes = int(max_body_bytes)
        super().__init__(server_address, SeatRequestHandler)


class SeatRequestHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version = "enroute-seat"
    sys_version = ""

    def setup(self) -> None:
        super().setup()
        self.connection.settimeout(self.server.request_timeout)

    # Deliberately no request logging (no IP, path, headers or bodies).
    def log_message(self, format: str, *args: Any) -> None:
        return None

    def log_error(self, format: str, *args: Any) -> None:
        return None

    def send_error(self, code: int, message: str | None = None, explain: str | None = None) -> None:
        # Never use the default HTML error page (it can include request text).
        self.close_connection = True
        self._write(_plain_error(int(code), "invalid_request"))

    def _write(self, response: HttpResponse) -> None:
        try:
            body = response.body if isinstance(response.body, (bytes, bytearray)) else b""
            self.send_response(int(response.status))
            for key, value in response.headers.items():
                if key.lower() in ("content-length", "connection", "server", "date"):
                    continue
                self.send_header(key, str(value))
            self.send_header("Content-Length", str(len(body)))
            if self.close_connection:
                self.send_header("Connection", "close")
            self.end_headers()
            if self.command != "HEAD":
                self.wfile.write(body)
                self.wfile.flush()
        except (BrokenPipeError, ConnectionResetError, OSError, ValueError):
            self.close_connection = True

    def _drain_rejected_body(self) -> None:
        """Consume a small, already-declared body after an early rejection.

        Closing a socket with unread request bytes can make Windows send RST
        instead of delivering our 413/415 response.  Only modest bodies are
        drained, with a short timeout; a huge or slow upload is closed early.
        """
        raw_length = self.headers.get("Content-Length")
        if not isinstance(raw_length, str) or not raw_length.isascii() or not raw_length.isdigit():
            return
        try:
            length = int(raw_length)
            if length <= 0 or length > self.server.max_body_bytes + 65536:
                return
            self.connection.settimeout(0.25)
            self.rfile.read(length)
        except (OSError, TimeoutError, ValueError):
            pass

    def _dispatch(self, method: str) -> None:
        # One request per connection.  This also bounds clients that send an
        # unexpected GET body on a keep-alive connection (no pipelined bytes
        # can be mistaken for the next request).
        self.close_connection = True
        try:
            parts = urlsplit(self.path)
            path = parts.path if not parts.query and not parts.scheme and not parts.netloc else ""
            action_path = path in ACTION_PATHS.values()
            public_path = path == PUBLIC_KEY_PATH
            if method == "POST" and action_path:
                ctype = self.headers.get("Content-Type", "")
                if _media_type(ctype) != "application/json":
                    self.close_connection = True
                    self._write(_plain_error(415, "unsupported_media_type"))
                    self._drain_rejected_body()
                    return
                if self.headers.get("Transfer-Encoding"):
                    self.close_connection = True
                    self._write(_plain_error(411, "length_required"))
                    return
                raw_length = self.headers.get("Content-Length")
                if raw_length is None:
                    self.close_connection = True
                    self._write(_plain_error(411, "length_required"))
                    return
                try:
                    if not raw_length.isascii() or not raw_length.isdigit():
                        raise ValueError
                    length = int(raw_length)
                except ValueError:
                    self.close_connection = True
                    self._write(_plain_error(400, "invalid_request"))
                    return
                if length > self.server.max_body_bytes:
                    self.close_connection = True
                    self._write(_plain_error(413, "payload_too_large"))
                    self._drain_rejected_body()
                    return
                try:
                    body = self.rfile.read(length) if length else b""
                except (OSError, TimeoutError):
                    self.close_connection = True
                    return
                if len(body) != length:
                    self.close_connection = True
                    self._write(_plain_error(400, "invalid_request"))
                    return
            elif method == "GET" or public_path:
                body = b""
            else:
                body = b""
            xff_values = self.headers.get_all("X-Forwarded-For") or []
            xff = ",".join(xff_values) if xff_values else None
            peer_ip = self.client_address[0] if self.client_address else ""
            client_ip = extract_client_ip(str(peer_ip), xff)
            headers_l = {key.lower(): value for key, value in self.headers.items()}
            response = self.server.app.handle(method, self.path, headers_l, body, client_ip)
            self._write(response)
        except Exception:
            self.close_connection = True
            try:
                self._write(_plain_error(500, "internal_error"))
            except Exception:
                return

    def do_GET(self) -> None:
        self._dispatch("GET")

    def do_POST(self) -> None:
        self._dispatch("POST")

    def do_HEAD(self) -> None:
        self._dispatch("HEAD")

    def do_PUT(self) -> None:
        self._dispatch("PUT")

    def do_DELETE(self) -> None:
        self._dispatch("DELETE")

    def do_PATCH(self) -> None:
        self._dispatch("PATCH")

    def do_OPTIONS(self) -> None:
        self._dispatch("OPTIONS")


def _package_asset() -> Path:
    return Path(__file__).resolve().parent / "assets" / "library_captcha_q8.bin"


def load_config(environ: Mapping[str, str] | None = None) -> ServerConfig:
    env = os.environ if environ is None else environ
    private_path_raw = env.get("ENROUTE_SEAT_PRIVATE_KEY", "").strip()
    if not private_path_raw:
        raise ConfigError("ENROUTE_SEAT_PRIVATE_KEY is required")
    try:
        master_key = parse_master_key(env.get("ENROUTE_SEAT_MASTER_KEY"))
    except StoreConfigError as exc:
        raise ConfigError(str(exc)) from exc
    data_dir = data_dir_from_env(env.get("ENROUTE_SEAT_DATA_DIR", "./data"))
    cache_raw = env.get("ENROUTE_SEAT_CACHE_DIR", "./cache").strip() or "./cache"
    cache_dir = Path(cache_raw).expanduser()
    try:
        cache_dir.mkdir(parents=True, exist_ok=True, mode=0o700)
        os.chmod(cache_dir, 0o700)
    except OSError as exc:
        raise ConfigError("ENROUTE_SEAT_CACHE_DIR is not usable") from exc
    ocr_raw = env.get("ENROUTE_SEAT_OCR_MODEL", "").strip()
    if ocr_raw:
        ocr_path = Path(ocr_raw).expanduser()
    else:
        packaged = _package_asset()
        cached = cache_dir / "library_captcha_q8.bin"
        ocr_path = packaged if packaged.is_file() else cached
    host = env.get("ENROUTE_SEAT_HOST", "127.0.0.1").strip() or "127.0.0.1"
    try:
        loopback = ipaddress.ip_address(host).is_loopback
    except ValueError:
        loopback = host.lower() == "localhost"
    if not loopback:
        raise ConfigError("ENROUTE_SEAT_HOST must be a loopback address")
    try:
        port = int(env.get("ENROUTE_SEAT_PORT", "18091"))
        rate_limit = int(env.get("ENROUTE_SEAT_RATE_LIMIT", str(DEFAULT_RATE_LIMIT)))
        rate_window = float(env.get("ENROUTE_SEAT_RATE_WINDOW", str(DEFAULT_RATE_WINDOW_SECONDS)))
        max_body = int(env.get("ENROUTE_SEAT_MAX_BODY_BYTES", str(MAX_ENVELOPE_BYTES)))
        timeout = float(env.get("ENROUTE_SEAT_REQUEST_TIMEOUT", "15"))
        workers = int(env.get("ENROUTE_SEAT_WORKERS", "2"))
    except ValueError as exc:
        raise ConfigError("invalid numeric environment setting") from exc
    if not (1 <= port <= 65535) or rate_limit < 1 or rate_window <= 0 or not (1024 <= max_body <= MAX_ENVELOPE_BYTES):
        raise ConfigError("environment setting out of range")
    if timeout <= 0 or timeout > 300 or not (1 <= workers <= 8):
        raise ConfigError("environment setting out of range")
    if not host:
        raise ConfigError("invalid host")
    return ServerConfig(
        host=host,
        port=port,
        private_key_path=Path(private_path_raw).expanduser(),
        data_dir=data_dir,
        master_key=master_key,
        cache_dir=cache_dir,
        ocr_model_path=ocr_path,
        max_body_bytes=max_body,
        request_timeout=timeout,
        rate_limit=rate_limit,
        rate_window_seconds=rate_window,
        executor_workers=workers,
    )


def create_runtime(
    config: ServerConfig,
    *,
    portal: PortalClient | None = None,
    ocr: Callable[[bytes], Any] | None = None,
    relogin: Any | None = None,
    now_ms: Callable[[], int] | None = None,
    mono: Callable[[], float] = time.monotonic,
) -> tuple[SeatApplication, SeatScheduler]:
    """Build runtime; refuses startup when key/master/OCR are missing/invalid."""
    try:
        private_key = load_private_key(config.private_key_path)
    except Exception as exc:
        raise ConfigError("ENROUTE_SEAT_PRIVATE_KEY is missing or invalid") from exc
    if not public_key_matches_spki(private_key.public_key(), DEPLOYMENT_SPKI_B64):
        raise ConfigError("ENROUTE_SEAT_PRIVATE_KEY does not match the pinned deployment public key")
    try:
        store = EncryptedJobStore(config.data_dir, config.master_key)
    except StoreConfigError as exc:
        raise ConfigError(str(exc)) from exc
    if ocr is None:
        try:
            from .optical import OpticalOCR, load_model
        except ImportError:
            try:
                from optical import OpticalOCR, load_model
            except ImportError as exc:
                raise ConfigError("OCR requires Pillow and numpy") from exc
        try:
            ocr = OpticalOCR(load_model(config.ocr_model_path))
        except Exception as exc:
            raise ConfigError("OCR model is missing or invalid") from exc
    relogin_coordinator = relogin
    if portal is None:
        portal = PortalClient(ocr=ocr)
        if relogin_coordinator is None:
            # Only the real runtime gets the ordinary CAS login helper.  It is
            # invoked exclusively for jobs that explicitly included the
            # optional unified-login opt-in; its credentials stay encrypted.
            try:
                from .relogin import ReloginCoordinator, ReloginSession
                from .unified_auth import UnifiedAuthClient
            except ImportError:
                from relogin import ReloginCoordinator, ReloginSession
                from unified_auth import UnifiedAuthClient

            auth_client = UnifiedAuthClient()

            def _login_and_bind(username: str, password: str) -> ReloginSession:
                session = auth_client.login(username, password)

                def _activate() -> None:
                    # The portal's captcha and reservation share this jar.
                    if not portal.adopt_cookie_jar(session.cookies):
                        raise RuntimeError("cookie jar adoption failed")

                return ReloginSession(session.token, activate=_activate)

            relogin_coordinator = ReloginCoordinator(_login_and_bind)
    scheduler = SeatScheduler(
        store,
        portal,
        ocr=ocr,
        now_ms=now_ms,
        executor_workers=config.executor_workers,
        relogin=relogin_coordinator,
        portal_factory=lambda: PortalClient(ocr=ocr),
    )
    app = SeatApplication(
        private_key,
        DEPLOYMENT_SPKI_B64,
        scheduler,
        rate_limiter=RateLimiter(config.rate_limit, config.rate_window_seconds, mono=mono),
        now_ms=now_ms,
        mono=mono,
        max_body_bytes=config.max_body_bytes,
    )
    return app, scheduler


def main() -> int:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s %(message)s")
    logger = logging.getLogger("enroute.seat")
    lock: InstanceLock | None = None
    try:
        config = load_config()
        lock = InstanceLock(config.data_dir)
        lock.acquire()
        app, scheduler = create_runtime(config)
        server = SeatHTTPServer(
            (config.host, config.port),
            app,
            request_timeout=config.request_timeout,
            max_body_bytes=config.max_body_bytes,
        )
    except ConfigError as exc:
        logger.error("seat scheduler configuration error: %s", exc)
        if lock is not None:
            lock.release()
        return 2
    except StoreError as exc:
        logger.error("seat scheduler storage/lock error: %s", exc)
        if lock is not None:
            lock.release()
        return 2
    except OSError as exc:
        logger.error("seat scheduler bind error: %s", type(exc).__name__)
        if lock is not None:
            lock.release()
        return 2
    scheduler.start()
    logger.info("seat scheduler listening on %s:%d", config.host, config.port)
    try:
        server.serve_forever(poll_interval=0.5)
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()
        # Drain worker calls before releasing the DATA_DIR lock so a restart
        # cannot overlap with a still-running reservation POST.
        scheduler.stop(wait=True)
        lock.release()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
