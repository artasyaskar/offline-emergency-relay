import { useCallback, useEffect, useState, type FormEvent } from "react";
import { fetchAdvisories, fetchReceipts, submitCitizenIncident } from "../api";
import type { CitizenSosPayload, GatewayAdvisory, LocationPayload } from "../types";

const DEVICE_ID_KEY = "afternet_web_device_id";
const ECDSA_KEY_KEY = "afternet_web_p256_jwk";
const SUBMITTED_KEY = "afternet_web_submitted_sos";

interface SavedSubmission {
  messageId: string;
  category: string;
  priority: number;
  content: string;
  createdAtMs: number;
  deliveryState: string;
  signatureVerified: boolean;
  responderAckBy?: string | null;
  responderAckNote?: string | null;
  responderAckAtMs?: number | null;
}

const TEMPLATES = [
  {
    category: "MEDICAL",
    priority: 1,
    label: "Medical Injury",
    text: "Medical emergency: injured person needs urgent trauma care at this location.",
  },
  {
    category: "RESCUE",
    priority: 1,
    label: "Trapped / Rescue",
    text: "Trapped civilians need immediate search & rescue extraction.",
  },
  {
    category: "FIRE",
    priority: 1,
    label: "Fire Hazard",
    text: "Active structural fire spreading rapidly; fire brigade required.",
  },
  {
    category: "FLOOD",
    priority: 2,
    label: "Flood / Stranded",
    text: "Rising floodwater isolating households; boat evacuation needed.",
  },
  {
    category: "INFRASTRUCTURE",
    priority: 3,
    label: "Power / Road Out",
    text: "Downed power line or road collapse blocking access corridor.",
  },
  {
    category: "VIOLENCE",
    priority: 1,
    label: "Safety Threat",
    text: "Urgent security hazard threatening civilians near this shelter.",
  },
  {
    category: "OTHER",
    priority: 3,
    label: "Shelter / Water",
    text: "Drinking water, food, or emergency shelter assistance needed.",
  },
];

function generateUuidV4(): string {
  if (typeof crypto !== "undefined" && typeof crypto.randomUUID === "function") {
    return crypto.randomUUID().toLowerCase();
  }
  const bytes = new Uint8Array(16);
  crypto.getRandomValues(bytes);
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

function getOrCreateDeviceId(): string {
  try {
    const existing = localStorage.getItem(DEVICE_ID_KEY);
    if (existing && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(existing)) {
      return existing;
    }
    const fresh = generateUuidV4();
    localStorage.setItem(DEVICE_ID_KEY, fresh);
    return fresh;
  } catch {
    return generateUuidV4();
  }
}

function bytesToBase64(bytes: Uint8Array): string {
  let binary = "";
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary);
}

function encodeDerInt(raw: Uint8Array): number[] {
  let start = 0;
  while (start < raw.length - 1 && raw[start] === 0) start++;
  const trimmed = raw.slice(start);
  const needsPad = (trimmed[0] & 0x80) !== 0;
  const out = [0x02, trimmed.length + (needsPad ? 1 : 0)];
  if (needsPad) out.push(0x00);
  for (let i = 0; i < trimmed.length; i++) out.push(trimmed[i]);
  return out;
}

function p1363ToDer(sig: Uint8Array): Uint8Array {
  if (sig.length !== 64) return sig;
  const rDer = encodeDerInt(sig.slice(0, 32));
  const sDer = encodeDerInt(sig.slice(32, 64));
  const totalLen = rDer.length + sDer.length;
  return new Uint8Array([0x30, totalLen, ...rDer, ...sDer]);
}

async function computeImmutableDigestHex(payload: CitizenSosPayload): Promise<string> {
  const loc = payload.location;
  const locStr = loc
    ? `${loc.lat.toFixed(7)}|${loc.lon.toFixed(7)}|${loc.accuracyM != null ? loc.accuracyM.toFixed(2) : "-"}`
    : "-";
  const fields = [
    payload.messageId,
    payload.originDeviceId,
    String(payload.createdAtMs),
    String(payload.expiresAtMs),
    payload.category,
    String(payload.priority),
    payload.content,
    locStr,
    String(payload.protocolVersion),
  ];
  if (payload.affectedPeople != null || payload.location?.capturedAtMs != null) {
    fields.push(`affectedPeople=${payload.affectedPeople ?? "-"}`);
    fields.push(`locationCapturedAtMs=${payload.location?.capturedAtMs ?? "-"}`);
  }
  const canonical = new TextEncoder().encode(fields.join("\n"));
  const hashBuf = await crypto.subtle.digest("SHA-256", canonical);
  return Array.from(new Uint8Array(hashBuf), (b) => b.toString(16).padStart(2, "0")).join("");
}

async function trySignWithWebCrypto(
  payload: CitizenSosPayload
): Promise<{ senderPublicKey?: string; signature?: string; signed: boolean }> {
  if (typeof window === "undefined" || !window.crypto?.subtle) {
    return { signed: false };
  }
  try {
    let privateKey: CryptoKey;
    let publicKey: CryptoKey;
    const saved = localStorage.getItem(ECDSA_KEY_KEY);
    if (saved) {
      const parsed = JSON.parse(saved) as { priv: JsonWebKey; pub: JsonWebKey };
      privateKey = await crypto.subtle.importKey(
        "jwk",
        parsed.priv,
        { name: "ECDSA", namedCurve: "P-256" },
        true,
        ["sign"]
      );
      publicKey = await crypto.subtle.importKey(
        "jwk",
        parsed.pub,
        { name: "ECDSA", namedCurve: "P-256" },
        true,
        ["verify"]
      );
    } else {
      const pair = await crypto.subtle.generateKey(
        { name: "ECDSA", namedCurve: "P-256" },
        true,
        ["sign", "verify"]
      );
      privateKey = pair.privateKey;
      publicKey = pair.publicKey;
      const privJwk = await crypto.subtle.exportKey("jwk", privateKey);
      const pubJwk = await crypto.subtle.exportKey("jwk", publicKey);
      localStorage.setItem(ECDSA_KEY_KEY, JSON.stringify({ priv: privJwk, pub: pubJwk }));
    }

    const digestHex = await computeImmutableDigestHex(payload);
    const sigBuf = await crypto.subtle.sign(
      { name: "ECDSA", hash: "SHA-256" },
      privateKey,
      new TextEncoder().encode(digestHex)
    );
    const spkiBuf = await crypto.subtle.exportKey("spki", publicKey);
    const derSig = p1363ToDer(new Uint8Array(sigBuf));
    return {
      senderPublicKey: bytesToBase64(new Uint8Array(spkiBuf)),
      signature: bytesToBase64(derSig),
      signed: true,
    };
  } catch {
    return { signed: false };
  }
}

export function CitizenSosPortal({
  stationName,
  onSubmitted,
  advisories: propAdvisories,
}: {
  stationName?: string;
  onSubmitted?: () => void;
  advisories?: GatewayAdvisory[];
}) {
  const [fetchedAdvisories, setFetchedAdvisories] = useState<GatewayAdvisory[]>([]);
  const visibleAdvisories = propAdvisories ?? fetchedAdvisories;

  useEffect(() => {
    if (propAdvisories !== undefined) return;
    let cancelled = false;
    const loadAdv = () => {
      fetchAdvisories()
        .then((rows) => {
          if (!cancelled) setFetchedAdvisories(rows);
        })
        .catch(() => {});
    };
    loadAdv();
    const timer = window.setInterval(loadAdv, 10_000);
    return () => {
      cancelled = true;
      window.clearInterval(timer);
    };
  }, [propAdvisories]);
  const [deviceId] = useState<string>(() => getOrCreateDeviceId());
  const [category, setCategory] = useState("MEDICAL");
  const [priority, setPriority] = useState(1);
  const [content, setContent] = useState("");
  const [affectedPeople, setAffectedPeople] = useState("");
  const [includeLocation, setIncludeLocation] = useState(false);
  const [latText, setLatText] = useState("");
  const [lonText, setLonText] = useState("");
  const [accuracyM, setAccuracyM] = useState<number | null>(null);
  const [gpsStatus, setGpsStatus] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [submitBanner, setSubmitBanner] = useState<{ ok: boolean; text: string } | null>(null);
  const [submitted, setSubmitted] = useState<SavedSubmission[]>(() => {
    try {
      const raw = localStorage.getItem(SUBMITTED_KEY);
      return raw ? (JSON.parse(raw) as SavedSubmission[]) : [];
    } catch {
      return [];
    }
  });

  const webCryptoAvailable = typeof window !== "undefined" && Boolean(window.crypto?.subtle);
  const utf8Bytes = new TextEncoder().encode(content).length;

  useEffect(() => {
    try {
      localStorage.setItem(SUBMITTED_KEY, JSON.stringify(submitted.slice(0, 20)));
    } catch {
      // ignore storage limits
    }
  }, [submitted]);

  const refreshMyReceipts = useCallback(async () => {
    const ids = submitted.map((s) => s.messageId);
    if (ids.length === 0) return;
    try {
      const receipts = await fetchReceipts(ids);
      if (receipts.length === 0) return;
      const byId = new Map(receipts.map((r) => [r.messageId, r]));
      setSubmitted((prev) =>
        prev.map((item) => {
          const hit = byId.get(item.messageId);
          if (!hit) return item;
          return {
            ...item,
            deliveryState: hit.deliveryState,
            responderAckBy: hit.responderAckBy,
            responderAckNote: hit.responderAckNote,
            responderAckAtMs: hit.responderAckAtMs,
          };
        })
      );
    } catch {
      // quiet offline polling
    }
  }, [submitted]);

  useEffect(() => {
    void refreshMyReceipts();
    const timer = window.setInterval(() => void refreshMyReceipts(), 5000);
    return () => window.clearInterval(timer);
  }, [refreshMyReceipts]);

  function handleReadGps() {
    if (!navigator.geolocation) {
      setGpsStatus("Browser geolocation unavailable — enter coordinates manually if needed.");
      return;
    }
    setGpsStatus("Requesting browser GPS fix…");
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        setIncludeLocation(true);
        setLatText(pos.coords.latitude.toFixed(6));
        setLonText(pos.coords.longitude.toFixed(6));
        setAccuracyM(pos.coords.accuracy ? Math.round(pos.coords.accuracy * 10) / 10 : null);
        setGpsStatus(`GPS fix acquired (±${Math.round(pos.coords.accuracy || 0)} m)`);
      },
      () => {
        setGpsStatus("GPS blocked on HTTP LAN origin or denied — enter coordinates manually.");
      },
      { enableHighAccuracy: true, timeout: 8000 }
    );
  }

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    const cleanText = content.trim();
    if (!cleanText || utf8Bytes > 1000) return;
    setSubmitting(true);
    setSubmitBanner(null);

    try {
      const now = Date.now();
      let loc: LocationPayload | null = null;
      if (includeLocation) {
        const lat = Number(latText);
        const lon = Number(lonText);
        if (!Number.isFinite(lat) || !Number.isFinite(lon) || lat < -90 || lat > 90 || lon < -180 || lon > 180) {
          throw new Error("Enter valid latitude (-90..90) and longitude (-180..180) or turn off location.");
        }
        loc = {
          lat,
          lon,
          accuracyM,
          capturedAtMs: now,
        };
      }
      const parsedPeople = affectedPeople.trim() ? Number(affectedPeople.trim()) : null;
      if (parsedPeople !== null && (!Number.isInteger(parsedPeople) || parsedPeople < 1 || parsedPeople > 100000)) {
        throw new Error("Affected people must be a whole number from 1 to 100,000.");
      }

      const payload: CitizenSosPayload = {
        type: "MESSAGE",
        protocolVersion: 1,
        messageId: generateUuidV4(),
        originDeviceId: deviceId,
        submittedByDeviceId: deviceId,
        createdAtMs: now,
        expiresAtMs: now + 24 * 60 * 60 * 1000,
        category,
        priority,
        content: cleanText,
        location: loc,
        affectedPeople: parsedPeople,
        hopsRemaining: 8,
        replicationRemaining: 16,
      };

      const sig = await trySignWithWebCrypto(payload);
      if (sig.signed && sig.senderPublicKey && sig.signature) {
        payload.senderPublicKey = sig.senderPublicKey;
        payload.signature = sig.signature;
      }

      const ack = await submitCitizenIncident(payload);
      setSubmitted((prev) => [
        {
          messageId: payload.messageId,
          category: payload.category,
          priority: payload.priority,
          content: payload.content,
          createdAtMs: payload.createdAtMs,
          deliveryState: ack.deliveryState,
          signatureVerified: sig.signed,
          responderAckBy: ack.responderAckBy,
          responderAckNote: ack.responderAckNote,
          responderAckAtMs: ack.responderAckAtMs,
        },
        ...prev,
      ]);
      setContent("");
      setAffectedPeople("");
      setSubmitBanner({
        ok: true,
        text: `Report stored by ${stationName || "Local Gateway"} (${ack.deliveryState}). Waiting for authorized responder review.`,
      });
      onSubmitted?.();
    } catch (err) {
      setSubmitBanner({
        ok: false,
        text: err instanceof Error ? err.message : "Failed to send report to gateway.",
      });
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="workspace-grid">
      <section className="card detail-section" aria-label="Citizen emergency SOS portal">
        <div className="row-between">
          <div>
            <h2 style={{ margin: 0, fontFamily: "var(--font-display)", fontSize: "1.2rem" }}>
              Universal Browser SOS Portal (iPhone &amp; Android)
            </h2>
            <div style={{ fontSize: "0.84rem", color: "var(--text-secondary)", marginTop: 2 }}>
              Works over local Wi-Fi/hotspot without cellular internet or App Store install · Browser ID{" "}
              <span className="mono">{deviceId.slice(0, 8)}…</span>
            </div>
          </div>
          <span className={`pill ${webCryptoAvailable ? "pill-success" : "pill-neutral"}`}>
            <span className="pill-dot" />
            {webCryptoAvailable ? "WebCrypto ECDSA P-256 Ready" : "HTTP LAN Mode · Unsigned v1"}
          </span>
        </div>

        <div className="notice-banner">
          <strong>Local Gateway Wi-Fi Portal (Not BLE Mesh):</strong> Submissions travel over local Wi-Fi HTTP
          directly to this gateway laptop and do <strong>not</strong> relay over Bluetooth between phones. Over
          cleartext <code>http://&lt;private-lan-ip&gt;:8765</code>, mobile browsers restrict WebCrypto signing
          and GPS APIs, so LAN submissions automatically use the <strong>Unsigned Protocol v1 (SHA-256
          integrity)</strong> fallback and accept manual coordinates.
        </div>

        {visibleAdvisories.length > 0 && (
          <div style={{ display: "flex", flexDirection: "column", gap: 8 }} aria-label="Station safety advisories">
            <div className="meta-label">Verified Station Advisories</div>
            {visibleAdvisories.map((adv) => (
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

        <div>
          <div className="meta-label" style={{ marginBottom: 8 }}>
            1-Tap Emergency Templates
          </div>
          <div style={{ display: "flex", gap: 6, flexWrap: "wrap" }}>
            {TEMPLATES.map((tpl) => (
              <button
                key={tpl.category}
                type="button"
                className={`btn btn-sm ${category === tpl.category ? "btn-primary" : "btn-outline"}`}
                onClick={() => {
                  setCategory(tpl.category);
                  setPriority(tpl.priority);
                  setContent(tpl.text);
                }}
              >
                {tpl.label} (P{tpl.priority})
              </button>
            ))}
          </div>
        </div>

        <form onSubmit={handleSubmit} className="detail-section">
          <div style={{ display: "flex", gap: 10, flexWrap: "wrap" }}>
            <label style={{ flex: "1 1 160px", display: "flex", flexDirection: "column", gap: 4 }}>
              <span className="meta-label">Category</span>
              <select className="select" value={category} onChange={(e) => setCategory(e.target.value)}>
                {TEMPLATES.map((t) => (
                  <option key={t.category} value={t.category}>
                    {t.category}
                  </option>
                ))}
              </select>
            </label>
            <label style={{ flex: "1 1 140px", display: "flex", flexDirection: "column", gap: 4 }}>
              <span className="meta-label">Priority</span>
              <select
                className="select"
                value={priority}
                onChange={(e) => setPriority(Number(e.target.value))}
              >
                <option value={1}>P1 — Critical</option>
                <option value={2}>P2 — High</option>
                <option value={3}>P3 — Medium</option>
                <option value={4}>P4 — Low</option>
                <option value={5}>P5 — Routine</option>
              </select>
            </label>
            <label style={{ flex: "1 1 130px", display: "flex", flexDirection: "column", gap: 4 }}>
              <span className="meta-label">Affected People</span>
              <input
                className="input"
                type="number"
                min={1}
                max={100000}
                placeholder="Optional"
                value={affectedPeople}
                onChange={(e) => setAffectedPeople(e.target.value)}
              />
            </label>
          </div>

          <label style={{ display: "flex", flexDirection: "column", gap: 4 }}>
            <div className="row-between">
              <span className="meta-label">Situation Details</span>
              <span className="mono">{utf8Bytes} / 1000 bytes</span>
            </div>
            <textarea
              className="textarea"
              required
              placeholder="Describe injuries, landmark, access hazard, or immediate needs…"
              value={content}
              onChange={(e) => setContent(e.target.value)}
            />
          </label>

          <div className="coord-box">
            <div className="row-between">
              <label style={{ display: "inline-flex", alignItems: "center", gap: 8, fontSize: "0.9rem", cursor: "pointer" }}>
                <input
                  type="checkbox"
                  checked={includeLocation}
                  onChange={(e) => setIncludeLocation(e.target.checked)}
                />
                Include optional coordinates
              </label>
              <button type="button" className="btn btn-outline btn-sm" onClick={handleReadGps}>
                Read Browser GPS
              </button>
            </div>
            {gpsStatus && <div className="mono">{gpsStatus}</div>}
            {includeLocation && (
              <div style={{ display: "flex", gap: 8, flexWrap: "wrap" }}>
                <input
                  className="input"
                  type="number"
                  step="any"
                  placeholder="Latitude (e.g. 31.5497)"
                  value={latText}
                  onChange={(e) => setLatText(e.target.value)}
                  style={{ flex: "1 1 140px" }}
                />
                <input
                  className="input"
                  type="number"
                  step="any"
                  placeholder="Longitude (e.g. 74.3436)"
                  value={lonText}
                  onChange={(e) => setLonText(e.target.value)}
                  style={{ flex: "1 1 140px" }}
                />
              </div>
            )}
          </div>

          {submitBanner && (
            <div className={submitBanner.ok ? "notice-banner" : "error-banner"} role="status">
              {submitBanner.text}
            </div>
          )}

          <button
            className="btn btn-primary"
            type="submit"
            disabled={submitting || !content.trim() || utf8Bytes > 1000}
          >
            {submitting ? "Sending to Local Gateway…" : "Send Offline Emergency SOS"}
          </button>
        </form>
      </section>

      <section className="card detail-section" aria-label="Your submitted reports status">
        <div className="row-between">
          <strong style={{ fontFamily: "var(--font-display)", fontSize: "1.05rem" }}>
            Your Submitted Reports &amp; Live Confirmation ({submitted.length})
          </strong>
          <button type="button" className="btn btn-outline btn-sm" onClick={() => void refreshMyReceipts()}>
            Check Status
          </button>
        </div>

        <div className="notice-banner">
          Status stays <code>RECEIVED_BY_GATEWAY</code> until an authorized responder unit reviews and
          explicitly confirms dispatch (<code>ACKNOWLEDGED_BY_RESPONDER</code>).
        </div>

        {submitted.length === 0 ? (
          <div className="empty-state">
            Reports sent from this browser appear here so you can watch live responder confirmation without
            leaving the local network.
          </div>
        ) : (
          <div className="incident-list">
            {submitted.map((item) => {
              const acked = item.deliveryState === "ACKNOWLEDGED_BY_RESPONDER";
              return (
                <div key={item.messageId} className="incident-item" style={{ cursor: "default" }}>
                  <div className="row-between">
                    <strong>
                      {item.category} · P{item.priority}
                    </strong>
                    <span className={`pill ${acked ? "pill-success" : "pill-info"}`}>
                      <span className="pill-dot" />
                      {acked ? `Responder Confirmed (${item.responderAckBy || "Unit"})` : "At Local Gateway"}
                    </span>
                  </div>
                  <p className="content-preview">{item.content}</p>
                  {acked && item.responderAckNote && (
                    <div style={{ fontSize: "0.84rem", color: "var(--success-ink)" }}>
                      Dispatch note: {item.responderAckNote}
                    </div>
                  )}
                  <div className="row-between mono">
                    <span>ID {item.messageId.slice(0, 8)}…</span>
                    <span>{new Date(item.createdAtMs).toLocaleTimeString()}</span>
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </section>
    </div>
  );
}
