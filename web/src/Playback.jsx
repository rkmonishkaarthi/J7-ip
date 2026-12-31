import React,{useEffect,useRef,useState} from 'react'
import {dateRange} from './recordings.js'
const sizeText=n=>(n/1048576).toFixed(2)+' MB'
const today=()=>{const d=new Date();return [d.getFullYear(),String(d.getMonth()+1).padStart(2,'0'),String(d.getDate()).padStart(2,'0')].join('-')}
export default function Playback({viewer,online,supported,ready,connecting,start,stop,status}){
 const [date,D]=useState(today),[all,A]=useState(false),[items,I]=useState([]),[next,N]=useState(null),[loading,L]=useState(false),[note,S]=useState(''),[progress,P]=useState(null),[clip,C]=useState(null)
 const urlRef=useRef(null),active=useRef(true)
 useEffect(()=>{active.current=true;return()=>{active.current=false;if(urlRef.current)URL.revokeObjectURL(urlRef.current)}},[])
 useEffect(()=>{if(!ready){L(false);P(null);I([]);N(null)}},[ready])
 function clearClip(){if(urlRef.current)URL.revokeObjectURL(urlRef.current);urlRef.current=null;C(null)}
 async function list(more=false){
  const client=viewer.current?.recordings;if(!client?.ready||loading)return
  L(true);S('Reading recordings from Samsung…')
  try{const data=await client.list({...dateRange(all?'':date),before:more?next||'':''})
    if(!active.current||!client.ready)return
    I(old=>more?[...old,...data.items]:data.items);N(data.next)
    S(data.items.length?(more?'More recordings loaded':'Select a completed clip to play'):'No completed recordings for this date.')
  }catch(e){if(active.current)S(e.message)}finally{if(active.current)L(false)}
 }
 async function fetchClip(item){
  const client=viewer.current?.recordings;if(!client?.ready||loading)return
  L(true);P({received:0,total:item.bytes});S('Transferring encrypted clip from Samsung…')
  try{const blob=await client.clip(item.id,(received,total)=>{if(active.current)P({received,total})})
    if(!active.current||!client.ready)return
    clearClip();const url=URL.createObjectURL(blob);urlRef.current=url;C({url,item});S('Clip ready. Tap Play or Download.')
  }catch(e){if(active.current)S(e.message)}finally{if(active.current){L(false);P(null)}}
 }
 function changeDate(value){D(value);I([]);N(null);S('Tap Load recordings to refresh.')}
 return <section className="playback-panel">
   <h2>Playback</h2>
   <p>Connect directly to the Samsung to browse finalized MP4 recordings. Video stays on the phone until you select a clip.</p>
   {!supported?<p className="error">Install and enable J7 Camera v1.2 on the Samsung.</p>:null}
   <div className="actions"><button disabled={!supported||!online&&!connecting} onClick={connecting?stop:start}>{connecting?'Disconnect playback':'Connect playback'}</button></div>
   <div className="status" role="status">{ready?'Recording connection ready':status}</div>
   <div className="playback-filter"><label>Recording date<input type="date" value={date} max={today()} disabled={loading||all} onChange={e=>changeDate(e.target.value)}/></label><label className="all-dates"><input type="checkbox" checked={all} disabled={loading} onChange={e=>{A(e.target.checked);I([]);N(null)}}/>All dates</label></div>
   <div className="actions"><button disabled={!ready||loading} onClick={()=>list(false)}>Load recordings</button></div>
   {progress&&<section className="transfer"><progress max={progress.total} value={progress.received}/><small>{sizeText(progress.received)} / {sizeText(progress.total)}</small></section>}
   {note&&<p role="status">{note}</p>}
   {clip&&<div className="record-player"><video key={clip.url} src={clip.url} controls playsInline preload="metadata"/><div className="actions"><a className="download-link" href={clip.url} download={clip.item.id}>Download MP4</a><button className="secondary" onClick={clearClip}>Close clip</button></div><small>{new Date(clip.item.at).toLocaleString()} · {sizeText(clip.item.bytes)} · Video only</small></div>}
   <div className="record-list">{items.map(item=><article key={item.id}><div><strong>{new Date(item.at).toLocaleString()}</strong><small>{sizeText(item.bytes)} · {item.storage==='sd'?'SD card':'Internal storage'}</small></div><button className="secondary" disabled={!ready||loading} onClick={()=>fetchClip(item)}>Play / download</button></article>)}</div>
   {next&&<button className="secondary" disabled={!ready||loading} onClick={()=>list(true)}>Load older recordings</button>}
   <p className="caption">Only finalized clips are shown. Your camera must be online; a TURN relay may be necessary on some networks. Downloads can be saved to Files on iPhone.</p>
 </section>
}
