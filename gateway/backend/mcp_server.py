"""
AFTERNET Model Context Protocol (MCP) Stdio Server (JSON-RPC 2.0).

Exposes live local gateway intelligence, deterministic incident triage, Haversine spatial
clustering, UN-OCHA/NATO SITREP generation, air-gap QR/relay packet decoding (`AFTERNET:V1:`
and `AFTERNET:ACK:`), and golden protocol vector verification directly to Kiro IDE or any
MCP-compatible client — completely offline with zero external network dependencies.
"""

from __future__ import annotations

import json
import os
import sys
import time
from pathlib import Path
from typing import Any, Callable, Optional

_BACKEND_DIR = Path(__file__).resolve().parent
_REPO_ROOT = _BACKEND_DIR.parent.parent

# Auto-add local virtualenv site-packages so `python gateway/backend/mcp_server.py` works cleanly.
for _candidate in (
    _BACKEND_DIR / ".venv" / "Lib" / "site-packages",
    *(_BACKEND_DIR / ".venv" / "lib").glob("python*/site-packages"),
):
    if _candidate.is_dir() and str(_candidate) not in sys.path:
        sys.path.insert(0, str(_candidate))

if str(_BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(_BACKEND_DIR))

from app.crypto import key_fingerprint, verify_ecdsa_p256  # noqa: E402
from app.database import GatewayStore  # noqa: E402
from app.relay_packet import (  # noqa: E402
    MESSAGE_PREFIX,
    RECEIPT_PREFIX,
    decode_message_packet,
    decode_receipt_packet,
    encode_message_packet,
    encode_receipt_packet,
)
from app.schemas import IncidentIngestRequest  # noqa: E402
from app.triage import compute_clusters, extract_resource_needs, is_welfare_checkin  # noqa: E402
from app.validation import immutable_digest, validate_incident  # noqa: E402

PROTOCOL_VERSION = "2024-11-05"
SERVER_INFO = {"name": "afternet-gateway-mcp", "version": "0.7.0-rc"}


class _UnknownToolError(Exception):
    pass

TOOLS_SPEC: list[dict[str, Any]] = [
    {
        "name": "afternet_gateway_health",
        "description": (
            "Read-only snapshot of local AFTERNET emergency gateway SQLite metrics: incident counts, "
            "unacknowledged critical count, survivor welfare check-ins, active carriers, category breakdown, "
            "operational resource demand tags, and active station advisories."
        ),
        "inputSchema": {
            "type": "object",
            "properties": {},
            "additionalProperties": False,
        },
    },
    {
        "name": "afternet_list_triage_queue",
        "description": (
            "List prioritized emergency reports ordered by explainable triageScore (0-100) with optional filters."
        ),
        "inputSchema": {
            "type": "object",
            "properties": {
                "category": {"type": "string", "description": "Optional category (MEDICAL, FIRE, RESCUE, FLOOD, etc.)"},
                "deliveryState": {"type": "string", "description": "RECEIVED_BY_GATEWAY or ACKNOWLEDGED_BY_RESPONDER"},
                "maxPriority": {"type": "integer", "minimum": 1, "maximum": 5},
                "search": {"type": "string", "description": "Substring search query"},
                "limit": {"type": "integer", "minimum": 1, "maximum": 50, "default": 20},
            },
            "additionalProperties": False,
        },
    },
    {
        "name": "afternet_detect_hotspots",
        "description": (
            "Run single-linkage Haversine spatial clustering strictly across stored GPS coordinates to detect emergency hotspots."
        ),
        "inputSchema": {
            "type": "object",
            "properties": {
                "radiusM": {
                    "type": "number",
                    "minimum": 50,
                    "maximum": 5000,
                    "default": 250,
                    "description": "Cluster radius in meters (50..5000).",
                }
            },
            "additionalProperties": False,
        },
    },
    {
        "name": "afternet_generate_sitrep",
        "description": (
            "Generate a structured NATO/UN-OCHA Markdown Situation Report (SITREP) strictly from real gateway SQLite records."
        ),
        "inputSchema": {
            "type": "object",
            "properties": {
                "stationName": {"type": "string", "description": "Optional station title override"},
            },
            "additionalProperties": False,
        },
    },
    {
        "name": "afternet_decode_airgap_packet",
        "description": (
            "Decode and verify an air-gapped AFTERNET:V1: SOS or AFTERNET:ACK: receipt packet (including ECDSA P-256 check). "
            "Set ingest=true only when explicitly storing a decoded SOS packet into the gateway database."
        ),
        "inputSchema": {
            "type": "object",
            "properties": {
                "packet": {"type": "string", "description": "AFTERNET:V1:... or AFTERNET:ACK:... string"},
                "ingest": {"type": "boolean", "default": False, "description": "Persist validated SOS packet into SQLite"},
            },
            "required": ["packet"],
            "additionalProperties": False,
        },
    },
    {
        "name": "afternet_verify_protocol_vectors",
        "description": (
            "Verify live SHA-256 immutableDigest, ECDSA P-256 signature verification, key fingerprint, and compact AFTERNET:V1/ACK "
            "packet round-trip against canonical docs/protocol-test-vectors-v1.json."
        ),
        "inputSchema": {
            "type": "object",
            "properties": {},
            "additionalProperties": False,
        },
    },
]


class AfternetMcpServer:
    """Testable MCP JSON-RPC 2.0 handler backed directly by GatewayStore and protocol validators."""

    def __init__(
        self,
        *,
        db_path: Optional[Path] = None,
        clock_ms: Optional[Callable[[], int]] = None,
        station_name: Optional[str] = None,
        vectors_path: Optional[Path] = None,
    ) -> None:
        resolved_db = db_path or Path(
            os.environ.get("AFTERNET_GATEWAY_DB", str(_BACKEND_DIR / "data" / "gateway.db"))
        )
        self.store = GatewayStore(resolved_db)
        self.clock_ms = clock_ms or (lambda: int(time.time() * 1000))
        self.station_name = (
            station_name
            or os.environ.get("AFTERNET_STATION_NAME")
            or "AFTERNET Local Station"
        ).strip() or "AFTERNET Local Station"
        self.vectors_path = vectors_path or (_REPO_ROOT / "docs" / "protocol-test-vectors-v1.json")

    def handle_request(self, req: dict[str, Any]) -> Optional[dict[str, Any]]:
        req_id = req.get("id")
        method = req.get("method")
        params = req.get("params") or {}

        # Notifications do not receive JSON-RPC responses.
        if isinstance(method, str) and method.startswith("notifications/"):
            return None
        if req_id is None and method == "initialized":
            return None

        if method == "initialize":
            client_proto = params.get("protocolVersion") if isinstance(params, dict) else None
            return {
                "jsonrpc": "2.0",
                "id": req_id,
                "result": {
                    "protocolVersion": client_proto or PROTOCOL_VERSION,
                    "capabilities": {"tools": {"listChanged": False}},
                    "serverInfo": SERVER_INFO,
                },
            }

        if method == "ping":
            return {"jsonrpc": "2.0", "id": req_id, "result": {}}

        if method == "tools/list":
            return {"jsonrpc": "2.0", "id": req_id, "result": {"tools": TOOLS_SPEC}}

        if method == "tools/call":
            if not isinstance(params, dict) or not isinstance(params.get("name"), str):
                return self._error_response(req_id, -32602, "Missing tool name")
            name = params["name"]
            arguments = params.get("arguments") or {}
            if not isinstance(arguments, dict):
                return self._error_response(req_id, -32602, "Tool arguments must be an object")
            try:
                data = self._dispatch_tool(name, arguments)
                return {
                    "jsonrpc": "2.0",
                    "id": req_id,
                    "result": {
                        "content": [{"type": "text", "text": json.dumps(data, indent=2, ensure_ascii=False)}],
                        "isError": False,
                    },
                }
            except _UnknownToolError as exc:
                return self._error_response(req_id, -32601, f"Unknown tool: {exc}")
            except Exception as exc:
                return {
                    "jsonrpc": "2.0",
                    "id": req_id,
                    "result": {
                        "content": [{"type": "text", "text": json.dumps({"error": str(exc)}, ensure_ascii=False)}],
                        "isError": True,
                    },
                }

        return self._error_response(req_id, -32601, f"Unsupported method: {method}")

    @staticmethod
    def _error_response(req_id: Any, code: int, message: str) -> dict[str, Any]:
        return {
            "jsonrpc": "2.0",
            "id": req_id,
            "error": {"code": code, "message": message},
        }

    def _dispatch_tool(self, name: str, args: dict[str, Any]) -> dict[str, Any]:
        now = self.clock_ms()
        if name == "afternet_gateway_health":
            s = self.store.stats(now_ms=now)
            return {
                "gatewayId": self.store.gateway_id,
                "stationName": self.station_name,
                "incidentCount": s.total,
                "criticalHighCount": s.crit_high,
                "unacknowledgedCriticalCount": s.unacked_crit,
                "acknowledgedCount": s.acked,
                "welfareCheckInCount": s.welfare_checkin_count,
                "totalAffectedPeople": s.total_affected_people,
                "activeCarrierCount": s.active_carrier_count,
                "relayedCount": s.relayed_count,
                "directCount": s.direct_count,
                "activeAdvisoryCount": s.active_advisory_count,
                "categoryCounts": s.category_counts,
                "resourceCounts": s.resource_counts,
                "serverTimeMs": now,
            }

        if name == "afternet_list_triage_queue":
            limit = max(1, min(50, int(args.get("limit", 20))))
            items = self.store.list_incidents(
                category=args.get("category"),
                delivery_state=args.get("deliveryState"),
                max_priority=args.get("maxPriority"),
                search=args.get("search"),
                sort="triage",
                now_ms=now,
            )[:limit]
            return {
                "count": len(items),
                "incidents": [
                    {
                        "messageId": i.messageId,
                        "category": i.category,
                        "priority": i.priority,
                        "triageScore": i.triageScore,
                        "triageReasons": i.triageReasons,
                        "isWelfareCheckIn": i.isWelfareCheckIn,
                        "resourceNeeds": i.resourceNeeds,
                        "deliveryState": i.deliveryState,
                        "signatureVerified": i.signatureVerified,
                        "senderKeyFingerprint": i.senderKeyFingerprint,
                        "affectedPeople": i.affectedPeople,
                        "location": i.location.model_dump() if i.location else None,
                        "content": i.content,
                        "createdAtMs": i.createdAtMs,
                        "receivedAtMs": i.receivedAtMs,
                    }
                    for i in items
                ],
            }

        if name == "afternet_detect_hotspots":
            radius_m = max(50.0, min(5000.0, float(args.get("radiusM", 250.0))))
            incidents = self.store.list_incidents(sort="triage", now_ms=now)
            clusters = compute_clusters(incidents, radius_m=radius_m)
            return {
                "radiusMeters": radius_m,
                "clusterCount": len(clusters),
                "clusters": [c.model_dump() for c in clusters],
            }

        if name == "afternet_generate_sitrep":
            station = str(args.get("stationName") or self.station_name).strip() or self.station_name
            sitrep = self.store.generate_sitrep(station_name=station, now_ms=now)
            return sitrep.model_dump()

        if name == "afternet_decode_airgap_packet":
            packet = str(args.get("packet", "")).strip()
            should_ingest = bool(args.get("ingest", False))
            if packet.startswith(MESSAGE_PREFIX):
                raw_obj = decode_message_packet(packet)
                req = IncidentIngestRequest(**raw_obj)
                reason = validate_incident(req, now_ms=now)
                digest = immutable_digest(req)
                sig_ok = (
                    verify_ecdsa_p256(req.senderPublicKey, digest, req.signature)
                    if (req.senderPublicKey and req.signature)
                    else False
                )
                result: dict[str, Any] = {
                    "kind": "MESSAGE",
                    "validationRejection": reason,
                    "immutableDigest": digest,
                    "signatureVerified": sig_ok,
                    "senderKeyFingerprint": key_fingerprint(req.senderPublicKey),
                    "isWelfareCheckIn": is_welfare_checkin(req.content),
                    "resourceNeeds": extract_resource_needs(req.category, req.content),
                    "payload": req.model_dump(),
                }
                if should_ingest:
                    if reason is not None:
                        raise ValueError(f"Refused packet ingest: {reason}")
                    outcome = self.store.ingest_incident(req, now_ms=now)
                    result["ingestOutcome"] = {
                        "status": outcome.status,
                        "deliveryState": outcome.delivery_state,
                        "receivedAtMs": outcome.received_at_ms,
                    }
                return result
            if packet.startswith(RECEIPT_PREFIX):
                receipt_obj = decode_receipt_packet(packet)
                return {"kind": "RECEIPT", "payload": receipt_obj}
            raise ValueError("Packet must begin with AFTERNET:V1: or AFTERNET:ACK:")

        if name == "afternet_verify_protocol_vectors":
            if not self.vectors_path.is_file():
                raise FileNotFoundError(f"Vectors file not found: {self.vectors_path}")
            vectors = json.loads(self.vectors_path.read_text(encoding="utf-8"))
            sig_vec = vectors["signedEmergencyVector"]
            msg = sig_vec["message"]
            req = IncidentIngestRequest(**msg)
            digest = immutable_digest(req)
            sig_ok = verify_ecdsa_p256(msg["senderPublicKey"], digest, msg["signature"])
            fp = key_fingerprint(msg["senderPublicKey"])
            val_err = validate_incident(req, now_ms=int(sig_vec["evalNowMs"]))

            pkt_msg = encode_message_packet(msg)
            dec_msg = decode_message_packet(pkt_msg)
            receipt = json.loads(vectors["controlVectors"]["receiptJson"])
            pkt_ack = encode_receipt_packet(receipt)
            dec_ack = decode_receipt_packet(pkt_ack)

            passed = (
                digest == sig_vec["expectedImmutableDigest"]
                and sig_ok
                and fp == sig_vec["expectedKeyFingerprint"]
                and val_err is None
                and dec_msg["messageId"] == msg["messageId"]
                and dec_ack["messageId"] == receipt["messageId"]
            )
            if not passed:
                raise ValueError("Cross-platform protocol golden vector verification failed")
            return {
                "verified": True,
                "immutableDigest": digest,
                "keyFingerprint": fp,
                "ecdsaP256Verified": sig_ok,
                "airGapMessagePacketChars": len(pkt_msg),
                "airGapReceiptPacketChars": len(pkt_ack),
            }

        raise _UnknownToolError(name)


def run_stdio_server(server: Optional[AfternetMcpServer] = None) -> None:
    mcp = server or AfternetMcpServer()
    stdin_buf = sys.stdin.buffer
    stdout_buf = sys.stdout.buffer
    use_content_length = False

    def _emit(payload: dict[str, Any]) -> None:
        raw = json.dumps(payload, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
        if use_content_length:
            header = f"Content-Length: {len(raw)}\r\n\r\n".encode("ascii")
            stdout_buf.write(header + raw)
        else:
            stdout_buf.write(raw + b"\n")
        stdout_buf.flush()

    while True:
        line = stdin_buf.readline()
        if not line:
            break
        stripped = line.strip()
        if not stripped:
            continue

        if stripped.lower().startswith(b"content-length:"):
            use_content_length = True
            length = int(stripped.split(b":", 1)[1].strip())
            while True:
                hdr = stdin_buf.readline()
                if not hdr or hdr in (b"\r\n", b"\n"):
                    break
            body_bytes = stdin_buf.read(length)
            if not body_bytes:
                break
            req_text = body_bytes.decode("utf-8")
        else:
            req_text = stripped.decode("utf-8")

        try:
            req_obj = json.loads(req_text)
        except json.JSONDecodeError as exc:
            _emit({"jsonrpc": "2.0", "id": None, "error": {"code": -32700, "message": f"Parse error: {exc}"}})
            continue

        resp = mcp.handle_request(req_obj)
        if resp is not None:
            _emit(resp)


if __name__ == "__main__":
    run_stdio_server()
