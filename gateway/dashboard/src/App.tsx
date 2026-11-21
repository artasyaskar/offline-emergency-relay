import { useCallback, useEffect, useRef, useState } from "react";
import {
  exportIncidentsUrl,
  fetchHealth,
  fetchIncidentDetail,
  fetchIncidents,
  subscribeToGatewayEvents,
} from "./api";
import { CitizenSosPortal } from "./components/CitizenSosPortal";
import { IncidentDetail } from "./components/IncidentDetail";
import { TacticalMapPanel } from "./components/TacticalMapPanel";
import type { GatewayHealth, Incident } from "./types";

const CATEGORIES = ["ALL", "MEDICAL", "FIRE", "RESCUE", "FLOOD", "VIOLENCE", "INFRASTRUCTURE", "OTHER"];

function formatShortTime(ms: number): string {
  return new Date(ms).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", second: "2-digit" });
}

function formatDurationMs(ms?: number | null): string {
  if (ms == null || ms < 0) return "—";
  const sec = Math.round(ms / 1000);
  if (sec < 60) return `${sec}s`;
  const min = Math.floor(sec / 60);
  if (min < 60) return `${min}m ${sec % 60}s`;
  return `${Math.floor(min / 60)}h ${min % 60}m`;
}

function playP1AlertChime() {
  try {
    const AudioCtx =
      window.AudioContext ||
      (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
    if (!AudioCtx) return;
    const ctx = new AudioCtx();
    const now = ctx.currentTime;
    [880, 1174.66].forEach((freq, idx) => {
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = "triangle";
      osc.frequency.setValueAtTime(freq, now + idx * 0.16);
      gain.gain.setValueAtTime(0.08, now + idx * 0.16);
      gain.gain.exponentialRampToValueAtTime(0.001, now + idx * 0.16 + 0.14);
      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start(now + idx * 0.16);
      osc.stop(now + idx * 0.16 + 0.15);
    });
    window.setTimeout(() => void ctx.close(), 600);
  } catch {
    // Browser blocked unprompted Web Audio API cleanly
  }
}

export function App() {
  const [portalMode, setPortalMode] = useState<"responder" | "sos">(() => {
    if (typeof window !== "undefined" && new URLSearchParams(window.location.search).get("mode") === "sos") {
      return "sos";
    }
    return "responder";
  });
  const [health, setHealth] = useState<GatewayHealth | null>(null);
  const [incidents, setIncidents] = useState<Incident[]>([]);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [selectedDetail, setSelectedDetail] = useState<Incident | null>(null);
  const [categoryFilter, setCategoryFilter] = useState("ALL");
  const [stateFilter, setStateFilter] = useState("ALL");
  const [priorityFilter, setPriorityFilter] = useState(0);
  const [sortOrder, setSortOrder] = useState("urgency");
  const [searchQuery, setSearchQuery] = useState("");
  const [loadingList, setLoadingList] = useState(true);
  const [loadingDetail, setLoadingDetail] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [streamConnected, setStreamConnected] = useState(false);
  const [darkTheme, setDarkTheme] = useState(false);
  const [soundEnabled, setSoundEnabled] = useState(true);
  const [operatorName, setOperatorName] = useState("");
  const [operatorToken, setOperatorToken] = useState("");
  const [copiedUrl, setCopiedUrl] = useState<string | null>(null);
  const seenUnackedP1Ref = useRef<Set<string> | null>(null);

  useEffect(() => {
    document.documentElement.setAttribute("data-theme", darkTheme ? "dark" : "light");
  }, [darkTheme]);

  const loadAll = useCallback(async () => {
    try {
      const [h, list] = await Promise.all([
        fetchHealth(),
        fetchIncidents({
          category: categoryFilter,
          deliveryState: stateFilter,
          maxPriority: priorityFilter,
          q: searchQuery,
          sort: sortOrder,
        }),
      ]);
      setHealth(h);
      setIncidents(list);
      setError(null);

      // Alert audio only when an unfamiliar unacknowledged P1 report arrives after initial snapshot.
      const unackedP1Ids = new Set(
        list
          .filter((i) => i.priority === 1 && i.deliveryState !== "ACKNOWLEDGED_BY_RESPONDER")
          .map((i) => i.messageId)
      );
      if (seenUnackedP1Ref.current !== null && soundEnabled) {
        const hasNewP1 = [...unackedP1Ids].some((id) => !seenUnackedP1Ref.current!.has(id));
        if (hasNewP1) playP1AlertChime();
      }
      seenUnackedP1Ref.current = unackedP1Ids;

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
  }, [categoryFilter, stateFilter, priorityFilter, searchQuery, sortOrder, soundEnabled]);

  useEffect(() => {
    void loadAll();
    const timer = window.setInterval(() => {
      void loadAll();
    }, 5000);
    const unsub = subscribeToGatewayEvents(
      () => void loadAll(),
      (connected) => setStreamConnected(connected)
    );
    return () => {
      window.clearInterval(timer);
      unsub();
    };
  }, [loadAll]);

  useEffect(() => {
    if (!selectedId || portalMode !== "responder") {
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
  }, [selectedId, portalMode]);

  const newestReceived = incidents.length > 0 ? Math.max(...incidents.map((i) => i.receivedAtMs)) : null;
  const categoryEntries = Object.entries(health?.categoryCounts ?? {}).sort((a, b) => b[1] - a[1]);

  function copyCitizenUrl(url: string) {
    navigator.clipboard?.writeText(url).catch(() => {});
    setCopiedUrl(url);
    window.setTimeout(() => setCopiedUrl((cur) => (cur === url ? null : cur)), 2500);
  }

  return (
    <div className="app-shell">
      <header className="topbar">
        <div className="topbar-inner">
          <div>
            <h1 className="brand-title">
              AFTERNET {health?.stationName ? `· ${health.stationName}` : "Local Emergency Gateway"}
            </h1>
            <p className="brand-subtitle">
              Internet-independent LAN responder &amp; citizen SOS platform · WAL SQLite · Zero fabricated data
              {newestReceived ? ` · Last receipt ${formatShortTime(newestReceived)}` : ""}
            </p>
          </div>
          <div className="status-group no-print">
            <span className={`pill ${health ? "pill-online" : "pill-offline"}`}>
              <span className="pill-dot" />
              {health ? `Station (${health.gatewayId.slice(0, 8)}…)` : "Gateway Unreachable"}
            </span>
            <span className={`pill ${streamConnected ? "pill-online" : "pill-neutral"}`}>
              <span className="pill-dot" />
              {streamConnected ? "Live SSE" : "5s Polling"}
            </span>
            <button
              className="btn btn-primary btn-sm"
              type="button"
              onClick={() => setPortalMode((m) => (m === "responder" ? "sos" : "responder"))}
            >
              {portalMode === "sos" ? "Responder Console" : "Citizen SOS (iPhone / Android Web)"}
            </button>
            <button
              className="btn btn-outline-dark btn-sm"
              type="button"
              onClick={() => setDarkTheme((v) => !v)}
            >
              {darkTheme ? "Light Mode" : "Command Dark"}
            </button>
            {portalMode === "responder" && (
              <>
                <button
                  className="btn btn-outline-dark btn-sm"
                  type="button"
                  onClick={() => setSoundEnabled((v) => !v)}
                >
                  {soundEnabled ? "P1 Audio On" : "P1 Audio Muted"}
                </button>
                <a className="btn btn-outline-dark btn-sm" href={exportIncidentsUrl("csv")} download>
                  Export CSV
                </a>
                <a className="btn btn-outline-dark btn-sm" href={exportIncidentsUrl("json")} download>
                  Export JSON
                </a>
                <button className="btn btn-outline-dark btn-sm" type="button" onClick={() => window.print()}>
                  Print
                </button>
              </>
            )}
            <button className="btn btn-outline-dark btn-sm" type="button" onClick={() => void loadAll()}>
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

        {portalMode === "sos" ? (
          <CitizenSosPortal
            stationName={health?.stationName}
            onSubmitted={() => {
              void loadAll();
            }}
          />
        ) : (
          <>
            <section className="card operator-bar no-print" aria-label="Responder shift session">
              <div className="row-between" style={{ width: "100%" }}>
                <strong style={{ fontSize: "0.9rem" }}>Operator Shift Session (In-Memory Only)</strong>
                <div style={{ display: "flex", gap: 8, flexWrap: "wrap", flex: "1 1 420px", justifyContent: "flex-end" }}>
                  <input
                    className="input"
                    type="text"
                    placeholder="Shift Responder / Unit (e.g., Rescue Unit 4)"
                    value={operatorName}
                    onChange={(e) => setOperatorName(e.target.value)}
                    style={{ minWidth: 210 }}
                  />
                  <input
                    className="input"
                    type="password"
                    placeholder="Station X-Responder-Token (optional)"
                    value={operatorToken}
                    onChange={(e) => setOperatorToken(e.target.value)}
                    style={{ minWidth: 210 }}
                  />
                  {(operatorName || operatorToken) && (
                    <button
                      className="btn btn-outline btn-sm"
                      type="button"
                      onClick={() => {
                        setOperatorName("");
                        setOperatorToken("");
                      }}
                    >
                      Lock Session
                    </button>
                  )}
                </div>
              </div>
            </section>

            <section className="metrics-grid" aria-label="Gateway overview metrics">
              <div className="card">
                <div className="metric-label">Total Received Incidents</div>
                <div className="metric-value">{health ? health.incidentCount : "—"}</div>
              </div>
              <div className="card">
                <div className="metric-label">Pending Critical / High (P1–P2)</div>
                <div className="metric-value" style={{ color: "var(--emergency-red)" }}>
                  {health ? health.unacknowledgedCriticalCount ?? health.criticalHighCount : "—"}
                </div>
              </div>
              <div className="card">
                <div className="metric-label">Responder Confirmed</div>
                <div className="metric-value" style={{ color: "var(--success-green)" }}>
                  {health ? health.acknowledgedCount : "—"}
                </div>
              </div>
              <div className="card">
                <div className="metric-label">Reported Affected People</div>
                <div className="metric-value">{health ? health.totalAffectedPeople ?? 0 : "—"}</div>
              </div>
              <div className="card">
                <div className="metric-label">Avg Origin-to-Gateway Latency</div>
                <div className="metric-value" style={{ fontSize: "1.35rem", fontFamily: "var(--font-mono)" }}>
                  {health ? formatDurationMs(health.avgDeliveryLatencyMs) : "—"}
                </div>
              </div>
              <div className="card">
                <div className="metric-label">Active Upload Carriers</div>
                <div className="metric-value">{health ? health.activeCarrierCount ?? 0 : "—"}</div>
              </div>
            </section>

            <section className="card intel-strip no-print" aria-label="Mesh and category intelligence">
              <div style={{ display: "flex", gap: 8, flexWrap: "wrap", alignItems: "center" }}>
                <span className="pill pill-info">
                  <span className="pill-dot" />
                  BLE Relayed: {health ? health.relayedCount ?? 0 : "—"}
                </span>
                <span className="pill pill-neutral">
                  <span className="pill-dot" />
                  Direct LAN / Web: {health ? health.directCount ?? 0 : "—"}
                </span>
                {categoryEntries.map(([cat, count]) => (
                  <button
                    key={cat}
                    type="button"
                    className={`btn btn-sm ${categoryFilter === cat ? "btn-primary" : "btn-outline"}`}
                    onClick={() => setCategoryFilter((cur) => (cur === cat ? "ALL" : cat))}
                  >
                    {cat}: {count}
                  </button>
                ))}
              </div>
              {health?.lanUrls && health.lanUrls.length > 0 && (
                <div style={{ display: "flex", gap: 6, flexWrap: "wrap", alignItems: "center" }}>
                  <span className="meta-label">Citizen SOS LAN Link:</span>
                  {health.lanUrls.slice(0, 2).map((baseUrl) => {
                    const sosUrl = `${baseUrl}/?mode=sos`;
                    return (
                      <button
                        key={sosUrl}
                        type="button"
                        className="btn btn-outline btn-sm mono"
                        onClick={() => copyCitizenUrl(sosUrl)}
                      >
                        {copiedUrl === sosUrl ? `Copied ${sosUrl}` : sosUrl}
                      </button>
                    );
                  })}
                </div>
              )}
            </section>

            <div className="notice-banner">
              <strong>Status honesty:</strong> Reports arriving from participating AFTERNET phones or the
              Citizen Web Portal on this local LAN are recorded as <code>RECEIVED_BY_GATEWAY</code>. Only an
              explicit responder action sets <code>ACKNOWLEDGED_BY_RESPONDER</code> (which phones can then
              pull back and relay via BLE). Reports signed with ECDSA P-256 display sender key
              fingerprints; unsigned v1 payloads carry SHA-256 integrity only.
            </div>

            <TacticalMapPanel
              incidents={incidents}
              selectedId={selectedId}
              onSelect={(id) => setSelectedId(id)}
            />

            <div className="workspace-grid">
              <section className="card" aria-label="Received incidents">
                <div className="toolbar">
                  <strong style={{ fontFamily: "var(--font-display)", fontSize: "1.05rem" }}>
                    Incoming Incidents ({incidents.length})
                  </strong>
                  <input
                    aria-label="Search incidents"
                    className="input"
                    type="search"
                    placeholder="Search text, category, ID…"
                    value={searchQuery}
                    onChange={(e) => setSearchQuery(e.target.value)}
                    style={{ flex: "1 1 180px" }}
                  />
                </div>

                <div className="toolbar">
                  <div style={{ display: "flex", gap: 8, flexWrap: "wrap", width: "100%" }}>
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
                    <select
                      aria-label="Filter by priority"
                      className="select"
                      value={priorityFilter}
                      onChange={(e) => setPriorityFilter(Number(e.target.value))}
                    >
                      <option value={0}>Any priority</option>
                      <option value={1}>P1 Critical only</option>
                      <option value={2}>P1–P2 Urgent</option>
                    </select>
                    <select
                      aria-label="Sort incidents"
                      className="select"
                      value={sortOrder}
                      onChange={(e) => setSortOrder(e.target.value)}
                    >
                      <option value="urgency">Sort: Urgency</option>
                      <option value="newest">Sort: Newest</option>
                      <option value="expiring">Sort: Expiring soon</option>
                      <option value="affected">Sort: Affected people</option>
                    </select>
                  </div>
                </div>

                {loadingList ? (
                  <div className="empty-state">Loading local SQLite incidents…</div>
                ) : incidents.length === 0 ? (
                  <div className="empty-state">
                    <strong>No matching emergency incidents yet.</strong>
                    <p style={{ marginTop: 6, fontSize: "0.86rem" }}>
                      Connect an AFTERNET phone to this local Wi-Fi/hotspot and sync stored reports, or switch
                      to <strong>Citizen SOS</strong> mode above from any iPhone or Android browser on this LAN.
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
                              {item.affectedPeople ? ` · ${item.affectedPeople} affected` : ""}
                            </strong>
                            <div style={{ display: "flex", gap: 6, flexWrap: "wrap" }}>
                              {item.signatureVerified && (
                                <span className="pill pill-neutral">ECDSA</span>
                              )}
                              <span className={`pill ${acked ? "pill-success" : "pill-info"}`}>
                                <span className="pill-dot" />
                                {acked ? "Responder Ack" : "At Gateway"}
                              </span>
                            </div>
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
                defaultResponderName={operatorName}
                defaultResponderToken={operatorToken}
                onUpdated={(updated) => {
                  setSelectedDetail(updated);
                  void loadAll();
                }}
              />
            </div>
          </>
        )}
      </main>
    </div>
  );
}
