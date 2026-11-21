"""Strict Pydantic v2 request/response contracts aligned with AFTERNET protocol v1."""

from __future__ import annotations

from typing import Optional
from pydantic import BaseModel, ConfigDict, Field, field_validator


class LocationModel(BaseModel):
    model_config = ConfigDict(extra="ignore")

    lat: float
    lon: float
    accuracyM: Optional[float] = None
    capturedAtMs: Optional[int] = None


class IncidentIngestRequest(BaseModel):
    """Emergency report submitted by a participating AFTERNET phone over local LAN."""

    model_config = ConfigDict(extra="ignore")

    type: str = "MESSAGE"
    protocolVersion: int = 1
    messageId: str
    originDeviceId: str
    createdAtMs: int
    expiresAtMs: int
    category: str
    priority: int
    content: str
    location: Optional[LocationModel] = None
    affectedPeople: Optional[int] = None
    hopsRemaining: int = 0
    replicationRemaining: int = 0
    submittedByDeviceId: Optional[str] = None
    senderPublicKey: Optional[str] = None
    signature: Optional[str] = None


class GatewayAckResponse(BaseModel):
    status: str  # "STORED" or "DUPLICATE_STORED"
    messageId: str
    deliveryState: str  # "RECEIVED_BY_GATEWAY" or "ACKNOWLEDGED_BY_RESPONDER"
    gatewayId: str
    receivedAtMs: int
    responderAckBy: Optional[str] = None
    responderAckNote: Optional[str] = None
    responderAckAtMs: Optional[int] = None


class RelayEventResponse(BaseModel):
    id: int
    messageId: str
    eventType: str
    actor: Optional[str] = None
    detail: Optional[str] = None
    createdAtMs: int


class IncidentResponse(BaseModel):
    messageId: str
    originDeviceId: str
    submittedByDeviceId: Optional[str] = None
    createdAtMs: int
    expiresAtMs: int
    receivedAtMs: int
    category: str
    priority: int
    content: str
    location: Optional[LocationModel] = None
    affectedPeople: Optional[int] = None
    protocolVersion: int
    hopsRemaining: int
    immutableDigest: str
    deliveryState: str
    signatureVerified: bool = False
    senderKeyFingerprint: Optional[str] = None
    responderAckBy: Optional[str] = None
    responderAckNote: Optional[str] = None
    responderAckAtMs: Optional[int] = None
    relayEvents: list[RelayEventResponse] = Field(default_factory=list)


class ReceiptResponse(BaseModel):
    messageId: str
    deliveryState: str
    gatewayId: str
    responderAckBy: str
    responderAckNote: Optional[str] = None
    responderAckAtMs: int


class ResponderAckRequest(BaseModel):
    responderName: str = Field(min_length=1, max_length=120)
    note: Optional[str] = Field(default=None, max_length=500)

    @field_validator("responderName")
    @classmethod
    def responder_name_not_blank(cls, value: str) -> str:
        trimmed = value.strip()
        if not trimmed:
            raise ValueError("responderName must not be blank")
        return trimmed


class HealthResponse(BaseModel):
    status: str
    gatewayId: str
    stationName: str = "AFTERNET Local Station"
    protocolVersion: int
    incidentCount: int
    criticalHighCount: int
    acknowledgedCount: int
    unacknowledgedCriticalCount: int = 0
    totalAffectedPeople: int = 0
    activeCarrierCount: int = 0
    avgDeliveryLatencyMs: Optional[int] = None
    relayedCount: int = 0
    directCount: int = 0
    categoryCounts: dict[str, int] = Field(default_factory=dict)
    lanUrls: list[str] = Field(default_factory=list)
    serverTimeMs: int
