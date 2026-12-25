"""Weight format, normalization and (when Pillow+numpy exist) real OCR fixtures."""

from __future__ import annotations

import struct
import unittest

from helpers import APP_ASSET, FIXTURE_DIR, PACKAGE_ASSET

from optical import (
    EXPECTED_FILE_BYTES,
    EXPECTED_FLOATS,
    MAGIC,
    ModelFormatError,
    normalize_captcha,
)

try:
    import numpy as np
    HAVE_NUMPY = True
except Exception:  # pragma: no cover - exercised only on minimal hosts
    np = None
    HAVE_NUMPY = False

try:
    from PIL import Image
    HAVE_PIL = True
except Exception:  # pragma: no cover
    Image = None
    HAVE_PIL = False

if HAVE_NUMPY:
    from optical import load_model, load_model_bytes, load_ocr, recognize_jpeg, recognize_rgb


class NormalizationTests(unittest.TestCase):
    def test_four_character_ascii_only(self):
        self.assertEqual(normalize_captcha(" kf30 "), "KF30")
        self.assertEqual(normalize_captcha("EFG6"), "EFG6")
        self.assertEqual(normalize_captcha("0000"), "0000")
        for bad in ["ABC", "ABCDE", "AB-D", "AB D", "ＡＢＣＤ", "AB中D", "", None, 1234, b"ABCD"]:
            with self.subTest(bad=bad):
                self.assertIsNone(normalize_captcha(bad))

    def test_packaged_weight_file_shape(self):
        self.assertEqual(EXPECTED_FLOATS, 483_092)
        self.assertEqual(EXPECTED_FILE_BYTES, 484_324)
        self.assertEqual(len(MAGIC), 8)
        with PACKAGE_ASSET.open("rb") as handle:
            header = handle.read(12)
            size = handle.seek(0, 2)
        self.assertEqual(size, EXPECTED_FILE_BYTES)
        self.assertEqual(header[:8], b"SYAUCQ03")
        self.assertEqual(struct.unpack_from("<I", header, 8)[0], 16)
        # The server ships its own packaged weight file, so deployment and
        # tests stay independent of the Android source tree.  If the App asset
        # is present in this checkout, also guard against model drift.
        if APP_ASSET.exists():
            self.assertEqual(len(APP_ASSET.read_bytes()), EXPECTED_FILE_BYTES)
            self.assertEqual(PACKAGE_ASSET.read_bytes(), APP_ASSET.read_bytes())


@unittest.skipUnless(HAVE_NUMPY, "numpy not installed")
class ModelFormatTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.good = PACKAGE_ASSET.read_bytes()
        cls.model = load_model_bytes(cls.good)

    def test_format_rejections(self):
        cases = [
            b"",
            self.good[:-1],
            self.good + b"\x00",
            b"BADMAGIC" + self.good[8:],
        ]
        with self.assertRaises(ModelFormatError):
            load_model_bytes(cases[0])
        for data in cases[1:]:
            with self.subTest(n=len(data)):
                with self.assertRaises(ModelFormatError):
                    load_model_bytes(data)
        bad_count = bytearray(self.good)
        struct.pack_into("<I", bad_count, 8, 15)
        with self.assertRaises(ModelFormatError):
            load_model_bytes(bytes(bad_count))
        first_scale_offset = 12 + 24 * 3 * 25
        non_finite = bytearray(self.good)
        struct.pack_into("<f", non_finite, first_scale_offset, float("nan"))
        with self.assertRaises(ModelFormatError):
            load_model_bytes(bytes(non_finite))
        for bad_scale in (0.0, -1.0, float("inf")):
            bad_scale_data = bytearray(self.good)
            struct.pack_into("<f", bad_scale_data, first_scale_offset, bad_scale)
            with self.subTest(bad_scale=bad_scale), self.assertRaises(ModelFormatError):
                load_model_bytes(bytes(bad_scale_data))
        # The former float SYAUCAP2 asset is no longer accepted.
        with self.assertRaises(ModelFormatError):
            load_model_bytes(b"SYAUCAP2" + self.good[8:])

    def test_model_is_read_only_and_shaped(self):
        self.assertEqual(self.model.c1_w.shape, (24, 3, 5, 5))
        self.assertEqual(self.model.c2_w.shape, (48, 24, 3, 3))
        self.assertEqual(self.model.c3_w.shape, (64, 48, 3, 3))
        self.assertEqual(self.model.fc_w.shape, (128, 64 * 4 * 13))
        self.assertEqual(len(self.model.heads_w), 4)
        self.assertEqual(self.model.heads_w[0].shape, (33, 128))
        self.assertEqual(self.model.heads_b[3].shape, (33,))
        self.assertFalse(self.model.c1_w.flags.writeable)

    def test_rgb_input_guards(self):
        if not HAVE_PIL:
            self.skipTest("Pillow not installed; JPEG decoding not exercised")
        for bad in [
            np.zeros((38, 104, 3), dtype=np.float32),
            np.zeros((39, 104, 3), dtype=np.uint8),
            np.zeros((104, 38, 3), dtype=np.uint8),
            None,
        ]:
            with self.subTest(bad=getattr(bad, "shape", bad)):
                self.assertIsNone(recognize_rgb(self.model, bad))
        self.assertIsNone(recognize_jpeg(self.model, b"not a jpeg"))
        self.assertIsNone(recognize_jpeg(self.model, b""))


@unittest.skipUnless(HAVE_NUMPY and HAVE_PIL, "Pillow and numpy are required for OCR inference")
class RealFixtureOcrTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.model = load_model(PACKAGE_ASSET)
        cls.ocr = load_ocr(PACKAGE_ASSET)

    def test_two_app_fixtures(self):
        expectations = {"raw_001.jpg": "KF30", "raw_002.jpg": "EFG6"}
        for name, expected in expectations.items():
            path = FIXTURE_DIR / name
            with self.subTest(name=name):
                self.assertTrue(path.is_file(), f"fixture missing: {path}")
                jpeg = path.read_bytes()
                with Image.open(path) as image:
                    self.assertEqual(image.size, (104, 38))
                self.assertEqual(recognize_jpeg(self.model, jpeg), expected)
                self.assertEqual(self.ocr(jpeg), expected)

    def test_wrong_dimensions_are_rejected(self):
        if not HAVE_PIL:
            self.skipTest("Pillow missing")
        from io import BytesIO

        buffer = BytesIO()
        Image.new("RGB", (105, 38), (1, 2, 3)).save(buffer, format="JPEG")
        self.assertIsNone(recognize_jpeg(self.model, buffer.getvalue()))


if __name__ == "__main__":
    unittest.main()
