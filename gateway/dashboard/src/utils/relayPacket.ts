import type { CitizenSosPayload } from "../types";

export const MESSAGE_PREFIX = "AFTERNET:V1:";

function encodeBase64UrlNoPad(bytes: Uint8Array): string {
  let binary = "";
  const chunkSize = 0x8000;
  for (let i = 0; i < bytes.length; i += chunkSize) {
    const slice = bytes.subarray(i, Math.min(bytes.length, i + chunkSize));
    binary += String.fromCharCode(...slice);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function adler32(bytes: Uint8Array): number {
  let s1 = 1;
  let s2 = 0;
  const MOD = 65521;
  for (let i = 0; i < bytes.length; i++) {
    s1 = (s1 + bytes[i]) % MOD;
    s2 = (s2 + s1) % MOD;
  }
  return ((s2 << 16) | s1) >>> 0;
}

/**
 * Wraps UTF-8 JSON bytes in a standard RFC 1950 zlib stored-block stream so both Python `zlib.decompressobj`
 * and Kotlin `java.util.zip.Inflater` decode browser-generated `AFTERNET:V1:` QR codes with zero dependencies.
 */
export function encodeMessagePacketTs(payload: CitizenSosPayload): string {
  const clean: Record<string, unknown> = {
    type: "MESSAGE",
    protocolVersion: payload.protocolVersion ?? 1,
    messageId: payload.messageId,
    originDeviceId: payload.originDeviceId,
    createdAtMs: payload.createdAtMs,
    expiresAtMs: payload.expiresAtMs,
    category: payload.category,
    priority: payload.priority,
    content: payload.content,
    hopsRemaining: payload.hopsRemaining,
    replicationRemaining: payload.replicationRemaining,
  };
  if (payload.location) clean.location = payload.location;
  if (payload.affectedPeople != null) clean.affectedPeople = payload.affectedPeople;
  if (payload.senderPublicKey && payload.signature) {
    clean.senderPublicKey = payload.senderPublicKey;
    clean.signature = payload.signature;
  }

  const raw = new TextEncoder().encode(JSON.stringify(clean));
  const maxBlock = 65535;
  const blockCount = Math.max(1, Math.ceil(raw.length / maxBlock));
  const outLen = 2 + blockCount * 5 + raw.length + 4;
  const out = new Uint8Array(outLen);

  // RFC 1950 CMF=0x78 (Deflate, 32K window), FLG=0x01 (no dict, FCHECK valid: 0x7801 % 31 == 0)
  let pos = 0;
  out[pos++] = 0x78;
  out[pos++] = 0x01;

  for (let b = 0; b < blockCount; b++) {
    const start = b * maxBlock;
    const end = Math.min(raw.length, start + maxBlock);
    const len = end - start;
    const nlen = ~len & 0xffff;
    const isFinal = b === blockCount - 1 ? 1 : 0;
    out[pos++] = isFinal;
    out[pos++] = len & 0xff;
    out[pos++] = (len >>> 8) & 0xff;
    out[pos++] = nlen & 0xff;
    out[pos++] = (nlen >>> 8) & 0xff;
    out.set(raw.subarray(start, end), pos);
    pos += len;
  }

  const checksum = adler32(raw);
  out[pos++] = (checksum >>> 24) & 0xff;
  out[pos++] = (checksum >>> 16) & 0xff;
  out[pos++] = (checksum >>> 8) & 0xff;
  out[pos++] = checksum & 0xff;

  return MESSAGE_PREFIX + encodeBase64UrlNoPad(out.subarray(0, pos));
}
