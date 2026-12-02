package com.example.albumassistant.ui.components

import android.media.MediaFormat
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import kotlin.math.atan2
import kotlin.math.roundToInt

/**
 * 纯 Kotlin MP4/ISOBMFF 视频轨道零依赖解复用器：
 * - 当设备内置 `MediaExtractor`（`MPEG4Extractor`）因 `iso5` / `elst` / `ctts` B帧等容器兼容问题
 *   报错或返回 `trackCount = 0` 时，直接解析 `moov -> trak -> mdia -> minf -> stbl` 并按样本流式读取 `mdat`；
 * - 支持 H.264 (`avcC`) 与 H.265/HEVC (`hvcC`)，将长度前缀 NAL 单元就地转换为 Annex-B (`00 00 00 01`) 供 `MediaCodec` 解码。
 */
internal object Mp4RawTrackParser {

    data class SampleEntry(
        val fileOffset: Long,
        val size: Int,
        val ptsUs: Long,
        val isSync: Boolean
    )

    data class ParsedVideoTrack(
        val mime: String,
        val width: Int,
        val height: Int,
        val rotationDegrees: Int,
        val durationMs: Long,
        val nalLengthSize: Int,
        val csd0: ByteArray,
        val csd1: ByteArray?,
        val samples: List<SampleEntry>
    ) {
        fun toMediaFormat(): MediaFormat {
            return MediaFormat.createVideoFormat(mime, width, height).apply {
                setByteBuffer("csd-0", ByteBuffer.wrap(csd0))
                if (csd1 != null) {
                    setByteBuffer("csd-1", ByteBuffer.wrap(csd1))
                }
                if (durationMs > 0L) {
                    setLong(MediaFormat.KEY_DURATION, durationMs * 1000L)
                }
                if (rotationDegrees != 0) {
                    setInteger(MediaFormat.KEY_ROTATION, rotationDegrees)
                }
            }
        }
    }

    private data class BoxSlice(
        val type: String,
        val start: Int,
        val headerSize: Int,
        val end: Int
    )

    fun parseVideoTrack(file: File): ParsedVideoTrack? {
        if (!file.isFile || !file.canRead() || file.length() < 32L) return null
        val moovBytes = readMoovBox(file) ?: return null
        return parseVideoTrackFromMoovBytes(moovBytes)
    }

    /**
     * 从文件流定位并读取顶层 `moov` box（不将大体积 `mdat` 读入内存）。
     */
    internal fun readMoovBox(file: File): ByteArray? {
        RandomAccessFile(file, "r").use { raf ->
            val len = raf.length()
            var pos = 0L
            val hdr = ByteArray(16)
            while (pos + 8L <= len) {
                raf.seek(pos)
                if (raf.read(hdr, 0, 8) < 8) break
                val sz32 = readUInt32(hdr, 0)
                val type = String(hdr, 4, 4, Charsets.US_ASCII)
                val boxSize: Long = when (sz32) {
                    0L -> len - pos
                    1L -> {
                        if (pos + 16L > len || raf.read(hdr, 8, 8) < 8) break
                        readInt64(hdr, 8)
                    }
                    else -> sz32
                }
                if (boxSize < 8L || pos + boxSize > len) break
                if (type == "moov") {
                    if (boxSize > 16L * 1024L * 1024L) return null
                    val out = ByteArray(boxSize.toInt())
                    raf.seek(pos)
                    raf.readFully(out)
                    return out
                }
                pos += boxSize
            }
        }
        return null
    }

    internal fun parseVideoTrackFromMoovBytes(moov: ByteArray): ParsedVideoTrack? {
        val moovSlice = readBoxAt(moov, 0, moov.size) ?: return null
        if (moovSlice.type != "moov") return null
        val traks = listChildren(moov, moovSlice.start + moovSlice.headerSize, moovSlice.end)
            .filter { it.type == "trak" }

        for (trak in traks) {
            val trakChildren = listChildren(moov, trak.start + trak.headerSize, trak.end)
            val tkhd = trakChildren.firstOrNull { it.type == "tkhd" }
            val mdia = trakChildren.firstOrNull { it.type == "mdia" } ?: continue
            val mdiaChildren = listChildren(moov, mdia.start + mdia.headerSize, mdia.end)
            val hdlr = mdiaChildren.firstOrNull { it.type == "hdlr" } ?: continue
            val hdlrTypeOff = hdlr.start + hdlr.headerSize + 8
            if (hdlrTypeOff + 4 > hdlr.end) continue
            val handler = String(moov, hdlrTypeOff, 4, Charsets.US_ASCII)
            if (handler != "vide") continue

            val mdhd = mdiaChildren.firstOrNull { it.type == "mdhd" } ?: continue
            val (timescale, mdhdDuration) = parseMdhd(moov, mdhd) ?: continue
            val rotation = tkhd?.let { parseTkhdRotation(moov, it) } ?: 0

            val minf = mdiaChildren.firstOrNull { it.type == "minf" } ?: continue
            val stbl = listChildren(moov, minf.start + minf.headerSize, minf.end)
                .firstOrNull { it.type == "stbl" } ?: continue
            val stblChildren = listChildren(moov, stbl.start + stbl.headerSize, stbl.end)

            val stsd = stblChildren.firstOrNull { it.type == "stsd" } ?: continue
            val codecCfg = parseStsdVideoConfig(moov, stsd) ?: continue

            val stsz = stblChildren.firstOrNull { it.type == "stsz" } ?: continue
            val sampleSizes = parseStsz(moov, stsz) ?: continue
            if (sampleSizes.isEmpty()) continue

            val stsc = stblChildren.firstOrNull { it.type == "stsc" } ?: continue
            val stco = stblChildren.firstOrNull { it.type == "stco" }
            val co64 = stblChildren.firstOrNull { it.type == "co64" }
            val chunkOffsets = when {
                stco != null -> parseStco(moov, stco)
                co64 != null -> parseCo64(moov, co64)
                else -> null
            } ?: continue
            val sampleOffsets = computeSampleOffsets(moov, stsc, chunkOffsets, sampleSizes) ?: continue

            val stts = stblChildren.firstOrNull { it.type == "stts" } ?: continue
            val dtsTicks = parseStts(moov, stts, sampleSizes.size) ?: continue
            val ctts = stblChildren.firstOrNull { it.type == "ctts" }
            val ctsTicks = if (ctts != null) parseCtts(moov, ctts, sampleSizes.size) else LongArray(sampleSizes.size)

            val stss = stblChildren.firstOrNull { it.type == "stss" }
            val syncSet = if (stss != null) parseStss(moov, stss) else null

            val totalSamples = sampleSizes.size
            val samples = ArrayList<SampleEntry>(totalSamples)
            var minPtsTicks = Long.MAX_VALUE
            val rawPts = LongArray(totalSamples)
            for (i in 0 until totalSamples) {
                val p = dtsTicks[i] + ctsTicks[i]
                rawPts[i] = p
                if (p < minPtsTicks) minPtsTicks = p
            }
            val ptsShift = if (minPtsTicks < 0L) -minPtsTicks else 0L
            for (i in 0 until totalSamples) {
                val ptsUs = ((rawPts[i] + ptsShift) * 1_000_000L) / timescale.coerceAtLeast(1L)
                val isSync = syncSet?.contains(i) ?: (i == 0)
                samples.add(
                    SampleEntry(
                        fileOffset = sampleOffsets[i],
                        size = sampleSizes[i],
                        ptsUs = ptsUs,
                        isSync = isSync
                    )
                )
            }

            val durMs = if (mdhdDuration > 0L) {
                (mdhdDuration * 1000L) / timescale.coerceAtLeast(1L)
            } else if (samples.isNotEmpty()) {
                (samples.maxOf { it.ptsUs } / 1000L).coerceAtLeast(1L)
            } else 0L

            return ParsedVideoTrack(
                mime = codecCfg.mime,
                width = codecCfg.width,
                height = codecCfg.height,
                rotationDegrees = rotation,
                durationMs = durMs,
                nalLengthSize = codecCfg.nalLengthSize,
                csd0 = codecCfg.csd0,
                csd1 = codecCfg.csd1,
                samples = samples
            )
        }
        return null
    }

    /**
     * 将长度前缀（AVCC/HVCC）sample 载荷就地替换为 Annex-B start code (`00 00 00 01`)。
     */
    fun convertLengthPrefixedToAnnexB(sampleBytes: ByteArray, nalLengthSize: Int): ByteArray {
        val lenBytes = nalLengthSize.coerceIn(1, 4)
        if (lenBytes == 4) {
            var pos = 0
            while (pos + 4 <= sampleBytes.size) {
                val nalLen = readUInt32(sampleBytes, pos).toInt()
                if (nalLen <= 0 || pos + 4 + nalLen > sampleBytes.size) break
                sampleBytes[pos] = 0
                sampleBytes[pos + 1] = 0
                sampleBytes[pos + 2] = 0
                sampleBytes[pos + 3] = 1
                pos += 4 + nalLen
            }
            return sampleBytes
        }
        val out = ArrayList<Byte>(sampleBytes.size + 16)
        var pos = 0
        while (pos + lenBytes <= sampleBytes.size) {
            var nalLen = 0
            for (k in 0 until lenBytes) {
                nalLen = (nalLen shl 8) or (sampleBytes[pos + k].toInt() and 0xFF)
            }
            pos += lenBytes
            if (nalLen <= 0 || pos + nalLen > sampleBytes.size) break
            out.add(0); out.add(0); out.add(0); out.add(1)
            for (k in 0 until nalLen) out.add(sampleBytes[pos + k])
            pos += nalLen
        }
        return if (out.isEmpty()) sampleBytes else out.toByteArray()
    }

    private data class StsdVideoConfig(
        val mime: String,
        val width: Int,
        val height: Int,
        val nalLengthSize: Int,
        val csd0: ByteArray,
        val csd1: ByteArray?
    )

    private fun readBoxAt(data: ByteArray, pos: Int, limit: Int): BoxSlice? {
        if (pos + 8 > limit) return null
        val sz32 = readUInt32(data, pos)
        val type = String(data, pos + 4, 4, Charsets.US_ASCII)
        val hdrSize: Int
        val size: Long
        when (sz32) {
            0L -> {
                hdrSize = 8
                size = (limit - pos).toLong()
            }
            1L -> {
                if (pos + 16 > limit) return null
                hdrSize = 16
                size = readInt64(data, pos + 8)
            }
            else -> {
                hdrSize = 8
                size = sz32
            }
        }
        if (size < hdrSize || pos + size > limit) return null
        return BoxSlice(type, pos, hdrSize, (pos + size).toInt())
    }

    private fun listChildren(data: ByteArray, start: Int, end: Int): List<BoxSlice> {
        val out = ArrayList<BoxSlice>()
        var p = start
        while (p + 8 <= end) {
            val child = readBoxAt(data, p, end) ?: break
            out.add(child)
            if (child.end <= p) break
            p = child.end
        }
        return out
    }

    private fun parseMdhd(data: ByteArray, box: BoxSlice): Pair<Long, Long>? {
        val body = box.start + box.headerSize
        if (body + 24 > box.end) return null
        val version = data[body].toInt() and 0xFF
        return if (version == 0) {
            val ts = readUInt32(data, body + 12)
            val dur = readUInt32(data, body + 16)
            ts to dur
        } else {
            if (body + 32 > box.end) return null
            val ts = readUInt32(data, body + 20)
            val dur = readInt64(data, body + 24)
            ts to dur
        }
    }

    private fun parseTkhdRotation(data: ByteArray, box: BoxSlice): Int {
        val body = box.start + box.headerSize
        if (body + 4 > box.end) return 0
        val version = data[body].toInt() and 0xFF
        val matrixOff = body + if (version == 1) 52 else 40
        if (matrixOff + 36 > box.end) return 0
        val a = readInt32(data, matrixOff) / 65536.0
        val b = readInt32(data, matrixOff + 4) / 65536.0
        if (a == 0.0 && b == 0.0) return 0
        val deg = Math.toDegrees(atan2(b, a)).roundToInt()
        return ((deg % 360) + 360) % 360
    }

    private fun parseStsdVideoConfig(data: ByteArray, box: BoxSlice): StsdVideoConfig? {
        val body = box.start + box.headerSize
        if (body + 8 > box.end) return null
        val entry = readBoxAt(data, body + 8, box.end) ?: return null
        val eBody = entry.start + entry.headerSize
        // VisualSampleEntry: 6 reserved + 2 data_ref_idx + 16 predefined/reserved + 2 width + 2 height + ... = 78 bytes before sub-boxes
        if (eBody + 78 > entry.end) return null
        val width = readUInt16(data, eBody + 24)
        val height = readUInt16(data, eBody + 26)
        if (width <= 0 || height <= 0) return null
        val subBoxes = listChildren(data, eBody + 78, entry.end)

        if (entry.type == "avc1" || entry.type == "avc3") {
            val avcC = subBoxes.firstOrNull { it.type == "avcC" } ?: return null
            val p = avcC.start + avcC.headerSize
            if (p + 7 > avcC.end) return null
            val nalLenSize = (data[p + 4].toInt() and 0x03) + 1
            var cur = p + 6
            val spsCount = data[p + 5].toInt() and 0x1F
            val spsOut = ArrayList<Byte>()
            for (i in 0 until spsCount) {
                if (cur + 2 > avcC.end) return null
                val slen = readUInt16(data, cur); cur += 2
                if (cur + slen > avcC.end) return null
                spsOut.add(0); spsOut.add(0); spsOut.add(0); spsOut.add(1)
                for (k in 0 until slen) spsOut.add(data[cur + k])
                cur += slen
            }
            val ppsOut = ArrayList<Byte>()
            if (cur < avcC.end) {
                val ppsCount = data[cur++].toInt() and 0xFF
                for (i in 0 until ppsCount) {
                    if (cur + 2 > avcC.end) break
                    val plen = readUInt16(data, cur); cur += 2
                    if (cur + plen > avcC.end) break
                    ppsOut.add(0); ppsOut.add(0); ppsOut.add(0); ppsOut.add(1)
                    for (k in 0 until plen) ppsOut.add(data[cur + k])
                    cur += plen
                }
            }
            if (spsOut.isEmpty()) return null
            return StsdVideoConfig(
                mime = "video/avc",
                width = width,
                height = height,
                nalLengthSize = nalLenSize,
                csd0 = spsOut.toByteArray(),
                csd1 = ppsOut.takeIf { it.isNotEmpty() }?.toByteArray()
            )
        }

        if (entry.type == "hvc1" || entry.type == "hev1") {
            val hvcC = subBoxes.firstOrNull { it.type == "hvcC" } ?: return null
            val p = hvcC.start + hvcC.headerSize
            if (p + 23 > hvcC.end) return null
            val nalLenSize = (data[p + 21].toInt() and 0x03) + 1
            val numArrays = data[p + 22].toInt() and 0xFF
            var cur = p + 23
            val csd = ArrayList<Byte>()
            for (a in 0 until numArrays) {
                if (cur + 3 > hvcC.end) break
                cur += 1 // array_completeness + NAL_unit_type
                val numNalus = readUInt16(data, cur); cur += 2
                for (n in 0 until numNalus) {
                    if (cur + 2 > hvcC.end) break
                    val nlen = readUInt16(data, cur); cur += 2
                    if (cur + nlen > hvcC.end) break
                    csd.add(0); csd.add(0); csd.add(0); csd.add(1)
                    for (k in 0 until nlen) csd.add(data[cur + k])
                    cur += nlen
                }
            }
            if (csd.isEmpty()) return null
            return StsdVideoConfig(
                mime = "video/hevc",
                width = width,
                height = height,
                nalLengthSize = nalLenSize,
                csd0 = csd.toByteArray(),
                csd1 = null
            )
        }

        return null
    }

    private fun parseStsz(data: ByteArray, box: BoxSlice): IntArray? {
        val body = box.start + box.headerSize
        if (body + 12 > box.end) return null
        val constSize = readUInt32(data, body + 4).toInt()
        val count = readUInt32(data, body + 8).toInt()
        if (count <= 0 || count > 500_000) return null
        if (constSize > 0) return IntArray(count) { constSize }
        if (body + 12 + count * 4 > box.end) return null
        return IntArray(count) { i -> readUInt32(data, body + 12 + i * 4).toInt().coerceAtLeast(0) }
    }

    private fun parseStco(data: ByteArray, box: BoxSlice): LongArray? {
        val body = box.start + box.headerSize
        if (body + 8 > box.end) return null
        val count = readUInt32(data, body + 4).toInt()
        if (count <= 0 || body + 8 + count * 4 > box.end) return null
        return LongArray(count) { i -> readUInt32(data, body + 8 + i * 4) }
    }

    private fun parseCo64(data: ByteArray, box: BoxSlice): LongArray? {
        val body = box.start + box.headerSize
        if (body + 8 > box.end) return null
        val count = readUInt32(data, body + 4).toInt()
        if (count <= 0 || body + 8 + count * 8 > box.end) return null
        return LongArray(count) { i -> readInt64(data, body + 8 + i * 8) }
    }

    private fun computeSampleOffsets(
        data: ByteArray,
        stscBox: BoxSlice,
        chunkOffsets: LongArray,
        sampleSizes: IntArray
    ): LongArray? {
        val body = stscBox.start + stscBox.headerSize
        if (body + 8 > stscBox.end) return null
        val entryCount = readUInt32(data, body + 4).toInt()
        if (entryCount <= 0 || body + 8 + entryCount * 12 > stscBox.end) return null
        val firstChunks = IntArray(entryCount)
        val samplesPerChunk = IntArray(entryCount)
        for (i in 0 until entryCount) {
            firstChunks[i] = readUInt32(data, body + 8 + i * 12).toInt()
            samplesPerChunk[i] = readUInt32(data, body + 12 + i * 12).toInt()
        }

        val total = sampleSizes.size
        val offsets = LongArray(total)
        var sampleIdx = 0
        var ruleIdx = 0
        for (chunkIdx in chunkOffsets.indices) {
            val chunkNum1 = chunkIdx + 1
            while (ruleIdx + 1 < entryCount && chunkNum1 >= firstChunks[ruleIdx + 1]) {
                ruleIdx++
            }
            val countInChunk = samplesPerChunk[ruleIdx].coerceAtLeast(0)
            var fileOff = chunkOffsets[chunkIdx]
            for (k in 0 until countInChunk) {
                if (sampleIdx >= total) break
                offsets[sampleIdx] = fileOff
                fileOff += sampleSizes[sampleIdx]
                sampleIdx++
            }
            if (sampleIdx >= total) break
        }
        return if (sampleIdx == total) offsets else null
    }

    private fun parseStts(data: ByteArray, box: BoxSlice, totalSamples: Int): LongArray? {
        val body = box.start + box.headerSize
        if (body + 8 > box.end) return null
        val entryCount = readUInt32(data, body + 4).toInt()
        if (entryCount <= 0 || body + 8 + entryCount * 8 > box.end) return null
        val dts = LongArray(totalSamples)
        var sIdx = 0
        var acc = 0L
        for (i in 0 until entryCount) {
            val cnt = readUInt32(data, body + 8 + i * 8).toInt()
            val delta = readUInt32(data, body + 12 + i * 8)
            for (k in 0 until cnt) {
                if (sIdx >= totalSamples) break
                dts[sIdx++] = acc
                acc += delta
            }
            if (sIdx >= totalSamples) break
        }
        while (sIdx < totalSamples) {
            dts[sIdx++] = acc
        }
        return dts
    }

    private fun parseCtts(data: ByteArray, box: BoxSlice, totalSamples: Int): LongArray {
        val body = box.start + box.headerSize
        if (body + 8 > box.end) return LongArray(totalSamples)
        val version = data[body].toInt() and 0xFF
        val entryCount = readUInt32(data, body + 4).toInt()
        if (entryCount <= 0 || body + 8 + entryCount * 8 > box.end) return LongArray(totalSamples)
        val cts = LongArray(totalSamples)
        var sIdx = 0
        for (i in 0 until entryCount) {
            val cnt = readUInt32(data, body + 8 + i * 8).toInt()
            val off = if (version == 1) readInt32(data, body + 12 + i * 8).toLong() else readUInt32(data, body + 12 + i * 8)
            for (k in 0 until cnt) {
                if (sIdx >= totalSamples) break
                cts[sIdx++] = off
            }
            if (sIdx >= totalSamples) break
        }
        return cts
    }

    private fun parseStss(data: ByteArray, box: BoxSlice): Set<Int> {
        val body = box.start + box.headerSize
        if (body + 8 > box.end) return emptySet()
        val cnt = readUInt32(data, body + 4).toInt()
        if (cnt <= 0 || body + 8 + cnt * 4 > box.end) return emptySet()
        val set = HashSet<Int>(cnt)
        for (i in 0 until cnt) {
            set.add((readUInt32(data, body + 8 + i * 4).toInt() - 1).coerceAtLeast(0))
        }
        return set
    }

    private fun readUInt16(data: ByteArray, off: Int): Int {
        return ((data[off].toInt() and 0xFF) shl 8) or (data[off + 1].toInt() and 0xFF)
    }

    private fun readInt32(data: ByteArray, off: Int): Int {
        return ((data[off].toInt() and 0xFF) shl 24) or
            ((data[off + 1].toInt() and 0xFF) shl 16) or
            ((data[off + 2].toInt() and 0xFF) shl 8) or
            (data[off + 3].toInt() and 0xFF)
    }

    private fun readUInt32(data: ByteArray, off: Int): Long {
        return readInt32(data, off).toLong() and 0xFFFF_FFFFL
    }

    private fun readInt64(data: ByteArray, off: Int): Long {
        var r = 0L
        for (i in 0 until 8) {
            r = (r shl 8) or (data[off + i].toLong() and 0xFFL)
        }
        return r
    }
}
