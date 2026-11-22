import { useMemo } from "react";
import { encodeQrMatrix } from "../utils/qrMatrix";

export function QrCodeSvg({
  value,
  label,
  sizePx = 196,
}: {
  value: string;
  label: string;
  sizePx?: number;
}) {
  const result = useMemo(() => {
    try {
      return { matrix: encodeQrMatrix(value), error: null as string | null };
    } catch (err) {
      return { matrix: null, error: err instanceof Error ? err.message : "Too large for QR" };
    }
  }, [value]);

  if (result.error || !result.matrix) {
    return (
      <div className="notice-banner" style={{ fontSize: "0.8rem" }}>
        QR preview unavailable ({result.error}). Use the copyable relay string instead.
      </div>
    );
  }

  const { matrix } = result;
  const quiet = 4;
  const total = matrix.size + quiet * 2;
  const paths: string[] = [];
  for (let y = 0; y < matrix.size; y++) {
    for (let x = 0; x < matrix.size; x++) {
      if (matrix.modules[y * matrix.size + x]) {
        paths.push(`M${x + quiet},${y + quiet}h1v1h-1z`);
      }
    }
  }

  return (
    <div style={{ display: "inline-flex", flexDirection: "column", alignItems: "center", gap: 6 }}>
      <svg
        width={sizePx}
        height={sizePx}
        viewBox={`0 0 ${total} ${total}`}
        role="img"
        aria-label={label}
        style={{ background: "#ffffff", borderRadius: 10, border: "1px solid var(--border)" }}
        shapeRendering="crispEdges"
      >
        <rect x="0" y="0" width={total} height={total} fill="#ffffff" />
        <path d={paths.join("")} fill="#0d1b2a" />
      </svg>
      <span className="mono" style={{ fontSize: "0.72rem", color: "var(--text-secondary)" }}>
        QR v{matrix.version} ({matrix.size}×{matrix.size}) · Zero Internet
      </span>
    </div>
  );
}
