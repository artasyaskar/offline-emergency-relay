"""SQLite persistence layer for the AFTERNET local emergency gateway."""

from __future__ import annotations

import sqlite3
import threading
import time
import uuid
from contextlib import contextmanager
from dataclasses import dataclass
from pathlib import Path
from typing import Iterator, Optional

from .crypto import key_fingerprint, verify_ecdsa_p256
from .schemas import (
    IncidentIngestRequest,
    IncidentResponse,
    LocationModel,
    ReceiptResponse,
    RelayEventResponse,
)
from .validation import immutable_digest


@dataclass(frozen=True)
class IngestOutcome:
    status: str  # "STORED", "DUPLICATE_STORED", or "CONFLICT"
    delivery_state: str
    received_at_ms: int
    responder_ack_by: Optional[str] = None
    responder_ack_note: Optional[str] = None
    responder_ack_at_ms: Optional[int] = None


@dataclass(frozen=True)
class GatewayStats:
    total: int
    crit_high: int
    acked: int
    unacked_crit: int
    total_affected_people: int
    active_carrier_count: int
    avg_delivery_latency_ms: Optional[int]
    relayed_count: int
    direct_count: int
    category_counts: dict[str, int]


_SORT_CLAUSES = {
    "urgency": "priority ASC, received_at_ms DESC",
    "newest": "received_at_ms DESC",
    "expiring": "expires_at_ms ASC, priority ASC",
    "affected": "COALESCE(affected_people, 0) DESC, priority ASC, received_at_ms DESC",
}


class GatewayStore:
    """Thread-safe SQLite store with WAL mode, atomic commits, deduplication, and conflict protection."""

    def __init__(self, db_path: Path) -> None:
        self.db_path = Path(db_path)
        self.db_path.parent.mkdir(parents=True, exist_ok=True)
        self._lock = threading.Lock()
        self._init_schema()
        self.gateway_id = self._get_or_create_gateway_id()

    @contextmanager
    def _connect(self) -> Iterator[sqlite3.Connection]:
        conn = sqlite3.connect(str(self.db_path), timeout=10.0)
        conn.row_factory = sqlite3.Row
        try:
            conn.execute("PRAGMA foreign_keys = ON")
            conn.execute("PRAGMA journal_mode = WAL")
            yield conn
            conn.commit()
        except Exception:
            conn.rollback()
            raise
        finally:
            conn.close()

    def _init_schema(self) -> None:
        with self._lock, self._connect() as conn:
            conn.executescript(
                """
                CREATE TABLE IF NOT EXISTS gateway_meta (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS gateway_incidents (
                    message_id TEXT PRIMARY KEY,
                    origin_device_id TEXT NOT NULL,
                    submitted_by_device_id TEXT,
                    created_at_ms INTEGER NOT NULL,
                    expires_at_ms INTEGER NOT NULL,
                    received_at_ms INTEGER NOT NULL,
                    category TEXT NOT NULL,
                    priority INTEGER NOT NULL,
                    content TEXT NOT NULL,
                    latitude REAL,
                    longitude REAL,
                    location_accuracy_m REAL,
                    location_captured_at_ms INTEGER,
                    affected_people INTEGER,
                    protocol_version INTEGER NOT NULL,
                    hops_remaining INTEGER NOT NULL,
                    immutable_digest TEXT NOT NULL,
                    delivery_state TEXT NOT NULL,
                    responder_ack_by TEXT,
                    responder_ack_note TEXT,
                    responder_ack_at_ms INTEGER
                );

                CREATE TABLE IF NOT EXISTS gateway_relay_events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    message_id TEXT NOT NULL,
                    event_type TEXT NOT NULL,
                    actor TEXT,
                    detail TEXT,
                    created_at_ms INTEGER NOT NULL,
                    FOREIGN KEY(message_id) REFERENCES gateway_incidents(message_id) ON DELETE CASCADE
                );

                CREATE INDEX IF NOT EXISTS idx_gateway_events_msg
                    ON gateway_relay_events(message_id);
                """
            )
            existing_cols = {
                str(r["name"])
                for r in conn.execute("PRAGMA table_info(gateway_incidents)").fetchall()
            }
            for col_name, col_def in (
                ("sender_public_key", "TEXT"),
                ("signature", "TEXT"),
                ("signature_verified", "INTEGER NOT NULL DEFAULT 0"),
                ("sender_key_fingerprint", "TEXT"),
            ):
                if col_name not in existing_cols:
                    conn.execute(f"ALTER TABLE gateway_incidents ADD COLUMN {col_name} {col_def}")

    def _get_or_create_gateway_id(self) -> str:
        with self._lock, self._connect() as conn:
            row = conn.execute("SELECT value FROM gateway_meta WHERE key = 'gateway_id'").fetchone()
            if row is not None:
                return str(row["value"])
            fresh = str(uuid.uuid4())
            conn.execute("INSERT INTO gateway_meta(key, value) VALUES ('gateway_id', ?)", (fresh,))
            return fresh

    def ingest_incident(self, req: IncidentIngestRequest, now_ms: Optional[int] = None) -> IngestOutcome:
        ts = now_ms if now_ms is not None else int(time.time() * 1000)
        digest = immutable_digest(req)
        actor = req.submittedByDeviceId or req.originDeviceId
        sig_verified = False
        if req.senderPublicKey and req.signature:
            sig_verified = verify_ecdsa_p256(req.senderPublicKey, digest, req.signature)
        key_fp = key_fingerprint(req.senderPublicKey)

        with self._lock, self._connect() as conn:
            existing = conn.execute(
                """
                SELECT immutable_digest, delivery_state, received_at_ms,
                       responder_ack_by, responder_ack_note, responder_ack_at_ms
                FROM gateway_incidents
                WHERE message_id = ?
                """,
                (req.messageId,),
            ).fetchone()

            if existing is not None:
                if existing["immutable_digest"] == digest:
                    conn.execute(
                        "INSERT INTO gateway_relay_events(message_id, event_type, actor, detail, created_at_ms) "
                        "VALUES (?, ?, ?, ?, ?)",
                        (
                            req.messageId,
                            "DUPLICATE_RECEIVED",
                            actor,
                            "Identical duplicate submission ignored; existing record preserved",
                            ts,
                        ),
                    )
                    return IngestOutcome(
                        status="DUPLICATE_STORED",
                        delivery_state=str(existing["delivery_state"]),
                        received_at_ms=int(existing["received_at_ms"]),
                        responder_ack_by=existing["responder_ack_by"],
                        responder_ack_note=existing["responder_ack_note"],
                        responder_ack_at_ms=(
                            int(existing["responder_ack_at_ms"])
                            if existing["responder_ack_at_ms"] is not None
                            else None
                        ),
                    )

                conn.execute(
                    "INSERT INTO gateway_relay_events(message_id, event_type, actor, detail, created_at_ms) "
                    "VALUES (?, ?, ?, ?, ?)",
                    (
                        req.messageId,
                        "CONFLICT_REJECTED",
                        actor,
                        "Conflicting payload with same messageId rejected; original preserved",
                        ts,
                    ),
                )
                return IngestOutcome(
                    status="CONFLICT",
                    delivery_state=str(existing["delivery_state"]),
                    received_at_ms=int(existing["received_at_ms"]),
                )

            pinned = conn.execute(
                """
                SELECT sender_public_key FROM gateway_incidents
                WHERE origin_device_id = ? AND signature_verified = 1 AND sender_public_key IS NOT NULL
                ORDER BY created_at_ms ASC LIMIT 1
                """,
                (req.originDeviceId,),
            ).fetchone()
            if pinned is not None:
                pinned_key = str(pinned["sender_public_key"]).strip()
                incoming_key = req.senderPublicKey.strip() if req.senderPublicKey else ""
                if not incoming_key or incoming_key != pinned_key or not sig_verified:
                    return IngestOutcome(
                        status="INVALID_SIGNATURE",
                        delivery_state="REJECTED",
                        received_at_ms=ts,
                    )

            conn.execute(
                """
                INSERT INTO gateway_incidents (
                    message_id, origin_device_id, submitted_by_device_id,
                    created_at_ms, expires_at_ms, received_at_ms,
                    category, priority, content,
                    latitude, longitude, location_accuracy_m, location_captured_at_ms,
                    affected_people, protocol_version, hops_remaining,
                    immutable_digest, delivery_state,
                    sender_public_key, signature, signature_verified, sender_key_fingerprint
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    req.messageId,
                    req.originDeviceId,
                    req.submittedByDeviceId,
                    req.createdAtMs,
                    req.expiresAtMs,
                    ts,
                    req.category,
                    req.priority,
                    req.content,
                    req.location.lat if req.location else None,
                    req.location.lon if req.location else None,
                    req.location.accuracyM if req.location else None,
                    req.location.capturedAtMs if req.location else None,
                    req.affectedPeople,
                    req.protocolVersion,
                    req.hopsRemaining,
                    digest,
                    "RECEIVED_BY_GATEWAY",
                    req.senderPublicKey.strip() if req.senderPublicKey else None,
                    req.signature.strip() if req.signature else None,
                    int(sig_verified),
                    key_fp,
                ),
            )
            via = f"submitted by {actor[:8]}" if req.submittedByDeviceId else f"origin {req.originDeviceId[:8]}"
            auth_note = f" · ECDSA key {key_fp}" if sig_verified and key_fp else " · unsigned v1"
            conn.execute(
                "INSERT INTO gateway_relay_events(message_id, event_type, actor, detail, created_at_ms) "
                "VALUES (?, ?, ?, ?, ?)",
                (
                    req.messageId,
                    "GATEWAY_RECEIVED",
                    actor,
                    f"Validated and stored at local gateway ({via}{auth_note}); awaiting responder review",
                    ts,
                ),
            )
            return IngestOutcome(
                status="STORED",
                delivery_state="RECEIVED_BY_GATEWAY",
                received_at_ms=ts,
            )

    def acknowledge_incident(
        self,
        message_id: str,
        responder_name: str,
        note: Optional[str],
        now_ms: Optional[int] = None,
    ) -> Optional[IncidentResponse]:
        ts = now_ms if now_ms is not None else int(time.time() * 1000)
        clean_name = responder_name.strip()
        clean_note = note.strip() if note and note.strip() else None

        with self._lock, self._connect() as conn:
            existing = conn.execute(
                "SELECT message_id FROM gateway_incidents WHERE message_id = ?",
                (message_id,),
            ).fetchone()
            if existing is None:
                return None

            conn.execute(
                """
                UPDATE gateway_incidents
                SET delivery_state = 'ACKNOWLEDGED_BY_RESPONDER',
                    responder_ack_by = ?,
                    responder_ack_note = ?,
                    responder_ack_at_ms = ?
                WHERE message_id = ?
                """,
                (clean_name, clean_note, ts, message_id),
            )
            detail = f"Acknowledged by responder {clean_name}" + (f": {clean_note}" if clean_note else "")
            conn.execute(
                "INSERT INTO gateway_relay_events(message_id, event_type, actor, detail, created_at_ms) "
                "VALUES (?, ?, ?, ?, ?)",
                (message_id, "RESPONDER_ACKNOWLEDGED", clean_name, detail, ts),
            )
        return self.get_incident(message_id)

    def list_incidents(
        self,
        category: Optional[str] = None,
        delivery_state: Optional[str] = None,
        max_priority: Optional[int] = None,
        search: Optional[str] = None,
        sort: str = "urgency",
    ) -> list[IncidentResponse]:
        clauses: list[str] = []
        params: list[object] = []
        if category:
            clauses.append("category = ?")
            params.append(category.upper())
        if delivery_state:
            clauses.append("delivery_state = ?")
            params.append(delivery_state.upper())
        if max_priority is not None:
            clauses.append("priority <= ?")
            params.append(max_priority)
        if search and search.strip():
            term = f"%{search.strip()}%"
            clauses.append(
                "("
                "content LIKE ? OR category LIKE ? OR message_id LIKE ? "
                "OR origin_device_id LIKE ? OR COALESCE(submitted_by_device_id, '') LIKE ? "
                "OR COALESCE(responder_ack_by, '') LIKE ?"
                ")"
            )
            params.extend([term] * 6)

        where_sql = ("WHERE " + " AND ".join(clauses)) if clauses else ""
        order_sql = _SORT_CLAUSES.get((sort or "urgency").lower(), _SORT_CLAUSES["urgency"])
        with self._lock, self._connect() as conn:
            rows = conn.execute(
                f"SELECT * FROM gateway_incidents {where_sql} ORDER BY {order_sql}",
                params,
            ).fetchall()
            return [self._row_to_incident(conn, row, include_events=False) for row in rows]

    def list_receipts(self, message_ids: Optional[list[str]] = None) -> list[ReceiptResponse]:
        if message_ids is not None and len(message_ids) == 0:
            return []
        clauses = [
            "delivery_state = 'ACKNOWLEDGED_BY_RESPONDER'",
            "responder_ack_by IS NOT NULL",
            "responder_ack_at_ms IS NOT NULL",
        ]
        params: list[object] = []
        if message_ids:
            placeholders = ",".join("?" for _ in message_ids)
            clauses.append(f"message_id IN ({placeholders})")
            params.extend(message_ids)
        where_sql = "WHERE " + " AND ".join(clauses)
        with self._lock, self._connect() as conn:
            rows = conn.execute(
                f"""
                SELECT message_id, delivery_state, responder_ack_by, responder_ack_note, responder_ack_at_ms
                FROM gateway_incidents
                {where_sql}
                ORDER BY responder_ack_at_ms DESC
                """,
                params,
            ).fetchall()
            return [
                ReceiptResponse(
                    messageId=str(r["message_id"]),
                    deliveryState=str(r["delivery_state"]),
                    gatewayId=self.gateway_id,
                    responderAckBy=str(r["responder_ack_by"]),
                    responderAckNote=r["responder_ack_note"],
                    responderAckAtMs=int(r["responder_ack_at_ms"]),
                )
                for r in rows
            ]

    def get_incident(self, message_id: str) -> Optional[IncidentResponse]:
        with self._lock, self._connect() as conn:
            row = conn.execute(
                "SELECT * FROM gateway_incidents WHERE message_id = ?",
                (message_id,),
            ).fetchone()
            if row is None:
                return None
            return self._row_to_incident(conn, row, include_events=True)

    def stats(self) -> GatewayStats:
        with self._lock, self._connect() as conn:
            row = conn.execute(
                """
                SELECT
                    COUNT(*) AS total,
                    SUM(CASE WHEN priority <= 2 THEN 1 ELSE 0 END) AS crit_high,
                    SUM(CASE WHEN delivery_state = 'ACKNOWLEDGED_BY_RESPONDER' THEN 1 ELSE 0 END) AS acked,
                    SUM(CASE WHEN priority <= 2 AND delivery_state != 'ACKNOWLEDGED_BY_RESPONDER' THEN 1 ELSE 0 END) AS unacked_crit,
                    COALESCE(SUM(CASE WHEN affected_people IS NOT NULL THEN affected_people ELSE 0 END), 0) AS total_affected,
                    COUNT(DISTINCT COALESCE(submitted_by_device_id, origin_device_id)) AS active_carriers,
                    CAST(AVG(CASE WHEN received_at_ms >= created_at_ms THEN received_at_ms - created_at_ms ELSE 0 END) AS INTEGER) AS avg_latency,
                    SUM(CASE WHEN submitted_by_device_id IS NOT NULL AND submitted_by_device_id != origin_device_id THEN 1 ELSE 0 END) AS relayed_count
                FROM gateway_incidents
                """
            ).fetchone()
            cat_rows = conn.execute(
                "SELECT category, COUNT(*) AS cnt FROM gateway_incidents GROUP BY category"
            ).fetchall()
            total = int(row["total"] or 0)
            relayed = int(row["relayed_count"] or 0)
            return GatewayStats(
                total=total,
                crit_high=int(row["crit_high"] or 0),
                acked=int(row["acked"] or 0),
                unacked_crit=int(row["unacked_crit"] or 0),
                total_affected_people=int(row["total_affected"] or 0),
                active_carrier_count=int(row["active_carriers"] or 0),
                avg_delivery_latency_ms=int(row["avg_latency"]) if row["avg_latency"] is not None else None,
                relayed_count=relayed,
                direct_count=max(0, total - relayed),
                category_counts={str(r["category"]): int(r["cnt"]) for r in cat_rows},
            )

    def _row_to_incident(
        self,
        conn: sqlite3.Connection,
        row: sqlite3.Row,
        include_events: bool,
    ) -> IncidentResponse:
        loc = None
        if row["latitude"] is not None and row["longitude"] is not None:
            loc = LocationModel(
                lat=float(row["latitude"]),
                lon=float(row["longitude"]),
                accuracyM=float(row["location_accuracy_m"]) if row["location_accuracy_m"] is not None else None,
                capturedAtMs=int(row["location_captured_at_ms"]) if row["location_captured_at_ms"] is not None else None,
            )

        events: list[RelayEventResponse] = []
        if include_events:
            ev_rows = conn.execute(
                "SELECT * FROM gateway_relay_events WHERE message_id = ? ORDER BY created_at_ms ASC, id ASC",
                (row["message_id"],),
            ).fetchall()
            events = [
                RelayEventResponse(
                    id=int(e["id"]),
                    messageId=str(e["message_id"]),
                    eventType=str(e["event_type"]),
                    actor=e["actor"],
                    detail=e["detail"],
                    createdAtMs=int(e["created_at_ms"]),
                )
                for e in ev_rows
            ]

        row_keys = set(row.keys())
        return IncidentResponse(
            messageId=str(row["message_id"]),
            originDeviceId=str(row["origin_device_id"]),
            submittedByDeviceId=row["submitted_by_device_id"],
            createdAtMs=int(row["created_at_ms"]),
            expiresAtMs=int(row["expires_at_ms"]),
            receivedAtMs=int(row["received_at_ms"]),
            category=str(row["category"]),
            priority=int(row["priority"]),
            content=str(row["content"]),
            location=loc,
            affectedPeople=int(row["affected_people"]) if row["affected_people"] is not None else None,
            protocolVersion=int(row["protocol_version"]),
            hopsRemaining=int(row["hops_remaining"]),
            immutableDigest=str(row["immutable_digest"]),
            deliveryState=str(row["delivery_state"]),
            signatureVerified=bool(row["signature_verified"]) if "signature_verified" in row_keys else False,
            senderKeyFingerprint=row["sender_key_fingerprint"] if "sender_key_fingerprint" in row_keys else None,
            responderAckBy=row["responder_ack_by"],
            responderAckNote=row["responder_ack_note"],
            responderAckAtMs=int(row["responder_ack_at_ms"]) if row["responder_ack_at_ms"] is not None else None,
            relayEvents=events,
        )
