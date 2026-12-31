import React,{useEffect,useRef,useState} from 'react'
import {createRoot} from 'react-dom/client'
import {onAuthStateChanged,signInWithEmailAndPassword,signOut,setPersistence,browserSessionPersistence} from 'firebase/auth'
import {ref,onValue,get,set,remove} from 'firebase/database'
import {auth,db,configured} from './firebase.js'
import {ownerPath,presenceOnline,turnConfig} from './protocol.js'
import {Viewer} from './viewer.js'
import Playback from './Playback.jsx'
import './style.css'

function Login(){
 const [email,E]=useState(''),[password,P]=useState(''),[error,Err]=useState(''),[busy,B]=useState(false)
 async function submit(e){e.preventDefault();B(true);Err('');try{await setPersistence(auth,browserSessionPersistence);await signInWithEmailAndPassword(auth,email.trim(),password)}catch{Err('Sign-in failed. Check your owner email, password and Firebase configuration.')}finally{B(false)}}
 return <main className="login"><div className="brand"><span className="mark">◉</span> J7 Camera</div><h1>Private camera access</h1><p>Sign in with the same owner account as your Samsung phone.</p><form onSubmit={submit}><label>Email<input type="email" required autoComplete="username" value={email} onChange={e=>E(e.target.value)}/></label><label>Password<input type="password" required autoComplete="current-password" value={password} onChange={e=>P(e.target.value)}/></label><button disabled={busy}>{busy?'Signing in…':'Sign in'}</button>{error&&<p className="error" role="alert">{error}</p>}</form></main>
}
function Dashboard({user}){
 const [presence,Pr]=useState(null),[now,N]=useState(Date.now()),[offset,O]=useState(0),[status,S]=useState('Waiting to start'),[live,L]=useState(false),[busy,B]=useState(false),[error,E]=useState(''),[showTurn,T]=useState(false),[turn,U]=useState({url:'',username:'',credential:''}),[turnNote,TN]=useState(''),[turnBusy,TB]=useState(false)
 const [motion,M]=useState(null),[listening,Listen]=useState(false),[talking,Talk]=useState(false),[talkBusy,TalkBusy]=useState(false),[switchBusy,SwitchBusy]=useState(false),[controlNote,CN]=useState('')
 const [tab,Tab]=useState('live'),[recordsReady,RR]=useState(false)
 const video=useRef(null),viewer=useRef(null),stream=useRef(null)
 const root=ownerPath(user.uid)
 const online=presenceOnline(presence,now+offset)
 const supported=Number(presence?.version)>=2
 const audioAvailable=supported&&presence?.audioEnabled===true
 const motionRecent=Boolean(motion?.lastAt&&now+offset-motion.lastAt<30000&&now+offset-motion.lastAt>=-2000)
 useEffect(()=>{const a=onValue(ref(db,root+'/presence'),s=>Pr(s.val()),()=>E('Camera status access denied. Check database rules.'));const b=onValue(ref(db,'.info/serverTimeOffset'),s=>O(s.val()||0));const c=onValue(ref(db,root+'/motion'),s=>M(s.val()),()=>E('Motion status access denied. Check database rules.'));const t=setInterval(()=>N(Date.now()),1000);return()=>{a();b();c();clearInterval(t);viewer.current?.stop()}},[root])
 useEffect(()=>{const stop=()=>viewer.current?.stop();const hidden=()=>{if(document.hidden)viewer.current?.stopTalk()};window.addEventListener('pagehide',stop);document.addEventListener('visibilitychange',hidden);return()=>{window.removeEventListener('pagehide',stop);document.removeEventListener('visibilitychange',hidden)}},[])
 function start(playback=false){
   if(viewer.current||!online)return
   if(!window.RTCPeerConnection){S('WebRTC is unavailable in this browser');return}
   B(true);RR(false);S('Negotiating secure connection…');CN('');Listen(false);Talk(false);SwitchBusy(false)
   const v=new Viewer(db,user.uid,{status:S,live:L,stream:s=>{stream.current=s;if(video.current){if(video.current.srcObject!==s)video.current.srcObject=s;if(s)video.current.play().catch(()=>{})}},switchResult:(ok,message)=>{SwitchBusy(false);CN(message)},talking:Talk,recordsReady:RR,ended:()=>{viewer.current=null;B(false);RR(false);Listen(false);Talk(false);TalkBusy(false);SwitchBusy(false)}},audioAvailable&&!playback,playback)
   viewer.current=v;v.start()
 }
 function stop(){viewer.current?.stop();S('Connection stopped')}
 function changeTab(value){if(value===tab)return;stop();RR(false);CN('');Tab(value)}
 async function flip(){
  if(!viewer.current||!live)return
  SwitchBusy(true);CN('Switching camera…')
  await viewer.current.switchCamera()
 }
 async function toggleListen(){
  if(!video.current||!live)return
  const next=!listening
  video.current.muted=!next
  try{if(next)await video.current.play();Listen(next);CN(next?'Camera audio enabled':'Camera audio muted')}
  catch{video.current.muted=true;Listen(false);CN('Could not play audio. Tap Listen again.')}
 }
 async function toggleTalk(){
  const v=viewer.current
  if(!v||!live||talkBusy)return
  if(talking){v.stopTalk();CN('Microphone off');return}
  TalkBusy(true);CN('Allow microphone access when prompted')
  try{if(await v.startTalk())CN('Microphone on — speak now')}
  catch(e){CN('Microphone unavailable: '+e.message)}
  finally{TalkBusy(false)}
 }
 async function logout(){stop();try{await signOut(auth)}catch{E('Sign-out failed. Please retry.')}}
 async function toggleTurn(){if(showTurn){T(false);return}T(true);TN('');try{const s=await get(ref(db,root+'/turn'));U(s.val()||{url:'',username:'',credential:''})}catch{TN('Could not read TURN settings')}}
 async function saveTurn(e){e.preventDefault();if(busy){TN('Stop live viewing before changing TURN');return}if(!turnConfig(turn)){TN('Enter a valid turn: or turns: URL and credentials');return}TB(true);try{await set(ref(db,root+'/turn'),turn);TN('Saved. Applies to next viewing session.')}catch{TN('Save failed. Check database rules.')}finally{TB(false)}}
 async function clearTurn(){if(busy)return;TB(true);try{await remove(ref(db,root+'/turn'));U({url:'',username:'',credential:''});TN('TURN removed')}catch{TN('Remove failed')}finally{TB(false)}}
 function snapshot(){const v=video.current;if(!v?.videoWidth)return;const c=document.createElement('canvas');c.width=v.videoWidth;c.height=v.videoHeight;c.getContext('2d').drawImage(v,0,0);c.toBlob(b=>{if(!b)return;const url=URL.createObjectURL(b);const a=document.createElement('a');a.href=url;a.download='j7-camera-'+new Date().toISOString().replaceAll(':','-')+'.jpg';a.click();setTimeout(()=>URL.revokeObjectURL(url),3000)},'image/jpeg',.9)}
 return <div className="shell"><header><div className="brand"><span className="mark">◉</span> J7 Camera</div><button className="secondary" onClick={logout}>Sign out</button></header><main><div className="heading"><div><div className="eyebrow">YOUR CAMERA</div><h1>Samsung J7 Prime</h1></div><span className={'pill '+(online?'online':'offline')}><i/>{online?'Online':'Offline'}</span></div><nav className="view-tabs" aria-label="Camera views"><button className={tab==='live'?'':'secondary'} onClick={()=>changeTab('live')}>Live view</button><button className={tab==='playback'?'':'secondary'} onClick={()=>changeTab('playback')}>Playback</button></nav>{tab==='playback'?<Playback viewer={viewer} online={online} supported={Number(presence?.version)>=3} ready={recordsReady} connecting={busy} start={()=>start(true)} stop={stop} status={status}/>:<><section className="player"><video ref={video} autoPlay muted={!listening} playsInline controls={live} /><div className="video-tag">{live?<span className="live-dot">● LIVE</span>:busy?'CONNECTING':'STANDBY'}</div>{!busy&&<div className="placeholder"><span className="camera-icon">◎</span><strong>Camera preview</strong><small>{online?'Start live viewing when ready.':'Enable the camera service on your Samsung.'}</small></div>}</section><div className="actions"><button onClick={busy?stop:()=>start(false)} disabled={!online&&!busy}>{busy?'Stop live view':'Start live view'}</button><button className="secondary" onClick={snapshot} disabled={!live}>Save snapshot</button></div><div className="actions remote-controls"><button className="secondary" onClick={flip} disabled={!live||!supported||switchBusy}>{switchBusy?'Switching…':('Switch camera'+(presence?.facing?' · '+(presence.facing==='front'?'Front':'Rear'):''))}</button><button className="secondary" onClick={toggleListen} disabled={!live||!audioAvailable}>{listening?'Mute camera':'Listen'}</button><button className={talking?'':'secondary'} onClick={toggleTalk} disabled={!live||!audioAvailable||talkBusy}>{talkBusy?'Allow microphone…':talking?'Stop talking':'Talk'}</button></div>{controlNote&&<div className="status" role="status">{controlNote}</div>}</>}<section className="motion-panel" aria-live="polite"><div><small>MOTION DETECTION</small><strong>{online&&presence?.motionEnabled?(motionRecent?'Motion detected':'Monitoring'):'Not armed'}</strong><p>{motion?.lastAt?'Last event: '+new Date(motion.lastAt).toLocaleString():'No events yet'}</p></div><span className={'pill '+(online&&presence?.motionEnabled?'online':'offline')}><i/>{online&&presence?.motionEnabled?'Armed':'Off'}</span></section><div className="status" role="status"><i className={live?'green':''}/>{status}</div>{error&&<p className="error">{error}</p>}<section className="details"><div><small>CAMERA MODEL</small><strong>{presence?.model||'Not connected'}</strong></div><div><small>LAST CONTACT</small><strong>{presence?.updatedAt?new Date(presence.updatedAt).toLocaleTimeString():'—'}</strong></div><div><small>ACCESS</small><strong>Owner only</strong></div></section><section className="settings"><button className="secondary" onClick={toggleTurn}>{showTurn?'Hide':'Configure'} TURN relay</button>{showTurn&&<form onSubmit={saveTurn}><p>Optional: use a dedicated, quota-limited TURN account. Both devices read these private settings. Refresh credentials when they expire.</p><label>TURN URL<input placeholder="turns:relay.example.com:443?transport=tcp" value={turn.url} onChange={e=>U({...turn,url:e.target.value})} required/></label><label>Username<input value={turn.username} onChange={e=>U({...turn,username:e.target.value})} required/></label><label>Credential<input type="password" value={turn.credential} onChange={e=>U({...turn,credential:e.target.value})} required/></label><div className="actions"><button disabled={busy||turnBusy}>Save relay</button><button className="secondary" type="button" disabled={busy||turnBusy} onClick={clearTurn}>Remove relay</button></div><p role="status">{turnNote}</p></form>}</section><footer>Signed in as {user.email} · Recordings remain on camera storage</footer></main></div>
}
function App(){const [user,U]=useState(undefined);useEffect(()=>{if(auth)return onAuthStateChanged(auth,U)},[]);if(!configured)return <main className="login"><h1>Firebase setup required</h1><p>See the setup guide for the five VITE_FIREBASE variables.</p></main>;if(user===undefined)return <main className="login">Loading…</main>;return user?<Dashboard key={user.uid} user={user}/>:<Login/>}
createRoot(document.getElementById('root')).render(<App/>)
