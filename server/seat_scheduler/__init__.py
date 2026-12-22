"""Remote seat scheduler package (protocol v1).

Run in production with the pinned private key, master key and OCR weights
configured through environment variables; see ``server.py`` and README.
"""

__all__ = ["server", "scheduler", "portal", "store", "crypto_envelope", "optical"]
