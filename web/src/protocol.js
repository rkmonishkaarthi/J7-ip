export const STUN = 'stun:stun.l.google.com:19302'
export const HEARTBEAT_MS = 10000
export const STALE_MS = 45000
export function presenceOnline(p, now = Date.now()) {
  return p?.online === true && Number.isFinite(p.updatedAt) && Math.abs(now - p.updatedAt) <= STALE_MS
}
export function ownerPath(uid) {
  if (typeof uid !== 'string' || !uid || /[.#$\[\]/]/.test(uid)) throw Error('Invalid owner ID')
  return 'owners/' + uid + '/camera'
}
export function turnConfig(data) {
  if (!data || typeof data.url !== 'string' || !/^turns?:[^\s]+$/.test(data.url) || !data.username || !data.credential) return null
  return {urls:data.url,username:data.username,credential:data.credential}
}
export function iceServers(data) {
  const turn = turnConfig(data)
  return turn ? [{urls:STUN},turn] : [{urls:STUN}]
}
export function icePayload(c) {
  if (!c || typeof c.candidate !== 'string' || !c.candidate || !Number.isInteger(c.sdpMLineIndex) || c.sdpMLineIndex < 0) return null
  return {candidate:c.candidate,sdpMid:c.sdpMid ?? '',sdpMLineIndex:c.sdpMLineIndex}
}
export function statusIsFailure(s) {
  return typeof s === 'string' && !['Starting camera','Connecting','Streaming'].includes(s)
}
