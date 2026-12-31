package com.monish.ipcamera

import android.os.SystemClock
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import kotlin.math.abs

/** Compare a 24×18 luminance grid at most once per second. Never save or upload images. */
class MotionDetector(private val report: (Int) -> Unit) : VideoSink {
    private var lastSample = Long.MIN_VALUE
    private var lastEvent = Long.MIN_VALUE
    private var ignoreUntil = 0L
    private var previous: IntArray? = null

    @Synchronized fun reset() {
        previous = null
        lastSample = Long.MIN_VALUE
        ignoreUntil = SystemClock.elapsedRealtime() + 2500
    }

    @Synchronized override fun onFrame(frame: VideoFrame) {
        val now = SystemClock.elapsedRealtime()
        if (now < ignoreUntil || (lastSample != Long.MIN_VALUE && now - lastSample < 1000)) return
        lastSample = now
        val i420 = try { frame.buffer.toI420() } catch (_: RuntimeException) { null } ?: return
        try {
            val y = i420.dataY
            val stride = i420.strideY
            val w = i420.width
            val h = i420.height
            if (w < 24 || h < 18) return
            val current = IntArray(24 * 18)
            for (row in 0 until 18) {
                val sy = ((row * 2 + 1) * h / 36).coerceAtMost(h - 1)
                for (col in 0 until 24) {
                    val sx = ((col * 2 + 1) * w / 48).coerceAtMost(w - 1)
                    current[row * 24 + col] = y.get(sy * stride + sx).toInt() and 255
                }
            }
            val old = previous
            previous = current
            if (old == null) return
            val score = changedPercent(old, current)
            if (score >= 12 && (lastEvent == Long.MIN_VALUE || now - lastEvent >= 15000)) {
                lastEvent = now
                report(score)
            }
        } catch (_: RuntimeException) {
            // A transient unsupported frame must not interrupt the camera stream.
            previous = null
        } finally {
            i420.release()
        }
    }

    companion object {
        // Subtract the median luminance shift to reduce false events from uniform exposure changes.
        fun changedPercent(previous: IntArray, current: IntArray): Int {
            require(previous.size == current.size && current.isNotEmpty())
            val differences = IntArray(current.size) { current[it] - previous[it] }
            val sorted = differences.sortedArray()
            val shift = sorted[sorted.size / 2]
            return 100 * differences.count { abs(it - shift) >= 24 } / differences.size
        }
    }
}
