package com.afternet.protocol

import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin ISO/IEC 18004 QR Code matrix generator (Byte mode, ECC Level L, Versions 1..20, up to 858 UTF-8 bytes).
 *
 * Requires zero external libraries and runs identically on JVM unit tests and Android Compose Canvas.
 */
data class QrMatrix(
    val version: Int,
    val size: Int,
    val modules: BooleanArray,
) {
    /** Returns true if module at column [x], row [y] is dark. */
    fun get(x: Int, y: Int): Boolean = modules[y * size + x]

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is QrMatrix) return false
        return version == other.version && size == other.size && modules.contentEquals(other.modules)
    }

    override fun hashCode(): Int = 31 * (31 * version + size) + modules.contentHashCode()

    companion object {
        const val MAX_VERSION = 20
        const val MAX_BYTE_CAPACITY = 858

        private data class EcSpec(
            val totalDataCodewords: Int,
            val ecPerBlock: Int,
            val g1Blocks: Int,
            val g1Data: Int,
            val g2Blocks: Int,
            val g2Data: Int,
        )

        // ISO/IEC 18004 Table 9 for ECC Level L, Versions 1..20.
        private val LEVEL_L_SPECS = arrayOf(
            EcSpec(19, 7, 1, 19, 0, 0),      // V1
            EcSpec(34, 10, 1, 34, 0, 0),     // V2
            EcSpec(55, 15, 1, 55, 0, 0),     // V3
            EcSpec(80, 20, 1, 80, 0, 0),     // V4
            EcSpec(108, 26, 1, 108, 0, 0),   // V5
            EcSpec(136, 18, 2, 68, 0, 0),    // V6
            EcSpec(156, 20, 2, 78, 0, 0),    // V7
            EcSpec(194, 24, 2, 97, 0, 0),    // V8
            EcSpec(232, 30, 2, 116, 0, 0),   // V9
            EcSpec(274, 18, 2, 68, 2, 69),   // V10
            EcSpec(324, 20, 4, 81, 0, 0),    // V11
            EcSpec(370, 24, 2, 92, 2, 93),   // V12
            EcSpec(428, 26, 4, 107, 0, 0),   // V13
            EcSpec(461, 30, 3, 115, 1, 116), // V14
            EcSpec(523, 22, 5, 87, 1, 88),   // V15
            EcSpec(589, 24, 5, 98, 1, 99),   // V16
            EcSpec(647, 28, 1, 107, 5, 108), // V17
            EcSpec(721, 30, 5, 120, 1, 121), // V18
            EcSpec(795, 28, 3, 113, 4, 114), // V19
            EcSpec(861, 28, 3, 107, 5, 108), // V20
        )

        private val ALIGNMENT_POSITIONS = arrayOf(
            intArrayOf(),                 // V1
            intArrayOf(6, 18),            // V2
            intArrayOf(6, 22),            // V3
            intArrayOf(6, 26),            // V4
            intArrayOf(6, 30),            // V5
            intArrayOf(6, 34),            // V6
            intArrayOf(6, 22, 38),        // V7
            intArrayOf(6, 24, 42),        // V8
            intArrayOf(6, 26, 46),        // V9
            intArrayOf(6, 28, 50),        // V10
            intArrayOf(6, 30, 54),        // V11
            intArrayOf(6, 32, 58),        // V12
            intArrayOf(6, 34, 62),        // V13
            intArrayOf(6, 26, 46, 66),    // V14
            intArrayOf(6, 26, 48, 70),    // V15
            intArrayOf(6, 26, 50, 74),    // V16
            intArrayOf(6, 30, 54, 78),    // V17
            intArrayOf(6, 30, 56, 82),    // V18
            intArrayOf(6, 30, 58, 86),    // V19
            intArrayOf(6, 34, 62, 90),    // V20
        )

        private val GF_EXP = IntArray(512)
        private val GF_LOG = IntArray(256)

        init {
            var x = 1
            for (i in 0 until 255) {
                GF_EXP[i] = x
                GF_EXP[i + 255] = x
                GF_LOG[x] = i
                x = x shl 1
                if ((x and 0x100) != 0) x = x xor 0x11D
            }
        }

        private fun gfMul(a: Int, b: Int): Int {
            if (a == 0 || b == 0) return 0
            return GF_EXP[GF_LOG[a] + GF_LOG[b]]
        }

        /** Encodes UTF-8 [text] as an ISO/IEC 18004 QR matrix (ECC Level L, Versions 1..20). */
        fun encode(text: String): QrMatrix {
            val payload = text.toByteArray(StandardCharsets.UTF_8)
            require(payload.isNotEmpty()) { "QR payload must not be empty" }
            require(payload.size <= MAX_BYTE_CAPACITY) {
                "QR payload exceeds Version 20 Level-L capacity (${payload.size} > $MAX_BYTE_CAPACITY bytes)"
            }

            val version = chooseVersion(payload.size)
            val spec = LEVEL_L_SPECS[version - 1]
            val dataCodewords = buildDataCodewords(payload, version, spec.totalDataCodewords)
            val finalBytes = interleaveWithEc(dataCodewords, spec)

            val size = version * 4 + 17
            val modules = BooleanArray(size * size)
            val isFunction = BooleanArray(size * size)

            placeFunctionPatterns(modules, isFunction, size, version)
            placeCodewords(modules, isFunction, size, finalBytes)

            var bestMask = 0
            var bestPenalty = Int.MAX_VALUE
            var bestModules: BooleanArray? = null

            for (mask in 0 until 8) {
                val candidate = modules.clone()
                applyMaskAndMetadata(candidate, isFunction, size, version, mask)
                val penalty = evaluatePenalty(candidate, size)
                if (penalty < bestPenalty) {
                    bestPenalty = penalty
                    bestMask = mask
                    bestModules = candidate
                }
            }

            val chosen = bestModules ?: modules.also {
                applyMaskAndMetadata(it, isFunction, size, version, bestMask)
            }
            return QrMatrix(version = version, size = size, modules = chosen)
        }

        private fun chooseVersion(byteLen: Int): Int {
            for (v in 1..MAX_VERSION) {
                val headerBits = if (v <= 9) 12 else 20 // 4-bit mode + 8-bit or 16-bit byte length
                val capacityBytes = (LEVEL_L_SPECS[v - 1].totalDataCodewords * 8 - headerBits) / 8
                if (byteLen <= capacityBytes) return v
            }
            error("Unreachable capacity overflow")
        }

        private fun buildDataCodewords(payload: ByteArray, version: Int, totalDataCodewords: Int): ByteArray {
            val bits = ArrayList<Int>(totalDataCodewords * 8)
            fun appendBits(value: Int, count: Int) {
                for (i in count - 1 downTo 0) {
                    bits.add((value ushr i) and 1)
                }
            }

            // Byte mode indicator (0100) + byte length
            appendBits(0b0100, 4)
            appendBits(payload.size, if (version <= 9) 8 else 16)
            for (b in payload) {
                appendBits(b.toInt() and 0xFF, 8)
            }

            val capBits = totalDataCodewords * 8
            val termBits = minOf(4, capBits - bits.size)
            appendBits(0, termBits)
            while (bits.size % 8 != 0) bits.add(0)

            val out = ByteArray(totalDataCodewords)
            var idx = 0
            var i = 0
            while (i < bits.size) {
                var byteVal = 0
                for (bit in 0 until 8) {
                    byteVal = (byteVal shl 1) or bits[i + bit]
                }
                out[idx++] = byteVal.toByte()
                i += 8
            }
            var padIdx = 0
            while (idx < totalDataCodewords) {
                out[idx++] = (if ((padIdx and 1) == 0) 0xEC else 0x11).toByte()
                padIdx++
            }
            return out
        }

        private fun rsGeneratorPoly(degree: Int): IntArray {
            var poly = intArrayOf(1)
            for (i in 0 until degree) {
                val next = IntArray(poly.size + 1)
                val factor = GF_EXP[i]
                for (j in poly.indices) {
                    next[j] = next[j] xor poly[j]
                    next[j + 1] = next[j + 1] xor gfMul(poly[j], factor)
                }
                poly = next
            }
            return poly
        }

        private fun computeEcBytes(data: ByteArray, ecLen: Int): ByteArray {
            val gen = rsGeneratorPoly(ecLen)
            val work = IntArray(data.size + ecLen)
            for (i in data.indices) work[i] = data[i].toInt() and 0xFF
            for (i in data.indices) {
                val coef = work[i]
                if (coef != 0) {
                    for (j in gen.indices) {
                        work[i + j] = work[i + j] xor gfMul(gen[j], coef)
                    }
                }
            }
            val ec = ByteArray(ecLen)
            for (i in 0 until ecLen) ec[i] = work[data.size + i].toByte()
            return ec
        }

        private fun interleaveWithEc(data: ByteArray, spec: EcSpec): ByteArray {
            val totalBlocks = spec.g1Blocks + spec.g2Blocks
            val dataBlocks = ArrayList<ByteArray>(totalBlocks)
            val ecBlocks = ArrayList<ByteArray>(totalBlocks)

            var offset = 0
            for (b in 0 until spec.g1Blocks) {
                val slice = data.copyOfRange(offset, offset + spec.g1Data)
                offset += spec.g1Data
                dataBlocks.add(slice)
                ecBlocks.add(computeEcBytes(slice, spec.ecPerBlock))
            }
            for (b in 0 until spec.g2Blocks) {
                val slice = data.copyOfRange(offset, offset + spec.g2Data)
                offset += spec.g2Data
                dataBlocks.add(slice)
                ecBlocks.add(computeEcBytes(slice, spec.ecPerBlock))
            }

            val maxDataLen = maxOf(spec.g1Data, if (spec.g2Blocks > 0) spec.g2Data else 0)
            val out = ByteArray(data.size + totalBlocks * spec.ecPerBlock)
            var outIdx = 0
            for (col in 0 until maxDataLen) {
                for (blk in dataBlocks) {
                    if (col < blk.size) out[outIdx++] = blk[col]
                }
            }
            for (col in 0 until spec.ecPerBlock) {
                for (blk in ecBlocks) {
                    out[outIdx++] = blk[col]
                }
            }
            return out
        }

        private fun setFunction(
            modules: BooleanArray,
            isFunction: BooleanArray,
            size: Int,
            x: Int,
            y: Int,
            dark: Boolean,
        ) {
            if (x in 0 until size && y in 0 until size) {
                val idx = y * size + x
                modules[idx] = dark
                isFunction[idx] = true
            }
        }

        private fun placeFinder(modules: BooleanArray, isFunction: BooleanArray, size: Int, ox: Int, oy: Int) {
            for (dy in -1..7) {
                for (dx in -1..7) {
                    val x = ox + dx
                    val y = oy + dy
                    if (x !in 0 until size || y !in 0 until size) continue
                    val onFinder = dx in 0..6 && dy in 0..6
                    val dark = onFinder && (
                        dx == 0 || dx == 6 || dy == 0 || dy == 6 ||
                            (dx in 2..4 && dy in 2..4)
                        )
                    setFunction(modules, isFunction, size, x, y, dark)
                }
            }
        }

        private fun placeAlignment(modules: BooleanArray, isFunction: BooleanArray, size: Int, cx: Int, cy: Int) {
            for (dy in -2..2) {
                for (dx in -2..2) {
                    val dark = kotlin.math.max(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1
                    setFunction(modules, isFunction, size, cx + dx, cy + dy, dark)
                }
            }
        }

        private fun placeFunctionPatterns(modules: BooleanArray, isFunction: BooleanArray, size: Int, version: Int) {
            // Finders + separators
            placeFinder(modules, isFunction, size, 0, 0)
            placeFinder(modules, isFunction, size, size - 7, 0)
            placeFinder(modules, isFunction, size, 0, size - 7)

            // Alignment patterns
            val pos = ALIGNMENT_POSITIONS[version - 1]
            for (r in pos) {
                for (c in pos) {
                    val nearTopLeft = c <= 8 && r <= 8
                    val nearTopRight = c >= size - 9 && r <= 8
                    val nearBottomLeft = c <= 8 && r >= size - 9
                    if (!nearTopLeft && !nearTopRight && !nearBottomLeft) {
                        placeAlignment(modules, isFunction, size, c, r)
                    }
                }
            }

            // Timing patterns
            for (i in 8 until size - 8) {
                val dark = (i and 1) == 0
                setFunction(modules, isFunction, size, i, 6, dark)
                setFunction(modules, isFunction, size, 6, i, dark)
            }

            // Dark module
            setFunction(modules, isFunction, size, 8, size - 8, true)

            // Reserve format info coordinates so data modules skip them
            for (i in 0..8) {
                if (i != 6) {
                    setFunction(modules, isFunction, size, 8, i, false)
                    setFunction(modules, isFunction, size, i, 8, false)
                }
            }
            for (i in 0..7) {
                setFunction(modules, isFunction, size, size - 1 - i, 8, false)
            }
            for (i in 0..6) {
                setFunction(modules, isFunction, size, 8, size - 1 - i, false)
            }

            // Reserve version info coordinates for version >= 7
            if (version >= 7) {
                for (i in 0 until 6) {
                    for (j in 0 until 3) {
                        setFunction(modules, isFunction, size, size - 11 + j, i, false)
                        setFunction(modules, isFunction, size, i, size - 11 + j, false)
                    }
                }
            }
        }

        private fun placeCodewords(modules: BooleanArray, isFunction: BooleanArray, size: Int, codewords: ByteArray) {
            var bitIdx = 0
            val totalBits = codewords.size * 8
            var upward = true
            var x = size - 1
            while (x > 0) {
                if (x == 6) x-- // Skip vertical timing column
                for (step in 0 until size) {
                    val y = if (upward) size - 1 - step else step
                    for (dx in 0..1) {
                        val col = x - dx
                        val cell = y * size + col
                        if (!isFunction[cell]) {
                            var dark = false
                            if (bitIdx < totalBits) {
                                val b = codewords[bitIdx ushr 3].toInt() and 0xFF
                                dark = ((b ushr (7 - (bitIdx and 7))) and 1) != 0
                                bitIdx++
                            }
                            modules[cell] = dark
                        }
                    }
                }
                upward = !upward
                x -= 2
            }
        }

        private fun maskCondition(mask: Int, x: Int, y: Int): Boolean = when (mask) {
            0 -> ((x + y) and 1) == 0
            1 -> (y and 1) == 0
            2 -> (x % 3) == 0
            3 -> ((x + y) % 3) == 0
            4 -> (((y / 2) + (x / 3)) and 1) == 0
            5 -> ((x * y) % 2 + (x * y) % 3) == 0
            6 -> ((((x * y) % 2) + ((x * y) % 3)) and 1) == 0
            7 -> ((((x + y) % 2) + ((x * y) % 3)) and 1) == 0
            else -> false
        }

        private fun formatBitsLevelL(mask: Int): Int {
            val data = (0b01 shl 3) or mask // ECC L = 01
            var rem = data shl 10
            for (bit in 14 downTo 10) {
                if (((rem ushr bit) and 1) != 0) {
                    rem = rem xor (0x537 shl (bit - 10))
                }
            }
            return ((data shl 10) or rem) xor 0x5412
        }

        private fun versionBits(version: Int): Int {
            var rem = version shl 12
            for (bit in 17 downTo 12) {
                if (((rem ushr bit) and 1) != 0) {
                    rem = rem xor (0x1F25 shl (bit - 12))
                }
            }
            return (version shl 12) or rem
        }

        private fun applyMaskAndMetadata(
            modules: BooleanArray,
            isFunction: BooleanArray,
            size: Int,
            version: Int,
            mask: Int,
        ) {
            for (y in 0 until size) {
                for (x in 0 until size) {
                    val idx = y * size + x
                    if (!isFunction[idx] && maskCondition(mask, x, y)) {
                        modules[idx] = !modules[idx]
                    }
                }
            }

            // Format info bits (ISO/IEC 18004 Figure 19: bit 0 = LSB, bit 14 = MSB)
            val fmt = formatBitsLevelL(mask)
            for (i in 0 until 15) {
                val dark = ((fmt ushr i) and 1) != 0
                // Copy 1: top-left vertical (bits 0..7) + bottom-left vertical (bits 8..14)
                val (x1, y1) = when {
                    i < 6 -> 8 to i
                    i < 8 -> 8 to (i + 1)
                    else -> 8 to (size - 15 + i)
                }
                modules[y1 * size + x1] = dark
                // Copy 2: top-right horizontal (bits 0..7) + top-left horizontal (bits 8..14)
                val (x2, y2) = when {
                    i < 8 -> (size - 1 - i) to 8
                    i == 8 -> 7 to 8
                    else -> (14 - i) to 8
                }
                modules[y2 * size + x2] = dark
            }
            modules[(size - 8) * size + 8] = true

            if (version >= 7) {
                val ver = versionBits(version)
                for (i in 0 until 18) {
                    val dark = ((ver ushr i) and 1) != 0
                    val a = i / 3
                    val b = (size - 11) + (i % 3)
                    modules[a * size + b] = dark
                    modules[b * size + a] = dark
                }
            }
        }

        private fun evaluatePenalty(modules: BooleanArray, size: Int): Int {
            var penalty = 0
            // N1: 5+ consecutive same-color modules in row or column
            for (y in 0 until size) {
                var runColor = modules[y * size]
                var runLen = 1
                for (x in 1 until size) {
                    val c = modules[y * size + x]
                    if (c == runColor) {
                        runLen++
                        if (runLen == 5) penalty += 3 else if (runLen > 5) penalty += 1
                    } else {
                        runColor = c
                        runLen = 1
                    }
                }
            }
            for (x in 0 until size) {
                var runColor = modules[x]
                var runLen = 1
                for (y in 1 until size) {
                    val c = modules[y * size + x]
                    if (c == runColor) {
                        runLen++
                        if (runLen == 5) penalty += 3 else if (runLen > 5) penalty += 1
                    } else {
                        runColor = c
                        runLen = 1
                    }
                }
            }
            // N2: 2x2 blocks of same color
            for (y in 0 until size - 1) {
                for (x in 0 until size - 1) {
                    val c = modules[y * size + x]
                    if (c == modules[y * size + x + 1] &&
                        c == modules[(y + 1) * size + x] &&
                        c == modules[(y + 1) * size + x + 1]
                    ) {
                        penalty += 3
                    }
                }
            }
            // N3: 1:1:3:1:1 finder-like patterns in rows/cols
            fun isFinderLikeRow(y: Int, startX: Int): Boolean {
                val p = booleanArrayOf(true, false, true, true, true, false, true)
                val match7 = (0 until 7).all { modules[y * size + startX + it] == p[it] }
                if (!match7) return false
                val left4 = startX >= 4 && (1..4).all { !modules[y * size + startX - it] }
                val right4 = startX + 10 < size && (7..10).all { !modules[y * size + startX + it] }
                return left4 || right4
            }
            fun isFinderLikeCol(x: Int, startY: Int): Boolean {
                val p = booleanArrayOf(true, false, true, true, true, false, true)
                val match7 = (0 until 7).all { modules[(startY + it) * size + x] == p[it] }
                if (!match7) return false
                val up4 = startY >= 4 && (1..4).all { !modules[(startY - it) * size + x] }
                val down4 = startY + 10 < size && (7..10).all { !modules[(startY + it) * size + x] }
                return up4 || down4
            }
            for (y in 0 until size) {
                for (x in 0..size - 7) {
                    if (isFinderLikeRow(y, x)) penalty += 40
                }
            }
            for (x in 0 until size) {
                for (y in 0..size - 7) {
                    if (isFinderLikeCol(x, y)) penalty += 40
                }
            }
            // N4: dark module balance penalty
            var darkCount = 0
            for (m in modules) if (m) darkCount++
            val total = modules.size
            val k = kotlin.math.abs(darkCount * 20 - total * 10) / total
            penalty += k * 10
            return penalty
        }
    }
}
