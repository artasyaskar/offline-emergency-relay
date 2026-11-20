"""Automated acceptance tests for the AFTERNET Local Emergency Gateway (FastAPI + SQLite)."""

from __future__ import annotations

from pathlib import Path
from fastapi.testclient import TestClient

from app.main import create_app
from app.schemas import IncidentIngestRequest, LocationModel
from app.validation import immutable_digest

BASE_NOW_MS = 1_800_000_000_000
ORIGIN_ID = "aaaaaaaa-0000-4000-8000-000000000001"
CARRIER_ID = "cccccccc-0000-4000-8000-000000000003"
MSG_ID_1 = "3f2b8c1e-5d7a-4b9e-8c21-0a6f4d9e7b53"
MSG_ID_2 = "7a9d4e20-1c8b-4f11-9a02-5c4d3e2f1a09"


def sample_payload(
    message_id: str = MSG_ID_1,
    category: str = "MEDICAL",
    priority: int = 1,
    content: str = "Two injured near the northern footbridge, road blocked.",
    affected_people: int | None = 2,
    expires_at_ms: int = BASE_NOW_MS + 86_400_000,
) -> dict:
    return {
        "type": "MESSAGE",
        "protocolVersion": 1,
        "messageId": message_id,
        "originDeviceId": ORIGIN_ID,
        "submittedByDeviceId": CARRIER_ID,
        "createdAtMs": BASE_NOW_MS - 10_000,
        "expiresAtMs": expires_at_ms,
        "category": category,
        "priority": priority,
        "content": content,
        "location": {
            "lat": 31.5497,
            "lon": 74.3436,
            "accuracyM": 12.5,
            "capturedAtMs": BASE_NOW_MS - 12_000,
        },
        "affectedPeople": affected_people,
        "hopsRemaining": 6,
        "replicationRemaining": 0,
    }


def test_ingest_validate_persist_ack_and_duplicate_idempotency(tmp_path: Path) -> None:
    db = tmp_path / "gw.db"
    client = TestClient(create_app(db_path=db, clock_ms=lambda: BASE_NOW_MS))

    health = client.get("/api/v1/health")
    assert health.status_code == 200
    assert health.json()["status"] == "ok"
    assert health.json()["incidentCount"] == 0

    # First submission stores and returns RECEIVED_BY_GATEWAY (never ACKNOWLEDGED_BY_RESPONDER).
    res1 = client.post("/api/v1/incidents", json=sample_payload())
    assert res1.status_code == 200
    body1 = res1.json()
    assert body1["status"] == "STORED"
    assert body1["deliveryState"] == "RECEIVED_BY_GATEWAY"
    assert body1["messageId"] == MSG_ID_1

    # Duplicate submission does NOT create a second row.
    res2 = client.post("/api/v1/incidents", json=sample_payload())
    assert res2.status_code == 200
    assert res2.json()["status"] == "DUPLICATE_STORED"

    listing = client.get("/api/v1/incidents").json()
    assert len(listing) == 1
    assert listing[0]["deliveryState"] == "RECEIVED_BY_GATEWAY"


def test_conflicting_duplicate_is_rejected_and_preserves_original(tmp_path: Path) -> None:
    db = tmp_path / "gw-conflict.db"
    client = TestClient(create_app(db_path=db, clock_ms=lambda: BASE_NOW_MS))

    assert client.post("/api/v1/incidents", json=sample_payload()).status_code == 200

    tampered = sample_payload(content="Tampered hoax payload")
    res = client.post("/api/v1/incidents", json=tampered)
    assert res.status_code == 409
    assert res.json()["detail"]["reason"] == "CONFLICTING_DUPLICATE"

    detail = client.get(f"/api/v1/incidents/{MSG_ID_1}").json()
    assert detail["content"] == "Two injured near the northern footbridge, road blocked."
    assert any(ev["eventType"] == "CONFLICT_REJECTED" for ev in detail["relayEvents"])


def test_invalid_and_expired_reports_are_refused(tmp_path: Path) -> None:
    db = tmp_path / "gw-invalid.db"
    client = TestClient(create_app(db_path=db, clock_ms=lambda: BASE_NOW_MS))

    expired = sample_payload(message_id=MSG_ID_2, expires_at_ms=BASE_NOW_MS - 1_000)
    assert client.post("/api/v1/incidents", json=expired).status_code == 422

    bad_cat = sample_payload(message_id=MSG_ID_2, category="NONEXISTENT")
    assert client.post("/api/v1/incidents", json=bad_cat).status_code == 422

    too_big = sample_payload(message_id=MSG_ID_2, content="X" * 1001)
    assert client.post("/api/v1/incidents", json=too_big).status_code == 413

    assert client.get("/api/v1/incidents").json() == []


def test_persistence_across_gateway_restart_and_explicit_responder_ack(tmp_path: Path) -> None:
    db = tmp_path / "gw-restart.db"
    app1 = create_app(db_path=db, clock_ms=lambda: BASE_NOW_MS, responder_token="secret-demo-token")
    client1 = TestClient(app1)
    assert client1.post("/api/v1/incidents", json=sample_payload()).status_code == 200
    gw_id_1 = client1.get("/api/v1/health").json()["gatewayId"]

    # Simulate complete gateway server restart on the same SQLite database file.
    app2 = create_app(db_path=db, clock_ms=lambda: BASE_NOW_MS + 5_000, responder_token="secret-demo-token")
    client2 = TestClient(app2)
    assert client2.get("/api/v1/health").json()["gatewayId"] == gw_id_1
    assert len(client2.get("/api/v1/incidents").json()) == 1

    # Unauthorized responder ack blocked when token is configured.
    unauth = client2.post(
        f"/api/v1/incidents/{MSG_ID_1}/acknowledge",
        json={"responderName": "Rescue Unit 4", "note": "Dispatched"},
    )
    assert unauth.status_code == 403

    # Authorized responder explicitly sets ACKNOWLEDGED_BY_RESPONDER.
    ok = client2.post(
        f"/api/v1/incidents/{MSG_ID_1}/acknowledge",
        headers={"X-Responder-Token": "secret-demo-token"},
        json={"responderName": "Rescue Unit 4", "note": "Ambulance en route via Canal Road"},
    )
    assert ok.status_code == 200
    data = ok.json()
    assert data["deliveryState"] == "ACKNOWLEDGED_BY_RESPONDER"
    assert data["responderAckBy"] == "Rescue Unit 4"
    assert any(ev["eventType"] == "RESPONDER_ACKNOWLEDGED" for ev in data["relayEvents"])


def test_immutable_digest_matches_kotlin_protocol_rules() -> None:
    req = IncidentIngestRequest(
        messageId=MSG_ID_1,
        originDeviceId=ORIGIN_ID,
        createdAtMs=BASE_NOW_MS,
        expiresAtMs=BASE_NOW_MS + 86_400_000,
        category="MEDICAL",
        priority=1,
        content="Test digest parity",
        location=LocationModel(lat=31.5497, lon=74.3436, accuracyM=12.5),
        hopsRemaining=8,
        replicationRemaining=16,
    )
    relayed = req.model_copy(update={"hopsRemaining": 3, "replicationRemaining": 1})
    assert immutable_digest(req) == immutable_digest(relayed)


def test_blank_responder_name_rejected_and_offline_dashboard_served(tmp_path: Path) -> None:
    db = tmp_path / "gw-hardening.db"
    dist_dir = Path(__file__).resolve().parent.parent.parent / "dashboard" / "dist"
    client = TestClient(create_app(db_path=db, clock_ms=lambda: BASE_NOW_MS, dashboard_dist_dir=dist_dir))

    assert client.post("/api/v1/incidents", json=sample_payload()).status_code == 200

    # Whitespace-only responder name must be rejected rather than storing empty acknowledgement.
    blank_ack = client.post(
        f"/api/v1/incidents/{MSG_ID_1}/acknowledge",
        json={"responderName": "   ", "note": "ignored"},
    )
    assert blank_ack.status_code == 422

    # Negative location accuracy must be rejected cleanly.
    bad_loc = sample_payload(message_id=MSG_ID_2)
    bad_loc["location"]["accuracyM"] = -5.0
    assert client.post("/api/v1/incidents", json=bad_loc).status_code == 422

    # Built offline React dashboard is served directly by FastAPI when dist/ exists.
    if (dist_dir / "index.html").is_file():
        index_res = client.get("/")
        assert index_res.status_code == 200
        assert "AFTERNET" in index_res.text
