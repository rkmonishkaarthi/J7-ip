package com.monish.ipcamera

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/** Bounded frame queue, video-only AVC MP4, ~30-second finalized segments.
 * Uses the existing WebRTC camera frames rather than opening a second camera. */
class ClipRecorder(
    private val store: RecordingStore,
    private val directory: File,
    private val limit: Long,
    private val continuous: Boolean,
    private val status: (String) -> Unit
) : VideoSink {
    private val worker = HandlerThread("J7Recorder").apply { start() }
    private val handler = Handler(worker.looper)
    private val pending = AtomicBoolean(false)
    @Volatile private var closed = false
    @Volatile private var until = 0L
    @Volatile private var lastFrame = 0L
    private var segment: Segment? = null
    private var retryAt = 0L
    fun trigger() { until = SystemClock.elapsedRealtime() + 30_000 }
    fun stop() { if (closed) return; closed = true; handler.post { finish(); worker.quitSafely() } }
    fun rotate() { if (!closed) handler.post { finish() } }

    override fun onFrame(frame: VideoFrame) {
        val now = SystemClock.elapsedRealtime()
        if (closed || now - lastFrame < 125 || !pending.compareAndSet(false, true)) return
        lastFrame = now
        if (!continuous && now >= until) {
            if (!handler.post { try { finish() } finally { pending.set(false) } }) pending.set(false)
            return
        }
        // Convert and scale on the frame callback, then hand an independent I420 buffer to the encoder worker.
        // Never retain camera textures across threads or queue unbounded frames.
        var source: VideoFrame.I420Buffer? = null
        var scaled: VideoFrame.Buffer? = null
        var i420: VideoFrame.I420Buffer? = null
        try {
            source = frame.buffer.toI420() ?: error("Camera frame unavailable")
            val factor = minOf(1.0, 640.0 / maxOf(source.width, source.height))
            val w = ((source.width * factor).toInt() / 2 * 2).coerceAtLeast(2)
            val h = ((source.height * factor).toInt() / 2 * 2).coerceAtLeast(2)
            scaled = source.cropAndScale(0, 0, source.width, source.height, w, h)
            i420 = scaled.toI420() ?: error("Frame conversion unavailable")
            val image = i420
            val rotation = frame.rotation
            if (handler.post { try { if (!closed) encode(image, rotation, now) } finally { image.release(); pending.set(false) } }) i420 = null
            else pending.set(false)
        } catch (_: Exception) { pending.set(false) }
        finally { i420?.release(); scaled?.release(); source?.release() }
    }

    private fun encode(image: VideoFrame.I420Buffer, rotation: Int, now: Long) {
        if (now < retryAt) return
        try {
            var s = segment
            if (s != null && (now - s.started >= 30_000 || s.w != image.width || s.h != image.height || s.rotation != rotation)) {
                finish(); s = null
            }
            if (s == null) {
                if (!store.makeRoom(directory, limit)) { status("Recording paused: storage limit or low free space"); retryAt = now + 30_000; return }
                s = Segment(store.nextPart(directory), image.width, image.height, rotation, now)
                segment = s
                status("Recording locally · video only")
            }
            s.frame(image, (now - s.started) * 1000)
        } catch (_: Exception) {
            segment?.abort(); segment = null; retryAt = now + 30_000
            status("Recording encoder unavailable or busy — retrying; try lower live quality")
        }
    }
    private fun finish() {
        val s = segment ?: return
        segment = null
        try {
            if (s.finish() && store.publish(s.part)) {
                store.makeRoom(directory, limit, 0)
                status(if (continuous) "Recording segment saved" else "Motion clip saved")
            } else { s.part.delete(); status("Incomplete recording discarded") }
        } catch (_: Exception) { s.abort(); status("Recording could not be finalized") }
    }

    private class Segment(val part: File, val w: Int, val h: Int, val rotation: Int, val started: Long) {
        private val codec: MediaCodec
        private val muxer: MediaMuxer
        private val planar: Boolean
        private var track = -1
        private var muxStarted = false
        private var samples = 0
        private var released = false
        private var pts = -1L
        private val chroma = ByteArray(w)
        private val info = MediaCodec.BufferInfo()
        init {
            val mime = MediaFormat.MIMETYPE_VIDEO_AVC
            val planarColor = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
            val semiColor = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
            val candidates = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder && it.supportedTypes.any { t -> t.equals(mime, true) } }
                .sortedBy { if (it.name.startsWith("OMX.google",true) || it.name.startsWith("c2.android",true)) 1 else 0 }
            var startedCodec: MediaCodec? = null
            var isPlanar = false
            for (candidate in candidates) {
                val caps = try { candidate.getCapabilitiesForType(mime) } catch (_: Exception) { continue }
                val supported = listOf(planarColor, semiColor).filter { caps.colorFormats.contains(it) }
                for (color in supported) {
                    var attempt: MediaCodec? = null
                    try {
                        val format = MediaFormat.createVideoFormat(mime,w,h)
                        format.setInteger(MediaFormat.KEY_COLOR_FORMAT,color)
                        format.setInteger(MediaFormat.KEY_BIT_RATE,600_000)
                        format.setInteger(MediaFormat.KEY_FRAME_RATE,8)
                        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1)
                        attempt = MediaCodec.createByCodecName(candidate.name)
                        attempt.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE)
                        attempt.start()
                        startedCodec = attempt; isPlanar = color == planarColor; break
                    } catch (_: Exception) { try { attempt?.release() } catch (_: Exception) {} }
                }
                if (startedCodec != null) break
            }
            codec = startedCodec ?: error("No compatible H.264 encoder")
            planar = isPlanar
            try {
                muxer = MediaMuxer(part.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                if (rotation in listOf(0,90,180,270)) muxer.setOrientationHint(rotation)
            } catch (e: Exception) { try { codec.stop(); codec.release() } catch (_: Exception) {}; part.delete(); throw e }
        }
        private fun copyPlane(dst: ByteBuffer, src: ByteBuffer, stride: Int, width: Int, height: Int) {
            val row = src.duplicate()
            for (y in 0 until height) { row.clear(); row.position(y * stride); row.limit(y * stride + width); dst.put(row) }
        }
        fun frame(image: VideoFrame.I420Buffer, time: Long) {
            drain(false)
            val index = codec.dequeueInputBuffer(0)
            if (index < 0) return
            val buffer = codec.getInputBuffer(index) ?: error("No encoder input buffer")
            buffer.clear()
            copyPlane(buffer,image.dataY,image.strideY,w,h)
            if (planar) {
                copyPlane(buffer,image.dataU,image.strideU,w/2,h/2)
                copyPlane(buffer,image.dataV,image.strideV,w/2,h/2)
            } else {
                val u = image.dataU; val v = image.dataV
                for (y in 0 until h/2) {
                    for (x in 0 until w/2) { chroma[2*x] = u.get(y*image.strideU+x); chroma[2*x+1] = v.get(y*image.strideV+x) }
                    buffer.put(chroma)
                }
            }
            pts = maxOf(time,pts+1)
            codec.queueInputBuffer(index,0,w*h*3/2,pts,0)
            drain(false)
            if (part.length() > RecordingStore.MAX_CLIP_BYTES) error("Clip exceeded size limit")
        }
        private fun drain(wait: Boolean): Boolean {
            val deadline = SystemClock.elapsedRealtime() + if (wait) 1800 else 80
            do {
                val index = codec.dequeueOutputBuffer(info, if (wait) 10_000 else 0)
                when {
                    index == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!wait) return false
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (muxStarted) error("Encoder format changed")
                        track = muxer.addTrack(codec.outputFormat); muxer.start(); muxStarted = true
                    }
                    index >= 0 -> {
                        val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        try {
                            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && muxStarted) {
                                val buffer = codec.getOutputBuffer(index) ?: error("No encoder output")
                                buffer.position(info.offset); buffer.limit(info.offset + info.size)
                                muxer.writeSampleData(track,buffer,info); samples++
                            }
                        } finally { codec.releaseOutputBuffer(index,false) }
                        if (eos) return true
                    }
                }
            } while (SystemClock.elapsedRealtime() < deadline)
            return false
        }
        fun finish(): Boolean {
            if (released) return false
            var sent = false
            val end = SystemClock.elapsedRealtime() + 1200
            try {
                while (SystemClock.elapsedRealtime() < end) {
                    val index = codec.dequeueInputBuffer(10_000)
                    if (index >= 0) { codec.queueInputBuffer(index,0,0,maxOf(pts+1,0),MediaCodec.BUFFER_FLAG_END_OF_STREAM); sent=true; break }
                    drain(false)
                }
                val eos = sent && drain(true)
                val valid = eos && muxStarted && samples > 0
                release()
                return valid && part.length() > 0
            } catch (_: Exception) { abort(); return false }
        }
        private fun release() {
            if (released) return
            released = true
            try { codec.stop() } catch (_: Exception) {}
            try { codec.release() } catch (_: Exception) {}
            try { if (muxStarted) muxer.stop() } finally { muxer.release() }
        }
        fun abort() { try { release() } catch (_: Exception) {}; part.delete() }
    }
}
