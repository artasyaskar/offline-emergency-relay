"""
Deterministic, explainable incident triage scoring and Haversine spatial clustering.

Operates strictly on real persisted incident metadata and GPS fixes — zero invented clusters,
zero simulated patients, and transparent human-readable score factors.
"""

from __future__ import annotations

import math
from typing import Iterable

from .schemas import ClusterResponse, IncidentResponse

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
) -> tuple[int, list[str]]:
    base = _PRIORITY_BASE.get(priority, 10)
    reasons: list[str] = [_PRIORITY_LABEL.get(priority, f"P{priority}")]
    score = base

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
        score += 5
        reasons.append("ECDSA verified")

    if has_location:
        score += 5
        reasons.append("GPS attached")

    if delivery_state == "ACKNOWLEDGED_BY_RESPONDER":
        score = min(score, 35)
        reasons.append("Responder confirmed")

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
