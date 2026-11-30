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


def test_ecdsa_p256_cross_language_verification_and_tamper_rejection(tmp_path: Path) -> None:
    """Verifies Python pure-stdlib ECDSA P-256 against a genuine JDK 17 SHA256withECDSA signature."""
    db = tmp_path / "gw-sig.db"
    client = TestClient(create_app(db_path=db, clock_ms=lambda: BASE_NOW_MS))

    jdk_pub = (
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEKocZbomQubIpD2TaGMAjd3RzkWD6vyHRvHwnBTaX7PE9lARLrrq/u4Ip8rSK1/Gw0PO/QYr/ccRPwfn8b6osuA=="
    )
    jdk_sig = "MEUCIHBDzTO71s7NyNN1AR+G0ZfspSFbJy/pyXDeBE7VO/BBAiEAkhKNMsQgJVmwa5/EXwU7YlMTXMT0ByDcAfKJFQX6v+I="
    expected_fp = "7fbb694f7a014c05"

    signed = sample_payload()
    signed["senderPublicKey"] = jdk_pub
    signed["signature"] = jdk_sig

    # Tampered immutable content must fail signature verification cleanly.
    tampered = dict(signed, content="Tampered medical instructions")
    bad_tamper = client.post("/api/v1/incidents", json=tampered)
    assert bad_tamper.status_code == 422
    assert bad_tamper.json()["detail"]["reason"] == "INVALID_SIGNATURE"

    # Half-present signature fields must fail cleanly.
    only_pub = dict(signed)
    del only_pub["signature"]
    assert client.post("/api/v1/incidents", json=only_pub).status_code == 422

    # Valid JDK 17 ECDSA P-256 signature must store cleanly with signatureVerified=True & fingerprint.
    ok_res = client.post("/api/v1/incidents", json=signed)
    assert ok_res.status_code == 200
    assert ok_res.json()["status"] == "STORED"

    detail = client.get(f"/api/v1/incidents/{MSG_ID_1}").json()
    assert detail["signatureVerified"] is True
    assert detail["senderKeyFingerprint"] == expected_fp


def test_receipts_export_search_sort_migration_and_sse(tmp_path: Path) -> None:
    import sqlite3

    db = tmp_path / "gw-v03.db"
    # Create legacy v0.3.0-beta table WITHOUT signature columns and seed 1 pre-existing incident.
    conn = sqlite3.connect(str(db))
    conn.executescript(
        """
        CREATE TABLE gateway_meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);
        INSERT INTO gateway_meta(key, value) VALUES ('gateway_id', '99999999-0000-4000-8000-000000000099');
        CREATE TABLE gateway_incidents (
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
        CREATE TABLE gateway_relay_events (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            message_id TEXT NOT NULL,
            event_type TEXT NOT NULL,
            actor TEXT,
            detail TEXT,
            created_at_ms INTEGER NOT NULL
        );
        """
    )
    legacy_req = IncidentIngestRequest(**sample_payload(message_id=MSG_ID_2, category="FLOOD", priority=3, content="Legacy flood report", affected_people=15))
    conn.execute(
        """
        INSERT INTO gateway_incidents VALUES (
            ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, NULL, NULL
        )
        """,
        (
            MSG_ID_2,
            ORIGIN_ID,
            CARRIER_ID,
            legacy_req.createdAtMs,
            legacy_req.expiresAtMs,
            BASE_NOW_MS - 1_000,
            "FLOOD",
            3,
            "Legacy flood report",
            None,
            None,
            None,
            None,
            15,
            1,
            4,
            immutable_digest(legacy_req),
            "RECEIVED_BY_GATEWAY",
        ),
    )
    conn.commit()
    conn.close()

    client = TestClient(
        create_app(
            db_path=db,
            clock_ms=lambda: BASE_NOW_MS,
            station_name="Lahore Mobile Command",
        )
    )
    assert client.post("/api/v1/incidents", json=sample_payload(message_id=MSG_ID_1, priority=1, affected_people=2)).status_code == 200

    health = client.get("/api/v1/health").json()
    assert health["stationName"] == "Lahore Mobile Command"
    assert health["incidentCount"] == 2
    assert health["totalAffectedPeople"] == 17
    assert health["unacknowledgedCriticalCount"] == 1
    assert health["activeCarrierCount"] == 1
    assert health["avgDeliveryLatencyMs"] is not None

    # Search and sort by affected_people descending puts MSG_ID_2 (15) ahead of MSG_ID_1 (2).
    sorted_affected = client.get("/api/v1/incidents?sort=affected").json()
    assert [i["messageId"] for i in sorted_affected] == [MSG_ID_2, MSG_ID_1]
    searched = client.get("/api/v1/incidents?q=Legacy").json()
    assert [i["messageId"] for i in searched] == [MSG_ID_2]

    # Receipts endpoint returns only acknowledged incidents.
    assert client.get(f"/api/v1/receipts?messageIds={MSG_ID_1},{MSG_ID_2}").json() == []
    assert (
        client.post(
            f"/api/v1/incidents/{MSG_ID_1}/acknowledge",
            json={"responderName": "Rescue Unit 7", "note": "Team dispatched"},
        ).status_code
        == 200
    )
    receipts = client.get(f"/api/v1/receipts?messageIds={MSG_ID_1},{MSG_ID_2}").json()
    assert len(receipts) == 1
    assert receipts[0]["messageId"] == MSG_ID_1
    assert receipts[0]["responderAckBy"] == "Rescue Unit 7"

    # CSV and JSON offline exports
    csv_res = client.get("/api/v1/incidents/export?format=csv")
    assert csv_res.status_code == 200
    assert "text/csv" in csv_res.headers["content-type"]
    assert "Legacy flood report" in csv_res.text

    json_res = client.get("/api/v1/incidents/export?format=json")
    assert json_res.status_code == 200
    assert json_res.json()["stationName"] == "Lahore Mobile Command"
    assert json_res.json()["incidentCount"] == 2

    # SSE event stream emits connected frame cleanly
    sse_res = client.get("/api/v1/events?once=1")
    assert sse_res.status_code == 200
    assert "event: connected" in sse_res.text


def test_cross_platform_golden_vectors_parity(tmp_path: Path) -> None:
    import json
    from app.crypto import key_fingerprint, verify_ecdsa_p256

    vectors_path = Path(__file__).resolve().parents[3] / "docs" / "protocol-test-vectors-v1.json"
    vectors = json.loads(vectors_path.read_text(encoding="utf-8"))
    sig_vec = vectors["signedEmergencyVector"]
    msg = sig_vec["message"]

    req = IncidentIngestRequest(**msg)
    digest = immutable_digest(req)
    assert digest == sig_vec["expectedImmutableDigest"]
    assert verify_ecdsa_p256(msg["senderPublicKey"], digest, msg["signature"])
    assert key_fingerprint(msg["senderPublicKey"]) == sig_vec["expectedKeyFingerprint"]

    db = tmp_path / "gw-golden.db"
    client = TestClient(create_app(db_path=db, clock_ms=lambda: sig_vec["evalNowMs"]))
    res = client.post("/api/v1/incidents", json=msg)
    assert res.status_code == 200
    assert res.json()["status"] == "STORED"

    detail = client.get(f"/api/v1/incidents/{msg['messageId']}").json()
    assert detail["signatureVerified"] is True
    assert detail["senderKeyFingerprint"] == sig_vec["expectedKeyFingerprint"]

    health = client.get("/api/v1/health").json()
    assert health["incidentCount"] == 1
    assert health["relayedCount"] == 0
    assert health["directCount"] == 1
    assert health["categoryCounts"] == {"MEDICAL": 1}
    assert isinstance(health["lanUrls"], list)

    # TOFU key pinning on the gateway: same originDeviceId claiming unsigned or different key fails 422.
    stripped = dict(msg, messageId=MSG_ID_2, content="Signature stripped downgrade")
    del stripped["senderPublicKey"]
    del stripped["signature"]
    res_stripped = client.post("/api/v1/incidents", json=stripped)
    assert res_stripped.status_code == 422
    assert res_stripped.json()["detail"]["reason"] == "INVALID_SIGNATURE"

    # Separate unsigned carrier-relayed submission updates relayedCount strictly when submittedBy != origin.
    relayed = sample_payload(message_id=MSG_ID_2, category="RESCUE", priority=1, content="Carried relay report")
    relayed["originDeviceId"] = "bbbbbbbb-0000-4000-8000-000000000002"
    relayed["submittedByDeviceId"] = CARRIER_ID
    assert client.post("/api/v1/incidents", json=relayed).status_code == 200
    health2 = client.get("/api/v1/health").json()
    assert health2["relayedCount"] == 1
    assert health2["directCount"] == 1


def test_triage_scoring_explainability_and_spatial_clustering(tmp_path: Path) -> None:
    clock = BASE_NOW_MS + 30 * 60 * 1000  # 30 minutes after BASE_NOW_MS
    db = tmp_path / "gw-triage.db"
    client = TestClient(create_app(db_path=db, clock_ms=lambda: clock))

    msg_near_a = sample_payload(
        message_id=MSG_ID_1,
        category="MEDICAL",
        priority=2,
        content="Multiple injuries at bridge east end",
        affected_people=18,
    )
    msg_near_a["createdAtMs"] = BASE_NOW_MS
    msg_near_a["location"] = {"lat": 31.5204, "lon": 74.3587, "accuracyM": 10.0}

    msg_near_b = sample_payload(
        message_id=MSG_ID_2,
        category="RESCUE",
        priority=1,
        content="Trapped family 90m away",
        affected_people=4,
    )
    msg_near_b["originDeviceId"] = "bbbbbbbb-0000-4000-8000-000000000002"
    msg_near_b["createdAtMs"] = clock - 60_000
    msg_near_b["location"] = {"lat": 31.5210, "lon": 74.3592, "accuracyM": 12.0}

    msg_far = sample_payload(
        message_id="33333333-0000-4000-8000-000000000003",
        category="OTHER",
        priority=3,
        content="Distant shelter water request",
        affected_people=20,
    )
    msg_far["originDeviceId"] = "bbbbbbbb-0000-4000-8000-000000000003"
    msg_far["createdAtMs"] = clock - 60_000
    msg_far["location"] = {"lat": 31.5500, "lon": 74.4000, "accuracyM": 15.0}

    for item in (msg_far, msg_near_a, msg_near_b):
        assert client.post("/api/v1/incidents", json=item).status_code == 200

    triaged = client.get("/api/v1/incidents?sort=triage").json()
    assert len(triaged) == 3
    assert all(i["triageScore"] > 0 and len(i["triageReasons"]) >= 1 for i in triaged)
    # P1/high-affected/aged unacked incidents outrank P3 distant incident
    assert triaged[2]["messageId"] == msg_far["messageId"]
    assert any("18 affected people" in r for r in next(i for i in triaged if i["messageId"] == MSG_ID_1)["triageReasons"])

    clusters = client.get("/api/v1/clusters?radiusM=250").json()
    assert len(clusters) == 2
    hotspot = next(c for c in clusters if c["incidentCount"] == 2)
    assert set(hotspot["messageIds"]) == {MSG_ID_1, MSG_ID_2}
    assert hotspot["totalAffectedPeople"] == 22
    assert hotspot["highestPriority"] == 1


def test_airgapped_relay_packet_ingest_and_receipt_packet_roundtrip(tmp_path: Path) -> None:
    import json
    import zlib
    from app.relay_packet import decode_receipt_packet, encode_message_packet

    vectors_path = Path(__file__).resolve().parents[3] / "docs" / "protocol-test-vectors-v1.json"
    sig_vec = json.loads(vectors_path.read_text(encoding="utf-8"))["signedEmergencyVector"]
    msg = sig_vec["message"]

    packet = encode_message_packet(msg)
    client = TestClient(create_app(db_path=tmp_path / "gw-relay.db", clock_ms=lambda: sig_vec["evalNowMs"]))

    # Bad prefix and zip-bomb payload must reject with 422 cleanly.
    assert client.post("/api/v1/relay-packet", json={"packet": "BADPREFIX:123456789012"}).status_code == 422
    import base64
    bomb = "AFTERNET:V1:" + base64.urlsafe_b64encode(zlib.compress(b"\x00" * 32_768)).decode("ascii").rstrip("=")
    assert client.post("/api/v1/relay-packet", json={"packet": bomb}).status_code == 422

    ingest_res = client.post("/api/v1/relay-packet", json={"packet": packet})
    assert ingest_res.status_code == 200
    assert ingest_res.json()["status"] == "STORED"
    detail = client.get(f"/api/v1/incidents/{msg['messageId']}").json()
    assert detail["signatureVerified"] is True
    assert detail["senderKeyFingerprint"] == sig_vec["expectedKeyFingerprint"]

    # Receipt packet unavailable (409) until acknowledged by responder.
    assert client.get(f"/api/v1/incidents/{msg['messageId']}/receipt-packet").status_code == 409
    assert (
        client.post(
            f"/api/v1/incidents/{msg['messageId']}/acknowledge",
            json={"responderName": "Rescue Unit 9", "note": "Chopper dispatched"},
        ).status_code
        == 200
    )
    pkt_res = client.get(f"/api/v1/incidents/{msg['messageId']}/receipt-packet")
    assert pkt_res.status_code == 200
    receipt = decode_receipt_packet(pkt_res.json()["packet"])
    assert receipt["messageId"] == msg["messageId"]
    assert receipt["responderName"] == "Rescue Unit 9"
    assert receipt["deliveryState"] == "ACKNOWLEDGED_BY_RESPONDER"


def test_advisories_auth_and_multi_gateway_station_sync_federation(tmp_path: Path) -> None:
    import json
    vectors_path = Path(__file__).resolve().parents[3] / "docs" / "protocol-test-vectors-v1.json"
    sig_vec = json.loads(vectors_path.read_text(encoding="utf-8"))["signedEmergencyVector"]
    signed_msg = sig_vec["message"]

    app_a_golden = TestClient(
        create_app(
            db_path=tmp_path / "station-a.db",
            clock_ms=lambda: sig_vec["evalNowMs"],
            responder_token="station-a-secret",
            station_name="Forward Base Alpha",
        )
    )
    assert app_a_golden.post("/api/v1/incidents", json=signed_msg).status_code == 200

    # Advisory endpoint requires valid responder token
    adv_req = {
        "severity": "CRITICAL",
        "title": "Main Bridge Closed",
        "body": "Use North Footbridge only for medical evacuations.",
        "issuedBy": "Command Post Alpha",
        "ttlHours": 24,
    }
    assert app_a_golden.post("/api/v1/advisories", json=adv_req).status_code == 403
    adv_ok = app_a_golden.post("/api/v1/advisories", json=adv_req, headers={"X-Responder-Token": "station-a-secret"})
    assert adv_ok.status_code == 200

    assert (
        app_a_golden.post(
            f"/api/v1/incidents/{signed_msg['messageId']}/acknowledge",
            json={"responderName": "Alpha Team 1", "note": "Verified on site"},
            headers={"X-Responder-Token": "station-a-secret"},
        ).status_code
        == 200
    )

    bundle = app_a_golden.get("/api/v1/sync/bundle").json()
    assert bundle["sourceStationName"] == "Forward Base Alpha"
    assert len(bundle["incidents"]) == 1
    assert len(bundle["advisories"]) == 1

    # Syncing Station A -> Station B with identical eval clock verifies checksum, ECDSA sig, responder ack & advisory
    app_b_eval = TestClient(
        create_app(
            db_path=tmp_path / "station-b-eval.db",
            clock_ms=lambda: sig_vec["evalNowMs"] + 5_000,
            responder_token="station-b-secret",
            station_name="Command Hub Bravo",
        )
    )
    assert app_b_eval.post("/api/v1/sync/bundle", json=bundle).status_code == 403
    imp_res = app_b_eval.post("/api/v1/sync/bundle", json=bundle, headers={"X-Responder-Token": "station-b-secret"})
    assert imp_res.status_code == 200
    assert imp_res.json()["stored"] == 1
    assert imp_res.json()["acksMerged"] == 1
    assert imp_res.json()["advisoriesMerged"] == 1

    # Idempotent re-import produces 0 duplicates/mutations
    imp_again = app_b_eval.post("/api/v1/sync/bundle", json=bundle, headers={"X-Responder-Token": "station-b-secret"})
    assert imp_again.status_code == 200
    assert imp_again.json()["duplicates"] == 1
    assert imp_again.json()["advisoriesMerged"] == 0

    synced_detail = app_b_eval.get(f"/api/v1/incidents/{signed_msg['messageId']}").json()
    assert synced_detail["signatureVerified"] is True
    assert synced_detail["deliveryState"] == "ACKNOWLEDGED_BY_RESPONDER"
    assert synced_detail["responderAckBy"] == "Alpha Team 1"
    assert len(app_b_eval.get("/api/v1/advisories").json()) == 1

    # Tampered bundle checksum is rejected with 422
    tampered = dict(bundle)
    tampered["bundleSha256"] = "0" * 64
    assert app_b_eval.post("/api/v1/sync/bundle", json=tampered, headers={"X-Responder-Token": "station-b-secret"}).status_code == 422


def test_welfare_checkin_privacy_resource_extraction_and_sitrep(tmp_path: Path) -> None:
    db = tmp_path / "gw-ops.db"
    dist_dir = Path(__file__).resolve().parent.parent.parent / "dashboard" / "dist"
    client = TestClient(
        create_app(
            db_path=db,
            clock_ms=lambda: BASE_NOW_MS,
            dashboard_dist_dir=dist_dir,
            station_name="Sector 4 Shelter Hub",
        )
    )

    # 1. Urgent SOS triggers triage & deterministic operational resource tags
    sos = sample_payload(
        message_id=MSG_ID_1,
        category="FLOOD",
        priority=1,
        content="Family with infant stranded on rooftop; 1 injured, need boat and drinking water.",
        affected_people=4,
    )
    assert client.post("/api/v1/incidents", json=sos).status_code == 200

    # 2. Voluntary SAFE CHECK-IN gets P5/low triage (<= 8) & hides urgent non-welfare SOS from /welfare
    safe_msg = sample_payload(
        message_id=MSG_ID_2,
        category="OTHER",
        priority=5,
        content="[SAFE CHECK-IN] Ayesha Khan safe at North School Shelter — uninjured.",
        affected_people=1,
    )
    safe_msg["originDeviceId"] = "dddddddd-0000-4000-8000-000000000004"
    assert client.post("/api/v1/incidents", json=safe_msg).status_code == 200

    listed = client.get("/api/v1/incidents?sort=triage").json()
    assert [i["messageId"] for i in listed] == [MSG_ID_1, MSG_ID_2]
    assert listed[0]["isWelfareCheckIn"] is False
    assert set(listed[0]["resourceNeeds"]) >= {
        "MEDICAL_TRAUMA",
        "BOAT_EVACUATION",
        "WATER_SHELTER",
        "VULNERABLE_GROUP",
    }
    assert listed[1]["isWelfareCheckIn"] is True
    assert listed[1]["triageScore"] <= 8

    health = client.get("/api/v1/health").json()
    assert health["welfareCheckInCount"] == 1
    assert health["resourceCounts"]["BOAT_EVACUATION"] == 1

    # /api/v1/welfare must ONLY return matching [SAFE CHECK-IN] items and NEVER leak urgent SOS reports
    welfare_hits = client.get("/api/v1/welfare?q=Ayesha").json()
    assert len(welfare_hits) == 1
    assert welfare_hits[0]["messageId"] == MSG_ID_2
    assert welfare_hits[0]["originDeviceIdPrefix"] == "dddddddd"
    assert client.get("/api/v1/welfare?q=rooftop").json() == []

    # SITREP Markdown generation reflects actual SQLite counts & resource demand
    sitrep = client.get("/api/v1/sitrep").json()
    assert sitrep["stationName"] == "Sector 4 Shelter Hub"
    assert sitrep["incidentCount"] == 2
    assert sitrep["welfareCheckInCount"] == 1
    assert "# AFTERNET Field Situation Report (SITREP)" in sitrep["markdown"]
    assert "BOAT_EVACUATION" in sitrep["markdown"]
    assert "Sector 4 Shelter Hub" in sitrep["markdown"]

    if (dist_dir / "sw.js").is_file():
        assert client.get("/sw.js").status_code == 200
    if (dist_dir / "manifest.webmanifest").is_file():
        assert client.get("/manifest.webmanifest").status_code == 200


def test_kiro_mcp_server_stdio_jsonrpc_and_golden_vectors(tmp_path: Path) -> None:
    import json
    import subprocess
    import sys
    from mcp_server import AfternetMcpServer

    vectors_path = Path(__file__).resolve().parents[3] / "docs" / "protocol-test-vectors-v1.json"
    sig_vec = json.loads(vectors_path.read_text(encoding="utf-8"))["signedEmergencyVector"]

    db = tmp_path / "gw-mcp.db"
    server = AfternetMcpServer(
        db_path=db,
        clock_ms=lambda: sig_vec["evalNowMs"],
        station_name="MCP Field Station",
        vectors_path=vectors_path,
    )

    init_resp = server.handle_request({"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {}})
    assert init_resp is not None and init_resp["result"]["serverInfo"]["name"] == "afternet-gateway-mcp"

    tools_resp = server.handle_request({"jsonrpc": "2.0", "id": 2, "method": "tools/list"})
    tool_names = {t["name"] for t in tools_resp["result"]["tools"]}
    assert {
        "afternet_gateway_health",
        "afternet_list_triage_queue",
        "afternet_detect_hotspots",
        "afternet_generate_sitrep",
        "afternet_decode_airgap_packet",
        "afternet_verify_protocol_vectors",
    } <= tool_names

    vec_resp = server.handle_request(
        {"jsonrpc": "2.0", "id": 3, "method": "tools/call", "params": {"name": "afternet_verify_protocol_vectors", "arguments": {}}}
    )
    assert vec_resp["result"]["isError"] is False
    vec_data = json.loads(vec_resp["result"]["content"][0]["text"])
    assert vec_data["verified"] is True
    assert vec_data["keyFingerprint"] == sig_vec["expectedKeyFingerprint"]

    from app.relay_packet import encode_message_packet

    pkt = encode_message_packet(sig_vec["message"])
    ing_resp = server.handle_request(
        {
            "jsonrpc": "2.0",
            "id": 4,
            "method": "tools/call",
            "params": {"name": "afternet_decode_airgap_packet", "arguments": {"packet": pkt, "ingest": True}},
        }
    )
    ing_data = json.loads(ing_resp["result"]["content"][0]["text"])
    assert ing_data["signatureVerified"] is True
    assert ing_data["ingestOutcome"]["status"] == "STORED"

    h_resp = server.handle_request(
        {"jsonrpc": "2.0", "id": 5, "method": "tools/call", "params": {"name": "afternet_gateway_health", "arguments": {}}}
    )
    h_data = json.loads(h_resp["result"]["content"][0]["text"])
    assert h_data["incidentCount"] == 1
    assert h_data["resourceCounts"]["MEDICAL_TRAUMA"] == 1

    q_resp = server.handle_request(
        {"jsonrpc": "2.0", "id": 6, "method": "tools/call", "params": {"name": "afternet_list_triage_queue", "arguments": {"limit": 5}}}
    )
    q_data = json.loads(q_resp["result"]["content"][0]["text"])
    assert q_data["count"] == 1
    assert q_data["incidents"][0]["triageScore"] >= 60

    c_resp = server.handle_request(
        {"jsonrpc": "2.0", "id": 7, "method": "tools/call", "params": {"name": "afternet_detect_hotspots", "arguments": {"radiusM": 250}}}
    )
    c_data = json.loads(c_resp["result"]["content"][0]["text"])
    assert c_data["clusterCount"] == 1

    bad_resp = server.handle_request(
        {"jsonrpc": "2.0", "id": 8, "method": "tools/call", "params": {"name": "nonexistent_tool", "arguments": {}}}
    )
    assert bad_resp["error"]["code"] == -32601

    # End-to-end live stdio subprocess JSON-RPC verification against the persisted SQLite DB
    mcp_script = Path(__file__).resolve().parents[1] / "mcp_server.py"
    stdin_lines = "\n".join(
        [
            json.dumps({"jsonrpc": "2.0", "id": 10, "method": "initialize", "params": {}}),
            json.dumps({"jsonrpc": "2.0", "method": "notifications/initialized"}),
            json.dumps(
                {
                    "jsonrpc": "2.0",
                    "id": 11,
                    "method": "tools/call",
                    "params": {"name": "afternet_generate_sitrep", "arguments": {"stationName": "MCP Subprocess Hub"}},
                }
            ),
        ]
    ) + "\n"
    env = {"AFTERNET_GATEWAY_DB": str(db), "PYTHONUTF8": "1"}
    proc = subprocess.run(
        [sys.executable, str(mcp_script)],
        input=stdin_lines,
        text=True,
        capture_output=True,
        env={**__import__("os").environ, **env},
        timeout=15,
        check=True,
    )
    out_msgs = [json.loads(line) for line in proc.stdout.strip().splitlines() if line.strip()]
    assert len(out_msgs) == 2
    sitrep_out = json.loads(out_msgs[1]["result"]["content"][0]["text"])
    assert sitrep_out["incidentCount"] == 1
    assert "MCP Subprocess Hub" in sitrep_out["markdown"]


def test_mobile_distribution_endpoint_local_apk_and_absent_fallback(tmp_path: Path) -> None:
    import hashlib

    # 1. Absent APK returns honest unavailable metadata + 404 download + iPhone PWA path
    missing_apk = tmp_path / "does-not-exist.apk"
    client_missing = TestClient(create_app(db_path=tmp_path / "gw-missing.db", android_apk_path=missing_apk))
    meta_missing = client_missing.get("/api/v1/mobile-distribution")
    assert meta_missing.status_code == 200
    body_missing = meta_missing.json()
    assert body_missing["androidLocalApkAvailable"] is False
    assert body_missing["androidApkDownloadPath"] is None
    assert body_missing["iosPwaPath"] == "/?mode=sos"
    assert "github.com" in body_missing["androidGithubReleasesUrl"]
    assert client_missing.get("/api/v1/download/android-apk").status_code == 404

    # 2. Staged local signed APK returns exact byte count, SHA-256, and serves Android MIME stream
    fake_apk = tmp_path / "app-release.apk"
    payload = b"PK\x03\x04AFTERNET_SIGNED_TEST_APK_BYTES"
    fake_apk.write_bytes(payload)
    expected_sha = hashlib.sha256(payload).hexdigest().upper()

    client_present = TestClient(create_app(db_path=tmp_path / "gw-present.db", android_apk_path=fake_apk))
    meta_present = client_present.get("/api/v1/mobile-distribution")
    assert meta_present.status_code == 200
    body_present = meta_present.json()
    assert body_present["androidLocalApkAvailable"] is True
    assert body_present["androidApkSizeBytes"] == len(payload)
    assert body_present["androidApkSha256"] == expected_sha
    assert body_present["androidApkDownloadPath"] == "/api/v1/download/android-apk"

    dl = client_present.get("/api/v1/download/android-apk")
    assert dl.status_code == 200
    assert dl.headers["content-type"].startswith("application/vnd.android.package-archive")
    assert dl.content == payload
