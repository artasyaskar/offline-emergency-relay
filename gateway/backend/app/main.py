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
import hashlib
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
from .relay_packet import decode_message_packet, encode_receipt_packet
from .schemas import (
    AdvisoryCreateRequest,
    AdvisoryResponse,
    ClusterResponse,
    GatewayAckResponse,
    HealthResponse,
    IncidentIngestRequest,
    IncidentResponse,
    MobileDistributionResponse,
    ReceiptResponse,
    RelayPacketRequest,
    RelayPacketResponse,
    ResponderAckRequest,
    SitrepResponse,
    StationSyncBundle,
    SyncImportResult,
    WelfareCheckInItem,
)
from .triage import compute_clusters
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


_DEFAULT_RELEASES_URL = "https://github.com/artasyaskar/offline-emergency-relay/releases"
_APK_SHA_CACHE: dict[tuple[str, int, int], str] = {}


def _resolve_local_android_apk(repo_root: Path, explicit_path: Optional[Path] = None) -> Optional[Path]:
    """Resolve an external signed Android release APK on this station (never stored in Git)."""
    if explicit_path is not None:
        return explicit_path if explicit_path.is_file() else None
    env_apk = os.environ.get("AFTERNET_ANDROID_APK_PATH", "").strip()
    if env_apk:
        candidate = Path(env_apk)
        if candidate.is_file():
            return candidate
    for candidate in (
        repo_root / "gateway" / "backend" / "downloads" / "afternet-release.apk",
        repo_root / "android-app" / "app" / "build" / "outputs" / "apk" / "release" / "app-release.apk",
    ):
        if candidate.is_file():
            return candidate
    return None


def _apk_sha256_hex(path: Path) -> str:
    stat = path.stat()
    key = (str(path), stat.st_mtime_ns, stat.st_size)
    cached = _APK_SHA_CACHE.get(key)
    if cached is not None:
        return cached
    digest = hashlib.sha256()
    with path.open("rb") as fh:
        for chunk in iter(lambda: fh.read(65_536), b""):
            digest.update(chunk)
    hex_digest = digest.hexdigest().upper()
    _APK_SHA_CACHE[key] = hex_digest
    return hex_digest


def create_app(
    db_path: Optional[Path] = None,
    clock_ms: Optional[Callable[[], int]] = None,
    dashboard_dist_dir: Optional[Path] = None,
    responder_token: Optional[str] = None,
    station_name: Optional[str] = None,
    enable_discovery: bool = False,
    android_apk_path: Optional[Path] = None,
) -> FastAPI:
    resolved_db = db_path or Path(
        os.environ.get("AFTERNET_GATEWAY_DB", str(Path(__file__).resolve().parent.parent / "data" / "gateway.db"))
    )
    resolved_dist = dashboard_dist_dir or (Path(__file__).resolve().parent.parent.parent / "dashboard" / "dist")
    repo_root = Path(__file__).resolve().parents[3]
    releases_url = (os.environ.get("AFTERNET_RELEASES_URL", _DEFAULT_RELEASES_URL).strip() or _DEFAULT_RELEASES_URL)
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
        version="0.7.0-rc",
        description="Internet-independent local LAN emergency report ingestion and responder gateway.",
        lifespan=lifespan,
    )
    app.state.store = store
    app.state.hub = hub

    def _require_responder_auth(token: Optional[str]) -> None:
        if expected_token and (not token or not hmac.compare_digest(token, expected_token)):
            raise HTTPException(status_code=403, detail={"error": "Invalid responder authorization token"})

    def _ingest_validated_payload(payload: IncidentIngestRequest, now: int) -> GatewayAckResponse:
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
        now = now_fn()
        s = store.stats(now_ms=now)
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
            activeAdvisoryCount=s.active_advisory_count,
            welfareCheckInCount=s.welfare_checkin_count,
            categoryCounts=s.category_counts,
            resourceCounts=s.resource_counts,
            lanUrls=_detect_lan_urls(listen_port),
            serverTimeMs=now,
        )

    @app.post("/api/v1/incidents", response_model=GatewayAckResponse)
    def ingest_incident(payload: IncidentIngestRequest) -> GatewayAckResponse:
        return _ingest_validated_payload(payload, now=now_fn())

    @app.post("/api/v1/relay-packet", response_model=GatewayAckResponse)
    def ingest_relay_packet(req: RelayPacketRequest) -> GatewayAckResponse:
        try:
            raw_obj = decode_message_packet(req.packet)
            payload = IncidentIngestRequest(**raw_obj)
        except Exception as exc:
            raise HTTPException(
                status_code=422,
                detail={"status": "REJECTED", "reason": f"INVALID_RELAY_PACKET: {exc}"},
            ) from exc
        return _ingest_validated_payload(payload, now=now_fn())

    @app.get("/api/v1/clusters", response_model=list[ClusterResponse])
    def list_clusters(radiusM: float = Query(default=250.0, ge=50.0, le=5000.0)) -> list[ClusterResponse]:
        incidents = store.list_incidents(sort="triage", now_ms=now_fn())
        return compute_clusters(incidents, radius_m=radiusM)

    @app.get("/api/v1/welfare", response_model=list[WelfareCheckInItem])
    def search_welfare(q: str = Query(..., min_length=2, max_length=120)) -> list[WelfareCheckInItem]:
        """Privacy-scoped survivor check-in lookup returning ONLY `[SAFE CHECK-IN]` records."""
        return store.search_welfare_checkins(query=q, now_ms=now_fn())

    @app.get("/api/v1/sitrep", response_model=SitrepResponse)
    def get_sitrep() -> SitrepResponse:
        return store.generate_sitrep(station_name=resolved_station, now_ms=now_fn())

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
            now_ms=now_fn(),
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
        incident = store.get_incident(message_id, now_ms=now_fn())
        if incident is None:
            raise HTTPException(status_code=404, detail={"error": "Incident not found"})
        return incident

    @app.get("/api/v1/incidents/{message_id}/receipt-packet", response_model=RelayPacketResponse)
    def get_receipt_packet(message_id: str) -> RelayPacketResponse:
        incident = store.get_incident(message_id, now_ms=now_fn())
        if incident is None:
            raise HTTPException(status_code=404, detail={"error": "Incident not found"})
        if (
            incident.deliveryState != "ACKNOWLEDGED_BY_RESPONDER"
            or not incident.responderAckBy
            or incident.responderAckAtMs is None
        ):
            raise HTTPException(
                status_code=409,
                detail={"error": "Incident has not yet been acknowledged by an authorized responder"},
            )
        packet = encode_receipt_packet(
            {
                "type": "RECEIPT",
                "messageId": incident.messageId,
                "deliveryState": incident.deliveryState,
                "gatewayId": store.gateway_id,
                "responderName": incident.responderAckBy,
                "note": incident.responderAckNote,
                "acknowledgedAtMs": incident.responderAckAtMs,
            }
        )
        return RelayPacketResponse(packet=packet, messageId=incident.messageId)

    @app.post("/api/v1/incidents/{message_id}/acknowledge", response_model=IncidentResponse)
    def acknowledge_incident(
        message_id: str,
        req: ResponderAckRequest,
        x_responder_token: Optional[str] = Header(default=None),
    ) -> IncidentResponse:
        _require_responder_auth(x_responder_token)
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

    @app.get("/api/v1/advisories", response_model=list[AdvisoryResponse])
    def list_advisories() -> list[AdvisoryResponse]:
        return store.list_active_advisories(now_ms=now_fn())

    @app.post("/api/v1/advisories", response_model=AdvisoryResponse)
    def create_advisory(
        req: AdvisoryCreateRequest,
        x_responder_token: Optional[str] = Header(default=None),
    ) -> AdvisoryResponse:
        _require_responder_auth(x_responder_token)
        advisory = store.create_advisory(
            station_name=resolved_station,
            severity=req.severity,
            title=req.title,
            body=req.body,
            issued_by=req.issuedBy,
            ttl_hours=req.ttlHours,
            now_ms=now_fn(),
        )
        hub.publish(
            "advisory_published",
            {
                "advisoryId": advisory.advisoryId,
                "severity": advisory.severity,
                "title": advisory.title,
            },
        )
        return advisory

    @app.get("/api/v1/sync/bundle", response_model=StationSyncBundle)
    def export_sync_bundle() -> Response:
        bundle = store.export_sync_bundle(station_name=resolved_station, now_ms=now_fn())
        return Response(
            content=bundle.model_dump_json(indent=2),
            media_type="application/json",
            headers={"Content-Disposition": 'attachment; filename="afternet-station-sync.json"'},
        )

    @app.post("/api/v1/sync/bundle", response_model=SyncImportResult)
    def import_sync_bundle(
        bundle: StationSyncBundle,
        x_responder_token: Optional[str] = Header(default=None),
    ) -> SyncImportResult:
        _require_responder_auth(x_responder_token)
        try:
            result = store.import_sync_bundle(bundle, now_ms=now_fn())
        except ValueError as exc:
            raise HTTPException(status_code=422, detail={"error": str(exc)}) from exc
        hub.publish(
            "sync_bundle_imported",
            {
                "sourceGatewayId": result.sourceGatewayId,
                "stored": result.stored,
                "acksMerged": result.acksMerged,
                "advisoriesMerged": result.advisoriesMerged,
            },
        )
        return result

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

    @app.get("/api/v1/mobile-distribution", response_model=MobileDistributionResponse)
    def mobile_distribution() -> MobileDistributionResponse:
        apk = _resolve_local_android_apk(repo_root, explicit_path=android_apk_path)
        lan_urls = _detect_lan_urls(listen_port)
        if apk is not None:
            size_bytes = apk.stat().st_size
            return MobileDistributionResponse(
                androidLocalApkAvailable=True,
                androidApkFilename="afternet-v0.7.0-rc-release.apk",
                androidApkSizeBytes=size_bytes,
                androidApkSha256=_apk_sha256_hex(apk),
                androidApkDownloadPath="/api/v1/download/android-apk",
                androidGithubReleasesUrl=releases_url,
                lanUrls=lan_urls,
            )
        return MobileDistributionResponse(
            androidLocalApkAvailable=False,
            androidGithubReleasesUrl=releases_url,
            lanUrls=lan_urls,
        )

    @app.get("/api/v1/download/android-apk", include_in_schema=False)
    def download_android_apk() -> FileResponse:
        apk = _resolve_local_android_apk(repo_root, explicit_path=android_apk_path)
        if apk is None:
            raise HTTPException(
                status_code=404,
                detail={"error": "No local Android APK staged on this station."},
            )
        return FileResponse(
            str(apk),
            media_type="application/vnd.android.package-archive",
            filename="afternet-v0.7.0-rc-release.apk",
        )

    # Serve compiled offline React dashboard if present (zero internet required on LAN).
    if resolved_dist.is_dir() and (resolved_dist / "index.html").is_file():
        assets_dir = resolved_dist / "assets"
        if assets_dir.is_dir():
            app.mount("/assets", StaticFiles(directory=str(assets_dir)), name="dashboard_assets")

        @app.get("/", include_in_schema=False)
        def serve_index() -> FileResponse:
            return FileResponse(str(resolved_dist / "index.html"))

        if (resolved_dist / "sw.js").is_file():
            @app.get("/sw.js", include_in_schema=False)
            def serve_sw() -> FileResponse:
                return FileResponse(str(resolved_dist / "sw.js"), media_type="application/javascript")

        if (resolved_dist / "manifest.webmanifest").is_file():
            @app.get("/manifest.webmanifest", include_in_schema=False)
            def serve_manifest() -> FileResponse:
                return FileResponse(str(resolved_dist / "manifest.webmanifest"), media_type="application/manifest+json")

    return app


app = create_app(enable_discovery=(os.environ.get("AFTERNET_ENABLE_DISCOVERY") == "1"))
