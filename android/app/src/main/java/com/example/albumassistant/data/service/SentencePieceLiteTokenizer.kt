package com.example.albumassistant.data.service

import java.io.File
import java.util.Locale

/**
 * 纯 Kotlin 轻量级 SentencePiece 分词器（零外部 JNI/Protobuf 依赖）：
 * - 直接解析 Google Gemma / SigLIP 2 官方 `tokenizer.model`（SentencePiece ModelProto 二进制）
 * - 自动识别 `trainer_spec.model_type`：
 *   - `BPE (2)`（SigLIP 2 / Gemma 官方）：执行标准 SentencePiece BPE 最高分相邻合并，100% 对齐官方整词切分
 *   - `UNIGRAM (1)`：执行 Viterbi 最优子词切分
 * - 内置 UTF-8 字节级 `<0xXX>` 兜底（零 UNK 丢失），严格对齐 SigLIP 2 配置：`do_lower_case = true`、`add_bos = false`、`add_eos = true`、`max_length = 64`
 */
class SentencePieceLiteTokenizer private constructor(
    private val pieceToEntry: Map<String, VocabEntry>,
    private val byteTokenIds: IntArray,
    val padId: Int,
    val eosId: Int,
    val unkId: Int,
    val modelType: Int,
    private val maxPieceChars: Int
) {
    data class VocabEntry(
        val id: Int,
        val score: Float
    )

    val vocabSize: Int get() = pieceToEntry.size

    /**
     * 将输入文本编码为定长 int64 token ID 序列（供 SigLIP 2 text_model_uint8.onnx 的 `input_ids` 输入）：
     * - 小写归一化 + 空白折叠 + SentencePiece `▁` 前缀
     * - 末尾追加 `<eos>`，超出 [maxLength] 时保留末尾 `<eos>`，不足时右侧填充 `<pad>`
     */
    fun encodeToFixedLength(
        text: String,
        maxLength: Int = DEFAULT_MAX_LENGTH,
        lowercase: Boolean = true,
        appendEos: Boolean = true
    ): LongArray {
        val out = LongArray(maxLength) { padId.toLong() }
        val normalized = normalizeForSentencePiece(text, lowercase)
        val ids = when {
            normalized.isEmpty() -> emptyList()
            modelType == MODEL_TYPE_BPE -> bpeSegment(normalized)
            else -> viterbiSegment(normalized)
        }

        val contentLimit = if (appendEos) (maxLength - 1).coerceAtLeast(0) else maxLength
        val count = minOf(ids.size, contentLimit)
        for (i in 0 until count) {
            out[i] = ids[i].toLong()
        }
        if (appendEos && maxLength > 0) {
            out[count] = eosId.toLong()
        }
        return out
    }

    /**
     * 标准 SentencePiece BPE 分词（适用于 Gemma / SigLIP 2 `model_type = 2`）：
     * 1. 按 Unicode 码点切分为初始符号列表；
     * 2. 每轮选取合并结果存在于词表且 `score` 最大（合并优先级最高）的相邻符号对合并；
     * 3. 无法继续合并后映射到词表 ID，未命中单字符回退 UTF-8 `<0xXX>` 字节 token。
     */
    private fun bpeSegment(text: String): List<Int> {
        val symbols = ArrayList<String>(text.length)
        var i = 0
        while (i < text.length) {
            val step = if (Character.isHighSurrogate(text[i]) && i + 1 < text.length) 2 else 1
            symbols.add(text.substring(i, i + step))
            i += step
        }
        if (symbols.isEmpty()) return emptyList()

        while (symbols.size > 1) {
            var bestIdx = -1
            var bestScore = Float.NEGATIVE_INFINITY
            var bestMerged = ""
            for (idx in 0 until symbols.size - 1) {
                val merged = symbols[idx] + symbols[idx + 1]
                val entry = pieceToEntry[merged]
                if (entry != null && entry.score > bestScore) {
                    bestScore = entry.score
                    bestIdx = idx
                    bestMerged = merged
                }
            }
            if (bestIdx < 0) break
            symbols[bestIdx] = bestMerged
            symbols.removeAt(bestIdx + 1)
        }

        val result = ArrayList<Int>(symbols.size + 4)
        for (sym in symbols) {
            val entry = pieceToEntry[sym]
            if (entry != null) {
                result.add(entry.id)
            } else {
                val utf8 = sym.toByteArray(Charsets.UTF_8)
                for (b in utf8) {
                    val mapped = byteTokenIds[b.toInt() and 0xFF]
                    result.add(if (mapped >= 0) mapped else unkId)
                }
            }
        }
        return result
    }

    private fun normalizeForSentencePiece(raw: String, lowercase: Boolean): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val lowered = if (lowercase) trimmed.lowercase(Locale.ROOT) else trimmed
        val sb = StringBuilder(lowered.length + 2)
        sb.append(SPIECE_UNDERLINE)
        var prevSpace = true
        for (ch in lowered) {
            if (ch.isWhitespace()) {
                if (!prevSpace) {
                    sb.append(SPIECE_UNDERLINE)
                    prevSpace = true
                }
            } else {
                sb.append(ch)
                prevSpace = false
            }
        }
        return sb.toString()
    }

    private fun viterbiSegment(text: String): List<Int> {
        val n = text.length
        if (n == 0) return emptyList()

        val bestScore = FloatArray(n + 1) { Float.NEGATIVE_INFINITY }
        val backPtr = IntArray(n + 1) { -1 }
        val backToken = IntArray(n + 1) { unkId }
        bestScore[0] = 0f

        for (i in 0 until n) {
            val cur = bestScore[i]
            if (cur == Float.NEGATIVE_INFINITY) continue

            val maxEnd = minOf(n, i + maxPieceChars)
            var matchedAny = false
            for (end in (i + 1)..maxEnd) {
                val sub = text.substring(i, end)
                val entry = pieceToEntry[sub]
                if (entry != null) {
                    matchedAny = true
                    val cand = cur + entry.score
                    if (cand > bestScore[end]) {
                        bestScore[end] = cand
                        backPtr[end] = i
                        backToken[end] = entry.id
                    }
                }
            }

            // 未命中的生僻字/Emoji 走单字符回退（在回溯阶段展开为 UTF-8 <0xXX> 字节 token）
            if (!matchedAny) {
                val step = if (Character.isHighSurrogate(text[i]) && i + 1 < n) 2 else 1
                val next = i + step
                val cand = cur + BYTE_FALLBACK_PENALTY
                if (cand > bestScore[next]) {
                    bestScore[next] = cand
                    backPtr[next] = i
                    backToken[next] = BYTE_FALLBACK_SENTINEL
                }
            }
        }

        // 回溯并还原 token 序列
        val spans = ArrayList<Pair<Int, Int>>()
        var pos = n
        while (pos > 0) {
            val prev = backPtr[pos]
            if (prev < 0) {
                spans.add((pos - 1) to pos)
                pos -= 1
            } else {
                spans.add(prev to pos)
                pos = prev
            }
        }
        spans.reverse()

        val result = ArrayList<Int>(spans.size + 4)
        for ((start, end) in spans) {
            val tokenId = backToken[end]
            if (tokenId == BYTE_FALLBACK_SENTINEL) {
                val utf8 = text.substring(start, end).toByteArray(Charsets.UTF_8)
                for (b in utf8) {
                    val mapped = byteTokenIds[b.toInt() and 0xFF]
                    result.add(if (mapped >= 0) mapped else unkId)
                }
            } else {
                result.add(tokenId)
            }
        }
        return result
    }

    companion object {
        const val DEFAULT_MAX_LENGTH = 64
        const val MODEL_TYPE_UNIGRAM = 1
        const val MODEL_TYPE_BPE = 2

        private const val SPIECE_UNDERLINE = '\u2581'
        private const val BYTE_FALLBACK_SENTINEL = -2
        private const val BYTE_FALLBACK_PENALTY = -25.0f

        private const val TYPE_NORMAL = 1
        private const val TYPE_UNKNOWN = 2
        private const val TYPE_CONTROL = 3
        private const val TYPE_USER_DEFINED = 4
        private const val TYPE_BYTE = 6

        fun fromFile(file: File): SentencePieceLiteTokenizer {
            return fromBytes(file.readBytes())
        }

        /**
         * 直接解析 SentencePiece `ModelProto` protobuf 字节流：
         * - field 1 (`pieces`, wireType = 2) -> repeated `SentencePiece { 1: piece(string), 2: score(float), 3: type(enum) }`
         * - field 2 (`trainer_spec`, wireType = 2) -> `model_type` (field 3: 1=UNIGRAM, 2=BPE) 及 special token IDs
         */
        fun fromBytes(bytes: ByteArray): SentencePieceLiteTokenizer {
            val map = HashMap<String, VocabEntry>(bytes.size / 14 + 64)
            val byteTokens = IntArray(256) { -1 }
            var padId = 0
            var eosId = 1
            var unkId = 3
            var modelType = MODEL_TYPE_UNIGRAM
            var maxChars = 1
            var tokenIndex = 0

            val reader = ProtoReader(bytes, 0, bytes.size)
            while (!reader.isEof) {
                val tag = reader.readVarint()
                val fieldNum = (tag ushr 3).toInt()
                val wireType = (tag and 0x07L).toInt()
                if (fieldNum == 1 && wireType == 2) {
                    val len = reader.readVarint().toInt()
                    val subEnd = (reader.pos + len).coerceAtMost(bytes.size)
                    val sub = ProtoReader(bytes, reader.pos, subEnd)
                    reader.pos = subEnd

                    var piece = ""
                    var score = 0f
                    var type = TYPE_NORMAL
                    while (!sub.isEof) {
                        val pTag = sub.readVarint()
                        val pField = (pTag ushr 3).toInt()
                        val pWire = (pTag and 0x07L).toInt()
                        when {
                            pField == 1 && pWire == 2 -> piece = sub.readString()
                            pField == 2 && pWire == 5 -> score = sub.readFloat32()
                            pField == 3 && pWire == 0 -> type = sub.readVarint().toInt()
                            else -> sub.skipField(pWire)
                        }
                    }

                    val id = tokenIndex++
                    when {
                        piece == "<pad>" -> padId = id
                        piece == "<eos>" || piece == "</s>" -> eosId = id
                        piece == "<unk>" || type == TYPE_UNKNOWN -> unkId = id
                    }

                    if (type == TYPE_BYTE || (piece.length == 6 && piece.startsWith("<0x") && piece.endsWith(">"))) {
                        val hex = piece.substring(3, 5).toIntOrNull(16)
                        if (hex != null && hex in 0..255) {
                            byteTokens[hex] = id
                        }
                    } else if ((type == TYPE_NORMAL || type == TYPE_USER_DEFINED) && piece.isNotEmpty()) {
                        // 保留更高分的条目
                        val existing = map[piece]
                        if (existing == null || score > existing.score) {
                            map[piece] = VocabEntry(id = id, score = score)
                        }
                        if (piece.length > maxChars) maxChars = piece.length.coerceAtMost(24)
                    }
                } else if (fieldNum == 2 && wireType == 2) {
                    // 解析 trainer_spec（model_type: 1=UNIGRAM, 2=BPE；以及 unk/eos/pad_id）
                    val len = reader.readVarint().toInt()
                    val subEnd = (reader.pos + len).coerceAtMost(bytes.size)
                    val sub = ProtoReader(bytes, reader.pos, subEnd)
                    reader.pos = subEnd
                    while (!sub.isEof) {
                        val sTag = sub.readVarint()
                        val sField = (sTag ushr 3).toInt()
                        val sWire = (sTag and 0x07L).toInt()
                        when {
                            sField == 3 && sWire == 0 -> modelType = sub.readVarint().toInt()
                            sField == 40 && sWire == 0 -> unkId = sub.readVarint().toInt()
                            sField == 42 && sWire == 0 -> eosId = sub.readVarint().toInt()
                            sField == 43 && sWire == 0 -> padId = sub.readVarint().toInt()
                            else -> sub.skipField(sWire)
                        }
                    }
                } else {
                    reader.skipField(wireType)
                }
            }

            return SentencePieceLiteTokenizer(
                pieceToEntry = map,
                byteTokenIds = byteTokens,
                padId = padId,
                eosId = eosId,
                unkId = unkId,
                modelType = modelType,
                maxPieceChars = maxChars
            )
        }

        /**
         * 供纯 JVM 单元测试构造迷你词表分词器（支持 Unigram 与 BPE 两种模式）
         */
        internal fun fromVocabForTest(
            pieces: List<Triple<String, Float, Int>>,
            modelType: Int = MODEL_TYPE_UNIGRAM
        ): SentencePieceLiteTokenizer {
            val out = java.io.ByteArrayOutputStream()
            for ((piece, score, type) in pieces) {
                val sub = java.io.ByteArrayOutputStream()
                val strBytes = piece.toByteArray(Charsets.UTF_8)
                writeVarint(sub, (1 shl 3) or 2)
                writeVarint(sub, strBytes.size)
                sub.write(strBytes)

                writeVarint(sub, (2 shl 3) or 5)
                val bits = java.lang.Float.floatToIntBits(score)
                sub.write(bits and 0xFF)
                sub.write((bits ushr 8) and 0xFF)
                sub.write((bits ushr 16) and 0xFF)
                sub.write((bits ushr 24) and 0xFF)

                writeVarint(sub, (3 shl 3) or 0)
                writeVarint(sub, type)

                val payload = sub.toByteArray()
                writeVarint(out, (1 shl 3) or 2)
                writeVarint(out, payload.size)
                out.write(payload)
            }
            if (modelType != MODEL_TYPE_UNIGRAM) {
                val trainerSub = java.io.ByteArrayOutputStream()
                writeVarint(trainerSub, (3 shl 3) or 0)
                writeVarint(trainerSub, modelType)
                val trainerPayload = trainerSub.toByteArray()
                writeVarint(out, (2 shl 3) or 2)
                writeVarint(out, trainerPayload.size)
                out.write(trainerPayload)
            }
            return fromBytes(out.toByteArray())
        }

        private fun writeVarint(out: java.io.ByteArrayOutputStream, value: Int) {
            var v = value
            while ((v and 0x7F.inv()) != 0) {
                out.write((v and 0x7F) or 0x80)
                v = v ushr 7
            }
            out.write(v and 0x7F)
        }
    }

    private class ProtoReader(
        private val data: ByteArray,
        var pos: Int,
        private val end: Int
    ) {
        val isEof: Boolean get() = pos >= end

        fun readVarint(): Long {
            var shift = 0
            var result = 0L
            while (pos < end && shift < 64) {
                val b = data[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
            }
            return result
        }

        fun readFloat32(): Float {
            if (pos + 4 > end) {
                pos = end
                return 0f
            }
            val bits = (data[pos].toInt() and 0xFF) or
                ((data[pos + 1].toInt() and 0xFF) shl 8) or
                ((data[pos + 2].toInt() and 0xFF) shl 16) or
                ((data[pos + 3].toInt() and 0xFF) shl 24)
            pos += 4
            return java.lang.Float.intBitsToFloat(bits)
        }

        fun readString(): String {
            val len = readVarint().toInt().coerceAtLeast(0)
            val actualEnd = (pos + len).coerceAtMost(end)
            val str = String(data, pos, actualEnd - pos, Charsets.UTF_8)
            pos = actualEnd
            return str
        }

        fun skipField(wireType: Int) {
            when (wireType) {
                0 -> readVarint()
                1 -> pos = (pos + 8).coerceAtMost(end)
                2 -> {
                    val len = readVarint().toInt().coerceAtLeast(0)
                    pos = (pos + len).coerceAtMost(end)
                }
                5 -> pos = (pos + 4).coerceAtMost(end)
                else -> pos = end
            }
        }
    }
}
