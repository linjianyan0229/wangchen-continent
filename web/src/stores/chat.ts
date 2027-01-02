import { readToken } from '../services/authSession'
import { computed, reactive, ref } from 'vue'
import { defineStore } from 'pinia'
import { gameRequestId, gameSocket, isAuthError } from '../services/gameSocket'
import { usePlayerStore } from './game'
import type { GameEnvelope } from '../services/gameSocket'
import { chatMessage, chatRecord, onlinePayload, unicodeLength } from '../types/chat'
import type { ChatChannel, ChatMessage, OnlinePayload } from '../types/chat'

type HistoryMode = 'latest' | 'older'
class ChatRequestError extends Error {
  constructor(readonly code: unknown, message: string) { super(message) }
}

const newChannel = () => ({ messages: [] as ChatMessage[], unread: 0, sendError: '', delivery: '', cooldownUntil: 0, loading: null as HistoryMode | null, loaded: false, error: '', failedMode: 'latest' as HistoryMode, hasOlder: true, beforeId: undefined as number | undefined })

export const useChatStore = defineStore('chat', () => {
  const channels = reactive({ WORLD: newChannel(), SYSTEM: newChannel(), SECT: newChannel(), TEAM: newChannel() })
  const selected = ref<ChatChannel>('WORLD')
  const online = ref<OnlinePayload>({ count: 0, players: [] })
  const onlineLoading = ref(false), onlineError = ref('')
  const sectId = ref<number | null>(null), sectName = ref(''), checkingSect = ref(false)
  const mutedUntil = ref(0)
  const current = computed(() => channels[selected.value])
  const unreadCount = computed(() => Object.values(channels).reduce((total, channel) => total + channel.unread, 0))
  const sendError = computed(() => current.value.sendError), delivery = computed(() => current.value.delivery)
  const cooldownUntil = computed(() => current.value.cooldownUntil)
  const latestBroadcast = ref<ChatMessage | null>(null)
  const connection = gameSocket.status
  const connected = computed(() => connection.value === 'connected')
  const pending = new Map<string, { channel: ChatChannel; timer: ReturnType<typeof setTimeout> }>()
  let membershipRequest: AbortController | undefined
  let sectHistory: AbortController | undefined
  const requests = new Map<AbortController, ReturnType<typeof setTimeout>>()
  const refreshQueued = new Set<ChatChannel>()
  let active = false, generation = 0, onlineSerial = 0
  let offMessage: (() => void) | undefined, offStatus: (() => void) | undefined

  const teamId = ref<number | null>(null)
  function setTeam(id: number | null) {
    if (teamId.value === id) return
    for (const [key, req] of pending) if (req.channel === 'TEAM') settle(key)
    channels.TEAM = newChannel()
    refreshQueued.delete('TEAM')
    teamId.value = id
    if (id) { selected.value = 'TEAM'; void loadHistory('TEAM') }
  }
  function belongs(message: ChatMessage, channel: ChatChannel) {
    return message.channel === channel && (channel !== 'TEAM' || (!!teamId.value && message.targetId === teamId.value)) && (channel !== 'SECT' || (sectId.value != null && message.targetId === sectId.value))
  }
  function merge(channel: ChatChannel, values: ChatMessage[]) {
    const entries = new Map(channels[channel].messages.map(message => [message.id, message]))
    const previousSize = entries.size
    for (const message of values) if (belongs(message, channel)) entries.set(message.id, message)
    channels[channel].messages = [...entries.values()].sort((a, b) => a.id - b.id).slice(-200)
    return entries.size > previousSize
  }
  async function get(path: string, signal: AbortSignal): Promise<unknown> {
    const token = readToken()
    const response = await fetch('/api' + path, { headers: { satoken: token, Accept: 'application/json' }, cache: 'no-store', signal })
    const body = chatRecord(await response.json())
    if (!response.ok || body.code !== 0) {
      if (!signal.aborted && token === readToken() && (isAuthError(response.status) || isAuthError(body.code))) gameSocket.revoke()
      throw new ChatRequestError(body.code, typeof body.message === 'string' ? body.message : '传音阵暂时无应，请重试。')
    }
    return body.data
  }
  function clearSect() {
    membershipRequest?.abort()
    membershipRequest = undefined
    checkingSect.value = false
    resetSectChannel()
  }
  function resetSectChannel() {
    sectHistory?.abort()
    sectHistory = undefined
    refreshQueued.delete('SECT')
    for (const [id, request] of pending) if (request.channel === 'SECT') settle(id)
    channels.SECT = newChannel()
    sectId.value = null
    sectName.value = ''
  }
  async function refreshSect() {
    if (!active || !connected.value) return
    membershipRequest?.abort()
    const controller = new AbortController()
    membershipRequest = controller
    const timeout = setTimeout(() => controller.abort(), 10000)
    requests.set(controller, timeout)
    checkingSect.value = true
    try {
      const me = chatRecord(await get('/sects/me', controller.signal))
      if (membershipRequest !== controller) return
      const sect = chatRecord(me.sect)
      const id = Number.isSafeInteger(sect.id) && Number(sect.id) > 0 ? Number(sect.id) : null
      if (!id || id !== sectId.value) resetSectChannel()
      if (!id) return
      sectId.value = id
      sectName.value = typeof sect.name === 'string' ? sect.name : ''
      void loadHistory('SECT')
    } catch (cause) {
      if (membershipRequest !== controller) return
      resetSectChannel()
      channels.SECT.error = controller.signal.aborted
        ? '宗门信息加载超时，请重试。' : cause instanceof Error ? cause.message : '宗门信息加载失败，请重试。'
    } finally {
      clearTimeout(timeout)
      requests.delete(controller)
      if (membershipRequest === controller) { membershipRequest = undefined; checkingSect.value = false }
    }
  }
  async function loadHistory(channel: ChatChannel, mode: HistoryMode = 'latest') {
    const state = channels[channel]
    if (!active || (channel === 'TEAM' && !teamId.value) || (channel === 'SECT' && !sectId.value)) return
    // A history request begun before connection cannot cover the handshake gap.
    if (state.loading) { if (mode === 'latest') refreshQueued.add(channel); return }
    if (mode === 'older' && (!state.loaded || !state.hasOlder || state.messages.length >= 200)) return
    const epoch = generation
    const controller = new AbortController()
    const timeout = setTimeout(() => controller.abort(), 10000)
    requests.set(controller, timeout)
    if (channel === 'SECT') sectHistory = controller
    state.loading = mode
    state.error = ''
    state.failedMode = mode
    try {
      const query = new URLSearchParams({ channel, limit: '50' })
      if (mode === 'older' && state.beforeId != null) query.set('beforeId', String(state.beforeId))
      const data = await get('/chat/history?' + query, controller.signal)
      if (epoch !== generation || state !== channels[channel]) return
      if (!Array.isArray(data)) throw new Error('传音记录格式有误，请重试。')
      const messages = data.map(chatMessage).filter((value): value is ChatMessage => !!value && belongs(value, channel))
      const hadHistory = state.loaded
      merge(channel, messages)
      state.loaded = true
      if (mode === 'older' || !hadHistory) {
        state.beforeId = messages.length ? Math.min(...messages.map(message => message.id)) : state.beforeId
        state.hasOlder = data.length >= 50 && messages.length > 0
      }
    } catch (cause) {
      if (epoch !== generation || state !== channels[channel]) return
      if (channel === 'SECT' && cause instanceof ChatRequestError && cause.code === 40000) {
        resetSectChannel()
        return
      }
      state.error = controller.signal.aborted ? '传音记录加载超时，请重试。' : cause instanceof Error ? cause.message : '传音记录加载失败，请重试。'
    } finally {
      clearTimeout(timeout)
      requests.delete(controller)
      if (controller === sectHistory) sectHistory = undefined
      if (epoch === generation && state === channels[channel]) {
        state.loading = null
        if (active && refreshQueued.delete(channel) && connection.value !== 'unauthenticated') void loadHistory(channel)
      }
    }
  }
  async function loadOnline() {
    if (!active || onlineLoading.value) return
    const epoch = generation, serial = onlineSerial
    const controller = new AbortController()
    const timeout = setTimeout(() => controller.abort(), 10000)
    requests.set(controller, timeout)
    onlineLoading.value = true
    onlineError.value = ''
    try {
      const data = onlinePayload(await get('/chat/online', controller.signal))
      if (epoch !== generation || serial !== onlineSerial) return
      if (!data) throw new Error('在线名册格式有误，请重试。')
      online.value = data
    } catch (cause) {
      if (epoch === generation && serial === onlineSerial) onlineError.value = controller.signal.aborted ? '在线名册加载超时，请重试。' : cause instanceof Error ? cause.message : '在线名册加载失败，请重试。'
    } finally {
      clearTimeout(timeout)
      requests.delete(controller)
      if (epoch === generation) onlineLoading.value = false
    }
  }
  function settle(reqId: string) {
    const request = pending.get(reqId)
    if (!request) return
    clearTimeout(request.timer)
    pending.delete(reqId)
    channels[request.channel].delivery = ''
  }
  function receive(envelope: GameEnvelope) {
    if (envelope.type === 'SECT_UPDATE') {
      const reason = chatRecord(envelope.payload).reason
      if (reason === 'KICKED' || reason === 'LEFT' || reason === 'DISBANDED') clearSect()
      void refreshSect()
    } else if (envelope.type === 'CHAT_MESSAGE' || envelope.type === 'CHAT_MSG' || envelope.type === 'SYSTEM_BROADCAST') {
      const message = chatMessage(envelope.payload)
      if (!message || !belongs(message, message.channel)) return
      const state = channels[message.channel]
      const mine = message.senderId === usePlayerStore().player?.id
      const added = merge(message.channel, [message])
      // A replay older than the retained window is immediately discarded.
      if (added && !mine && message.id >= state.messages[0].id) state.unread++
      if (message.channel === 'SYSTEM' && (!latestBroadcast.value || message.id >= latestBroadcast.value.id)) latestBroadcast.value = message
      if (mine && envelope.reqId && pending.get(envelope.reqId)?.channel === message.channel) settle(envelope.reqId)
    } else if (envelope.type === 'ONLINE_LIST') {
      const data = onlinePayload(envelope.payload)
      if (data) { onlineSerial++; online.value = data; onlineError.value = '' }
    } else if (envelope.type === 'ERROR') {
      const body = chatRecord(envelope.payload)
      const reqId = typeof envelope.reqId === 'string' ? envelope.reqId : typeof body.reqId === 'string' ? body.reqId : ''
      const request = pending.get(reqId)
      if (!request) return
      settle(reqId)
      const message = typeof body.message === 'string' ? body.message : ''
      if (body.code === 40320) {
        const seconds = Number(message.match(/剩余\s*(\d+)\s*秒/)?.[1])
        if (seconds > 0) {
          mutedUntil.value = Math.max(mutedUntil.value, Date.now() + seconds * 1000)
          return
        }
      }
      if (body.code === 40000 && request.channel === 'SECT' && message === '尚未加入宗门') { clearSect(); void refreshSect() }
      channels[request.channel].sendError = message || (body.code === 40320 ? '已被禁言，请稍后再试。'
        : body.code === 40020 ? '传音内容不合规，请修改后再试。' : '传音未能送达，请重试。')
    }
  }
  function send(content: string): boolean {
    const channel = selected.value, state = channels[channel]
    state.sendError = ''
    if (channel === 'SYSTEM' || (channel === 'TEAM' && !teamId.value)) return false
    if (channel === 'SECT' && (!sectId.value || checkingSect.value)) return false
    if (Date.now() < mutedUntil.value) return false
    const value = content.trim()
    if (!value) { state.sendError = '请先写下传音内容。'; return false }
    if (unicodeLength(content) > 500) { state.sendError = '传音最多 500 字。'; return false }
    if (!connected.value) { state.sendError = '传音连接未就绪，请稍后再试。'; return false }
    if (Date.now() < state.cooldownUntil) { state.sendError = '传音需间隔 1.5 秒。'; return false }
    const reqId = gameRequestId('chat')
    if (!gameSocket.send({ type: 'CHAT_SEND', reqId, ts: Date.now(), payload: { channel, content: value } })) {
      state.sendError = '传音未送出，请等待连接恢复。'
      return false
    }
    state.cooldownUntil = Date.now() + 1500
    state.delivery = '传音已送出，静候服务器回音。'
    const timer = setTimeout(() => {
      pending.delete(reqId)
      state.delivery = '回音尚未确认，请查看记录；此条传音不会自动重发。'
    }, 12000)
    pending.set(reqId, { channel, timer })
    return true
  }
  function start() {
    if (active) return
    active = true
    offMessage = gameSocket.subscribe(receive)
    offStatus = gameSocket.onStatusChange(state => {
      if (state === 'connected') { void loadHistory('WORLD'); void loadHistory('SYSTEM'); void loadOnline(); void refreshSect() }
      else {
        clearSect()
        setTeam(null)
        for (const [id, request] of pending) {
          settle(id)
          channels[request.channel].delivery = '连接已中断，部分传音结果未知；不会自动重发。'
        }
      }
    })
    if (connected.value) void refreshSect()
    void loadHistory('WORLD')
    void loadHistory('SYSTEM')
    void loadOnline()
  }
  function stop(clearState = true) {
    active = false
    generation++
    offMessage?.(); offStatus?.()
    requests.forEach((timeout, controller) => { clearTimeout(timeout); controller.abort() }); requests.clear()
    refreshQueued.clear()
    clearSect()
    setTeam(null)
    for (const id of pending.keys()) settle(id)
    channels.WORLD.loading = channels.SYSTEM.loading = null
    channels.WORLD.unread = channels.SYSTEM.unread = 0
    onlineLoading.value = false
    if (!clearState) return
    channels.WORLD = newChannel(); channels.SYSTEM = newChannel()
    selected.value = 'WORLD'
    online.value = { count: 0, players: [] }
    onlineLoading.value = false
    onlineError.value = ''
    mutedUntil.value = 0
    latestBroadcast.value = null
  }
  return { teamId, setTeam, channels, selected, unreadCount, sectId, sectName, checkingSect, refreshSect, mutedUntil, online, onlineLoading, onlineError, sendError, delivery, cooldownUntil, latestBroadcast, connection, connected, start, stop, send, loadHistory, loadOnline, retryHistory: (channel: ChatChannel) => channel === 'SECT' && !sectId.value ? refreshSect() : loadHistory(channel, channels[channel].failedMode) }
})
