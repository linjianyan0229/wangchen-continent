import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'
import { runInNewContext } from 'node:vm'
import { compileScript, parse } from '@vue/compiler-sfc'
import * as pinia from 'pinia'
import ts from 'typescript'
import * as vue from 'vue'

async function source(path) {
  const text = await readFile(new URL('../src/' + path, import.meta.url), 'utf8')
  return ts.transpileModule(text, { compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 } }).outputText
}
const [types, socket, chat] = await Promise.all(['types/chat.ts', 'services/gameSocket.ts', 'stores/chat.ts'].map(source))
const drain = () => new Promise(resolve => setImmediate(resolve))
const ok = data => ({ code: 0, data })
const member = id => ok({ sect: id ? { id, name: `宗门${id}` } : null })
const message = (id, targetId, channel = 'SECT', senderId = 42) => ({
  id, channel, targetId, senderId, senderName: senderId == null ? '宗门' : '青云', content: `传音${id}`, createdAt: '2026-12-10T12:00:00Z',
})
const ids = (h, channel = 'SECT') => Array.from(h.store.channels[channel].messages, row => row.id)
function deferred() {
  let resolve
  const promise = new Promise(done => { resolve = done })
  return { promise, resolve }
}

// Exercise the real Pinia store and socket dispatcher. A delayed fetch can still resolve after abort.
async function setup(t, sectId = null, rows = []) {
  let ws, serial = 0, now = 100000
  const sent = [], requests = []
  const h = { sent, requests, me: () => member(sectId), history: () => ok(rows), advance: ms => { now += ms } }
  class Socket {
    static OPEN = 1
    static CLOSED = 3
    constructor() { ws = this; this.readyState = Socket.OPEN }
    send(data) { sent.push(JSON.parse(data)) }
    close() { this.readyState = Socket.CLOSED }
  }
  const noop = () => {}
  const env = {
    AbortController, URL, URLSearchParams, WebSocket: Socket, Date: { now: () => now },
    window: { location: { href: 'http://localhost/' }, addEventListener: noop, removeEventListener: noop },
    navigator: { onLine: true }, crypto: { randomUUID: () => String(++serial) }, localStorage: { getItem: () => 'token' },
    setTimeout: noop, clearTimeout: noop, setInterval: noop, clearInterval: noop,
    async fetch(path, { signal }) {
      const url = new URL(path, 'http://localhost/'), query = url.searchParams
      requests.push({ path: url.pathname, query, signal })
      const body = url.pathname === '/api/sects/me' ? await h.me()
        : url.pathname === '/api/chat/online' ? ok({ count: 0, players: [] })
        : ['SECT', 'TEAM'].includes(query.get('channel')) ? await h.history(query) : ok([])
      return { ok: body.code === 0, status: body.code === 0 ? 200 : 400, json: async () => body }
    },
  }
  function load(code, deps = {}) {
    const exports = {}
    runInNewContext(code, { ...env, exports, require: name => ({ vue, pinia, ...deps })[name] })
    return exports
  }
  const services = load(socket, {
    './authSession': { readToken: () => 'token', isPlatformSession: () => false },
    './playerDeath': { hasPlayerDied: () => false, holdBattleForDeath: () => false }, '../components/battle/battleSnapshot': {},
  })
  const { gameSocket } = services
  const { useChatStore } = load(chat, {
    '../services/authSession': { readToken: () => 'token' },
    '../types/chat': load(types), '../services/gameSocket': services, './game': { usePlayerStore: () => ({ player: { id: 42 } }) },
  })
  h.store = useChatStore(pinia.createPinia())
  h.receive = (type, payload, reqId) => ws.onmessage({ data: JSON.stringify({ type, payload, reqId }) })
  h.update = (reason, id) => h.receive('SECT_UPDATE', { reason, sectId: id })
  h.disconnect = () => ws.onclose({ code: 1006 })
  h.reconnect = () => { gameSocket.reconnect(); ws.onopen() }
  t.after(() => { h.store.stop(); gameSocket.stop() })
  gameSocket.start('token')
  ws.onopen()
  h.store.start()
  await drain()
  return h
}

test('只提醒新收到的传音，忽略历史、本人回音、重复推送和其他宗门消息', async t => {
  const history = message(1, 7, 'SECT', 8)
  const h = await setup(t, 7, [history])
  const { store } = h
  h.receive('CHAT_MSG', history)
  h.receive('CHAT_MSG', message(2, 8, 'SECT', 8))
  assert.equal(store.send('问道'), true)
  h.receive('CHAT_MESSAGE', message(3, null, 'WORLD'), h.sent[0].reqId)
  assert.equal(store.delivery, '')
  assert.equal(store.unreadCount, 0)
  const live = message(4, null, 'WORLD', 8)
  h.receive('CHAT_MESSAGE', live)
  h.receive('CHAT_MSG', live)
  h.receive('CHAT_MSG', message(5, null, 'WORLD', 8))
  assert.equal(store.channels.WORLD.unread, 2)
  assert.equal(store.unreadCount, 2)
  store.channels.WORLD.unread = 0
  h.receive('CHAT_MSG', live)
  assert.equal(store.unreadCount, 0)
})

test('满 200 条时仍提醒新消息，已移出窗口的旧消息重放不标红', async t => {
  const h = await setup(t, 7, Array.from({ length: 200 }, (_, i) => message(i + 1, 7, 'SECT', 8)))
  h.receive('CHAT_MSG', message(201, 7, 'SECT', 8))
  assert.equal(h.store.unreadCount, 1)
  h.receive('CHAT_MSG', message(1, 7, 'SECT', 8))
  assert.equal(h.store.unreadCount, 1)
  assert.equal(ids(h)[0], 2)
})

test('各频道独立标红，离队、退宗和结束会话清除对应提醒', async t => {
  const h = await setup(t, 7)
  const { store } = h
  store.setTeam(12)
  h.receive('CHAT_MESSAGE', message(1, 13, 'TEAM', 8))
  h.receive('CHAT_MESSAGE', message(2, 12, 'TEAM', 8))
  h.receive('CHAT_MSG', message(3, 7, 'SECT', null))
  h.receive('SYSTEM_BROADCAST', message(4, null, 'SYSTEM', null))
  h.receive('CHAT_MSG', message(5, null, 'WORLD', 8))
  assert.equal(store.unreadCount, 4)
  store.setTeam(null)
  assert.equal(store.unreadCount, 3)
  h.me = () => member(null)
  h.update('LEFT', 7)
  await drain()
  assert.equal(store.unreadCount, 2)
  store.stop(false)
  assert.equal(store.unreadCount, 0)
  assert.deepEqual(ids(h, 'WORLD'), [5])
})

test('重连的历史回填不产生新提醒，保留原有世界频道未读', async t => {
  const h = await setup(t, 7)
  h.receive('CHAT_MESSAGE', message(1, null, 'WORLD', 8))
  h.disconnect()
  h.history = () => ok([message(2, 7, 'SECT', 8)])
  h.reconnect()
  await drain()
  assert.deepEqual(ids(h), [2])
  assert.equal(h.store.channels.SECT.unread, 0)
  assert.equal(h.store.channels.WORLD.unread, 1)
  assert.equal(h.store.unreadCount, 1)
})

test('广告实时出现在世界频道提示和只读系统频道，重复推送只保留一条', async t => {
  const h = await setup(t)
  const ad = { ...message(91, undefined, 'SYSTEM', null), content: '【广告】<b>新春集市</b>' }
  h.receive('SYSTEM_BROADCAST', ad)
  h.receive('SYSTEM_BROADCAST', ad)
  assert.equal(h.store.latestBroadcast.content, ad.content)
  assert.equal(h.store.channels.SYSTEM.unread, 1)
  assert.deepEqual(ids(h, 'SYSTEM'), [91])
  assert.deepEqual(ids(h, 'WORLD'), [])
  h.store.selected = 'SYSTEM'
  assert.equal(h.store.send('回复'), false)
})

test('入宗后仅合并同宗历史与实时消息，宗门讣告不进入系统频道', async t => {
  const h = await setup(t)
  h.store.selected = 'SECT'
  assert.equal(h.store.send('未入宗'), false)
  assert.equal(h.requests.some(r => r.query.get('channel') === 'SECT'), false)
  const page = deferred()
  h.me = () => member(7)
  h.history = () => page.promise
  h.update('JOINED', 7)
  await drain()
  assert.equal(h.store.sectName, '宗门7')
  h.receive('CHAT_MSG', message(5, 7))
  h.receive('CHAT_MSG', message(6, 8))
  h.receive('CHAT_MSG', message(7, undefined))
  h.receive('CHAT_MSG', message(8, 7, 'WORLD'))
  h.receive('CHAT_MSG', message(9, 7, 'SECT', null))
  page.resolve(ok([message(1, 7), message(2, 8), message(3, undefined), message(4, null, 'WORLD'), message(5, 7)]))
  await drain()
  assert.deepEqual(ids(h), [1, 5, 9])
  assert.equal(h.store.channels.SECT.messages.at(-1).senderId, null)
  assert.deepEqual(ids(h, 'WORLD'), [])
  assert.deepEqual(ids(h, 'SYSTEM'), [])
  assert.equal(h.store.latestBroadcast, null)
  h.receive('SYSTEM_BROADCAST', message(10, null, 'SYSTEM', null))
  assert.equal(h.store.latestBroadcast.id, 10)
  assert.deepEqual(ids(h, 'SYSTEM'), [10])
})

test('翻页只用本宗游标；踢出后丢弃迟到历史、旧归属和发送结果，重连重新确认', async t => {
  const h = await setup(t, 7, Array.from({ length: 50 }, (_, i) => message(51 + i, 7)))
  h.store.selected = 'SECT'
  assert.equal(h.store.send('旧宗传音'), true)
  const old = deferred(), checking = deferred()
  h.history = () => old.promise
  const older = h.store.loadHistory('SECT', 'older')
  const request = h.requests.at(-1)
  assert.equal(request.path, '/api/chat/history')
  assert.equal(request.query.get('beforeId'), '51')
  assert.equal(request.query.get('limit'), '50')
  h.me = () => checking.promise
  h.update('KICKED', 7)
  assert.equal(request.signal.aborted, true)
  assert.deepEqual(ids(h), [])
  assert.equal(h.store.send('等待确认'), false)
  h.me = () => member(8)
  h.history = () => ok([message(101, 8)])
  h.update('JOINED', 8)
  await drain()
  checking.resolve(member(7))
  old.resolve(ok([message(40, 7)]))
  await older
  h.receive('ERROR', { code: 40000, message: '尚未加入宗门' }, h.sent[0].reqId)
  h.receive('CHAT_MSG', message(102, 7))
  await drain()
  assert.equal(h.store.sectId, 8)
  assert.deepEqual(ids(h), [101])
  assert.equal(h.store.sendError, '')
  const stale = deferred()
  h.history = () => stale.promise
  const reload = h.store.loadHistory('SECT')
  h.disconnect()
  assert.deepEqual(ids(h), [])
  h.history = () => ok([message(103, 8)])
  h.reconnect()
  await drain()
  stale.resolve({ code: 40000, message: '尚未加入宗门' })
  await reload
  assert.equal(h.store.sectId, 8)
  assert.deepEqual(ids(h), [103])
  h.me = () => member(null)
  h.update('DISBANDED', 8)
  await drain()
  assert.equal(h.store.sectId, null)
  assert.deepEqual(ids(h), [])
  assert.equal(h.store.send('解散后'), false)
})

test('同宗刷新与分页去重，当前历史返回无宗门 40000 时立即清空', async t => {
  const h = await setup(t, 7, Array.from({ length: 50 }, (_, i) => message(51 + i, 7)))
  h.history = query => ok(query.has('beforeId') ? [message(50, 7), message(51, 7)] : [message(101, 7)])
  await h.store.loadHistory('SECT', 'older')
  h.update('PROMOTED', 7)
  await drain()
  assert.deepEqual(ids(h), Array.from({ length: 52 }, (_, i) => i + 50))
  h.history = () => ({ code: 40000, message: '尚未加入宗门' })
  await h.store.loadHistory('SECT')
  assert.equal(h.store.sectId, null)
  assert.deepEqual(ids(h), [])
})

test('发言仅携带频道与正文，分频道限频，审核 40020 和禁言 40320 不登出', async t => {
  const h = await setup(t, 7)
  const { store } = h
  store.selected = 'SYSTEM'
  assert.equal(store.send('只读'), false)
  store.selected = 'SECT'
  assert.equal(store.send('  同门  '), true)
  assert.deepEqual(h.sent[0].payload, { channel: 'SECT', content: '同门' })
  assert.equal(h.sent[0].type, 'CHAT_SEND')
  h.receive('CHAT_MSG', message(1, 7), h.sent[0].reqId)
  assert.equal(store.delivery, '')
  assert.equal(store.send('重复'), false)
  store.selected = 'WORLD'
  assert.equal(store.send('道友'), true)
  h.receive('ERROR', { code: 40020, message: '已被山门禁制拦截。' }, h.sent[1].reqId)
  assert.match(store.sendError, /山门禁制/)
  assert.deepEqual(ids(h, 'WORLD'), [])
  h.advance(1500)
  assert.equal(store.send('再次传音'), true)
  h.receive('ERROR', { code: 40320, message: '已被山门禁言，剩余 35 秒后解禁。' }, h.sent[2].reqId)
  assert.equal(store.connected, true)
  assert.equal(store.mutedUntil, 136500)
  h.advance(34999)
  assert.equal(store.send('世界'), false)
  store.selected = 'SECT'
  assert.equal(store.send('宗门'), false)
  assert.equal(h.sent.length, 3)
  h.advance(1)
  assert.equal(store.send('解禁后'), true)
})

test('队聊按当前队伍过滤历史和推送，离队后拒绝发送并丢弃旧响应', async t => {
  const h = await setup(t)
  const old = deferred()
  h.history = () => old.promise
  h.store.setTeam(12)
  assert.equal(h.store.selected, 'TEAM')
  h.receive('CHAT_MESSAGE', message(1, 12, 'TEAM'))
  h.receive('CHAT_MESSAGE', message(2, 13, 'TEAM'))
  assert.deepEqual(ids(h, 'TEAM'), [1])
  assert.equal(h.store.send('一起破阵'), true)
  assert.deepEqual(h.sent.at(-1).payload, { channel: 'TEAM', content: '一起破阵' })
  h.store.setTeam(null)
  assert.deepEqual(ids(h, 'TEAM'), [])
  assert.equal(h.store.send('离队'), false)
  h.history = () => ok([message(3, 12, 'TEAM'), message(4, 13, 'TEAM')])
  h.store.setTeam(13)
  old.resolve(ok([message(5, 12, 'TEAM')]))
  h.receive('CHAT_MESSAGE', message(6, 12, 'TEAM'))
  await drain()
  assert.deepEqual(ids(h, 'TEAM'), [4])
})

async function mountRoom(t, store) {
  const { descriptor } = parse(await readFile(new URL('../src/components/chat/ChatRoom.vue', import.meta.url), 'utf8'))
  const { content } = compileScript(descriptor, { id: 'chat-room-test' })
  const code = ts.transpileModule(content, {
    compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 },
  }).outputText
  const calls = []
  const virtualizer = vue.shallowRef({
    measure: () => calls.push('measure'),
    scrollToIndex: (index, options) => calls.push([index, options.align]),
  })
  const deps = {
    vue, '@tanstack/vue-virtual': { useVirtualizer: () => virtualizer },
    '../../stores/chat': { useChatStore: () => store },
    '../../stores/game': { useGameDataStore: () => ({}) },
    '../../services/playerDeath': { playerDeath: vue.ref(null) },
    '../../types/chat': { unicodeLength: text => text.length },
  }
  const exports = {}
  runInNewContext(code, { exports, require: name => deps[name] ?? {}, setInterval() {}, clearInterval() {} })
  const props = vue.reactive({ open: false })
  let state
  const renderer = vue.createRenderer({
    createText: () => ({}), createComment: () => ({}), insert() {}, remove() {}, parentNode() {}, nextSibling() {},
  })
  const app = renderer.createApp({
    setup() {
      state = exports.default.setup(props, { expose() {}, emit() {} })
      state.input.value = { focus: () => calls.push('focus') }
      return () => null
    },
  })
  app.mount({})
  t.after(() => app.unmount())
  return { props, state, calls }
}

test('每次展开传音时先重测虚拟行，再滚到最后一条并聚焦输入框', async t => {
  const store = vue.reactive({
    selected: 'WORLD', channels: { WORLD: { messages: [message(1), message(2)], unread: 0 } },
  })
  const { props, calls } = await mountRoom(t, store)
  for (const count of [2, 3]) {
    props.open = true
    await drain()
    assert.deepEqual(calls.splice(0), ['measure', [count - 1, 'end'], 'focus'])
    props.open = false
    await drain()
    assert.deepEqual(calls, [])
    store.channels.WORLD.messages.push(message(count + 1))
    await drain()
    calls.length = 0
  }
})

test('关闭抽屉不误读，展开和切换只清当前频道，翻阅旧消息时保留提示直到回到底部', async t => {
  const h = await setup(t)
  const { store } = h
  const { props, state } = await mountRoom(t, store)
  const world = id => h.receive('CHAT_MESSAGE', message(id, null, 'WORLD', 8))
  world(1)
  h.receive('SYSTEM_BROADCAST', message(2, null, 'SYSTEM', null))
  await drain()
  assert.equal(store.unreadCount, 2)
  props.open = true
  await drain()
  assert.equal(store.channels.WORLD.unread, 0)
  assert.equal(store.channels.SYSTEM.unread, 1)
  world(3)
  await drain()
  assert.equal(store.unreadCount, 1)
  state.scroll.value = { scrollHeight: 900, scrollTop: 0, clientHeight: 300 }
  state.onScroll()
  world(4)
  world(5)
  await drain()
  assert.equal(store.channels.WORLD.unread, 2)
  await state.bottom()
  await drain()
  assert.equal(store.unreadCount, 1)
  state.choose('SYSTEM')
  await drain()
  assert.equal(store.unreadCount, 0)
  props.open = false
  world(6)
  state.choose('WORLD')
  await drain()
  assert.equal(store.unreadCount, 1)
})
