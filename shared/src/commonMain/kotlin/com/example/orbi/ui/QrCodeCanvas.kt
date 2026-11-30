package com.example.orbi.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Zero-dependency ISO/IEC 18004 QR Code encoder (Versions 1–6, Error Correction Level M, Byte mode)
 * ported directly from Orbi Windows `web/src/lib/qr.ts` for offline Skia Compose Canvas rendering.
 */
object QrMatrixEncoder {
    private data class QrSpec(
        val ver: Int,
        val size: Int,
        val dataCodewords: Int,
        val ecPerBlock: Int,
        val blocks: Int,
        val align: IntArray,
    )

    private val SPECS_M = listOf(
        QrSpec(1, 21, 16, 10, 1, intArrayOf()),
        QrSpec(2, 25, 28, 16, 1, intArrayOf(6, 18)),
        QrSpec(3, 29, 44, 26, 1, intArrayOf(6, 22)),
        QrSpec(4, 33, 64, 18, 2, intArrayOf(6, 26)),
        QrSpec(5, 37, 86, 24, 2, intArrayOf(6, 30)),
        QrSpec(6, 41, 108, 16, 4, intArrayOf(6, 34)),
    )

    private val GF_EXP = IntArray(512)
    private val GF_LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            GF_EXP[i] = x
            GF_LOG[x] = i
            x = x shl 1
            if ((x and 0x100) != 0) x = x xor 0x11d
        }
        for (i in 255 until 512) GF_EXP[i] = GF_EXP[i - 255]
    }

    private fun gfMul(a: Int, b: Int): Int =
        if (a == 0 || b == 0) 0 else GF_EXP[GF_LOG[a] + GF_LOG[b]]

    private fun rsGenerator(degree: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until degree) {
            val next = IntArray(poly.size + 1)
            val root = GF_EXP[i]
            for (j in poly.indices) {
                next[j] = next[j] xor poly[j]
                next[j + 1] = next[j + 1] xor gfMul(poly[j], root)
            }
            poly = next
        }
        return poly
    }

    private fun rsEncode(data: IntArray, ecLen: Int): IntArray {
        val gen = rsGenerator(ecLen)
        val rem = IntArray(ecLen)
        for (b in data) {
            val factor = b xor rem[0]
            for (k in 0 until ecLen - 1) rem[k] = rem[k + 1]
            rem[ecLen - 1] = 0
            if (factor != 0) {
                for (j in 0 until ecLen) {
                    rem[j] = rem[j] xor gfMul(gen[j + 1], factor)
                }
            }
        }
        return rem
    }

    private fun formatBitsM(mask: Int): Int {
        val data = mask and 7
        var rem = data shl 10
        for (i in 4 downTo 0) {
            if ((rem and (1 shl (i + 10))) != 0) rem = rem xor (0x537 shl i)
        }
        return ((data shl 10) or rem) xor 0x5412
    }

    private fun maskBit(mask: Int, r: Int, c: Int): Boolean = when (mask) {
        0 -> (r + c) % 2 == 0
        1 -> r % 2 == 0
        2 -> c % 3 == 0
        3 -> (r + c) % 3 == 0
        4 -> ((r / 2) + (c / 3)) % 2 == 0
        5 -> ((r * c) % 2) + ((r * c) % 3) == 0
        6 -> (((r * c) % 2) + ((r * c) % 3)) % 2 == 0
        else -> (((r + c) % 2) + ((r * c) % 3)) % 2 == 0
    }

    private fun penaltyScore(grid: Array<BooleanArray>): Int {
        val n = grid.size
        var score = 0
        for (r in 0 until n) {
            var run = 1
            for (c in 1 until n) {
                if (grid[r][c] == grid[r][c - 1]) {
                    run++
                    if (run == 5) score += 3 else if (run > 5) score += 1
                } else run = 1
            }
        }
        for (c in 0 until n) {
            var run = 1
            for (r in 1 until n) {
                if (grid[r][c] == grid[r - 1][c]) {
                    run++
                    if (run == 5) score += 3 else if (run > 5) score += 1
                } else run = 1
            }
        }
        for (r in 0 until n - 1) {
            for (c in 0 until n - 1) {
                val v = grid[r][c]
                if (v == grid[r][c + 1] && v == grid[r + 1][c] && v == grid[r + 1][c + 1]) score += 3
            }
        }
        var dark = 0
        for (r in 0 until n) for (c in 0 until n) if (grid[r][c]) dark++
        val pct = (dark * 100) / (n * n)
        score += (abs(pct - 50) / 5) * 10
        return score
    }

    fun encode(text: String): Array<BooleanArray> {
        val rawBytes = text.encodeToByteArray()
        val spec = SPECS_M.firstOrNull { rawBytes.size + 2 <= it.dataCodewords } ?: SPECS_M.last()
        val maxBytes = spec.dataCodewords - 2
        val payload = if (rawBytes.size > maxBytes) rawBytes.copyOfRange(0, maxBytes) else rawBytes

        val bits = ArrayList<Int>(spec.dataCodewords * 8)
        fun pushBits(value: Int, len: Int) {
            for (i in len - 1 downTo 0) bits.add((value ushr i) and 1)
        }
        pushBits(0b0100, 4)
        pushBits(payload.size, 8)
        for (b in payload) pushBits(b.toInt() and 0xFF, 8)
        val totalDataBits = spec.dataCodewords * 8
        pushBits(0, min(4, totalDataBits - bits.size))
        while (bits.size % 8 != 0) bits.add(0)

        val dataWords = IntArray(spec.dataCodewords)
        val usedBytes = bits.size / 8
        for (i in 0 until usedBytes) {
            var w = 0
            for (b in 0 until 8) w = (w shl 1) or bits[i * 8 + b]
            dataWords[i] = w
        }
        val pads = intArrayOf(0xEC, 0x11)
        var p = 0
        for (i in usedBytes until spec.dataCodewords) {
            dataWords[i] = pads[p]
            p = 1 - p
        }

        val blockLen = spec.dataCodewords / spec.blocks
        val dataBlocks = Array(spec.blocks) { b ->
            IntArray(blockLen) { idx -> dataWords[b * blockLen + idx] }
        }
        val ecBlocks = Array(spec.blocks) { b -> rsEncode(dataBlocks[b], spec.ecPerBlock) }

        val allCodewords = ArrayList<Int>(spec.dataCodewords + spec.blocks * spec.ecPerBlock)
        for (i in 0 until blockLen) for (b in 0 until spec.blocks) allCodewords.add(dataBlocks[b][i])
        for (i in 0 until spec.ecPerBlock) for (b in 0 until spec.blocks) allCodewords.add(ecBlocks[b][i])

        val n = spec.size
        val base = Array(n) { BooleanArray(n) }
        val reserved = Array(n) { BooleanArray(n) }

        fun setFn(r: Int, c: Int, dark: Boolean) {
            if (r in 0 until n && c in 0 until n) {
                base[r][c] = dark
                reserved[r][c] = true
            }
        }

        fun drawFinder(top: Int, left: Int) {
            for (r in -1..7) {
                for (c in -1..7) {
                    val rr = top + r
                    val cc = left + c
                    if (rr !in 0 until n || cc !in 0 until n) continue
                    val border = r == -1 || r == 7 || c == -1 || c == 7
                    val dark = !border && (r == 0 || r == 6 || c == 0 || c == 6 || (r in 2..4 && c in 2..4))
                    setFn(rr, cc, dark)
                }
            }
        }
        drawFinder(0, 0)
        drawFinder(0, n - 7)
        drawFinder(n - 7, 0)

        for (i in 8 until n - 8) {
            setFn(6, i, i % 2 == 0)
            setFn(i, 6, i % 2 == 0)
        }

        for (r in spec.align) {
            for (c in spec.align) {
                if (reserved[r][c]) continue
                for (dr in -2..2) {
                    for (dc in -2..2) {
                        val d = max(abs(dr), abs(dc))
                        setFn(r + dr, c + dc, d != 1)
                    }
                }
            }
        }

        for (i in 0..8) {
            if (!reserved[8][i]) setFn(8, i, false)
            if (!reserved[i][8]) setFn(i, 8, false)
        }
        for (i in n - 8 until n) {
            setFn(8, i, false)
            setFn(i, 8, false)
        }
        setFn(n - 8, 8, true)

        val stream = BooleanArray(allCodewords.size * 8)
        var sIdx = 0
        for (cw in allCodewords) {
            for (b in 7 downTo 0) stream[sIdx++] = ((cw ushr b) and 1) != 0
        }

        var bitIdx = 0
        var upward = true
        var col = n - 1
        while (col >= 1) {
            if (col == 6) col--
            for (step in 0 until n) {
                val r = if (upward) n - 1 - step else step
                for (dx in 0..1) {
                    val c = col - dx
                    if (!reserved[r][c]) {
                        base[r][c] = if (bitIdx < stream.size) stream[bitIdx++] else false
                    }
                }
            }
            upward = !upward
            col -= 2
        }

        val copy1 = arrayOf(
            8 to 0, 8 to 1, 8 to 2, 8 to 3, 8 to 4, 8 to 5, 8 to 7, 8 to 8,
            7 to 8, 5 to 8, 4 to 8, 3 to 8, 2 to 8, 1 to 8, 0 to 8,
        )
        val copy2 = arrayOf(
            (n - 1) to 8, (n - 2) to 8, (n - 3) to 8, (n - 4) to 8, (n - 5) to 8, (n - 6) to 8, (n - 7) to 8,
            8 to (n - 8), 8 to (n - 7), 8 to (n - 6), 8 to (n - 5), 8 to (n - 4), 8 to (n - 3), 8 to (n - 2), 8 to (n - 1),
        )

        var bestGrid = base
        var bestScore = Int.MAX_VALUE
        for (mask in 0 until 8) {
            val g = Array(n) { r -> base[r].copyOf() }
            for (r in 0 until n) {
                for (c in 0 until n) {
                    if (!reserved[r][c] && maskBit(mask, r, c)) g[r][c] = !g[r][c]
                }
            }
            val fmt = formatBitsM(mask)
            for (i in 0 until 15) {
                val dark = ((fmt ushr (14 - i)) and 1) != 0
                g[copy1[i].first][copy1[i].second] = dark
                g[copy2[i].first][copy2[i].second] = dark
            }
            g[n - 8][8] = true

            val sc = penaltyScore(g)
            if (sc < bestScore) {
                bestScore = sc
                bestGrid = g
            }
        }
        return bestGrid
    }
}

@Composable
fun QrCodeCanvas(
    text: String,
    boxSize: Dp = 176.dp,
    modifier: Modifier = Modifier,
) {
    val matrix = remember(text) {
        if (text.isBlank()) emptyArray() else QrMatrixEncoder.encode(text)
    }
    if (matrix.isEmpty()) return

    Box(
        modifier = modifier
            .size(boxSize)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .padding(10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(boxSize - 20.dp)) {
            val n = matrix.size
            if (n <= 0) return@Canvas
            val cell = size.minDimension / n.toFloat()
            val overlap = 0.35f
            for (r in 0 until n) {
                for (c in 0 until n) {
                    if (matrix[r][c]) {
                        drawRect(
                            color = Color(0xFF0A0B0E),
                            topLeft = Offset(c * cell, r * cell),
                            size = Size(cell + overlap, cell + overlap),
                        )
                    }
                }
            }
        }
    }
}
