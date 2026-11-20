import type { GatewayHealth, Incident } from "./types";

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
}): Promise<Incident[]> {
  const params = new URLSearchParams();
  if (filters?.category && filters.category !== "ALL") {
    params.set("category", filters.category);
  }
  if (filters?.deliveryState && filters.deliveryState !== "ALL") {
    params.set("deliveryState", filters.deliveryState);
  }
  const qs = params.toString();
  return requestJson<Incident[]>(`/api/v1/incidents${qs ? `?${qs}` : ""}`);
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
