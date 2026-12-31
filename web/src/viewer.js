import {ref, child, push, set, get, onValue, onChildAdded, onDisconnect, remove, serverTimestamp} from 'firebase/database'
import {ownerPath, iceServers, icePayload, HEARTBEAT_MS, statusIsFailure} from './protocol.js'

// One isolated session per viewing attempt; no recording or media upload to Firebase.
export class Viewer {
  constructor(db, uid, callbacks) {
    this.db=db; this.root=ref(db,ownerPath(uid)); this.cb=callbacks
    this.closed=false; this.pc=null; this.session=null; this.ready=false
    this.pendingLocal=[]; this.pendingRemote=[]; this.unsubs=[]
    this.answerApplied=false; this.remoteReady=false
  }
  async start() {
    try {
      const turn=await get(child(this.root,'turn'))
      if(this.closed)return
      const pc=this.pc=new RTCPeerConnection({iceServers:iceServers(turn.val())})
      pc.addTransceiver('video',{direction:'recvonly'})
      pc.ontrack=e=>{if(!this.closed)this.cb.stream(e.streams[0] || new MediaStream([e.track]))}
      pc.onconnectionstatechange=()=>{
        if(this.closed)return
        if(pc.connectionState==='connected'){clearTimeout(this.connectTimer);clearTimeout(this.reconnectTimer);this.cb.status('Live');this.cb.live(true)}
        if(pc.connectionState==='disconnected'){this.cb.live(false);this.cb.status('Reconnecting…');clearTimeout(this.reconnectTimer);this.reconnectTimer=setTimeout(()=>this.fail('Video disconnected. Start a new session.'),20000)}
        if(pc.connectionState==='failed'||pc.connectionState==='closed')this.fail('Video connection failed. Try again or configure TURN.')
      }
      const session=this.session=push(child(this.root,'sessions'))
      const writeIce=c=>set(push(child(session,'viewerIce')),c).catch(()=>this.fail('Unable to send ICE candidate'))
      this.disconnect=onDisconnect(session)
      await this.disconnect.remove()
      if(this.closed){await this.disconnect.cancel();return}
      pc.onicecandidate=e=>{
        if(this.closed)return
        const c=icePayload(e.candidate)
        if(c){if(this.ready)writeIce(c);else this.pendingLocal.push(c)}
      }
      const offer=await pc.createOffer()
      if(this.closed)return
      await pc.setLocalDescription(offer)
      if(this.closed)return
      await set(session,{offer:{type:'offer',sdp:offer.sdp},heartbeat:serverTimestamp()})
      if(this.closed){await remove(session);return}
      this.ready=true
      this.pendingLocal.splice(0).forEach(writeIce)
      
      this.unsubs.push(onValue(child(session,'answer'),async s=>{
        if(this.closed||!s.exists()||this.answerApplied)return
        this.answerApplied=true
        try{await pc.setRemoteDescription(s.val());if(this.closed)return;this.remoteReady=true
          for(const c of this.pendingRemote.splice(0))await pc.addIceCandidate(c)
        }catch(e){this.fail('Unable to apply camera answer: '+e.message)}
      },()=>this.fail('Answer access denied')))
      this.unsubs.push(onChildAdded(child(session,'cameraIce'),s=>{
        if(this.closed)return
        const c=icePayload(s.val());if(!c)return
        if(this.remoteReady)pc.addIceCandidate(c).catch(()=>this.fail('Unable to apply camera ICE candidate'))
        else this.pendingRemote.push(c)
      },()=>this.fail('ICE access denied')))
      this.unsubs.push(onValue(child(session,'status'),s=>{
        if(this.closed||!s.exists())return
        const status=s.val()
        if(statusIsFailure(status))this.fail(status)
        else if(pc.connectionState!=='connected')this.cb.status(status)
      },()=>this.fail('Session access denied')))
      // Firebase removes this particular session after a lost connection. Never reuse it.
      this.unsubs.push(onValue(session,s=>{if(this.ready&&!this.closed&&!s.exists())this.fail('Signaling disconnected. Start a new session.')},()=>this.fail('Session access denied')))
      this.unsubs.push(onValue(ref(this.db,'.info/connected'),s=>{if(this.ready&&!this.closed&&s.val()===false)this.fail('Signaling network disconnected. Reconnect manually.')}))
      this.heartbeat=setInterval(()=>{if(!this.closed)set(child(session,'heartbeat'),serverTimestamp()).catch(()=>this.fail('Heartbeat failed'))},HEARTBEAT_MS)
      this.connectTimer=setTimeout(()=>this.fail('Connection timed out. Check phone status or configure TURN.'),35000)
    }catch(e){if(!this.closed)this.fail(e.message||'Unable to start video')}
  }
  fail(reason){if(this.closed)return;this.cb.status(reason);this.stop()}
  stop(){
    if(this.closed)return
    this.closed=true;clearInterval(this.heartbeat);clearTimeout(this.connectTimer);clearTimeout(this.reconnectTimer)
    for(const u of this.unsubs)u()
    if(this.pc){this.pc.ontrack=null;this.pc.onicecandidate=null;this.pc.onconnectionstatechange=null;this.pc.close()}
    if(this.session)remove(this.session).then(()=>this.disconnect?.cancel()).catch(()=>{})
    this.cb.live(false);this.cb.stream(null);this.cb.ended()
  }
}
