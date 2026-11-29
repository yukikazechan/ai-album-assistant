package com.example.albumassistant.data.service

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 纯 Kotlin 标准 ISOBMFF Animated AVIF (`avis`) 封装与解封装引擎（零外部依赖，兼容 Android 全版本与 JVM 单测）：
 * - 遵循 AOMedia AVIF v1.1.0 Section 7 (Image Sequences) 与 ISO/IEC 14496-12 / 23008-12 规范；
 * - 编码输出的 `.avif` 同时包含：
 *   1. `ftyp` (`avis` + `avif`/`msf1`/`mif1`/`miaf`/`MA1B`) —— Android 12+ ImageDecoder / Chrome / Firefox 原生识别为动态 AVIF；
 *   2. `meta` (`pitm` 主图指向第 0 帧 `mdat` 偏移) —— 所有静态缩略图解码器（含 HeifCoder.getSize）即刻读取封面与宽高；
 *   3. `moov` (`hdlr = pict` + `av01`/`av1C`/`ccst` + `stts`/`stss`/`stsc`/`stsz`/`stco`) —— 完整多帧时序与精准毫秒帧率；
 * - 解封装支持将 `avis` 序列拆解出每一帧 `av01` OBU 与持续时长，并重封装为单帧 AVIF 交给 HeifCoder 解码，实现
 *   `GIF ⇄ 动态 JXL ⇄ 动态 WebP ⇄ 动态 AVIF` 全链路双向互转与全版本播放！
 */
object AnimatedAvifIsobmff {

    data class ExtractedAv1Frame(
        val width: Int,
        val height: Int,
        val av1C: ByteArray,
        val obuPayload: ByteArray,
        val pixi: ByteArray? = null,
        val colr: ByteArray? = null
    )

    data class AvifTrackSample(
        val obuBytes: ByteArray,
        val durationMs: Int,
        val isSync: Boolean = true
    )

    data class DemuxedAnimatedAvif(
        val width: Int,
        val height: Int,
        val av1C: ByteArray,
        val colr: ByteArray?,
        val samples: List<AvifTrackSample>,
        val allIntra: Boolean
    )

    private data class IsoBox(
        val type: String,
        val boxStart: Int,
        val dataStart: Int,
        val boxEnd: Int
    ) {
        val dataLength: Int get() = (boxEnd - dataStart).coerceAtLeast(0)
    }

    /**
     * 快速字节头检测：判断字节数组是否为动态 AVIF (`avis` / `msf1` 品牌或包含多帧 `moov` 轨道)。
     */
    fun isAnimatedAvif(bytes: ByteArray): Boolean {
        if (bytes.size < 16) return false
        if (hasAnimatedBrandInFtyp(bytes)) return true
        // 若 ftyp 未声明 avis，但顶层包含 moov 且样本数 > 1，同样识别为动态 AVIF
        val moov = findFirstBox(bytes, 0, bytes.size, "moov") ?: return false
        val demuxed = parseMoovTrackInfo(bytes, moov, maxSamples = 2, readPayloads = false)
        return demuxed != null && demuxed.samples.size > 1
    }

    /**
     * 零内存超快文件头检测（< 0.05ms，不读取 mdat 正文），专供图库/搜索网格动图标识使用。
     */
    fun isAnimatedAvifFile(file: File): Boolean {
        if (!file.isFile || file.length() < 16L) return false
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val headLen = min(file.length(), 128L).toInt()
                val head = ByteArray(headLen)
                raf.readFully(head)
                if (hasAnimatedBrandInFtyp(head)) return@use true

                // 仅按顶层 Box 头部跳步扫描是否存在 moov（完全跳过 mdat 字节，零内存开销）
                val fileLen = file.length()
                var pos = 0L
                val hdr = ByteArray(16)
                var steps = 0
                while (pos + 8L <= fileLen && steps < 32) {
                    steps++
                    raf.seek(pos)
                    val toRead = min(16L, fileLen - pos).toInt()
                    raf.readFully(hdr, 0, toRead)
                    val size32 = readBeU32(hdr, 0)
                    val type = String(hdr, 4, 4, Charsets.US_ASCII)
                    val boxSize = when {
                        size32 == 0L -> fileLen - pos
                        size32 == 1L && toRead >= 16 -> readBeU64(hdr, 8)
                        else -> size32
                    }
                    if (boxSize < 8L || pos + boxSize > fileLen) break
                    if (type == "moov") {
                        // moov 通常仅数 KB，读取校验是否存在多帧 stsz
                        if (boxSize <= 2L * 1024L * 1024L) {
                            val moovBytes = ByteArray(boxSize.toInt())
                            raf.seek(pos)
                            raf.readFully(moovBytes)
                            val moovBox = IsoBox("moov", 0, 8, moovBytes.size)
                            val info = parseMoovTrackInfo(moovBytes, moovBox, maxSamples = 2, readPayloads = false)
                            if (info != null && info.samples.size > 1) return@use true
                        }
                        break
                    }
                    pos += boxSize
                }
                false
            }
        }.getOrDefault(false)
    }

    fun hasAnimatedBrandInFtyp(bytes: ByteArray): Boolean {
        if (bytes.size < 16) return false
        val ftyp = findFirstBox(bytes, 0, min(bytes.size, 128), "ftyp") ?: return false
        if (ftyp.dataLength < 8) return false
        val major = String(bytes, ftyp.dataStart, 4, Charsets.US_ASCII).lowercase()
        if (major == "avis" || major == "msf1") return true
        var p = ftyp.dataStart + 8
        while (p + 4 <= ftyp.boxEnd) {
            val brand = String(bytes, p, 4, Charsets.US_ASCII).lowercase()
            if (brand == "avis" || brand == "msf1") return true
            p += 4
        }
        return false
    }

    /**
     * 从单帧 AVIF 文件（如 HeifCoder.encodeAvif 输出）中精确解析主图像的宽高、`av1C` 配置与原始 AV1 OBU 码流。
     */
    fun extractPrimaryAv1Frame(singleFrameAvif: ByteArray): ExtractedAv1Frame? {
        if (singleFrameAvif.size < 24) return null
        val meta = findFirstBox(singleFrameAvif, 0, singleFrameAvif.size, "meta") ?: return null
        if (meta.dataLength < 12) return null
        val metaChildrenStart = meta.dataStart + 4 // FullBox (version + flags)

        // 1. 解析主图 itemId (pitm，默认 1)
        var primaryItemId = 1
        findFirstBox(singleFrameAvif, metaChildrenStart, meta.boxEnd, "pitm")?.let { pitm ->
            if (pitm.dataLength >= 6) {
                val version = singleFrameAvif[pitm.dataStart].toInt() and 0xFF
                primaryItemId = if (version == 0) {
                    readBeU16(singleFrameAvif, pitm.dataStart + 4)
                } else if (pitm.dataLength >= 8) {
                    readBeU32(singleFrameAvif, pitm.dataStart + 4).toInt()
                } else 1
            }
        }

        // 2. 解析 iprp -> ipco (1-based property 列表) 与 ipma (主图关联的属性索引)
        val iprp = findFirstBox(singleFrameAvif, metaChildrenStart, meta.boxEnd, "iprp") ?: return null
        val ipco = findFirstBox(singleFrameAvif, iprp.dataStart, iprp.boxEnd, "ipco") ?: return null
        val properties = listBoxes(singleFrameAvif, ipco.dataStart, ipco.boxEnd)
        val associatedProps = parseIpmaForItem(singleFrameAvif, iprp, primaryItemId)

        fun pickProp(type: String): IsoBox? {
            if (associatedProps.isNotEmpty()) {
                for (idx1 in associatedProps) {
                    val b = properties.getOrNull(idx1 - 1)
                    if (b != null && b.type == type) return b
                }
            }
            return properties.firstOrNull { it.type == type }
        }

        val ispe = pickProp("ispe") ?: return null
        if (ispe.dataLength < 12) return null
        val width = readBeU32(singleFrameAvif, ispe.dataStart + 4).toInt()
        val height = readBeU32(singleFrameAvif, ispe.dataStart + 8).toInt()
        if (width <= 0 || height <= 0) return null

        val av1CBox = pickProp("av1C") ?: return null
        if (av1CBox.dataLength < 4) return null
        val av1C = singleFrameAvif.copyOfRange(av1CBox.dataStart, av1CBox.boxEnd)

        val pixi = pickProp("pixi")?.let { singleFrameAvif.copyOfRange(it.dataStart, it.boxEnd) }
        val colr = pickProp("colr")?.let { singleFrameAvif.copyOfRange(it.dataStart, it.boxEnd) }

        // 3. 解析 iloc 获取主图在文件中的精确偏移与长度（若包含 alpha 辅助图，只取主图 OBU）
        val idat = findFirstBox(singleFrameAvif, metaChildrenStart, meta.boxEnd, "idat")
        val iloc = findFirstBox(singleFrameAvif, metaChildrenStart, meta.boxEnd, "iloc")
        val obuPayload = (if (iloc != null) {
            readItemBytesFromIloc(singleFrameAvif, iloc, primaryItemId, idat)
        } else null) ?: run {
            val mdat = findFirstBox(singleFrameAvif, 0, singleFrameAvif.size, "mdat") ?: return null
            if (mdat.dataLength <= 0) return null
            singleFrameAvif.copyOfRange(mdat.dataStart, mdat.boxEnd)
        }

        if (obuPayload.isEmpty()) return null
        return ExtractedAv1Frame(
            width = width,
            height = height,
            av1C = av1C,
            obuPayload = obuPayload,
            pixi = pixi,
            colr = colr
        )
    }

    data class HeifGridInfo(
        val outputWidth: Int,
        val outputHeight: Int,
        val gridRows: Int,
        val gridCols: Int,
        val tileWidth: Int,
        val tileHeight: Int,
        val tileCount: Int
    )

    /**
     * 将多块均匀尺寸的 AV1 Intra OBU 封装为 100% 符合 ISO/IEC 23008-12 / MIAF 标准的 HEIF `grid` 分块 AVIF：
     * - 支持 2 亿像素（16320×12288）全分辨率有损或无损 AVIF，每块独立编码，避免单帧巨图撑爆内存与拖死 CPU；
     * - 输出文件天然兼容 Android ImageDecoder、Chrome、libavif 以及本应用 Rust `avif_grid.rs` 零拷贝真分块流式加载与 1:1 局部放大！
     */
    fun muxHeifGridAvif(
        outputWidth: Int,
        outputHeight: Int,
        gridRows: Int,
        gridCols: Int,
        tileWidth: Int,
        tileHeight: Int,
        av1C: ByteArray,
        tileObus: List<ByteArray>,
        pixi: ByteArray? = null,
        colr: ByteArray? = null
    ): ByteArray {
        require(outputWidth > 0 && outputHeight > 0) { "无效输出尺寸: ${outputWidth}x${outputHeight}" }
        require(gridRows in 1..256 && gridCols in 1..256) { "网格行列超出范围: ${gridRows}x${gridCols}" }
        require(tileWidth > 0 && tileHeight > 0) { "无效图块尺寸: ${tileWidth}x${tileHeight}" }
        require(av1C.size >= 4) { "无效 av1C 配置" }
        require(tileObus.size == gridRows * gridCols) { "图块数量(${tileObus.size})与网格(${gridRows * gridCols})不匹配" }

        val ftyp = buildFtypBox(
            majorBrand = "avif",
            compatibleBrands = listOf("avif", "mif1", "miaf", "MA1B")
        )
        val gridDescriptor = buildImageGridDescriptor(gridRows, gridCols, outputWidth, outputHeight)

        // 两遍构造保证 iloc 中每块精确文件偏移（所有偏移定长 4 字节，两遍尺寸 100% 一致）
        val metaPass0 = buildHeifGridMetaBox(
            outputWidth = outputWidth,
            outputHeight = outputHeight,
            tileWidth = tileWidth,
            tileHeight = tileHeight,
            av1C = av1C,
            pixi = pixi,
            colr = colr,
            gridDescriptor = gridDescriptor,
            tileObus = tileObus,
            mdatDataOffset = 0
        )
        val mdatDataOffset = ftyp.size + metaPass0.size + 8
        val meta = buildHeifGridMetaBox(
            outputWidth = outputWidth,
            outputHeight = outputHeight,
            tileWidth = tileWidth,
            tileHeight = tileHeight,
            av1C = av1C,
            pixi = pixi,
            colr = colr,
            gridDescriptor = gridDescriptor,
            tileObus = tileObus,
            mdatDataOffset = mdatDataOffset
        )
        check(meta.size == metaPass0.size) { "HEIF Grid meta 偏移预计算尺寸不一致" }

        val totalObuBytes = tileObus.sumOf { it.size.toLong() }
        require(totalObuBytes + 8L <= Int.MAX_VALUE) { "AVIF 输出超过 2GB 限制" }
        val out = ByteArrayOutputStream((ftyp.size + meta.size + 8 + totalObuBytes.toInt()))
        out.write(ftyp)
        out.write(meta)
        writeBeU32(out, 8L + totalObuBytes)
        out.write("mdat".toByteArray(Charsets.US_ASCII))
        for (obu in tileObus) {
            out.write(obu)
        }
        return out.toByteArray()
    }

    /**
     * 纯 Kotlin 解析 HEIF `grid` 分块元信息（供 JVM 单测校验及无 Rust 环境兜底）。
     */
    fun probeHeifGridInfo(bytes: ByteArray): HeifGridInfo? {
        val meta = findFirstBox(bytes, 0, bytes.size, "meta") ?: return null
        if (meta.dataLength < 12) return null
        val cStart = meta.dataStart + 4
        var primaryId = 1
        findFirstBox(bytes, cStart, meta.boxEnd, "pitm")?.let { pitm ->
            if (pitm.dataLength >= 6) {
                val ver = bytes[pitm.dataStart].toInt() and 0xFF
                primaryId = if (ver == 0) readBeU16(bytes, pitm.dataStart + 4) else readBeU32(bytes, pitm.dataStart + 4).toInt()
            }
        }
        val idat = findFirstBox(bytes, cStart, meta.boxEnd, "idat") ?: return null
        val iloc = findFirstBox(bytes, cStart, meta.boxEnd, "iloc") ?: return null
        val gridBytes = readItemBytesFromIloc(bytes, iloc, primaryId, idat) ?: return null
        if (gridBytes.size < 8 || gridBytes[0].toInt() != 0) return null
        val flags = gridBytes[1].toInt() and 0xFF
        val rows = (gridBytes[2].toInt() and 0xFF) + 1
        val cols = (gridBytes[3].toInt() and 0xFF) + 1
        val outW: Int
        val outH: Int
        if ((flags and 1) != 0) {
            if (gridBytes.size < 12) return null
            outW = readBeU32(gridBytes, 4).toInt()
            outH = readBeU32(gridBytes, 8).toInt()
        } else {
            outW = readBeU16(gridBytes, 4)
            outH = readBeU16(gridBytes, 6)
        }
        val iprp = findFirstBox(bytes, cStart, meta.boxEnd, "iprp") ?: return null
        val ipco = findFirstBox(bytes, iprp.dataStart, iprp.boxEnd, "ipco") ?: return null
        val props = listBoxes(bytes, ipco.dataStart, ipco.boxEnd)
        val tileProps = parseIpmaForItem(bytes, iprp, primaryId + 1)
        val tileIspe = tileProps.firstNotNullOfOrNull { idx1 ->
            props.getOrNull(idx1 - 1)?.takeIf { it.type == "ispe" && it.dataLength >= 12 }
        }
        val tileW = tileIspe?.let { readBeU32(bytes, it.dataStart + 4).toInt() } ?: ((outW + cols - 1) / cols)
        val tileH = tileIspe?.let { readBeU32(bytes, it.dataStart + 8).toInt() } ?: ((outH + rows - 1) / rows)
        return HeifGridInfo(
            outputWidth = outW,
            outputHeight = outH,
            gridRows = rows,
            gridCols = cols,
            tileWidth = tileW,
            tileHeight = tileH,
            tileCount = rows * cols
        )
    }

    private fun buildImageGridDescriptor(rows: Int, cols: Int, outputWidth: Int, outputHeight: Int): ByteArray {
        val use32 = outputWidth > 65535 || outputHeight > 65535
        return ByteArrayOutputStream(if (use32) 12 else 8).apply {
            write(0) // version = 0
            write(if (use32) 1 else 0) // flags: bit0 = 32-bit field length
            write((rows - 1) and 0xFF)
            write((cols - 1) and 0xFF)
            if (use32) {
                writeBeU32(this, outputWidth.toLong())
                writeBeU32(this, outputHeight.toLong())
            } else {
                writeBeU16(this, outputWidth)
                writeBeU16(this, outputHeight)
            }
        }.toByteArray()
    }

    private fun buildHeifGridMetaBox(
        outputWidth: Int,
        outputHeight: Int,
        tileWidth: Int,
        tileHeight: Int,
        av1C: ByteArray,
        pixi: ByteArray?,
        colr: ByteArray?,
        gridDescriptor: ByteArray,
        tileObus: List<ByteArray>,
        mdatDataOffset: Int
    ): ByteArray {
        val tileCount = tileObus.size
        val totalItems = 1 + tileCount
        val body = ByteArrayOutputStream()
        body.write(byteArrayOf(0, 0, 0, 0)) // meta FullBox v0

        // 1. hdlr (pict)
        val hdlr = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0))
            writeBeU32(this, 0L)
            write("pict".toByteArray(Charsets.US_ASCII))
            write(ByteArray(12))
            write(0)
        }.toByteArray()
        body.write(wrapBox("hdlr", hdlr))

        // 2. pitm (item_id = 1 -> grid)
        val pitm = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0))
            writeBeU16(this, 1)
        }.toByteArray()
        body.write(wrapBox("pitm", pitm))

        // 3. iinf: item 1 = grid (visible), items 2..tileCount+1 = av01 (hidden flag=1)
        val iinf = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0)) // v0
            writeBeU16(this, totalItems)
            // Grid item (item_id = 1)
            val gridInfe = ByteArrayOutputStream().apply {
                write(byteArrayOf(2, 0, 0, 0)) // v2 flags=0
                writeBeU16(this, 1)
                writeBeU16(this, 0)
                write("grid".toByteArray(Charsets.US_ASCII))
                write(0)
            }.toByteArray()
            write(wrapBox("infe", gridInfe))
            // Tile items (item_id = 2..tileCount+1)
            for (i in 0 until tileCount) {
                val tileInfe = ByteArrayOutputStream().apply {
                    write(byteArrayOf(2, 0, 0, 1)) // v2 flags=1 (hidden tile item per MIAF)
                    writeBeU16(this, 2 + i)
                    writeBeU16(this, 0)
                    write("av01".toByteArray(Charsets.US_ASCII))
                    write(0)
                }.toByteArray()
                write(wrapBox("infe", tileInfe))
            }
        }.toByteArray()
        body.write(wrapBox("iinf", iinf))

        // 4. iref -> dimg (from item 1 -> to items 2..tileCount+1)
        val dimg = ByteArrayOutputStream().apply {
            writeBeU16(this, 1) // from_item_id
            writeBeU16(this, tileCount)
            for (i in 0 until tileCount) {
                writeBeU16(this, 2 + i)
            }
        }.toByteArray()
        val iref = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0)) // v0
            write(wrapBox("dimg", dimg))
        }.toByteArray()
        body.write(wrapBox("iref", iref))

        // 5. iprp -> ipco (1: grid ispe, 2: tile ispe, 3: av1C, 4: pixi, [5: colr]) + ipma
        val gridIspe = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0))
            writeBeU32(this, outputWidth.toLong())
            writeBeU32(this, outputHeight.toLong())
        }.toByteArray()
        val tileIspe = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0))
            writeBeU32(this, tileWidth.toLong())
            writeBeU32(this, tileHeight.toLong())
        }.toByteArray()
        val effectivePixi = pixi ?: byteArrayOf(0, 0, 0, 0, 3, 8, 8, 8)
        val hasColr = colr != null && colr.size >= 4
        val ipcoBody = ByteArrayOutputStream().apply {
            write(wrapBox("ispe", gridIspe)) // prop 1
            write(wrapBox("ispe", tileIspe)) // prop 2
            write(wrapBox("av1C", av1C))     // prop 3
            write(wrapBox("pixi", effectivePixi)) // prop 4
            if (hasColr) write(wrapBox("colr", colr!!)) // prop 5
        }.toByteArray()

        val ipma = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0)) // v0 flags=0
            writeBeU32(this, totalItems.toLong())
            // Grid item 1: prop 1 (ispe), prop 4 (pixi), [prop 5 (colr)]
            writeBeU16(this, 1)
            write(if (hasColr) 3 else 2)
            write(0x01)
            write(0x04)
            if (hasColr) write(0x05)
            // Tile items 2..tileCount+1: prop 2 (tile ispe), prop 3 (essential av1C), prop 4 (pixi), [prop 5 (colr)]
            for (i in 0 until tileCount) {
                writeBeU16(this, 2 + i)
                write(if (hasColr) 4 else 3)
                write(0x02)
                write(0x83) // essential=1, index=3 (av1C)
                write(0x04)
                if (hasColr) write(0x05)
            }
        }.toByteArray()
        val iprpBody = ByteArrayOutputStream().apply {
            write(wrapBox("ipco", ipcoBody))
            write(wrapBox("ipma", ipma))
        }.toByteArray()
        body.write(wrapBox("iprp", iprpBody))

        // 6. idat (ImageGrid 8/12-byte descriptor)
        body.write(wrapBox("idat", gridDescriptor))

        // 7. iloc (v1: item 1 uses construction_method=1 [idat], tiles use construction_method=0 [file offset])
        val iloc = ByteArrayOutputStream().apply {
            write(byteArrayOf(1, 0, 0, 0)) // v1 flags=0
            write(0x44) // offset_size=4, length_size=4
            write(0x00) // base_offset_size=0, index_size=0
            writeBeU16(this, totalItems)
            // Item 1: grid in idat
            writeBeU16(this, 1)
            writeBeU16(this, 1) // construction_method = 1 (idat)
            writeBeU16(this, 0) // data_reference_index
            writeBeU16(this, 1) // extent_count
            writeBeU32(this, 0L)
            writeBeU32(this, gridDescriptor.size.toLong())
            // Items 2..tileCount+1: av01 tiles in mdat
            var curOff = mdatDataOffset.toLong()
            for (i in 0 until tileCount) {
                val len = tileObus[i].size.toLong()
                writeBeU16(this, 2 + i)
                writeBeU16(this, 0) // construction_method = 0 (file offset)
                writeBeU16(this, 0)
                writeBeU16(this, 1)
                writeBeU32(this, curOff)
                writeBeU32(this, len)
                curOff += len
            }
        }.toByteArray()
        body.write(wrapBox("iloc", iloc))

        return wrapBox("meta", body.toByteArray())
    }

    /**
     * 将多帧独立 AV1 Intra OBU 码流封装为 100% 符合标准的动态 AVIF (`avis`) 容器。
     */
    fun muxAnimatedAvif(
        width: Int,
        height: Int,
        av1C: ByteArray,
        frames: List<AvifTrackSample>,
        pixi: ByteArray? = null,
        colr: ByteArray? = null
    ): ByteArray {
        require(width > 0 && height > 0) { "无效尺寸: ${width}x${height}" }
        require(av1C.size >= 4) { "无效 av1C 配置" }
        require(frames.isNotEmpty()) { "动态 AVIF 帧列表为空" }

        val ftyp = buildFtypBox(
            majorBrand = "avis",
            compatibleBrands = listOf("avif", "avis", "msf1", "mif1", "miaf", "MA1B")
        )
        val firstFrameLen = frames.first().obuBytes.size

        // 两遍构造确保 iloc 与 stco 的 32 位偏移量精确到字节
        val metaPass0 = buildMetaBox(width, height, av1C, pixi, colr, primaryOffset = 0, primaryLength = firstFrameLen)
        val moovPass0 = buildMoovBox(width, height, av1C, colr, frames, mdatDataOffset = 0)
        val mdatDataOffset = ftyp.size + metaPass0.size + moovPass0.size + 8

        val meta = buildMetaBox(width, height, av1C, pixi, colr, primaryOffset = mdatDataOffset, primaryLength = firstFrameLen)
        val moov = buildMoovBox(width, height, av1C, colr, frames, mdatDataOffset = mdatDataOffset)
        check(meta.size == metaPass0.size && moov.size == moovPass0.size) { "ISOBMFF 偏移预计算尺寸不一致" }

        val totalObuBytes = frames.sumOf { it.obuBytes.size }
        val totalSize = ftyp.size + meta.size + moov.size + 8 + totalObuBytes
        val out = ByteArrayOutputStream(totalSize)
        out.write(ftyp)
        out.write(meta)
        out.write(moov)
        writeBeU32(out, (8 + totalObuBytes).toLong())
        out.write("mdat".toByteArray(Charsets.US_ASCII))
        for (f in frames) {
            out.write(f.obuBytes)
        }
        return out.toByteArray()
    }

    /**
     * 将单帧 AV1 OBU 码流 + `av1C` 重新封装为合法的单帧静态 AVIF（供 HeifCoder 全版本安全解码每一帧）。
     */
    fun wrapSingleFrameAvif(
        width: Int,
        height: Int,
        av1C: ByteArray,
        obuBytes: ByteArray,
        pixi: ByteArray? = null,
        colr: ByteArray? = null
    ): ByteArray {
        val ftyp = buildFtypBox(
            majorBrand = "avif",
            compatibleBrands = listOf("avif", "mif1", "miaf", "MA1B")
        )
        val metaPass0 = buildMetaBox(width, height, av1C, pixi, colr, primaryOffset = 0, primaryLength = obuBytes.size)
        val mdatDataOffset = ftyp.size + metaPass0.size + 8
        val meta = buildMetaBox(width, height, av1C, pixi, colr, primaryOffset = mdatDataOffset, primaryLength = obuBytes.size)

        val out = ByteArrayOutputStream(ftyp.size + meta.size + 8 + obuBytes.size)
        out.write(ftyp)
        out.write(meta)
        writeBeU32(out, (8 + obuBytes.size).toLong())
        out.write("mdat".toByteArray(Charsets.US_ASCII))
        out.write(obuBytes)
        return out.toByteArray()
    }

    /**
     * 解封装动态 AVIF (`avis`) 的 `moov/trak` 序列轨道，返回每帧 OBU 字节、毫秒时长与是否全关键帧标志。
     */
    fun demuxAnimatedAvif(bytes: ByteArray, maxFrames: Int = 120): DemuxedAnimatedAvif? {
        if (bytes.size < 32) return null
        val moov = findFirstBox(bytes, 0, bytes.size, "moov") ?: return null
        return parseMoovTrackInfo(bytes, moov, maxSamples = maxFrames, readPayloads = true)
    }

    private fun parseMoovTrackInfo(
        bytes: ByteArray,
        moov: IsoBox,
        maxSamples: Int,
        readPayloads: Boolean
    ): DemuxedAnimatedAvif? {
        val traks = listBoxes(bytes, moov.dataStart, moov.boxEnd).filter { it.type == "trak" }
        for (trak in traks) {
            val mdia = findFirstBox(bytes, trak.dataStart, trak.boxEnd, "mdia") ?: continue
            val mdhd = findFirstBox(bytes, mdia.dataStart, mdia.boxEnd, "mdhd")
            val timescale = parseMdhdTimescale(bytes, mdhd).coerceAtLeast(1L)
            val minf = findFirstBox(bytes, mdia.dataStart, mdia.boxEnd, "minf") ?: continue
            val stbl = findFirstBox(bytes, minf.dataStart, minf.boxEnd, "stbl") ?: continue
            val stsd = findFirstBox(bytes, stbl.dataStart, stbl.boxEnd, "stsd") ?: continue
            val av01Info = parseAv01SampleEntry(bytes, stsd) ?: continue

            val stsz = findFirstBox(bytes, stbl.dataStart, stbl.boxEnd, "stsz") ?: continue
            val sampleSizes = parseStsz(bytes, stsz)
            if (sampleSizes.isEmpty()) continue

            val count = min(sampleSizes.size, maxSamples)
            val durationsMs = parseSttsDurationsMs(bytes, findFirstBox(bytes, stbl.dataStart, stbl.boxEnd, "stts"), timescale, count)
            val syncSet = parseStss(bytes, findFirstBox(bytes, stbl.dataStart, stbl.boxEnd, "stss"))
            val allIntra = syncSet == null || syncSet.size >= sampleSizes.size

            if (!readPayloads) {
                val stubSamples = (0 until count).map { idx ->
                    AvifTrackSample(ByteArray(0), durationsMs.getOrElse(idx) { 100 }, syncSet == null || (idx + 1) in syncSet)
                }
                return DemuxedAnimatedAvif(
                    width = av01Info.width,
                    height = av01Info.height,
                    av1C = av01Info.av1C,
                    colr = av01Info.colr,
                    samples = stubSamples,
                    allIntra = allIntra
                )
            }

            val stsc = findFirstBox(bytes, stbl.dataStart, stbl.boxEnd, "stsc") ?: continue
            val stco = findFirstBox(bytes, stbl.dataStart, stbl.boxEnd, "stco")
            val co64 = findFirstBox(bytes, stbl.dataStart, stbl.boxEnd, "co64")
            val chunkOffsets = when {
                stco != null -> parseStco(bytes, stco)
                co64 != null -> parseCo64(bytes, co64)
                else -> emptyList()
            }
            if (chunkOffsets.isEmpty()) continue

            val sampleOffsets = computeSampleOffsets(bytes, stsc, chunkOffsets, sampleSizes, count)
            if (sampleOffsets.isEmpty()) continue

            val samples = ArrayList<AvifTrackSample>(sampleOffsets.size)
            for (i in sampleOffsets.indices) {
                val off = sampleOffsets[i]
                val len = sampleSizes[i]
                if (off < 0 || len <= 0 || off + len > bytes.size) break
                val obu = bytes.copyOfRange(off, off + len)
                val dur = durationsMs.getOrElse(i) { 100 }.coerceIn(20, 5000)
                val isSync = syncSet == null || (i + 1) in syncSet
                samples.add(AvifTrackSample(obuBytes = obu, durationMs = dur, isSync = isSync))
            }
            if (samples.isNotEmpty()) {
                return DemuxedAnimatedAvif(
                    width = av01Info.width,
                    height = av01Info.height,
                    av1C = av01Info.av1C,
                    colr = av01Info.colr,
                    samples = samples,
                    allIntra = allIntra
                )
            }
        }
        return null
    }

    // region ISOBMFF Box Writers

    private fun buildFtypBox(majorBrand: String, compatibleBrands: List<String>): ByteArray {
        val body = ByteArrayOutputStream(8 + compatibleBrands.size * 4)
        body.write(majorBrand.toByteArray(Charsets.US_ASCII), 0, 4)
        writeBeU32(body, 0L) // minor_version
        for (b in compatibleBrands) {
            body.write(b.toByteArray(Charsets.US_ASCII), 0, 4)
        }
        return wrapBox("ftyp", body.toByteArray())
    }

    private fun buildMetaBox(
        width: Int,
        height: Int,
        av1C: ByteArray,
        pixi: ByteArray?,
        colr: ByteArray?,
        primaryOffset: Int,
        primaryLength: Int
    ): ByteArray {
        val body = ByteArrayOutputStream()
        body.write(byteArrayOf(0, 0, 0, 0)) // FullBox v0 flags=0

        // hdlr (pict)
        val hdlr = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0)) // v0 flags=0
            writeBeU32(this, 0L) // pre_defined
            write("pict".toByteArray(Charsets.US_ASCII))
            write(ByteArray(12)) // reserved
            write(0) // empty null-terminated name
        }.toByteArray()
        body.write(wrapBox("hdlr", hdlr))

        // pitm (v0, item_id = 1)
        val pitm = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0))
            writeBeU16(this, 1)
        }.toByteArray()
        body.write(wrapBox("pitm", pitm))

        // iinf -> infe (v2, item_id=1, item_type=av01)
        val infe = ByteArrayOutputStream().apply {
            write(byteArrayOf(2, 0, 0, 0)) // v2 flags=0
            writeBeU16(this, 1) // item_id
            writeBeU16(this, 0) // item_protection_index
            write("av01".toByteArray(Charsets.US_ASCII))
            write("Primary".toByteArray(Charsets.US_ASCII))
            write(0)
        }.toByteArray()
        val iinf = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0))
            writeBeU16(this, 1)
            write(wrapBox("infe", infe))
        }.toByteArray()
        body.write(wrapBox("iinf", iinf))

        // iprp -> ipco (ispe, av1C, pixi, optional colr) + ipma
        val ispe = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0))
            writeBeU32(this, width.toLong())
            writeBeU32(this, height.toLong())
        }.toByteArray()
        val effectivePixi = pixi ?: byteArrayOf(0, 0, 0, 0, 3, 8, 8, 8)
        val ipcoBody = ByteArrayOutputStream().apply {
            write(wrapBox("ispe", ispe))
            write(wrapBox("av1C", av1C))
            write(wrapBox("pixi", effectivePixi))
            if (colr != null && colr.size >= 4) {
                write(wrapBox("colr", colr))
            }
        }.toByteArray()
        val propCount = if (colr != null && colr.size >= 4) 4 else 3
        val ipma = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0)) // v0 flags=0
            writeBeU32(this, 1L) // entry_count = 1
            writeBeU16(this, 1) // item_id = 1
            write(propCount) // association_count
            write(0x01) // prop 1 (ispe) non-essential
            write(0x82) // prop 2 (av1C) essential
            write(0x03) // prop 3 (pixi) non-essential
            if (propCount == 4) write(0x04) // prop 4 (colr)
        }.toByteArray()
        val iprpBody = ByteArrayOutputStream().apply {
            write(wrapBox("ipco", ipcoBody))
            write(wrapBox("ipma", ipma))
        }.toByteArray()
        body.write(wrapBox("iprp", iprpBody))

        // iloc (v0: offset_size=4, length_size=4, base_offset_size=0)
        val iloc = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0)) // v0 flags=0
            write(0x44) // offset_size=4, length_size=4
            write(0x00) // base_offset_size=0, reserved=0
            writeBeU16(this, 1) // item_count = 1
            writeBeU16(this, 1) // item_id = 1
            writeBeU16(this, 0) // data_reference_index = 0
            writeBeU16(this, 1) // extent_count = 1
            writeBeU32(this, primaryOffset.toLong())
            writeBeU32(this, primaryLength.toLong())
        }.toByteArray()
        body.write(wrapBox("iloc", iloc))

        return wrapBox("meta", body.toByteArray())
    }

    private fun buildMoovBox(
        width: Int,
        height: Int,
        av1C: ByteArray,
        colr: ByteArray?,
        frames: List<AvifTrackSample>,
        mdatDataOffset: Int
    ): ByteArray {
        val timescale = 1000L
        val totalDuration = frames.sumOf { it.durationMs.coerceIn(20, 10_000).toLong() }

        // mvhd (v0)
        val mvhd = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0)) // v0 flags=0
            writeBeU32(this, 0L) // creation_time
            writeBeU32(this, 0L) // modification_time
            writeBeU32(this, timescale)
            writeBeU32(this, totalDuration)
            writeBeU32(this, 0x00010000L) // rate 1.0
            writeBeU16(this, 0x0100) // volume 1.0
            write(ByteArray(10)) // reserved
            writeIdentityMatrix(this)
            write(ByteArray(24)) // pre_defined
            writeBeU32(this, 2L) // next_track_ID
        }.toByteArray()

        // tkhd (v0, flags = 0x03 enabled + in_movie)
        val tkhd = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 3))
            writeBeU32(this, 0L) // creation
            writeBeU32(this, 0L) // modification
            writeBeU32(this, 1L) // track_ID
            writeBeU32(this, 0L) // reserved
            writeBeU32(this, totalDuration)
            write(ByteArray(8)) // reserved
            writeBeU16(this, 0) // layer
            writeBeU16(this, 0) // alternate_group
            writeBeU16(this, 0) // volume
            writeBeU16(this, 0) // reserved
            writeIdentityMatrix(this)
            writeBeU32(this, width.toLong() shl 16)
            writeBeU32(this, height.toLong() shl 16)
        }.toByteArray()

        // mdhd (v0)
        val mdhd = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0))
            writeBeU32(this, 0L)
            writeBeU32(this, 0L)
            writeBeU32(this, timescale)
            writeBeU32(this, totalDuration)
            writeBeU16(this, 0x55C4) // "und"
            writeBeU16(this, 0)
        }.toByteArray()

        // hdlr (pict — AVIF image sequence track handler per AVIF v1.1.0 §7.2)
        val hdlr = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0))
            writeBeU32(this, 0L)
            write("pict".toByteArray(Charsets.US_ASCII))
            write(ByteArray(12))
            write("pict".toByteArray(Charsets.US_ASCII))
            write(0)
        }.toByteArray()

        // vmhd (v0, flags=1)
        val vmhd = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 1))
            write(ByteArray(8))
        }.toByteArray()

        // dinf -> dref -> url (flags=1 self-contained)
        val urlBox = wrapBox("url ", byteArrayOf(0, 0, 0, 1))
        val dref = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0))
            writeBeU32(this, 1L)
            write(urlBox)
        }.toByteArray()
        val dinf = wrapBox("dinf", wrapBox("dref", dref))

        // stsd -> av01 VisualSampleEntry + av1C + ccst
        val ccst = wrapBox("ccst", byteArrayOf(0, 0, 0, 0, 0x80.toByte(), 0, 0, 0)) // all_ref_pics_intra = 1
        val av01Body = ByteArrayOutputStream().apply {
            write(ByteArray(6)) // reserved
            writeBeU16(this, 1) // data_reference_index
            write(ByteArray(16)) // pre_defined + reserved
            writeBeU16(this, width)
            writeBeU16(this, height)
            writeBeU32(this, 0x00480000L) // horizresolution 72 dpi
            writeBeU32(this, 0x00480000L) // vertresolution 72 dpi
            writeBeU32(this, 0L) // reserved
            writeBeU16(this, 1) // frame_count
            val compName = ByteArray(32)
            val label = "AV1 Image"
            compName[0] = label.length.toByte()
            System.arraycopy(label.toByteArray(Charsets.US_ASCII), 0, compName, 1, label.length)
            write(compName)
            writeBeU16(this, 0x0018) // depth = 24
            writeBeU16(this, 0xFFFF) // pre_defined = -1
            write(wrapBox("av1C", av1C))
            write(ccst)
            if (colr != null && colr.size >= 4) {
                write(wrapBox("colr", colr))
            }
        }.toByteArray()
        val stsd = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0))
            writeBeU32(this, 1L)
            write(wrapBox("av01", av01Body))
        }.toByteArray()

        // stts (run-length encoded frame durations)
        val sttsRuns = mutableListOf<Pair<Int, Int>>()
        for (f in frames) {
            val d = f.durationMs.coerceIn(20, 10_000)
            if (sttsRuns.isNotEmpty() && sttsRuns.last().second == d) {
                val last = sttsRuns.removeAt(sttsRuns.lastIndex)
                sttsRuns.add((last.first + 1) to d)
            } else {
                sttsRuns.add(1 to d)
            }
        }
        val stts = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0))
            writeBeU32(this, sttsRuns.size.toLong())
            for ((cnt, delta) in sttsRuns) {
                writeBeU32(this, cnt.toLong())
                writeBeU32(this, delta.toLong())
            }
        }.toByteArray()

        // stss (all frames are AV1 intra keyframes: 1..N)
        val stss = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0))
            writeBeU32(this, frames.size.toLong())
            for (i in 1..frames.size) {
                writeBeU32(this, i.toLong())
            }
        }.toByteArray()

        // stsc (1 chunk containing all N samples)
        val stsc = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0))
            writeBeU32(this, 1L)
            writeBeU32(this, 1L) // first_chunk
            writeBeU32(this, frames.size.toLong()) // samples_per_chunk
            writeBeU32(this, 1L) // sample_description_index
        }.toByteArray()

        // stsz
        val stsz = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0))
            writeBeU32(this, 0L) // variable sample size
            writeBeU32(this, frames.size.toLong())
            for (f in frames) {
                writeBeU32(this, f.obuBytes.size.toLong())
            }
        }.toByteArray()

        // stco (1 chunk offset pointing directly to mdat payload start)
        val stco = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0))
            writeBeU32(this, 1L)
            writeBeU32(this, mdatDataOffset.toLong())
        }.toByteArray()

        val stbl = wrapBox(
            "stbl",
            concat(
                wrapBox("stsd", stsd),
                wrapBox("stts", stts),
                wrapBox("stss", stss),
                wrapBox("stsc", stsc),
                wrapBox("stsz", stsz),
                wrapBox("stco", stco)
            )
        )
        val minf = wrapBox("minf", concat(wrapBox("vmhd", vmhd), dinf, stbl))
        val mdia = wrapBox("mdia", concat(wrapBox("mdhd", mdhd), wrapBox("hdlr", hdlr), minf))
        val trak = wrapBox("trak", concat(wrapBox("tkhd", tkhd), mdia))
        return wrapBox("moov", concat(wrapBox("mvhd", mvhd), trak))
    }

    private fun writeIdentityMatrix(out: ByteArrayOutputStream) {
        writeBeU32(out, 0x00010000L); writeBeU32(out, 0L); writeBeU32(out, 0L)
        writeBeU32(out, 0L); writeBeU32(out, 0x00010000L); writeBeU32(out, 0L)
        writeBeU32(out, 0L); writeBeU32(out, 0L); writeBeU32(out, 0x40000000L)
    }

    private fun wrapBox(type: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(8 + payload.size)
        writeBeU32(out, (8 + payload.size).toLong())
        out.write(type.toByteArray(Charsets.US_ASCII), 0, 4)
        out.write(payload)
        return out.toByteArray()
    }

    private fun concat(vararg parts: ByteArray): ByteArray {
        val total = parts.sumOf { it.size }
        val out = ByteArray(total)
        var pos = 0
        for (p in parts) {
            System.arraycopy(p, 0, out, pos, p.size)
            pos += p.size
        }
        return out
    }

    // endregion

    // region ISOBMFF Box Parsers

    private data class Av01Entry(
        val width: Int,
        val height: Int,
        val av1C: ByteArray,
        val colr: ByteArray?
    )

    private fun parseAv01SampleEntry(bytes: ByteArray, stsd: IsoBox): Av01Entry? {
        if (stsd.dataLength < 16) return null
        val entryCount = readBeU32(bytes, stsd.dataStart + 4).toInt().coerceIn(0, 16)
        var pos = stsd.dataStart + 8
        repeat(entryCount) {
            val entry = readBoxAt(bytes, pos, stsd.boxEnd) ?: return null
            if (entry.type == "av01" && entry.dataLength >= 78) {
                val w = readBeU16(bytes, entry.dataStart + 24)
                val h = readBeU16(bytes, entry.dataStart + 26)
                val childrenStart = entry.dataStart + 78
                val av1CBox = findFirstBox(bytes, childrenStart, entry.boxEnd, "av1C")
                val colrBox = findFirstBox(bytes, childrenStart, entry.boxEnd, "colr")
                if (w > 0 && h > 0 && av1CBox != null && av1CBox.dataLength >= 4) {
                    return Av01Entry(
                        width = w,
                        height = h,
                        av1C = bytes.copyOfRange(av1CBox.dataStart, av1CBox.boxEnd),
                        colr = colrBox?.let { bytes.copyOfRange(it.dataStart, it.boxEnd) }
                    )
                }
            }
            pos = entry.boxEnd
        }
        return null
    }

    private fun parseMdhdTimescale(bytes: ByteArray, mdhd: IsoBox?): Long {
        if (mdhd == null || mdhd.dataLength < 16) return 1000L
        val version = bytes[mdhd.dataStart].toInt() and 0xFF
        return if (version == 1) {
            if (mdhd.dataLength >= 24) readBeU32(bytes, mdhd.dataStart + 20) else 1000L
        } else {
            readBeU32(bytes, mdhd.dataStart + 12)
        }
    }

    private fun parseStsz(bytes: ByteArray, stsz: IsoBox): IntArray {
        if (stsz.dataLength < 12) return IntArray(0)
        val uniformSize = readBeU32(bytes, stsz.dataStart + 4).toInt()
        val count = readBeU32(bytes, stsz.dataStart + 8).toInt().coerceIn(0, 10_000)
        if (count == 0) return IntArray(0)
        if (uniformSize > 0) return IntArray(count) { uniformSize }
        val avail = min(count, (stsz.boxEnd - (stsz.dataStart + 12)) / 4)
        return IntArray(avail) { i ->
            readBeU32(bytes, stsz.dataStart + 12 + i * 4).toInt()
        }
    }

    private fun parseSttsDurationsMs(bytes: ByteArray, stts: IsoBox?, timescale: Long, count: Int): IntArray {
        val out = IntArray(count) { 100 }
        if (stts == null || stts.dataLength < 8) return out
        val entryCount = readBeU32(bytes, stts.dataStart + 4).toInt().coerceIn(0, 10_000)
        var pos = stts.dataStart + 8
        var idx = 0
        for (e in 0 until entryCount) {
            if (pos + 8 > stts.boxEnd || idx >= count) break
            val runLen = readBeU32(bytes, pos).toInt().coerceAtLeast(0)
            val delta = readBeU32(bytes, pos + 4)
            pos += 8
            val ms = ((delta.toDouble() * 1000.0) / timescale.toDouble()).roundToInt().coerceIn(20, 5000)
            val end = min(count, idx + runLen)
            while (idx < end) {
                out[idx++] = ms
            }
        }
        return out
    }

    private fun parseStss(bytes: ByteArray, stss: IsoBox?): Set<Int>? {
        if (stss == null || stss.dataLength < 8) return null
        val entryCount = readBeU32(bytes, stss.dataStart + 4).toInt().coerceIn(0, 10_000)
        val set = HashSet<Int>(entryCount)
        var pos = stss.dataStart + 8
        repeat(entryCount) {
            if (pos + 4 > stss.boxEnd) return set
            set.add(readBeU32(bytes, pos).toInt())
            pos += 4
        }
        return set
    }

    private fun parseStco(bytes: ByteArray, stco: IsoBox): List<Long> {
        if (stco.dataLength < 8) return emptyList()
        val count = readBeU32(bytes, stco.dataStart + 4).toInt().coerceIn(0, 10_000)
        val list = ArrayList<Long>(count)
        var pos = stco.dataStart + 8
        repeat(count) {
            if (pos + 4 > stco.boxEnd) return list
            list.add(readBeU32(bytes, pos))
            pos += 4
        }
        return list
    }

    private fun parseCo64(bytes: ByteArray, co64: IsoBox): List<Long> {
        if (co64.dataLength < 8) return emptyList()
        val count = readBeU32(bytes, co64.dataStart + 4).toInt().coerceIn(0, 10_000)
        val list = ArrayList<Long>(count)
        var pos = co64.dataStart + 8
        repeat(count) {
            if (pos + 8 > co64.boxEnd) return list
            list.add(readBeU64(bytes, pos))
            pos += 8
        }
        return list
    }

    private fun computeSampleOffsets(
        bytes: ByteArray,
        stsc: IsoBox,
        chunkOffsets: List<Long>,
        sampleSizes: IntArray,
        maxCount: Int
    ): IntArray {
        if (stsc.dataLength < 8) return IntArray(0)
        val entryCount = readBeU32(bytes, stsc.dataStart + 4).toInt().coerceIn(0, 10_000)
        if (entryCount == 0) return IntArray(0)
        val firstChunks = IntArray(entryCount)
        val samplesPerChunk = IntArray(entryCount)
        var pos = stsc.dataStart + 8
        var validEntries = 0
        for (i in 0 until entryCount) {
            if (pos + 12 > stsc.boxEnd) break
            firstChunks[i] = readBeU32(bytes, pos).toInt()
            samplesPerChunk[i] = readBeU32(bytes, pos + 4).toInt().coerceAtLeast(1)
            pos += 12
            validEntries++
        }
        if (validEntries == 0) return IntArray(0)

        val result = ArrayList<Int>(maxCount)
        var sampleIdx = 0
        for (chunkIdx0 in chunkOffsets.indices) {
            if (sampleIdx >= maxCount) break
            val chunkNum1 = chunkIdx0 + 1
            var spc = samplesPerChunk[0]
            for (e in 0 until validEntries) {
                if (firstChunks[e] <= chunkNum1) spc = samplesPerChunk[e] else break
            }
            var curOffset = chunkOffsets[chunkIdx0]
            for (s in 0 until spc) {
                if (sampleIdx >= maxCount || sampleIdx >= sampleSizes.size) break
                if (curOffset > Int.MAX_VALUE) break
                result.add(curOffset.toInt())
                curOffset += sampleSizes[sampleIdx]
                sampleIdx++
            }
        }
        return result.toIntArray()
    }

    private fun parseIpmaForItem(bytes: ByteArray, iprp: IsoBox, targetItemId: Int): List<Int> {
        val out = mutableListOf<Int>()
        for (ipma in listBoxes(bytes, iprp.dataStart, iprp.boxEnd).filter { it.type == "ipma" }) {
            if (ipma.dataLength < 8) continue
            val version = bytes[ipma.dataStart].toInt() and 0xFF
            val flags = ((bytes[ipma.dataStart + 1].toInt() and 0xFF) shl 16) or
                ((bytes[ipma.dataStart + 2].toInt() and 0xFF) shl 8) or
                (bytes[ipma.dataStart + 3].toInt() and 0xFF)
            val largeProp = (flags and 0x01) != 0
            val entryCount = readBeU32(bytes, ipma.dataStart + 4).toInt().coerceIn(0, 1024)
            var pos = ipma.dataStart + 8
            for (e in 0 until entryCount) {
                val itemId = if (version < 1) {
                    if (pos + 2 > ipma.boxEnd) break
                    val id = readBeU16(bytes, pos); pos += 2; id
                } else {
                    if (pos + 4 > ipma.boxEnd) break
                    val id = readBeU32(bytes, pos).toInt(); pos += 4; id
                }
                if (pos >= ipma.boxEnd) break
                val assocCount = bytes[pos++].toInt() and 0xFF
                for (a in 0 until assocCount) {
                    val propIndex = if (largeProp) {
                        if (pos + 2 > ipma.boxEnd) break
                        val v = readBeU16(bytes, pos) and 0x7FFF; pos += 2; v
                    } else {
                        if (pos >= ipma.boxEnd) break
                        (bytes[pos++].toInt() and 0x7F)
                    }
                    if (itemId == targetItemId && propIndex > 0) {
                        out.add(propIndex)
                    }
                }
            }
        }
        return out
    }

    private fun readItemBytesFromIloc(
        bytes: ByteArray,
        iloc: IsoBox,
        targetItemId: Int,
        idat: IsoBox?
    ): ByteArray? {
        if (iloc.dataLength < 8) return null
        val version = bytes[iloc.dataStart].toInt() and 0xFF
        val sizeByte1 = bytes[iloc.dataStart + 4].toInt() and 0xFF
        val sizeByte2 = bytes[iloc.dataStart + 5].toInt() and 0xFF
        val offsetSize = (sizeByte1 ushr 4) and 0x0F
        val lengthSize = sizeByte1 and 0x0F
        val baseOffsetSize = (sizeByte2 ushr 4) and 0x0F
        val indexSize = if (version == 1 || version == 2) (sizeByte2 and 0x0F) else 0
        var pos = iloc.dataStart + 6
        val itemCount = if (version < 2) {
            if (pos + 2 > iloc.boxEnd) return null
            val c = readBeU16(bytes, pos); pos += 2; c
        } else {
            if (pos + 4 > iloc.boxEnd) return null
            val c = readBeU32(bytes, pos).toInt(); pos += 4; c
        }
        for (i in 0 until itemCount) {
            val itemId = if (version < 2) {
                if (pos + 2 > iloc.boxEnd) break
                val id = readBeU16(bytes, pos); pos += 2; id
            } else {
                if (pos + 4 > iloc.boxEnd) break
                val id = readBeU32(bytes, pos).toInt(); pos += 4; id
            }
            val constructionMethod = if (version == 1 || version == 2) {
                if (pos + 2 > iloc.boxEnd) break
                val cm = readBeU16(bytes, pos) and 0x0F; pos += 2; cm
            } else 0
            if (pos + 2 > iloc.boxEnd) break
            pos += 2 // data_reference_index
            if (pos + baseOffsetSize > iloc.boxEnd) break
            val baseOffset = readBeVarUInt(bytes, pos, baseOffsetSize)
            pos += baseOffsetSize
            if (pos + 2 > iloc.boxEnd) break
            val extentCount = readBeU16(bytes, pos)
            pos += 2

            val out = if (itemId == targetItemId) ByteArrayOutputStream() else null
            for (e in 0 until extentCount) {
                if (indexSize > 0) {
                    if (pos + indexSize > iloc.boxEnd) break
                    pos += indexSize
                }
                if (pos + offsetSize + lengthSize > iloc.boxEnd) break
                val extOffset = readBeVarUInt(bytes, pos, offsetSize)
                pos += offsetSize
                val extLength = readBeVarUInt(bytes, pos, lengthSize).toInt()
                pos += lengthSize
                if (out != null && extLength > 0) {
                    val absOffset = when (constructionMethod) {
                        0 -> (baseOffset + extOffset).toInt()
                        1 -> if (idat != null) idat.dataStart + (baseOffset + extOffset).toInt() else -1
                        else -> -1
                    }
                    if (absOffset >= 0 && absOffset + extLength <= bytes.size) {
                        out.write(bytes, absOffset, extLength)
                    }
                }
            }
            if (out != null && out.size() > 0) {
                return out.toByteArray()
            }
        }
        return null
    }

    private fun readBoxAt(bytes: ByteArray, start: Int, limit: Int): IsoBox? {
        if (start + 8 > limit) return null
        val size32 = readBeU32(bytes, start)
        val type = String(bytes, start + 4, 4, Charsets.US_ASCII)
        val headerSize: Int
        val boxEnd: Int
        when {
            size32 == 0L -> {
                headerSize = 8
                boxEnd = limit
            }
            size32 == 1L -> {
                if (start + 16 > limit) return null
                val size64 = readBeU64(bytes, start + 8)
                if (size64 < 16L || start + size64 > limit) return null
                headerSize = 16
                boxEnd = (start + size64).toInt()
            }
            size32 < 8L -> return null
            else -> {
                if (start + size32 > limit) return null
                headerSize = 8
                boxEnd = (start + size32).toInt()
            }
        }
        return IsoBox(type = type, boxStart = start, dataStart = start + headerSize, boxEnd = boxEnd)
    }

    private fun listBoxes(bytes: ByteArray, start: Int, limit: Int): List<IsoBox> {
        val list = mutableListOf<IsoBox>()
        var pos = start
        while (pos + 8 <= limit) {
            val box = readBoxAt(bytes, pos, limit) ?: break
            list.add(box)
            if (box.boxEnd <= pos) break
            pos = box.boxEnd
        }
        return list
    }

    private fun findFirstBox(bytes: ByteArray, start: Int, limit: Int, type: String): IsoBox? {
        var pos = start
        while (pos + 8 <= limit) {
            val box = readBoxAt(bytes, pos, limit) ?: break
            if (box.type == type) return box
            if (box.boxEnd <= pos) break
            pos = box.boxEnd
        }
        return null
    }

    private fun readBeU16(b: ByteArray, offset: Int): Int =
        ((b[offset].toInt() and 0xFF) shl 8) or (b[offset + 1].toInt() and 0xFF)

    private fun readBeU32(b: ByteArray, offset: Int): Long =
        ((b[offset].toLong() and 0xFFL) shl 24) or
            ((b[offset + 1].toLong() and 0xFFL) shl 16) or
            ((b[offset + 2].toLong() and 0xFFL) shl 8) or
            (b[offset + 3].toLong() and 0xFFL)

    private fun readBeU64(b: ByteArray, offset: Int): Long =
        (readBeU32(b, offset) shl 32) or readBeU32(b, offset + 4)

    private fun readBeVarUInt(b: ByteArray, offset: Int, byteLen: Int): Long {
        var v = 0L
        for (i in 0 until byteLen) {
            v = (v shl 8) or (b[offset + i].toLong() and 0xFFL)
        }
        return v
    }

    private fun writeBeU16(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun writeBeU32(out: ByteArrayOutputStream, v: Long) {
        out.write(((v ushr 24) and 0xFFL).toInt())
        out.write(((v ushr 16) and 0xFFL).toInt())
        out.write(((v ushr 8) and 0xFFL).toInt())
        out.write((v and 0xFFL).toInt())
    }

    // endregion
}
