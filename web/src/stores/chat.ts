import { computed, reactive, ref } from 'vue'
import { defineStore } from 'pinia'
import { gameRequestId, gameSocket, isAuthError } from '../services/gameSocket'
import { usePlayerStore } from './game'
import type { GameEnvelope } from '../services/gameSocket'
import { chatMessage, chatRecord, onlinePayload, unicodeLength } from '../types/chat'
import type { ChatChannel, ChatMessage, OnlinePayload } from '../types/chat'

type HistoryMode = 'latest' | 'older'
const newChannel = () => ({ messages: [] as ChatMessage[], loading: null as HistoryMode | null, loaded: false, error: '', failedMode: 'latest' as HistoryMode, hasOlder: true, beforeId: undefined as number | undefined })

export const useChatStore = defineStore('chat', () => {
  const channels = reactive({ WORLD: newChannel(), SYSTEM: newChannel() })
  const selected = ref<ChatChannel>('WORLD')
  const online = ref<OnlinePayload>({ count: 0, players: [] })
  const onlineLoading = ref(false), onlineError = ref('')
  const sendError = ref(''), delivery = ref('')
  const cooldownUntil = ref(0)
  const latestBroadcast = ref<ChatMessage | null>(null)
  const connection = gameSocket.status
  const connected = computed(() => connection.value === 'connected')
  const pending = new Map<string, ReturnType<typeof setTimeout>>()
  const requests = new Map<AbortController, ReturnType<typeof setTimeout>>()
  const refreshQueued = new Set<ChatChannel>()
  let active = false, generation = 0, onlineSerial = 0
  let offMessage: (() => void) | undefined, offStatus: (() => void) | undefined

  function merge(channel: ChatChannel, values: ChatMessage[]) {
    const entries = new Map(channels[channel].messages.map(message => [message.id, message]))
    for (const message of values) if (message.channel === channel) entries.set(message.id, message)
    channels[channel].messages = [...entries.values()].sort((a, b) => a.id - b.id).slice(-200)
  }
  async function get(path: string, signal: AbortSignal): Promise<unknown> {
    const token = localStorage.getItem('wangchen-token') ?? ''
    const response = await fetch('/api' + path, { headers: { satoken: token, Accept: 'application/json' }, cache: 'no-store', signal })
    const body = chatRecord(await response.json())
    if (!response.ok || body.code !== 0) {
      if (!signal.aborted && token === localStorage.getItem('wangchen-token') && (isAuthError(response.status) || isAuthError(body.code))) gameSocket.revoke()
      throw new Error(typeof body.message === 'string' ? body.message : '传音阵暂时无应，请重试。')
    }
    return body.data
  }
  async function loadHistory(channel: ChatChannel, mode: HistoryMode = 'latest') {
    const state = channels[channel]
    if (!active) return
    // A history request begun before connection cannot cover the handshake gap.
    if (state.loading) { if (mode === 'latest') refreshQueued.add(channel); return }
    if (mode === 'older' && (!state.loaded || !state.hasOlder || state.messages.length >= 200)) return
    const epoch = generation
    const controller = new AbortController()
    const timeout = setTimeout(() => controller.abort(), 10000)
    requests.set(controller, timeout)
    state.loading = mode
    state.error = ''
    state.failedMode = mode
    try {
      const query = new URLSearchParams({ channel, limit: '50' })
      if (mode === 'older' && state.beforeId != null) query.set('beforeId', String(state.beforeId))
      const data = await get('/chat/history?' + query, controller.signal)
      if (epoch !== generation) return
      if (!Array.isArray(data)) throw new Error('传音记录格式有误，请重试。')
      const messages = data.map(chatMessage).filter((value): value is ChatMessage => !!value && value.channel === channel)
      const hadHistory = state.loaded
      merge(channel, messages)
      state.loaded = true
      if (mode === 'older' || !hadHistory) {
        state.beforeId = messages.length ? Math.min(...messages.map(message => message.id)) : state.beforeId
        state.hasOlder = data.length >= 50
      }
    } catch (cause) {
      if (epoch === generation) state.error = controller.signal.aborted ? '传音记录加载超时，请重试。' : cause instanceof Error ? cause.message : '传音记录加载失败，请重试。'
    } finally {
      clearTimeout(timeout)
      requests.delete(controller)
      if (epoch === generation) {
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
  function settle(reqId?: string | null) {
    if (!reqId || !pending.has(reqId)) return
    clearTimeout(pending.get(reqId))
    pending.delete(reqId)
    delivery.value = ''
  }
  function receive(envelope: GameEnvelope) {
    if (envelope.type === 'CHAT_MSG' || envelope.type === 'SYSTEM_BROADCAST') {
      const message = chatMessage(envelope.payload)
      if (!message) return
      merge(message.channel, [message])
      if (message.channel === 'SYSTEM' && (!latestBroadcast.value || message.id >= latestBroadcast.value.id)) latestBroadcast.value = message
      if (message.senderId === usePlayerStore().player?.id) settle(envelope.reqId)
    } else if (envelope.type === 'ONLINE_LIST') {
      const data = onlinePayload(envelope.payload)
      if (data) { onlineSerial++; online.value = data; onlineError.value = '' }
    } else if (envelope.type === 'ERROR') {
      const body = chatRecord(envelope.payload)
      const reqId = typeof envelope.reqId === 'string' ? envelope.reqId : typeof body.reqId === 'string' ? body.reqId : ''
      if (!pending.has(reqId)) return
      settle(reqId)
      sendError.value = typeof body.message === 'string' ? body.message : '传音未能送达，请重试。'
    }
  }
  function send(content: string): boolean {
    sendError.value = ''
    const value = content.trim()
    if (!value) { sendError.value = '请先写下传音内容。'; return false }
    if (unicodeLength(content) > 500) { sendError.value = '传音最多 500 字。'; return false }
    if (!connected.value) { sendError.value = '传音连接未就绪，请稍后再试。'; return false }
    if (Date.now() < cooldownUntil.value) { sendError.value = '传音需间隔 1.5 秒。'; return false }
    const reqId = gameRequestId('chat')
    if (!gameSocket.send({ type: 'CHAT_SEND', reqId, ts: Date.now(), payload: { channel: 'WORLD', content: value } })) {
      sendError.value = '传音未送出，请等待连接恢复。'
      return false
    }
    cooldownUntil.value = Date.now() + 1500
    delivery.value = '传音已送出，静候服务器回音。'
    pending.set(reqId, setTimeout(() => {
      pending.delete(reqId)
      delivery.value = '回音尚未确认，请查看记录；此条传音不会自动重发。'
    }, 12000))
    return true
  }
  function start() {
    if (active) return
    active = true
    offMessage = gameSocket.subscribe(receive)
    offStatus = gameSocket.onStatusChange(state => {
      if (state === 'connected') { void loadHistory('WORLD'); void loadHistory('SYSTEM'); void loadOnline() }
      else if (pending.size) {
        pending.forEach(clearTimeout); pending.clear()
        delivery.value = '连接已中断，部分传音结果未知；不会自动重发。'
      }
    })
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
    pending.forEach(clearTimeout); pending.clear()
    channels.WORLD.loading = channels.SYSTEM.loading = null
    onlineLoading.value = false
    if (!clearState) return
    channels.WORLD = newChannel(); channels.SYSTEM = newChannel()
    selected.value = 'WORLD'
    online.value = { count: 0, players: [] }
    onlineLoading.value = false
    onlineError.value = sendError.value = delivery.value = ''
    cooldownUntil.value = 0
    latestBroadcast.value = null
  }
  return { channels, selected, online, onlineLoading, onlineError, sendError, delivery, cooldownUntil, latestBroadcast, connection, connected, start, stop, send, loadHistory, loadOnline, retryHistory: (channel: ChatChannel) => loadHistory(channel, channels[channel].failedMode) }
})
