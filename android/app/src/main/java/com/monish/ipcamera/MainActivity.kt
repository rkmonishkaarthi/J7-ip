package com.monish.ipcamera

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.*
import com.google.firebase.auth.FirebaseAuth

class MainActivity : Activity() {
    private val auth by lazy { FirebaseAuth.getInstance() }
    private lateinit var status: TextView
    private lateinit var email: EditText
    private lateinit var password: EditText
    private lateinit var signIn: Button
    private lateinit var start: Button
    private lateinit var stop: Button
    private lateinit var signOut: Button
    private lateinit var quality: Spinner
    private lateinit var front: CheckBox
    private lateinit var audio: CheckBox
    private lateinit var motion: CheckBox
    private lateinit var recordMode: Spinner
    private lateinit var storage: Spinner
    private lateinit var quota: Spinner
    private lateinit var telegram: CheckBox
    private lateinit var token: EditText
    private lateinit var chat: EditText
    private lateinit var cooldown: Spinner
    private lateinit var findChat: Button
    private lateinit var testAlert: Button
    private lateinit var telegramNote: TextView
    private var settingsOwner: String? = null
    private var telegramBusy = false
    private val quotas = listOf(256,512,1024,2048,4096)
    private val cooldowns = listOf(30,60,120,300)
    private val updater = android.os.Handler(android.os.Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() { render(); updater.postDelayed(this, 1000) }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 36, 24, 24) }
        fun label(s: String) = TextView(this).apply { text = s; textSize = 16f; setPadding(0, 10, 0, 10) }
        fun button(s: String, action: () -> Unit) = Button(this).apply { text = s; setOnClickListener { action() } }
        box.addView(label("J7 IP Camera · v1.2").apply { textSize = 28f })
        box.addView(label("Private camera · audio and motion detection are optional. Tap Enable camera before leaving this screen."))
        status = label(""); box.addView(status)
        email = EditText(this).apply { hint = "Owner email"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS }
        password = EditText(this).apply { hint = "Password"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        box.addView(email); box.addView(password)
        signIn = button("Sign in") {
            val e = email.text.toString().trim(); val p = password.text.toString()
            if (e.isBlank() || p.isBlank()) { toast("Enter email and password"); return@button }
            signIn.isEnabled = false
            auth.signInWithEmailAndPassword(e, p).addOnCompleteListener {
                signIn.isEnabled = true
                if (it.isSuccessful) { password.text.clear(); render() } else toast("Sign-in failed. Check credentials and Firebase setup.")
            }
        }; box.addView(signIn)
        quality = Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("480p · 15 fps", "720p · 15 fps", "360p · 10 fps")) }
        box.addView(label("Video quality (applies on next enable)")); box.addView(quality)
        front = CheckBox(this).apply { text = "Start with front camera" }; box.addView(front)
        audio = CheckBox(this).apply { text = "Allow two-way audio during live viewing" }; box.addView(audio)
        motion = CheckBox(this).apply { text = "Detect motion even when not viewing (camera stays on)" }; box.addView(motion)
        fun spinner(items: List<String>) = Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items) }
        box.addView(label("Local recording (video only)"))
        recordMode = spinner(listOf("Off","Continuous recording","Motion-triggered recording")); box.addView(recordMode)
        box.addView(label("Recording storage — private app folder"))
        storage = spinner(listOf("Internal storage","Removable SD card")); box.addView(storage)
        box.addView(label("Maximum recording storage (oldest clips deleted automatically)"))
        quota = spinner(quotas.map { "$it MB" }); quota.setSelection(2); box.addView(quota)
        box.addView(label("Telegram motion alerts"))
        telegram = CheckBox(this).apply { text = "Send Telegram alerts when motion detected" }; box.addView(telegram)
        token = EditText(this).apply { hint = "Private Telegram bot token"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; isSingleLine = true }; box.addView(token)
        chat = EditText(this).apply { hint = "Telegram chat ID"; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED }; box.addView(chat)
        cooldown = spinner(cooldowns.map { "Alert every $it seconds at most" }); cooldown.setSelection(1); box.addView(cooldown)
        telegramNote = label("Create a bot, send /start from your Telegram account, then find chat ID and send a test."); box.addView(telegramNote)
        findChat = button("Find private chat ID") { telegramAction(true) }; box.addView(findChat)
        testAlert = button("Send test Telegram alert") { telegramAction(false) }; box.addView(testAlert)
        box.addView(label("Recordings are app-private and are deleted if the app is uninstalled. Download important clips before updating or clearing app data."))
        start = button("Enable camera") { requestCamera() }; box.addView(start)
        stop = button("Disable camera") { stopService(Intent(this, CameraService::class.java)); render() }; box.addView(stop)
        signOut = button("Sign out") { stopService(Intent(this, CameraService::class.java)); auth.signOut(); render() }; box.addView(signOut)
        box.addView(label("Keep the phone ventilated. Use a healthy battery and charger. Only place the camera where recording is permitted."))
        setContentView(ScrollView(this).apply { addView(box) })
        render()
    }
    override fun onResume() { super.onResume(); updater.post(refresh) }
    override fun onPause() { updater.removeCallbacks(refresh); super.onPause() }
    private fun render() {
        val logged = auth.currentUser != null
        val running = CameraService.running
        val uid = auth.currentUser?.uid
        if (uid != settingsOwner) { settingsOwner = uid; loadSettings(uid) }
        status.text = if (logged) "Signed in: ${auth.currentUser?.email}\n${CameraService.message}\n${CameraService.recordStatus}\n${CameraService.telegramStatus}" else "Sign in using the owner account created in Firebase."
        listOf(email,password,signIn).forEach { it.visibility = if (logged) View.GONE else View.VISIBLE }
        listOf(start,stop,signOut,quality,front,audio,motion,recordMode,storage,quota,telegram,token,chat,cooldown,findChat,testAlert,telegramNote).forEach { it.visibility = if (logged) View.VISIBLE else View.GONE }
        start.isEnabled = logged && !running; stop.isEnabled = running
        quality.isEnabled = !running; front.isEnabled = !running; audio.isEnabled = !running; motion.isEnabled = !running
        listOf(recordMode,storage,quota,telegram,token,chat,cooldown).forEach { it.isEnabled = !running }
        findChat.isEnabled = !running && !telegramBusy; testAlert.isEnabled = !running && !telegramBusy
    }
    private fun prefs(uid: String) = getSharedPreferences("camera-settings-$uid", MODE_PRIVATE)
    private fun loadSettings(uid: String?) {
        val p = uid?.let { prefs(it) }
        recordMode.setSelection((p?.getInt("mode",0) ?: 0).coerceIn(0,2))
        storage.setSelection((p?.getInt("storage",0) ?: 0).coerceIn(0,1))
        quota.setSelection((p?.getInt("quota",2) ?: 2).coerceIn(0,quotas.lastIndex))
        telegram.isChecked = p?.getBoolean("telegram",false) == true
        token.setText(p?.getString("token","") ?: "")
        chat.setText(p?.getString("chat","") ?: "")
        cooldown.setSelection((p?.getInt("cooldown",1) ?: 1).coerceIn(0,cooldowns.lastIndex))
    }
    private fun telegramAction(find: Boolean) {
        val uid = auth.currentUser?.uid ?: return
        val t = token.text.toString().trim()
        val id = chat.text.toString().trim()
        if (!TelegramAlerts.tokenValid(t) || (!find && !TelegramAlerts.chatValid(id))) { toast("Enter a valid bot token and chat ID"); return }
        if (telegramBusy) return
        telegramBusy = true
        telegramNote.text = if (find) "Looking for a private chat…" else "Sending test…"
        render()
        Thread {
            val found = if (find) TelegramAlerts.findPrivateChat(t) else null
            val sent = if (!find) TelegramAlerts.send(t,id,"J7 Camera test alert — Telegram is connected.") else false
            runOnUiThread {
                telegramBusy = false
                if (auth.currentUser?.uid == uid) {
                    if (found != null) chat.setText(found)
                    telegramNote.text = if (find) { if (found != null) "Chat found — tap Send test and confirm it arrives in your own chat" else "No private chat found. Send /start to your bot and try again." }
                        else if (sent) "Test sent. Confirm you received it in your chat." else "Test failed. Check token, chat ID and connection."
                }
                render()
            }
        }.start()
    }
    private fun requestCamera() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 10); return
        }
        if (audio.isChecked && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 12); return
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 11); return
        }
        enable()
    }
    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, grants: IntArray) {
        super.onRequestPermissionsResult(code, permissions, grants)
        if (code == 10 && grants.firstOrNull() == PackageManager.PERMISSION_GRANTED) requestCamera()
        else if (code == 12) {
            if (grants.firstOrNull() != PackageManager.PERMISSION_GRANTED) { audio.isChecked = false; toast("Microphone denied — continuing without audio") }; requestCamera()
        }
        else if (code == 11) enable()
        else toast("Camera permission is required")
    }
    private fun enable() {
        val uid = auth.currentUser?.uid ?: return
        val t = token.text.toString().trim()
        val id = chat.text.toString().trim()
        if (telegram.isChecked && (!TelegramAlerts.tokenValid(t) || !TelegramAlerts.chatValid(id))) { toast("Set valid Telegram credentials or turn alerts off"); return }
        prefs(uid).edit().putInt("mode",recordMode.selectedItemPosition).putInt("storage",storage.selectedItemPosition)
            .putInt("quota",quota.selectedItemPosition).putBoolean("telegram",telegram.isChecked).putString("token",t)
            .putString("chat",id).putInt("cooldown",cooldown.selectedItemPosition).apply()
        val i = Intent(this, CameraService::class.java).putExtra("quality", quality.selectedItemPosition).putExtra("front", front.isChecked).putExtra("audio", audio.isChecked).putExtra("motion", motion.isChecked).putExtra("recordMode",recordMode.selectedItemPosition).putExtra("sd",storage.selectedItemPosition==1).putExtra("limit",quotas[quota.selectedItemPosition].toLong()*1024*1024).putExtra("cooldown",cooldowns[cooldown.selectedItemPosition])
        try { if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i) } catch (e: Exception) { toast("Cannot start: ${e.message}") }
    }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
