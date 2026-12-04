/*
 * Copyright 2026 Nishant Srivastava
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package app.github.nisrulz.foyer.tv

/**
 * Minimal QR code encoder: byte mode, error correction level L, versions 1 to 4.
 * Enough for short URLs such as http://192.168.0.10:8488
 */
internal class QrCode private constructor(private val version: Int) {

    val size: Int = version * 4 + 17
    private val modules = Array(size) { BooleanArray(size) }
    private val reserved = Array(size) { BooleanArray(size) }
    private val mask = 0

    /** True when the module is dark. */
    fun isDark(row: Int, column: Int): Boolean = modules[row][column]

    private fun drawFunctionPatterns() {
        for (i in 0 until size) {
            setFunction(6, i, i % 2 == 0)
            setFunction(i, 6, i % 2 == 0)
        }

        drawFinder(0, 0)
        drawFinder(size - 7, 0)
        drawFinder(0, size - 7)

        for (row in ALIGNMENT[version]) {
            for (column in ALIGNMENT[version]) {
                val topLeft = row == 6 && column == 6
                val topRight = row == 6 && column == size - 7
                val bottomLeft = row == size - 7 && column == 6
                if (topLeft || topRight || bottomLeft) continue
                drawAlignment(column, row)
            }
        }

        setFunction(8, size - 8, true)
    }

    private fun drawFinder(left: Int, top: Int) {
        for (dy in -1..7) {
            for (dx in -1..7) {
                val x = left + dx
                val y = top + dy
                if (x < 0 || y < 0 || x >= size || y >= size) continue
                val inner = dx in 0..6 && dy in 0..6
                val dark = inner && (dx == 0 || dx == 6 || dy == 0 || dy == 6 ||
                        (dx in 2..4 && dy in 2..4))
                setFunction(x, y, dark)
            }
        }
    }

    private fun drawAlignment(centerX: Int, centerY: Int) {
        for (dy in -2..2) {
            for (dx in -2..2) {
                val dark = maxOf(Math.abs(dx), Math.abs(dy)) != 1
                setFunction(centerX + dx, centerY + dy, dark)
            }
        }
    }

    /** Sets a module and marks it as reserved. Called with column and row. */
    private fun setFunction(x: Int, y: Int, dark: Boolean) {
        if (x < 0 || y < 0 || x >= size || y >= size) return
        modules[y][x] = dark
        reserved[y][x] = true
    }

    private fun drawData(codewords: IntArray) {
        var bitIndex = 0
        val totalBits = codewords.size * 8

        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (vertical in 0 until size) {
                for (offset in 0..1) {
                    val x = right - offset
                    val upward = ((right + 1) and 2) == 0
                    val y = if (upward) size - 1 - vertical else vertical
                    if (!reserved[y][x] && bitIndex < totalBits) {
                        val value = (codewords[bitIndex ushr 3] ushr (7 - (bitIndex and 7))) and 1
                        modules[y][x] = value == 1
                        bitIndex++
                    }
                }
            }
            right -= 2
        }
    }

    private fun applyMask() {
        for (y in 0 until size) {
            for (x in 0 until size) {
                if (!reserved[y][x] && (x + y) % 2 == 0) {
                    modules[y][x] = !modules[y][x]
                }
            }
        }
    }

    private fun drawFormatBits() {
        val data = (1 shl 3) or mask // level L is 01
        var value = data shl 10
        for (i in 4 downTo 0) {
            if (((value ushr (10 + i)) and 1) == 1) {
                value = value xor (0x537 shl i)
            }
        }
        val bits = ((data shl 10) or value) xor 0x5412

        for (i in 0..5) {
            setFunction(8, i, bit(bits, i))
        }
        setFunction(8, 7, bit(bits, 6))
        setFunction(8, 8, bit(bits, 7))
        setFunction(7, 8, bit(bits, 8))
        for (i in 9 until 15) {
            setFunction(14 - i, 8, bit(bits, i))
        }

        for (i in 0..7) {
            setFunction(size - 1 - i, 8, bit(bits, i))
        }
        for (i in 8 until 15) {
            setFunction(8, size - 15 + i, bit(bits, i))
        }
        setFunction(8, size - 8, true)
    }

    companion object {
        private const val MAX_VERSION = 4
        private val TOTAL_CODEWORDS = intArrayOf(0, 26, 44, 70, 100)
        private val ECC_PER_BLOCK = intArrayOf(0, 7, 10, 15, 20)
        private val ALIGNMENT = arrayOf(
            intArrayOf(),
            intArrayOf(),
            intArrayOf(6, 18),
            intArrayOf(6, 22),
            intArrayOf(6, 26)
        )

        private val EXP = IntArray(512)
        private val LOG = IntArray(256)

        init {
            var value = 1
            for (i in 0 until 255) {
                EXP[i] = value
                LOG[value] = i
                value = value shl 1
                if ((value and 0x100) != 0) {
                    value = value xor 0x11D
                }
            }
            for (i in 255 until EXP.size) {
                EXP[i] = EXP[i - 255]
            }
        }

        @JvmStatic
        fun encode(text: String): QrCode {
            val bytes = text.toByteArray(Charsets.UTF_8)

            var version = 0
            for (candidate in 1..MAX_VERSION) {
                val dataCodewords = TOTAL_CODEWORDS[candidate] - ECC_PER_BLOCK[candidate]
                val capacityBits = dataCodewords * 8
                if (12 + bytes.size * 8 + 4 <= capacityBits) {
                    version = candidate
                    break
                }
            }
            require(version != 0) { "text too long for this encoder" }

            val code = QrCode(version)
            val dataCodewords = TOTAL_CODEWORDS[version] - ECC_PER_BLOCK[version]
            val codewords = buildCodewords(bytes, dataCodewords, ECC_PER_BLOCK[version])

            code.drawFunctionPatterns()
            code.drawFormatBits() // reserves the format area before data placement
            code.drawData(codewords)
            code.applyMask()
            code.drawFormatBits()
            return code
        }

        private fun buildCodewords(bytes: ByteArray, dataCodewords: Int, eccCount: Int): IntArray {
            val bits = StringBuilder()
            appendBits(bits, 0x4, 4)
            appendBits(bits, bytes.size, 8)
            for (value in bytes) {
                appendBits(bits, value.toInt() and 0xFF, 8)
            }
            val capacityBits = dataCodewords * 8
            val terminator = minOf(4, capacityBits - bits.length)
            repeat(terminator) { bits.append('0') }
            while (bits.length % 8 != 0) {
                bits.append('0')
            }

            val byteCount = bits.length / 8
            val data = IntArray(dataCodewords)
            for (i in 0 until byteCount) {
                var value = 0
                for (bit in 0 until 8) {
                    value = (value shl 1) or if (bits[i * 8 + bit] == '1') 1 else 0
                }
                data[i] = value
            }
            var pad = 0xEC
            for (i in byteCount until dataCodewords) {
                data[i] = pad
                pad = if (pad == 0xEC) 0x11 else 0xEC
            }

            val ecc = reedSolomon(data, eccCount)
            val result = IntArray(dataCodewords + eccCount)
            System.arraycopy(data, 0, result, 0, dataCodewords)
            System.arraycopy(ecc, 0, result, dataCodewords, eccCount)
            return result
        }

        private fun appendBits(bits: StringBuilder, value: Int, length: Int) {
            for (i in length - 1 downTo 0) {
                bits.append(if (((value ushr i) and 1) == 1) '1' else '0')
            }
        }

        private fun reedSolomon(data: IntArray, eccCount: Int): IntArray {
            var generator = IntArray(eccCount + 1)
            generator[0] = 1
            var degree = 0
            for (i in 0 until eccCount) {
                val alpha = exp(i)
                val next = IntArray(degree + 2)
                for (k in 0..degree) {
                    next[k] = next[k] xor generator[k]
                    next[k + 1] = next[k + 1] xor multiply(generator[k], alpha)
                }
                degree++
                generator = next
            }

            val remainder = IntArray(eccCount)
            for (value in data) {
                val factor = value xor remainder[0]
                System.arraycopy(remainder, 1, remainder, 0, eccCount - 1)
                remainder[eccCount - 1] = 0
                for (k in 0 until eccCount) {
                    remainder[k] = remainder[k] xor multiply(generator[k + 1], factor)
                }
            }
            return remainder
        }

        private fun exp(power: Int): Int = EXP[power % 255]

        private fun multiply(a: Int, b: Int): Int {
            if (a == 0 || b == 0) return 0
            return EXP[LOG[a] + LOG[b]]
        }

        private fun bit(value: Int, index: Int): Boolean = ((value ushr index) and 1) == 1
    }
}
