export interface LocationPayload {
  lat: number;
  lon: number;
  accuracyM?: number | null;
  capturedAtMs?: number | null;
}

export interface RelayEvent {
  id: number;
  messageId: string;
  eventType: string;
  actor?: string | null;
  detail?: string | null;
  createdAtMs: number;
}

export interface Incident {
  messageId: string;
  originDeviceId: string;
  submittedByDeviceId?: string | null;
  createdAtMs: number;
  expiresAtMs: number;
  receivedAtMs: number;
  category: string;
  priority: number;
  content: string;
  location?: LocationPayload | null;
  affectedPeople?: number | null;
  protocolVersion: number;
  hopsRemaining: number;
  immutableDigest: string;
  deliveryState: "RECEIVED_BY_GATEWAY" | "ACKNOWLEDGED_BY_RESPONDER" | string;
  signatureVerified?: boolean;
  senderKeyFingerprint?: string | null;
  triageScore?: number;
  triageReasons?: string[];
  isWelfareCheckIn?: boolean;
  resourceNeeds?: string[];
  responderAckBy?: string | null;
  responderAckNote?: string | null;
  responderAckAtMs?: number | null;
  relayEvents: RelayEvent[];
}

export interface GatewayHealth {
  status: string;
  gatewayId: string;
  stationName?: string;
  protocolVersion: number;
  incidentCount: number;
  criticalHighCount: number;
  acknowledgedCount: number;
  unacknowledgedCriticalCount?: number;
  totalAffectedPeople?: number;
  activeCarrierCount?: number;
  avgDeliveryLatencyMs?: number | null;
  relayedCount?: number;
  directCount?: number;
  activeAdvisoryCount?: number;
  welfareCheckInCount?: number;
  categoryCounts?: Record<string, number>;
  resourceCounts?: Record<string, number>;
  lanUrls?: string[];
  serverTimeMs: number;
}

export interface WelfareCheckInItem {
  messageId: string;
  originDeviceIdPrefix: string;
  content: string;
  createdAtMs: number;
  receivedAtMs: number;
  location?: LocationPayload | null;
  signatureVerified?: boolean;
  deliveryState: string;
  responderAckBy?: string | null;
}

export interface SitrepResponse {
  gatewayId: string;
  stationName: string;
  generatedAtMs: number;
  incidentCount: number;
  unacknowledgedCriticalCount: number;
  acknowledgedCount: number;
  welfareCheckInCount: number;
  hotspotCount: number;
  resourceCounts: Record<string, number>;
  markdown: string;
}

export interface IncidentCluster {
  clusterId: string;
  centerLat: number;
  centerLon: number;
  radiusMeters: number;
  incidentCount: number;
  unacknowledgedCount: number;
  highestPriority: number;
  totalAffectedPeople: number;
  categories: Record<string, number>;
  messageIds: string[];
}

export interface GatewayAdvisory {
  advisoryId: string;
  gatewayId: string;
  stationName: string;
  severity: "INFO" | "WARNING" | "CRITICAL" | string;
  title: string;
  body: string;
  issuedBy: string;
  createdAtMs: number;
  expiresAtMs: number;
}

export interface SyncImportResult {
  sourceGatewayId: string;
  stored: number;
  duplicates: number;
  acksMerged: number;
  advisoriesMerged: number;
  rejected: number;
  rejectedIds: string[];
}

export interface CitizenReceipt {
  messageId: string;
  deliveryState: string;
  gatewayId: string;
  responderAckBy: string;
  responderAckNote?: string | null;
  responderAckAtMs: number;
}

export interface CitizenSosPayload {
  type: "MESSAGE";
  protocolVersion: 1;
  messageId: string;
  originDeviceId: string;
  submittedByDeviceId: string;
  createdAtMs: number;
  expiresAtMs: number;
  category: string;
  priority: number;
  content: string;
  location?: LocationPayload | null;
  affectedPeople?: number | null;
  hopsRemaining: number;
  replicationRemaining: number;
  senderPublicKey?: string;
  signature?: string;
}

export interface CitizenGatewayAck {
  status: string;
  messageId: string;
  deliveryState: string;
  gatewayId: string;
  receivedAtMs: number;
  responderAckBy?: string | null;
  responderAckNote?: string | null;
  responderAckAtMs?: number | null;
}

export interface MobileDistributionInfo {
  androidLocalApkAvailable: boolean;
  androidApkFilename?: string | null;
  androidApkSizeBytes?: number | null;
  androidApkSha256?: string | null;
  androidApkDownloadPath?: string | null;
  androidGithubReleasesUrl: string;
  iosPwaPath: string;
  iosNativeSourcePath: string;
  lanUrls: string[];
}
