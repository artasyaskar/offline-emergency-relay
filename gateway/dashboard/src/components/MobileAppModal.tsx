import { useState } from "react";
import type { MobileDistributionInfo } from "../types";
import { QrCodeSvg } from "./QrCodeSvg";

function formatMb(bytes?: number | null): string {
  if (!bytes || bytes <= 0) return "";
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}

export function MobileAppModal({
  open,
  info,
  loading,
  error,
  onClose,
  onRetry,
  onOpenCitizenPortal,
}: {
  open: boolean;
  info: MobileDistributionInfo | null;
  loading: boolean;
  error: string | null;
  onClose: () => void;
  onRetry: () => void;
  onOpenCitizenPortal: () => void;
}) {
  const [selectedBaseUrl, setSelectedBaseUrl] = useState<string>("");
  const [copiedUrl, setCopiedUrl] = useState<string | null>(null);

  if (!open) return null;

  const browserOrigin = typeof window !== "undefined" ? window.location.origin : "http://127.0.0.1:8765";
  const lanCandidates = info?.lanUrls ?? [];
  const activeBase =
    (selectedBaseUrl && (lanCandidates.includes(selectedBaseUrl) || selectedBaseUrl === browserOrigin)
      ? selectedBaseUrl
      : lanCandidates[0] || browserOrigin
    ).replace(/\/$/, "");

  const androidQrTarget =
    info?.androidLocalApkAvailable && info.androidApkDownloadPath
      ? `${activeBase}${info.androidApkDownloadPath}`
      : info?.androidGithubReleasesUrl || "";
  const iosQrTarget = `${activeBase}${info?.iosPwaPath || "/?mode=sos"}`;

  function copyLink(value: string) {
    if (typeof navigator !== "undefined" && navigator.clipboard) {
      void navigator.clipboard.writeText(value);
      setCopiedUrl(value);
      window.setTimeout(() => setCopiedUrl((cur) => (cur === value ? null : cur)), 2000);
    }
  }

  return (
    <div
      className="modal-backdrop"
      role="dialog"
      aria-modal="true"
      aria-labelledby="mobile-app-modal-title"
      onClick={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
    >
      <div className="modal-dialog card">
        <div className="row-between" style={{ alignItems: "flex-start" }}>
          <div>
            <h2 id="mobile-app-modal-title" style={{ margin: 0, fontSize: "1.18rem" }}>
              Get AFTERNET Mobile App
            </h2>
            <p className="subtitle" style={{ marginTop: 4 }}>
              Zero cloud required on local Wi-Fi/hotspot — Android native BLE APK sideloading and instant iPhone
              Citizen PWA access.
            </p>
          </div>
          <button className="btn btn-outline btn-sm" type="button" onClick={onClose}>
            Close
          </button>
        </div>

        {lanCandidates.length > 0 && (
          <div className="notice-banner" style={{ marginTop: 12 }}>
            <div className="row-between" style={{ gap: 8 }}>
              <div>
                <strong>Phone QR Base Address:</strong>{" "}
                <span className="mono">{activeBase}</span>
                <div style={{ fontSize: "0.78rem", color: "var(--text-secondary)", marginTop: 2 }}>
                  Phones on the same Wi-Fi/hotspot can scan the QR codes below directly without internet.
                </div>
              </div>
              {lanCandidates.length > 1 && (
                <select
                  aria-label="Select station LAN address for mobile QR codes"
                  className="select"
                  value={activeBase}
                  onChange={(e) => setSelectedBaseUrl(e.target.value)}
                >
                  {lanCandidates.map((u) => (
                    <option key={u} value={u}>
                      {u}
                    </option>
                  ))}
                  {!lanCandidates.includes(browserOrigin) && (
                    <option value={browserOrigin}>{browserOrigin} (this browser)</option>
                  )}
                </select>
              )}
            </div>
          </div>
        )}

        {loading && !info ? (
          <div className="empty-state" style={{ marginTop: 14 }}>
            Checking local APK package and station LAN addresses…
          </div>
        ) : error && !info ? (
          <div className="error-banner" style={{ marginTop: 14 }}>
            <strong>Could not load mobile distribution info:</strong> {error}{" "}
            <button className="btn btn-outline btn-sm" type="button" onClick={onRetry} style={{ marginLeft: 8 }}>
              Retry
            </button>
          </div>
        ) : info ? (
          <div className="mobile-dist-grid">
            {/* Android Native BLE Card */}
            <div className="mobile-dist-card">
              <div className="row-between">
                <h3 style={{ margin: 0, fontSize: "1rem" }}>Android (Native BLE Mesh)</h3>
                <span className={`pill ${info.androidLocalApkAvailable ? "pill-success" : "pill-neutral"}`}>
                  <span className="pill-dot" />
                  {info.androidLocalApkAvailable ? "Offline APK Ready" : "GitHub Release"}
                </span>
              </div>
              <p style={{ margin: 0, fontSize: "0.84rem", color: "var(--text-secondary)" }}>
                Full store-carry-forward BLE GATT relay, hardware ECDSA P-256 signatures, Air-Gap QR, Rescue Beacon,
                and local Room persistence — works 100% without mobile data or Play Store.
              </p>

              {info.androidLocalApkAvailable && info.androidApkDownloadPath ? (
                <>
                  <div className="notice-banner" style={{ fontSize: "0.8rem" }}>
                    <div>
                      <strong>Package:</strong> <span className="mono">{info.androidApkFilename}</span> (
                      {formatMb(info.androidApkSizeBytes)})
                    </div>
                    {info.androidApkSha256 && (
                      <div style={{ marginTop: 4, wordBreak: "break-all" }}>
                        <strong>SHA-256:</strong>{" "}
                        <span className="mono" style={{ fontSize: "0.72rem" }}>
                          {info.androidApkSha256}
                        </span>
                      </div>
                    )}
                  </div>
                  <div style={{ display: "flex", justifyContent: "center", padding: "4px 0" }}>
                    <QrCodeSvg value={androidQrTarget} label="QR code to download signed AFTERNET Android APK" sizePx={164} />
                  </div>
                  <div style={{ display: "flex", gap: 8, flexWrap: "wrap" }}>
                    <a
                      className="btn btn-primary btn-sm"
                      href={info.androidApkDownloadPath}
                      download={info.androidApkFilename || "afternet-release.apk"}
                    >
                      Download Android APK
                    </a>
                    <button
                      className="btn btn-outline btn-sm"
                      type="button"
                      onClick={() => copyLink(androidQrTarget)}
                    >
                      {copiedUrl === androidQrTarget ? "Copied APK URL" : "Copy APK Link"}
                    </button>
                    <a
                      className="btn btn-outline btn-sm"
                      href={info.androidGithubReleasesUrl}
                      target="_blank"
                      rel="noreferrer"
                    >
                      GitHub Releases
                    </a>
                  </div>
                  <p style={{ margin: 0, fontSize: "0.76rem", color: "var(--text-secondary)" }}>
                    Fresh phones install directly. If an older debug build of{" "}
                    <span className="mono">com.afternet</span> is already installed, uninstall it first before
                    installing the signed release APK.
                  </p>
                </>
              ) : (
                <>
                  <div className="notice-banner" style={{ fontSize: "0.8rem" }}>
                    No signed APK is currently staged locally on this laptop. Download from GitHub Releases or stage a
                    locally built APK at <span className="mono">gateway/backend/downloads/afternet-release.apk</span>{" "}
                    (via <span className="mono">scripts\build-signed-release.ps1</span>) to enable 100% offline Wi-Fi
                    sideloading.
                  </div>
                  <div style={{ display: "flex", justifyContent: "center", padding: "4px 0" }}>
                    <QrCodeSvg
                      value={info.androidGithubReleasesUrl}
                      label="QR code to AFTERNET GitHub Releases"
                      sizePx={164}
                    />
                  </div>
                  <div style={{ display: "flex", gap: 8, flexWrap: "wrap" }}>
                    <a
                      className="btn btn-primary btn-sm"
                      href={info.androidGithubReleasesUrl}
                      target="_blank"
                      rel="noreferrer"
                    >
                      Download Signed APK (GitHub Releases)
                    </a>
                    <button
                      className="btn btn-outline btn-sm"
                      type="button"
                      onClick={() => copyLink(info.androidGithubReleasesUrl)}
                    >
                      {copiedUrl === info.androidGithubReleasesUrl ? "Copied Releases URL" : "Copy Releases URL"}
                    </button>
                  </div>
                </>
              )}
            </div>

            {/* iPhone / iOS Zero-Install PWA Card */}
            <div className="mobile-dist-card">
              <div className="row-between">
                <h3 style={{ margin: 0, fontSize: "1rem" }}>iPhone / iOS (Offline Citizen PWA)</h3>
                <span className="pill pill-info">
                  <span className="pill-dot" />
                  Zero App Store Install
                </span>
              </div>
              <p style={{ margin: 0, fontSize: "0.84rem", color: "var(--text-secondary)" }}>
                Apple restricts direct website <span className="mono">.ipa</span> downloads on standard iPhones. Open
                AFTERNET&apos;s Service-Worker Citizen SOS Portal directly in Safari over local Wi-Fi — includes an
                offline <span className="mono">localStorage</span> outbox and scannable{" "}
                <span className="mono">AFTERNET:V1:</span> air-gap QR codes.
              </p>

              <div className="notice-banner" style={{ fontSize: "0.8rem" }}>
                <strong>Safari 2-step home screen install:</strong>
                <ol style={{ margin: "4px 0 0 18px", padding: 0 }}>
                  <li>
                    Scan the QR code below on iPhone (or visit <span className="mono">{iosQrTarget}</span>).
                  </li>
                  <li>
                    Tap Safari <strong>Share</strong> → <strong>Add to Home Screen</strong>.
                  </li>
                </ol>
              </div>

              <div style={{ display: "flex", justifyContent: "center", padding: "4px 0" }}>
                <QrCodeSvg value={iosQrTarget} label="QR code to open iPhone Citizen SOS PWA" sizePx={164} />
              </div>

              <div style={{ display: "flex", gap: 8, flexWrap: "wrap" }}>
                <button
                  className="btn btn-primary btn-sm"
                  type="button"
                  onClick={() => {
                    onOpenCitizenPortal();
                    onClose();
                  }}
                >
                  Open iPhone / Citizen SOS App
                </button>
                <button className="btn btn-outline btn-sm" type="button" onClick={() => copyLink(iosQrTarget)}>
                  {copiedUrl === iosQrTarget ? "Copied PWA URL" : "Copy iPhone URL"}
                </button>
              </div>

              <p style={{ margin: 0, fontSize: "0.76rem", color: "var(--text-secondary)" }}>
                Developers with macOS + Xcode can build native CoreBluetooth iOS from{" "}
                <span className="mono">{info.iosNativeSourcePath}</span> (matched to{" "}
                <span className="mono">protocol-test-vectors-v1.json</span>).
              </p>
            </div>
          </div>
        ) : null}
      </div>
    </div>
  );
}
