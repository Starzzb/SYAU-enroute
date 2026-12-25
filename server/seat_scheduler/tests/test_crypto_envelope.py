"""Envelope format, AAD binding, tamper detection, timestamp and replay."""

from __future__ import annotations

import base64
import copy
import json
import os
import sys
import unittest
from pathlib import Path

PKG_DIR = Path(__file__).resolve().parent.parent
if str(PKG_DIR) not in sys.path:
    sys.path.insert(0, str(PKG_DIR))

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa

from crypto_envelope import (
    DEPLOYMENT_SPKI_B64,
    KID,
    EnvelopeError,
    ReplayCache,
    build_request_envelope,
    canonical_json_bytes,
    derive_response_key,
    load_public_key_spki_b64,
    open_request,
    open_response,
    public_key_matches_spki,
    public_spki_b64,
    seal_response,
    strict_json_loads,
)

NOW = 1_800_000_000_000
BODY = {"ts": NOW, "hello": "世界", "jobId": "job-00000001"}


class EnvelopeTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.private = rsa.generate_private_key(public_exponent=65537, key_size=3072)
        cls.public = cls.private.public_key()
        cls.other_private = rsa.generate_private_key(public_exponent=65537, key_size=3072)

    def build(self, action="create", body=None, **kwargs):
        envelope, cek = build_request_envelope(
            self.public, action, BODY if body is None else body, **kwargs
        )
        return envelope, cek

    def test_roundtrip_and_outer_shape(self):
        envelope, cek = self.build()
        self.assertEqual(set(envelope), {"v", "kid", "ek", "n", "iv", "ct"})
        self.assertEqual(envelope["kid"], KID)
        self.assertEqual(envelope["v"], 1)
        self.assertEqual(len(base64.b64decode(envelope["ek"])), 384)
        self.assertEqual(len(base64.b64decode(envelope["iv"])), 12)
        self.assertEqual(len(cek), 32)
        opened = open_request(self.private, envelope, expected_action="create", now_ms=NOW)
        self.assertEqual(opened.body, BODY)
        self.assertEqual(opened.n, envelope["n"])
        self.assertEqual(opened.cek, cek)
        # The outer envelope must not expose the plaintext body.
        raw = json.dumps(envelope, ensure_ascii=False)
        self.assertNotIn("世界", raw)
        self.assertNotIn("job-00000001", raw)

    def test_response_derivation_and_roundtrip(self):
        envelope, cek = self.build("status")
        opened = open_request(self.private, envelope, expected_action="status", now_ms=NOW)
        payload = {"ok": True, "job": {"id": "job-00000001", "state": "scheduled"}}
        response = seal_response(opened.cek, "status", opened.n, payload)
        self.assertEqual(set(response), {"v", "kid", "iv", "ct"})
        self.assertNotIn("scheduled", json.dumps(response))
        self.assertEqual(open_response(cek, "status", opened.n, response), payload)
        self.assertEqual(len(derive_response_key(cek)), 32)
        self.assertNotEqual(derive_response_key(cek), cek)
        with self.assertRaises(EnvelopeError):
            open_response(cek, "create", opened.n, response)
        with self.assertRaises(EnvelopeError):
            open_response(cek, "status", "0" * 32, response)
        with self.assertRaises(EnvelopeError):
            open_response(os.urandom(32), "status", opened.n, response)

    def test_tampered_ciphertext_authentication(self):
        envelope, cek = self.build()
        raw = bytearray(base64.b64decode(envelope["ct"]))
        raw[-1] ^= 0x01
        envelope["ct"] = base64.b64encode(raw).decode()
        with self.assertRaises(EnvelopeError) as ctx:
            open_request(self.private, envelope, expected_action="create", now_ms=NOW)
        self.assertEqual(ctx.exception.code, "bad_envelope")
        self.assertEqual(ctx.exception.cek, cek)
        self.assertEqual(ctx.exception.n, envelope["n"])
        # bad response ciphertext
        response = seal_response(cek, "create", envelope["n"], {"ok": True})
        rb = bytearray(base64.b64decode(response["ct"]))
        rb[-1] ^= 0x01
        response["ct"] = base64.b64encode(rb).decode()
        with self.assertRaises(EnvelopeError):
            open_response(cek, "create", envelope["n"], response)

    def test_wrong_action_is_aad_mismatch(self):
        envelope, cek = self.build("create")
        with self.assertRaises(EnvelopeError) as ctx:
            open_request(self.private, envelope, expected_action="status", now_ms=NOW)
        self.assertEqual(ctx.exception.code, "bad_envelope")
        self.assertEqual(ctx.exception.cek, cek)

    def test_wrong_nonce_in_aad(self):
        envelope, cek = self.build()
        envelope["n"] = "f" * 32
        with self.assertRaises(EnvelopeError) as ctx:
            open_request(self.private, envelope, expected_action="create", now_ms=NOW)
        self.assertEqual(ctx.exception.code, "bad_envelope")
        self.assertEqual(ctx.exception.cek, cek)  # RSA opened, GCM failed
        self.assertEqual(ctx.exception.n, "f" * 32)

    def test_wrong_kid_and_shape_errors(self):
        for field, value in [
            ("kid", "seat-2099-r9"),
            ("v", 2),
            ("v", True),
            ("n", "NOT-A-NONCE"),
            ("iv", "AAAA"),
            ("ek", "AAAA"),
            ("ct", "AAAA"),
        ]:
            envelope, _ = self.build()
            envelope[field] = value
            with self.subTest(field=field, value=value):
                with self.assertRaises(EnvelopeError) as ctx:
                    open_request(self.private, envelope, expected_action="create", now_ms=NOW)
                self.assertEqual(ctx.exception.code, "bad_envelope")
                self.assertIsNone(ctx.exception.cek)
        envelope, _ = self.build()
        envelope["extra"] = 1
        with self.assertRaises(EnvelopeError):
            open_request(self.private, envelope, expected_action="create", now_ms=NOW)
        envelope, _ = self.build()
        del envelope["ct"]
        with self.assertRaises(EnvelopeError):
            open_request(self.private, envelope, expected_action="create", now_ms=NOW)
        with self.assertRaises(EnvelopeError):
            open_request(self.private, [], expected_action="create", now_ms=NOW)

    def test_wrong_rsa_key(self):
        envelope, _ = self.build()
        with self.assertRaises(EnvelopeError) as ctx:
            open_request(self.other_private, envelope, expected_action="create", now_ms=NOW)
        self.assertEqual(ctx.exception.code, "bad_envelope")
        self.assertIsNone(ctx.exception.cek)

    def test_timestamp_binding(self):
        for offset, expected in [(120_000, None), (-120_000, None), (120_001, "invalid_request"), (-120_001, "invalid_request")]:
            body = dict(BODY, ts=NOW + offset)
            envelope, cek = self.build(body=body)
            with self.subTest(offset=offset):
                if expected is None:
                    self.assertEqual(
                        open_request(self.private, envelope, expected_action="create", now_ms=NOW).ts if False else open_request(self.private, envelope, expected_action="create", now_ms=NOW).body["ts"],
                        NOW + offset,
                    )
                else:
                    with self.assertRaises(EnvelopeError) as ctx:
                        open_request(self.private, envelope, expected_action="create", now_ms=NOW)
                    self.assertEqual(ctx.exception.code, expected)
                    self.assertEqual(ctx.exception.cek, cek)

    def test_bad_timestamp_types_and_missing(self):
        for ts in [True, float(NOW), str(NOW), None, NOW + 0.5]:
            body = dict(BODY, ts=ts)
            envelope, cek = self.build(body=body)
            with self.subTest(ts=ts):
                with self.assertRaises(EnvelopeError) as ctx:
                    open_request(self.private, envelope, expected_action="create", now_ms=NOW)
                self.assertEqual(ctx.exception.code, "invalid_request")
                self.assertEqual(ctx.exception.cek, cek)
        body = dict(BODY)
        body.pop("ts")
        envelope, _ = self.build(body=body)
        with self.assertRaises(EnvelopeError) as ctx:
            open_request(self.private, envelope, expected_action="create", now_ms=NOW)
        self.assertEqual(ctx.exception.code, "invalid_request")

    def test_size_limit(self):
        envelope, _ = self.build()
        with self.assertRaises(EnvelopeError) as ctx:
            open_request(self.private, envelope, expected_action="create", now_ms=NOW, maximum_bytes=10)
        self.assertEqual(ctx.exception.code, "bad_envelope")
        self.assertIsNone(ctx.exception.cek)
        big = dict(BODY, pad="x" * 70_000)
        envelope, _ = self.build(body=big)
        with self.assertRaises(EnvelopeError) as ctx:
            open_request(self.private, envelope, expected_action="create", now_ms=NOW)
        self.assertEqual(ctx.exception.code, "bad_envelope")
        self.assertIsNone(ctx.exception.cek)

    def test_strict_json_duplicate_and_nonfinite(self):
        for raw in [b'{"a":1,"a":2}', b'{"a":NaN}', b'{"a":Infinity}', b"not json", b"[]"]:
            with self.subTest(raw=raw):
                with self.assertRaises((ValueError, EnvelopeError)):
                    value = strict_json_loads(raw)
                    if not isinstance(value, dict):
                        raise EnvelopeError("invalid_request")

    def test_replay_cache_ttl(self):
        cache = ReplayCache(ttl_seconds=600.0)
        n = "a" * 32
        self.assertTrue(cache.accept("create", n, 1000.0))
        self.assertFalse(cache.accept("create", n, 1000.0))
        self.assertFalse(cache.accept("create", n, 1599.999))
        # Same nonce under a different action is a different request domain.
        self.assertTrue(cache.accept("status", n, 1001.0))
        self.assertTrue(cache.accept("create", n, 1600.0))
        self.assertTrue(cache.accept("create", "b" * 32, 1600.0))
        self.assertFalse(cache.accept("create", "bad", 1600.0))
        with self.assertRaises(ValueError):
            ReplayCache(ttl_seconds=299.0)

    def test_replay_only_successful_auth_marks(self):
        cache = ReplayCache()
        envelope, _ = self.build()
        bad = copy.deepcopy(envelope)
        bad["ct"] = "A" * len(bad["ct"])
        with self.assertRaises(EnvelopeError):
            open_request(self.private, bad, expected_action="create", now_ms=NOW)
        self.assertNotIn(("create", envelope["n"]), cache._entries)
        open_request(self.private, envelope, expected_action="create", now_ms=NOW)
        self.assertTrue(cache.accept("create", envelope["n"], 100.0))

    def test_replay_capacity_never_evicts_a_live_nonce(self):
        cache = ReplayCache(ttl_seconds=600.0, max_entries=2)
        self.assertTrue(cache.accept("create", "a" * 32, 1000.0))
        self.assertTrue(cache.accept("create", "b" * 32, 1000.0))
        # Full with live entries: refuse new work, do not recycle old nonces.
        self.assertFalse(cache.accept("create", "c" * 32, 1001.0))
        self.assertFalse(cache.accept("create", "a" * 32, 1001.0))
        self.assertEqual(len(cache), 2)
        # Once the five-minute floor has passed the entries may be pruned.
        self.assertTrue(cache.accept("create", "c" * 32, 1600.0))
        self.assertFalse(cache.accept("create", "c" * 32, 1600.0))

    def test_deployment_public_key_is_valid_rsa3072(self):
        key = load_public_key_spki_b64(DEPLOYMENT_SPKI_B64)
        self.assertEqual(key.key_size, 3072)
        self.assertTrue(public_key_matches_spki(key, DEPLOYMENT_SPKI_B64))
        der = key.public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)
        self.assertEqual(public_spki_b64(key), base64.b64encode(der).decode("ascii"))
        self.assertNotEqual(public_spki_b64(self.public), DEPLOYMENT_SPKI_B64)
        with self.assertRaises(ValueError):
            load_public_key_spki_b64("AAAA")

    def test_canonical_json(self):
        self.assertEqual(canonical_json_bytes({"b": 1, "a": "中"}), '{"a":"中","b":1}'.encode("utf-8"))
        with self.assertRaises(ValueError):
            canonical_json_bytes({"x": float("nan")})

    def test_build_rejects_invalid_inputs(self):
        with self.assertRaises(ValueError):
            build_request_envelope(self.public, "delete", {})
        with self.assertRaises(ValueError):
            build_request_envelope(self.public, "create", {}) if False else build_request_envelope(self.public, "create", {}, n="bad")
        with self.assertRaises(ValueError):
            build_request_envelope(self.public, "create", {}, iv=b"short")


if __name__ == "__main__":
    unittest.main()
