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
    private val updater = android.os.Handler(android.os.Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() { render(); updater.postDelayed(this, 1000) }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 36, 24, 24) }
        fun label(s: String) = TextView(this).apply { text = s; textSize = 16f; setPadding(0, 10, 0, 10) }
        fun button(s: String, action: () -> Unit) = Button(this).apply { text = s; setOnClickListener { action() } }
        box.addView(label("J7 IP Camera").apply { textSize = 28f })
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
        status.text = if (logged) "Signed in: ${auth.currentUser?.email}\n${CameraService.message}" else "Sign in using the owner account created in Firebase."
        listOf(email,password,signIn).forEach { it.visibility = if (logged) View.GONE else View.VISIBLE }
        listOf(start,stop,signOut,quality,front,audio,motion).forEach { it.visibility = if (logged) View.VISIBLE else View.GONE }
        start.isEnabled = logged && !running; stop.isEnabled = running
        quality.isEnabled = !running; front.isEnabled = !running; audio.isEnabled = !running; motion.isEnabled = !running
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
        val i = Intent(this, CameraService::class.java).putExtra("quality", quality.selectedItemPosition).putExtra("front", front.isChecked).putExtra("audio", audio.isChecked).putExtra("motion", motion.isChecked)
        try { if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i) } catch (e: Exception) { toast("Cannot start: ${e.message}") }
    }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
