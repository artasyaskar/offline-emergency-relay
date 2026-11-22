"""
Compact air-gapped AFTERNET relay packet encoding/decoding (`AFTERNET:V1:` / `AFTERNET:ACK:`).

Wire-compatible with `com.afternet.protocol.OfflineRelayPacket` (RFC 1950 zlib + unpadded Base64Url)
with strict decompression caps to guard against zip bombs.
"""

from __future__ import annotations

import base64
import json
import zlib
from typing import Any

MESSAGE_PREFIX = "AFTERNET:V1:"
RECEIPT_PREFIX = "AFTERNET:ACK:"
MAX_PACKET_CHARS = 24_000
MAX_DECOMPRESSED_BYTES = 16_384


def _compress_and_encode(payload: dict[str, Any]) -> str:
    raw = json.dumps(payload, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
    compressed = zlib.compress(raw, level=9)
    return base64.urlsafe_b64encode(compressed).decode("ascii").rstrip("=")


def _decode_and_decompress(packet: str, prefix: str) -> dict[str, Any]:
    cleaned = packet.strip()
    if not cleaned.startswith(prefix):
        raise ValueError(f"Relay packet must start with {prefix}")
    if len(cleaned) > MAX_PACKET_CHARS:
        raise ValueError(f"Relay packet exceeds max length ({MAX_PACKET_CHARS} chars)")
    b64 = cleaned[len(prefix):].strip()
    if not b64:
        raise ValueError("Relay packet payload is empty")
    padded = b64 + ("=" * ((4 - len(b64) % 4) % 4))
    try:
        compressed = base64.urlsafe_b64decode(padded.encode("ascii"))
    except Exception as exc:
        raise ValueError(f"Invalid Base64Url payload: {exc}") from exc

    try:
        decomp = zlib.decompressobj()
        raw = decomp.decompress(compressed, MAX_DECOMPRESSED_BYTES + 1)
        if len(raw) > MAX_DECOMPRESSED_BYTES or decomp.unconsumed_tail:
            raise ValueError(f"Decompressed payload exceeds {MAX_DECOMPRESSED_BYTES} bytes")
        if not decomp.eof:
            raise ValueError("Truncated zlib relay payload")
    except ValueError:
        raise
    except zlib.error as exc:
        raise ValueError(f"Corrupt zlib stream: {exc}") from exc

    try:
        obj = json.loads(raw.decode("utf-8"))
    except Exception as exc:
        raise ValueError(f"Invalid UTF-8 JSON body: {exc}") from exc
    if not isinstance(obj, dict):
        raise ValueError("Relay packet body must be a JSON object")
    return obj


def encode_message_packet(payload: dict[str, Any]) -> str:
    clean = {k: v for k, v in payload.items() if v is not None}
    clean.setdefault("type", "MESSAGE")
    return MESSAGE_PREFIX + _compress_and_encode(clean)


def decode_message_packet(packet: str) -> dict[str, Any]:
    return _decode_and_decompress(packet, MESSAGE_PREFIX)


def encode_receipt_packet(receipt: dict[str, Any]) -> str:
    clean = {k: v for k, v in receipt.items() if v is not None}
    clean.setdefault("type", "RECEIPT")
    return RECEIPT_PREFIX + _compress_and_encode(clean)


def decode_receipt_packet(packet: str) -> dict[str, Any]:
    return _decode_and_decompress(packet, RECEIPT_PREFIX)
