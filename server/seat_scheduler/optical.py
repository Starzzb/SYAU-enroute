"""Local captcha OCR matching the Android LibraryCaptchaRecognizer.

The weight file is the raw Android asset (``library_captcha_q8.bin``):
``SYAUCQ03`` magic, little-endian uint32 tensor count (16), then the 16
tensors in state-dict order.  Each of the eight weight tensors is signed int8
values followed by its positive float32 scale (dequantized as ``q * scale``);
each of the eight bias tensors is float32.  The reconstructed float layout is
the same 483092-value layout the original float model used.  No torch, no
network, no cloud OCR.

Dependencies: Pillow (JPEG decode) and numpy (inference).  They are optional
at import time so format/crypto tests can run on a stdlib-only machine; the
server startup requires both and loads the model once.
"""

from __future__ import annotations

import io
import struct
from dataclasses import dataclass
from pathlib import Path
from typing import Any

try:  # pragma: no cover - presence depends on the host
    import numpy as np
except Exception:  # pragma: no cover
    np = None  # type: ignore[assignment]

try:  # pragma: no cover
    from PIL import Image
except Exception:  # pragma: no cover
    Image = None  # type: ignore[assignment]

WIDTH = 104
HEIGHT = 38
CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456"
CLASSES = 33
HIDDEN = 128
OUTPUT_LENGTH = 4
MAGIC = b"SYAUCQ03"
TENSOR_COUNT = 16
WEIGHT_COUNT = 482_696
BIAS_COUNT = 396
SCALE_TENSORS = 8
EXPECTED_FLOATS = 483_092
HEADER_BYTES = 12
EXPECTED_FILE_BYTES = HEADER_BYTES + WEIGHT_COUNT + SCALE_TENSORS * 4 + BIAS_COUNT * 4

# Flat float offsets in the original Kotlin implementation.
C1_W_OFFSET = 0
C1_B_OFFSET = 1_800
C2_W_OFFSET = 1_824
C2_B_OFFSET = 12_192
C3_W_OFFSET = 12_240
C3_B_OFFSET = 39_888
FC_W_OFFSET = 39_952
FC_B_OFFSET = 465_936
HEAD_OFFSET = 466_064
HEAD_STRIDE = CLASSES * HIDDEN + CLASSES


class ModelFormatError(ValueError):
    """The weight asset does not match the fixed SYAUCQ03 q8 architecture."""


@dataclass(frozen=True)
class CaptchaModel:
    c1_w: Any
    c1_b: Any
    c2_w: Any
    c2_b: Any
    c3_w: Any
    c3_b: Any
    fc_w: Any
    fc_b: Any
    heads_w: Any
    heads_b: Any


def _require_numpy() -> None:
    if np is None:
        raise RuntimeError("numpy is required for captcha OCR")


def load_model_bytes(data: bytes | bytearray | memoryview) -> CaptchaModel:
    """Validate the q8 format, dequantize, and return read-only shaped views."""
    _require_numpy()
    if not isinstance(data, (bytes, bytearray, memoryview)):
        raise ModelFormatError("weights must be bytes")
    view = memoryview(data)
    if len(view) != EXPECTED_FILE_BYTES:
        raise ModelFormatError("unexpected weight file size")
    if bytes(view[:8]) != MAGIC:
        raise ModelFormatError("bad magic")
    (tensor_count,) = struct.unpack_from("<I", view, 8)
    if tensor_count != TENSOR_COUNT:
        raise ModelFormatError("unexpected tensor count")

    # The exporter interleaves weight/bias tensors; each of the eight weight
    # tensors is int8 values followed by its own f32 scale, biases remain f32.
    sizes = (
        24 * 3 * 25, 24,
        48 * 24 * 9, 48,
        64 * 48 * 9, 64,
        128 * 3328, 128,
        33 * 128, 33, 33 * 128, 33, 33 * 128, 33, 33 * 128, 33,
    )
    flat = np.empty(EXPECTED_FLOATS, dtype=np.float32)
    cursor = HEADER_BYTES
    out = 0
    for index, count in enumerate(sizes):
        if index % 2 == 0:
            if cursor + count + 4 > len(view):
                raise ModelFormatError("truncated weight tensor")
            quantized = np.frombuffer(view, dtype=np.int8, count=count, offset=cursor)
            cursor += count
            (scale,) = struct.unpack_from("<f", view, cursor)
            cursor += 4
            if not np.isfinite(scale) or scale <= 0:
                raise ModelFormatError("invalid quantization scale")
            flat[out : out + count] = quantized.astype(np.float32) * np.float32(scale)
        else:
            if cursor + count * 4 > len(view):
                raise ModelFormatError("truncated bias tensor")
            bias = np.frombuffer(view, dtype="<f4", count=count, offset=cursor)
            cursor += count * 4
            if not bool(np.isfinite(bias).all()):
                raise ModelFormatError("non-finite bias")
            flat[out : out + count] = bias
        out += count
    if out != EXPECTED_FLOATS or cursor != len(view):
        raise ModelFormatError("inconsistent q8 architecture constants")
    flat.flags.writeable = False

    def take(start: int, end: int, shape: tuple[int, ...]) -> Any:
        if end > EXPECTED_FLOATS or start < 0 or end <= start:
            raise ModelFormatError("bad tensor region")
        return flat[start:end].reshape(shape)

    heads_w = []
    heads_b = []
    for position in range(OUTPUT_LENGTH):
        base = HEAD_OFFSET + position * HEAD_STRIDE
        heads_w.append(take(base, base + CLASSES * HIDDEN, (CLASSES, HIDDEN)))
        heads_b.append(take(base + CLASSES * HIDDEN, base + HEAD_STRIDE, (CLASSES,)))
    model = CaptchaModel(
        c1_w=take(C1_W_OFFSET, C1_B_OFFSET, (24, 3, 5, 5)),
        c1_b=take(C1_B_OFFSET, C2_W_OFFSET, (24,)),
        c2_w=take(C2_W_OFFSET, C2_B_OFFSET, (48, 24, 3, 3)),
        c2_b=take(C2_B_OFFSET, C3_W_OFFSET, (48,)),
        c3_w=take(C3_W_OFFSET, C3_B_OFFSET, (64, 48, 3, 3)),
        c3_b=take(C3_B_OFFSET, FC_W_OFFSET, (64,)),
        fc_w=take(FC_W_OFFSET, FC_B_OFFSET, (HIDDEN, 64 * 4 * 13)),
        fc_b=take(FC_B_OFFSET, HEAD_OFFSET, (HIDDEN,)),
        heads_w=tuple(heads_w),
        heads_b=tuple(heads_b),
    )
    # The last head must end exactly at the declared float count.
    if HEAD_OFFSET + OUTPUT_LENGTH * HEAD_STRIDE != EXPECTED_FLOATS:
        raise ModelFormatError("inconsistent architecture constants")
    return model


def load_model(path: str | Path) -> CaptchaModel:
    data = Path(path).read_bytes()
    return load_model_bytes(data)


def _conv2d(x: Any, weight: Any, bias: Any, pad: int) -> Any:
    """Valid-style convolution with explicit zero padding, float32 numpy."""
    in_channels, height, width = x.shape
    out_channels, weight_in, kh, kw = weight.shape
    if in_channels != weight_in or kh != kw:
        raise ValueError("bad convolution shape")
    if pad:
        xp = np.zeros((in_channels, height + 2 * pad, width + 2 * pad), dtype=np.float32)
        xp[:, pad : pad + height, pad : pad + width] = x
    else:
        xp = x
    out = np.zeros((out_channels, height, width), dtype=np.float32)
    # Sum over kernel offsets; each step is a (oc, in) x (in, H, W) product.
    for ky in range(kh):
        for kx in range(kw):
            patch = xp[:, ky : ky + height, kx : kx + width]
            out += np.tensordot(weight[:, :, ky, kx], patch, axes=([1], [0]))
    out += bias.reshape((out_channels, 1, 1))
    return out


def _relu(x: Any) -> Any:
    return np.maximum(x, np.float32(0.0))


def _maxpool2(x: Any) -> Any:
    """2x2 stride-2 max-pool; floor output size, dropping odd last row/column."""
    channels, height, width = x.shape
    out_h = height // 2
    out_w = width // 2
    cropped = x[:, : out_h * 2, : out_w * 2]
    return cropped.reshape((channels, out_h, 2, out_w, 2)).max(axis=(2, 4))


def normalize_captcha(raw: Any) -> str | None:
    """Trim/uppercase exactly four ASCII A-Z0-9 characters, else None."""
    if not isinstance(raw, str):
        return None
    text = raw.strip().upper()
    if len(text) != OUTPUT_LENGTH:
        return None
    if not all(("A" <= ch <= "Z") or ("0" <= ch <= "9") for ch in text):
        return None
    return text


def recognize_rgb(model: CaptchaModel, rgb: Any) -> str | None:
    """Run the fixed CNN on an RGB uint8 array shaped (38, 104, 3)."""
    _require_numpy()
    try:
        arr = np.asarray(rgb)
    except Exception:
        return None
    if arr.shape != (HEIGHT, WIDTH, 3):
        return None
    if arr.dtype != np.uint8:
        return None
    # Keep identical float32 operations to the Kotlin code: c/255.0.
    x = arr.transpose((2, 0, 1)).astype(np.float32) / np.float32(255.0)
    a = _relu(_conv2d(x, model.c1_w, model.c1_b, pad=2))
    p = _maxpool2(a)  # 24 x 19 x 52
    a = _relu(_conv2d(p, model.c2_w, model.c2_b, pad=1))
    p = _maxpool2(a)  # 48 x 9 x 26
    a = _relu(_conv2d(p, model.c3_w, model.c3_b, pad=1))
    p = _maxpool2(a)  # 64 x 4 x 13
    flat = p.reshape((-1,))
    if flat.shape != (64 * 4 * 13,):
        return None
    hidden = _relu(model.fc_w @ flat + model.fc_b)
    out_chars: list[str] = []
    for position in range(OUTPUT_LENGTH):
        logits = model.heads_w[position] @ hidden + model.heads_b[position]
        index = int(np.argmax(logits))
        if index < 0 or index >= len(CHARS):
            return None
        out_chars.append(CHARS[index])
    result = "".join(out_chars)
    return normalize_captcha(result)


def recognize_jpeg(model: CaptchaModel, jpeg_bytes: bytes) -> str | None:
    """Decode a JPEG (or PNG, as accepted by the app) to RGB and recognize it."""
    _require_numpy()
    if Image is None or not isinstance(jpeg_bytes, (bytes, bytearray)):
        return None
    if len(jpeg_bytes) == 0 or len(jpeg_bytes) > 1024 * 1024:
        return None
    try:
        with Image.open(io.BytesIO(bytes(jpeg_bytes))) as image:
            image.load()
            if image.size != (WIDTH, HEIGHT):
                return None
            rgb = image.convert("RGB")
            arr = np.asarray(rgb, dtype=np.uint8)
    except Exception:
        return None
    return recognize_rgb(model, arr)


class OpticalOCR:
    """Pickle-free callable wrapper suitable for scheduler OCR injection."""

    def __init__(self, model: CaptchaModel):
        self._model = model

    def __call__(self, image_bytes: bytes) -> str | None:
        return recognize_jpeg(self._model, image_bytes)


def load_ocr(path: str | Path) -> OpticalOCR:
    return OpticalOCR(load_model(path))
