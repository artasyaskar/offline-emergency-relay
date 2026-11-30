"""Strict Pydantic v2 request/response contracts aligned with AFTERNET protocol v1."""

from __future__ import annotations

from typing import Literal, Optional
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
    triageScore: int = 0
    triageReasons: list[str] = Field(default_factory=list)
    isWelfareCheckIn: bool = False
    resourceNeeds: list[str] = Field(default_factory=list)
    responderAckBy: Optional[str] = None
    responderAckNote: Optional[str] = None
    responderAckAtMs: Optional[int] = None
    relayEvents: list[RelayEventResponse] = Field(default_factory=list)


class RelayPacketRequest(BaseModel):
    packet: str = Field(min_length=12, max_length=24_000)


class RelayPacketResponse(BaseModel):
    packet: str
    messageId: str


class ClusterResponse(BaseModel):
    clusterId: str
    centerLat: float
    centerLon: float
    radiusMeters: float
    incidentCount: int
    unacknowledgedCount: int
    highestPriority: int
    totalAffectedPeople: int
    categories: dict[str, int] = Field(default_factory=dict)
    messageIds: list[str] = Field(default_factory=list)


class AdvisoryCreateRequest(BaseModel):
    severity: Literal["INFO", "WARNING", "CRITICAL"] = "WARNING"
    title: str = Field(min_length=2, max_length=120)
    body: str = Field(min_length=2, max_length=800)
    issuedBy: str = Field(min_length=1, max_length=120)
    ttlHours: int = Field(default=24, ge=1, le=72)

    @field_validator("title", "body", "issuedBy")
    @classmethod
    def must_not_be_blank(cls, value: str) -> str:
        trimmed = value.strip()
        if not trimmed:
            raise ValueError("field must not be blank")
        return trimmed


class AdvisoryResponse(BaseModel):
    advisoryId: str
    gatewayId: str
    stationName: str
    severity: str
    title: str
    body: str
    issuedBy: str
    createdAtMs: int
    expiresAtMs: int


class SyncBundleIncident(IncidentIngestRequest):
    deliveryState: Optional[str] = None
    receivedAtMs: Optional[int] = None
    responderAckBy: Optional[str] = None
    responderAckNote: Optional[str] = None
    responderAckAtMs: Optional[int] = None


class StationSyncBundle(BaseModel):
    bundleVersion: int = 1
    sourceGatewayId: str
    sourceStationName: str
    exportedAtMs: int
    bundleSha256: str = ""
    incidents: list[SyncBundleIncident] = Field(default_factory=list)
    advisories: list[AdvisoryResponse] = Field(default_factory=list)


class SyncImportResult(BaseModel):
    sourceGatewayId: str
    stored: int
    duplicates: int
    acksMerged: int
    advisoriesMerged: int
    rejected: int
    rejectedIds: list[str] = Field(default_factory=list)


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
    activeAdvisoryCount: int = 0
    welfareCheckInCount: int = 0
    categoryCounts: dict[str, int] = Field(default_factory=dict)
    resourceCounts: dict[str, int] = Field(default_factory=dict)
    lanUrls: list[str] = Field(default_factory=list)
    serverTimeMs: int


class WelfareCheckInItem(BaseModel):
    messageId: str
    originDeviceIdPrefix: str
    content: str
    createdAtMs: int
    receivedAtMs: int
    location: Optional[LocationModel] = None
    signatureVerified: bool = False
    deliveryState: str
    responderAckBy: Optional[str] = None


class SitrepResponse(BaseModel):
    gatewayId: str
    stationName: str
    generatedAtMs: int
    incidentCount: int
    unacknowledgedCriticalCount: int
    acknowledgedCount: int
    welfareCheckInCount: int
    hotspotCount: int
    resourceCounts: dict[str, int] = Field(default_factory=dict)
    markdown: str


class MobileDistributionResponse(BaseModel):
    androidLocalApkAvailable: bool
    androidApkFilename: Optional[str] = None
    androidApkSizeBytes: Optional[int] = None
    androidApkSha256: Optional[str] = None
    androidApkDownloadPath: Optional[str] = None
    androidGithubReleasesUrl: str
    iosPwaPath: str = "/?mode=sos"
    iosNativeSourcePath: str = "ios/AfternetIOS/"
    lanUrls: list[str] = Field(default_factory=list)
