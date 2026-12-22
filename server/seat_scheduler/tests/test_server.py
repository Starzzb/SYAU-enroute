"""HTTP integration tests over loopback with fake portal/OCR and ephemeral keys."""

from __future__ import annotations

import base64
import copy
import http.client
import json
import tempfile
import threading
import unittest
import uuid
from pathlib import Path

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa

from crypto_envelope import (
    KID,
    build_request_envelope,
    open_response,
    public_spki_b64,
)
from helpers import (
    MASTER_KEY,
    NOW_MS,
    Clock,
    FakePortal,
    Harness,
    make_create_body,
    make_secret,
)
from server import (
    API_PREFIX,
    PUBLIC_KEY_PATH,
    ConfigError,
    RateLimiter,
    SeatApplication,
    SeatHTTPServer,
    create_runtime,
    extract_client_ip,
    load_config,
)

DAY_MS = 24 * 60 * 60 * 1000
TEST_TICKET_ID = "job-00000001"


class Mono:
    def __init__(self, start: float = 100.0):
        self.now = float(start)

    def __call__(self) -> float:
        return self.now

    def advance(self, seconds: float) -> None:
        self.now += float(seconds)


class ServerIntegrationBase(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        # Test-only key: never the deployment private key.
        cls.private_key = rsa.generate_private_key(public_exponent=65537, key_size=3072)
        cls.public_key = cls.private_key.public_key()
        cls.public_b64 = public_spki_b64(cls.public_key)

    def setUp(self):
        self.h = Harness()
        self.addCleanup(self.h.cleanup)
        self.mono = Mono()

    def start_server(self, app=None, *, rate_limit=1000, rate_window=60.0):
        if app is None:
            app = SeatApplication(
                self.private_key,
                self.public_b64,
                self.h.scheduler,
                rate_limiter=RateLimiter(rate_limit, rate_window, mono=self.mono),
                now_ms=self.h.clock,
                mono=self.mono,
            )
        server = SeatHTTPServer(("127.0.0.1", 0), app, request_timeout=3.0)
        thread = threading.Thread(
            target=server.serve_forever, kwargs={"poll_interval": 0.02}, daemon=True
        )
        thread.start()

        def stop():
            server.shutdown()
            server.server_close()
            thread.join(timeout=3.0)

        self.addCleanup(stop)
        self.app = app
        self.server = server
        self.port = server.server_address[1]
        return server

    def http(self, method, path, body=None, headers=None):
        headers = dict(headers or {})
        if body is not None and not any(k.lower() == "content-type" for k in headers):
            headers["Content-Type"] = "application/json; charset=utf-8"
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=5)
        try:
            conn.request(method, path, body=body, headers=headers)
            response = conn.getresponse()
            data = response.read()
            lowered = {k.lower(): v for k, v in response.getheaders()}
            return response.status, lowered, data
        finally:
            conn.close()

    def post_envelope(self, action, envelope, *, path=None, headers=None):
        raw = json.dumps(envelope, separators=(",", ":")).encode("utf-8")
        return self.http("POST", path or (API_PREFIX + action), raw, headers)

    def call(self, action, body, **build_overrides):
        envelope, cek = build_request_envelope(
            self.public_key, action, body, **build_overrides
        )
        status, headers, raw = self.post_envelope(action, envelope)
        self.assertEqual(status, 200)
        decoded = json.loads(raw.decode("utf-8"))
        payload = open_response(cek, action, envelope["n"], decoded)
        return payload, decoded, raw, envelope, cek


class PublicAndConfigTests(ServerIntegrationBase):
    def test_public_key_plaintext_prefix_and_methods(self):
        self.start_server()
        status, headers, raw = self.http("GET", PUBLIC_KEY_PATH)
        self.assertEqual(status, 200)
        body = json.loads(raw)
        self.assertEqual(set(body), {"kid", "v", "alg", "publicKey"})
        self.assertEqual(body["kid"], KID)
        self.assertEqual(body["v"], 1)
        self.assertEqual(body["publicKey"], self.public_b64)
        self.assertTrue(body["alg"])
        self.assertNotIn("private", raw.lower().decode("ascii", "ignore"))
        # No accidental alternate prefix or wrong method.
        self.assertEqual(self.http("GET", "/api/seat/v1/create")[0], 405)
        self.assertEqual(self.http("POST", "/api/seat/v1/public-key", b"{}")[0], 405)
        self.assertEqual(self.http("GET", "/create")[0], 404)
        self.assertEqual(self.http("GET", "/api/seat/v1/unknown")[0], 404)
        # HEAD is not silently treated as GET.
        self.assertEqual(self.http("HEAD", PUBLIC_KEY_PATH)[0], 405)

    def test_default_config_loopback_18091_and_required_secrets(self):
        with tempfile.TemporaryDirectory(prefix="seat_cfg_") as tmp:
            root = Path(tmp)
            env = {
                "ENROUTE_SEAT_PRIVATE_KEY": str(root / "private.pem"),
                "ENROUTE_SEAT_MASTER_KEY": base64.urlsafe_b64encode(MASTER_KEY).rstrip(b"=").decode("ascii"),
                "ENROUTE_SEAT_DATA_DIR": str(root / "data"),
                "ENROUTE_SEAT_CACHE_DIR": str(root / "cache"),
            }
            config = load_config(env)
            self.assertEqual(config.host, "127.0.0.1")
            self.assertEqual(config.port, 18091)
            self.assertEqual(config.master_key, MASTER_KEY)
            self.assertTrue(config.ocr_model_path.is_file())
            for missing in ("ENROUTE_SEAT_PRIVATE_KEY", "ENROUTE_SEAT_MASTER_KEY"):
                bad = dict(env)
                bad.pop(missing)
                with self.assertRaises(ConfigError):
                    load_config(bad)
            bad = dict(env)
            bad["ENROUTE_SEAT_MASTER_KEY"] = "not-a-key"
            with self.assertRaises(ConfigError):
                load_config(bad)
            bad = dict(env)
            bad["ENROUTE_SEAT_PORT"] = "70000"
            with self.assertRaises(ConfigError):
                load_config(bad)
            for non_loopback in ("0.0.0.0", "192.0.2.10", "::", "example.invalid"):
                bad = dict(env)
                bad["ENROUTE_SEAT_HOST"] = non_loopback
                with self.assertRaises(ConfigError):
                    load_config(bad)

    def test_runtime_refuses_private_key_not_matching_pinned_public_key(self):
        with tempfile.TemporaryDirectory(prefix="seat_cfg_") as tmp:
            root = Path(tmp)
            pem = root / "private.pem"
            pem.write_bytes(
                self.private_key.private_bytes(
                    serialization.Encoding.PEM,
                    serialization.PrivateFormat.PKCS8,
                    serialization.NoEncryption(),
                )
            )
            env = {
                "ENROUTE_SEAT_PRIVATE_KEY": str(pem),
                "ENROUTE_SEAT_MASTER_KEY": base64.urlsafe_b64encode(MASTER_KEY).rstrip(b"=").decode("ascii"),
                "ENROUTE_SEAT_DATA_DIR": str(root / "data"),
                "ENROUTE_SEAT_CACHE_DIR": str(root / "cache"),
            }
            config = load_config(env)
            with self.assertRaises(ConfigError):
                create_runtime(config)

    def test_forwarded_for_is_trusted_only_from_loopback(self):
        # nginx appends the address it observed on the right; the leftmost
        # entry came from the client and must not be able to pick a bucket.
        self.assertEqual(extract_client_ip("127.0.0.1", "203.0.113.99, 198.51.100.7"), "198.51.100.7")
        self.assertEqual(extract_client_ip("127.0.0.1", "198.51.100.7, garbage"), "198.51.100.7")
        self.assertEqual(extract_client_ip("::1", "203.0.113.8"), "203.0.113.8")
        self.assertEqual(extract_client_ip("::ffff:127.0.0.1", "203.0.113.9"), "203.0.113.9")
        # A non-loopback TCP peer cannot choose its rate-limit bucket via XFF.
        self.assertEqual(extract_client_ip("192.0.2.5", "203.0.113.8"), "192.0.2.5")
        self.assertEqual(extract_client_ip("127.0.0.1", "not-an-ip"), "127.0.0.1")
        self.assertEqual(extract_client_ip("127.0.0.1", None), "127.0.0.1")


class EncryptedHttpTests(ServerIntegrationBase):
    def test_client_ticket_create_status_cancel_end_to_end(self):
        self.start_server()
        secret = make_secret(0x5A)
        token = "fixture-token-not-real-9f2b"
        body = make_create_body(now=self.h.clock.now, job_id=TEST_TICKET_ID, secret=secret, token=token, candidates=[101])
        payload, decoded_response, raw, request_envelope, _ = self.call("create", body)
        self.assertEqual(payload, {"ok": True, "job": {"id": TEST_TICKET_ID, "state": "scheduled", "runAt": NOW_MS}})
        self.assertEqual(set(decoded_response), {"v", "kid", "iv", "ct"})
        self.assertEqual(set(request_envelope), {"v", "kid", "ek", "n", "iv", "ct"})
        self.assertNotIn(token.encode(), raw)
        self.assertNotIn(b"scheduled", raw)
        self.assertNotIn(TEST_TICKET_ID.encode(), raw)
        self.assertNotIn(secret.encode(), raw)
        self.assertEqual(len(self.h.portal.list_calls), 0)
        raw_record = (self.h.data_dir / (TEST_TICKET_ID + ".json")).read_bytes()
        self.assertNotIn(token.encode(), raw_record)
        self.assertNotIn(secret.encode(), raw_record)

        status_body = {"ts": self.h.clock.now, "jobId": TEST_TICKET_ID, "jobSecret": secret}
        job, _, status_raw, _, _ = self.call("status", status_body)
        self.assertTrue(job["ok"])
        self.assertEqual(job["job"]["id"], TEST_TICKET_ID)
        self.assertEqual(job["job"]["state"], "scheduled")
        self.assertEqual(job["job"]["total"], 1)
        self.assertEqual(job["job"]["attempts"], [])
        for forbidden in ("token", "jobSecret", "secret", "plan", "accNo", "secretHash"):
            self.assertNotIn(forbidden, job["job"])
        self.assertNotIn(token.encode(), status_raw)
        self.assertNotIn(secret.encode(), status_raw)

        canceled, _, _, _, _ = self.call("cancel", status_body)
        self.assertEqual(canceled["job"]["state"], "canceled")
        self.assertEqual(self.h.store.load(TEST_TICKET_ID)["state"], "canceled")
        self.assertEqual(self.h.scheduler.run_due_once(NOW_MS), [])
        self.assertEqual(self.h.portal.list_calls, [])
        # Unknown job and wrong secret both collapse to the same encrypted error.
        for bad_id, bad_secret in ((TEST_TICKET_ID, make_secret(0x5B)), ("job-unknown", secret)):
            bad, _, _, _, _ = self.call("status", {"ts": NOW_MS, "jobId": bad_id, "jobSecret": bad_secret})
            self.assertEqual(bad, {"ok": False, "error": "not_found"})

    def test_server_minted_ticket_over_http_then_real_state_machine_success(self):
        self.start_server()
        body = make_create_body(now=self.h.clock.now, candidates=[101, 102], memo="fixture")
        body.pop("jobId")
        body.pop("jobSecret")
        created, _, _, _, _ = self.call("create", body)
        job = created["job"]
        self.assertEqual(job["state"], "scheduled")
        self.assertEqual(str(uuid.UUID(job["id"])), job["id"])
        self.assertEqual(uuid.UUID(job["id"]).version, 4)
        self.assertRegex(job["secret"], r"^[A-Za-z0-9_-]{43}$")
        self.assertEqual(self.h.portal.list_calls, [])

        self.assertEqual(self.h.scheduler.run_due_once(NOW_MS), [job["id"]])
        self.assertEqual(len(self.h.portal.submit_calls), 1)
        status_body = {"ts": self.h.clock.now, "jobId": job["id"], "jobSecret": job["secret"]}
        state, _, raw, _, _ = self.call("status", status_body)
        self.assertEqual(state["job"]["state"], "success")
        self.assertEqual(state["job"]["message"], "预约成功")
        self.assertTrue(any(a["outcome"] == "accepted" for a in state["job"]["attempts"]))
        self.assertNotIn(job["secret"].encode(), raw)
        self.assertNotIn(b"fixture-token-not-real", raw)
        # A status call never triggers a second booking.
        self.call("status", status_body)
        self.assertEqual(len(self.h.portal.submit_calls), 1)

    def test_replay_wrong_kid_wrong_action_and_tamper(self):
        self.start_server()
        status_body = {"ts": NOW_MS, "jobId": TEST_TICKET_ID, "jobSecret": make_secret(0x5A)}
        envelope, cek = build_request_envelope(
            self.public_key, "create", make_create_body(now=NOW_MS)
        )
        raw_request = json.dumps(envelope, separators=(",", ":")).encode("utf-8")
        status, headers, raw = self.post_envelope("create", envelope)
        self.assertEqual(status, 200)
        self.assertTrue(open_response(cek, "create", envelope["n"], json.loads(raw))["ok"])

        # Replaying the identical authenticated envelope is refused in-band.
        status, headers, raw = self.post_envelope("create", envelope)
        self.assertEqual(status, 200)
        replay = open_response(cek, "create", envelope["n"], json.loads(raw))
        self.assertEqual(replay, {"ok": False, "error": "invalid_nonce"})
        self.assertEqual(self.h.store.list_job_ids(), [TEST_TICKET_ID])

        # Wrong kid is rejected before CEK recovery (plaintext 400).
        wrong_kid, _ = build_request_envelope(
            self.public_key, "status", status_body, kid="seat-other"
        )
        status, _, raw = self.post_envelope("status", wrong_kid)
        self.assertEqual(status, 400)
        self.assertEqual(json.loads(raw), {"ok": False, "error": "bad_envelope"})

        # Wrong action path: authenticated shape but AAD mismatch -> encrypted error.
        wrong_path, cek2 = build_request_envelope(self.public_key, "create", make_create_body(now=NOW_MS, job_id="job-00000002", secret=make_secret(0x5C)))
        status, _, raw = self.post_envelope("status", wrong_path, path=PREFIX_STATUS)
        self.assertEqual(status, 200)
        err = open_response(cek2, "status", wrong_path["n"], json.loads(raw))
        self.assertEqual(err, {"ok": False, "error": "bad_envelope"})
        self.assertEqual(self.h.store.list_job_ids(), [TEST_TICKET_ID])

        # Tampered ciphertext is refused, and because it was not authenticated
        # it does not consume the nonce: the original still works once.
        good_status, cek3 = build_request_envelope(self.public_key, "status", status_body)
        tampered = copy.deepcopy(good_status)
        ct = bytearray(base64.b64decode(tampered["ct"]))
        ct[-1] ^= 0x01
        tampered["ct"] = base64.b64encode(ct).decode("ascii")
        status, _, raw = self.post_envelope("status", tampered)
        self.assertEqual(status, 200)
        err = open_response(cek3, "status", good_status["n"], json.loads(raw))
        self.assertEqual(err, {"ok": False, "error": "bad_envelope"})
        status, _, raw = self.post_envelope("status", good_status)
        self.assertEqual(status, 200)
        ok = open_response(cek3, "status", good_status["n"], json.loads(raw))
        self.assertTrue(ok["ok"])
        self.assertEqual(ok["job"]["state"], "scheduled")

    def test_stale_timestamp_and_bad_body_are_encrypted_errors(self):
        self.start_server()
        # App-level timestamp (inside encrypted body) is outside ±120000 ms.
        stale = make_create_body(now=NOW_MS - 120_001)
        # Envelope timestamp is added by build_request_envelope with its own now.
        payload, _, _, _, _ = self.call("create", stale)
        self.assertEqual(payload, {"ok": False, "error": "invalid_request"})
        # Limits are enforced before any job exists.
        for candidates in ([], list(range(1, 14)), [101, 101], [True], ["101"], [0], [-1]):
            body = make_create_body(now=NOW_MS, candidates=candidates)
            payload, _, _, _, _ = self.call("create", body)
            self.assertEqual(payload, {"ok": False, "error": "invalid_plan"})
        for memo in ("x" * 51, "x" * 1000):
            payload, _, _, _, _ = self.call("create", make_create_body(now=NOW_MS, memo=memo))
            self.assertEqual(payload, {"ok": False, "error": "invalid_plan"})
        self.assertEqual(self.h.store.list_job_ids(), [])

    def test_http_limits_content_type_and_rate_limit_by_xff(self):
        self.start_server(rate_limit=2, rate_window=60.0)
        status, headers, raw = self.http("POST", API_PREFIX + "create", b"{}", {"Content-Type": "text/plain"})
        self.assertEqual(status, 415)
        self.assertEqual(json.loads(raw), {"ok": False, "error": "unsupported_media_type"})
        big = b"{" + b" " * 65536 + b"}"
        status, _, raw = self.http("POST", API_PREFIX + "create", big, {"Content-Type": "application/json"})
        self.assertEqual(status, 413)
        self.assertEqual(json.loads(raw), {"ok": False, "error": "payload_too_large"})
        status, _, raw = self.http("POST", API_PREFIX + "create", b"not-json", {"Content-Type": "application/json"})
        self.assertEqual(status, 400)
        self.assertEqual(json.loads(raw), {"ok": False, "error": "invalid_request"})

        for _ in range(2):
            status, _, _ = self.http("GET", PUBLIC_KEY_PATH, headers={"X-Forwarded-For": "203.0.113.50"})
            self.assertEqual(status, 200)
        status, _, raw = self.http("GET", PUBLIC_KEY_PATH, headers={"X-Forwarded-For": "203.0.113.50"})
        self.assertEqual(status, 429)
        self.assertEqual(json.loads(raw), {"ok": False, "error": "too_many_requests"})
        # A different forwarded client has its own bucket.
        self.assertEqual(self.http("GET", PUBLIC_KEY_PATH, headers={"X-Forwarded-For": "203.0.113.51"})[0], 200)
        self.mono.advance(60.1)
        self.assertEqual(self.http("GET", PUBLIC_KEY_PATH, headers={"X-Forwarded-For": "203.0.113.50"})[0], 200)


PREFIX_STATUS = API_PREFIX + "status"


if __name__ == "__main__":
    unittest.main()
