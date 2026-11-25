import { useEffect, useState, type FormEvent } from "react";
import { acknowledgeIncident, fetchReceiptPacket } from "../api";
import type { Incident } from "../types";
import { CoordinatePanel } from "./CoordinatePanel";
import { QrCodeSvg } from "./QrCodeSvg";

function formatTime(ms: number): string {
  return new Date(ms).toLocaleString();
}

function formatLatency(createdAtMs: number, receivedAtMs: number): string {
  const deltaSec = Math.max(0, Math.round((receivedAtMs - createdAtMs) / 1000));
  if (deltaSec < 60) return `${deltaSec}s`;
  const mins = Math.floor(deltaSec / 60);
  const secs = deltaSec % 60;
  return mins < 60 ? `${mins}m ${secs}s` : `${Math.floor(mins / 60)}h ${mins % 60}m`;
}

function priorityLabel(p: number): string {
  switch (p) {
    case 1:
      return "P1 Critical";
    case 2:
      return "P2 High";
    case 3:
      return "P3 Medium";
    case 4:
      return "P4 Low";
    default:
      return "P5 Routine";
  }
}

export function IncidentDetail({
  incident,
  loading,
  defaultResponderName = "",
  defaultResponderToken = "",
  onUpdated,
}: {
  incident: Incident | null;
  loading: boolean;
  defaultResponderName?: string;
  defaultResponderToken?: string;
  onUpdated: (updated: Incident) => void;
}) {
  const [responderName, setResponderName] = useState(defaultResponderName);
  const [note, setNote] = useState("");
  const [token, setToken] = useState(defaultResponderToken);
  const [submitting, setSubmitting] = useState(false);
  const [ackError, setAckError] = useState<string | null>(null);
  const [receiptPacket, setReceiptPacket] = useState<string | null>(null);
  const [receiptError, setReceiptError] = useState<string | null>(null);
  const [receiptLoading, setReceiptLoading] = useState(false);

  useEffect(() => {
    setReceiptPacket(null);
    setReceiptError(null);
  }, [incident?.messageId]);

  useEffect(() => {
    if (defaultResponderName) setResponderName(defaultResponderName);
  }, [defaultResponderName]);

  useEffect(() => {
    setToken(defaultResponderToken);
  }, [defaultResponderToken]);

  if (loading) {
    return (
      <section className="card">
        <div className="empty-state">Loading incident details from local SQLite store…</div>
      </section>
    );
  }

  if (!incident) {
    return (
      <section className="card">
        <div className="empty-state">
          Select an incoming emergency report to inspect its verified metadata, coordinates, and gateway relay
          history.
        </div>
      </section>
    );
  }

  const isResponderAcked = incident.deliveryState === "ACKNOWLEDGED_BY_RESPONDER";

  async function handleAckSubmit(e: FormEvent) {
    e.preventDefault();
    if (!incident || !responderName.trim()) return;
    setSubmitting(true);
    setAckError(null);
    try {
      const updated = await acknowledgeIncident(incident.messageId, responderName, note, token);
      if (!defaultResponderName) setResponderName("");
      setNote("");
      onUpdated(updated);
    } catch (err) {
      setAckError(err instanceof Error ? err.message : "Failed to record acknowledgement");
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <section className="card detail-section" aria-label="Incident details">
      <div className="row-between">
        <div>
          <h2 style={{ margin: 0, fontFamily: "var(--font-display)", fontSize: "1.25rem" }}>
            {incident.category}
          </h2>
          <div className="mono" style={{ marginTop: 4 }}>
            ID: {incident.messageId}
          </div>
        </div>
        <div style={{ display: "flex", gap: 8, flexWrap: "wrap" }}>
          <span className={`pill ${incident.priority === 1 ? "pill-critical" : incident.priority === 2 ? "pill-warning" : "pill-neutral"}`}>
            <span className="pill-dot" />
            {priorityLabel(incident.priority)}
          </span>
          <span className={`pill ${incident.signatureVerified ? "pill-success" : "pill-neutral"}`}>
            <span className="pill-dot" />
            {incident.signatureVerified
              ? `ECDSA Verified · ${incident.senderKeyFingerprint || "Key"}`
              : "Unsigned v1"}
          </span>
          <span className={`pill ${isResponderAcked ? "pill-success" : "pill-info"}`}>
            <span className="pill-dot" />
            {isResponderAcked ? "Acknowledged by Responder" : "Received by Gateway (Pending Response)"}
          </span>
          {incident.isWelfareCheckIn && (
            <span className="pill pill-success">
              <span className="pill-dot" />
              Safe Check-In
            </span>
          )}
          {typeof incident.triageScore === "number" && (
            <span className={`pill ${incident.triageScore >= 65 ? "pill-critical" : incident.triageScore >= 40 ? "pill-warning" : "pill-neutral"}`}>
              <span className="pill-dot" />
              Triage {incident.triageScore}/100
            </span>
          )}
        </div>
      </div>

      {incident.triageReasons && incident.triageReasons.length > 0 && (
        <div style={{ display: "flex", gap: 6, flexWrap: "wrap" }} aria-label="Triage rationale">
          {incident.triageReasons.map((reason) => (
            <span key={reason} className="pill pill-neutral" style={{ fontSize: "0.74rem" }}>
              {reason}
            </span>
          ))}
        </div>
      )}

      {incident.resourceNeeds && incident.resourceNeeds.length > 0 && (
        <div style={{ display: "flex", gap: 6, flexWrap: "wrap", alignItems: "center" }} aria-label="Operational resource demand">
          <span className="meta-label">Operational Tags:</span>
          {incident.resourceNeeds.map((tag) => (
            <span key={tag} className="pill pill-warning" style={{ fontSize: "0.74rem" }}>
              {tag}
            </span>
          ))}
        </div>
      )}

      <p style={{ margin: 0, fontSize: "1rem", whiteSpace: "pre-wrap" }}>{incident.content}</p>

      <div className="chain-box" aria-label="Observed delivery path">
        <div className="meta-label" style={{ marginBottom: 8 }}>
          Observed Delivery Path (Recorded Endpoints Only)
        </div>
        {(() => {
          const isCarrierRelayed = Boolean(
            incident.submittedByDeviceId && incident.submittedByDeviceId !== incident.originDeviceId
          );
          const estHops = Math.max(0, 8 - incident.hopsRemaining);
          return (
            <div className="chain-steps">
              <div className="chain-node">
                <span className="chain-kicker">
                  {isCarrierRelayed ? "Origin Device" : "Origin & Direct Uploader"}
                </span>
                <strong className="mono">{incident.originDeviceId.slice(0, 8)}…</strong>
                <span className="chain-sub">
                  {incident.signatureVerified ? "ECDSA P-256 (TOFU)" : "SHA-256 Digest Only"}
                </span>
              </div>
              {isCarrierRelayed && (
                <>
                  <span className="chain-arrow" aria-hidden="true">→</span>
                  <div className="chain-node">
                    <span className="chain-kicker">Last-Hop Carrier</span>
                    <strong className="mono">{incident.submittedByDeviceId!.slice(0, 8)}…</strong>
                    <span className="chain-sub">
                      {estHops > 0
                        ? `Est. ${estHops} BLE hop(s) · intermediates not stored`
                        : "Uploaded from carrier device"}
                    </span>
                  </div>
                </>
              )}
              <span className="chain-arrow" aria-hidden="true">→</span>
              <div className="chain-node chain-node-active">
                <span className="chain-kicker">Local Gateway</span>
                <strong>Stored (SQLite)</strong>
                <span className="chain-sub">{formatLatency(incident.createdAtMs, incident.receivedAtMs)}</span>
              </div>
              <span className="chain-arrow" aria-hidden="true">→</span>
              <div className={`chain-node ${isResponderAcked ? "chain-node-done" : ""}`}>
                <span className="chain-kicker">Responder</span>
                <strong>{isResponderAcked ? incident.responderAckBy || "Confirmed" : "Pending review"}</strong>
                <span className="chain-sub">
                  {isResponderAcked ? "ACKNOWLEDGED_BY_RESPONDER" : "RECEIVED_BY_GATEWAY"}
                </span>
              </div>
            </div>
          );
        })()}
      </div>

      <CoordinatePanel location={incident.location} />

      <div className="meta-grid">
        <div>
          <div className="meta-label">Created on Origin</div>
          <div className="meta-value mono">{formatTime(incident.createdAtMs)}</div>
        </div>
        <div>
          <div className="meta-label">Gateway Received</div>
          <div className="meta-value mono">{formatTime(incident.receivedAtMs)}</div>
        </div>
        <div>
          <div className="meta-label">Delivery Latency</div>
          <div className="meta-value mono">{formatLatency(incident.createdAtMs, incident.receivedAtMs)}</div>
        </div>
        <div>
          <div className="meta-label">Origin Device</div>
          <div className="meta-value mono">{incident.originDeviceId}</div>
        </div>
        <div>
          <div className="meta-label">Submitted By Device</div>
          <div className="meta-value mono">
            {incident.submittedByDeviceId || "Same as origin / unspecified"}
          </div>
        </div>
        {incident.affectedPeople != null && (
          <div>
            <div className="meta-label">Affected People</div>
            <div className="meta-value mono">{incident.affectedPeople}</div>
          </div>
        )}
        <div>
          <div className="meta-label">Hops Remaining / SHA-256 Digest</div>
          <div className="meta-value mono">
            {incident.hopsRemaining} · {incident.immutableDigest.slice(0, 16)}…
          </div>
        </div>
      </div>

      <div>
        <h3 style={{ margin: "6px 0 10px", fontSize: "0.95rem" }}>Gateway Observed History</h3>
        {incident.relayEvents.length === 0 ? (
          <div className="meta-value">No relay events recorded.</div>
        ) : (
          <ul className="timeline">
            {incident.relayEvents.map((ev) => (
              <li key={ev.id} className="timeline-item">
                <div className="row-between">
                  <strong style={{ fontSize: "0.86rem" }}>{ev.eventType}</strong>
                  <span className="mono">{formatTime(ev.createdAtMs)}</span>
                </div>
                {ev.detail && (
                  <div style={{ fontSize: "0.84rem", color: "var(--text-secondary)", marginTop: 2 }}>
                    {ev.detail}
                  </div>
                )}
              </li>
            ))}
          </ul>
        )}
      </div>

      <form className="ack-form" onSubmit={handleAckSubmit}>
        <h3 style={{ margin: 0, fontSize: "0.95rem" }}>Authorized Responder Action</h3>
        {isResponderAcked ? (
          <div style={{ display: "flex", flexDirection: "column", gap: 10 }}>
            <div className="notice-banner" style={{ background: "var(--success-bg)", color: "var(--success-ink)", borderColor: "#b3e0ce" }}>
              Confirmed by <strong>{incident.responderAckBy}</strong>
              {incident.responderAckAtMs ? ` at ${formatTime(incident.responderAckAtMs)}` : ""}.
              {incident.responderAckNote ? ` Note: ${incident.responderAckNote}` : ""}
            </div>
            <div style={{ display: "flex", gap: 8, flexWrap: "wrap", alignItems: "center" }}>
              <button
                type="button"
                className="btn btn-outline btn-sm"
                disabled={receiptLoading}
                onClick={async () => {
                  if (receiptPacket) {
                    setReceiptPacket(null);
                    return;
                  }
                  setReceiptLoading(true);
                  setReceiptError(null);
                  try {
                    const res = await fetchReceiptPacket(incident.messageId);
                    setReceiptPacket(res.packet);
                  } catch (err) {
                    setReceiptError(err instanceof Error ? err.message : "Failed to generate receipt QR");
                  } finally {
                    setReceiptLoading(false);
                  }
                }}
              >
                {receiptLoading
                  ? "Generating Receipt QR…"
                  : receiptPacket
                  ? "Hide Offline Receipt QR"
                  : "Show Offline Receipt QR (AFTERNET:ACK:)"}
              </button>
              {receiptPacket && (
                <button
                  type="button"
                  className="btn btn-outline btn-sm"
                  onClick={() => navigator.clipboard?.writeText(receiptPacket).catch(() => {})}
                >
                  Copy ACK Code
                </button>
              )}
            </div>
            {receiptError && <div className="error-banner">{receiptError}</div>}
            {receiptPacket && (
              <div className="coord-box" style={{ alignItems: "center" }}>
                <QrCodeSvg value={receiptPacket} label="Offline Responder Confirmation Receipt QR" sizePx={188} />
                <div className="mono" style={{ fontSize: "0.74rem", wordBreak: "break-all", width: "100%" }}>
                  {receiptPacket}
                </div>
              </div>
            )}
          </div>
        ) : (
          <div style={{ fontSize: "0.84rem", color: "var(--text-secondary)" }}>
            Gateway storage alone never implies rescue. Record responder acknowledgement only after an
            authorized responder reviews and accepts this incident.
          </div>
        )}
        <input
          className="input"
          type="text"
          required
          placeholder="Responder / Unit name (e.g., Rescue Unit 4)"
          value={responderName}
          onChange={(e) => setResponderName(e.target.value)}
        />
        <textarea
          className="textarea"
          placeholder="Optional dispatch / triage note…"
          value={note}
          onChange={(e) => setNote(e.target.value)}
        />
        <input
          className="input"
          type="password"
          placeholder="Operator token (only if AFTERNET_RESPONDER_TOKEN is set)"
          value={token}
          onChange={(e) => setToken(e.target.value)}
        />
        {ackError && <div className="error-banner">{ackError}</div>}
        <button className="btn btn-primary" type="submit" disabled={submitting || !responderName.trim()}>
          {submitting
            ? "Recording acknowledgement…"
            : isResponderAcked
            ? "Update Responder Acknowledgement"
            : "Confirm Responder Acknowledgement"}
        </button>
      </form>
    </section>
  );
}
