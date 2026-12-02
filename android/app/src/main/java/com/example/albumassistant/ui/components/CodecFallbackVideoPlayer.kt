package com.example.albumassistant.ui.components

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.util.Log
import android.view.Surface
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/**
 * 本地视频 MediaExtractor + MediaCodec 硬解/软解自动回退播放器：
 * - 当系统 MediaPlayer（NuPlayer）因 MP4 `iso5`/`elst`/`ctts` B帧等容器差异报 `(1, -2147483648)` 时无缝接管；
 * - 优先尝试设备硬件解码器直接渲染到 TextureView Surface，若硬件解码器配置/起播失败则自动降级到 `c2.android.*`/`OMX.google.*` 软件解码器；
 * - 支持倍速、静音、拖动跳转、循环播放与后台自动停播。
 */
internal class CodecFallbackVideoPlayer(
    private val filePath: String,
    private val surface: Surface,
    private val onPrepared: (durationMs: Long, videoWidth: Int, videoHeight: Int) -> Unit,
    private val onFirstFrameRendered: () -> Unit,
    private val onError: (String) -> Unit
) {
    companion object {
        private const val TAG = "CodecFallbackPlayer"
        private const val DEQUEUE_TIMEOUT_US = 8_000L
    }

    private val released = AtomicBoolean(false)
    private val playing = AtomicBoolean(false)
    private val muted = AtomicBoolean(false)
    private val speedHundredths = AtomicInteger(100)
    private val pendingSeekMs = AtomicLong(-1L)
    private val currentPosMs = AtomicLong(0L)
    @Volatile
    private var totalDurationMs: Long = 0L

    private var workerThread: Thread? = null

    fun currentPositionMs(): Long = currentPosMs.get().coerceAtLeast(0L)

    fun isPlaying(): Boolean = !released.get() && playing.get()

    fun setPlaying(play: Boolean) {
        playing.set(play)
    }

    fun setMuted(mute: Boolean) {
        muted.set(mute)
    }

    fun setSpeed(speed: Float) {
        val h = (speed * 100f).roundToInt().coerceIn(25, 400)
        speedHundredths.set(h)
    }

    fun seekTo(ms: Long) {
        val clamped = ms.coerceIn(0L, totalDurationMs.coerceAtLeast(0L))
        currentPosMs.set(clamped)
        pendingSeekMs.set(clamped)
    }

    fun startAsync(autoPlay: Boolean, initialPosMs: Long, initialMuted: Boolean, initialSpeed: Float) {
        if (released.get() || workerThread != null) return
        playing.set(autoPlay)
        muted.set(initialMuted)
        setSpeed(initialSpeed)
        if (initialPosMs > 0L) {
            pendingSeekMs.set(initialPosMs)
        }
        workerThread = Thread({
            runPlaybackLoop()
        }, "CodecFallbackVideo-${File(filePath).name.take(16)}").apply {
            isDaemon = true
            start()
        }
    }

    fun release() {
        if (released.compareAndSet(false, true)) {
            playing.set(false)
            runCatching { workerThread?.interrupt() }
            workerThread = null
        }
    }

    private fun openDecoderForFormat(
        mime: String,
        format: MediaFormat,
        renderSurface: Surface?
    ): MediaCodec? {
        // 1. 先尝试系统默认解码器，再按软解 -> 其他候选依次回退，杜绝个别厂商 HW codec 拒播
        val candidates = ArrayList<String?>()
        candidates.add(null)
        runCatching {
            val list = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
            val swNames = list.filter { !it.isEncoder && mime in it.supportedTypes }
                .map { it.name }
                .sortedByDescending {
                    it.startsWith("c2.android.", ignoreCase = true) ||
                        it.startsWith("OMX.google.", ignoreCase = true)
                }
            candidates.addAll(swNames)
        }

        for (name in candidates.distinct()) {
            var codec: MediaCodec? = null
            try {
                codec = if (name == null) {
                    MediaCodec.createDecoderByType(mime)
                } else {
                    MediaCodec.createByCodecName(name)
                }
                codec.configure(format, renderSurface, null, 0)
                codec.start()
                Log.i(TAG, "Opened ${name ?: "default"} for $mime ($filePath)")
                return codec
            } catch (t: Throwable) {
                Log.w(TAG, "Decoder ${name ?: "default"} failed for $mime: ${t.message}")
                runCatching { codec?.release() }
            }
        }
        return null
    }

    private fun runPlaybackLoop() {
        val extractor = MediaExtractor()
        var videoCodec: MediaCodec? = null
        var audioExtractor: MediaExtractor? = null
        var audioCodec: MediaCodec? = null
        var audioTrack: AudioTrack? = null
        var audioThread: Thread? = null

        try {
            val file = File(filePath)
            if (!file.isFile || !file.canRead()) {
                onError("本地视频文件不可读")
                return
            }
            var extractorOk = false
            runCatching {
                try {
                    FileInputStream(file).use { fis ->
                        extractor.setDataSource(fis.fd)
                    }
                } catch (_: Throwable) {
                    extractor.setDataSource(file.absolutePath)
                }
                extractorOk = true
            }

            var videoTrackIndex = -1
            var videoFormat: MediaFormat? = null
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null

            if (extractorOk) {
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (videoTrackIndex < 0 && mime.startsWith("video/")) {
                        videoTrackIndex = i
                        videoFormat = fmt
                    } else if (audioTrackIndex < 0 && mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        audioFormat = fmt
                    }
                }
            }

            if (videoTrackIndex < 0 || videoFormat == null) {
                val rawTrack = Mp4RawTrackParser.parseVideoTrack(file)
                if (rawTrack != null) {
                    Log.i(TAG, "System extractor returned 0 tracks; using Mp4RawTrackParser (${rawTrack.samples.size} samples)")
                    runRawTrackPlaybackLoop(file, rawTrack)
                } else {
                    Log.w(TAG, "No playable video track found in $filePath (extractor tracks=${if (extractorOk) extractor.trackCount else -1})")
                    onError("未发现可解码视频轨道")
                }
                return
            }
            extractor.selectTrack(videoTrackIndex)

            val videoMime = videoFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            val rawW = videoFormat.getInteger(MediaFormat.KEY_WIDTH)
            val rawH = videoFormat.getInteger(MediaFormat.KEY_HEIGHT)
            val rot = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                videoFormat.containsKey(MediaFormat.KEY_ROTATION)
            ) {
                videoFormat.getInteger(MediaFormat.KEY_ROTATION)
            } else {
                0
            }
            val swap = rot == 90 || rot == 270
            val dispW = if (swap) rawH else rawW
            val dispH = if (swap) rawW else rawH
            val durMs = if (videoFormat.containsKey(MediaFormat.KEY_DURATION)) {
                (videoFormat.getLong(MediaFormat.KEY_DURATION) / 1000L).coerceAtLeast(0L)
            } else {
                0L
            }
            totalDurationMs = durMs

            videoCodec = openDecoderForFormat(videoMime, videoFormat, surface)
            if (videoCodec == null) {
                onError("设备视频解码器不支持该格式 ($videoMime)")
                return
            }

            onPrepared(durMs, dispW, dispH)

            // 若包含音轨且可打开解码器，伴随播放（纯无音轨 MP4 直接跳过）
            if (audioTrackIndex >= 0 && audioFormat != null) {
                runCatching {
                    val aExt = MediaExtractor()
                    FileInputStream(file).use { fis -> aExt.setDataSource(fis.fd) }
                    aExt.selectTrack(audioTrackIndex)
                    val aMime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty()
                    val aCodec = openDecoderForFormat(aMime, audioFormat, null)
                    if (aCodec != null) {
                        val sampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8000, 192000)
                        } else 44100
                        val channels = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                        } else 2
                        val chMask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
                        val minBuf = AudioTrack.getMinBufferSize(sampleRate, chMask, AudioFormat.ENCODING_PCM_16BIT)
                            .coerceAtLeast(4096)
                        val track = AudioTrack.Builder()
                            .setAudioAttributes(
                                AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                                    .build()
                            )
                            .setAudioFormat(
                                AudioFormat.Builder()
                                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                    .setSampleRate(sampleRate)
                                    .setChannelMask(chMask)
                                    .build()
                            )
                            .setBufferSizeInBytes(minBuf * 2)
                            .setTransferMode(AudioTrack.MODE_STREAM)
                            .build()
                        audioExtractor = aExt
                        audioCodec = aCodec
                        audioTrack = track
                        track.play()
                        audioThread = Thread({
                            runAudioLoop(aExt, aCodec, track)
                        }, "CodecFallbackAudio").apply {
                            isDaemon = true
                            start()
                        }
                    } else {
                        aExt.release()
                    }
                }
            }

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var firstRendered = false
            var basePtsUs = -1L
            var baseWallNs = -1L
            var lastSpeedH = speedHundredths.get()

            while (!released.get()) {
                val reqSeek = pendingSeekMs.getAndSet(-1L)
                if (reqSeek >= 0L) {
                    val targetUs = reqSeek * 1000L
                    extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    videoCodec.flush()
                    inputDone = false
                    outputDone = false
                    basePtsUs = -1L
                    baseWallNs = -1L
                    audioExtractor?.let { ae ->
                        runCatching {
                            ae.seekTo(targetUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                            audioCodec?.flush()
                        }
                    }
                }

                if (!playing.get() && firstRendered) {
                    basePtsUs = -1L
                    baseWallNs = -1L
                    try {
                        Thread.sleep(25L)
                    } catch (_: InterruptedException) {
                        break
                    }
                    continue
                }

                if (!inputDone) {
                    val inIdx = videoCodec.dequeueInputBuffer(DEQUEUE_TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = videoCodec.getInputBuffer(inIdx)
                        val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                        if (sampleSize < 0) {
                            videoCodec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                            videoCodec.queueInputBuffer(inIdx, 0, sampleSize, ptsUs, 0)
                            extractor.advance()
                        }
                    }
                }

                if (!outputDone) {
                    val outIdx = videoCodec.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US)
                    when {
                        outIdx >= 0 -> {
                            val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            val hasFrame = info.size > 0
                            if (hasFrame) {
                                val ptsUs = info.presentationTimeUs.coerceAtLeast(0L)
                                val curSpeedH = speedHundredths.get()
                                if (basePtsUs < 0L || curSpeedH != lastSpeedH) {
                                    basePtsUs = ptsUs
                                    baseWallNs = System.nanoTime()
                                    lastSpeedH = curSpeedH
                                } else {
                                    val speedFactor = curSpeedH / 100.0
                                    val deltaUs = ((ptsUs - basePtsUs) / speedFactor).toLong()
                                    val targetWallNs = baseWallNs + deltaUs * 1000L
                                    while (!released.get() && playing.get()) {
                                        val remainNs = targetWallNs - System.nanoTime()
                                        if (remainNs <= 1_000_000L) break
                                        val sleepMs = (remainNs / 1_000_000L).coerceAtMost(20L)
                                        try {
                                            Thread.sleep(sleepMs)
                                        } catch (_: InterruptedException) {
                                            break
                                        }
                                    }
                                }
                                currentPosMs.set((ptsUs / 1000L).coerceAtLeast(0L))
                            }
                            videoCodec.releaseOutputBuffer(outIdx, hasFrame)
                            if (hasFrame && !firstRendered) {
                                firstRendered = true
                                onFirstFrameRendered()
                            }
                            if (eos) {
                                outputDone = true
                            }
                        }
                    }
                }

                if (outputDone && !released.get()) {
                    // 无缝循环播回开头
                    extractor.seekTo(0L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    videoCodec.flush()
                    audioExtractor?.let { ae ->
                        runCatching {
                            ae.seekTo(0L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                            audioCodec?.flush()
                        }
                    }
                    inputDone = false
                    outputDone = false
                    basePtsUs = -1L
                    baseWallNs = -1L
                    currentPosMs.set(0L)
                }
            }
        } catch (t: Throwable) {
            if (!released.get()) {
                Log.w(TAG, "CodecFallback playback error for $filePath", t)
                onError(t.message ?: "视频解码失败")
            }
        } finally {
            runCatching { audioThread?.interrupt() }
            runCatching { audioTrack?.stop() }
            runCatching { audioTrack?.release() }
            runCatching { audioCodec?.stop() }
            runCatching { audioCodec?.release() }
            runCatching { audioExtractor?.release() }
            runCatching { videoCodec?.stop() }
            runCatching { videoCodec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun runRawTrackPlaybackLoop(file: File, track: Mp4RawTrackParser.ParsedVideoTrack) {
        var videoCodec: MediaCodec? = null
        var raf: java.io.RandomAccessFile? = null
        try {
            val format = track.toMediaFormat()
            val swap = track.rotationDegrees == 90 || track.rotationDegrees == 270
            val dispW = if (swap) track.height else track.width
            val dispH = if (swap) track.width else track.height
            totalDurationMs = track.durationMs

            videoCodec = openDecoderForFormat(track.mime, format, surface)
            if (videoCodec == null) {
                onError("设备视频解码器不支持该格式 (${track.mime})")
                return
            }

            onPrepared(track.durationMs, dispW, dispH)
            raf = java.io.RandomAccessFile(file, "r")
            val samples = track.samples
            if (samples.isEmpty()) {
                onError("视频无有效采样帧")
                return
            }

            val info = MediaCodec.BufferInfo()
            var sampleCursor = 0
            var inputDone = false
            var outputDone = false
            var firstRendered = false
            var basePtsUs = -1L
            var baseWallNs = -1L
            var lastSpeedH = speedHundredths.get()

            while (!released.get()) {
                val reqSeek = pendingSeekMs.getAndSet(-1L)
                if (reqSeek >= 0L) {
                    val targetUs = reqSeek * 1000L
                    var syncIdx = 0
                    for (i in samples.indices) {
                        if (samples[i].isSync && samples[i].ptsUs <= targetUs) {
                            syncIdx = i
                        } else if (samples[i].ptsUs > targetUs) {
                            break
                        }
                    }
                    sampleCursor = syncIdx
                    videoCodec.flush()
                    inputDone = false
                    outputDone = false
                    basePtsUs = -1L
                    baseWallNs = -1L
                }

                if (!playing.get() && firstRendered) {
                    basePtsUs = -1L
                    baseWallNs = -1L
                    try {
                        Thread.sleep(25L)
                    } catch (_: InterruptedException) {
                        break
                    }
                    continue
                }

                if (!inputDone) {
                    val inIdx = videoCodec.dequeueInputBuffer(DEQUEUE_TIMEOUT_US)
                    if (inIdx >= 0) {
                        if (sampleCursor >= samples.size) {
                            videoCodec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val s = samples[sampleCursor++]
                            val raw = ByteArray(s.size)
                            raf.seek(s.fileOffset)
                            raf.readFully(raw)
                            val annexB = Mp4RawTrackParser.convertLengthPrefixedToAnnexB(raw, track.nalLengthSize)
                            val inBuf = videoCodec.getInputBuffer(inIdx)
                            if (inBuf != null && inBuf.capacity() >= annexB.size) {
                                inBuf.clear()
                                inBuf.put(annexB)
                                val flags = if (s.isSync) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                                videoCodec.queueInputBuffer(inIdx, 0, annexB.size, s.ptsUs, flags)
                            } else {
                                videoCodec.queueInputBuffer(inIdx, 0, 0, s.ptsUs, 0)
                            }
                        }
                    }
                }

                if (!outputDone) {
                    val outIdx = videoCodec.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US)
                    if (outIdx >= 0) {
                        val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        val hasFrame = info.size > 0
                        if (hasFrame) {
                            val ptsUs = info.presentationTimeUs.coerceAtLeast(0L)
                            val curSpeedH = speedHundredths.get()
                            if (basePtsUs < 0L || curSpeedH != lastSpeedH) {
                                basePtsUs = ptsUs
                                baseWallNs = System.nanoTime()
                                lastSpeedH = curSpeedH
                            } else {
                                val speedFactor = curSpeedH / 100.0
                                val deltaUs = ((ptsUs - basePtsUs) / speedFactor).toLong()
                                val targetWallNs = baseWallNs + deltaUs * 1000L
                                while (!released.get() && playing.get()) {
                                    val remainNs = targetWallNs - System.nanoTime()
                                    if (remainNs <= 1_000_000L) break
                                    val sleepMs = (remainNs / 1_000_000L).coerceAtMost(20L)
                                    try {
                                        Thread.sleep(sleepMs)
                                    } catch (_: InterruptedException) {
                                        break
                                    }
                                }
                            }
                            currentPosMs.set((ptsUs / 1000L).coerceAtLeast(0L))
                        }
                        videoCodec.releaseOutputBuffer(outIdx, hasFrame)
                        if (hasFrame && !firstRendered) {
                            firstRendered = true
                            onFirstFrameRendered()
                        }
                        if (eos) {
                            outputDone = true
                        }
                    }
                }

                if (outputDone && !released.get()) {
                    sampleCursor = 0
                    videoCodec.flush()
                    inputDone = false
                    outputDone = false
                    basePtsUs = -1L
                    baseWallNs = -1L
                    currentPosMs.set(0L)
                }
            }
        } catch (t: Throwable) {
            if (!released.get()) {
                Log.w(TAG, "RawTrack playback error for $filePath", t)
                onError(t.message ?: "视频解码失败")
            }
        } finally {
            runCatching { raf?.close() }
            runCatching { videoCodec?.stop() }
            runCatching { videoCodec?.release() }
        }
    }

    private fun runAudioLoop(
        aExt: MediaExtractor,
        aCodec: MediaCodec,
        track: AudioTrack
    ) {
        val info = MediaCodec.BufferInfo()
        var inDone = false
        var lastMuted = !muted.get()
        while (!released.get() && !Thread.currentThread().isInterrupted) {
            val m = muted.get()
            if (m != lastMuted) {
                lastMuted = m
                runCatching { track.setVolume(if (m) 0f else 1f) }
            }
            if (!playing.get()) {
                try {
                    Thread.sleep(25L)
                } catch (_: InterruptedException) {
                    break
                }
                continue
            }
            if (!inDone) {
                val inIdx = aCodec.dequeueInputBuffer(DEQUEUE_TIMEOUT_US)
                if (inIdx >= 0) {
                    val buf = aCodec.getInputBuffer(inIdx)
                    val sz = if (buf != null) aExt.readSampleData(buf, 0) else -1
                    if (sz < 0) {
                        aCodec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inDone = true
                    } else {
                        aCodec.queueInputBuffer(inIdx, 0, sz, aExt.sampleTime.coerceAtLeast(0L), 0)
                        aExt.advance()
                    }
                }
            }
            val outIdx = aCodec.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US)
            if (outIdx >= 0) {
                val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                val outBuf = aCodec.getOutputBuffer(outIdx)
                if (outBuf != null && info.size > 0 && !muted.get()) {
                    val pcm = ByteArray(info.size)
                    outBuf.position(info.offset)
                    outBuf.get(pcm)
                    track.write(pcm, 0, pcm.size)
                }
                aCodec.releaseOutputBuffer(outIdx, false)
                if (eos) {
                    aExt.seekTo(0L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    aCodec.flush()
                    inDone = false
                }
            }
        }
    }
}
