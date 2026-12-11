package com.example.lan

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.min

/**
 * Pure-Kotlin QR Code generator (Byte mode, EC level L, Versions 1..5)
 * producing scannable monochrome bitmaps for LAN IP/join-code sharing.
 */
object QrGenerator {
    private val DATA_CAPS = intArrayOf(0, 17, 32, 53, 78, 106)
    private val EC_LEN = intArrayOf(0, 7, 10, 15, 20, 26)
    private val TOTAL_CW = intArrayOf(0, 26, 44, 70, 100, 134)
    private val ALIGN_POS = arrayOf(
        intArrayOf(), intArrayOf(), intArrayOf(6, 18), intArrayOf(6, 22), intArrayOf(6, 26), intArrayOf(6, 30)
    )

    private val GF_EXP = IntArray(512)
    private val GF_LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            GF_EXP[i] = x
            GF_LOG[x] = i
            x = x shl 1
            if (x >= 256) x = x xor 0x11D
        }
        for (i in 255 until 512) GF_EXP[i] = GF_EXP[i - 255]
    }

    private fun gfMul(a: Int, b: Int): Int = if (a == 0 || b == 0) 0 else GF_EXP[GF_LOG[a] + GF_LOG[b]]

    private fun rsGenerator(deg: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until deg) {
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

    private fun rsCompute(data: IntArray, ecLen: Int): IntArray {
        val gen = rsGenerator(ecLen)
        val res = IntArray(data.size + ecLen)
        data.copyInto(res)
        for (i in data.indices) {
            val coef = res[i]
            if (coef != 0) {
                for (j in 1 until gen.size) {
                    res[i + j] = res[i + j] xor gfMul(gen[j], coef)
                }
            }
        }
        return res.copyOfRange(data.size, res.size)
    }

    fun generateBitmap(text: String, sizePx: Int = 360): Bitmap? {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val ver = (1..5).firstOrNull { bytes.size + 2 <= DATA_CAPS[it] } ?: return null
        val total = TOTAL_CW[ver]
        val ecCount = EC_LEN[ver]
        val dataCap = total - ecCount

        // Encode bit stream: Mode 0100 (Byte), count (8 bits), data, terminator, padding
        val bits = ArrayList<Int>(dataCap * 8)
        fun pushBits(v: Int, len: Int) {
            for (b in (len - 1) downTo 0) bits.add((v ushr b) and 1)
        }
        pushBits(0b0100, 4)
        pushBits(bytes.size, 8)
        for (by in bytes) pushBits(by.toInt() and 0xFF, 8)
        val term = min(4, dataCap * 8 - bits.size)
        repeat(term) { bits.add(0) }
        while (bits.size % 8 != 0) bits.add(0)
        val padBytes = intArrayOf(0xEC, 0x11)
        var pi = 0
        while (bits.size < dataCap * 8) {
            pushBits(padBytes[pi % 2], 8); pi++
        }

        val dataCw = IntArray(dataCap) { i ->
            var v = 0
            for (b in 0..7) v = (v shl 1) or bits[i * 8 + b]
            v
        }
        val ecCw = rsCompute(dataCw, ecCount)
        val allCw = IntArray(total)
        dataCw.copyInto(allCw)
        ecCw.copyInto(allCw, dataCap)

        val dim = ver * 4 + 17
        val mod = Array(dim) { IntArray(dim) { -1 } } // -1 unset, 0 white, 1 black
        val fixed = Array(dim) { BooleanArray(dim) }

        fun setMod(r: Int, c: Int, v: Boolean, isFixed: Boolean = true) {
            if (r in 0 until dim && c in 0 until dim) {
                mod[r][c] = if (v) 1 else 0
                if (isFixed) fixed[r][c] = true
            }
        }

        fun drawFinder(r0: Int, c0: Int) {
            for (r in -1..7) for (c in -1..7) {
                val rr = r0 + r; val cc = c0 + c
                if (rr !in 0 until dim || cc !in 0 until dim) continue
                val dark = r in 0..6 && c in 0..6 &&
                    (r == 0 || r == 6 || c == 0 || c == 6 || (r in 2..4 && c in 2..4))
                setMod(rr, cc, dark)
            }
        }
        drawFinder(0, 0); drawFinder(0, dim - 7); drawFinder(dim - 7, 0)

        for (i in 8 until dim - 8) {
            setMod(6, i, i % 2 == 0)
            setMod(i, 6, i % 2 == 0)
        }
        setMod(dim - 8, 8, true) // Dark module

        val ap = ALIGN_POS[ver]
        if (ap.isNotEmpty()) {
            for (ar in ap) for (ac in ap) {
                if ((ar < 9 && ac < 9) || (ar < 9 && ac > dim - 10) || (ar > dim - 10 && ac < 9)) continue
                for (dr in -2..2) for (dc in -2..2) {
                    val dark = (kotlin.math.max(kotlin.math.abs(dr), kotlin.math.abs(dc)) == 2) || (dr == 0 && dc == 0)
                    setMod(ar + dr, ac + dc, dark)
                }
            }
        }

        // Format info reserve
        for (i in 0..8) {
            if (i != 6) {
                fixed[8][i] = true; fixed[i][8] = true
            }
        }
        for (i in 0..7) {
            fixed[8][dim - 1 - i] = true
            fixed[dim - 1 - i][8] = true
        }

        // Place bits (Mask 0: (r + c) % 2 == 0)
        val allBits = ArrayList<Int>(total * 8)
        for (cw in allCw) {
            for (b in 7 downTo 0) allBits.add((cw ushr b) and 1)
        }
        var bitIdx = 0
        var up = true
        var col = dim - 1
        while (col > 0) {
            if (col == 6) col--
            val rows = if (up) (dim - 1) downTo 0 else 0 until dim
            for (r in rows) {
                for (cOff in 0..1) {
                    val c = col - cOff
                    if (!fixed[r][c]) {
                        val b = if (bitIdx < allBits.size) allBits[bitIdx++] else 0
                        val masked = if ((r + c) % 2 == 0) b xor 1 else b
                        setMod(r, c, masked == 1, isFixed = false)
                    }
                }
            }
            up = !up
            col -= 2
        }

        // Write Format Info for EC Level L (01) + Mask 0 (000) => precomputed 15-bit BCH 0x77C4
        val fmt = 0x77C4
        for (i in 0..5) setMod(8, i, ((fmt ushr (14 - i)) and 1) == 1)
        setMod(8, 7, ((fmt ushr 8) and 1) == 1)
        setMod(8, 8, ((fmt ushr 7) and 1) == 1)
        setMod(7, 8, ((fmt ushr 6) and 1) == 1)
        for (i in 0..5) setMod(5 - i, 8, ((fmt ushr i) and 1) == 1)
        for (i in 0..7) setMod(dim - 1 - i, 8, ((fmt ushr (14 - i)) and 1) == 1)
        for (i in 0..6) setMod(8, dim - 7 + i, ((fmt ushr (6 - i)) and 1) == 1)

        val quiet = 2
        val fullDim = dim + quiet * 2
        val scale = (sizePx / fullDim).coerceAtLeast(4)
        val imgDim = fullDim * scale
        val bmp = Bitmap.createBitmap(imgDim, imgDim, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(imgDim * imgDim) { Color.WHITE }
        for (r in 0 until dim) {
            for (c in 0 until dim) {
                if (mod[r][c] == 1) {
                    val y0 = (r + quiet) * scale
                    val x0 = (c + quiet) * scale
                    for (dy in 0 until scale) {
                        val rowOff = (y0 + dy) * imgDim + x0
                        for (dx in 0 until scale) pixels[rowOff + dx] = Color.BLACK
                    }
                }
            }
        }
        bmp.setPixels(pixels, 0, imgDim, 0, 0, imgDim, imgDim)
        return bmp
    }
}
