package com.inventionstudio.ai

import com.inventionstudio.canvas.BrushPreset
import com.inventionstudio.canvas.DrawingLayer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Rasterizes vector [DrawingLayer] stacks to a Base64-encoded PNG for multimodal AI analysis.
 */
interface LayerImageRasterizer {
    fun rasterizeLayersToPngBase64(
        layers: List<DrawingLayer>,
        canvasWidth: Int,
        canvasHeight: Int,
        maxLongEdge: Int = 1024,
    ): String
}

/**
 * Convenience entry point using [PureKotlinPngRasterizer] with zero platform/AWT dependencies.
 */
fun encodeLayersToPngBase64(
    layers: List<DrawingLayer>,
    canvasWidth: Int,
    canvasHeight: Int,
    maxLongEdge: Int = 1024,
): String = PureKotlinPngRasterizer().rasterizeLayersToPngBase64(
    layers = layers,
    canvasWidth = canvasWidth,
    canvasHeight = canvasHeight,
    maxLongEdge = maxLongEdge,
)

/**
 * Pure-Kotlin RGBA rasterizer and uncompressed/stored-DEFLATE PNG + Base64 encoder.
 * Works identically on Android, Desktop JVM, and Native without `java.awt`.
 */
class PureKotlinPngRasterizer(
    private val backgroundColorArgb: Long = 0xFFFFFFFFL,
) : LayerImageRasterizer {

    override fun rasterizeLayersToPngBase64(
        layers: List<DrawingLayer>,
        canvasWidth: Int,
        canvasHeight: Int,
        maxLongEdge: Int,
    ): String {
        val safeSrcW = canvasWidth.coerceAtLeast(1)
        val safeSrcH = canvasHeight.coerceAtLeast(1)
        val safeMaxEdge = maxLongEdge.coerceAtLeast(16)

        val longEdge = max(safeSrcW, safeSrcH)
        val scale = if (longEdge > safeMaxEdge) safeMaxEdge.toFloat() / longEdge.toFloat() else 1f
        val outW = (safeSrcW * scale).roundToInt().coerceAtLeast(1)
        val outH = (safeSrcH * scale).roundToInt().coerceAtLeast(1)

        val rgba = ByteArray(outW * outH * 4)
        fillBackground(rgba, outW * outH, backgroundColorArgb)

        for (layer in layers) {
            if (!layer.visible || layer.opacity <= 0f) continue
            val layerOpacity = layer.opacity.coerceIn(0f, 1f)
            for (stroke in layer.strokes) {
                if (stroke.brush == BrushPreset.ERASER) continue
                val n = stroke.pointCount
                if (n <= 0) continue

                val argb = stroke.colorArgb
                val baseAlpha = (((argb ushr 24) and 0xFFL).toFloat() / 255f) *
                    stroke.opacity.coerceIn(0f, 1f) * layerOpacity
                if (baseAlpha <= 0.002f) continue

                val r = ((argb ushr 16) and 0xFFL).toInt()
                val g = ((argb ushr 8) and 0xFFL).toInt()
                val b = (argb and 0xFFL).toInt()

                if (n == 1) {
                    val p = if (stroke.pressures.isNotEmpty()) stroke.pressures[0].coerceIn(0.1f, 1f) else 0.6f
                    val radius = max(0.75f, stroke.baseWidthPx * scale * (0.4f + 0.6f * p) * 0.5f)
                    val cx = stroke.xs[0] * scale
                    val cy = stroke.ys[0] * scale
                    drawSegment(rgba, outW, outH, cx, cy, cx, cy, radius, r, g, b, baseAlpha)
                } else {
                    for (i in 0 until n - 1) {
                        val p0 = if (i < stroke.pressures.size) stroke.pressures[i].coerceIn(0.1f, 1f) else 0.6f
                        val p1 = if (i + 1 < stroke.pressures.size) stroke.pressures[i + 1].coerceIn(0.1f, 1f) else p0
                        val avgP = (p0 + p1) * 0.5f
                        val radius = max(0.75f, stroke.baseWidthPx * scale * (0.4f + 0.6f * avgP) * 0.5f)
                        drawSegment(
                            rgba = rgba,
                            width = outW,
                            height = outH,
                            ax = stroke.xs[i] * scale,
                            ay = stroke.ys[i] * scale,
                            bx = stroke.xs[i + 1] * scale,
                            by = stroke.ys[i + 1] * scale,
                            radius = radius,
                            sr = r,
                            sg = g,
                            sb = b,
                            alpha = baseAlpha,
                        )
                    }
                }
            }
        }

        val pngBytes = encodeRgbaToPng(rgba, outW, outH)
        return encodeBase64(pngBytes)
    }

    private fun fillBackground(rgba: ByteArray, pixelCount: Int, argb: Long) {
        val a = ((argb ushr 24) and 0xFFL).toByte()
        val r = ((argb ushr 16) and 0xFFL).toByte()
        val g = ((argb ushr 8) and 0xFFL).toByte()
        val b = (argb and 0xFFL).toByte()
        var idx = 0
        for (i in 0 until pixelCount) {
            rgba[idx] = r
            rgba[idx + 1] = g
            rgba[idx + 2] = b
            rgba[idx + 3] = a
            idx += 4
        }
    }

    private fun drawSegment(
        rgba: ByteArray,
        width: Int,
        height: Int,
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
        radius: Float,
        sr: Int,
        sg: Int,
        sb: Int,
        alpha: Float,
    ) {
        if (!ax.isFinite() || !ay.isFinite() || !bx.isFinite() || !by.isFinite()) return

        val pad = radius + 1.0f
        val minX = max(0, floor(min(ax, bx) - pad).toInt())
        val maxX = min(width - 1, ceil(max(ax, bx) + pad).toInt())
        val minY = max(0, floor(min(ay, by) - pad).toInt())
        val maxY = min(height - 1, ceil(max(ay, by) + pad).toInt())
        if (minX > maxX || minY > maxY) return

        val abx = bx - ax
        val aby = by - ay
        val abLenSq = abx * abx + aby * aby
        val outerR = radius + 0.75f
        val outerRSq = outerR * outerR

        for (py in minY..maxY) {
            val cy = py + 0.5f
            for (px in minX..maxX) {
                val cx = px + 0.5f
                val distSq = if (abLenSq <= 1e-6f) {
                    val dx = cx - ax
                    val dy = cy - ay
                    dx * dx + dy * dy
                } else {
                    val t = (((cx - ax) * abx + (cy - ay) * aby) / abLenSq).coerceIn(0f, 1f)
                    val projX = ax + t * abx
                    val projY = ay + t * aby
                    val dx = cx - projX
                    val dy = cy - projY
                    dx * dx + dy * dy
                }

                if (distSq >= outerRSq) continue
                val dist = sqrt(distSq)
                val coverage = ((outerR - dist) / 1.5f).coerceIn(0f, 1f)
                val srcA = alpha * coverage
                if (srcA <= 0.002f) continue

                val offset = (py * width + px) * 4
                val dstR = rgba[offset].toInt() and 0xFF
                val dstG = rgba[offset + 1].toInt() and 0xFF
                val dstB = rgba[offset + 2].toInt() and 0xFF
                val dstA = (rgba[offset + 3].toInt() and 0xFF) / 255f

                val outA = srcA + dstA * (1f - srcA)
                if (outA > 1e-5f) {
                    val invOutA = 1f / outA
                    val outR = ((sr * srcA + dstR * dstA * (1f - srcA)) * invOutA).roundToInt().coerceIn(0, 255)
                    val outG = ((sg * srcA + dstG * dstA * (1f - srcA)) * invOutA).roundToInt().coerceIn(0, 255)
                    val outB = ((sb * srcA + dstB * dstA * (1f - srcA)) * invOutA).roundToInt().coerceIn(0, 255)
                    rgba[offset] = outR.toByte()
                    rgba[offset + 1] = outG.toByte()
                    rgba[offset + 2] = outB.toByte()
                    rgba[offset + 3] = (outA * 255f).roundToInt().coerceIn(0, 255).toByte()
                }
            }
        }
    }

    internal fun encodeRgbaToPng(rgba: ByteArray, width: Int, height: Int): ByteArray {
        val scanlineStride = 1 + width * 4
        val rawImage = ByteArray(scanlineStride * height)
        for (y in 0 until height) {
            val dstRow = y * scanlineStride
            rawImage[dstRow] = 0 // Filter type 0 (None)
            rgba.copyInto(
                destination = rawImage,
                destinationOffset = dstRow + 1,
                startIndex = y * width * 4,
                endIndex = (y + 1) * width * 4,
            )
        }

        val zlibStream = wrapStoredDeflateZlib(rawImage)

        // PNG signature (8) + IHDR (25) + IDAT (12 + zlibStream.size) + IEND (12)
        val totalLen = 8 + 25 + 12 + zlibStream.size + 12
        val out = ByteArray(totalLen)
        var pos = 0

        // PNG magic header: 89 50 4E 47 0D 0A 1A 0A
        for (b in PNG_SIGNATURE) out[pos++] = b

        // IHDR
        val ihdrData = ByteArray(13)
        writeIntBE(ihdrData, 0, width)
        writeIntBE(ihdrData, 4, height)
        ihdrData[8] = 8 // bit depth
        ihdrData[9] = 6 // color type: RGBA
        ihdrData[10] = 0 // compression
        ihdrData[11] = 0 // filter
        ihdrData[12] = 0 // interlace
        pos = writeChunk(out, pos, CHUNK_IHDR, ihdrData)

        // IDAT
        pos = writeChunk(out, pos, CHUNK_IDAT, zlibStream)

        // IEND
        writeChunk(out, pos, CHUNK_IEND, EMPTY_BYTES)

        return out
    }

    private fun wrapStoredDeflateZlib(data: ByteArray): ByteArray {
        val maxBlock = 65535
        val blockCount = if (data.isEmpty()) 1 else (data.size + maxBlock - 1) / maxBlock
        val out = ByteArray(2 + data.size + blockCount * 5 + 4)
        var pos = 0

        // Zlib header: CMF=0x78 (deflate, 32K window), FLG=0x01 (no dict, FCHECK valid: (0x78*256 + 0x01) % 31 == 0)
        out[pos++] = 0x78
        out[pos++] = 0x01

        var offset = 0
        for (blockIdx in 0 until blockCount) {
            val remaining = data.size - offset
            val len = min(maxBlock, remaining)
            val isLast = blockIdx == blockCount - 1
            out[pos++] = if (isLast) 0x01 else 0x00
            // LEN (little-endian 16-bit)
            out[pos++] = (len and 0xFF).toByte()
            out[pos++] = ((len ushr 8) and 0xFF).toByte()
            // NLEN (one's complement of LEN, little-endian 16-bit)
            val nlen = len.inv() and 0xFFFF
            out[pos++] = (nlen and 0xFF).toByte()
            out[pos++] = ((nlen ushr 8) and 0xFF).toByte()

            if (len > 0) {
                data.copyInto(out, destinationOffset = pos, startIndex = offset, endIndex = offset + len)
                pos += len
                offset += len
            }
        }

        val adler = adler32(data)
        writeIntBE(out, pos, adler)
        return out
    }

    private fun writeChunk(out: ByteArray, startPos: Int, typeBytes: ByteArray, data: ByteArray): Int {
        var pos = startPos
        writeIntBE(out, pos, data.size)
        pos += 4
        val crcStart = pos
        for (b in typeBytes) out[pos++] = b
        if (data.isNotEmpty()) {
            data.copyInto(out, destinationOffset = pos)
            pos += data.size
        }
        val crc = crc32(out, crcStart, 4 + data.size)
        writeIntBE(out, pos, crc)
        return pos + 4
    }

    private fun writeIntBE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value ushr 24) and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 3] = (value and 0xFF).toByte()
    }

    private fun adler32(data: ByteArray): Int {
        var s1 = 1L
        var s2 = 0L
        for (b in data) {
            s1 = (s1 + (b.toInt() and 0xFF)) % 65521L
            s2 = (s2 + s1) % 65521L
        }
        return ((s2 shl 16) or s1).toInt()
    }

    private fun crc32(data: ByteArray, offset: Int, length: Int): Int {
        var c = 0xFFFFFFFFL
        for (i in offset until offset + length) {
            val idx = ((c xor (data[i].toLong() and 0xFFL)) and 0xFFL).toInt()
            c = CRC32_TABLE[idx] xor (c ushr 8)
        }
        return (c xor 0xFFFFFFFFL).toInt()
    }

    private fun encodeBase64(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val sb = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val hasB1 = i + 1 < bytes.size
            val hasB2 = i + 2 < bytes.size
            val b1 = if (hasB1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) bytes[i + 2].toInt() and 0xFF else 0

            val triplet = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(BASE64_ALPHABET[(triplet ushr 18) and 0x3F])
            sb.append(BASE64_ALPHABET[(triplet ushr 12) and 0x3F])
            sb.append(if (hasB1) BASE64_ALPHABET[(triplet ushr 6) and 0x3F] else '=')
            sb.append(if (hasB2) BASE64_ALPHABET[triplet and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    companion object {
        private val PNG_SIGNATURE = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        )
        private val CHUNK_IHDR = byteArrayOf('I'.code.toByte(), 'H'.code.toByte(), 'D'.code.toByte(), 'R'.code.toByte())
        private val CHUNK_IDAT = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), 'A'.code.toByte(), 'T'.code.toByte())
        private val CHUNK_IEND = byteArrayOf('I'.code.toByte(), 'E'.code.toByte(), 'N'.code.toByte(), 'D'.code.toByte())
        private val EMPTY_BYTES = ByteArray(0)
        private const val BASE64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

        private val CRC32_TABLE: LongArray = LongArray(256) { n ->
            var c = n.toLong()
            repeat(8) {
                c = if ((c and 1L) != 0L) 0xEDB88320L xor (c ushr 1) else (c ushr 1)
            }
            c
        }
    }
}
