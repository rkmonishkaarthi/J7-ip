import test from 'node:test'
import assert from 'node:assert/strict'
import {Viewer} from '../src/viewer.js'

function mockViewer() {
  const calls=[], events=[]
  const v=Object.create(Viewer.prototype)
  Object.assign(v,{closed:false,pc:{connectionState:'connected'},talkGeneration:0,ready:true,mic:null,switchPending:null,
    audioSender:{replaceTrack:async t=>calls.push(t)},cb:{talking:t=>events.push(t),switchResult:(ok,msg)=>events.push([ok,msg])}})
  return {v,calls,events}
}
function mockMic(){
  let stopped=0
  const track={stop(){stopped++},onended:null}
  return {track,stream:{getTracks:()=>[track],getAudioTracks:()=>[track]},stopped:()=>stopped}
}
function withMic(getUserMedia,fn){
  const descriptor=Object.getOwnPropertyDescriptor(globalThis,'navigator')
  Object.defineProperty(globalThis,'navigator',{configurable:true,value:{mediaDevices:{getUserMedia}}})
  return Promise.resolve().then(fn).finally(()=>{if(descriptor)Object.defineProperty(globalThis,'navigator',descriptor);else delete globalThis.navigator})
}
test('talk requests mic only when explicitly invoked and detaches mic on stop',async()=>{
  const {v,calls,events}=mockViewer();const m=mockMic()
  await withMic(async constraints=>{assert.equal(constraints.video,false);assert.equal(constraints.audio.echoCancellation,true);return m.stream},async()=>{
    assert.equal(calls.length,0)
    assert.equal(await v.startTalk(),true)
    assert.equal(calls[0],m.track);assert.equal(events[0],true)
    v.stopTalk()
    assert.equal(calls[1],null);assert.equal(m.stopped(),1);assert.equal(events[1],false)
  })
})
test('microphone permission resolving after stop does not activate the track',async()=>{
  const {v,calls}=mockViewer();const m=mockMic()
  let resolve
  await withMic(()=>new Promise(r=>{resolve=r}),async()=>{
    const promise=v.startTalk();v.stopTalk();resolve(m.stream)
    assert.equal(await promise,false);assert.equal(m.stopped(),1);assert.deepEqual(calls,[null])
  })
})
test('talk is denied when camera audio is disabled',async()=>{
  const {v}=mockViewer();v.audioSender=null
  await assert.rejects(v.startTalk(),/Audio is not enabled/)
})
test('switch controls report unavailable connection rather than hanging',async()=>{
  const {v,events}=mockViewer();v.pc.connectionState='failed'
  await v.switchCamera();assert.deepEqual(events,[[false,'Camera connection is not ready']])
})
test('switch completion clears the pending timeout',()=>{
  const {v,events}=mockViewer();v.switchPending={id:'id',timer:setTimeout(()=>assert.fail('timer not cleared'),200)}
  v.finishSwitch(true,'Front camera');assert.equal(v.switchPending,null);assert.deepEqual(events,[[true,'Front camera']])
})
