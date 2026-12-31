import {ref, child, push, set, get, onValue, onChildAdded, onDisconnect, remove, serverTimestamp} from 'firebase/database'
import {RecordingClient} from './recordings.js'
import {ownerPath, iceServers, icePayload, HEARTBEAT_MS, statusIsFailure} from './protocol.js'

// One isolated session per viewing attempt; no recording or media upload to Firebase.
export class Viewer {
  constructor(db, uid, callbacks, audioEnabled = false, playbackOnly = false) {
    this.db=db; this.root=ref(db,ownerPath(uid)); this.cb=callbacks
    this.closed=false; this.pc=null; this.session=null; this.ready=false
    this.pendingLocal=[]; this.pendingRemote=[]; this.unsubs=[]
    this.answerApplied=false; this.remoteReady=false
    this.playbackOnly=playbackOnly;this.recordings=null;this.audioEnabled=audioEnabled; this.audioSender=null; this.mic=null; this.remoteStream=null; this.switchPending=null; this.talkGeneration=0
  }
  async start() {
    try {
      const turn=await get(child(this.root,'turn'))
      if(this.closed)return
      const pc=this.pc=new RTCPeerConnection({iceServers:iceServers(turn.val())})
      if(this.playbackOnly){this.recordings=new RecordingClient(pc.createDataChannel('j7-recordings',{ordered:true}),ready=>{this.cb.recordsReady?.(ready)})}
      else {pc.addTransceiver('video',{direction:'recvonly'});if(this.audioEnabled)this.audioSender=pc.addTransceiver('audio',{direction:'sendrecv'}).sender}
      this.remoteStream=new MediaStream()
      pc.ontrack=e=>{if(!this.closed){if(!this.remoteStream.getTracks().some(t=>t.id===e.track.id))this.remoteStream.addTrack(e.track);this.cb.stream(this.remoteStream)}}
      pc.onconnectionstatechange=()=>{
        if(this.closed)return
        if(pc.connectionState==='connected'){clearTimeout(this.connectTimer);clearTimeout(this.reconnectTimer);this.cb.status(this.playbackOnly?'Playback connected':'Live');this.cb.live(true)}
        if(pc.connectionState==='disconnected'){this.stopTalk();this.cb.live(false);this.cb.status('Reconnecting…');clearTimeout(this.reconnectTimer);this.reconnectTimer=setTimeout(()=>this.fail('Video disconnected. Start a new session.'),20000)}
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
      this.unsubs.push(onValue(child(session,'switchAck'),s=>{
        const ack=s.val(); const pending=this.switchPending
        if(!this.closed&&pending&&ack?.id===pending.id){clearTimeout(pending.timer);this.switchPending=null;this.cb.switchResult?.(ack.ok===true,ack.message||'Camera switch finished')}
      },()=>{if(!this.closed)this.finishSwitch(false,'Camera switch access denied')}))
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
  finishSwitch(ok,message){
    if(this.switchPending){clearTimeout(this.switchPending.timer);this.switchPending=null}
    this.cb.switchResult?.(ok,message)
  }
  async switchCamera(){
    if(this.closed||!this.ready||this.pc?.connectionState!=='connected'){this.cb.switchResult?.(false,'Camera connection is not ready');return}
    if(this.switchPending)return
    const id=push(child(this.session,'switchRequest')).key
    const timer=setTimeout(()=>this.finishSwitch(false,'Switch did not respond. Try again.'),12000)
    this.switchPending={id,timer}
    try{await set(child(this.session,'switchRequest'),id)}
    catch{this.finishSwitch(false,'Switch request denied. Check updated Firebase rules.')}
  }
  async startTalk(){
    if(this.closed||!this.audioSender||this.pc?.connectionState!=='connected')throw Error('Audio is not enabled on the Samsung')
    if(!navigator.mediaDevices?.getUserMedia)throw Error('Microphone requires HTTPS and browser support')
    const generation=++this.talkGeneration
    const stream=await navigator.mediaDevices.getUserMedia({video:false,audio:{echoCancellation:true,noiseSuppression:true}})
    const track=stream.getAudioTracks()[0]
    if(!track){stream.getTracks().forEach(t=>t.stop());throw Error('No microphone detected')}
    if(this.closed||generation!==this.talkGeneration){stream.getTracks().forEach(t=>t.stop());return false}
    try{await this.audioSender.replaceTrack(track)}
    catch(e){stream.getTracks().forEach(t=>t.stop());throw e}
    if(this.closed||generation!==this.talkGeneration){stream.getTracks().forEach(t=>t.stop());return false}
    this.mic=stream
    track.onended=()=>{if(this.mic===stream)this.stopTalk()}
    this.cb.talking?.(true)
    return true
  }
  stopTalk(){
    ++this.talkGeneration
    this.mic?.getTracks().forEach(t=>{t.onended=null;t.stop()});this.mic=null
    if(this.audioSender)this.audioSender.replaceTrack(null).catch(()=>{})
    this.cb.talking?.(false)
  }
  fail(reason){if(this.closed)return;this.cb.status(reason);this.stop()}
  stop(){
    if(this.closed)return
    this.closed=true;this.recordings?.close();this.stopTalk();if(this.switchPending){clearTimeout(this.switchPending.timer);this.switchPending=null};clearInterval(this.heartbeat);clearTimeout(this.connectTimer);clearTimeout(this.reconnectTimer)
    for(const u of this.unsubs)u()
    if(this.pc){this.pc.ontrack=null;this.pc.onicecandidate=null;this.pc.onconnectionstatechange=null;this.pc.close()}
    if(this.session)remove(this.session).then(()=>this.disconnect?.cancel()).catch(()=>{})
    this.remoteStream?.getTracks().forEach(t=>t.stop());this.cb.live(false);this.cb.stream(null);this.cb.ended()
  }
}
