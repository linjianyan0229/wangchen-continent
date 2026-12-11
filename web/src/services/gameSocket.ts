import { readonly, ref } from 'vue'

export type GameConnection = 'idle' | 'connecting' | 'connected' | 'reconnecting' | 'offline' | 'unauthenticated' | 'closed'
export interface GameEnvelope<T = unknown> { type: string; reqId?: string | null; ts?: number; payload?: T }
export const isAuthError = (code: unknown) => [401, 403, 40100, 40101, 40300].includes(Number(code))
export const gameRequestId = (prefix: string) => prefix + '-' + (crypto.randomUUID?.() ?? Array.from(crypto.getRandomValues(new Uint32Array(4)), value => value.toString(16)).join('-'))
const delays = [1000, 2000, 5000, 10000]
const status = ref<GameConnection>('idle')
const messages = new Set<(message: GameEnvelope) => void>()
const statuses = new Set<(state: GameConnection) => void>()
let socket: WebSocket | null = null
let retiring: WebSocket | null = null
let sessionToken = ''
let active = false
let revoked = false
let attempts = 0
let lastMessageAt = 0
let reconnectTimer: ReturnType<typeof setTimeout> | undefined
let openTimer: ReturnType<typeof setTimeout> | undefined
let heartbeat: ReturnType<typeof setInterval> | undefined
let authCheck: AbortController | null = null

function setStatus(value: GameConnection) {
  if (status.value === value) return
  status.value = value
  for (const listener of statuses) listener(value)
}
function clearTimers() {
  clearTimeout(reconnectTimer)
  clearTimeout(openTimer)
  clearInterval(heartbeat)
}
function closeSocket() {
  clearTimers()
  authCheck?.abort()
  authCheck = null
  if (!socket) return
  const current = socket
  retiring = current
  current.onopen = current.onmessage = current.onerror = current.onclose = null
  // Keep the reference until CLOSED: even a manual retry never overlaps sockets.
  if (current.readyState !== WebSocket.CLOSED) { try { current.close() } catch { /* connect retries closing it before creating a successor. */ } }
}
function revoke() {
  revoked = true
  closeSocket()
  setStatus('unauthenticated')
}
function scheduleReconnect() {
  if (!active || revoked) return
  clearTimeout(reconnectTimer)
  setStatus(navigator.onLine === false ? 'offline' : 'reconnecting')
  reconnectTimer = setTimeout(connect, delays[Math.min(attempts++, delays.length - 1)])
}
async function checkRejectedHandshake(token: string) {
  const controller = new AbortController()
  authCheck = controller
  const timeout = setTimeout(() => controller.abort(), 10000)
  try {
    // Browsers hide HTTP handshake errors. Confirm revoked auth over REST.
    const response = await fetch('/api/player/me', { headers: { satoken: token }, cache: 'no-store', signal: controller.signal })
    const body = await response.json().catch(() => null)
    if (active && token === sessionToken && !controller.signal.aborted && (isAuthError(response.status) || isAuthError(body?.code))) revoke()
  } catch { /* A network outage is retried with the normal backoff. */ }
  finally { clearTimeout(timeout); if (authCheck === controller) authCheck = null }
}
function connect() {
  if (!active || revoked) return
  if (!sessionToken) { revoke(); return }
  if (socket && socket.readyState !== WebSocket.CLOSED) {
    if (retiring === socket || socket.readyState === WebSocket.CLOSING) {
      if (socket.readyState !== WebSocket.CLOSING) { try { socket.close() } catch { /* Retry after this browser event. */ } }
      reconnectTimer = setTimeout(connect, 50)
    }
    return
  }
  if (navigator.onLine === false) { scheduleReconnect(); return }
  setStatus(attempts ? 'reconnecting' : 'connecting')
  const address = new URL('/ws/game', window.location.href)
  address.protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:'
  address.searchParams.set('token', sessionToken)
  let current: WebSocket
  try { current = new WebSocket(address.toString()) } catch { scheduleReconnect(); return }
  socket = current
  retiring = null
  const tokenAtConnect = sessionToken
  let opened = false
  const valid = () => active && !revoked && socket === current && sessionToken === tokenAtConnect
  const lost = () => { if (valid()) { closeSocket(); scheduleReconnect() } }
  openTimer = setTimeout(lost, 10000)
  current.onopen = () => {
    if (!valid()) return
    opened = true
    clearTimeout(openTimer)
    attempts = 0
    lastMessageAt = Date.now()
    setStatus('connected')
    heartbeat = setInterval(() => {
      if (!valid()) return
      if (Date.now() - lastMessageAt > 60000) { lost(); return }
      gameSocket.send({ type: 'PING', ts: Date.now(), payload: {} })
    }, 25000)
  }
  current.onmessage = event => {
    if (!valid()) return
    lastMessageAt = Date.now()
    let message: GameEnvelope
    try { message = JSON.parse(event.data) } catch { return }
    if (!message || typeof message.type !== 'string') return
    const payload = message.payload as { code?: unknown } | undefined
    if (message.type === 'ERROR' && isAuthError(payload?.code)) revoke()
    for (const listener of messages) listener(message)
  }
  // onclose carries the policy/auth code; onerror is followed by onclose.
  current.onerror = () => {}
  current.onclose = event => {
    if (!valid()) return
    if ([1008, 4001, 4003, 4401, 4403].includes(event.code)) { revoke(); return }
    lost()
    if (!opened) void checkRejectedHandshake(tokenAtConnect)
  }
}
function online() { gameSocket.reconnect() }
function offline() { if (active && !revoked) { closeSocket(); scheduleReconnect() } }
function storage(event: StorageEvent) {
  if (event.key !== 'wangchen-token' && event.key !== null) return
  const token = localStorage.getItem('wangchen-token') ?? ''
  if (!token) revoke()
  else if (token !== sessionToken) gameSocket.start(token)
}

/** The shell owns this single native socket. send never queues or replays actions. */
export const gameSocket = {
  status: readonly(status),
  start(token: string) {
    if (active && token === sessionToken) return
    closeSocket()
    active = true
    revoked = false
    attempts = 0
    sessionToken = token
    setStatus('connecting')
    window.addEventListener('online', online)
    window.addEventListener('offline', offline)
    window.addEventListener('storage', storage)
    connect()
  },
  stop() {
    active = false
    sessionToken = ''
    closeSocket()
    window.removeEventListener('online', online)
    window.removeEventListener('offline', offline)
    window.removeEventListener('storage', storage)
    setStatus('closed')
  },
  revoke,
  reconnect() {
    if (!active || revoked || status.value === 'connected' || status.value === 'connecting') return
    clearTimeout(reconnectTimer)
    connect()
  },
  send(message: GameEnvelope): boolean {
    if (!active || revoked || retiring === socket || status.value !== 'connected' || socket?.readyState !== WebSocket.OPEN) return false
    try { socket.send(JSON.stringify(message)); return true } catch { closeSocket(); scheduleReconnect(); return false }
  },
  subscribe(listener: (message: GameEnvelope) => void) { messages.add(listener); return () => { messages.delete(listener) } },
  onStatusChange(listener: (state: GameConnection) => void) { statuses.add(listener); return () => { statuses.delete(listener) } },
}
