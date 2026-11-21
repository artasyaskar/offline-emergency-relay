import type {
  CitizenGatewayAck,
  CitizenReceipt,
  CitizenSosPayload,
  GatewayHealth,
  Incident,
} from "./types";

const BASE = "";

async function requestJson<T>(path: string, init?: RequestInit): Promise<T> {
  const res = await fetch(`${BASE}${path}`, {
    ...init,
    headers: {
      "Content-Type": "application/json",
      ...(init?.headers ?? {}),
    },
  });
  if (!res.ok) {
    let message = `HTTP ${res.status}`;
    try {
      const body = await res.json();
      message = body?.detail?.error || body?.detail?.reason || body?.detail || message;
    } catch {
      // keep status text
    }
    throw new Error(String(message));
  }
  return (await res.json()) as T;
}

export function fetchHealth(): Promise<GatewayHealth> {
  return requestJson<GatewayHealth>("/api/v1/health");
}

export function fetchIncidents(filters?: {
  category?: string;
  deliveryState?: string;
  maxPriority?: number;
  q?: string;
  sort?: string;
}): Promise<Incident[]> {
  const params = new URLSearchParams();
  if (filters?.category && filters.category !== "ALL") {
    params.set("category", filters.category);
  }
  if (filters?.deliveryState && filters.deliveryState !== "ALL") {
    params.set("deliveryState", filters.deliveryState);
  }
  if (filters?.maxPriority && filters.maxPriority > 0) {
    params.set("maxPriority", String(filters.maxPriority));
  }
  if (filters?.q && filters.q.trim()) {
    params.set("q", filters.q.trim());
  }
  if (filters?.sort) {
    params.set("sort", filters.sort);
  }
  const qs = params.toString();
  return requestJson<Incident[]>(`/api/v1/incidents${qs ? `?${qs}` : ""}`);
}

export function exportIncidentsUrl(format: "csv" | "json"): string {
  return `${BASE}/api/v1/incidents/export?format=${format}`;
}

export function subscribeToGatewayEvents(
  onUpdate: () => void,
  onStatusChange: (connected: boolean) => void
): () => void {
  if (typeof EventSource === "undefined") {
    onStatusChange(false);
    return () => {};
  }
  const es = new EventSource(`${BASE}/api/v1/events`);
  es.addEventListener("connected", () => onStatusChange(true));
  es.addEventListener("incident_received", () => onUpdate());
  es.addEventListener("incident_acknowledged", () => onUpdate());
  es.onerror = () => onStatusChange(false);
  return () => {
    es.close();
  };
}

export function fetchIncidentDetail(messageId: string): Promise<Incident> {
  return requestJson<Incident>(`/api/v1/incidents/${encodeURIComponent(messageId)}`);
}

export function acknowledgeIncident(
  messageId: string,
  responderName: string,
  note: string,
  responderToken?: string
): Promise<Incident> {
  const headers: Record<string, string> = {};
  if (responderToken && responderToken.trim()) {
    headers["X-Responder-Token"] = responderToken.trim();
  }
  return requestJson<Incident>(
    `/api/v1/incidents/${encodeURIComponent(messageId)}/acknowledge`,
    {
      method: "POST",
      headers,
      body: JSON.stringify({
        responderName: responderName.trim(),
        note: note.trim() || null,
      }),
    }
  );
}

export function submitCitizenIncident(payload: CitizenSosPayload): Promise<CitizenGatewayAck> {
  return requestJson<CitizenGatewayAck>("/api/v1/incidents", {
    method: "POST",
    body: JSON.stringify(payload),
  });
}

export function fetchReceipts(messageIds?: string[]): Promise<CitizenReceipt[]> {
  const qs =
    messageIds && messageIds.length > 0
      ? `?messageIds=${encodeURIComponent(messageIds.join(","))}`
      : "";
  return requestJson<CitizenReceipt[]>(`/api/v1/receipts${qs}`);
}
