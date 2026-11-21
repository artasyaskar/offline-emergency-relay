"""
Zero-dependency pure-Python FIPS 186-4 ECDSA P-256 (secp256r1 / prime256v1) signature verification.
Interoperates directly with JDK `MessageCrypto` (X.509 SPKI Base64 public keys and SHA256withECDSA DER signatures
over UTF-8 canonical immutableDigest hex strings).
"""

from __future__ import annotations

import base64
import binascii
import hashlib
from typing import Optional

# NIST P-256 (secp256r1) domain parameters
_P = 0xFFFFFFFF00000001000000000000000000000000FFFFFFFFFFFFFFFFFFFFFFFF
_A = _P - 3
_B = 0x5AC635D8AA3A93E7B3EBBD55769886BC651D06B0CC53B0F63BCE3C3E27D2604B
_N = 0xFFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551
_GX = 0x6B17D1F2E12C4247F8BCE6E563A440F277037D812DEB33A0F4A13945D898C296
_GY = 0x4FE342E2FE1A7F9B8EE7EB4A7C0F9E162BCE33576B315ECECBB6406837BF51F5

# X.509 SubjectPublicKeyInfo header for uncompressed secp256r1 point (27 bytes including 0x04 prefix)
_SPKI_PREFIX = bytes.fromhex("3059301306072a8648ce3d020106082a8648ce3d03010703420004")
MAX_PUBLIC_KEY_B64_LEN = 256
MAX_SIGNATURE_B64_LEN = 256


def _b64_decode_strict(text: str) -> Optional[bytes]:
    try:
        return base64.b64decode(text.encode("ascii"), validate=True)
    except (binascii.Error, UnicodeEncodeError, ValueError):
        return None


def _decode_spki_point(public_key_b64: str) -> Optional[tuple[int, int]]:
    trimmed = public_key_b64.strip()
    if not trimmed or len(trimmed) > MAX_PUBLIC_KEY_B64_LEN:
        return None
    raw = _b64_decode_strict(trimmed)
    if raw is None or len(raw) != len(_SPKI_PREFIX) + 64 or not raw.startswith(_SPKI_PREFIX):
        return None
    x = int.from_bytes(raw[len(_SPKI_PREFIX) : len(_SPKI_PREFIX) + 32], "big")
    y = int.from_bytes(raw[len(_SPKI_PREFIX) + 32 :], "big")
    if not (0 <= x < _P and 0 <= y < _P):
        return None
    if (y * y - (x * x * x + _A * x + _B)) % _P != 0:
        return None
    return (x, y)


def _decode_der_int(buf: bytes, offset: int) -> Optional[tuple[int, int]]:
    if offset + 2 > len(buf) or buf[offset] != 0x02:
        return None
    length = buf[offset + 1]
    if length <= 0 or length >= 0x80 or offset + 2 + length > len(buf):
        return None
    val_bytes = buf[offset + 2 : offset + 2 + length]
    # Reject negative integers or non-minimal DER leading zeros.
    if val_bytes[0] & 0x80:
        return None
    if length > 1 and val_bytes[0] == 0x00 and (val_bytes[1] & 0x80) == 0:
        return None
    return (int.from_bytes(val_bytes, "big"), offset + 2 + length)


def _decode_der_sig(sig_bytes: bytes) -> Optional[tuple[int, int]]:
    if len(sig_bytes) < 8 or len(sig_bytes) > 80 or sig_bytes[0] != 0x30:
        return None
    seq_len = sig_bytes[1]
    if seq_len >= 0x80 or 2 + seq_len != len(sig_bytes):
        return None
    parsed_r = _decode_der_int(sig_bytes, 2)
    if parsed_r is None:
        return None
    r, next_idx = parsed_r
    parsed_s = _decode_der_int(sig_bytes, next_idx)
    if parsed_s is None:
        return None
    s, end_idx = parsed_s
    if end_idx != len(sig_bytes):
        return None
    if not (1 <= r < _N and 1 <= s < _N):
        return None
    return (r, s)


def _point_add(p1: Optional[tuple[int, int]], p2: Optional[tuple[int, int]]) -> Optional[tuple[int, int]]:
    if p1 is None:
        return p2
    if p2 is None:
        return p1
    x1, y1 = p1
    x2, y2 = p2
    if x1 == x2:
        if (y1 + y2) % _P == 0 or y1 == 0:
            return None
        lam = ((3 * x1 * x1 + _A) * pow((2 * y1) % _P, -1, _P)) % _P
    else:
        lam = ((y2 - y1) * pow((x2 - x1) % _P, -1, _P)) % _P
    x3 = (lam * lam - x1 - x2) % _P
    y3 = (lam * (x1 - x3) - y1) % _P
    return (x3, y3)


def _scalar_mult(k: int, point: tuple[int, int]) -> Optional[tuple[int, int]]:
    k %= _N
    if k == 0:
        return None
    res: Optional[tuple[int, int]] = None
    addend: Optional[tuple[int, int]] = point
    while k:
        if k & 1:
            res = _point_add(res, addend)
        addend = _point_add(addend, addend)
        k >>= 1
    return res


def verify_ecdsa_p256(public_key_b64: str, immutable_digest_hex: str, signature_b64: str) -> bool:
    """Verifies a JDK SHA256withECDSA signature over the UTF-8 lowercase hex immutableDigest string."""
    trimmed_sig = signature_b64.strip()
    if not trimmed_sig or len(trimmed_sig) > MAX_SIGNATURE_B64_LEN:
        return False
    point = _decode_spki_point(public_key_b64)
    if point is None:
        return False
    sig_bytes = _b64_decode_strict(trimmed_sig)
    if sig_bytes is None:
        return False
    rs = _decode_der_sig(sig_bytes)
    if rs is None:
        return False
    r, s = rs

    digest_bytes = hashlib.sha256(immutable_digest_hex.encode("utf-8")).digest()
    e = int.from_bytes(digest_bytes, "big") % _N
    w = pow(s, -1, _N)
    u1 = (e * w) % _N
    u2 = (r * w) % _N

    pt = _point_add(_scalar_mult(u1, (_GX, _GY)), _scalar_mult(u2, point))
    if pt is None:
        return False
    return (pt[0] % _N) == r


def key_fingerprint(public_key_b64: Optional[str]) -> Optional[str]:
    """Returns 16-char lowercase SHA-256 hex fingerprint of X.509 SPKI public key bytes."""
    if not public_key_b64:
        return None
    trimmed = public_key_b64.strip()
    if not trimmed or len(trimmed) > MAX_PUBLIC_KEY_B64_LEN:
        return None
    if _decode_spki_point(trimmed) is None:
        return None
    raw = _b64_decode_strict(trimmed)
    if raw is None:
        return None
    return hashlib.sha256(raw).hexdigest()[:16]
