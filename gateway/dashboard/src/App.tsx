import { useCallback, useEffect, useRef, useState, type ChangeEvent, type FormEvent } from "react";
import {
  exportIncidentsUrl,
  exportSyncBundleUrl,
  fetchAdvisories,
  fetchClusters,
  fetchHealth,
  fetchIncidentDetail,
  fetchIncidents,
  fetchMobileDistribution,
  fetchSitrep,
  importSyncBundle,
  publishAdvisory,
  submitRelayPacket,
  subscribeToGatewayEvents,
} from "./api";
import { CitizenSosPortal } from "./components/CitizenSosPortal";
import { IncidentDetail } from "./components/IncidentDetail";
import { MobileAppModal } from "./components/MobileAppModal";
import { QrCodeSvg } from "./components/QrCodeSvg";
import { TacticalMapPanel } from "./components/TacticalMapPanel";
import type {
  GatewayAdvisory,
  GatewayHealth,
  Incident,
  IncidentCluster,
  MobileDistributionInfo,
  SitrepResponse,
} from "./types";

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
  const [clusters, setClusters] = useState<IncidentCluster[]>([]);
  const [advisories, setAdvisories] = useState<GatewayAdvisory[]>([]);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [selectedDetail, setSelectedDetail] = useState<Incident | null>(null);
  const [categoryFilter, setCategoryFilter] = useState("ALL");
  const [stateFilter, setStateFilter] = useState("ALL");
  const [priorityFilter, setPriorityFilter] = useState(0);
  const [sortOrder, setSortOrder] = useState("triage");
  const [searchQuery, setSearchQuery] = useState("");
  const [loadingList, setLoadingList] = useState(true);
  const [loadingDetail, setLoadingDetail] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [streamConnected, setStreamConnected] = useState(false);
  const [themeMode, setThemeMode] = useState<"light" | "dark" | "blackout">("light");
  const [soundEnabled, setSoundEnabled] = useState(true);
  const [operatorName, setOperatorName] = useState("");
  const [operatorToken, setOperatorToken] = useState("");
  const [copiedUrl, setCopiedUrl] = useState<string | null>(null);
  const [qrPortalUrl, setQrPortalUrl] = useState<string | null>(null);
  const [opsTab, setOpsTab] = useState<"packet" | "sync" | "advisory" | "sitrep" | null>(null);
  const [relayInput, setRelayInput] = useState("");
  const [opsFeedback, setOpsFeedback] = useState<{ ok: boolean; text: string } | null>(null);
  const [opsBusy, setOpsBusy] = useState(false);
  const [advSeverity, setAdvSeverity] = useState<"INFO" | "WARNING" | "CRITICAL">("WARNING");
  const [advTitle, setAdvTitle] = useState("");
  const [advBody, setAdvBody] = useState("");
  const [sitrepData, setSitrepData] = useState<SitrepResponse | null>(null);
  const [sitrepBusy, setSitrepBusy] = useState(false);
  const [mobileModalOpen, setMobileModalOpen] = useState(false);
  const [mobileDistInfo, setMobileDistInfo] = useState<MobileDistributionInfo | null>(null);
  const [mobileDistLoading, setMobileDistLoading] = useState(false);
  const [mobileDistError, setMobileDistError] = useState<string | null>(null);
  const seenUnackedP1Ref = useRef<Set<string> | null>(null);

  const loadMobileDistribution = useCallback(async () => {
    setMobileDistLoading(true);
    setMobileDistError(null);
    try {
      const data = await fetchMobileDistribution();
      setMobileDistInfo(data);
    } catch (err) {
      setMobileDistError(err instanceof Error ? err.message : "Failed to fetch mobile distribution metadata");
    } finally {
      setMobileDistLoading(false);
    }
  }, []);

  useEffect(() => {
    document.documentElement.setAttribute("data-theme", themeMode);
  }, [themeMode]);

  const loadAll = useCallback(async () => {
    try {
      const [h, list, clusterRows, advRows] = await Promise.all([
        fetchHealth(),
        fetchIncidents({
          category: categoryFilter,
          deliveryState: stateFilter,
          maxPriority: priorityFilter,
          q: searchQuery,
          sort: sortOrder,
        }),
        fetchClusters(250).catch(() => [] as IncidentCluster[]),
        fetchAdvisories().catch(() => [] as GatewayAdvisory[]),
      ]);
      setHealth(h);
      setIncidents(list);
      setClusters(clusterRows);
      setAdvisories(advRows);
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
  const resourceEntries = Object.entries(health?.resourceCounts ?? {}).sort((a, b) => b[1] - a[1]);

  async function loadSitrepReport() {
    setSitrepBusy(true);
    try {
      const data = await fetchSitrep();
      setSitrepData(data);
    } catch (err) {
      setOpsFeedback({ ok: false, text: err instanceof Error ? err.message : "Failed to generate SITREP" });
    } finally {
      setSitrepBusy(false);
    }
  }

  function downloadSitrepMarkdown() {
    if (!sitrepData) return;
    const blob = new Blob([sitrepData.markdown], { type: "text/markdown;charset=utf-8" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = "afternet-sitrep.md";
    a.click();
    URL.revokeObjectURL(url);
  }

  function copyCitizenUrl(url: string) {
    navigator.clipboard?.writeText(url).catch(() => {});
    setCopiedUrl(url);
    window.setTimeout(() => setCopiedUrl((cur) => (cur === url ? null : cur)), 2500);
  }

  async function handleRelayPacketImport(e: FormEvent) {
    e.preventDefault();
    const cleaned = relayInput.trim();
    if (!cleaned) return;
    setOpsBusy(true);
    setOpsFeedback(null);
    try {
      const ack = await submitRelayPacket(cleaned);
      setRelayInput("");
      setOpsFeedback({
        ok: true,
        text: `Imported ${ack.messageId.slice(0, 8)}… (${ack.status} -> ${ack.deliveryState}).`,
      });
      await loadAll();
      setSelectedId(ack.messageId);
    } catch (err) {
      setOpsFeedback({ ok: false, text: err instanceof Error ? err.message : "Failed to decode packet" });
    } finally {
      setOpsBusy(false);
    }
  }

  async function handleBundleUpload(e: ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0];
    e.target.value = "";
    if (!file) return;
    setOpsBusy(true);
    setOpsFeedback(null);
    try {
      const parsed = JSON.parse(await file.text()) as unknown;
      const res = await importSyncBundle(parsed, operatorToken);
      setOpsFeedback({
        ok: true,
        text: `Station sync merged: ${res.stored} stored, ${res.duplicates} dup, ${res.acksMerged} acks merged, ${res.advisoriesMerged} advisories merged, ${res.rejected} rejected.`,
      });
      await loadAll();
    } catch (err) {
      setOpsFeedback({ ok: false, text: err instanceof Error ? err.message : "Failed to import station bundle" });
    } finally {
      setOpsBusy(false);
    }
  }

  async function handleAdvisorySubmit(e: FormEvent) {
    e.preventDefault();
    if (!advTitle.trim() || !advBody.trim()) return;
    setOpsBusy(true);
    setOpsFeedback(null);
    try {
      const created = await publishAdvisory(
        {
          severity: advSeverity,
          title: advTitle.trim(),
          body: advBody.trim(),
          issuedBy: operatorName.trim() || "Command Station",
          ttlHours: 24,
        },
        operatorToken
      );
      setAdvTitle("");
      setAdvBody("");
      setOpsFeedback({ ok: true, text: `Published [${created.severity}] "${created.title}" cleanly.` });
      await loadAll();
    } catch (err) {
      setOpsFeedback({ ok: false, text: err instanceof Error ? err.message : "Failed to publish advisory" });
    } finally {
      setOpsBusy(false);
    }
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
              onClick={() => {
                setMobileModalOpen(true);
                void loadMobileDistribution();
              }}
            >
              Get Mobile App
            </button>
            <button
              className="btn btn-outline-dark btn-sm"
              type="button"
              onClick={() =>
                setThemeMode((t) => (t === "light" ? "dark" : t === "dark" ? "blackout" : "light"))
              }
            >
              {themeMode === "light"
                ? "Command Dark"
                : themeMode === "dark"
                ? "Blackout OLED"
                : "Light Mode"}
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
            advisories={advisories}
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
                <span className="pill pill-success">
                  <span className="pill-dot" />
                  Safe Check-Ins: {health ? health.welfareCheckInCount ?? 0 : "—"}
                </span>
                {resourceEntries.map(([tag, count]) => (
                  <span key={tag} className="pill pill-warning">
                    <span className="pill-dot" />
                    {tag}: {count}
                  </span>
                ))}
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
                      <div key={sosUrl} style={{ display: "inline-flex", gap: 4 }}>
                        <button
                          type="button"
                          className="btn btn-outline btn-sm mono"
                          onClick={() => copyCitizenUrl(sosUrl)}
                        >
                          {copiedUrl === sosUrl ? `Copied ${sosUrl}` : sosUrl}
                        </button>
                        <button
                          type="button"
                          className="btn btn-outline btn-sm"
                          onClick={() => setQrPortalUrl((cur) => (cur === sosUrl ? null : sosUrl))}
                        >
                          {qrPortalUrl === sosUrl ? "Hide QR" : "QR"}
                        </button>
                      </div>
                    );
                  })}
                </div>
              )}
            </section>

            {qrPortalUrl && (
              <section className="card no-print" style={{ display: "flex", alignItems: "center", justifyContent: "space-between", flexWrap: "wrap", gap: 16 }}>
                <div style={{ maxWidth: 460 }}>
                  <strong style={{ fontFamily: "var(--font-display)" }}>Zero-Install Mobile Onboarding QR</strong>
                  <p style={{ margin: "4px 0 0", fontSize: "0.86rem", color: "var(--text-secondary)" }}>
                    Point any iPhone or Android camera on the same local Wi-Fi at this QR code to open the
                    offline Citizen SOS Portal (<span className="mono">{qrPortalUrl}</span>) without installing an app.
                  </p>
                </div>
                <QrCodeSvg value={qrPortalUrl} label="Citizen SOS LAN Portal QR" sizePx={148} />
              </section>
            )}

            <section className="card ops-panel no-print" aria-label="Field command operations">
              <div className="row-between">
                <strong style={{ fontSize: "0.94rem" }}>Air-Gap Relay, Federation &amp; Advisories</strong>
                <div className="ops-tabs">
                  <button
                    type="button"
                    className={`btn btn-sm ${opsTab === "packet" ? "btn-primary" : "btn-outline"}`}
                    onClick={() => setOpsTab((t) => (t === "packet" ? null : "packet"))}
                  >
                    Import Air-Gap Packet (AFTERNET:V1:)
                  </button>
                  <button
                    type="button"
                    className={`btn btn-sm ${opsTab === "sync" ? "btn-primary" : "btn-outline"}`}
                    onClick={() => setOpsTab((t) => (t === "sync" ? null : "sync"))}
                  >
                    Station Federation Sync
                  </button>
                  <button
                    type="button"
                    className={`btn btn-sm ${opsTab === "advisory" ? "btn-primary" : "btn-outline"}`}
                    onClick={() => setOpsTab((t) => (t === "advisory" ? null : "advisory"))}
                  >
                    Publish Advisory ({advisories.length})
                  </button>
                  <button
                    type="button"
                    className={`btn btn-sm ${opsTab === "sitrep" ? "btn-primary" : "btn-outline"}`}
                    onClick={() => {
                      const opening = opsTab !== "sitrep";
                      setOpsTab(opening ? "sitrep" : null);
                      if (opening) void loadSitrepReport();
                    }}
                  >
                    Generate SITREP
                  </button>
                </div>
              </div>

              {opsFeedback && (
                <div className={opsFeedback.ok ? "notice-banner" : "error-banner"}>
                  {opsFeedback.text}
                </div>
              )}

              {opsTab === "packet" && (
                <form onSubmit={handleRelayPacketImport} style={{ display: "flex", flexDirection: "column", gap: 8 }}>
                  <textarea
                    className="textarea"
                    placeholder="Paste AFTERNET:V1:... air-gap QR / SMS relay string from an isolated phone"
                    value={relayInput}
                    onChange={(e) => setRelayInput(e.target.value)}
                  />
                  <div style={{ display: "flex", gap: 8 }}>
                    <button className="btn btn-primary btn-sm" type="submit" disabled={opsBusy || !relayInput.trim()}>
                      {opsBusy ? "Importing…" : "Verify ECDSA & Store in Gateway"}
                    </button>
                  </div>
                </form>
              )}

              {opsTab === "sync" && (
                <div style={{ display: "flex", gap: 10, flexWrap: "wrap", alignItems: "center" }}>
                  <a className="btn btn-primary btn-sm" href={exportSyncBundleUrl()} download>
                    Export Station Bundle (.json)
                  </a>
                  <label className="btn btn-outline btn-sm" style={{ cursor: "pointer" }}>
                    {opsBusy ? "Merging…" : "Import Bundle from Peer Station"}
                    <input
                      type="file"
                      accept=".json,application/json"
                      onChange={handleBundleUpload}
                      style={{ display: "none" }}
                    />
                  </label>
                  <span style={{ fontSize: "0.82rem", color: "var(--text-secondary)" }}>
                    Replicates signed reports, responder ACKs &amp; advisories across air-gapped gateways via USB/LAN.
                  </span>
                </div>
              )}

              {opsTab === "advisory" && (
                <form onSubmit={handleAdvisorySubmit} style={{ display: "flex", flexDirection: "column", gap: 8 }}>
                  <div style={{ display: "flex", gap: 8, flexWrap: "wrap" }}>
                    <select
                      className="select"
                      value={advSeverity}
                      onChange={(e) => setAdvSeverity(e.target.value as "INFO" | "WARNING" | "CRITICAL")}
                    >
                      <option value="INFO">INFO</option>
                      <option value="WARNING">WARNING</option>
                      <option value="CRITICAL">CRITICAL</option>
                    </select>
                    <input
                      className="input"
                      type="text"
                      placeholder="Advisory title (e.g., Main Bridge Closed)"
                      value={advTitle}
                      onChange={(e) => setAdvTitle(e.target.value)}
                      style={{ flex: "1 1 240px" }}
                    />
                  </div>
                  <textarea
                    className="textarea"
                    placeholder="Actionable guidance for citizens and carrier phones…"
                    value={advBody}
                    onChange={(e) => setAdvBody(e.target.value)}
                  />
                  <button className="btn btn-primary btn-sm" type="submit" disabled={opsBusy || !advTitle.trim() || !advBody.trim()}>
                    {opsBusy ? "Publishing…" : "Broadcast Advisory (Uses Shift Token)"}
                  </button>
                </form>
              )}

              {opsTab === "sitrep" && (
                <div style={{ display: "flex", flexDirection: "column", gap: 10 }}>
                  <div style={{ display: "flex", gap: 8, flexWrap: "wrap", alignItems: "center" }}>
                    <button
                      type="button"
                      className="btn btn-primary btn-sm"
                      disabled={sitrepBusy}
                      onClick={() => void loadSitrepReport()}
                    >
                      {sitrepBusy ? "Generating…" : "Refresh SITREP"}
                    </button>
                    {sitrepData && (
                      <>
                        <button
                          type="button"
                          className="btn btn-outline btn-sm"
                          onClick={() => {
                            navigator.clipboard?.writeText(sitrepData.markdown).catch(() => {});
                            setOpsFeedback({ ok: true, text: "Copied SITREP Markdown to clipboard." });
                          }}
                        >
                          Copy Markdown
                        </button>
                        <button
                          type="button"
                          className="btn btn-outline btn-sm"
                          onClick={downloadSitrepMarkdown}
                        >
                          Download .md
                        </button>
                      </>
                    )}
                  </div>
                  {sitrepData && <pre className="sitrep-pre">{sitrepData.markdown}</pre>}
                </div>
              )}

              {advisories.length > 0 && (
                <div style={{ display: "flex", flexDirection: "column", gap: 6 }}>
                  {advisories.map((adv) => (
                    <div
                      key={adv.advisoryId}
                      className={`advisory-banner ${
                        adv.severity === "CRITICAL"
                          ? "advisory-critical"
                          : adv.severity === "WARNING"
                          ? "advisory-warning"
                          : "advisory-info"
                      }`}
                    >
                      <div className="row-between">
                        <strong>
                          [{adv.severity}] {adv.title}
                        </strong>
                        <span className="mono" style={{ fontSize: "0.74rem" }}>
                          {adv.issuedBy}
                        </span>
                      </div>
                      <div>{adv.body}</div>
                    </div>
                  ))}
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
              clusters={clusters}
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
                      <option value="triage">Sort: Smart Triage Score</option>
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
                              {item.isWelfareCheckIn && (
                                <span className="pill pill-success">Safe Check-In</span>
                              )}
                              {typeof item.triageScore === "number" && (
                                <span className="pill pill-neutral">Triage {item.triageScore}</span>
                              )}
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

      <MobileAppModal
        open={mobileModalOpen}
        info={mobileDistInfo}
        loading={mobileDistLoading}
        error={mobileDistError}
        onClose={() => setMobileModalOpen(false)}
        onRetry={() => void loadMobileDistribution()}
        onOpenCitizenPortal={() => setPortalMode("sos")}
      />
    </div>
  );
}
