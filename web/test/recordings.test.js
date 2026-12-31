import test from 'node:test'
import assert from 'node:assert/strict'
import {RecordingClient,validClip,dateRange,MAX_CLIP_BYTES} from '../src/recordings.js'
const id='j7-1798710000000-abcdef123456.mp4'
const clip={id,at:1798710000000,bytes:4,storage:'internal'}
function client(){
 const sent=[];const ch={readyState:'open',send:s=>sent.push(JSON.parse(s)),close(){this.readyState='closed'}}
 const c=new RecordingClient(ch)
 const msg=(type,extra={})=>c.receive(JSON.stringify({type,rid:sent.at(-1).rid,...extra}))
 return {c,ch,sent,msg}
}
test('recording identifiers are constrained and size bounded',()=>{
 assert.equal(validClip(clip),true);assert.equal(validClip({...clip,id:'../../secret'}),false)
 assert.equal(validClip({...clip,bytes:MAX_CLIP_BYTES+1}),false);assert.equal(validClip({...clip,storage:'private'}),false)
})
test('recording list is date bounded and validated',async()=>{
 const {c,msg,sent}=client()
 const range=dateRange('2026-12-30')
 assert.ok(range.to>range.from)
 const p=c.list(range);assert.equal(sent[0].type,'list');assert.equal(sent[0].from,range.from)
 msg('list',{items:[clip],next:null})
 assert.deepEqual(await p,{items:[clip],next:null});c.close()
})
test('complete ordered binary transfer creates an MP4 blob',async()=>{
 const {c,msg}=client();const p=c.clip(id)
 msg('clipStart',{id,bytes:4})
 c.receive(Uint8Array.from([1,2]).buffer);c.receive(Uint8Array.from([3,4]).buffer)
 msg('clipEnd',{id})
 const blob=await p;assert.equal(blob.size,4);assert.equal(blob.type,'video/mp4')
 assert.deepEqual(Array.from(new Uint8Array(await blob.arrayBuffer())),[1,2,3,4]);c.close()
})
test('truncated recordings cannot be played',async()=>{
 const {c,msg}=client();const p=c.clip(id)
 msg('clipStart',{id,bytes:4});c.receive(Uint8Array.from([1]).buffer);msg('clipEnd',{id})
 await assert.rejects(p,/Incomplete recording/);assert.equal(c.ready,false)
})
test('oversized clips are rejected before buffering',async()=>{
 const {c,msg}=client();const p=c.clip(id)
 msg('clipStart',{id,bytes:MAX_CLIP_BYTES+1})
 await assert.rejects(p,/Invalid recording size/);assert.equal(c.pending,null)
})
test('binary data beyond declared size is rejected',async()=>{
 const {c,msg}=client();const p=c.clip(id)
 msg('clipStart',{id,bytes:1});c.receive(Uint8Array.from([1,2]).buffer)
 await assert.rejects(p,/Invalid recording data/)
})
test('only one playback request may be outstanding',async()=>{
 const {c,msg}=client();const p=c.clip(id)
 await assert.rejects(c.list(dateRange('')),/Another recording request/)
 msg('error',{message:'Clip deleted'});await assert.rejects(p,/Clip deleted/);c.close()
})
test('disconnection rejects an unfinished transfer',async()=>{
 const {c}=client();const p=c.clip(id);c.close()
 await assert.rejects(p,/Playback disconnected/)
})
