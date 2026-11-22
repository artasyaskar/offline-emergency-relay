import type { Incident, IncidentCluster } from "../types";

interface Props {
  incidents: Incident[];
  selectedId: string | null;
  onSelect: (messageId: string) => void;
  clusters?: IncidentCluster[];
}

function pinColor(priority: number): string {
  if (priority === 1) return "#d9485f";
  if (priority === 2) return "#d99a32";
  return "#087f78";
}

function formatScaleLabel(meters: number): string {
  return meters >= 1000 ? `${(meters / 1000).toFixed(meters % 1000 === 0 ? 0 : 1)} km` : `${meters} m`;
}

/**
 * Pure offline SVG spatial plot computed strictly from real GPS coordinates attached to received incidents.
 * Zero internet tiles, zero external CDNs, and zero fabricated coordinates or markers.
 */
export function TacticalMapPanel({ incidents, selectedId, onSelect, clusters = [] }: Props) {
  const geoIncidents = incidents.filter(
    (item): item is Incident & { location: NonNullable<Incident["location"]> } => Boolean(item.location)
  );
  const hotspots = clusters.filter((c) => c.incidentCount >= 2);

  if (geoIncidents.length === 0) {
    return (
      <section className="card" aria-label="Offline tactical coordinate plot">
        <div className="row-between" style={{ marginBottom: 8 }}>
          <strong style={{ fontFamily: "var(--font-display)", fontSize: "1.02rem" }}>
            Offline Incident Coordinate Plot (Zero Internet Tiles)
          </strong>
          <span className="pill pill-neutral">
            <span className="pill-dot" />0 geo-tagged reports
          </span>
        </div>
        <div className="coord-box">
          <div className="meta-value" style={{ color: "var(--text-secondary)" }}>
            No geo-tagged incidents received yet — offline spatial plotting activates automatically when an
            incoming SOS includes optional GPS coordinates.
          </div>
        </div>
      </section>
    );
  }

  const width = 640;
  const height = 220;
  const padX = 44;
  const padY = 28;
  const plotW = width - padX * 2;
  const plotH = height - padY * 2;

  const lats = geoIncidents.map((i) => i.location.lat);
  const lons = geoIncidents.map((i) => i.location.lon);
  const minLat = Math.min(...lats);
  const maxLat = Math.max(...lats);
  const minLon = Math.min(...lons);
  const maxLon = Math.max(...lons);

  const midLat = (minLat + maxLat) / 2;
  const midLon = (minLon + maxLon) / 2;
  const mPerLat = 111_320;
  const mPerLon = 111_320 * Math.max(0.2, Math.cos((midLat * Math.PI) / 180));

  const spanLonM = Math.max(360, (maxLon - minLon) * mPerLon * 1.35);
  const spanLatM = Math.max(220, (maxLat - minLat) * mPerLat * 1.35);
  const pxPerMeter = Math.min(plotW / spanLonM, plotH / spanLatM);

  const cx = width / 2;
  const cy = height / 2;

  const project = (lat: number, lon: number) => ({
    x: cx + (lon - midLon) * mPerLon * pxPerMeter,
    y: cy - (lat - midLat) * mPerLat * pxPerMeter,
  });

  // Pick a clean metric scale bar between 48px and 130px wide
  const scaleSteps = [50, 100, 200, 500, 1000, 2000, 5000, 10000];
  let scaleM = scaleSteps[0];
  for (const candidate of scaleSteps) {
    const px = candidate * pxPerMeter;
    if (px <= 130) scaleM = candidate;
  }
  const scalePx = Math.max(24, Math.min(140, scaleM * pxPerMeter));

  return (
    <section className="card" aria-label="Offline tactical coordinate plot">
      <div className="row-between" style={{ marginBottom: 10 }}>
        <div>
          <strong style={{ fontFamily: "var(--font-display)", fontSize: "1.02rem" }}>
            Offline Incident Coordinate Plot (SVG · Zero Internet Tiles)
          </strong>
          <div style={{ fontSize: "0.8rem", color: "var(--text-secondary)" }}>
            Relative Haversine metric projection around center {midLat.toFixed(4)}, {midLon.toFixed(4)} · Click any pin to inspect
          </div>
        </div>
        <div style={{ display: "flex", gap: 6, flexWrap: "wrap" }}>
          <span className="pill pill-critical">
            <span className="pill-dot" />
            P1
          </span>
          <span className="pill pill-warning">
            <span className="pill-dot" />
            P2
          </span>
          <span className="pill pill-info">
            <span className="pill-dot" />
            P3–P5
          </span>
          <span className="pill pill-success">
            <span className="pill-dot" />
            {geoIncidents.length} plotted
          </span>
        </div>
      </div>

      <svg
        viewBox={`0 0 ${width} ${height}`}
        className="tactical-svg"
        role="img"
        aria-label={`Relative coordinate plot showing ${geoIncidents.length} geo-tagged incident(s)`}
      >
        <defs>
          <pattern id="afternetGrid" width="32" height="32" patternUnits="userSpaceOnUse">
            <path d="M 32 0 L 0 0 0 32" fill="none" stroke="rgba(116,211,195,0.14)" strokeWidth="1" />
          </pattern>
        </defs>
        <rect x="0" y="0" width={width} height={height} rx="12" fill="#0d1b2a" />
        <rect x="0" y="0" width={width} height={height} rx="12" fill="url(#afternetGrid)" />

        {/* Crosshair through origin */}
        <line x1={cx} y1={12} x2={cx} y2={height - 12} stroke="rgba(116,211,195,0.12)" strokeDasharray="4 4" />
        <line x1={12} y1={cy} x2={width - 12} y2={cy} stroke="rgba(116,211,195,0.12)" strokeDasharray="4 4" />

        {/* Multi-incident Haversine hotspot zones */}
        {hotspots.map((cluster, idx) => {
          const { x, y } = project(cluster.centerLat, cluster.centerLon);
          const rPx = Math.max(22, Math.min(72, Math.max(80, cluster.radiusMeters) * pxPerMeter));
          const zoneColor = cluster.highestPriority === 1 ? "#d9485f" : "#d99a32";
          return (
            <g key={cluster.clusterId}>
              <circle
                cx={x}
                cy={y}
                r={rPx}
                fill={zoneColor}
                fillOpacity={0.08}
                stroke={zoneColor}
                strokeOpacity={0.55}
                strokeWidth={1.5}
                strokeDasharray="5 4"
              />
              <text
                x={x}
                y={Math.max(14, y - rPx - 4)}
                textAnchor="middle"
                fill="#fbd99a"
                fontSize="9.5"
                fontWeight="700"
                fontFamily="var(--font-mono)"
              >
                {`Hotspot #${idx + 1} (${cluster.incidentCount})`}
              </text>
            </g>
          );
        })}

        {/* Compass indicator */}
        <g transform={`translate(${width - 28}, 24)`}>
          <circle r="13" fill="rgba(19,38,58,0.85)" stroke="rgba(116,211,195,0.4)" />
          <text
            x="0"
            y="4"
            textAnchor="middle"
            fill="#74d3c3"
            fontSize="11"
            fontWeight="700"
            fontFamily="var(--font-mono)"
          >
            N
          </text>
        </g>

        {/* Scale bar */}
        <g transform={`translate(16, ${height - 16})`}>
          <line x1="0" y1="0" x2={scalePx} y2="0" stroke="#74d3c3" strokeWidth="2" />
          <line x1="0" y1="-4" x2="0" y2="4" stroke="#74d3c3" strokeWidth="2" />
          <line x1={scalePx} y1="-4" x2={scalePx} y2="4" stroke="#74d3c3" strokeWidth="2" />
          <text
            x={scalePx + 8}
            y="4"
            fill="#b5c7d8"
            fontSize="10"
            fontFamily="var(--font-mono)"
          >
            {formatScaleLabel(scaleM)}
          </text>
        </g>

        {/* Geo-tagged pins */}
        {geoIncidents.map((item) => {
          const { x, y } = project(item.location.lat, item.location.lon);
          const selected = item.messageId === selectedId;
          const acked = item.deliveryState === "ACKNOWLEDGED_BY_RESPONDER";
          const color = pinColor(item.priority);
          const accPx =
            item.location.accuracyM != null
              ? Math.max(8, Math.min(44, item.location.accuracyM * pxPerMeter))
              : 14;
          return (
            <g
              key={item.messageId}
              className="tactical-pin"
              onClick={() => onSelect(item.messageId)}
              role="button"
              tabIndex={0}
              aria-label={`${item.category} P${item.priority} at ${item.location.lat.toFixed(4)}, ${item.location.lon.toFixed(4)}`}
              onKeyDown={(e) => {
                if (e.key === "Enter" || e.key === " ") {
                  e.preventDefault();
                  onSelect(item.messageId);
                }
              }}
            >
              <circle
                cx={x}
                cy={y}
                r={accPx}
                fill={color}
                fillOpacity={selected ? 0.2 : 0.1}
                stroke={color}
                strokeOpacity={0.45}
                strokeDasharray="3 3"
              />
              {acked && (
                <circle cx={x} cy={y} r={13} fill="none" stroke="#5ed4a8" strokeWidth="2" />
              )}
              {selected && (
                <circle cx={x} cy={y} r={17} fill="none" stroke="#ffffff" strokeWidth="1.5" strokeDasharray="4 2" />
              )}
              <circle cx={x} cy={y} r={selected ? 8 : 6.5} fill={color} stroke="#ffffff" strokeWidth="1.5" />
              <text
                x={x + 11}
                y={y + 4}
                fill="#edf3f2"
                fontSize="10.5"
                fontWeight={selected ? "700" : "500"}
                fontFamily="var(--font-mono)"
              >
                {item.category.slice(0, 4)} P{item.priority}
              </text>
            </g>
          );
        })}
      </svg>

      {hotspots.length > 0 && (
        <div style={{ display: "flex", gap: 8, flexWrap: "wrap", marginTop: 10 }}>
          {hotspots.map((cluster, idx) => (
            <button
              key={cluster.clusterId}
              type="button"
              className="btn btn-outline btn-sm"
              onClick={() => {
                if (cluster.messageIds.length > 0) onSelect(cluster.messageIds[0]);
              }}
            >
              Hotspot #{idx + 1} · {cluster.incidentCount} reports ({cluster.unacknowledgedCount} unacked) ·{" "}
              {cluster.totalAffectedPeople > 0 ? `${cluster.totalAffectedPeople} affected · ` : ""}P{cluster.highestPriority}
            </button>
          ))}
        </div>
      )}
    </section>
  );
}
