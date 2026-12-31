import {initializeTestEnvironment,assertSucceeds,assertFails} from '@firebase/rules-unit-testing'
import {ref,set,get,remove,update} from 'firebase/database'
import {readFileSync} from 'node:fs'
const env=await initializeTestEnvironment({projectId:'demo-j7-camera',database:{rules:readFileSync(new URL('../../database.rules.json',import.meta.url),'utf8')}})
try {
 const owner=env.authenticatedContext('owner').database()
 const stranger=env.authenticatedContext('stranger').database()
 const anonymous=env.unauthenticatedContext().database()
 const path='owners/owner/camera'
 const session=path+'/sessions/test'
 const heartbeat=Date.now()
 await assertSucceeds(set(ref(owner,path+'/presence'),{online:true,updatedAt:heartbeat}))
 await assertSucceeds(get(ref(owner,path+'/presence')))
 await assertFails(get(ref(stranger,path+'/presence')))
 await assertFails(get(ref(anonymous,path+'/presence')))
 await assertFails(set(ref(stranger,path+'/presence'),{online:false,updatedAt:heartbeat}))
 await assertFails(set(ref(anonymous,path+'/presence'),{online:false,updatedAt:heartbeat}))
 await assertFails(get(ref(owner,'owners')))
 await assertFails(set(ref(owner,session+'/status'),'orphan'))
 await assertSucceeds(set(ref(owner,session),{offer:{type:'offer',sdp:'fake test SDP'},heartbeat}))
 await assertSucceeds(set(ref(owner,session+'/answer'),{type:'answer',sdp:'fake test SDP'}))
 await assertSucceeds(set(ref(owner,session+'/cameraIce/one'),{candidate:'candidate:test',sdpMid:'0',sdpMLineIndex:0}))
 await assertFails(set(ref(owner,session+'/cameraIce/two'),{candidate:'candidate:test',sdpMid:'0',sdpMLineIndex:-1}))
 await assertFails(update(ref(owner,session),{heartbeat:'bad'}))
 await assertFails(get(ref(stranger,session)))
 await assertSucceeds(set(ref(owner,path+'/turn'),{url:'turns:example.test:443',username:'user',credential:'private'}))
 await assertFails(get(ref(stranger,path+'/turn')))
 await assertFails(set(ref(owner,path+'/turn'),{url:'https://example.test',username:'user',credential:'private'}))
 await assertSucceeds(remove(ref(owner,session)))
 await assertFails(set(ref(owner,session+'/status'),'orphan'))
 console.log('All realtime database security assertions passed')
} finally {await env.cleanup()}
