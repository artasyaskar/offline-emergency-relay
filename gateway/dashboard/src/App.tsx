import { useCallback, useEffect, useState } from "react";
import { fetchHealth, fetchIncidentDetail, fetchIncidents } from "./api";
import { IncidentDetail } from "./components/IncidentDetail";
import type { GatewayHealth, Incident } from "./types";

const CATEGORIES = ["ALL", "MEDICAL", "FIRE", "RESCUE", "FLOOD", "VIOLENCE", "INFRASTRUCTURE", "OTHER"];

function formatShortTime(ms: number): string {
  return new Date(ms).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", second: "2-digit" });
}

export function App() {
  const [health, setHealth] = useState<GatewayHealth | null>(null);
  const [incidents, setIncidents] = useState<Incident[]>([]);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [selectedDetail, setSelectedDetail] = useState<Incident | null>(null);
  const [categoryFilter, setCategoryFilter] = useState("ALL");
  const [stateFilter, setStateFilter] = useState("ALL");
  const [loadingList, setLoadingList] = useState(true);
  const [loadingDetail, setLoadingDetail] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const loadAll = useCallback(async () => {
    try {
      const [h, list] = await Promise.all([
        fetchHealth(),
        fetchIncidents({ category: categoryFilter, deliveryState: stateFilter }),
      ]);
      setHealth(h);
      setIncidents(list);
      setError(null);
      setSelectedId((prev) => {
        if (prev && list.some((i) => i.messageId === prev)) return prev;
        return list.length > 0 ? list[0].messageId : null;
      });
    } catch (err) {
      setHealth(null);
      setError(err instanceof Error ? err.message : "Unable to reach local gateway backend");
    } finally {
      setLoadingList(false);
    }
  }, [categoryFilter, stateFilter]);

  useEffect(() => {
    void loadAll();
    const timer = window.setInterval(() => {
      void loadAll();
    }, 5000);
    return () => window.clearInterval(timer);
  }, [loadAll]);

  useEffect(() => {
    if (!selectedId) {
      setSelectedDetail(null);
      return;
    }
    let cancelled = false;
    setLoadingDetail(true);
    fetchIncidentDetail(selectedId)
      .then((detail) => {
        if (!cancelled) setSelectedDetail(detail);
      })
      .catch(() => {
        if (!cancelled) setSelectedDetail(null);
      })
      .finally(() => {
        if (!cancelled) setLoadingDetail(false);
      });
    return () => {
      cancelled = true;
    };
  }, [selectedId]);

  const newestReceived = incidents.length > 0 ? Math.max(...incidents.map((i) => i.receivedAtMs)) : null;

  return (
    <div className="app-shell">
      <header className="topbar">
        <div className="topbar-inner">
          <div>
            <h1 className="brand-title">AFTERNET Local Emergency Gateway</h1>
            <p className="brand-subtitle">
              Internet-independent LAN responder console · SQLite backed · Zero simulated data
            </p>
          </div>
          <div className="status-group">
            <span className={`pill ${health ? "pill-online" : "pill-offline"}`}>
              <span className="pill-dot" />
              {health ? `Gateway Online (${health.gatewayId.slice(0, 8)}…)` : "Gateway Unreachable"}
            </span>
            <button className="btn btn-outline-dark" type="button" onClick={() => void loadAll()}>
              Refresh
            </button>
          </div>
        </div>
      </header>

      <main className="container">
        {error && (
          <div className="error-banner" role="alert">
            <strong>Gateway connection error:</strong> {error}. Verify that the FastAPI local server is
            running on this machine or local Wi-Fi network.
          </div>
        )}

        <section className="metrics-grid" aria-label="Gateway overview metrics">
          <div className="card">
            <div className="metric-label">Total Received Incidents</div>
            <div className="metric-value">{health ? health.incidentCount : "—"}</div>
          </div>
          <div className="card">
            <div className="metric-label">Critical / High Priority (P1–P2)</div>
            <div className="metric-value" style={{ color: "var(--emergency-red)" }}>
              {health ? health.criticalHighCount : "—"}
            </div>
          </div>
          <div className="card">
            <div className="metric-label">Responder Acknowledged</div>
            <div className="metric-value" style={{ color: "var(--success-green)" }}>
              {health ? health.acknowledgedCount : "—"}
            </div>
          </div>
          <div className="card">
            <div className="metric-label">Most Recent Gateway Receipt</div>
            <div className="metric-value" style={{ fontSize: "1.15rem", fontFamily: "var(--font-mono)" }}>
              {newestReceived ? formatShortTime(newestReceived) : "None yet"}
            </div>
          </div>
        </section>

        <div className="notice-banner">
          <strong>Status honesty:</strong> Reports arriving from participating AFTERNET phones on this local
          LAN are recorded as <code>RECEIVED_BY_GATEWAY</code>. Only an explicit responder action sets{" "}
          <code>ACKNOWLEDGED_BY_RESPONDER</code>. Message payloads in protocol v1 carry SHA-256 integrity
          digests without sender signatures and should be verified by responders.
        </div>

        <div className="workspace-grid">
          <section className="card" aria-label="Received incidents">
            <div className="toolbar">
              <strong style={{ fontFamily: "var(--font-display)", fontSize: "1.05rem" }}>
                Incoming Incidents ({incidents.length})
              </strong>
              <div style={{ display: "flex", gap: 8, flexWrap: "wrap" }}>
                <select
                  aria-label="Filter by category"
                  className="select"
                  value={categoryFilter}
                  onChange={(e) => setCategoryFilter(e.target.value)}
                >
                  {CATEGORIES.map((c) => (
                    <option key={c} value={c}>
                      {c === "ALL" ? "All categories" : c}
                    </option>
                  ))}
                </select>
                <select
                  aria-label="Filter by status"
                  className="select"
                  value={stateFilter}
                  onChange={(e) => setStateFilter(e.target.value)}
                >
                  <option value="ALL">All states</option>
                  <option value="RECEIVED_BY_GATEWAY">Pending responder</option>
                  <option value="ACKNOWLEDGED_BY_RESPONDER">Acknowledged</option>
                </select>
              </div>
            </div>

            {loadingList ? (
              <div className="empty-state">Loading local SQLite incidents…</div>
            ) : incidents.length === 0 ? (
              <div className="empty-state">
                <strong>No emergency incidents received yet.</strong>
                <p style={{ marginTop: 6, fontSize: "0.86rem" }}>
                  Connect an AFTERNET phone to this local Wi-Fi/hotspot and sync stored reports to this
                  gateway's LAN URL.
                </p>
              </div>
            ) : (
              <div className="incident-list">
                {incidents.map((item) => {
                  const selected = item.messageId === selectedId;
                  const acked = item.deliveryState === "ACKNOWLEDGED_BY_RESPONDER";
                  return (
                    <button
                      key={item.messageId}
                      type="button"
                      className={`incident-item ${selected ? "selected" : ""}`}
                      onClick={() => setSelectedId(item.messageId)}
                    >
                      <div className="row-between">
                        <strong>
                          {item.category} · P{item.priority}
                        </strong>
                        <span className={`pill ${acked ? "pill-success" : "pill-info"}`}>
                          <span className="pill-dot" />
                          {acked ? "Responder Ack" : "At Gateway"}
                        </span>
                      </div>
                      <p className="content-preview">{item.content}</p>
                      <div className="row-between mono">
                        <span>Origin {item.originDeviceId.slice(0, 8)}…</span>
                        <span>Received {formatShortTime(item.receivedAtMs)}</span>
                      </div>
                    </button>
                  );
                })}
              </div>
            )}
          </section>

          <IncidentDetail
            incident={selectedDetail}
            loading={loadingDetail}
            onUpdated={(updated) => {
              setSelectedDetail(updated);
              void loadAll();
            }}
          />
        </div>
      </main>
    </div>
  );
}
