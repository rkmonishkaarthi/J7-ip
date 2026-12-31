import test from 'node:test'
import assert from 'node:assert/strict'
import {ownerPath,presenceOnline,iceServers,icePayload,statusIsFailure,turnConfig} from '../src/protocol.js'
test('presence expires and fails closed',()=>{assert.equal(presenceOnline({online:true,updatedAt:1000},46000),true);assert.equal(presenceOnline({online:true,updatedAt:1000},46001),false);assert.equal(presenceOnline({online:false,updatedAt:1000},1000),false);assert.equal(presenceOnline(null),false)})
test('only valid UID path accepted',()=>{assert.equal(ownerPath('abc'),'owners/abc/camera');for(const uid of ['','a/b','a.b','a#b','a[b','a$b'])assert.throws(()=>ownerPath(uid))})
test('TURN is optional and validated',()=>{assert.equal(iceServers(null).length,1);assert.equal(iceServers({url:'https://example.com',username:'x',credential:'y'}).length,1);assert.equal(iceServers({url:'turns:example.com:443',username:'x',credential:'y'}).length,2);assert.equal(turnConfig({url:'turn:foo bad',username:'x',credential:'y'}),null)})
test('ICE candidates are normalized',()=>{assert.equal(icePayload(null),null);assert.equal(icePayload({candidate:'x',sdpMLineIndex:-1}),null);assert.deepEqual(icePayload({candidate:'candidate:x',sdpMid:null,sdpMLineIndex:0}),{candidate:'candidate:x',sdpMid:'',sdpMLineIndex:0})})
test('failure status excludes signaling progress',()=>{assert.equal(statusIsFailure('Streaming'),false);assert.equal(statusIsFailure('Connecting'),false);assert.equal(statusIsFailure('Camera busy'),true)})
