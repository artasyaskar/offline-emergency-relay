import { useState } from "react";
import type { LocationPayload } from "../types";

function formatTs(ms: number): string {
  return new Date(ms).toLocaleString();
}

export function CoordinatePanel({ location }: { location?: LocationPayload | null }) {
  const [copied, setCopied] = useState(false);

  if (!location) {
    return (
      <div className="coord-box">
        <div className="meta-label">Location Coordinates</div>
        <div className="meta-value">
          No coordinates were attached to this report (location sharing is optional on AFTERNET).
        </div>
      </div>
    );
  }

  const coordsText = `${location.lat.toFixed(6)}, ${location.lon.toFixed(6)}`;

  async function handleCopy() {
    try {
      await navigator.clipboard?.writeText(coordsText);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 2000);
    } catch {
      // Clipboard API unavailable in restricted contexts
    }
  }

  return (
    <div className="coord-box">
      <div className="row-between">
        <span className="meta-label">Reported Coordinates (Offline Fallback)</span>
        <div style={{ display: "flex", gap: 8, alignItems: "center", flexWrap: "wrap" }}>
          <button type="button" className="btn btn-outline btn-sm" onClick={() => void handleCopy()}>
            {copied ? "Copied Coordinates" : "Copy Lat/Lon"}
          </button>
          <span className="pill pill-neutral">
            <span className="pill-dot" />
            Offline map tiles unavailable
          </span>
        </div>
      </div>
      <div className="coord-grid-visual" aria-label="Offline coordinate readout">
        <div>
          <div>
            LAT {location.lat.toFixed(5)} · LON {location.lon.toFixed(5)}
          </div>
          <div style={{ fontSize: "0.75rem", color: "#b5c7d8", marginTop: 4 }}>
            {location.accuracyM != null ? `Accuracy ±${Math.round(location.accuracyM)} m` : "Accuracy unknown"}
            {location.capturedAtMs != null ? ` · Captured ${formatTs(location.capturedAtMs)}` : ""}
          </div>
        </div>
      </div>
      <div style={{ fontSize: "0.82rem", color: "var(--text-secondary)" }}>
        Map tiles are intentionally disabled so this dashboard operates without internet access. Use the
        exact coordinates above with offline responder maps or GPS navigation.
      </div>
    </div>
  );
}
