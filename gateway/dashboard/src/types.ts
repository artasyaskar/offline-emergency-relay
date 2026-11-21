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
  serverTimeMs: number;
}
