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

from .schemas import (
    IncidentIngestRequest,
    IncidentResponse,
    LocationModel,
    RelayEventResponse,
)
from .validation import immutable_digest


@dataclass(frozen=True)
class IngestOutcome:
    status: str  # "STORED", "DUPLICATE_STORED", or "CONFLICT"
    delivery_state: str
    received_at_ms: int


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

        with self._lock, self._connect() as conn:
            existing = conn.execute(
                "SELECT immutable_digest, delivery_state, received_at_ms FROM gateway_incidents WHERE message_id = ?",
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

            conn.execute(
                """
                INSERT INTO gateway_incidents (
                    message_id, origin_device_id, submitted_by_device_id,
                    created_at_ms, expires_at_ms, received_at_ms,
                    category, priority, content,
                    latitude, longitude, location_accuracy_m, location_captured_at_ms,
                    affected_people, protocol_version, hops_remaining,
                    immutable_digest, delivery_state
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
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
                    req.content.strip(),
                    req.location.lat if req.location else None,
                    req.location.lon if req.location else None,
                    req.location.accuracyM if req.location else None,
                    req.location.capturedAtMs if req.location else None,
                    req.affectedPeople,
                    req.protocolVersion,
                    req.hopsRemaining,
                    digest,
                    "RECEIVED_BY_GATEWAY",
                ),
            )
            via = f"submitted by {actor[:8]}" if req.submittedByDeviceId else f"origin {req.originDeviceId[:8]}"
            conn.execute(
                "INSERT INTO gateway_relay_events(message_id, event_type, actor, detail, created_at_ms) "
                "VALUES (?, ?, ?, ?, ?)",
                (
                    req.messageId,
                    "GATEWAY_RECEIVED",
                    actor,
                    f"Validated and stored at local gateway ({via}); awaiting responder review",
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

        where_sql = ("WHERE " + " AND ".join(clauses)) if clauses else ""
        with self._lock, self._connect() as conn:
            rows = conn.execute(
                f"SELECT * FROM gateway_incidents {where_sql} ORDER BY priority ASC, received_at_ms DESC",
                params,
            ).fetchall()
            return [self._row_to_incident(conn, row, include_events=False) for row in rows]

    def get_incident(self, message_id: str) -> Optional[IncidentResponse]:
        with self._lock, self._connect() as conn:
            row = conn.execute(
                "SELECT * FROM gateway_incidents WHERE message_id = ?",
                (message_id,),
            ).fetchone()
            if row is None:
                return None
            return self._row_to_incident(conn, row, include_events=True)

    def stats(self) -> tuple[int, int, int]:
        with self._lock, self._connect() as conn:
            row = conn.execute(
                """
                SELECT
                    COUNT(*) AS total,
                    SUM(CASE WHEN priority <= 2 THEN 1 ELSE 0 END) AS crit_high,
                    SUM(CASE WHEN delivery_state = 'ACKNOWLEDGED_BY_RESPONDER' THEN 1 ELSE 0 END) AS acked
                FROM gateway_incidents
                """
            ).fetchone()
            return (
                int(row["total"] or 0),
                int(row["crit_high"] or 0),
                int(row["acked"] or 0),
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
            responderAckBy=row["responder_ack_by"],
            responderAckNote=row["responder_ack_note"],
            responderAckAtMs=int(row["responder_ack_at_ms"]) if row["responder_ack_at_ms"] is not None else None,
            relayEvents=events,
        )
