/**
 * Pure TypeScript ISO/IEC 18004 QR Code matrix generator (Byte mode, ECC Level L, Versions 1..20).
 * Zero third-party runtime dependencies — keeps the offline gateway dashboard lightweight & self-contained.
 */

export interface QrMatrix {
  version: number;
  size: number;
  modules: boolean[];
}

interface EcSpec {
  totalData: number;
  ecPerBlock: number;
  g1Blocks: number;
  g1Data: number;
  g2Blocks: number;
  g2Data: number;
}

const LEVEL_L_SPECS: EcSpec[] = [
  { totalData: 19, ecPerBlock: 7, g1Blocks: 1, g1Data: 19, g2Blocks: 0, g2Data: 0 },
  { totalData: 34, ecPerBlock: 10, g1Blocks: 1, g1Data: 34, g2Blocks: 0, g2Data: 0 },
  { totalData: 55, ecPerBlock: 15, g1Blocks: 1, g1Data: 55, g2Blocks: 0, g2Data: 0 },
  { totalData: 80, ecPerBlock: 20, g1Blocks: 1, g1Data: 80, g2Blocks: 0, g2Data: 0 },
  { totalData: 108, ecPerBlock: 26, g1Blocks: 1, g1Data: 108, g2Blocks: 0, g2Data: 0 },
  { totalData: 136, ecPerBlock: 18, g1Blocks: 2, g1Data: 68, g2Blocks: 0, g2Data: 0 },
  { totalData: 156, ecPerBlock: 20, g1Blocks: 2, g1Data: 78, g2Blocks: 0, g2Data: 0 },
  { totalData: 194, ecPerBlock: 24, g1Blocks: 2, g1Data: 97, g2Blocks: 0, g2Data: 0 },
  { totalData: 232, ecPerBlock: 30, g1Blocks: 2, g1Data: 116, g2Blocks: 0, g2Data: 0 },
  { totalData: 274, ecPerBlock: 18, g1Blocks: 2, g1Data: 68, g2Blocks: 2, g2Data: 69 },
  { totalData: 324, ecPerBlock: 20, g1Blocks: 4, g1Data: 81, g2Blocks: 0, g2Data: 0 },
  { totalData: 370, ecPerBlock: 24, g1Blocks: 2, g1Data: 92, g2Blocks: 2, g2Data: 93 },
  { totalData: 428, ecPerBlock: 26, g1Blocks: 4, g1Data: 107, g2Blocks: 0, g2Data: 0 },
  { totalData: 461, ecPerBlock: 30, g1Blocks: 3, g1Data: 115, g2Blocks: 1, g2Data: 116 },
  { totalData: 523, ecPerBlock: 22, g1Blocks: 5, g1Data: 87, g2Blocks: 1, g2Data: 88 },
  { totalData: 589, ecPerBlock: 24, g1Blocks: 5, g1Data: 98, g2Blocks: 1, g2Data: 99 },
  { totalData: 647, ecPerBlock: 28, g1Blocks: 1, g1Data: 107, g2Blocks: 5, g2Data: 108 },
  { totalData: 721, ecPerBlock: 30, g1Blocks: 5, g1Data: 120, g2Blocks: 1, g2Data: 121 },
  { totalData: 795, ecPerBlock: 28, g1Blocks: 3, g1Data: 113, g2Blocks: 4, g2Data: 114 },
  { totalData: 861, ecPerBlock: 28, g1Blocks: 3, g1Data: 107, g2Blocks: 5, g2Data: 108 },
];

const ALIGNMENT_POSITIONS: number[][] = [
  [],
  [6, 18],
  [6, 22],
  [6, 26],
  [6, 30],
  [6, 34],
  [6, 22, 38],
  [6, 24, 42],
  [6, 26, 46],
  [6, 28, 50],
  [6, 30, 54],
  [6, 32, 58],
  [6, 34, 62],
  [6, 26, 46, 66],
  [6, 26, 48, 70],
  [6, 26, 50, 74],
  [6, 30, 54, 78],
  [6, 30, 56, 82],
  [6, 30, 58, 86],
  [6, 34, 62, 90],
];

const GF_EXP = new Uint8Array(512);
const GF_LOG = new Uint8Array(256);
(() => {
  let x = 1;
  for (let i = 0; i < 255; i++) {
    GF_EXP[i] = x;
    GF_EXP[i + 255] = x;
    GF_LOG[x] = i;
    x <<= 1;
    if (x & 0x100) x ^= 0x11d;
  }
})();

function gfMul(a: number, b: number): number {
  if (a === 0 || b === 0) return 0;
  return GF_EXP[GF_LOG[a] + GF_LOG[b]];
}

function chooseVersion(byteLen: number): number {
  for (let v = 1; v <= LEVEL_L_SPECS.length; v++) {
    const headerBits = v <= 9 ? 12 : 20;
    const capBytes = Math.floor((LEVEL_L_SPECS[v - 1].totalData * 8 - headerBits) / 8);
    if (byteLen <= capBytes) return v;
  }
  throw new Error(`QR payload exceeds 858 byte capacity (${byteLen} bytes)`);
}

function buildDataCodewords(payload: Uint8Array, version: number, totalData: number): Uint8Array {
  const bits: number[] = [];
  const pushBits = (val: number, len: number) => {
    for (let i = len - 1; i >= 0; i--) bits.push((val >>> i) & 1);
  };
  pushBits(0b0100, 4);
  pushBits(payload.length, version <= 9 ? 8 : 16);
  for (let i = 0; i < payload.length; i++) pushBits(payload[i], 8);
  const capBits = totalData * 8;
  pushBits(0, Math.min(4, capBits - bits.length));
  while (bits.length % 8 !== 0) bits.push(0);

  const out = new Uint8Array(totalData);
  let idx = 0;
  for (let i = 0; i < bits.length; i += 8) {
    let b = 0;
    for (let k = 0; k < 8; k++) b = (b << 1) | bits[i + k];
    out[idx++] = b;
  }
  let padIdx = 0;
  while (idx < totalData) {
    out[idx++] = padIdx % 2 === 0 ? 0xec : 0x11;
    padIdx++;
  }
  return out;
}

function rsComputeEc(data: Uint8Array, ecLen: number): Uint8Array {
  let poly = [1];
  for (let i = 0; i < ecLen; i++) {
    const next = new Array<number>(poly.length + 1).fill(0);
    const factor = GF_EXP[i];
    for (let j = 0; j < poly.length; j++) {
      next[j] ^= poly[j];
      next[j + 1] ^= gfMul(poly[j], factor);
    }
    poly = next;
  }
  const work = new Array<number>(data.length + ecLen).fill(0);
  for (let i = 0; i < data.length; i++) work[i] = data[i];
  for (let i = 0; i < data.length; i++) {
    const coef = work[i];
    if (coef !== 0) {
      for (let j = 0; j < poly.length; j++) {
        work[i + j] ^= gfMul(poly[j], coef);
      }
    }
  }
  return Uint8Array.from(work.slice(data.length));
}

function interleave(data: Uint8Array, spec: EcSpec): Uint8Array {
  const dataBlocks: Uint8Array[] = [];
  const ecBlocks: Uint8Array[] = [];
  let off = 0;
  for (let i = 0; i < spec.g1Blocks; i++) {
    const sl = data.slice(off, off + spec.g1Data);
    off += spec.g1Data;
    dataBlocks.push(sl);
    ecBlocks.push(rsComputeEc(sl, spec.ecPerBlock));
  }
  for (let i = 0; i < spec.g2Blocks; i++) {
    const sl = data.slice(off, off + spec.g2Data);
    off += spec.g2Data;
    dataBlocks.push(sl);
    ecBlocks.push(rsComputeEc(sl, spec.ecPerBlock));
  }
  const maxD = Math.max(spec.g1Data, spec.g2Blocks > 0 ? spec.g2Data : 0);
  const out = new Uint8Array(data.length + (spec.g1Blocks + spec.g2Blocks) * spec.ecPerBlock);
  let k = 0;
  for (let c = 0; c < maxD; c++) {
    for (const b of dataBlocks) if (c < b.length) out[k++] = b[c];
  }
  for (let c = 0; c < spec.ecPerBlock; c++) {
    for (const b of ecBlocks) out[k++] = b[c];
  }
  return out;
}

function setFn(mods: boolean[], fn: boolean[], size: number, x: number, y: number, dark: boolean) {
  if (x >= 0 && x < size && y >= 0 && y < size) {
    const idx = y * size + x;
    mods[idx] = dark;
    fn[idx] = true;
  }
}

function maskCond(mask: number, x: number, y: number): boolean {
  switch (mask) {
    case 0: return ((x + y) & 1) === 0;
    case 1: return (y & 1) === 0;
    case 2: return x % 3 === 0;
    case 3: return (x + y) % 3 === 0;
    case 4: return ((Math.floor(y / 2) + Math.floor(x / 3)) & 1) === 0;
    case 5: return ((x * y) % 2) + ((x * y) % 3) === 0;
    case 6: return ((((x * y) % 2) + ((x * y) % 3)) & 1) === 0;
    case 7: return ((((x + y) % 2) + ((x * y) % 3)) & 1) === 0;
    default: return false;
  }
}

function formatBitsL(mask: number): number {
  const data = (0b01 << 3) | mask;
  let rem = data << 10;
  for (let bit = 14; bit >= 10; bit--) {
    if ((rem >>> bit) & 1) rem ^= 0x537 << (bit - 10);
  }
  return ((data << 10) | rem) ^ 0x5412;
}

function versionBits(version: number): number {
  let rem = version << 12;
  for (let bit = 17; bit >= 12; bit--) {
    if ((rem >>> bit) & 1) rem ^= 0x1f25 << (bit - 12);
  }
  return (version << 12) | rem;
}

function evaluatePenalty(mods: boolean[], size: number): number {
  let penalty = 0;
  for (let y = 0; y < size; y++) {
    let cur = mods[y * size];
    let run = 1;
    for (let x = 1; x < size; x++) {
      if (mods[y * size + x] === cur) {
        run++;
        if (run === 5) penalty += 3;
        else if (run > 5) penalty += 1;
      } else {
        cur = mods[y * size + x];
        run = 1;
      }
    }
  }
  for (let x = 0; x < size; x++) {
    let cur = mods[x];
    let run = 1;
    for (let y = 1; y < size; y++) {
      if (mods[y * size + x] === cur) {
        run++;
        if (run === 5) penalty += 3;
        else if (run > 5) penalty += 1;
      } else {
        cur = mods[y * size + x];
        run = 1;
      }
    }
  }
  for (let y = 0; y < size - 1; y++) {
    for (let x = 0; x < size - 1; x++) {
      const c = mods[y * size + x];
      if (c === mods[y * size + x + 1] && c === mods[(y + 1) * size + x] && c === mods[(y + 1) * size + x + 1]) {
        penalty += 3;
      }
    }
  }
  let dark = 0;
  for (const m of mods) if (m) dark++;
  penalty += Math.floor((Math.abs(dark * 20 - mods.length * 10)) / mods.length) * 10;
  return penalty;
}

export function encodeQrMatrix(text: string): QrMatrix {
  const payload = new TextEncoder().encode(text);
  if (payload.length === 0) throw new Error("Empty QR payload");
  const version = chooseVersion(payload.length);
  const spec = LEVEL_L_SPECS[version - 1];
  const codewords = interleave(buildDataCodewords(payload, version, spec.totalData), spec);
  const size = version * 4 + 17;
  const mods = new Array<boolean>(size * size).fill(false);
  const fn = new Array<boolean>(size * size).fill(false);

  const placeFinder = (ox: number, oy: number) => {
    for (let dy = -1; dy <= 7; dy++) {
      for (let dx = -1; dx <= 7; dx++) {
        const x = ox + dx;
        const y = oy + dy;
        if (x < 0 || x >= size || y < 0 || y >= size) continue;
        const onF = dx >= 0 && dx <= 6 && dy >= 0 && dy <= 6;
        const dark = onF && (dx === 0 || dx === 6 || dy === 0 || dy === 6 || (dx >= 2 && dx <= 4 && dy >= 2 && dy <= 4));
        setFn(mods, fn, size, x, y, dark);
      }
    }
  };
  placeFinder(0, 0);
  placeFinder(size - 7, 0);
  placeFinder(0, size - 7);

  for (const r of ALIGNMENT_POSITIONS[version - 1]) {
    for (const c of ALIGNMENT_POSITIONS[version - 1]) {
      if ((c <= 8 && r <= 8) || (c >= size - 9 && r <= 8) || (c <= 8 && r >= size - 9)) continue;
      for (let dy = -2; dy <= 2; dy++) {
        for (let dx = -2; dx <= 2; dx++) {
          setFn(mods, fn, size, c + dx, r + dy, Math.max(Math.abs(dx), Math.abs(dy)) !== 1);
        }
      }
    }
  }

  for (let i = 8; i < size - 8; i++) {
    setFn(mods, fn, size, i, 6, (i & 1) === 0);
    setFn(mods, fn, size, 6, i, (i & 1) === 0);
  }
  setFn(mods, fn, size, 8, size - 8, true);

  for (let i = 0; i <= 8; i++) {
    if (i !== 6) {
      setFn(mods, fn, size, 8, i, false);
      setFn(mods, fn, size, i, 8, false);
    }
  }
  for (let i = 0; i <= 7; i++) setFn(mods, fn, size, size - 1 - i, 8, false);
  for (let i = 0; i <= 6; i++) setFn(mods, fn, size, 8, size - 1 - i, false);
  if (version >= 7) {
    for (let i = 0; i < 6; i++) {
      for (let j = 0; j < 3; j++) {
        setFn(mods, fn, size, size - 11 + j, i, false);
        setFn(mods, fn, size, i, size - 11 + j, false);
      }
    }
  }

  let bitIdx = 0;
  const totalBits = codewords.length * 8;
  let upward = true;
  for (let x = size - 1; x > 0; x -= 2) {
    if (x === 6) x--;
    for (let s = 0; s < size; s++) {
      const y = upward ? size - 1 - s : s;
      for (let dx = 0; dx <= 1; dx++) {
        const cell = y * size + (x - dx);
        if (!fn[cell]) {
          let dark = false;
          if (bitIdx < totalBits) {
            dark = ((codewords[bitIdx >>> 3] >>> (7 - (bitIdx & 7))) & 1) !== 0;
            bitIdx++;
          }
          mods[cell] = dark;
        }
      }
    }
    upward = !upward;
  }

  let bestMask = 0;
  let bestPenalty = Infinity;
  let bestMods = mods;

  for (let mask = 0; mask < 8; mask++) {
    const cand = mods.slice();
    for (let y = 0; y < size; y++) {
      for (let x = 0; x < size; x++) {
        const idx = y * size + x;
        if (!fn[idx] && maskCond(mask, x, y)) cand[idx] = !cand[idx];
      }
    }
    const fmt = formatBitsL(mask);
    for (let i = 0; i < 15; i++) {
      const d = ((fmt >>> i) & 1) !== 0;
      const x1 = 8;
      const y1 = i < 6 ? i : i < 8 ? i + 1 : size - 15 + i;
      cand[y1 * size + x1] = d;
      const x2 = i < 8 ? size - 1 - i : i === 8 ? 7 : 14 - i;
      cand[8 * size + x2] = d;
    }
    cand[(size - 8) * size + 8] = true;
    if (version >= 7) {
      const ver = versionBits(version);
      for (let i = 0; i < 18; i++) {
        const d = ((ver >>> i) & 1) !== 0;
        const a = Math.floor(i / 3);
        const b = size - 11 + (i % 3);
        cand[a * size + b] = d;
        cand[b * size + a] = d;
      }
    }
    const p = evaluatePenalty(cand, size);
    if (p < bestPenalty) {
      bestPenalty = p;
      bestMask = mask;
      bestMods = cand;
    }
  }
  void bestMask;
  return { version, size, modules: bestMods };
}
