export const MAX_CLIP_BYTES = 16*1024*1024
const ID=/^j7-\d{13}-[a-f0-9]{12}\.mp4$/
export function validClip(item) {
  return item && typeof item.id==='string' && ID.test(item.id) && Number.isSafeInteger(item.at) && item.at>=0 &&
    Number.isSafeInteger(item.bytes) && item.bytes>0 && item.bytes<=MAX_CLIP_BYTES && ['internal','sd'].includes(item.storage)
}
export function dateRange(date) {
  if(!date)return {from:0,to:Date.now()+86400000}
  if(!/^\d{4}-\d{2}-\d{2}$/.test(date))throw Error('Invalid date')
  const from=new Date(date+'T00:00:00')
  if(!Number.isFinite(from.getTime()))throw Error('Invalid date')
  const end=new Date(from);end.setDate(end.getDate()+1)
  return {from:from.getTime(),to:end.getTime()}
}

/** One ordered request at a time; bounded clip size, exact byte count and no partial playback. */
export class RecordingClient {
  constructor(channel,onReady=()=>{}) {
    this.channel=channel;this.onReady=onReady;this.pending=null;this.closed=false
    channel.binaryType='arraybuffer'
    channel.onopen=()=>{if(!this.closed)this.onReady(true)}
    channel.onclose=()=>this.close('Playback connection closed')
    channel.onerror=()=>this.close('Playback connection failed')
    channel.onmessage=e=>this.receive(e.data)
    if(channel.readyState==='open')this.onReady(true)
  }
  get ready(){return !this.closed&&this.channel.readyState==='open'}
  request(type,body,progress) {
    if(!this.ready)return Promise.reject(Error('Playback connection is not ready'))
    if(this.pending)return Promise.reject(Error('Another recording request is in progress'))
    const rid=globalThis.crypto?.randomUUID?.()||('req-'+Date.now()+'-'+Math.random().toString(36).slice(2))
    return new Promise((resolve,reject)=>{
      this.pending={type,rid,id:body.id,resolve,reject,progress,expected:0,received:0,chunks:[],timer:null,deadline:Date.now()+300000}
      this.arm()
      try{this.channel.send(JSON.stringify({type,rid,...body}))}
      catch{this.close('Could not send recording request')}
    })
  }
  arm(){
    const p=this.pending;if(!p)return
    clearTimeout(p.timer)
    p.timer=setTimeout(()=>this.close('Recording transfer timed out; reconnect'),Math.min(30000,Math.max(1,p.deadline-Date.now())))
  }
  list({from,to,before=''}){return this.request('list',{from,to,before})}
  clip(id,progress){if(!ID.test(id))return Promise.reject(Error('Invalid recording identifier'));return this.request('clip',{id},progress)}
  finish(value,error){
    const p=this.pending;if(!p)return
    clearTimeout(p.timer);this.pending=null
    if(error)p.reject(Error(error));else p.resolve(value)
  }
  receive(raw){
    if(this.closed)return
    const p=this.pending
    if(!p)return
    try{
      if(typeof raw==='string'){
        if(raw.length>40000)throw Error('Oversized message')
        const msg=JSON.parse(raw)
        if(msg.rid!==p.rid){
          if(msg.type==='error'&&!msg.rid){this.close('Recording connection failed');return}
          return
        }
        if(msg.type==='error'){this.finish(null,msg.message||'Recording unavailable');return}
        if(p.type==='list'&&msg.type==='list'){
          if(!Array.isArray(msg.items)||msg.items.length>60||!msg.items.every(validClip)||!(msg.next===null||typeof msg.next==='string'&&ID.test(msg.next)))throw Error('Invalid recording list')
          this.finish({items:msg.items,next:msg.next});return
        }
        if(p.type==='clip'&&msg.type==='clipStart'){
          if(p.expected||msg.id!==p.id||!Number.isSafeInteger(msg.bytes)||msg.bytes<1||msg.bytes>MAX_CLIP_BYTES)throw Error('Invalid recording size')
          p.expected=msg.bytes;this.arm();p.progress?.(0,p.expected);return
        }
        if(p.type==='clip'&&msg.type==='clipEnd'){
          if(msg.id!==p.id||!p.expected||p.received!==p.expected)throw Error('Incomplete recording')
          this.finish(new Blob(p.chunks,{type:'video/mp4'}));return
        }
        throw Error('Unexpected recording message')
      }
      if(!(raw instanceof ArrayBuffer)||p.type!=='clip'||!p.expected||raw.byteLength<1||raw.byteLength>16*1024||p.received+raw.byteLength>p.expected)throw Error('Invalid recording data')
      p.chunks.push(raw);p.received+=raw.byteLength;this.arm()
      p.progress?.(p.received,p.expected)
    }catch(e){this.close(e.message||'Recording data invalid')}
  }
  close(reason='Playback disconnected'){
    if(this.closed)return
    this.closed=true;this.finish(null,reason);this.onReady(false)
    this.channel.onopen=null;this.channel.onclose=null;this.channel.onerror=null;this.channel.onmessage=null
    try{this.channel.close()}catch{}
  }
}
