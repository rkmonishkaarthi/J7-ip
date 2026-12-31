package com.monish.ipcamera

import android.os.SystemClock
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Private device settings only. Token is never sent to Firebase, a dashboard, or logs. */
class TelegramAlerts(private val token: String, private val chat: String, private val cooldownSeconds: Int, private val status: (String) -> Unit) {
    private val worker = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)
    private var lastAt = Long.MIN_VALUE
    @Volatile private var closed = false
    fun motion(facing: String, score: Int) {
        if (closed) return
        val now = SystemClock.elapsedRealtime()
        if (lastAt != Long.MIN_VALUE && now - lastAt < cooldownSeconds * 1000L) return
        if (!busy.compareAndSet(false,true)) return
        lastAt = now
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z",Locale.getDefault()).format(Date())
        try { worker.execute {
            try {
                if (!closed) {
                    val ok = send(token,chat,"J7 Camera: motion detected\nCamera: $facing\nTime: $time\nChange score: $score%")
                    if (!closed) status(if (ok) "Telegram motion alert sent" else "Telegram alert failed — check network, token and chat ID")
                }
            } finally { busy.set(false) }
        } } catch (_: Exception) { busy.set(false) }
    }
    fun close() { closed=true; worker.shutdownNow() }
    companion object {
        fun tokenValid(token: String) = token.matches(Regex("[0-9]{5,20}:[A-Za-z0-9_-]{20,100}"))
        fun chatValid(chat: String) = chat.matches(Regex("-?[0-9]{1,20}"))
        private fun call(token: String, method: String, payload: JSONObject): JSONObject? {
            if (!tokenValid(token)) return null
            var connection: HttpsURLConnection? = null
            return try {
                connection = URL("https://api.telegram.org/bot$token/$method").openConnection() as HttpsURLConnection
                connection.requestMethod="POST"
                connection.instanceFollowRedirects=false
                connection.connectTimeout=7000; connection.readTimeout=7000
                connection.doOutput=true
                connection.setRequestProperty("Content-Type","application/json; charset=utf-8")
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                if (connection.responseCode != 200) null
                else connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }.takeIf { it.optBoolean("ok") }
            } catch (_: Exception) { null } finally { connection?.disconnect() }
        }
        fun send(token: String, chat: String, text: String): Boolean {
            if (!chatValid(chat)) return false
            return call(token,"sendMessage",JSONObject().put("chat_id",chat).put("text",text)) != null
        }
        fun findPrivateChat(token: String): String? {
            val result = call(token,"getUpdates",JSONObject().put("limit",100).put("timeout",0))?.optJSONArray("result") ?: return null
            for (i in result.length()-1 downTo 0) {
                val chat = result.optJSONObject(i)?.optJSONObject("message")?.optJSONObject("chat") ?: continue
                if (chat.optString("type") == "private" && chat.optString("id").let(::chatValid)) return chat.optString("id")
            }
            return null
        }
    }
}
