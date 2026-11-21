"""
AFTERNET protocol v1 validation and SHA-256 immutable digest computation.
Matches Kotlin `com.afternet.protocol.MessagePolicy` byte-for-byte.
"""

from __future__ import annotations

import hashlib
import math
import re
from typing import Optional

from .crypto import MAX_PUBLIC_KEY_B64_LEN, MAX_SIGNATURE_B64_LEN, verify_ecdsa_p256
from .schemas import IncidentIngestRequest

SUPPORTED_VERSIONS = {1}
UUID_PATTERN = re.compile(r"^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")

PRODUCT_CATEGORIES = {
    "MEDICAL",
    "FIRE",
    "RESCUE",
    "FLOOD",
    "VIOLENCE",
    "INFRASTRUCTURE",
    "OTHER",
}
LEGACY_CATEGORIES = {"STRUCTURAL", "SECURITY", "UTILITIES"}
ACCEPTED_CATEGORIES = PRODUCT_CATEGORIES | LEGACY_CATEGORIES

MAX_CONTENT_BYTES = 1000
MAX_AFFECTED_PEOPLE = 100_000
MAX_HOPS = 16
MAX_REPLICATION = 32
MAX_TTL_MS = 72 * 60 * 60 * 1000
MAX_CLOCK_SKEW_MS = 10 * 60 * 1000


def is_valid_uuid(value: str) -> bool:
    return bool(UUID_PATTERN.match(value))


def immutable_digest(req: IncidentIngestRequest) -> str:
    """
    SHA-256 lowercase hex over immutable fields only.
    Byte-for-byte identical to Kotlin `MessagePolicy.immutableDigest`.
    """
    if req.location is not None:
        acc_str = f"{req.location.accuracyM:.2f}" if req.location.accuracyM is not None else "-"
        loc_str = f"{req.location.lat:.7f}|{req.location.lon:.7f}|{acc_str}"
    else:
        loc_str = "-"

    fields = [
        req.messageId,
        req.originDeviceId,
        str(req.createdAtMs),
        str(req.expiresAtMs),
        req.category,
        str(req.priority),
        req.content,
        loc_str,
        str(req.protocolVersion),
    ]
    if req.affectedPeople is not None or (req.location is not None and req.location.capturedAtMs is not None):
        fields.append(f"affectedPeople={req.affectedPeople if req.affectedPeople is not None else '-'}")
        captured = req.location.capturedAtMs if req.location is not None else None
        fields.append(f"locationCapturedAtMs={captured if captured is not None else '-'}")

    canonical = "\n".join(fields).encode("utf-8")
    return hashlib.sha256(canonical).hexdigest()


def validate_incident(req: IncidentIngestRequest, now_ms: int) -> Optional[str]:
    """Returns None when valid, or an AFTERNET NackReason name when invalid."""
    if req.protocolVersion not in SUPPORTED_VERSIONS:
        return "VERSION_UNSUPPORTED"
    if not is_valid_uuid(req.messageId):
        return "INVALID_SCHEMA"
    if not is_valid_uuid(req.originDeviceId):
        return "INVALID_SCHEMA"
    if req.submittedByDeviceId is not None and not is_valid_uuid(req.submittedByDeviceId):
        return "INVALID_SCHEMA"
    if req.category not in ACCEPTED_CATEGORIES:
        return "INVALID_SCHEMA"
    if not (1 <= req.priority <= 5):
        return "INVALID_SCHEMA"
    if not req.content or not req.content.strip():
        return "INVALID_SCHEMA"
    if len(req.content.encode("utf-8")) > MAX_CONTENT_BYTES:
        return "TOO_LARGE"
    if req.affectedPeople is not None and not (1 <= req.affectedPeople <= MAX_AFFECTED_PEOPLE):
        return "INVALID_SCHEMA"
    if not (0 <= req.hopsRemaining <= MAX_HOPS):
        return "INVALID_SCHEMA"
    if not (0 <= req.replicationRemaining <= MAX_REPLICATION):
        return "INVALID_SCHEMA"

    ttl = req.expiresAtMs - req.createdAtMs
    if ttl <= 0 or ttl > MAX_TTL_MS:
        return "INVALID_SCHEMA"
    if req.createdAtMs > now_ms + MAX_CLOCK_SKEW_MS:
        return "INVALID_SCHEMA"

    if req.location is not None:
        if not (math.isfinite(req.location.lat) and math.isfinite(req.location.lon)):
            return "INVALID_SCHEMA"
        if not (-90.0 <= req.location.lat <= 90.0) or not (-180.0 <= req.location.lon <= 180.0):
            return "INVALID_SCHEMA"
        if req.location.accuracyM is not None:
            if not math.isfinite(req.location.accuracyM) or req.location.accuracyM < 0.0:
                return "INVALID_SCHEMA"
        if req.location.capturedAtMs is not None:
            if req.location.capturedAtMs <= 0 or req.location.capturedAtMs > now_ms + MAX_CLOCK_SKEW_MS:
                return "INVALID_SCHEMA"

    if req.expiresAtMs <= now_ms:
        return "EXPIRED"

    has_key = bool(req.senderPublicKey and req.senderPublicKey.strip())
    has_sig = bool(req.signature and req.signature.strip())
    if has_key != has_sig:
        return "INVALID_SIGNATURE"
    if has_key and has_sig:
        assert req.senderPublicKey is not None and req.signature is not None
        if len(req.senderPublicKey.strip()) > MAX_PUBLIC_KEY_B64_LEN or len(req.signature.strip()) > MAX_SIGNATURE_B64_LEN:
            return "INVALID_SIGNATURE"
        if not verify_ecdsa_p256(req.senderPublicKey, immutable_digest(req), req.signature):
            return "INVALID_SIGNATURE"

    return None
