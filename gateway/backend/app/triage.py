"""
Deterministic, explainable incident triage scoring and Haversine spatial clustering.

Operates strictly on real persisted incident metadata and GPS fixes — zero invented clusters,
zero simulated patients, and transparent human-readable score factors.
"""

from __future__ import annotations

import math
from datetime import datetime, timezone
from typing import Iterable

from .schemas import AdvisoryResponse, ClusterResponse, IncidentResponse

SAFE_CHECKIN_PREFIX = "[SAFE CHECK-IN]"

_MEDICAL_KEYWORDS = (
    "injur", "bleed", "trauma", "medic", "ambulance", "insulin", "fracture", "unconscious", "breathing",
)
_SEARCH_KEYWORDS = ("trapped", "collaps", "rubble", "debris", "buried", "stuck")
_BOAT_KEYWORDS = ("flood", "stranded", "rooftop", "submerged", "boat", "rising water")
_FIRE_KEYWORDS = ("fire", "smoke", "burn", "explosion", "gas leak", "transformer")
_WATER_SHELTER_KEYWORDS = ("water", "shelter", "food", "ration", "blanket", "dehydrat")
_VULNERABLE_KEYWORDS = ("child", "infant", "baby", "elderly", "pregnant", "disabled", "wheelchair")


def is_welfare_checkin(content: str) -> bool:
    return content.lstrip().lower().startswith(SAFE_CHECKIN_PREFIX.lower())


def extract_resource_needs(category: str, content: str) -> list[str]:
    cat = category.strip().upper()
    lower = content.lower()
    welfare = is_welfare_checkin(content)
    needs: list[str] = []

    if not welfare:
        if cat == "MEDICAL" or any(kw in lower for kw in _MEDICAL_KEYWORDS):
            needs.append("MEDICAL_TRAUMA")
        if cat in ("RESCUE", "STRUCTURAL") or any(kw in lower for kw in _SEARCH_KEYWORDS):
            needs.append("SEARCH_EXTRACTION")
        if cat == "FLOOD" or any(kw in lower for kw in _BOAT_KEYWORDS):
            needs.append("BOAT_EVACUATION")
        if cat == "FIRE" or any(kw in lower for kw in _FIRE_KEYWORDS):
            needs.append("FIRE_HAZMAT")

    if any(kw in lower for kw in _WATER_SHELTER_KEYWORDS):
        needs.append("WATER_SHELTER")
    if any(kw in lower for kw in _VULNERABLE_KEYWORDS):
        needs.append("VULNERABLE_GROUP")

    return needs

_PRIORITY_BASE = {
    1: 55,
    2: 40,
    3: 25,
    4: 14,
    5: 6,
}

_PRIORITY_LABEL = {
    1: "P1 Critical",
    2: "P2 High",
    3: "P3 Medium",
    4: "P4 Low",
    5: "P5 Routine",
}

_EARTH_RADIUS_M = 6_371_000.0


def haversine_meters(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    p1 = math.radians(lat1)
    p2 = math.radians(lat2)
    dp = math.radians(lat2 - lat1)
    dl = math.radians(lon2 - lon1)
    a = math.sin(dp / 2.0) ** 2 + math.cos(p1) * math.cos(p2) * (math.sin(dl / 2.0) ** 2)
    return 2.0 * _EARTH_RADIUS_M * math.asin(min(1.0, math.sqrt(a)))


def compute_triage(
    *,
    priority: int,
    affected_people: int | None,
    created_at_ms: int,
    delivery_state: str,
    signature_verified: bool,
    has_location: bool,
    now_ms: int,
    content: str = "",
) -> tuple[int, list[str]]:
    welfare = is_welfare_checkin(content) if content else False
    base = _PRIORITY_BASE.get(priority, 10)
    reasons: list[str] = [_PRIORITY_LABEL.get(priority, f"P{priority}")]
    score = base

    if welfare:
        score = min(base, 8)
        reasons.append("Safe / Welfare check-in")
    else:
        if affected_people is not None and affected_people >= 2:
            if affected_people >= 50:
                score += 22
            elif affected_people >= 15:
                score += 16
            elif affected_people >= 5:
                score += 10
            else:
                score += 4
            reasons.append(f"{affected_people} affected people")

        if delivery_state != "ACKNOWLEDGED_BY_RESPONDER":
            wait_min = max(0, (now_ms - created_at_ms) // 60_000)
            if wait_min >= 5:
                bonus = min(15, wait_min // 5)
                score += bonus
                reasons.append(f"Waiting {wait_min}m unacked")

    if signature_verified:
        if not welfare:
            score += 5
        reasons.append("ECDSA verified")

    if has_location:
        if not welfare:
            score += 5
        reasons.append("GPS attached")

    if delivery_state == "ACKNOWLEDGED_BY_RESPONDER":
        score = min(score, 8 if welfare else 35)
        reasons.append("Responder confirmed")
    elif welfare:
        score = min(score, 8)

    return min(100, max(0, score)), reasons


def compute_clusters(
    incidents: Iterable[IncidentResponse],
    radius_m: float = 250.0,
) -> list[ClusterResponse]:
    geo = [inc for inc in incidents if inc.location is not None]
    if not geo:
        return []

    clamped_radius = max(50.0, min(5000.0, radius_m))
    n = len(geo)
    visited = [False] * n
    clusters: list[ClusterResponse] = []

    for i in range(n):
        if visited[i]:
            continue
        comp: list[IncidentResponse] = []
        queue = [i]
        visited[i] = True
        while queue:
            cur = queue.pop()
            comp.append(geo[cur])
            loc_a = geo[cur].location
            assert loc_a is not None
            for nxt in range(n):
                if visited[nxt]:
                    continue
                loc_b = geo[nxt].location
                assert loc_b is not None
                if haversine_meters(loc_a.lat, loc_a.lon, loc_b.lat, loc_b.lon) <= clamped_radius:
                    visited[nxt] = True
                    queue.append(nxt)

        avg_lat = sum(item.location.lat for item in comp if item.location is not None) / len(comp)
        avg_lon = sum(item.location.lon for item in comp if item.location is not None) / len(comp)
        max_dist = max(
            haversine_meters(avg_lat, avg_lon, item.location.lat, item.location.lon)
            for item in comp
            if item.location is not None
        )
        unacked = sum(1 for item in comp if item.deliveryState != "ACKNOWLEDGED_BY_RESPONDER")
        highest_pri = min(item.priority for item in comp)
        affected_sum = sum(item.affectedPeople or 0 for item in comp)
        cats: dict[str, int] = {}
        for item in comp:
            cats[item.category] = cats.get(item.category, 0) + 1
        ordered_items = sorted(comp, key=lambda x: (-x.triageScore, x.priority, x.createdAtMs))
        clusters.append(
            ClusterResponse(
                clusterId=f"cluster-{len(clusters) + 1}",
                centerLat=round(avg_lat, 6),
                centerLon=round(avg_lon, 6),
                radiusMeters=round(max(clamped_radius if len(comp) > 1 else 0.0, max_dist), 1),
                incidentCount=len(comp),
                unacknowledgedCount=unacked,
                highestPriority=highest_pri,
                totalAffectedPeople=affected_sum,
                categories=cats,
                messageIds=[item.messageId for item in ordered_items],
            )
        )

    clusters.sort(key=lambda c: (-c.unacknowledgedCount, c.highestPriority, -c.incidentCount))
    for idx, c in enumerate(clusters):
        c.clusterId = f"cluster-{idx + 1}"
    return clusters


def generate_sitrep_markdown(
    *,
    gateway_id: str,
    station_name: str,
    generated_at_ms: int,
    incidents: list[IncidentResponse],
    clusters: list[ClusterResponse],
    advisories: list[AdvisoryResponse],
    resource_counts: dict[str, int],
    welfare_count: int,
    total_affected: int,
    relayed_count: int,
    direct_count: int,
    acked_count: int,
    unacked_crit_count: int,
) -> str:
    """Produces a deterministic UN-OCHA / NATO-style offline field SITREP from real SQLite data."""
    utc_str = datetime.fromtimestamp(generated_at_ms / 1000.0, tz=timezone.utc).strftime("%Y-%m-%d %H:%M:%S UTC")
    multi_hotspots = [c for c in clusters if c.incidentCount >= 2]
    lines: list[str] = [
        f"# AFTERNET Field Situation Report (SITREP)",
        "",
        f"- **Station:** {station_name}",
        f"- **Gateway ID:** `{gateway_id}`",
        f"- **Generated At:** {utc_str}",
        f"- **Mode:** Internet-Independent Local Emergency Gateway (Honest SQLite Ledger)",
        "",
        "## 1. Executive Summary",
        "",
        "| Metric | Observed Count |",
        "|---|---|",
        f"| Total Recorded Messages | {len(incidents)} |",
        f"| Pending Critical / High (P1–P2 Unacknowledged) | {unacked_crit_count} |",
        f"| Responder Acknowledged (`ACKNOWLEDGED_BY_RESPONDER`) | {acked_count} |",
        f"| Survivor Safe / Welfare Check-Ins (`[SAFE CHECK-IN]`) | {welfare_count} |",
        f"| Reported Affected People (Sum) | {total_affected} |",
        f"| Multi-Hop BLE Relayed vs Direct LAN/Web | {relayed_count} relayed / {direct_count} direct |",
        f"| Multi-Incident Geographic Hotspots (>=2 reports within 250 m) | {len(multi_hotspots)} |",
        "",
        "## 2. Operational Resource Demand",
        "",
    ]

    if not resource_counts:
        lines.append("_No active resource demand tags inferred from stored reports._")
    else:
        lines.extend(["| Resource Tag | Report Count |", "|---|---|"])
        for tag, count in sorted(resource_counts.items(), key=lambda kv: (-kv[1], kv[0])):
            lines.append(f"| `{tag}` | {count} |")

    lines.extend(["", "## 3. Geographic Hotspots (Haversine Single-Linkage, Real GPS Only)", ""])
    if not multi_hotspots:
        lines.append("_No multi-incident spatial hotspots detected yet._")
    else:
        for idx, h in enumerate(multi_hotspots, start=1):
            lines.append(
                f"- **Hotspot #{idx}** (`{h.centerLat:.4f}, {h.centerLon:.4f}`, radius {h.radiusMeters:.0f} m): "
                f"{h.incidentCount} report(s), {h.unacknowledgedCount} unacked, highest P{h.highestPriority}, "
                f"{h.totalAffectedPeople} affected"
            )

    lines.extend(["", "## 4. Top Unacknowledged Critical & High-Priority SOS", ""])
    urgent = [
        i
        for i in sorted(incidents, key=lambda x: (-x.triageScore, x.priority, x.createdAtMs))
        if not i.isWelfareCheckIn and i.deliveryState != "ACKNOWLEDGED_BY_RESPONDER"
    ][:10]
    if not urgent:
        lines.append("_No unacknowledged urgent SOS reports pending._")
    else:
        for i in urgent:
            auth = f"ECDSA:{i.senderKeyFingerprint}" if i.signatureVerified and i.senderKeyFingerprint else "Unsigned-v1"
            loc = f"{i.location.lat:.4f},{i.location.lon:.4f}" if i.location else "No GPS"
            tags = ", ".join(i.resourceNeeds) if i.resourceNeeds else "GENERAL"
            lines.append(
                f"- **[Triage {i.triageScore}/100 | P{i.priority} {i.category}]** `{i.messageId[:8]}` "
                f"({auth}, {loc}, tags: {tags}) — {i.content}"
            )

    lines.extend(["", "## 5. Active Station Safety Advisories", ""])
    if not advisories:
        lines.append("_No active station safety advisories._")
    else:
        for adv in advisories:
            lines.append(f"- **[{adv.severity}] {adv.title}** (Issued by {adv.issuedBy}): {adv.body}")

    lines.append("")
    return "\n".join(lines)
