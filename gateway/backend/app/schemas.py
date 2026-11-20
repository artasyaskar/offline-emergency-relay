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


class GatewayAckResponse(BaseModel):
    status: str  # "STORED" or "DUPLICATE_STORED"
    messageId: str
    deliveryState: str  # "RECEIVED_BY_GATEWAY" or "ACKNOWLEDGED_BY_RESPONDER"
    gatewayId: str
    receivedAtMs: int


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
    responderAckBy: Optional[str] = None
    responderAckNote: Optional[str] = None
    responderAckAtMs: Optional[int] = None
    relayEvents: list[RelayEventResponse] = Field(default_factory=list)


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
    protocolVersion: int
    incidentCount: int
    criticalHighCount: int
    acknowledgedCount: int
    serverTimeMs: int
