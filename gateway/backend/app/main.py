"""
AFTERNET Local Emergency Gateway (FastAPI + SQLite).

Runs on an internet-independent local Wi-Fi or hotspot LAN.
Accepts validated AFTERNET v1 emergency reports from participating phones,
persists them in SQLite, returns durable gateway acknowledgements, and serves
the offline-capable React responder dashboard.
"""

from __future__ import annotations

import hmac
import os
import time
from pathlib import Path
from typing import Callable, Optional

from fastapi import FastAPI, Header, HTTPException, Query
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse
from fastapi.staticfiles import StaticFiles

from .database import GatewayStore
from .schemas import (
    GatewayAckResponse,
    HealthResponse,
    IncidentIngestRequest,
    IncidentResponse,
    ResponderAckRequest,
)
from .validation import validate_incident


def create_app(
    db_path: Optional[Path] = None,
    clock_ms: Optional[Callable[[], int]] = None,
    dashboard_dist_dir: Optional[Path] = None,
    responder_token: Optional[str] = None,
) -> FastAPI:
    resolved_db = db_path or Path(
        os.environ.get("AFTERNET_GATEWAY_DB", str(Path(__file__).resolve().parent.parent / "data" / "gateway.db"))
    )
    resolved_dist = dashboard_dist_dir or (Path(__file__).resolve().parent.parent.parent / "dashboard" / "dist")
    expected_token = responder_token if responder_token is not None else os.environ.get("AFTERNET_RESPONDER_TOKEN")
    now_fn = clock_ms or (lambda: int(time.time() * 1000))

    store = GatewayStore(resolved_db)

    app = FastAPI(
        title="AFTERNET Local Emergency Gateway",
        version="0.3.0-beta",
        description="Internet-independent local LAN emergency report ingestion and responder gateway.",
    )
    app.state.store = store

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
        total, crit_high, acked = store.stats()
        return HealthResponse(
            status="ok",
            gatewayId=store.gateway_id,
            protocolVersion=1,
            incidentCount=total,
            criticalHighCount=crit_high,
            acknowledgedCount=acked,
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

        return GatewayAckResponse(
            status=outcome.status,
            messageId=payload.messageId,
            deliveryState=outcome.delivery_state,
            gatewayId=store.gateway_id,
            receivedAtMs=outcome.received_at_ms,
        )

    @app.get("/api/v1/incidents", response_model=list[IncidentResponse])
    def list_incidents(
        category: Optional[str] = Query(default=None),
        deliveryState: Optional[str] = Query(default=None),
        maxPriority: Optional[int] = Query(default=None, ge=1, le=5),
    ) -> list[IncidentResponse]:
        return store.list_incidents(
            category=category,
            delivery_state=deliveryState,
            max_priority=maxPriority,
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
        return updated

    # Serve compiled offline React dashboard if present (zero internet required on LAN).
    if resolved_dist.is_dir() and (resolved_dist / "index.html").is_file():
        assets_dir = resolved_dist / "assets"
        if assets_dir.is_dir():
            app.mount("/assets", StaticFiles(directory=str(assets_dir)), name="dashboard_assets")

        @app.get("/", include_in_schema=False)
        def serve_index() -> FileResponse:
            return FileResponse(str(resolved_dist / "index.html"))

    return app


app = create_app()
