package kr.secretqr.prototype

import android.graphics.Bitmap
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Offline QR Model 2 reader. Dense codes after version 10 are outside the prototype. */
internal object QrDecoder {
    fun decodeBitmap(bitmap: Bitmap): String? {
        val w = bitmap.width
        val h = bitmap.height
        val colors = IntArray(w * h)
        bitmap.getPixels(colors, 0, w, 0, 0, w, h)
        val luminance = ByteArray(colors.size) { i ->
            val rgb = colors[i]
            val alpha = rgb ushr 24
            val gray = (((rgb shr 16 and 255) * 77 + (rgb shr 8 and 255) * 150 + (rgb and 255) * 29) shr 8)
            ((gray * alpha + 255 * (255 - alpha)) / 255).toByte()
        }
        return decode(luminance, w, h)
    }

    fun decode(y: ByteArray, width: Int, height: Int): String? {
        if (width < 21 || height < 21 || y.size < width * height) return null
        val threshold = otsu(y, width * height)
        val pixels = BooleanArray(width * height) { (y[it].toInt() and 255) <= threshold }
        read(Grid(width, height, pixels))?.let { return it }
        if (Thread.currentThread().isInterrupted) return null
        val adaptive = localThreshold(y, width, height)
        return read(Grid(width, height, adaptive))
    }

    private fun otsu(y: ByteArray, count: Int): Int {
        val histogram = IntArray(256)
        for (i in 0 until count) histogram[y[i].toInt() and 255]++
        val weighted = histogram.indices.sumOf { it.toLong() * histogram[it] }
        var best = 127
        var variance = -1.0
        var below = 0L
        var sum = 0L
        for (i in 0..254) {
            below += histogram[i]
            sum += i.toLong() * histogram[i]
            if (below == 0L || below == count.toLong()) continue
            val remaining = count - below
            val delta = sum.toDouble() / below - (weighted - sum).toDouble() / remaining
            val score = below.toDouble() * remaining * delta * delta
            if (score > variance) { best = i; variance = score }
        }
        return best.coerceIn(12, 240)
    }

    private fun localThreshold(y: ByteArray, width: Int, height: Int): BooleanArray {
        val stride = width + 1
        val sums = IntArray(stride * (height + 1))
        for (row in 0 until height) {
            var acc = 0
            for (x in 0 until width) {
                acc += y[row * width + x].toInt() and 255
                sums[(row + 1) * stride + x + 1] = sums[row * stride + x + 1] + acc
            }
        }
        val radius = maxOf(8, minOf(width, height) / 19)
        return BooleanArray(width * height) { i ->
            val x = i % width
            val row = i / width
            val left = maxOf(0, x - radius)
            val right = minOf(width, x + radius + 1)
            val top = maxOf(0, row - radius)
            val bottom = minOf(height, row + radius + 1)
            val sum = sums[bottom * stride + right] - sums[bottom * stride + left] -
                sums[top * stride + right] + sums[top * stride + left]
            (y[i].toInt() and 255) + 10 < sum / ((right - left) * (bottom - top))
        }
    }

    private fun read(grid: Grid): String? {
        val points = findPatterns(grid)
        for (a in points.indices) for (b in a + 1 until points.size) for (c in b + 1 until points.size) {
            val corners = order(points[a], points[b], points[c]) ?: continue
            val (tl, tr, bl) = corners
            val sideA = tl.distance(tr)
            val sideB = tl.distance(bl)
            val module = listOf(
                measure(grid, tl, tr), measure(grid, tr, tl), measure(grid, tl, bl), measure(grid, bl, tl)
            ).filterNotNull().sorted().let { if (it.isEmpty()) (tl.module + tr.module + bl.module) / 3 else it[it.size / 2] }
            val expected = (((sideA + sideB) / (2 * module)) - 10.0) / 4.0
            if (expected !in -1.5..12.5) continue
            val guess = expected.roundToInt()
            for (version in listOf(guess, guess - 1, guess + 1, guess - 2, guess + 2).filter { it in 1..10 }) {
                val size = 17 + 4 * version
                val right = (tr.point - tl.point) / (size - 7.0)
                val down = (bl.point - tl.point) / (size - 7.0)
                val transforms = mutableListOf<(Double, Double) -> Point>()
                if (version > 1) {
                    val target = size - 6.5
                    val predicted = tl.point + (right + down) * (size - 10.0)
                    alignment(grid, predicted, right, down).forEach { align ->
                        perspective(size, target, tl.point, tr.point, bl.point, align)?.let { transforms.add(it) }
                    }
                }
                transforms += { x: Double, row: Double -> tl.point + right * (x - 3.5) + down * (row - 3.5) }
                for (transform in transforms) {
                    val bits = sample(grid, size, transform) ?: continue
                    QrPayload.read(bits, version)?.let { return it }
                    val transpose = BooleanArray(bits.size) { i -> bits[(i % size) * size + i / size] }
                    QrPayload.read(transpose, version)?.let { return it }
                }
            }
        }
        return null
    }

    private fun findPatterns(grid: Grid): List<Finder> {
        val found = mutableListOf<Finder>()
        val ends = IntArray(grid.width + 1)
        val rowStep = maxOf(1, grid.height / 600)
        for (row in 1 until grid.height - 1 step rowStep) {
            var count = 0
            var color = grid[0, row]
            for (x in 1..grid.width) {
                if (x != grid.width && grid[x, row] == color) continue
                ends[count++] = x
                if (color && count >= 5) {
                    val start = if (count == 5) 0 else ends[count - 6]
                    val runs = intArrayOf(ends[count - 5] - start, ends[count - 4] - ends[count - 5],
                        ends[count - 3] - ends[count - 4], ends[count - 2] - ends[count - 3], x - ends[count - 2])
                    val module = runs.sum() / 7.0
                    if (pattern(runs, module)) {
                        val centerX = (ends[count - 4] + ends[count - 3]) / 2.0
                        val vertical = cross(grid, centerX.toInt(), row, false, module)
                        if (vertical != null) {
                            val horizontal = cross(grid, centerX.toInt(), vertical.first.toInt(), true, vertical.second)
                            if (horizontal != null) {
                                addFinder(found, Point(horizontal.first, vertical.first), (horizontal.second + vertical.second) / 2.0)
                            }
                        }
                    }
                }
                color = !color
            }
        }
        return found.filter { it.hits >= 2 }.sortedByDescending { it.hits }.take(8)
    }

    private fun cross(grid: Grid, x: Int, y: Int, horizontal: Boolean, expected: Double): Pair<Double, Double>? {
        val max = if (horizontal) grid.width else grid.height
        val start = if (horizontal) x else y
        val fixed = if (horizontal) y else x
        val limit = (expected * 6).roundToInt().coerceAtLeast(5)
        fun dark(position: Int) = if (horizontal) grid[position, fixed] else grid[fixed, position]
        if (start !in 0 until max || !dark(start)) return null
        fun run(from: Int, step: Int, target: Boolean): Int {
            var pos = from
            while (pos in 0 until max && abs(pos - from) <= limit && dark(pos) == target) pos += step
            return abs(pos - from)
        }
        val midLeft = run(start, -1, true)
        val midRight = run(start + 1, 1, true)
        val left = run(start - midLeft, -1, false)
        val right = run(start + midRight + 1, 1, false)
        val outerLeft = run(start - midLeft - left, -1, true)
        val outerRight = run(start + midRight + right + 1, 1, true)
        val runs = intArrayOf(outerLeft, left, midLeft + midRight, right, outerRight)
        val module = runs.sum() / 7.0
        if (module !in (expected * .58)..(expected * 1.65) || !pattern(runs, module)) return null
        return (start + (midRight - midLeft + 1) / 2.0) to module
    }

    private fun pattern(runs: IntArray, module: Double): Boolean = module >= 1.0 &&
        runs.indices.all { i -> runs[i] > 0 && abs(runs[i] - module * if (i == 2) 3 else 1) < module * if (i == 2) 1.35 else .75 }

    private fun addFinder(found: MutableList<Finder>, point: Point, module: Double) {
        val previous = found.firstOrNull { (it.point - point).length() < maxOf(3.0, it.module * 1.35) &&
            module in (it.module * .65)..(it.module * 1.55) }
        if (previous != null) {
            previous.point = (previous.point * previous.hits.toDouble() + point) / (previous.hits + 1.0)
            previous.module = (previous.module * previous.hits + module) / (previous.hits + 1)
            previous.hits++
        } else if (found.size < 100) found += Finder(point, module)
    }

    private fun order(a: Finder, b: Finder, c: Finder): Triple<Finder, Finder, Finder>? {
        val ab = a.distance(b)
        val bc = b.distance(c)
        val ca = c.distance(a)
        val (tl, t1, t2) = when (maxOf(ab, bc, ca)) {
            ab -> Triple(c, a, b)
            bc -> Triple(a, b, c)
            else -> Triple(b, c, a)
        }
        val u = t1.point - tl.point
        val v = t2.point - tl.point
        val ratio = u.length() / v.length()
        if (ratio !in .58..1.73 || u.length() < 9 * tl.module || v.length() < 9 * tl.module ||
            abs(u.x * v.x + u.y * v.y) / (u.length() * v.length()) > .52) return null
        return if (u.x * v.y - u.y * v.x > 0) Triple(tl, t1, t2) else Triple(tl, t2, t1)
    }

    private fun measure(grid: Grid, from: Finder, to: Finder): Double? {
        val delta = to.point - from.point
        val unit = delta / delta.length()
        var previous = true
        var transitions = 0
        for (i in 1..(from.module * 7).roundToInt()) {
            val pixel = grid.at(from.point + unit * i.toDouble()) ?: return null
            if (pixel != previous) {
                transitions++
                previous = pixel
                if (transitions == 3) return (i - .5) / 3.5
            }
        }
        return null
    }

    private fun alignment(grid: Grid, expected: Point, right: Point, down: Point): List<Point> {
        val candidates = mutableListOf<Pair<Point, Double>>()
        for (dy in -10..10) for (dx in -10..10) {
            val center = expected + right * (dx * .5) + down * (dy * .5)
            if (grid.at(center) != true) continue
            var matches = 0
            for (y in -2..2) for (x in -2..2) {
                val target = maxOf(abs(x), abs(y)) != 1
                if (grid.at(center + right * x.toDouble() + down * y.toDouble()) == target) matches++
            }
            if (matches >= 23) candidates += center to (matches - .035 * (dx * dx + dy * dy))
        }
        return candidates.sortedByDescending { it.second }.take(4).map { it.first }
    }

    private fun sample(grid: Grid, size: Int, transform: (Double, Double) -> Point): BooleanArray? {
        val bits = BooleanArray(size * size)
        for (y in 0 until size) for (x in 0 until size) {
            bits[y * size + x] = grid.at(transform(x + .5, y + .5)) ?: return null
        }
        return bits
    }

    private fun perspective(size: Int, target: Double, tl: Point, tr: Point, bl: Point, align: Point): ((Double, Double) -> Point)? {
        val source = listOf(Point(3.5, 3.5), Point(size - 3.5, 3.5), Point(3.5, size - 3.5), Point(target, target))
        val dest = listOf(tl, tr, bl, align)
        val equations = Array(8) { DoubleArray(9) }
        for (i in source.indices) {
            val (x, y) = source[i]
            val (u, v) = dest[i]
            equations[2 * i] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u)
            equations[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v)
        }
        for (i in 0..7) {
            val pivot = (i..7).maxByOrNull { abs(equations[it][i]) } ?: return null
            val swap = equations[i]; equations[i] = equations[pivot]; equations[pivot] = swap
            val factor = equations[i][i]
            if (abs(factor) < 1e-8) return null
            for (k in i..8) equations[i][k] /= factor
            for (j in 0..7) if (j != i) {
                val coefficient = equations[j][i]
                for (k in i..8) equations[j][k] -= coefficient * equations[i][k]
            }
        }
        val p = DoubleArray(8) { equations[it][8] }
        return { x, y ->
            val d = p[6] * x + p[7] * y + 1
            Point((p[0] * x + p[1] * y + p[2]) / d, (p[3] * x + p[4] * y + p[5]) / d)
        }
    }

    private data class Point(val x: Double, val y: Double) {
        operator fun plus(other: Point) = Point(x + other.x, y + other.y)
        operator fun minus(other: Point) = Point(x - other.x, y - other.y)
        operator fun times(scale: Double) = Point(x * scale, y * scale)
        operator fun div(scale: Double) = Point(x / scale, y / scale)
        fun length() = hypot(x, y)
    }

    private data class Finder(var point: Point, var module: Double, var hits: Int = 1) {
        fun distance(other: Finder) = (point - other.point).length()
    }

    private class Grid(val width: Int, val height: Int, private val pixels: BooleanArray) {
        operator fun get(x: Int, y: Int) = pixels[y * width + x]
        fun at(point: Point): Boolean? {
            if (!point.x.isFinite() || !point.y.isFinite() || point.x < 0 || point.y < 0 || point.x >= width || point.y >= height) return null
            return get(point.x.toInt(), point.y.toInt())
        }
    }
}

private object QrPayload {
    private val eccPerBlock = arrayOf(
        intArrayOf(7, 10, 15, 20, 26, 18, 20, 24, 30, 18),
        intArrayOf(10, 16, 26, 18, 24, 16, 18, 22, 22, 26),
        intArrayOf(13, 22, 18, 26, 18, 24, 18, 22, 20, 24),
        intArrayOf(17, 28, 22, 16, 22, 28, 26, 26, 24, 28))
    private val blockCounts = arrayOf(
        intArrayOf(1, 1, 1, 1, 1, 2, 2, 2, 2, 4),
        intArrayOf(1, 1, 1, 2, 2, 4, 4, 4, 5, 5),
        intArrayOf(1, 1, 2, 2, 4, 4, 6, 6, 8, 8),
        intArrayOf(1, 1, 2, 4, 4, 4, 5, 6, 8, 8))
    private val align = arrayOf(intArrayOf(), intArrayOf(6, 18), intArrayOf(6, 22), intArrayOf(6, 26),
        intArrayOf(6, 30), intArrayOf(6, 34), intArrayOf(6, 22, 38), intArrayOf(6, 24, 42),
        intArrayOf(6, 26, 46), intArrayOf(6, 28, 50))
    private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:"

    fun read(grid: BooleanArray, version: Int): String? {
        val size = version * 4 + 17
        fun at(x: Int, y: Int) = if (grid[y * size + x]) 1 else 0
        var format = 0
        var backup = 0
        for (i in 0..14) {
            val bit = when (i) {
                in 0..5 -> at(8, i)
                6 -> at(8, 7)
                7 -> at(8, 8)
                8 -> at(7, 8)
                else -> at(14 - i, 8)
            }
            format = format or (bit shl i)
            backup = backup or ((if (i < 8) at(size - 1 - i, 8) else at(8, size - 15 + i)) shl i)
        }
        val candidates = (0..31).map { value ->
            var rem = value
            repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
            val encoded = ((value shl 10) or rem) xor 0x5412
            value to minOf(Integer.bitCount(format xor encoded), Integer.bitCount(backup xor encoded))
        }.filter { it.second <= 3 }.sortedBy { it.second }
        for ((code, _) in candidates) {
            val level = when (code shr 3) { 1 -> 0; 0 -> 1; 3 -> 2; else -> 3 }
            val packed = extract(grid, version, code and 7)
            val decoded = unpack(packed, blockCounts[level][version - 1], eccPerBlock[level][version - 1]) ?: continue
            parse(decoded, version)?.let { return it }
        }
        return null
    }

    private fun extract(grid: BooleanArray, version: Int, mask: Int): IntArray {
        val n = 17 + version * 4
        val reserved = BooleanArray(grid.size)
        fun block(left: Int, top: Int, width: Int, height: Int) {
            for (y in top until top + height) for (x in left until left + width) reserved[y * n + x] = true
        }
        block(0, 0, 9, 9); block(n - 8, 0, 8, 9); block(0, n - 8, 9, 8)
        block(6, 0, 1, n); block(0, 6, n, 1)
        val centers = align[version - 1]
        for (y in centers.indices) for (x in centers.indices) {
            if ((y == 0 && (x == 0 || x == centers.lastIndex)) || (x == 0 && y == centers.lastIndex)) continue
            block(centers[x] - 2, centers[y] - 2, 5, 5)
        }
        if (version >= 7) { block(n - 11, 0, 3, 6); block(0, n - 11, 6, 3) }
        val bytes = ArrayList<Int>()
        var bits = 0
        var count = 0
        var column = n - 1
        var up = true
        while (column > 0) {
            if (column == 6) column--
            for (i in 0 until n) for (x in column downTo column - 1) {
                val y = if (up) n - 1 - i else i
                if (reserved[y * n + x]) continue
                val flip = when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> (y / 2 + x / 3) % 2 == 0
                    5 -> x * y % 2 + x * y % 3 == 0
                    6 -> (x * y % 2 + x * y % 3) % 2 == 0
                    else -> ((x + y) % 2 + x * y % 3) % 2 == 0
                }
                bits = (bits shl 1) or if (grid[y * n + x] xor flip) 1 else 0
                if (++count == 8) { bytes += bits; count = 0; bits = 0 }
            }
            up = !up
            column -= 2
        }
        return bytes.toIntArray()
    }

    private fun unpack(bytes: IntArray, numBlocks: Int, parity: Int): ByteArray? {
        val small = bytes.size / numBlocks - parity
        if (small <= 0) return null
        val numShort = numBlocks - bytes.size % numBlocks
        val blocks = Array(numBlocks) { IntArray(small + parity + if (it >= numShort) 1 else 0) }
        var pos = 0
        for (i in 0..small) for (block in blocks) if (i < block.size - parity) block[i] = bytes[pos++]
        for (i in 0 until parity) for (block in blocks) block[block.size - parity + i] = bytes[pos++]
        val data = ByteArray(bytes.size - numBlocks * parity)
        pos = 0
        for (block in blocks) {
            if (!QrCorrections.correct(block, parity)) return null
            for (i in 0 until block.size - parity) data[pos++] = block[i].toByte()
        }
        return data
    }

    private fun parse(data: ByteArray, version: Int): String? = try {
        val result = StringBuilder()
        val input = BitReader(data)
        var encoding: Int? = null
        while (input.remaining() >= 4) {
            when (input.take(4)) {
                0 -> break
                1 -> {
                    var count = input.take(if (version < 10) 10 else 12)
                    while (count >= 3) { result.append(input.take(10).also { require(it < 1000) }.toString().padStart(3, '0')); count -= 3 }
                    if (count == 2) result.append(input.take(7).also { require(it < 100) }.toString().padStart(2, '0'))
                    if (count == 1) result.append(input.take(4).also { require(it < 10) })
                }
                2 -> {
                    var count = input.take(if (version < 10) 9 else 11)
                    while (count >= 2) {
                        val pair = input.take(11)
                        result.append(ALPHABET[pair / 45]).append(ALPHABET[pair % 45]); count -= 2
                    }
                    if (count == 1) result.append(ALPHABET[input.take(6)])
                }
                4 -> {
                    val count = input.take(if (version < 10) 8 else 16)
                    require(count <= input.remaining() / 8)
                    val bytes = ByteArray(count) { input.take(8).toByte() }
                    result.append(decodeText(bytes, encoding))
                }
                7 -> {
                    val initial = input.take(8)
                    encoding = when {
                        initial and 0x80 == 0 -> initial
                        initial and 0xC0 == 0x80 -> ((initial and 0x3F) shl 8) or input.take(8)
                        initial and 0xE0 == 0xC0 -> ((initial and 0x1F) shl 16) or input.take(16)
                        else -> throw IllegalArgumentException("Unsupported ECI")
                    }
                }
                8 -> {
                    val count = input.take(if (version < 10) 8 else 10)
                    require(count <= input.remaining() / 13)
                    val characters = ByteArray(count * 2)
                    for (i in 0 until count) {
                        val value = input.take(13)
                        val base = ((value / 0xC0) shl 8) or (value % 0xC0)
                        val sjis = base + if (base < 0x1F00) 0x8140 else 0xC140
                        characters[2 * i] = (sjis ushr 8).toByte()
                        characters[2 * i + 1] = sjis.toByte()
                    }
                    result.append(String(characters, charset("Shift_JIS")))
                }
                else -> throw IllegalArgumentException("Unsupported QR mode")
            }
        }
        result.toString().takeIf { it.isNotBlank() }
    } catch (_: IllegalArgumentException) { null }
      catch (_: IndexOutOfBoundsException) { null }
      catch (_: CharacterCodingException) { null }

    private fun decodeText(bytes: ByteArray, eci: Int?): String = when (eci) {
        3 -> bytes.toString(Charsets.ISO_8859_1)
        20 -> bytes.toString(charset("Shift_JIS"))
        26 -> Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        null -> try { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString() }
            catch (_: CharacterCodingException) { bytes.toString(Charsets.ISO_8859_1) }
        else -> throw IllegalArgumentException("Unsupported character set")
    }

    private class BitReader(private val bytes: ByteArray) {
        private var bit = 0
        fun remaining() = bytes.size * 8 - bit
        fun take(count: Int): Int {
            require(count <= remaining())
            var value = 0
            repeat(count) {
                value = (value shl 1) or ((bytes[bit / 8].toInt() ushr (7 - bit % 8)) and 1)
                bit++
            }
            return value
        }
    }
}

private object QrCorrections {
    private val exps = IntArray(512)
    private val logs = IntArray(256)

    init {
        var value = 1
        for (i in 0 until 255) {
            exps[i] = value; logs[value] = i
            value = value shl 1
            if (value and 256 != 0) value = value xor 0x11D
        }
        for (i in 255 until exps.size) exps[i] = exps[i - 255]
    }

    private fun times(a: Int, b: Int) = if (a == 0 || b == 0) 0 else exps[logs[a] + logs[b]]
    private fun over(a: Int, b: Int) = if (a == 0) 0 else exps[logs[a] + 255 - logs[b]]
    private fun syndromes(code: IntArray, parity: Int) = IntArray(parity) { i ->
        code.fold(0) { value, cell -> times(value, exps[i]) xor cell }
    }

    fun correct(code: IntArray, parity: Int): Boolean {
        val syndrome = syndromes(code, parity)
        if (syndrome.all { it == 0 }) return true
        val locator = IntArray(parity + 1).apply { this[0] = 1 }
        var prior = locator.copyOf()
        var errors = 0
        var shift = 1
        var previous = 1
        for (i in 0 until parity) {
            var delta = syndrome[i]
            for (j in 1..errors) delta = delta xor times(locator[j], syndrome[i - j])
            if (delta == 0) { shift++; continue }
            val ratio = over(delta, previous)
            val before = locator.copyOf()
            for (j in 0..parity - shift) locator[j + shift] = locator[j + shift] xor times(ratio, prior[j])
            if (2 * errors <= i) { errors = i + 1 - errors; prior = before; previous = delta; shift = 1 }
            else shift++
        }
        if (errors == 0 || errors > parity / 2) return false
        val positions = (0 until code.size).filter { p ->
            val inverse = exps[255 - (code.lastIndex - p)]
            var value = 0
            for (i in errors downTo 0) value = times(value, inverse) xor locator[i]
            value == 0
        }
        if (positions.size != errors) return false
        val matrix = Array(errors) { i -> IntArray(errors + 1) { j ->
            if (j == errors) syndrome[i] else exps[(i * (code.lastIndex - positions[j])) % 255]
        } }
        for (i in 0 until errors) {
            val pivot = (i until errors).firstOrNull { matrix[it][i] != 0 } ?: return false
            val swap = matrix[i]; matrix[i] = matrix[pivot]; matrix[pivot] = swap
            val scale = matrix[i][i]
            for (j in i..errors) matrix[i][j] = over(matrix[i][j], scale)
            for (row in 0 until errors) if (row != i) {
                val coefficient = matrix[row][i]
                for (j in i..errors) matrix[row][j] = matrix[row][j] xor times(coefficient, matrix[i][j])
            }
        }
        for (i in positions.indices) code[positions[i]] = code[positions[i]] xor matrix[i][errors]
        return syndromes(code, parity).all { it == 0 }
    }
}
