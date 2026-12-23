package io.github.nikhil914.waze

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
private const val CHANNELS = 4

/** An 8 bit RGBA picture. Android and the desktop share no image library, so this reads and writes PNG itself. */
internal class Png(val width: Int, val height: Int, private val pixels: ByteArray) {

    /** Averages the area under each new pixel. Colours are weighted by alpha, so edges stay clean. */
    fun resize(newWidth: Int, newHeight: Int): Png {
        val columns = weights(width, newWidth)
        val rows = weights(height, newHeight)
        val out = ByteArray(newWidth * newHeight * CHANNELS)
        var target = 0
        for (row in rows) {
            for (column in columns) {
                var red = 0.0
                var green = 0.0
                var blue = 0.0
                var alpha = 0.0
                for ((y, rowWeight) in row) {
                    for ((x, columnWeight) in column) {
                        val source = (y * width + x) * CHANNELS
                        val weight = rowWeight * columnWeight * (pixels[source + 3].toInt() and 0xFF)
                        red += weight * (pixels[source].toInt() and 0xFF)
                        green += weight * (pixels[source + 1].toInt() and 0xFF)
                        blue += weight * (pixels[source + 2].toInt() and 0xFF)
                        alpha += weight
                    }
                }
                if (alpha > 0) {
                    out[target] = (red / alpha).roundToInt().toByte()
                    out[target + 1] = (green / alpha).roundToInt().toByte()
                    out[target + 2] = (blue / alpha).roundToInt().toByte()
                    out[target + 3] = alpha.roundToInt().coerceAtMost(255).toByte()
                }
                target += CHANNELS
            }
        }
        return Png(newWidth, newHeight, out)
    }

    fun encode(): ByteArray {
        val stride = width * CHANNELS
        val raw = ByteArray((stride + 1) * height)
        for (y in 0 until height) pixels.copyInto(raw, y * (stride + 1) + 1, y * stride, (y + 1) * stride)

        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        deflater.setInput(raw)
        deflater.finish()
        val compressed = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (!deflater.finished()) compressed.write(buffer, 0, deflater.deflate(buffer))
        deflater.end()

        val header = ByteBuffer.allocate(13).putInt(width).putInt(height).put(8).put(6).put(0).put(0).put(0).array()
        val out = ByteArrayOutputStream()
        DataOutputStream(out).apply {
            write(SIGNATURE)
            chunk("IHDR", header)
            chunk("IDAT", compressed.toByteArray())
            chunk("IEND", ByteArray(0))
        }
        return out.toByteArray()
    }

    companion object {
        fun decode(data: ByteArray): Png {
            require(data.size > 33 && data.copyOf(8).contentEquals(SIGNATURE)) { "Not a PNG file" }
            val input = ByteBuffer.wrap(data)
            val width = input.getInt(16)
            val height = input.getInt(20)
            require(data[24].toInt() == 8 && data[25].toInt() == 6 && data[28].toInt() == 0) {
                "Only 8 bit RGBA PNG files without interlacing are supported"
            }

            val compressed = ByteArrayOutputStream()
            var position = 8
            while (position + 8 <= data.size) {
                val length = input.getInt(position)
                if (String(data, position + 4, 4, Charsets.US_ASCII) == "IDAT") compressed.write(data, position + 8, length)
                position += length + 12
            }

            val stride = width * CHANNELS
            val raw = ByteArray((stride + 1) * height)
            val inflater = Inflater()
            inflater.setInput(compressed.toByteArray())
            var read = 0
            while (read < raw.size) {
                val count = inflater.inflate(raw, read, raw.size - read)
                require(count > 0) { "Damaged PNG file" }
                read += count
            }
            inflater.end()
            return Png(width, height, unfilter(raw, stride, height))
        }
    }
}

private fun unfilter(raw: ByteArray, stride: Int, height: Int): ByteArray {
    val out = ByteArray(stride * height)
    for (y in 0 until height) {
        val filter = raw[y * (stride + 1)].toInt()
        for (x in 0 until stride) {
            val left = if (x >= CHANNELS) out[y * stride + x - CHANNELS].toInt() and 0xFF else 0
            val up = if (y > 0) out[(y - 1) * stride + x].toInt() and 0xFF else 0
            val upLeft = if (y > 0 && x >= CHANNELS) out[(y - 1) * stride + x - CHANNELS].toInt() and 0xFF else 0
            val prediction = when (filter) {
                0 -> 0
                1 -> left
                2 -> up
                3 -> (left + up) / 2
                4 -> paeth(left, up, upLeft)
                else -> throw IllegalArgumentException("Damaged PNG file")
            }
            out[y * stride + x] = (raw[y * (stride + 1) + 1 + x] + prediction).toByte()
        }
    }
    return out
}

private fun paeth(left: Int, up: Int, upLeft: Int): Int {
    val estimate = left + up - upLeft
    val toLeft = abs(estimate - left)
    val toUp = abs(estimate - up)
    val toUpLeft = abs(estimate - upLeft)
    return if (toLeft <= toUp && toLeft <= toUpLeft) left else if (toUp <= toUpLeft) up else upLeft
}

private fun DataOutputStream.chunk(type: String, data: ByteArray) {
    val name = type.toByteArray(Charsets.US_ASCII)
    val crc = CRC32().apply {
        update(name)
        update(data)
    }
    writeInt(data.size)
    write(name)
    write(data)
    writeInt(crc.value.toInt())
}

/** For each new pixel, the old pixels it covers and their share. Blends neighbours when it enlarges. */
private fun weights(from: Int, to: Int): List<List<Pair<Int, Double>>> {
    val ratio = from.toDouble() / to
    val radius = max(1.0, ratio)
    return List(to) { index ->
        val centre = (index + 0.5) * ratio - 0.5
        val covered = (kotlin.math.floor(centre - radius).toInt()..kotlin.math.ceil(centre + radius).toInt())
            .map { min(max(it, 0), from - 1) to max(0.0, 1 - abs(it - centre) / radius) }
            .filter { it.second > 0 }
        val total = covered.sumOf { it.second }
        covered.map { (pixel, weight) -> pixel to weight / total }
    }
}
