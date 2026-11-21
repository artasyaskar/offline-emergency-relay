"""
AFTERNET Local Emergency Gateway (FastAPI + SQLite).

Runs on an internet-independent local Wi-Fi or hotspot LAN.
Accepts validated AFTERNET v1 emergency reports from participating phones,
persists them in SQLite, returns durable gateway acknowledgements, and serves
the offline-capable React responder dashboard.
"""

from __future__ import annotations

import asyncio
import csv
import hmac
import io
import ipaddress
import json
import os
import socket
import threading
import time
from contextlib import asynccontextmanager
from pathlib import Path
from typing import AsyncIterator, Callable, Optional

from fastapi import FastAPI, Header, HTTPException, Query, Response
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, StreamingResponse
from fastapi.staticfiles import StaticFiles

from .database import GatewayStore
from .discovery import GatewayDiscoveryResponder
from .schemas import (
    GatewayAckResponse,
    HealthResponse,
    IncidentIngestRequest,
    IncidentResponse,
    ReceiptResponse,
    ResponderAckRequest,
)
from .validation import validate_incident


class _EventHub:
    """Thread-safe SSE fan-out so FastAPI worker threads publish cleanly to async clients."""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._subscribers: list[tuple[asyncio.AbstractEventLoop, asyncio.Queue[str]]] = []

    def subscribe(self) -> tuple[asyncio.AbstractEventLoop, asyncio.Queue[str]]:
        loop = asyncio.get_running_loop()
        queue: asyncio.Queue[str] = asyncio.Queue(maxsize=64)
        with self._lock:
            self._subscribers.append((loop, queue))
        return (loop, queue)

    def unsubscribe(self, entry: tuple[asyncio.AbstractEventLoop, asyncio.Queue[str]]) -> None:
        with self._lock:
            if entry in self._subscribers:
                self._subscribers.remove(entry)

    def publish(self, event_name: str, payload: dict[str, object]) -> None:
        data = f"event: {event_name}\ndata: {json.dumps(payload, separators=(',', ':'))}\n\n"
        with self._lock:
            subs = list(self._subscribers)
        for loop, queue in subs:
            try:
                if not loop.is_closed():
                    def _enqueue(q: asyncio.Queue[str] = queue, msg: str = data) -> None:
                        if q.full():
                            try:
                                q.get_nowait()
                            except asyncio.QueueEmpty:
                                pass
                        q.put_nowait(msg)

                    loop.call_soon_threadsafe(_enqueue)
            except RuntimeError:
                continue


def _detect_lan_urls(port: int) -> list[str]:
    ips: set[str] = set()
    try:
        for family, _, _, _, sockaddr in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            if family != socket.AF_INET:
                continue
            ip = sockaddr[0]
            try:
                addr = ipaddress.ip_address(ip)
                if addr.is_private and not addr.is_loopback and not addr.is_link_local:
                    ips.add(ip)
            except ValueError:
                continue
    except OSError:
        pass
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("192.0.2.1", 80))
            ip = s.getsockname()[0]
            addr = ipaddress.ip_address(ip)
            if addr.is_private and not addr.is_loopback and not addr.is_link_local:
                ips.add(ip)
    except (OSError, ValueError):
        pass
    return [f"http://{ip}:{port}" for ip in sorted(ips)]


def create_app(
    db_path: Optional[Path] = None,
    clock_ms: Optional[Callable[[], int]] = None,
    dashboard_dist_dir: Optional[Path] = None,
    responder_token: Optional[str] = None,
    station_name: Optional[str] = None,
    enable_discovery: bool = False,
) -> FastAPI:
    resolved_db = db_path or Path(
        os.environ.get("AFTERNET_GATEWAY_DB", str(Path(__file__).resolve().parent.parent / "data" / "gateway.db"))
    )
    resolved_dist = dashboard_dist_dir or (Path(__file__).resolve().parent.parent.parent / "dashboard" / "dist")
    expected_token = responder_token if responder_token is not None else os.environ.get("AFTERNET_RESPONDER_TOKEN")
    resolved_station = (
        station_name
        or os.environ.get("AFTERNET_STATION_NAME")
        or "AFTERNET Local Station"
    ).strip() or "AFTERNET Local Station"
    listen_port = int(os.environ.get("AFTERNET_PORT", "8765"))
    now_fn = clock_ms or (lambda: int(time.time() * 1000))

    store = GatewayStore(resolved_db)
    hub = _EventHub()
    discovery = (
        GatewayDiscoveryResponder(
            gateway_id=store.gateway_id,
            http_port=listen_port,
            station_name=resolved_station,
        )
        if enable_discovery
        else None
    )

    @asynccontextmanager
    async def lifespan(_app: FastAPI) -> AsyncIterator[None]:
        if discovery is not None:
            discovery.start()
        try:
            yield
        finally:
            if discovery is not None:
                discovery.stop()

    app = FastAPI(
        title="AFTERNET Local Emergency Gateway",
        version="0.5.0-rc",
        description="Internet-independent local LAN emergency report ingestion and responder gateway.",
        lifespan=lifespan,
    )
    app.state.store = store
    app.state.hub = hub

    # Allow local dashboard dev server & LAN browser origins cleanly.
    app.add_middleware(
        CORSMiddleware,
        allow_origins=["*"],
        allow_credentials=False,
        allow_methods=["GET", "POST", "OPTIONS"],
        allow_headers=["*"],
    )

    @app.get("/api/v1/health", response_model=HealthResponse)
    def health() -> HealthResponse:
        s = store.stats()
        return HealthResponse(
            status="ok",
            gatewayId=store.gateway_id,
            stationName=resolved_station,
            protocolVersion=1,
            incidentCount=s.total,
            criticalHighCount=s.crit_high,
            acknowledgedCount=s.acked,
            unacknowledgedCriticalCount=s.unacked_crit,
            totalAffectedPeople=s.total_affected_people,
            activeCarrierCount=s.active_carrier_count,
            avgDeliveryLatencyMs=s.avg_delivery_latency_ms,
            relayedCount=s.relayed_count,
            directCount=s.direct_count,
            categoryCounts=s.category_counts,
            lanUrls=_detect_lan_urls(listen_port),
            serverTimeMs=now_fn(),
        )

    @app.post("/api/v1/incidents", response_model=GatewayAckResponse)
    def ingest_incident(payload: IncidentIngestRequest) -> GatewayAckResponse:
        now = now_fn()
        reason = validate_incident(payload, now_ms=now)
        if reason is not None:
            status_code = 422 if reason != "TOO_LARGE" else 413
            raise HTTPException(status_code=status_code, detail={"status": "REJECTED", "reason": reason})

        outcome = store.ingest_incident(payload, now_ms=now)
        if outcome.status == "CONFLICT":
            raise HTTPException(
                status_code=409,
                detail={"status": "REJECTED", "reason": "CONFLICTING_DUPLICATE"},
            )
        if outcome.status == "INVALID_SIGNATURE":
            raise HTTPException(
                status_code=422,
                detail={"status": "REJECTED", "reason": "INVALID_SIGNATURE"},
            )

        if outcome.status == "STORED":
            hub.publish(
                "incident_received",
                {
                    "messageId": payload.messageId,
                    "priority": payload.priority,
                    "category": payload.category,
                    "receivedAtMs": outcome.received_at_ms,
                },
            )

        return GatewayAckResponse(
            status=outcome.status,
            messageId=payload.messageId,
            deliveryState=outcome.delivery_state,
            gatewayId=store.gateway_id,
            receivedAtMs=outcome.received_at_ms,
            responderAckBy=outcome.responder_ack_by,
            responderAckNote=outcome.responder_ack_note,
            responderAckAtMs=outcome.responder_ack_at_ms,
        )

    @app.get("/api/v1/incidents", response_model=list[IncidentResponse])
    def list_incidents(
        category: Optional[str] = Query(default=None),
        deliveryState: Optional[str] = Query(default=None),
        maxPriority: Optional[int] = Query(default=None, ge=1, le=5),
        q: Optional[str] = Query(default=None),
        sort: str = Query(default="urgency"),
    ) -> list[IncidentResponse]:
        return store.list_incidents(
            category=category,
            delivery_state=deliveryState,
            max_priority=maxPriority,
            search=q,
            sort=sort,
        )

    @app.get("/api/v1/incidents/export")
    def export_incidents(
        format: str = Query(default="csv"),
        category: Optional[str] = Query(default=None),
        deliveryState: Optional[str] = Query(default=None),
    ) -> Response:
        rows = store.list_incidents(category=category, delivery_state=deliveryState, sort="urgency")
        fmt = format.lower().strip()
        if fmt == "json":
            body = json.dumps(
                {
                    "gatewayId": store.gateway_id,
                    "stationName": resolved_station,
                    "exportedAtMs": now_fn(),
                    "incidentCount": len(rows),
                    "incidents": [r.model_dump() for r in rows],
                },
                indent=2,
            )
            return Response(
                content=body,
                media_type="application/json",
                headers={"Content-Disposition": 'attachment; filename="afternet-incidents.json"'},
            )
        if fmt != "csv":
            raise HTTPException(status_code=422, detail={"error": "Unsupported format; use csv or json"})

        buf = io.StringIO()
        writer = csv.writer(buf)
        writer.writerow(
            [
                "messageId",
                "category",
                "priority",
                "deliveryState",
                "content",
                "affectedPeople",
                "latitude",
                "longitude",
                "locationAccuracyM",
                "createdAtMs",
                "receivedAtMs",
                "expiresAtMs",
                "originDeviceId",
                "submittedByDeviceId",
                "signatureVerified",
                "senderKeyFingerprint",
                "responderAckBy",
                "responderAckNote",
                "responderAckAtMs",
                "immutableDigest",
            ]
        )
        for r in rows:
            writer.writerow(
                [
                    r.messageId,
                    r.category,
                    r.priority,
                    r.deliveryState,
                    r.content,
                    r.affectedPeople if r.affectedPeople is not None else "",
                    r.location.lat if r.location else "",
                    r.location.lon if r.location else "",
                    r.location.accuracyM if (r.location and r.location.accuracyM is not None) else "",
                    r.createdAtMs,
                    r.receivedAtMs,
                    r.expiresAtMs,
                    r.originDeviceId,
                    r.submittedByDeviceId or "",
                    str(r.signatureVerified).lower(),
                    r.senderKeyFingerprint or "",
                    r.responderAckBy or "",
                    r.responderAckNote or "",
                    r.responderAckAtMs if r.responderAckAtMs is not None else "",
                    r.immutableDigest,
                ]
            )
        return Response(
            content=buf.getvalue(),
            media_type="text/csv; charset=utf-8",
            headers={"Content-Disposition": 'attachment; filename="afternet-incidents.csv"'},
        )

    @app.get("/api/v1/incidents/{message_id}", response_model=IncidentResponse)
    def get_incident(message_id: str) -> IncidentResponse:
        incident = store.get_incident(message_id)
        if incident is None:
            raise HTTPException(status_code=404, detail={"error": "Incident not found"})
        return incident

    @app.post("/api/v1/incidents/{message_id}/acknowledge", response_model=IncidentResponse)
    def acknowledge_incident(
        message_id: str,
        req: ResponderAckRequest,
        x_responder_token: Optional[str] = Header(default=None),
    ) -> IncidentResponse:
        if expected_token and (not x_responder_token or not hmac.compare_digest(x_responder_token, expected_token)):
            raise HTTPException(status_code=403, detail={"error": "Invalid responder authorization token"})
        updated = store.acknowledge_incident(
            message_id=message_id,
            responder_name=req.responderName,
            note=req.note,
            now_ms=now_fn(),
        )
        if updated is None:
            raise HTTPException(status_code=404, detail={"error": "Incident not found"})
        hub.publish(
            "incident_acknowledged",
            {
                "messageId": message_id,
                "responderName": updated.responderAckBy,
                "acknowledgedAtMs": updated.responderAckAtMs,
            },
        )
        return updated

    @app.get("/api/v1/receipts", response_model=list[ReceiptResponse])
    def list_receipts(messageIds: Optional[str] = Query(default=None)) -> list[ReceiptResponse]:
        parsed_ids: Optional[list[str]] = None
        if messageIds is not None:
            parsed_ids = [part.strip() for part in messageIds.split(",") if part.strip()]
        return store.list_receipts(parsed_ids)

    @app.get("/api/v1/events", include_in_schema=False)
    async def event_stream(once: bool = Query(default=False)) -> StreamingResponse:
        async def generate() -> AsyncIterator[str]:
            hello = json.dumps({"event": "connected", "gatewayId": store.gateway_id}, separators=(",", ":"))
            yield f"event: connected\ndata: {hello}\n\n"
            if once:
                return
            entry = hub.subscribe()
            _, queue = entry
            try:
                while True:
                    try:
                        chunk = await asyncio.wait_for(queue.get(), timeout=15.0)
                        yield chunk
                    except asyncio.TimeoutError:
                        yield ": ping\n\n"
            finally:
                hub.unsubscribe(entry)

        return StreamingResponse(
            generate(),
            media_type="text/event-stream",
            headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"},
        )

    # Serve compiled offline React dashboard if present (zero internet required on LAN).
    if resolved_dist.is_dir() and (resolved_dist / "index.html").is_file():
        assets_dir = resolved_dist / "assets"
        if assets_dir.is_dir():
            app.mount("/assets", StaticFiles(directory=str(assets_dir)), name="dashboard_assets")

        @app.get("/", include_in_schema=False)
        def serve_index() -> FileResponse:
            return FileResponse(str(resolved_dist / "index.html"))

    return app


app = create_app(enable_discovery=(os.environ.get("AFTERNET_ENABLE_DISCOVERY") == "1"))
