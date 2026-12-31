package com.monish.ipcamera

import org.json.JSONObject
import org.webrtc.DataChannel
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import android.os.SystemClock

/** Reliable, ordered, encrypted SCTP data channel. No recording bytes travel through Firebase. */
class RecordingChannel(private val channel: DataChannel, private val store: RecordingStore) {
    private val worker = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)
    private val lock = Any()
    @Volatile private var closed = false
    init {
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) {}
            override fun onStateChange() {}
            override fun onMessage(buffer: DataChannel.Buffer) {
                if (closed || buffer.binary || buffer.data.remaining() > 4096 || !busy.compareAndSet(false,true)) return
                val bytes = ByteArray(buffer.data.remaining()); buffer.data.get(bytes)
                try { worker.execute { try { handle(JSONObject(String(bytes, Charsets.UTF_8))) } catch (_: Exception) {
                    try { sendJson(JSONObject().put("type","error").put("message","Recording unavailable or transfer interrupted")) } catch (_: Exception) {}
                } finally { busy.set(false) } } }
                catch (_: Exception) { busy.set(false) }
            }
        })
    }
    private fun handle(req: JSONObject) {
        val rid = req.optString("rid")
        if (!rid.matches(Regex("[A-Za-z0-9_-]{1,80}"))) return
        try {
            when (req.optString("type")) {
                "list" -> {
                    val from = req.optLong("from",0)
                    val to = req.optLong("to",System.currentTimeMillis()+86_400_000)
                    val before = req.optString("before","").take(80)
                    require(from >= 0 && to > from && to <= System.currentTimeMillis()+172_800_000)
                    sendJson(store.list(from,to,before).put("rid",rid))
                }
                "clip" -> {
                    val id = req.optString("id")
                    val lease = store.open(id) ?: error("Recording was removed, is unavailable, or exceeds clip limit")
                    lease.use {
                        val size = it.file.length()
                        sendJson(JSONObject().put("type","clipStart").put("rid",rid).put("id",id).put("bytes",size))
                        val buf = ByteArray(16 * 1024)
                        var count = 0L
                        while (!closed) {
                            val n = it.input.read(buf)
                            if (n < 0) break
                            if (count + n > size) error("Recording changed")
                            send(buf.copyOf(n),true)
                            count += n
                        }
                        if (count != size) error("Incomplete recording")
                        sendJson(JSONObject().put("type","clipEnd").put("rid",rid).put("id",id))
                    }
                }
                else -> error("Unsupported request")
            }
        } catch (_: Exception) {
            try { sendJson(JSONObject().put("type","error").put("rid",rid).put("message","Recording unavailable, deleted, or connection interrupted")) } catch (_: Exception) {}
        }
    }
    private fun sendJson(json: JSONObject) = send(json.toString().toByteArray(Charsets.UTF_8),false)
    private fun send(bytes: ByteArray, binary: Boolean) {
        val timeout = SystemClock.elapsedRealtime() + 20_000
        while (!closed && SystemClock.elapsedRealtime() < timeout) {
            val sent = synchronized(lock) {
                if (closed || channel.state() != DataChannel.State.OPEN) error("Channel closed")
                if (channel.bufferedAmount() < 256 * 1024) channel.send(DataChannel.Buffer(ByteBuffer.wrap(bytes),binary)) else false
            }
            if (sent) return
            Thread.sleep(15)
        }
        error("Transfer stalled")
    }
    fun close() {
        closed = true
        worker.shutdownNow()
        try { channel.unregisterObserver() } catch (_: Exception) {}
        synchronized(lock) {
            try { channel.close() } catch (_: Exception) {}
            try { channel.dispose() } catch (_: Exception) {}
        }
    }
}
