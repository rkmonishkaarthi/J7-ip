package com.monish.ipcamera

import android.app.*
import android.content.Intent
import android.os.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*
import org.webrtc.*

class CameraService : Service() {
    companion object {
        @Volatile var running = false
        @Volatile var message = "Camera disabled"
        private const val CHANNEL = "camera"
        private const val TIMEOUT = 45_000L
    }
    private val main = Handler(Looper.getMainLooper())
    private val auth = FirebaseAuth.getInstance()
    private lateinit var root: DatabaseReference
    private lateinit var presence: DatabaseReference
    private lateinit var sessions: DatabaseReference
    private lateinit var connected: DatabaseReference
    private lateinit var offset: DatabaseReference
    private var serverOffset = 0L
    private var online = false
    private var foreground = false
    private var startupError: String? = null
    private var wake: PowerManager.WakeLock? = null
    private var egl: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var active: Call? = null
    private var quality = 0
    private var front = false
    private var owner = ""
    private var authListener: FirebaseAuth.AuthStateListener? = null
    private var sessionListener: ChildEventListener? = null
    private var connectionListener: ValueEventListener? = null
    private var offsetListener: ValueEventListener? = null

    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        if (foreground) return START_NOT_STICKY
        val uid = auth.currentUser?.uid
        if (uid == null) { message = "Sign in first"; stopSelf(); return START_NOT_STICKY }
        owner = uid
        quality = intent?.getIntExtra("quality", 0) ?: 0
        front = intent?.getBooleanExtra("front", false) ?: false
        try {
            startForeground(1, notification("Waiting for a private viewer"))
            foreground = true; running = true; message = "Connecting to Firebase…"
            wake = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "J7Cam:enabled").apply { setReferenceCounted(false); acquire() }
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(this).createInitializationOptions())
            egl = EglBase.create()
            val ctx = egl!!.eglBaseContext
            factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(DefaultVideoEncoderFactory(ctx, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(ctx))
                .createPeerConnectionFactory()
            wireDatabase()
            authListener = FirebaseAuth.AuthStateListener { if (it.currentUser?.uid != owner) main.post { stopSelf() } }
            auth.addAuthStateListener(authListener!!)
            main.post(tick)
        } catch (e: Exception) {
            startupError = "Enable failed: ${e.message}"
            message = startupError!!
            stopSelf()
        }
        return START_NOT_STICKY
    }
    private fun notification(body: String): Notification {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "Camera enabled", NotificationManager.IMPORTANCE_LOW))
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val stop = PendingIntent.getService(this, 1, Intent(this, CameraService::class.java).setAction("STOP"), flags)
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), flags)
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        return b.setSmallIcon(android.R.drawable.ic_menu_camera).setContentTitle("J7 IP Camera")
            .setContentText(body).setContentIntent(open).setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Disable", stop).build()
    }
    private fun show(text: String) {
        message = text
        if (foreground) (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(1, notification(text))
    }
    private fun wireDatabase() {
        val db = FirebaseDatabase.getInstance()
        root = db.getReference("owners").child(owner).child("camera")
        presence = root.child("presence"); sessions = root.child("sessions")
        connected = db.getReference(".info/connected"); offset = db.getReference(".info/serverTimeOffset")
        offsetListener = offset.addValueEventListener(value { serverOffset = it.getValue(Long::class.java) ?: 0L })
        connectionListener = connected.addValueEventListener(value {
            online = it.getValue(Boolean::class.java) == true
            if (online) {
                presence.onDisconnect().setValue(mapOf("online" to false, "updatedAt" to ServerValue.TIMESTAMP))
                    .addOnSuccessListener { if (running && online) { publish(); if (active == null) show("Ready — waiting for viewer") } }
                    .addOnFailureListener { show("Presence setup failed: check database rules") }
            } else { active?.let { closeCall(it, null) }; if (running) show("Network disconnected — reconnecting") }
        })
        sessionListener = sessions.addChildEventListener(object : ChildEventListener {
            override fun onChildAdded(s: DataSnapshot, previous: String?) = inspect(s)
            override fun onChildChanged(s: DataSnapshot, previous: String?) = inspect(s)
            override fun onChildRemoved(s: DataSnapshot) { if (active?.id == s.key) active?.let { closeCall(it, null) } }
            override fun onChildMoved(s: DataSnapshot, previous: String?) {}
            override fun onCancelled(e: DatabaseError) { show("Signaling denied: ${e.message}") }
        })
    }
    private fun value(fn: (DataSnapshot) -> Unit) = object : ValueEventListener {
        override fun onDataChange(s: DataSnapshot) = fn(s)
        override fun onCancelled(e: DatabaseError) { show("Database error: ${e.message}") }
    }
    private fun publish() { if (online) presence.setValue(mapOf("online" to true, "updatedAt" to ServerValue.TIMESTAMP, "model" to Build.MODEL)) }
    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            publish()
            active?.let { if (SystemClock.elapsedRealtime() - it.lastSeen > TIMEOUT) closeCall(it, "Viewer timed out") }
            main.postDelayed(this, 10000)
        }
    }
    private fun inspect(s: DataSnapshot) {
        if (!running || !online) return
        val id = s.key ?: return
        val hb = s.child("heartbeat").getValue(Long::class.java) ?: return
        val a = active
        if (a?.id == id) {
            if (hb != a.heartbeat) { a.heartbeat = hb; a.lastSeen = SystemClock.elapsedRealtime() }
            return
        }
        if (s.child("status").exists() || s.child("answer").exists()) return
        if (kotlin.math.abs(System.currentTimeMillis() + serverOffset - hb) > TIMEOUT) return
        val offer = s.child("offer/sdp").getValue(String::class.java) ?: return
        val r = sessions.child(id)
        if (a != null) { r.child("status").setValue("Camera busy — close other viewer"); return }
        val call = Call(id, r, hb)
        active = call
        r.child("status").setValue("Starting camera")
        show("Starting private stream")
        root.child("turn").get().addOnCompleteListener { task ->
            if (active !== call) return@addOnCompleteListener
            if (!task.isSuccessful) { closeCall(call, "ICE settings unavailable"); return@addOnCompleteListener }
            try { startCall(call, offer, task.result) }
            catch (e: Exception) { closeCall(call, "Camera error: ${e.message}") }
        }
    }
    private class Call(val id: String, val ref: DatabaseReference, var heartbeat: Long) {
        var lastSeen = SystemClock.elapsedRealtime()
        var pc: PeerConnection? = null
        var capturer: CameraVideoCapturer? = null
        var source: VideoSource? = null
        var track: VideoTrack? = null
        var texture: SurfaceTextureHelper? = null
        var remoteReady = false
        var listener: ChildEventListener? = null
        val pending = mutableListOf<IceCandidate>()
    }
    private fun startCall(c: Call, offer: String, turn: DataSnapshot) {
        val f = factory ?: error("WebRTC not initialized")
        val ice = mutableListOf(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer())
        val url = turn.child("url").getValue(String::class.java)
        if (!url.isNullOrBlank() && (url.startsWith("turn:") || url.startsWith("turns:"))) {
            ice.add(PeerConnection.IceServer.builder(url).setUsername(turn.child("username").getValue(String::class.java) ?: "")
                .setPassword(turn.child("credential").getValue(String::class.java) ?: "").createIceServer())
        }
        val config = PeerConnection.RTCConfiguration(ice).apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN }
        val pc = f.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) { main.post {
                if (active !== c) return@post
                when (state) {
                    PeerConnection.IceConnectionState.CONNECTED, PeerConnection.IceConnectionState.COMPLETED -> { c.ref.child("status").setValue("Streaming"); show("Streaming to owner") }
                    PeerConnection.IceConnectionState.FAILED -> closeCall(c, "Connection failed — try TURN and reconnect")
                    else -> {}
                }
            } }
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}
            override fun onIceCandidate(candidate: IceCandidate) { main.post {
                if (active === c) c.ref.child("cameraIce").push().setValue(mapOf("candidate" to candidate.sdp, "sdpMid" to (candidate.sdpMid ?: ""), "sdpMLineIndex" to candidate.sdpMLineIndex))
            } }
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
            override fun onAddStream(stream: MediaStream) {}
            override fun onRemoveStream(stream: MediaStream) {}
            override fun onDataChannel(channel: DataChannel) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {}
        }) ?: error("Could not create connection")
        c.pc = pc
        pc.setAudioRecording(false)
        pc.setAudioPlayout(false)
        val enumerator = Camera1Enumerator(true)
        val name = enumerator.deviceNames.firstOrNull { if (front) enumerator.isFrontFacing(it) else enumerator.isBackFacing(it) }
            ?: enumerator.deviceNames.firstOrNull() ?: error("No camera found")
        val capture = enumerator.createCapturer(name, object : CameraVideoCapturer.CameraEventsHandler {
            override fun onCameraError(error: String) { main.post { if (active === c) closeCall(c, error) } }
            override fun onCameraDisconnected() { main.post { if (active === c) closeCall(c, "Camera disconnected") } }
            override fun onCameraFreezed(error: String) { main.post { if (active === c) closeCall(c, error) } }
            override fun onCameraOpening(name: String) {}
            override fun onFirstFrameAvailable() {}
            override fun onCameraClosed() {}
        }) ?: error("Camera open failed")
        c.capturer = capture
        val texture = SurfaceTextureHelper.create("CameraCapture", egl!!.eglBaseContext)
        c.texture = texture
        val source = f.createVideoSource(false); c.source = source
        capture.initialize(texture, this, source.capturerObserver)
        val (w,h,fps) = when (quality) { 1 -> Triple(1280,720,15); 2 -> Triple(640,360,10); else -> Triple(640,480,15) }
        capture.startCapture(w,h,fps)
        val track = f.createVideoTrack("camera-video", source); c.track = track
        pc.addTrack(track, listOf("camera-stream"))
        c.listener = c.ref.child("viewerIce").addChildEventListener(object : ChildEventListener {
            override fun onChildAdded(s: DataSnapshot, previous: String?) {
                if (active !== c) return
                val mid = s.child("sdpMid").getValue(String::class.java) ?: return
                val line = s.child("sdpMLineIndex").getValue(Int::class.java) ?: return
                val candidate = s.child("candidate").getValue(String::class.java) ?: return
                val item = IceCandidate(mid,line,candidate)
                if (c.remoteReady) pc.addIceCandidate(item) else c.pending.add(item)
            }
            override fun onChildChanged(s: DataSnapshot, previous: String?) {}
            override fun onChildRemoved(s: DataSnapshot) {}
            override fun onChildMoved(s: DataSnapshot, previous: String?) {}
            override fun onCancelled(e: DatabaseError) { if (active === c) closeCall(c, "ICE read denied") }
        })
        pc.setRemoteDescription(sdp(c, set = {
            c.remoteReady = true; c.pending.forEach { pc.addIceCandidate(it) }; c.pending.clear()
            pc.createAnswer(sdp(c, created = { answer ->
                pc.setLocalDescription(sdp(c, set = {
                    c.ref.child("answer").setValue(mapOf("type" to "answer", "sdp" to answer.description))
                    c.ref.child("status").setValue("Connecting")
                }), answer)
            }), MediaConstraints())
        }), SessionDescription(SessionDescription.Type.OFFER, offer))
    }
    private fun sdp(c: Call, set: () -> Unit = {}, created: (SessionDescription) -> Unit = {}) = object : SdpObserver {
        override fun onCreateSuccess(s: SessionDescription) { main.post { if (active === c) created(s) } }
        override fun onSetSuccess() { main.post { if (active === c) set() } }
        override fun onCreateFailure(error: String) { main.post { if (active === c) closeCall(c, "SDP error: $error") } }
        override fun onSetFailure(error: String) { onCreateFailure(error) }
    }
    private fun closeCall(c: Call, reason: String?) {
        if (active !== c) return
        active = null
        if (reason != null) c.ref.child("status").setValue(reason)
        c.listener?.let { c.ref.child("viewerIce").removeEventListener(it) }
        try { c.capturer?.stopCapture() } catch (_: Exception) {}
        try { c.pc?.dispose() } catch (_: Exception) {}
        try { c.capturer?.dispose() } catch (_: Exception) {}
        try { c.track?.dispose() } catch (_: Exception) {}
        try { c.source?.dispose() } catch (_: Exception) {}
        try { c.texture?.dispose() } catch (_: Exception) {}
        if (running) show(if (online) "Ready — waiting for viewer" else "Network disconnected — reconnecting")
    }
    override fun onDestroy() {
        running = false
        main.removeCallbacksAndMessages(null)
        active?.let { closeCall(it, "Camera disabled") }
        authListener?.let { auth.removeAuthStateListener(it) }
        if (::sessions.isInitialized) sessionListener?.let { sessions.removeEventListener(it) }
        if (::connected.isInitialized) connectionListener?.let { connected.removeEventListener(it) }
        if (::offset.isInitialized) offsetListener?.let { offset.removeEventListener(it) }
        if (::presence.isInitialized && auth.currentUser?.uid == owner) {
            presence.setValue(mapOf("online" to false, "updatedAt" to ServerValue.TIMESTAMP))
            // Keep onDisconnect registered as fallback if the offline write cannot reach the server.
        }
        try { factory?.dispose() } catch (_: Exception) {}
        try { egl?.release() } catch (_: Exception) {}
        wake?.let { if (it.isHeld) it.release() }
        foreground = false
        stopForeground(true)
        message = startupError ?: "Camera disabled"
        super.onDestroy()
    }
}
