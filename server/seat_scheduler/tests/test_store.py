"""Encrypted durable job store: confidentiality, binding, permissions, reload."""

from __future__ import annotations

import base64
import os
import shutil
import stat
import tempfile
import unittest
from pathlib import Path

from crypto_envelope import EnvelopeError, strict_json_loads
from store import (
    EncryptedJobStore,
    InstanceLock,
    StoreConfigError,
    StoreCorruptError,
    StoreWriteError,
    parse_master_key,
    store_from_env,
)

MASTER = bytes(range(32))
JOB = "job-00000001"
SECRET_HASH = "ab" * 32
RECORD = {
    "id": JOB,
    "secretHash": SECRET_HASH,
    "token": "fixture-token-not-real",
    "accNo": 2024000000,
    "state": "scheduled",
    "plan": {"memo": "私密备注", "candidateDevIds": [101, 102]},
}


class StoreTests(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory(prefix="seat_store_test_")
        self.addCleanup(self.tmp.cleanup)
        self.dir = Path(self.tmp.name) / "data"
        self.store = EncryptedJobStore(self.dir, MASTER)

    def raw_file(self, job_id: str = JOB) -> Path:
        return self.dir / (job_id + ".json")

    def test_master_key_parsing(self):
        encoded = base64.urlsafe_b64encode(MASTER).rstrip(b"=").decode()
        self.assertEqual(parse_master_key(encoded), MASTER)
        self.assertEqual(parse_master_key(base64.b64encode(MASTER).decode()), MASTER)
        for bad in [None, "", "AAAA", "!" * 43]:
            with self.subTest(bad=bad):
                with self.assertRaises(StoreConfigError):
                    parse_master_key(bad)
        with self.assertRaises(StoreConfigError):
            EncryptedJobStore(self.dir, b"short")
        env = {"ENROUTE_SEAT_MASTER_KEY": encoded, "ENROUTE_SEAT_DATA_DIR": str(self.dir)}
        self.assertEqual(store_from_env(env).load(JOB), None)
        with self.assertRaises(StoreConfigError):
            store_from_env({"ENROUTE_SEAT_DATA_DIR": str(self.dir)})

    def test_encrypted_at_rest_and_roundtrip(self):
        self.store.save(JOB, RECORD)
        raw = self.raw_file().read_bytes()
        for forbidden in ["fixture-token-not-real", "token", "2024000000", "accNo", "私密备注", "secretHash"]:
            self.assertNotIn(forbidden.encode("utf-8"), raw)
        outer = strict_json_loads(raw)
        self.assertEqual(set(outer), {"v", "iv", "ct"})
        self.assertEqual(outer["v"], 1)
        self.assertEqual(len(base64.b64decode(outer["iv"])), 12)
        # A second save uses a fresh IV and indistinguishable ciphertext.
        self.store.save(JOB, RECORD)
        raw2 = self.raw_file().read_bytes()
        self.assertNotEqual(raw, raw2)
        self.assertEqual(self.store.load(JOB), RECORD)
        self.assertIsNone(self.store.load("job-missing"))

    def test_same_plaintext_under_other_master_fails(self):
        self.store.save(JOB, RECORD)
        other = EncryptedJobStore(self.dir, bytes([9]) * 32)
        with self.assertRaises(StoreCorruptError):
            other.load(JOB)
        with self.assertRaises(StoreConfigError):
            EncryptedJobStore(self.dir, b"bad")

    def test_tamper_and_aad_job_binding(self):
        self.store.save(JOB, RECORD)
        other_id = "job-00000002"
        shutil.copyfile(self.raw_file(), self.raw_file(other_id))
        # The same ciphertext cannot be replayed under another job id.
        with self.assertRaises(StoreCorruptError):
            self.store.load(other_id)
        raw = bytearray(self.raw_file().read_bytes())
        raw[-3] ^= 1
        self.raw_file().write_bytes(raw)
        with self.assertRaises(StoreCorruptError):
            self.store.load(JOB)
        self.raw_file().write_bytes(b"not-json")
        with self.assertRaises(StoreCorruptError):
            self.store.load(JOB)

    def test_validation_names_and_missing(self):
        for bad_id in ["../escape", "", "bad/slash"]:
            with self.subTest(bad_id=bad_id):
                with self.assertRaises(ValueError):
                    self.store.save(bad_id, RECORD)
        with self.assertRaises(StoreWriteError):
            self.store.save(JOB, {"x": float("nan")})
        self.store.save(JOB, {"id": JOB})
        self.store.delete(JOB)
        self.assertIsNone(self.store.load(JOB))
        self.store.delete(JOB)  # idempotent

    def test_listing_and_reopen(self):
        for n in (3, 1, 2):
            job_id = f"job-0000000{n}"
            self.store.save(job_id, {"id": job_id, "n": n})
        (self.dir / "unrelated.txt").write_text("ignore", encoding="utf-8")
        self.assertEqual(self.store.list_job_ids(), ["job-00000001", "job-00000002", "job-00000003"])
        self.assertEqual([p["n"] for _, p in self.store.load_all()], [1, 2, 3])
        reopened = EncryptedJobStore(self.dir, MASTER)
        self.assertEqual(reopened.load(JOB), {"id": JOB, "n": 1})
        self.store.save(JOB, {"id": JOB, "n": 99})
        self.assertEqual(reopened.load(JOB), {"id": JOB, "n": 99})
        self.assertEqual([p.name for p in self.dir.glob("*.tmp")], [])

    @unittest.skipIf(os.name == "nt", "POSIX mode bits are not ACLs on Windows")
    def test_modes_on_posix(self):
        self.assertEqual(stat.S_IMODE(self.dir.stat().st_mode), 0o700)
        self.store.save(JOB, RECORD)
        self.assertEqual(stat.S_IMODE(self.raw_file().stat().st_mode), 0o600)


class InstanceLockTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory(prefix="seat_lock_test_")
        self.addCleanup(tmp.cleanup)
        self.dir = Path(tmp.name) / "data"

    def test_second_holder_refused_and_release_allows_reacquire(self):
        first = InstanceLock(self.dir)
        second = InstanceLock(self.dir)
        first.acquire()
        self.addCleanup(first.release)
        self.assertTrue(first.held)
        with self.assertRaises(StoreWriteError):
            second.acquire()
        self.assertFalse(second.held)
        first.release()
        second.acquire()
        self.assertTrue(second.held)
        second.release()
        self.assertFalse(second.held)
        third = InstanceLock(self.dir)
        with third:
            self.assertTrue(third.held)
        self.assertFalse(third.held)

    def test_lock_file_is_not_a_job_record(self):
        with InstanceLock(self.dir):
            store = EncryptedJobStore(self.dir, MASTER)
            self.assertEqual(store.list_job_ids(), [])


if __name__ == "__main__":
    unittest.main()
